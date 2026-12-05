'use strict';

const rules = require('../domain/rules');
const common = require('./_common');

function get(state) {
  return common.ok(state, { settings: state.settings });
}

/** §6 约定的设置项键集合（与 settings-key.test.js 的守卫一致） */
const SETTING_KEYS = [
  'userName',
  'pomodoroMinutes',
  'shortBreakMinutes',
  'longBreakMinutes',
  'longBreakEvery',
  'bufferDays',
  'soundEnabled'
];

/**
 * 单个设置项的取值校验与归一（取值范围与 update() 完全一致）。
 * 抽出成独立函数是为了让同步端点（/api/sync/push）在写入设置时复用同一套规则，
 * 而不是复制一份范围表。
 */
function validateValue(key, raw, fallback) {
  if (key === 'userName') return String(raw).slice(0, 40);
  if (key === 'pomodoroMinutes') return intInRange(raw, 1, 180, fallback, '番茄钟长度');
  if (key === 'shortBreakMinutes') return intInRange(raw, 1, 60, fallback, '短休息长度');
  if (key === 'longBreakMinutes') return intInRange(raw, 1, 120, fallback, '长休息长度');
  if (key === 'longBreakEvery') return intInRange(raw, 1, 12, fallback, '长休息间隔');
  if (key === 'bufferDays') return intInRange(raw, 1, 90, fallback, '缓冲区天数');
  if (key === 'soundEnabled') return !!raw;
  throw new rules.RuleError('未知的设置项：' + key);
}

function update(state, body) {
  const s = state.settings;
  const b = body || {};
  if (b.userName !== undefined) s.userName = validateValue('userName', b.userName, s.userName);
  if (b.pomodoroMinutes !== undefined) s.pomodoroMinutes = validateValue('pomodoroMinutes', b.pomodoroMinutes, s.pomodoroMinutes);
  if (b.shortBreakMinutes !== undefined) s.shortBreakMinutes = validateValue('shortBreakMinutes', b.shortBreakMinutes, s.shortBreakMinutes);
  if (b.longBreakMinutes !== undefined) s.longBreakMinutes = validateValue('longBreakMinutes', b.longBreakMinutes, s.longBreakMinutes);
  if (b.longBreakEvery !== undefined) s.longBreakEvery = validateValue('longBreakEvery', b.longBreakEvery, s.longBreakEvery);
  if (b.bufferDays !== undefined) s.bufferDays = validateValue('bufferDays', b.bufferDays, s.bufferDays);
  if (b.soundEnabled !== undefined) s.soundEnabled = validateValue('soundEnabled', b.soundEnabled, s.soundEnabled);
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

module.exports = { get: get, update: update, importState: importState, validateValue: validateValue, SETTING_KEYS: SETTING_KEYS };
