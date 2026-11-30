'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

/** 用独立数据文件跑完整 HTTP 契约，避免污染真实 data/state.json */
const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pp-test-'));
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

test('GET /api/state 返回完整状态', async function () {
  const r = await call('GET', '/api/state');
  assert.strictEqual(r.status, 200);
  assert.strictEqual(r.data.ok, true);
  assert.ok(r.data.state.settings);
  assert.ok(Array.isArray(r.data.state.activityList));
  assert.ok(r.data.state.today);
});

test('POST /api/activities 拒绝小数预估', async function () {
  const r = await call('POST', '/api/activities', { title: '客厅整洁', estimate: 1.5 });
  assert.strictEqual(r.status, 400);
  assert.strictEqual(r.data.ok, false);
  assert.match(r.data.error, /整数/);
});

test('POST /api/activities 预估 > 7 返回拆分提示（不阻断）', async function () {
  const r = await call('POST', '/api/activities', { title: '装修厨房', estimate: 9 });
  assert.strictEqual(r.status, 200);
  assert.ok(r.data.warnings.length > 0);
  assert.match(r.data.warnings[0], /拆/);
});

test('完整流程：建活动 -> 勾选 -> 提交为今日待办 -> 出现方格', async function () {
  const created = await call('POST', '/api/activities', { title: '买烹饪书', estimate: 3 });
  assert.strictEqual(created.status, 200);
  const id = created.data.activity.id;

  const committed = await call('POST', '/api/today/commit', { activityIds: [id] });
  assert.strictEqual(committed.status, 200);
  assert.strictEqual(committed.data.state.today.committed.length, 1);
  assert.strictEqual(committed.data.state.today.committed[0].slots.length, 3);
  assert.ok(committed.data.state.today.committed[0].slots.every(function (s) { return s.kind === 'box'; }));
});

test('POST /api/today/mark 记中断标记且不打断计时', async function () {
  const state = (await call('GET', '/api/state')).data.state;
  const activityId = state.today.committed[0].activityId;
  await call('POST', '/api/today/pick', { activityId: activityId });
  await call('POST', '/api/timer/start', { kind: 'focus', minutes: 25, activityId: activityId });

  const before = (await call('GET', '/api/timer/state')).data;
  const mark = await call('POST', '/api/today/mark', { type: 'internal', title: '想喝水', place: 'today' });
  assert.strictEqual(mark.status, 200);
  assert.strictEqual(mark.data.state.timer.status, 'running', 'R9：中断不得打断计时');
  assert.strictEqual(mark.data.state.today.unplannedUrgent.length, 1);
  assert.strictEqual(mark.data.state.today.committed[0].internalMarks.length, 1);

  const after = (await call('GET', '/api/timer/state')).data;
  assert.strictEqual(after.timer.endsAt, before.timer.endsAt, '结束时间不得改变');
  await call('POST', '/api/timer/stop', { reason: 'void' });
});

test('POST /api/timer/stop 作废：不计数，voidedCount +1', async function () {
  const state = (await call('GET', '/api/state')).data.state;
  const activityId = state.today.committed[0].activityId;
  const before = state.today.pomodorosCompleted;
  const voids = state.timer.voidedCount;

  await call('POST', '/api/timer/start', { kind: 'focus', minutes: 25, activityId: activityId });
  const r = await call('POST', '/api/timer/stop', { reason: 'void' });

  assert.strictEqual(r.data.state.today.pomodorosCompleted, before, '作废不得计数');
  assert.strictEqual(r.data.state.timer.voidedCount, voids + 1);
});

test('POST /api/today/slot 画 X 并触发重估', async function () {
  const state = (await call('GET', '/api/state')).data.state;
  const activityId = state.today.committed[0].activityId;

  await call('POST', '/api/today/slot', { activityId: activityId });
  let s = (await call('GET', '/api/state')).data.state;
  const entry = s.today.committed[0];
  assert.strictEqual(entry.slots.filter(function (x) { return x.filled; }).length, 1);

  // 填满全部方格 -> 触发重估请求（每轮重新取状态，避免用过期快照）
  let after = null;
  for (let i = 0; i < 10; i += 1) {
    s = (await call('GET', '/api/state')).data.state;
    after = s.today.committed[0];
    if (!after.slots.some(function (x) { return !x.filled; })) break;
    await call('POST', '/api/today/slot', { activityId: activityId });
  }
  assert.strictEqual(after.reestimateLevel, 1);
  assert.ok(after.pendingReestimate);
  assert.strictEqual(after.pendingReestimate.next, 'circle');

  // G1：数量 = 二次预估的数目
  const re = await call('POST', '/api/today/slot', { activityId: activityId, reestimateCount: 2 });
  assert.strictEqual(re.data.reestimated, 2);
  assert.strictEqual(re.data.state.today.committed[0].slots.filter(function (x) { return x.kind === 'circle'; }).length, 2);
});

