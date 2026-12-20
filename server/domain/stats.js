'use strict';

const rules = require('./rules');

function shiftDate(dateStr, deltaDays) {
  const parts = String(dateStr).split('-');
  const d = new Date(Number(parts[0]), Number(parts[1]) - 1, Number(parts[2]));
  d.setDate(d.getDate() + deltaDays);
  return rules.localDate(d);
}

/**
 * R13 鼓：近 N 日的标准长度番茄钟日均值。
 * 历史不足 N 天时用现有天数平均；完全没有历史记录时退回当日值。
 */
function avgDailyPomodoros(state, days) {
  const window = days || 7;
  const today = rules.localDate();
  const cutoff = shiftDate(today, -(window - 1));
  let sum = 0;
  let count = 0;
  for (const rec of state.records || []) {
    if (!rec.date || rec.date >= today) continue;
    if (rec.date < cutoff) continue;
    sum += Number(rec.pomodoros) || 0;
    count += 1;
  }
  if (!count) return state.today.pomodorosCompleted || 0;
  return sum / count;
}

/**
 * R13 鼓-缓冲区-绳子。
 * 鼓 = 最近 6 个已完成自然日（不含当日）的标准长度番茄钟日均；缓冲区 = 活动清单中未完成活动的预估总和；
 * 目标缓冲区 = 鼓 × bufferDays；实际 > 目标 = 过剩，< 目标 = 萧条。
 */
function buildRope(state, drum) {
  const settings = state.settings || {};
  let buffer = 0;
  for (const a of state.activityList || []) {
    if (!a.done) buffer += Number(a.estimate) || 0;
  }
  const bufferDays = Number(settings.bufferDays) || 10;
  const target = drum * bufferDays;
  let status = 'balanced';
  if (buffer > target) status = 'surplus';
  else if (buffer < target) status = 'scarce';
  return {
    drum: drum,
    buffer: buffer,
    target: target,
    bufferDays: bufferDays,
    status: status,
    todayPomodoros: state.today.pomodorosCompleted || 0,
    hasHistory: (state.records || []).length > 0
  };
}

function drumBufferRope(state) {
  return buildRope(state, avgDailyPomodoros(state, 7));
}

function totalPomodoros(state) {
  let total = state.today.pomodorosCompleted || 0;
  const today = rules.localDate();
  for (const rec of state.records || []) {
    if (rec.date === today) continue;
    total += Number(rec.pomodoros) || 0;
  }
  return total;
}

/** 平均每活动番茄数 = 累计完成番茄钟数 / 已完成活动数 */
function avgPomodorosPerActivity(state) {
  const done = (state.activityList || []).filter(function (a) { return a.done; }).length;
  if (!done) return 0;
  return totalPomodoros(state) / done;
}

/** 平均滞留天数 = 已完成活动从创建到完成的平均天数 */
function avgLeadTimeDays(state) {
  const done = (state.activityList || []).filter(function (a) { return a.done && a.doneAt && a.createdAt; });
  if (!done.length) return 0;
  let sum = 0;
  for (const a of done) {
    sum += (new Date(a.doneAt).getTime() - new Date(a.createdAt).getTime()) / 86400000;
  }
  return sum / done.length;
}

function buildStats(state) {
  const avg = avgDailyPomodoros(state, 7);
  const rope = buildRope(state, avg);
  return {
    avgDailyPomodoros: avg,
    avgPomodorosPerActivity: avgPomodorosPerActivity(state),
    avgLeadTimeDays: avgLeadTimeDays(state),
    drumBufferRope: rope
  };
}

module.exports = {
  avgDailyPomodoros: avgDailyPomodoros,
  drumBufferRope: drumBufferRope,
  avgPomodorosPerActivity: avgPomodorosPerActivity,
  avgLeadTimeDays: avgLeadTimeDays,
  buildStats: buildStats
};
