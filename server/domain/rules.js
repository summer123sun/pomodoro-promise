'use strict';

/**
 * 领域规则层（SPEC §7 R1~R15）。
 * 只做状态变换，不触碰 HTTP 与文件系统，便于用 node:test 直接单测。
 */

const KIND = { BOX: 'box', CIRCLE: 'circle', TRIANGLE: 'triangle' };

class RuleError extends Error {
  constructor(message) {
    super(message);
    this.name = 'RuleError';
    this.statusCode = 400;
  }
}

function pad2(n) { return String(n).padStart(2, '0'); }

/** 本地日期（YYYY-MM-DD）。今日待办按本地自然日滚动。 */
function localDate(date) {
  const d = date || new Date();
  return d.getFullYear() + '-' + pad2(d.getMonth() + 1) + '-' + pad2(d.getDate());
}

function nowIso() { return new Date().toISOString(); }

function uid(prefix) {
  return prefix + '_' + Date.now().toString(36) + Math.random().toString(36).slice(2, 7);
}

function createInitialState() {
  return {
    version: 1,
    settings: {
      userName: '',
      pomodoroMinutes: 25,
      shortBreakMinutes: 5,
      longBreakMinutes: 20,
      longBreakEvery: 4,
      bufferDays: 10,
      soundEnabled: true
    },
    activityList: [],
    today: {
      date: localDate(),
      committed: [],
      unplannedUrgent: [],
      currentActivityId: null,
      pomodorosCompleted: 0,
      pomodorosByMinutes: {}
    },
    records: [],
    timer: {
      status: 'idle',
      kind: 'focus',
      minutes: 25,
      activityId: null,
      startedAt: null,
      endsAt: null,
      remainingSeconds: 0,
      voidedCount: 0,
      settled: null,
      ringing: false
    }
  };
}

/** R5：预估只能是整数个番茄钟；<1 记 0；>7 由 UI 强提示拆分。 */
function validateEstimate(raw) {
  const value = typeof raw === 'number' ? raw : Number(String(raw === undefined || raw === null ? '' : raw).trim());
  if (!Number.isFinite(value)) throw new RuleError('预估番茄数必须是数字');
  if (!Number.isInteger(value)) throw new RuleError('预估番茄数必须是整数个番茄钟，不能用小数');
  if (value < 0) throw new RuleError('预估番茄数不能小于 0');
  if (value > 99) throw new RuleError('预估番茄数过大，请拆分活动（上限 99）');
  return value;
}

/** 预估值 -> 方格序列。box = 原始预估（§6 slots 规则）。 */
function buildSlots(estimate) {
  const slots = [];
  for (let i = 0; i < estimate; i += 1) slots.push({ kind: KIND.BOX, filled: false });
  return slots;
}

/**
 * R10 承诺制：从活动清单挑选今日待办。
 * 合并语义：已承诺的活动保留其进度，新勾选的活动追加进来。
 * （当日首次提交时 today.committed 为空，结果与「生成/覆盖」一致；
 *  合并是为了不丢失当日已画 X 的进度。）
 */
function commitActivities(state, activityIds) {
  const ids = Array.isArray(activityIds) ? activityIds : [];
  if (!ids.length) throw new RuleError('请先选择要承诺的活动');
  const next = [];
  for (const id of ids) {
    const activity = state.activityList.find(function (a) { return a.id === id; });
    if (!activity) throw new RuleError('活动不存在：' + id);
    if (activity.done) continue;
    const existing = state.today.committed.find(function (e) { return e.activityId === id; });
    if (existing) {
      next.push(existing);
      continue;
    }
    next.push({
      activityId: activity.id,
      title: activity.title,
      slots: buildSlots(activity.estimate),
      completed: false,
      used: 0,
      internalMarks: [],
      externalMarks: [],
      reestimateLevel: 0,
      pendingReestimate: null,
      needsSplit: false
    });
    activity.committedOn = state.today.date;
  }
  // 保留今天已承诺但本次未勾选的活动，避免丢失当日进度
  for (const e of state.today.committed) {
    if (!next.some(function (x) { return x.activityId === e.activityId; })) next.push(e);
  }
  state.today.committed = next;
  return next;
}


/**
 * R14：当下清单是二进制的，选中即成为唯一当前活动。
 * R2：一个番茄钟内不切换活动 —— 计时进行中（含暂停）切换会让结算落到另一个活动上，
 *      界面焦点与实际结算对象不一致。切换只允许发生在响铃 / 计时结束之后。
 */
function pickActivity(state, activityId) {
  const entry = state.today.committed.find(function (e) { return e.activityId === activityId; });
  if (!entry) throw new RuleError('该活动不在今日待办中');
  if (entry.completed) throw new RuleError('该活动已完成');
  const t = state.timer || {};
  if (t.status === 'running' || t.status === 'paused') {
    throw new RuleError('番茄钟进行中，不能切换当前活动（等响铃后再切换）');
  }
  state.today.currentActivityId = activityId;
  return entry;
}

