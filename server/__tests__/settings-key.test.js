'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

/**
 * 守卫：设置项键名一致性 + R10 软提示端到端。
 *
 * 背景：SPEC §6 规定番茄钟时长键为 settings.pomodoroMinutes。
 * 这一组用例把「键名不得漂移」和「R10 软提示真的能触发」钉死——
 * 键名一旦写错（例如多一个字母），Web 设置页会显示 undefined、
 * R10 的日均产能软提示会静默失效，而这类问题不会让任何流程报错。
 */

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pp-key-'));
process.env.PP_DATA_FILE = path.join(tmpDir, 'state.json');
process.env.PP_HOST = '127.0.0.1';
process.env.PP_PORT = '0';

const rules = require('../domain/rules');
const server = require('../index');

/** §6 约定的设置项键集合：多一个、少一个、拼错一个都会让本用例失败 */
const EXPECTED_SETTING_KEYS = [
  'bufferDays',
  'longBreakEvery',
  'longBreakMinutes',
  'pomodoroMinutes',
  'shortBreakMinutes',
  'soundEnabled',
  'userName'
];

let base = '';
let httpServer = null;

test.before(function () {
  return new Promise(function (resolve) {
    httpServer = server.createServer();
    httpServer.listen(0, '127.0.0.1', function () {
      base = 'http://127.0.0.1:' + httpServer.address().port;
      resolve();
    });
  });
});

test.after(function () {
  return new Promise(function (resolve) {
    httpServer.close(function () {
      try { fs.rmSync(tmpDir, { recursive: true, force: true }); } catch (e) { /* ignore */ }
      resolve();
    });
  });
});

function call(method, url, body) {
  const opts = { method: method, headers: { 'Content-Type': 'application/json' } };
  if (body !== undefined) opts.body = JSON.stringify(body);
  return fetch(base + url, opts).then(function (res) {
    return res.json().then(function (data) { return { status: res.status, data: data }; });
  });
}

function blankTimer() {
  return { status: 'idle', kind: 'focus', minutes: 25, activityId: null, startedAt: null, endsAt: null, remainingSeconds: 0, voidedCount: 0, settled: null, ringing: false };
}

test('初始状态的设置项键集合与 §6 完全一致（键名漂移守卫）', function () {
  const s = rules.createInitialState();
  assert.deepStrictEqual(Object.keys(s.settings).sort(), EXPECTED_SETTING_KEYS);
  assert.strictEqual(s.settings.pomodoroMinutes, 25);
});

test('GET /api/settings 返回规范键与正确值（Web 设置页不会读到 undefined）', async function () {
  const r = await call('GET', '/api/settings');
  assert.strictEqual(r.status, 200);
  assert.deepStrictEqual(Object.keys(r.data.settings).sort(), EXPECTED_SETTING_KEYS);
  assert.strictEqual(r.data.settings.pomodoroMinutes, 25);
});

test('PUT /api/settings 写入的键与初始状态一致（保存后不产生第二个变体键）', async function () {
  const r = await call('PUT', '/api/settings', { pomodoroMinutes: 30, bufferDays: 12 });
  assert.strictEqual(r.status, 200);
  assert.deepStrictEqual(Object.keys(r.data.settings).sort(), EXPECTED_SETTING_KEYS);
  assert.strictEqual(r.data.settings.pomodoroMinutes, 30);

  const again = await call('GET', '/api/settings');
  assert.strictEqual(again.data.settings.pomodoroMinutes, 30);
  assert.deepStrictEqual(Object.keys(again.data.settings).sort(), EXPECTED_SETTING_KEYS);
});

test('R10「超过日均产能」软提示端到端触发（回归：静默失效不报错）', async function () {
  const records = [];
  for (let i = 1; i <= 3; i += 1) {
    const d = new Date();
    d.setDate(d.getDate() - i);
    records.push({
      date: rules.localDate(d),
      pomodoros: 2,
      estimateError: 0,
      reestimates: 0,
      reviewed: true,
      stages: { tracked: true, recorded: true, processed: true, visualized: true }
    });
  }
  const imp = await call('POST', '/api/import', {
    state: {
      version: 1,
      settings: { userName: '', pomodoroMinutes: 25, shortBreakMinutes: 5, longBreakMinutes: 20, longBreakEvery: 4, bufferDays: 10, soundEnabled: true },
      activityList: [],
      today: { date: rules.localDate(), committed: [], unplannedUrgent: [], currentActivityId: null, pomodorosCompleted: 0, pomodorosByMinutes: {} },
      records: records,
      timer: blankTimer()
    }
  });
  assert.strictEqual(imp.status, 200);

  const created = await call('POST', '/api/activities', { title: '大任务', estimate: 7 });
  assert.strictEqual(created.status, 200);

  const commit = await call('POST', '/api/today/commit', { activityIds: [created.data.activity.id] });
  assert.strictEqual(commit.status, 200);
  assert.ok(Array.isArray(commit.data.warnings), 'warnings 应为数组');
  assert.ok(
    commit.data.warnings.some(function (w) { return w.indexOf('日均产能') >= 0; }),
    'R10 软提示应当触发，实际 warnings=' + JSON.stringify(commit.data.warnings)
  );
});
