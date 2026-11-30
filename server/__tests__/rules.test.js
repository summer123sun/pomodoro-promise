'use strict';

const test = require('node:test');
const assert = require('node:assert');

const rules = require('../domain/rules');
const timer = require('../domain/timer');

/** 造一个可控的初始状态：今天日期、干净的活动清单 */
function freshState() {
  const state = rules.createInitialState();
  state.today.date = rules.localDate();
  return state;
}

function addActivity(state, title, estimate) {
  const activity = {
    id: rules.uid('a'), title: title, estimate: estimate, deadline: null,
    unplanned: false, done: false, doneAt: null,
    createdAt: rules.nowIso(), committedOn: null
  };
  state.activityList.push(activity);
  return activity;
}

function commitOne(state, activity) {
  rules.commitActivities(state, [activity.id]);
  return state.today.committed[0];
}

/** 把计时器推到「刚刚结束」，模拟钟走完 */
function forceElapsed(state) {
  state.timer.endsAt = new Date(Date.now() - 1000).toISOString();
}

// ---------------- R1 原子性 ----------------

test('R1 放弃番茄钟：该钟作废，计数不变，voidedCount +1', function () {
  const state = freshState();
  const activity = addActivity(state, '客厅整洁', 3);
  const entry = commitOne(state, activity);
  state.today.currentActivityId = activity.id;

  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  assert.strictEqual(state.timer.status, 'running');
  assert.strictEqual(state.today.pomodorosCompleted, 0);

  timer.stopTimer(state);

  assert.strictEqual(state.today.pomodorosCompleted, 0, '作废的钟不得计入番茄数');
  assert.strictEqual(state.timer.voidedCount, 1, '作废计数应 +1');
  assert.strictEqual(state.timer.status, 'idle');
  assert.strictEqual(entry.slots.filter(function (s) { return s.filled; }).length, 0, '不得画 X');
  assert.strictEqual(state.today.pomodorosByMinutes['25'], undefined, '不得进入分桶统计');
});

test('R1/R3 中途停下：暂停后放弃，半截钟不计入统计', function () {
  const state = freshState();
  const activity = addActivity(state, '打电话订票', 2);
  commitOne(state, activity);
  state.today.currentActivityId = activity.id;

  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  timer.pauseTimer(state);
  timer.stopTimer(state);

  assert.strictEqual(state.today.pomodorosCompleted, 0);
  assert.strictEqual(state.timer.voidedCount, 1);
  assert.strictEqual(Object.keys(state.today.pomodorosByMinutes).length, 0, '记录中不得存在小于完整长度的 focus 记录');
});

// ---------------- R6 重估序列 ----------------

test('R6 方格填满未完成 -> 追加圆圈；圆圈填满未完成 -> 追加三角形', function () {
  const state = freshState();
  const activity = addActivity(state, '写季度报告', 2);
  const entry = commitOne(state, activity);
  state.today.currentActivityId = activity.id;

  assert.strictEqual(entry.slots.length, 2);
  assert.ok(entry.slots.every(function (s) { return s.kind === 'box'; }));

  // 第一次画 X：还有空方格，不触发重估
  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  assert.strictEqual(entry.reestimateLevel, 0, '仍有空方格时不应重估');
  assert.strictEqual(entry.slots.filter(function (s) { return s.filled; }).length, 1);

  // 第二次画 X：方格填满且未完成 -> 圆圈
  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  assert.strictEqual(entry.reestimateLevel, 1, '方格填满后应进入二次预估');
  assert.ok(entry.pendingReestimate, '应挂起重估请求');
  assert.strictEqual(entry.pendingReestimate.next, 'circle');

  // 应用重估（G1：数量 = 二次预估的数目）
  const res = rules.applyReestimate(state, activity.id, 2);
  assert.strictEqual(res.added, 2);
  assert.strictEqual(res.kind, 'circle');
  assert.strictEqual(entry.slots.filter(function (s) { return s.kind === 'circle'; }).length, 2);
  assert.strictEqual(entry.pendingReestimate, null);

  // 画满圆圈 -> 三角形
  for (let i = 0; i < 2; i += 1) {
    timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
    forceElapsed(state);
    timer.settleIfDue(state);
  }
  assert.strictEqual(entry.reestimateLevel, 2, '圆圈填满后应进入三次预估');
  assert.strictEqual(entry.pendingReestimate.next, 'triangle');

  rules.applyReestimate(state, activity.id, 1);
  assert.strictEqual(entry.slots.filter(function (s) { return s.kind === 'triangle'; }).length, 1);

  // 三角形填满仍未完成 -> 提示拆分活动
  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  assert.strictEqual(entry.needsSplit, true, '三次预估仍不够应提示拆分活动');
  assert.strictEqual(entry.pendingReestimate, null);
});