/** R7/R8/R9：内部中断记撇号、外部中断记减号；中断不打断计时。 */
function markInterruption(state, payload) {
  const type = payload && payload.type === 'external' ? 'external' : 'internal';
  const title = String((payload && payload.title) || '').trim();
  if (!title) throw new RuleError('中断事项标题不能为空');
  const place = payload && payload.place === 'list' ? 'list' : 'today';
  const mark = { id: uid('m'), at: nowIso(), title: title };
  const entry = state.today.committed.find(function (e) { return e.activityId === state.today.currentActivityId; });
  if (entry) {
    if (type === 'internal') entry.internalMarks.push(mark);
    else entry.externalMarks.push(mark);
  }
  if (place === 'today') {
    state.today.unplannedUrgent.push({
      id: uid('u'), title: title, from: type, at: mark.at, done: false
    });
  } else {
    state.activityList.push({
      id: uid('a'), title: title, estimate: 0,
      deadline: (payload && payload.deadline) || null, unplanned: true,
      done: false, doneAt: null, createdAt: mark.at, committedOn: null
    });
  }
  return mark;
}

/** 活动完成：划掉今日待办条目，并从活动清单移除（done=true 保留归档）。 */
function finishActivity(state, activityId) {
  const entry = state.today.committed.find(function (e) { return e.activityId === activityId; });
  const activity = state.activityList.find(function (a) { return a.id === activityId; });
  if (!entry && !activity) throw new RuleError('活动不存在');
  if (entry) { entry.completed = true; entry.pendingReestimate = null; }
  if (activity) { activity.done = true; activity.doneAt = nowIso(); activity.committedOn = null; }
  if (state.today.currentActivityId === activityId) state.today.currentActivityId = null;
  return entry;
}

function undoFinish(state, activityId) {
  const entry = state.today.committed.find(function (e) { return e.activityId === activityId; });
  const activity = state.activityList.find(function (a) { return a.id === activityId; });
  if (!entry && !activity) throw new RuleError('活动不存在');
  if (entry) { entry.completed = false; }
  if (activity) { activity.done = false; activity.doneAt = null; }
  return entry;
}

/* ---------------- slots / 重估序列（R6） ---------------- */

function findCommitted(state, activityId) {
  return state.today.committed.find(function (e) { return e.activityId === activityId; }) || null;
}

function emptySlotsLeft(entry) {
  return entry.slots.some(function (s) { return !s.filled; });
}

function consumedSlots(entry) {
  let n = 0;
  for (const s of entry.slots) if (s.filled) n += 1;
  return n;
}

function reservedSlots(entry) {
  let n = 0;
  for (const s of entry.slots) if (s.kind === KIND.BOX) n += 1;
  return n;
}

/** tier 扩展：0 -> 补圆圈（二次预估），1 -> 补三角形（三次预估），2 -> 提示拆分活动 */
function nextTier(level) {
  if (level === 0) return KIND.CIRCLE;
  if (level === 1) return KIND.TRIANGLE;
  return null;
}

/**
 * 画一个 X（R6 / R12 的消耗口径）。
 * - 有空 slot：填上；若已全部填满且活动未完成 -> 触发重估提示
 * - 没有空 slot 且活动未完成：置 pendingFill（已消耗但无处安放）并请求二次预估
 */
function drawX(state, activityId) {
  const entry = findCommitted(state, activityId);
  if (!entry) throw new RuleError('该活动不在今日待办中');
  if (entry.completed) throw new RuleError('该活动已完成');
  const idx = entry.slots.findIndex(function (s) { return !s.filled; });
  if (idx === -1) {
    entry.pendingFill = true;
    markNeedsReestimate(entry);
    return { drawn: false, entry: entry };
  }
  entry.slots[idx] = { kind: entry.slots[idx].kind, filled: true };
  entry.used = consumedSlots(entry);
  if (!emptySlotsLeft(entry)) markNeedsReestimate(entry);
  return { drawn: true, entry: entry };
}

/**
 * 触发 R6 重估序列：
 *  方格填满未完成 -> 请求圆圈（二次预估，level=1）
 *  圆圈填满未完成 -> 请求三角形（三次预估，level=2）
 *  三角形仍不够   -> needsSplit，提示拆分活动
 */
function markNeedsReestimate(entry) {
  if (entry.completed) return;
  if (entry.reestimateLevel >= 2) { entry.needsSplit = true; return; }
  const target = nextTier(entry.reestimateLevel);
  if (!target) { entry.needsSplit = true; return; }
  entry.pendingReestimate = { next: target, count: 1 };
  entry.reestimateLevel = target === KIND.CIRCLE ? 1 : 2;
}

/**
 * 应用二次/三次预估（G1：数量 = 二次预估的数目，UI 弹窗输入，默认 1）。
 * 追加 count 个圆圈或三角形；若有待安置的 X（pendingFill）立即画上。
 */
