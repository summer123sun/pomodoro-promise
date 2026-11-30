'use strict';

const rules = require('../domain/rules');
const common = require('./_common');

function get(state) {
  return common.ok(state, { settings: state.settings });
}

function update(state, body) {
  const s = state.settings;
  const b = body || {};
  if (b.userName !== undefined) s.userName = String(b.userName).slice(0, 40);
  if (b.pomodoroMinutes !== undefined) s.pomodoroMinutes = intInRange(b.pomodoroMinutes, 1, 180, s.pomodoroMinutes, '番茄钟长度');
  if (b.shortBreakMinutes !== undefined) s.shortBreakMinutes = intInRange(b.shortBreakMinutes, 1, 60, s.shortBreakMinutes, '短休息长度');
  if (b.longBreakMinutes !== undefined) s.longBreakMinutes = intInRange(b.longBreakMinutes, 1, 120, s.longBreakMinutes, '长休息长度');
  if (b.longBreakEvery !== undefined) s.longBreakEvery = intInRange(b.longBreakEvery, 1, 12, s.longBreakEvery, '长休息间隔');
  if (b.bufferDays !== undefined) s.bufferDays = intInRange(b.bufferDays, 1, 90, s.bufferDays, '缓冲区天数');
  if (b.soundEnabled !== undefined) s.soundEnabled = !!b.soundEnabled;
  return common.ok(state, { settings: s });
}

function intInRange(raw, min, max, fallback, label) {
  const n = Number(raw);
  if (!Number.isInteger(n) || n < min || n > max) throw new rules.RuleError(label + '必须是 ' + min + '~' + max + ' 的整数');
  return n;
}

/** G5 授权：导入 = 覆盖当前状态（UI 需二次确认） */
function importState(state, body) {
  const incoming = body && body.state;
  if (!incoming || typeof incoming !== 'object' || !Array.isArray(incoming.activityList)) {
    throw new rules.RuleError('导入的数据格式不正确');
  }
  const fresh = rules.createInitialState();
  Object.assign(fresh, incoming);
  fresh.version = 1;
  rules.ensureCurrentDay(fresh);
  Object.keys(state).forEach(function (k) { delete state[k]; });
  Object.assign(state, fresh);
  return common.ok(state, { imported: true });
}

module.exports = { get: get, update: update, importState: importState };
