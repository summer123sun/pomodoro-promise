'use strict';

const rules = require('../domain/rules');
const stats = require('../domain/stats');
const common = require('./_common');

/** 全部记录（按日期倒序）+ 今日实时记录 */
function list(state) {
  const sorted = (state.records || []).slice().sort(function (a, b) { return a.date < b.date ? 1 : a.date > b.date ? -1 : 0; });
  const today = rules.localDate();
  const todayRow = {
    date: today,
    pomodoros: state.today.pomodorosCompleted || 0,
    estimateError: rules.computeEstimateError(state.today.committed),
    reestimates: rules.countReestimates(state.today.committed),
    reviewed: !!(rules.recordFor(state, today) && rules.recordFor(state, today).reviewed),
    stages: (rules.recordFor(state, today) && rules.recordFor(state, today).stages) || { tracked: false, recorded: false, processed: false, visualized: false },
    live: true
  };
  return common.ok(state, { records: sorted, today: todayRow });
}

/**
 * R11 每日回顾四步：跟踪 -> 记录 -> 处理 -> 可视化。
 * 每一步都留痕到 records[].stages；可视化完成时置 reviewed=true。
 */
function review(state, body) {
  const date = (body && body.date) || rules.localDate();
  const stage = (body && body.stage) || 'recorded';
  const order = ['tracked', 'recorded', 'processed', 'visualized'];
  if (order.indexOf(stage) === -1) throw new rules.RuleError('未知的回顾阶段：' + stage);
  const existing = rules.recordFor(state, date);
  const record = existing || rules.newRecord(date);
  if (date === rules.localDate()) {
    record.pomodoros = state.today.pomodorosCompleted || 0;
    record.estimateError = rules.computeEstimateError(state.today.committed);
    record.reestimates = rules.countReestimates(state.today.committed);
  }
  record.stages = record.stages || { tracked: false, recorded: false, processed: false, visualized: false };
  record.stages[stage] = true;
  if (stage === 'visualized') record.reviewed = true;
  rules.upsertRecord(state, record);
  return common.ok(state, { review: buildReview(state, record) });
}

/** 统计：日均番茄数、平均每活动番茄数、平均滞留天数、鼓-缓冲区-绳子 */
function statsOnly(state) {
  return common.ok(state, { stats: stats.buildStats(state) });
}

function buildReview(state, record) {
  const s = stats.buildStats(state);
  return {
    date: record.date,
    pomodoros: record.pomodoros,
    estimateError: record.estimateError,
    reestimates: record.reestimates,
    stages: record.stages,
    reviewed: record.reviewed,
    stats: s,
    notes: notesFor(record, s)
  };
}

function notesFor(record, s) {
  const notes = [];
  const err = record.estimateError || 0;
  if (err > 0) notes.push('总体高估 ' + err + ' 个番茄钟：可以适当压低预估。');
  else if (err < 0) notes.push('总体低估 ' + Math.abs(err) + ' 个番茄钟：预估偏乐观，考虑上调或拆分活动。');
  else notes.push('预估误差为 0：估计与实际刚好吻合。');
  if (record.reestimates) notes.push('有 ' + record.reestimates + ' 条活动发生过重估：反复低估说明活动太复杂。');
  else notes.push('没有重估：预估一次到位。');
  const rope = s.drumBufferRope;
  if (rope.status === 'surplus') notes.push('缓冲区过剩（' + rope.buffer + ' > 目标 ' + Math.round(rope.target) + '）：清单里选项太多，容易挑花眼。');
  else if (rope.status === 'scarce') notes.push('缓冲区萧条（' + rope.buffer + ' < 目标 ' + Math.round(rope.target) + '）：清单太空，可以再补充一些活动。');
  else notes.push('缓冲区与目标相当（' + rope.buffer + ' ≈ ' + Math.round(rope.target) + '），节奏健康。');
  return notes;
}

module.exports = { list: list, review: review, stats: statsOnly };