test('POST /api/review 四阶段留痕并置 reviewed', async function () {
  await call('POST', '/api/review', { date: undefined, stage: 'tracked' });
  let r = await call('POST', '/api/review', { stage: 'recorded' });
  assert.strictEqual(r.data.review.stages.recorded, true);
  r = await call('POST', '/api/review', { stage: 'processed' });
  assert.strictEqual(r.data.review.stages.processed, true);
  r = await call('POST', '/api/review', { stage: 'visualized' });
  assert.strictEqual(r.data.review.reviewed, true);
});

test('GET /api/stats 返回鼓-缓冲区-绳子与三项统计', async function () {
  const r = await call('GET', '/api/stats');
  assert.strictEqual(r.status, 200);
  assert.ok(r.data.stats.drumBufferRope);
  assert.ok('drum' in r.data.stats.drumBufferRope);
  assert.ok('buffer' in r.data.stats.drumBufferRope);
  assert.ok('target' in r.data.stats.drumBufferRope);
  assert.ok(typeof r.data.stats.avgDailyPomodoros === 'number');
  assert.ok(typeof r.data.stats.avgPomodorosPerActivity === 'number');
  assert.ok(typeof r.data.stats.avgLeadTimeDays === 'number');
});

test('GET /api/records 返回记录表（日期倒序 + 今日实时行）', async function () {
  const r = await call('GET', '/api/records');
  assert.strictEqual(r.status, 200);
  assert.ok(Array.isArray(r.data.records));
  assert.ok(r.data.today);
  assert.ok('estimateError' in r.data.today);
  assert.ok('reestimates' in r.data.today);
});

test('PUT /api/settings 更新设置并校验范围', async function () {
  const r = await call('PUT', '/api/settings', { pomodoroMinutes: 30, bufferDays: 14 });
  assert.strictEqual(r.status, 200);
  assert.strictEqual(r.data.settings.pomodoroMinutes, 30);
  const bad = await call('PUT', '/api/settings', { pomodoroMinutes: 0 });
  assert.strictEqual(bad.status, 400);
});

test('持久化：原子写（无 .tmp 残留），重启后数据仍在', async function () {
  const file = process.env.PP_DATA_FILE;
  assert.ok(fs.existsSync(file), 'state.json 应存在');
  assert.ok(!fs.existsSync(file + '.tmp'), '不得残留临时文件');
  const parsed = JSON.parse(fs.readFileSync(file, 'utf8'));
  assert.ok(parsed.today);
  assert.ok(Array.isArray(parsed.activityList));

  // 模拟进程重启：清缓存后重新读取
  require('../store').clearCache();
  const reread = JSON.parse(fs.readFileSync(file, 'utf8'));
  assert.strictEqual(reread.settings.pomodoroMinutes, 30, '重启后设置应保留');
  assert.ok(reread.activityList.length > 0, '重启后活动清单应保留');
});

test('POST /api/import 覆盖状态', async function () {
  const payload = {
    version: 1,
    settings: { userName: '测试', pomodoroMinutes: 25, shortBreakMinutes: 5, longBreakMinutes: 20, longBreakEvery: 4, bufferDays: 10, soundEnabled: true },
    activityList: [{ id: 'a_x', title: '导入的活动', estimate: 2, deadline: null, unplanned: false, done: false, doneAt: null, createdAt: '2026-11-30T00:00:00Z', committedOn: null }],
    today: { date: null, committed: [], unplannedUrgent: [], currentActivityId: null, pomodorosCompleted: 0, pomodorosByMinutes: {} },
    records: [],
    timer: { status: 'idle', kind: 'focus', minutes: 25, activityId: null, startedAt: null, endsAt: null, remainingSeconds: 0, voidedCount: 0, settled: null, ringing: false }
  };
  const r = await call('POST', '/api/import', { state: payload });
  assert.strictEqual(r.status, 200);
  assert.strictEqual(r.data.state.settings.userName, '测试');
  assert.strictEqual(r.data.state.activityList.length, 1);
});
