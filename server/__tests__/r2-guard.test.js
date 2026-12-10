'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

const rules = require('../domain/rules');
const timer = require('../domain/timer');

/**
 * R2「单活动专注」的守卫（SPEC §7 R2）：
 * 番茄钟进行中（含暂停）不得切换当前活动；切换只允许发生在响铃 / 计时结束之后。
 * 这是规则级验收条款，服务端与 C# 桌面端两套实现必须同时生效（见 parity 用例 r2-*）。
 */

function freshState() {
  const state = rules.createInitialState();
  state.today.date = rules.localDate();
  return state;
}

function addActivity(state, title) {
  const activity = {
    id: rules.uid('a'), title: title, estimate: 1, deadline: null,
    unplanned: false, done: false, doneAt: null,
    createdAt: rules.nowIso(), committedOn: null
  };
  state.activityList.push(activity);
  return activity;
}

function forceElapsed(state) {
  state.timer.endsAt = new Date(Date.now() - 1000).toISOString();
}

/* ---------------- 领域层 ---------------- */

test('R2 计时进行中：切换当前活动被拒绝，且当前活动与计时绑定都不变', function () {
  const state = freshState();
  const a = addActivity(state, '活动A');
  const b = addActivity(state, '活动B');
  rules.commitActivities(state, [a.id, b.id]);
  rules.pickActivity(state, a.id);

  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: a.id });
  assert.strictEqual(state.timer.status, 'running');

  assert.throws(function () { rules.pickActivity(state, b.id); }, /番茄钟进行中/);
  assert.strictEqual(state.today.currentActivityId, a.id, '当前活动不应被切换');
  assert.strictEqual(state.timer.activityId, a.id, '计时绑定的活动不应变化');
});

test('R2 暂停中同样禁止切换', function () {
  const state = freshState();
  const a = addActivity(state, '活动A');
  const b = addActivity(state, '活动B');
  rules.commitActivities(state, [a.id, b.id]);
  rules.pickActivity(state, a.id);

  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: a.id });
  timer.pauseTimer(state);
  assert.strictEqual(state.timer.status, 'paused');

  assert.throws(function () { rules.pickActivity(state, b.id); }, /番茄钟进行中/);
  assert.strictEqual(state.today.currentActivityId, a.id);
});

test('R2 钟走完（响铃）之后允许切换', function () {
  const state = freshState();
  const a = addActivity(state, '活动A');
  const b = addActivity(state, '活动B');
  rules.commitActivities(state, [a.id, b.id]);
  rules.pickActivity(state, a.id);

  timer.startTimer(state, { kind: 'focus', minutes: 25, activityId: a.id });
  forceElapsed(state);
  timer.settleIfDue(state);
  assert.strictEqual(state.timer.status, 'idle');
  assert.strictEqual(state.timer.ringing, true);

  rules.pickActivity(state, b.id);
  assert.strictEqual(state.today.currentActivityId, b.id, '响铃后应当允许切换');
});

test('R2 空闲状态下切换不受影响（不误伤）', function () {
  const state = freshState();
  const a = addActivity(state, '活动A');
  const b = addActivity(state, '活动B');
  rules.commitActivities(state, [a.id, b.id]);
  rules.pickActivity(state, a.id);
  rules.pickActivity(state, b.id);
  assert.strictEqual(state.today.currentActivityId, b.id);
});

/* ---------------- HTTP 契约 ---------------- */

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pp-r2-'));
process.env.PP_DATA_FILE = path.join(tmpDir, 'state.json');
process.env.PP_HOST = '127.0.0.1';
process.env.PP_PORT = '0';

const server = require('../index');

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

test('R2 HTTP：POST /api/today/pick 在计时中返回 400，结束计时后返回 200', async function () {
  const a = (await call('POST', '/api/activities', { title: '活动A', estimate: 1 })).data.activity;
  const b = (await call('POST', '/api/activities', { title: '活动B', estimate: 1 })).data.activity;
  await call('POST', '/api/today/commit', { activityIds: [a.id, b.id] });
  const pickA = await call('POST', '/api/today/pick', { activityId: a.id });
  assert.strictEqual(pickA.status, 200);

  const start = await call('POST', '/api/timer/start', { kind: 'focus', minutes: 25, activityId: a.id });
  assert.strictEqual(start.status, 200);

  const denied = await call('POST', '/api/today/pick', { activityId: b.id });
  assert.strictEqual(denied.status, 400, '计时中切换必须被服务端拒绝');
  assert.match(String(denied.data.error), /番茄钟进行中/);

  const mid = await call('GET', '/api/state');
  assert.strictEqual(mid.data.state.today.currentActivityId, a.id, '当前活动不应被切换');

  await call('POST', '/api/timer/stop', {});
  const allowed = await call('POST', '/api/today/pick', { activityId: b.id });
  assert.strictEqual(allowed.status, 200, '计时结束后应当允许切换');
  const after = await call('GET', '/api/state');
  assert.strictEqual(after.data.state.today.currentActivityId, b.id);
});
