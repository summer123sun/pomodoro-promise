'use strict';

const rules = require('../domain/rules');
const stats = require('../domain/stats');
const common = require('./_common');

/** R10 承诺制：从活动清单挑选今日待办；超过日流量给出软提示（不阻断） */
function commit(state, body) {
  const ids = (body && body.activityIds) || [];
  if (!Array.isArray(ids) || !ids.length) throw new rules.RuleError('请至少选择一个活动');
  const committed = rules.commitActivities(state, ids);
  const warnings = [];
  const reserved = committed.map(function (e) { return rules.reservedSlots(e); });
  let total = 0;
  for (const n of reserved) total += n;
  const flow = Number(state.settings.pomodoroMinutes) ? dailyFlow(state) : 0;
  if (flow > 0 && total > flow) {
    warnings.push('今日承诺共 ' + total + ' 个番茄钟，超过你近 6 个已完成自然日的日均产能（' + flow + ' 个），建议精简一些。');
  }
  for (let i = 0; i < committed.length; i++) {
    if (reserved[i] > 7) warnings.push('「' + committed[i].title + '」预估超过 7 个番茄钟，建议拆分。');
  }
  return common.ok(state, { warnings: warnings });
}

/**
 * R14：当下清单是二进制的 —— 任一时刻只有一个"当前活动"。
 * 今日待办本身仍可有多条承诺（原书：承诺是当天的一组活动）；
 * 切换只改焦点 currentActivityId，不把旧条目移出今日待办。
 */
function pick(state, body) {
  const activityId = body && body.activityId;
  const entry = rules.findCommitted(state, activityId);
  if (!entry) throw new rules.RuleError('该活动不在今日待办中');
  rules.pickActivity(state, activityId);
  return common.ok(state);
}

/** R7/R8/R9：中断只做标记，计时继续跑。 */
function mark(state, body) {
  const mark = rules.markInterruption(state, body || {});
  return common.ok(state, { mark: mark });
}

/**
 * 画 X：给下一个空 slot 打叉；并触发 R6 重估序列。
 * body.reestimateCount = 二次预估的数目（G1 授权的可选字段，默认 1）。
 */
function slot(state, body) {
  const activityId = body && body.activityId;
  const entry = rules.findCommitted(state, activityId);
  if (!entry) throw new rules.RuleError('该活动不在今日待办中');
  if (body && body.reestimateCount !== undefined) {
    const res = rules.applyReestimate(state, activityId, body.reestimateCount);
    return common.ok(state, { reestimated: res.added, kind: res.kind, entry: res.entry });
  }
  const res = rules.drawX(state, activityId);
  return common.ok(state, { drawn: res.drawn, entry: res.entry });
}

/** 活动完成：划掉并从活动清单移除（done=true 保留归档） */
function finish(state, body) {
  const entry = rules.finishActivity(state, body && body.activityId);
  return common.ok(state, { entry: entry });
}

function undoFinish(state, body) {
  const entry = rules.undoFinish(state, body && body.activityId);
  return common.ok(state, { entry: entry });
}

function dailyFlow(state) {
  return Math.round(stats.avgDailyPomodoros(state, 7) * 10) / 10;
}

module.exports = { commit: commit, pick: pick, mark: mark, slot: slot, finish: finish, undoFinish: undoFinish };