test('R6 重估数量 = 二次预估的数目（不是固定 1）', function () {
  const state = freshState();
  const activity = addActivity(state, '重构模块', 1);
  const entry = commitOne(state, activity);
  state.today.currentActivityId = activity.id;

  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  assert.strictEqual(entry.pendingReestimate.next, 'circle');

  const res = rules.applyReestimate(state, activity.id, 3);
  assert.strictEqual(res.added, 3);
  assert.strictEqual(entry.slots.filter(function (s) { return s.kind === 'circle'; }).length, 3);
});

// ---------------- R12 预估误差符号 ----------------

test('R12 低估为负：高估为正', function () {
  const state = freshState();

  // 活动A：预估 3 格，实际用 5 格 -> 低估 -2
  const a = addActivity(state, '活动A', 3);
  const ea = commitOne(state, a);
  state.today.currentActivityId = a.id;
  rules.applyReestimate(state, a.id, 2);
  for (let i = 0; i < 5; i += 1) {
    timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: a.id });
    forceElapsed(state);
    timer.settleIfDue(state);
  }
  rules.finishActivity(state, a.id);

  // 活动B：预估 4 格，实际用 1 格 -> 高估 +3
  const b = addActivity(state, '活动B', 4);
  rules.commitActivities(state, [b.id]);
  const eb = state.today.committed.find(function (e) { return e.activityId === b.id; });
  state.today.currentActivityId = b.id;
  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: b.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  rules.finishActivity(state, b.id);

  const err = rules.computeEstimateError(state.today.committed);
  assert.strictEqual(err, 1, '总误差 = -2 + 3 = 1');
  assert.strictEqual(rules.consumedSlots(ea), 5);
  assert.strictEqual(rules.consumedSlots(eb), 1);
});

test('R12 重估次数 = 出现圆圈或三角形的活动条数', function () {
  const state = freshState();
  const a = addActivity(state, '活动A', 1);
  commitOne(state, a);
  state.today.currentActivityId = a.id;
  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: a.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  rules.applyReestimate(state, a.id, 1);

  const b = addActivity(state, '活动B', 2);
  rules.commitActivities(state, [b.id]);

  assert.strictEqual(rules.countReestimates(state.today.committed), 1, '只有活动A发生过重估');
});

// ---------------- R5 预估校验 ----------------

test('R5 预估值必须是整数，且 <1 记 0', function () {
  const state = freshState();
  assert.strictEqual(rules.validateEstimate(0), 0);
  assert.strictEqual(rules.validateEstimate(3), 3);
  assert.throws(function () { rules.validateEstimate(1.5); }, /整数/);
  assert.throws(function () { rules.validateEstimate(-1); }, /小于 0/);
});

// ---------------- R4 计数口径 ----------------