function applyReestimate(state, activityId, count) {
  const entry = findCommitted(state, activityId);
  if (!entry) throw new RuleError('该活动不在今日待办中');
  const n = Number(count);
  if (!Number.isInteger(n) || n < 1) throw new RuleError('二次预估的数目必须是 >= 1 的整数');
  const target = entry.pendingReestimate ? entry.pendingReestimate.next : nextTier(entry.reestimateLevel);
  if (!target) throw new RuleError('三次预估已用尽，请把活动拆开');
  const cap = Math.min(n, 99);
  for (let i = 0; i < cap; i += 1) entry.slots.push({ kind: target, filled: false });
  if (target === KIND.CIRCLE) entry.reestimateLevel = Math.max(entry.reestimateLevel, 1);
  else entry.reestimateLevel = 2;
  entry.pendingReestimate = null;
  entry.needsSplit = false;
  if (entry.pendingFill) {
    entry.pendingFill = false;
    const idx = entry.slots.findIndex(function (s) { return !s.filled; });
    if (idx !== -1) entry.slots[idx] = { kind: entry.slots[idx].kind, filled: true };
    entry.used = consumedSlots(entry);
  }
  return { entry: entry, added: cap, kind: target };
}

/* ---------------- 记录与预估误差（R12） ---------------- */

/** R12：预估误差 = 预留方格总数 − 实际消耗番茄钟数（原书口径：只看已完成活动） */
function computeEstimateError(committed) {
  let sum = 0;
  for (const entry of committed || []) {
    if (!entry.completed) continue;
    sum += reservedSlots(entry) - consumedSlots(entry);
  }
  return sum;
}

/** R12：重估次数 = 当天出现圆圈或三角形的活动条数 */
function countReestimates(committed) {
  let n = 0;
  for (const entry of committed || []) {
    if (entry.slots.some(function (s) { return s.kind !== KIND.BOX; })) n += 1;
  }
  return n;
}

function recordFor(state, date) {
  return (state.records || []).find(function (r) { return r.date === date; }) || null;
}

function newRecord(date) {
  return {
    date: date,
    pomodoros: 0,
    estimateError: 0,
    reestimates: 0,
    reviewed: false,
    stages: { tracked: false, recorded: false, processed: false, visualized: false }
  };
}

function upsertRecord(state, record) {
  const list = state.records || (state.records = []);
  const idx = list.findIndex(function (r) { return r.date === record.date; });
  if (idx >= 0) { list[idx] = Object.assign({}, list[idx], record); return list[idx]; }
  list.push(record);
  return record;
}

/** 关闭一天：把当日数据固化成一条记录（保留已有的 reviewed / stages） */
function finalizeDay(state) {
  const day = state.today;
  const existing = recordFor(state, day.date);
  const record = existing || newRecord(day.date);
  record.pomodoros = day.pomodorosCompleted || 0;
  record.estimateError = computeEstimateError(day.committed);
  record.reestimates = countReestimates(day.committed);
  upsertRecord(state, record);
  return record;
}

/** G4 惰性日切：跨自然日时归档昨天并重建今日待办（未完成活动退回活动清单） */
function ensureCurrentDay(state) {
  const today = localDate();
  if (!state.today) {
    state.today = { date: today, committed: [], unplannedUrgent: [], currentActivityId: null, pomodorosCompleted: 0, pomodorosByMinutes: {} };
    return true;
  }
  if (state.today.date === today) return false;
  finalizeDay(state);
  const prevDate = state.today.date;
  state.today = { date: today, committed: [], unplannedUrgent: [], currentActivityId: null, pomodorosCompleted: 0, pomodorosByMinutes: {} };
  state.timer.voidedCount = 0;
  for (const a of state.activityList || []) {
    if (a.committedOn === prevDate) a.committedOn = null;
  }
  return true;
}

/** 今天的记录行（若已建立则同步最新数据） */
function refreshTodayRecord(state) {
  const date = state.today.date;
  const existing = recordFor(state, date);
  if (!existing) return null;
  existing.pomodoros = state.today.pomodorosCompleted || 0;
  existing.estimateError = computeEstimateError(state.today.committed);
  existing.reestimates = countReestimates(state.today.committed);
  return existing;
}

module.exports = {
  KIND: KIND,
  RuleError: RuleError,
  pad2: pad2,
  localDate: localDate,
  nowIso: nowIso,
  uid: uid,
  createInitialState: createInitialState,
  validateEstimate: validateEstimate,
  buildSlots: buildSlots,
  commitActivities: commitActivities,
  pickActivity: pickActivity,
  markInterruption: markInterruption,
  finishActivity: finishActivity,
  undoFinish: undoFinish,
  findCommitted: findCommitted,
  drawX: drawX,
  applyReestimate: applyReestimate,
  emptySlotsLeft: emptySlotsLeft,
  consumedSlots: consumedSlots,
  reservedSlots: reservedSlots,
  computeEstimateError: computeEstimateError,
  countReestimates: countReestimates,
  recordFor: recordFor,
  newRecord: newRecord,
  upsertRecord: upsertRecord,
  finalizeDay: finalizeDay,
  ensureCurrentDay: ensureCurrentDay,
  refreshTodayRecord: refreshTodayRecord
};
