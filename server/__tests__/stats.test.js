'use strict';

const test = require('node:test');
const assert = require('node:assert');

const rules = require('../domain/rules');
const stats = require('../domain/stats');

function stateWith(records, activityEstimates) {
  const state = rules.createInitialState();
  state.today.date = rules.localDate();
  state.records = records || [];
  (activityEstimates || []).forEach(function (n, i) {
    state.activityList.push({
      id: 'a_' + i, title: '活动' + i, estimate: n, deadline: null,
      unplanned: false, done: false, doneAt: null,
      createdAt: rules.nowIso(), committedOn: null
    });
  });
  return state;
}

function daysAgo(n) {
  return rules.localDate(new Date(Date.now() - n * 86400000));
}

test('R13 鼓 = 最近 6 个已完成自然日（不含当日）的标准长度番茄钟日均值（历史不足则用现有天数平均）', function () {
  const state = stateWith([
    { date: daysAgo(1), pomodoros: 6, estimateError: 0, reestimates: 0, reviewed: true },
    { date: daysAgo(2), pomodoros: 4, estimateError: 0, reestimates: 0, reviewed: true },
    { date: daysAgo(3), pomodoros: 5, estimateError: 0, reestimates: 0, reviewed: true }
  ]);
  assert.strictEqual(stats.avgDailyPomodoros(state, 7), 5, '(6+4+5)/3 = 5');
});

test('R13 完全没有历史记录时退回当日值', function () {
  const state = stateWith([]);
  state.today.pomodorosCompleted = 3;
  assert.strictEqual(stats.avgDailyPomodoros(state, 7), 3);
});

test('R13 目标缓冲区 = 鼓 × bufferDays', function () {
  const state = stateWith([
    { date: daysAgo(1), pomodoros: 9, estimateError: 0, reestimates: 0, reviewed: true },
    { date: daysAgo(2), pomodoros: 9, estimateError: 0, reestimates: 0, reviewed: true }
  ]);
  state.settings.bufferDays = 10;
  const rope = stats.drumBufferRope(state);
  assert.strictEqual(rope.drum, 9, '鼓 = 9');
  assert.strictEqual(rope.target, 90, '目标缓冲区 = 9 × 10 = 90（原书例子）');
});

test('R13 缓冲区 = 未完成活动的预估总和；过剩判定', function () {
  const state = stateWith([
    { date: daysAgo(1), pomodoros: 9, estimateError: 0, reestimates: 0, reviewed: true }
  ], [30, 20, 50]);
  state.settings.bufferDays = 10;
  const rope = stats.drumBufferRope(state);
  assert.strictEqual(rope.buffer, 100, '缓冲区 = 30+20+50');
  assert.strictEqual(rope.target, 90);
  assert.strictEqual(rope.status, 'surplus', '100 > 90 应为过剩');
});

test('R13 已完成（done=true）的活动不计入缓冲区', function () {
  const state = stateWith([
    { date: daysAgo(1), pomodoros: 9, estimateError: 0, reestimates: 0, reviewed: true }
  ], [40, 10]);
  state.activityList[0].done = true;
  state.settings.bufferDays = 10;
  const rope = stats.drumBufferRope(state);
  assert.strictEqual(rope.buffer, 10);
  assert.strictEqual(rope.status, 'scarce', '10 < 90 应为萧条');
});

test('R13 萧条判定：缓冲区低于目标', function () {
  const state = stateWith([
    { date: daysAgo(1), pomodoros: 9, estimateError: 0, reestimates: 0, reviewed: true }
  ], [30]);
  state.settings.bufferDays = 10;
  const rope = stats.drumBufferRope(state);
  assert.strictEqual(rope.buffer, 30);
  assert.strictEqual(rope.status, 'scarce');
});

test('R13 判定只用日均鼓，同时返回当日番茄数', function () {
  const state = stateWith([
    { date: daysAgo(1), pomodoros: 9, estimateError: 0, reestimates: 0, reviewed: true }
  ], [90]);
  state.today.pomodorosCompleted = 0;
  state.settings.bufferDays = 10;
  const rope = stats.drumBufferRope(state);
  assert.strictEqual(rope.drum, 9);
  assert.strictEqual(rope.todayPomodoros, 0, '当日数单独返回，不参与判定');
  assert.strictEqual(rope.status, 'balanced', '90 == 90 应为平衡');
});