test('R4 不同长度的番茄钟分桶统计，不合并比较', function () {
  const state = freshState();
  const activity = addActivity(state, '晨间事务', 1);
  commitOne(state, activity);
  state.today.currentActivityId = activity.id;

  // 25 分钟专注钟
  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  assert.strictEqual(state.today.pomodorosByMinutes['25'], 1);
  assert.strictEqual(state.today.pomodorosCompleted, 1);

  // 40 分钟事务钟：进 40 桶，不进 25 桶，不计入鼓
  timer.startTimer(state, { kind: 'transaction', minutes: 40 });
  forceElapsed(state);
  timer.settleIfDue(state);
  assert.strictEqual(state.today.pomodorosByMinutes['40'], 1);
  assert.strictEqual(state.today.pomodorosCompleted, 1, '40 分钟事务钟不得计入标准长度番茄数');
});

// ---------------- R7/R8/R9 中断标记 ----------------

test('R7/R8/R9 中断只做标记，计时继续跑', function () {
  const state = freshState();
  const activity = addActivity(state, '写代码', 3);
  const entry = commitOne(state, activity);
  state.today.currentActivityId = activity.id;

  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  const before = state.timer.endsAt;

  rules.markInterruption(state, { type: 'internal', title: '想喝水', place: 'today' });
  assert.strictEqual(entry.internalMarks.length, 1, '内部中断应记撇号');
  assert.strictEqual(state.today.unplannedUrgent.length, 1, '事项应落在计划外紧急区');
  assert.strictEqual(state.timer.endsAt, before, '中断不得打断计时（R9）');
  assert.strictEqual(state.timer.status, 'running');

  rules.markInterruption(state, { type: 'external', title: '电话比娜', place: 'list' });
  assert.strictEqual(entry.externalMarks.length, 1, '外部中断应记减号');
  const unplanned = state.activityList.find(function (a) { return a.unplanned; });
  assert.ok(unplanned, '外部中断事项应写入活动清单并标 U');
  assert.strictEqual(state.timer.status, 'running');
});

// ---------------- R14 当下清单二进制 ----------------

test('R14 任一时刻只有一个当前活动', function () {
  const state = freshState();
  const a = addActivity(state, '活动A', 1);
  const b = addActivity(state, '活动B', 1);
  rules.commitActivities(state, [a.id, b.id]);

  rules.pickActivity(state, a.id);
  assert.strictEqual(state.today.currentActivityId, a.id);
  rules.pickActivity(state, b.id);
  assert.strictEqual(state.today.currentActivityId, b.id);
});

// ---------------- G4 惰性日切 ----------------

test('G4 跨自然日：昨日归档进 records，今日待办清空', function () {
  const state = freshState();
  const activity = addActivity(state, '昨日活动', 2);
  commitOne(state, activity);
  state.today.currentActivityId = activity.id;
  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  assert.strictEqual(state.today.pomodorosCompleted, 1);

  // 把今天改成昨天
  const yesterday = rules.localDate(new Date(Date.now() - 86400000));
  state.today.date = yesterday;
  rules.ensureCurrentDay(state);

  assert.strictEqual(state.records.length, 1, '昨日应归档成一条记录');
  assert.strictEqual(state.records[0].date, yesterday);
  assert.strictEqual(state.records[0].pomodoros, 1);
  assert.strictEqual(state.today.committed.length, 0, '今日待办应重建为空');
  assert.strictEqual(state.today.pomodorosCompleted, 0);
  assert.strictEqual(state.today.date, rules.localDate());
});

// ---------------- 惰性结算 ----------------

test('惰性结算：前端未调 ack 时，读请求也会完成结算', function () {
  const state = freshState();
  const activity = addActivity(state, '惰性结算', 2);
  const entry = commitOne(state, activity);
  state.today.currentActivityId = activity.id;

  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: activity.id });
  forceElapsed(state);

  assert.strictEqual(state.today.pomodorosCompleted, 0, '结算前不得计数');
  assert.strictEqual(timer.settleIfDue(state), true);
  assert.strictEqual(state.today.pomodorosCompleted, 1, '惰性结算必须补上计数');
  assert.strictEqual(entry.slots.filter(function (s) { return s.filled; }).length, 1, '惰性结算必须补上画 X');
});
