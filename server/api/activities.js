'use strict';

const rules = require('../domain/rules');
const common = require('./_common');

function list(state) {
  return common.ok(state, { activities: state.activityList.filter(function (a) { return !a.done; }) });
}

function create(state, body) {
  const title = String((body && body.title) || '').trim();
  if (!title) throw new rules.RuleError('活动标题不能为空');
  const estimate = rules.validateEstimate(body && body.estimate !== undefined ? body.estimate : 0);
  const activity = {
    id: rules.uid('a'),
    title: title,
    estimate: estimate,
    deadline: (body && body.deadline) || null,
    unplanned: !!(body && body.unplanned),
    done: false,
    doneAt: null,
    createdAt: rules.nowIso(),
    committedOn: null
  };
  state.activityList.push(activity);
  return common.ok(state, { activity: activity, warnings: warningsFor(activity) });
}

function update(state, id, body) {
  const activity = state.activityList.find(function (a) { return a.id === id; });
  if (!activity) throw new rules.RuleError('活动不存在');
  if (body && body.title !== undefined) {
    const title = String(body.title).trim();
    if (!title) throw new rules.RuleError('活动标题不能为空');
    activity.title = title;
  }
  if (body && body.estimate !== undefined) activity.estimate = rules.validateEstimate(body.estimate);
  if (body && body.deadline !== undefined) activity.deadline = body.deadline || null;
  if (body && body.unplanned !== undefined) activity.unplanned = !!body.unplanned;
  const entry = rules.findCommitted(state, activity.id);
  if (entry) {
    entry.title = activity.title;
    if (body && body.estimate !== undefined) {
      const boxes = entry.slots.filter(function (s) { return s.kind === rules.KIND.BOX; });
      const filled = boxes.filter(function (s) { return s.filled; }).length;
      if (activity.estimate < filled) {
        throw new rules.RuleError('预估不能小于已完成的番茄钟数（' + filled + '）');
      }
      const rest = entry.slots.filter(function (s) { return s.kind !== rules.KIND.BOX; });
      const newBoxes = [];
      for (let i = 0; i < activity.estimate; i += 1) {
        newBoxes.push({ kind: rules.KIND.BOX, filled: i < filled });
      }
      entry.slots = newBoxes.concat(rest);
    }
  }
  return common.ok(state, { activity: activity, warnings: warningsFor(activity) });
}

function remove(state, id) {
  const idx = state.activityList.findIndex(function (a) { return a.id === id; });
  if (idx === -1) throw new rules.RuleError('活动不存在');
  const [removed] = state.activityList.splice(idx, 1);
  state.today.committed = state.today.committed.filter(function (e) { return e.activityId !== id; });
  if (state.today.currentActivityId === id) state.today.currentActivityId = null;
  return common.ok(state, { removed: removed.id });
}

/** R5：预估超过 7 个番茄钟必须拆分（UI 强提示，服务端只提示不阻断） */
function warningsFor(activity) {
  const out = [];
  if (activity.estimate > 7) {
    out.push('预估 ' + activity.estimate + ' 个番茄钟已超过 7 个，建议拆分成多个活动（太复杂则预估不准）。');
  }
  return out;
}

module.exports = { list: list, create: create, update: update, remove: remove };
