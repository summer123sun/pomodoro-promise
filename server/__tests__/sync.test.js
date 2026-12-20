'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

/** 同步端点契约 + 字段级 LWW 的全分支（SPEC §14.4 / §14.6） */
const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pp-sync-'));
process.env.PP_DATA_FILE = path.join(tmpDir, 'state.json');
process.env.PP_HOST = '127.0.0.1';
process.env.PP_PORT = '0';

const server = require('../index');
const log = require('../sync/log');
const entities = require('../sync/entities');
const merge = require('../sync/merge');
const stamp = require('../sync/stamp');
const syncApi = require('../api/sync');

let base = '';
let httpServer = null;

const OLD_TS = '2000-01-01T00:00:00.000Z';
const NEW_TS = '2999-01-01T00:00:00.000Z';
const LATER_TS = '2999-06-01T00:00:00.000Z';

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

function pushChange(changes) {
  return call('POST', '/api/sync/push', { baseRev: 0, changes: changes });
}

function serverMeta(path) {
  return call('GET', '/api/sync/state').then(function (r) {
    return r.data.state.sync.meta[path] || null;
  });
}

/* ---------------- 端点契约 ---------------- */

test('GET /api/sync/state 返回 { ok, rev, state }', async function () {
  const r = await call('GET', '/api/sync/state');
  assert.strictEqual(r.status, 200);
  assert.strictEqual(r.data.ok, true);
  assert.strictEqual(typeof r.data.rev, 'number');
  assert.ok(r.data.state.settings);
  assert.ok(r.data.state.sync);
  assert.strictEqual(typeof r.data.state.sync.rev, 'number');
});

test('GET /api/sync/changes?since=0 返回变更数组与 hasMore/truncated', async function () {
  const r = await call('GET', '/api/sync/changes?since=0');
  assert.strictEqual(r.status, 200);
  assert.strictEqual(r.data.ok, true);
  assert.ok(Array.isArray(r.data.changes));
  assert.strictEqual(typeof r.data.hasMore, 'boolean');
  assert.strictEqual(typeof r.data.truncated, 'boolean');
  for (const c of r.data.changes) {
    assert.strictEqual(typeof c.path, 'string');
    assert.ok('value' in c);
    assert.strictEqual(typeof c.updatedAt, 'string');
    assert.ok(c.fieldUpdatedAt && typeof c.fieldUpdatedAt === 'object');
    assert.strictEqual(typeof c.rev, 'number');
  }
});

test('服务端每次写入 rev +1，且变更日志按 rev 升序', async function () {
  const before = await call('GET', '/api/sync/state');
  const revBefore = before.data.rev;
  await call('POST', '/api/activities', { title: '触发一次写入', estimate: 1 });
  const after = await call('GET', '/api/sync/state');
  assert.strictEqual(after.data.rev, revBefore + 1, '一次写入 rev 只 +1');

  const ch = await call('GET', '/api/sync/changes?since=0');
  const revs = ch.data.changes.map(function (c) { return c.rev; });
  for (let i = 1; i < revs.length; i++) {
    assert.ok(revs[i] >= revs[i - 1], '变更日志必须按 rev 升序');
  }
});

/* ---------------- LWW 各分支 ---------------- */

test('LWW：客户端时间戳更晚 -> 取客户端的值', async function () {
  const r = await pushChange([
    { path: 'settings/pomodoroMinutes', value: { pomodoroMinutes: 30 }, updatedAt: NEW_TS, fieldUpdatedAt: { pomodoroMinutes: NEW_TS } }
  ]);
  assert.strictEqual(r.status, 200);
  assert.deepStrictEqual(r.data.merged, ['settings/pomodoroMinutes']);
  assert.strictEqual(r.data.state.settings.pomodoroMinutes, 30);
  assert.deepStrictEqual(r.data.conflicts, []);
});

test('LWW：时间戳相等 -> 以服务端为准，并记录冲突', async function () {
  const meta = await serverMeta('settings/pomodoroMinutes');
  const ts = meta.fieldUpdatedAt.pomodoroMinutes;
  const r = await pushChange([
    { path: 'settings/pomodoroMinutes', value: { pomodoroMinutes: 44 }, updatedAt: ts, fieldUpdatedAt: { pomodoroMinutes: ts } }
  ]);
  assert.strictEqual(r.data.state.settings.pomodoroMinutes, 30, '相等时服务端值保持不变');
  assert.strictEqual(r.data.conflicts.length, 1);
  assert.strictEqual(r.data.conflicts[0].field, 'pomodoroMinutes');
  assert.strictEqual(r.data.conflicts[0].path, 'settings/pomodoroMinutes');
});

test('LWW：缺失字段时间戳 -> 以服务端为准，并记录冲突', async function () {
  const r = await pushChange([
    { path: 'settings/bufferDays', value: { bufferDays: 20 }, updatedAt: NEW_TS, fieldUpdatedAt: {} }
  ]);
  assert.strictEqual(r.data.state.settings.bufferDays, 10, '缺失时间戳时服务端值保持不变');
  assert.strictEqual(r.data.conflicts.length, 1);
  assert.strictEqual(r.data.conflicts[0].clientTs, null, '客户端没有提供字段时间戳');
  assert.strictEqual(typeof r.data.conflicts[0].serverTs, 'string');
});

test('LWW：字段只在客户端出现 -> 视为客户端新增，取客户端的值', async function () {
  const r = await pushChange([
    { path: 'settings/userName', value: { userName: '小夏' }, updatedAt: NEW_TS, fieldUpdatedAt: { userName: NEW_TS } }
  ]);
  assert.strictEqual(r.data.state.settings.userName, '小夏');
});

test('LWW：settings 按字段裁决，改一个键不影响另一个键', async function () {
  const r = await pushChange([
    { path: 'settings/shortBreakMinutes', value: { shortBreakMinutes: 7 }, updatedAt: NEW_TS, fieldUpdatedAt: { shortBreakMinutes: NEW_TS } }
  ]);
  assert.strictEqual(r.data.state.settings.shortBreakMinutes, 7);
  assert.strictEqual(r.data.state.settings.pomodoroMinutes, 30, '另一个键不应被影响');
  assert.strictEqual(r.data.state.settings.bufferDays, 10);
});

test('LWW：客户端新增实体 -> 记入 applied 并写入状态', async function () {
  const value = { id: 'a_push1', title: '客户端新增的活动', estimate: 2, deadline: null, unplanned: false, done: false, doneAt: null, createdAt: OLD_TS, committedOn: null };
  const r = await pushChange([
    { path: 'activityList/a_push1', value: value, updatedAt: NEW_TS, fieldUpdatedAt: { title: NEW_TS, estimate: NEW_TS } }
  ]);
  assert.deepStrictEqual(r.data.applied, ['activityList/a_push1']);
  const found = r.data.state.activityList.find(function (a) { return a.id === 'a_push1'; });
  assert.ok(found);
  assert.strictEqual(found.title, '客户端新增的活动');
  assert.strictEqual(found.estimate, 2);
});

test('LWW：客户端删除实体且时间戳更晚 -> 删除生效', async function () {
  const r = await pushChange([
    { path: 'activityList/a_push1', value: null, updatedAt: LATER_TS, fieldUpdatedAt: {} }
  ]);
  const found = r.data.state.activityList.find(function (a) { return a.id === 'a_push1'; });
  assert.strictEqual(found, undefined, '实体应被删除');
});

test('LWW：删除时间戳更早 -> 保持服务端值并记 delete 冲突', async function () {
  const created = await call('POST', '/api/activities', { title: '删除冲突用活动', estimate: 1 });
  const id = created.data.activity.id;
  const meta = await serverMeta('activityList/' + id);
  const ts = meta.fieldUpdatedAt.title;
  const r = await pushChange([
    { path: 'activityList/' + id, value: null, updatedAt: ts, fieldUpdatedAt: {} }
  ]);
  const found = r.data.state.activityList.find(function (a) { return a.id === id; });
  assert.ok(found, '实体应保留');
  assert.strictEqual(r.data.conflicts.length, 1);
  assert.strictEqual(r.data.conflicts[0].type, 'delete');
});

test('LWW：客户端改一个字段不影响同一实体的其它字段', async function () {
  const created = await call('POST', '/api/activities', { title: '原标题', estimate: 3 });
  const id = created.data.activity.id;
  const r = await pushChange([
    {
      path: 'activityList/' + id,
      value: { id: id, title: '新标题', estimate: 3, deadline: null, unplanned: false, done: false, doneAt: null, createdAt: OLD_TS, committedOn: null },
      updatedAt: NEW_TS,
      fieldUpdatedAt: { title: NEW_TS }
    }
  ]);
  const found = r.data.state.activityList.find(function (a) { return a.id === id; });
  assert.strictEqual(found.title, '新标题');
  assert.strictEqual(found.estimate, 3);
});

/* ---------------- 规则校验与冲突记录 ---------------- */

test('push 在服务端做规则校验：小数预估被拒绝并回报错误', async function () {
  const value = { id: 'a_bad', title: '非法预估', estimate: 1.5, deadline: null, unplanned: false, done: false, doneAt: null, createdAt: OLD_TS, committedOn: null };
  const r = await pushChange([
    { path: 'activityList/a_bad', value: value, updatedAt: NEW_TS, fieldUpdatedAt: { estimate: NEW_TS } }
  ]);
  assert.strictEqual(r.data.errors.length, 1);
  assert.match(r.data.errors[0].error, /整数/);
  const found = r.data.state.activityList.find(function (a) { return a.id === 'a_bad'; });
  assert.strictEqual(found, undefined, '被拒绝的实体不得写入');
});

test('push 拒绝未知实体路径', async function () {
  const r = await pushChange([{ path: 'nope/x', value: { a: 1 }, updatedAt: NEW_TS, fieldUpdatedAt: {} }]);
  assert.strictEqual(r.data.errors.length, 1);
  assert.match(r.data.errors[0].error, /未知的实体路径/);
});

test('冲突被记入 sync.conflicts（只记录，不阻塞同步）', async function () {
  const meta = await serverMeta('settings/longBreakMinutes');
  const ts = meta.fieldUpdatedAt.longBreakMinutes;
  await pushChange([
    { path: 'settings/longBreakMinutes', value: { longBreakMinutes: 33 }, updatedAt: ts, fieldUpdatedAt: { longBreakMinutes: ts } }
  ]);
  const r = await call('GET', '/api/sync/state');
  const conflicts = r.data.state.sync.conflicts;
  assert.ok(Array.isArray(conflicts));
  assert.ok(conflicts.length > 0);
  const hit = conflicts.find(function (c) { return c.path === 'settings/longBreakMinutes'; });
  assert.ok(hit, '冲突记录里应有该字段');
  assert.ok('serverTs' in hit && 'clientTs' in hit);
});

/* ---------------- 变更日志裁剪 ---------------- */

test('变更日志按 500 条裁剪（并记录 logMinRev）', function () {
  const state = { sync: log.emptySync('2026-12-06T00:00:00.000Z') };
  const changes = [];
  for (let i = 0; i < 620; i++) {
    changes.push({ path: 'settings/pomodoroMinutes', value: { pomodoroMinutes: 25 }, updatedAt: '2026-12-06T00:00:0' + (i % 10) + '.000Z', fieldUpdatedAt: { pomodoroMinutes: '2026-12-06T00:00:00.000Z' } });
  }
  log.appendChanges(state, changes, '2026-12-06T00:00:00.000Z');
  assert.strictEqual(state.sync.log.length, 500, '日志必须裁剪到 500 条');
  assert.strictEqual(state.sync.rev, 1, '一次追加只 +1');
  assert.ok(state.sync.logMinRev > 0, '被裁掉的条目必须留下 logMinRev');
});

test('since 早于 logMinRev 时 changes 标记 truncated', async function () {
  const r = await call('GET', '/api/sync/changes?since=0');
  // 单测里没有真的写满 500 条，这里只验证字段契约；裁剪语义由上面的单测覆盖
  assert.strictEqual(typeof r.data.truncated, 'boolean');
});

/* ---------------- 迁移语义 ---------------- */

test('迁移语义：旧状态（无 fieldUpdatedAt）加载后由服务端补齐时间戳', function () {
  const legacy = {
    version: 1,
    settings: { userName: '旧用户', pomodoroMinutes: 25, shortBreakMinutes: 5, longBreakMinutes: 20, longBreakEvery: 4, bufferDays: 10, soundEnabled: true },
    activityList: [{ id: 'a_legacy', title: '旧活动', estimate: 1, deadline: null, unplanned: false, done: false, doneAt: null, createdAt: OLD_TS, committedOn: null }],
    today: { date: '2026-12-06', committed: [], unplannedUrgent: [], currentActivityId: null, pomodorosCompleted: 0, pomodorosByMinutes: {} },
    records: [],
    timer: { status: 'idle', kind: 'focus', minutes: 25, activityId: null, startedAt: null, endsAt: null, remainingSeconds: 0, voidedCount: 0, settled: null, ringing: false }
  };
  const changed = log.ensureSync(legacy, '2026-12-06T00:00:00.000Z');
  assert.strictEqual(changed, true, '旧状态应被补齐');
  const meta = legacy.sync.meta['activityList/a_legacy'];
  assert.ok(meta, '旧实体应被补齐元数据');
  assert.strictEqual(meta.fieldUpdatedAt.title, '2026-12-06T00:00:00.000Z');
  assert.strictEqual(meta.fieldUpdatedAt.estimate, '2026-12-06T00:00:00.000Z');
  const settingsMeta = legacy.sync.meta['settings/pomodoroMinutes'];
  assert.strictEqual(settingsMeta.fieldUpdatedAt.pomodoroMinutes, '2026-12-06T00:00:00.000Z');
  // 第二次调用不应再改动（幂等）
  const again = log.ensureSync(legacy, '2026-12-07T00:00:00.000Z');
  assert.strictEqual(again, false, '已补齐的状态不应再次被改写');
  assert.strictEqual(legacy.sync.meta['activityList/a_legacy'].fieldUpdatedAt.title, '2026-12-06T00:00:00.000Z');
});

test('迁移语义：客户端更早的改动不覆盖服务端现有值（服务端优先）', function () {
  const server = { value: { title: '服务端标题' }, updatedAt: '2026-12-06T00:00:00.000Z', fieldUpdatedAt: { title: '2026-12-06T00:00:00.000Z' } };
  const client = { value: { title: '客户端旧标题' }, updatedAt: OLD_TS, fieldUpdatedAt: { title: OLD_TS } };
  const res = merge.mergeEntity(server, client);
  assert.strictEqual(res.value.title, '服务端标题');
  assert.strictEqual(res.conflicts.length, 1);
});

/* ---------------- 纯函数：抽取 / 差分 ---------------- */

test('实体抽取：path 形如 activityList/a_x、settings/pomodoroMinutes、today/committed/a_x', function () {
  const state = {
    settings: { pomodoroMinutes: 25, userName: 'x' },
    activityList: [{ id: 'a_x', title: 'T', estimate: 1 }],
    today: { date: '2026-12-06', committed: [{ activityId: 'a_x', title: 'T', slots: [] }], unplannedUrgent: [{ id: 'u_1', title: 'U' }], currentActivityId: 'a_x', pomodorosCompleted: 1, pomodorosByMinutes: {} },
    records: [{ date: '2026-12-06', pomodoros: 1 }],
    sync: { rev: 1, updatedAt: null, meta: {}, log: [], logMinRev: 0, conflicts: [] }
  };
  const ents = entities.extractEntities(state);
  assert.ok(ents['activityList/a_x']);
  assert.ok(ents['settings/pomodoroMinutes']);
  assert.ok(ents['today/committed/a_x']);
  assert.ok(ents['today/unplannedUrgent/u_1']);
  assert.ok(ents['records/2026-12-06']);
  assert.ok(ents['today/currentActivityId']);
  assert.strictEqual(ents['settings/pomodoroMinutes'].value.pomodoroMinutes, 25);
  assert.strictEqual(ents['activityList/a_x'].value.id, 'a_x');
});

test('差分捕获：字段变化才盖章；实体新增与消失分别记为新增与删除', function () {
  const before = {
    settings: { pomodoroMinutes: 25 },
    activityList: [{ id: 'a_1', title: '旧' }],
    today: { date: '2026-12-06', committed: [], unplannedUrgent: [], currentActivityId: null, pomodorosCompleted: 0, pomodorosByMinutes: {} },
    records: []
  };
  const after = JSON.parse(JSON.stringify(before));
  after.settings.pomodoroMinutes = 30;
  after.activityList.push({ id: 'a_2', title: '新' });
  after.activityList = after.activityList.filter(function (a) { return a.id !== 'a_1'; });

  const res = stamp.stampDiff(before, after, '2026-12-06T00:00:00.000Z');
  const byPath = {};
  res.changes.forEach(function (c) { byPath[c.path] = c; });
  assert.ok(byPath['settings/pomodoroMinutes']);
  assert.strictEqual(byPath['settings/pomodoroMinutes'].value.pomodoroMinutes, 30);
  assert.strictEqual(byPath['settings/pomodoroMinutes'].fieldUpdatedAt.pomodoroMinutes, '2026-12-06T00:00:00.000Z');
  assert.ok(byPath['activityList/a_2'], '新增实体应有变更记录');
  assert.strictEqual(byPath['activityList/a_2'].value.title, '新');
  assert.ok(byPath['activityList/a_1'], '消失实体应有变更记录');
  assert.strictEqual(byPath['activityList/a_1'].value, null);
});

test('差分捕获：没变化的字段不应重新盖章（否则会盖掉客户端的时间戳）', function () {
  const before = { settings: { pomodoroMinutes: 25 }, activityList: [], today: { date: '2026-12-06', committed: [], unplannedUrgent: [], currentActivityId: null, pomodorosCompleted: 0, pomodorosByMinutes: {} }, records: [] };
  const after = JSON.parse(JSON.stringify(before));
  const res = stamp.stampDiff(before, after, '2026-12-06T00:00:00.000Z');
  assert.strictEqual(res.changes.length, 0, '无变化不应产生变更记录');
});

test('LWW 纯函数：更晚者胜 / 相等取服务端 / 缺失取服务端', function () {
  const a = { value: { title: 'A', estimate: 1 }, updatedAt: '2026-01-01T00:00:00.000Z', fieldUpdatedAt: { title: '2026-01-01T00:00:00.000Z', estimate: '2026-01-01T00:00:00.000Z' } };
  const b = { value: { title: 'B', estimate: 2 }, updatedAt: '2026-02-01T00:00:00.000Z', fieldUpdatedAt: { title: '2026-02-01T00:00:00.000Z', estimate: '2026-02-01T00:00:00.000Z' } };
  const newer = merge.mergeEntity(a, b);
  assert.strictEqual(newer.value.title, 'B');
  assert.strictEqual(newer.value.estimate, 2);
  assert.strictEqual(newer.conflicts.length, 0);

  const same = merge.mergeEntity(a, { value: { title: 'B', estimate: 2 }, updatedAt: a.updatedAt, fieldUpdatedAt: a.fieldUpdatedAt });
  assert.strictEqual(same.value.title, 'A');
  assert.strictEqual(same.conflicts.length, 2);

  const missing = merge.mergeEntity(a, { value: { title: 'B', estimate: 2 }, updatedAt: null, fieldUpdatedAt: {} });
  assert.strictEqual(missing.value.title, 'A');
  assert.strictEqual(missing.conflicts.length, 2);
});

test('深比较：键序无关，嵌套结构 / 数组 / 数字边界与 canonical 口径一致', function () {
  assert.strictEqual(entities.deepEqual({ a: 1, b: { c: [1, 2] } }, { b: { c: [1, 2] }, a: 1 }), true);
  assert.strictEqual(entities.deepEqual({ a: 1 }, { a: 2 }), false);
  assert.strictEqual(entities.deepEqual([1, { x: 'a' }], [1, { x: 'b' }]), false);
  assert.strictEqual(entities.deepEqual({ a: null }, { a: undefined }), true);
  assert.strictEqual(entities.deepEqual({ a: 1 }, { a: 1, b: undefined }), false);
  assert.strictEqual(entities.deepEqual(NaN, NaN), true);
  assert.strictEqual(entities.deepEqual(0, -0), true);
  assert.deepStrictEqual(entities.sortedUnionKeys({ b: 1, a: 2 }, { c: 3, a: 4 }), ['a', 'b', 'c']);
});

test('变更日志增量拉取：二分定位起点，分页 / hasMore / truncated 语义不变', function () {
  const entries = [];
  for (let rev = 1; rev <= 10; rev++) {
    entries.push({ path: 'settings/userName', value: { userName: 'u' + rev }, updatedAt: OLD_TS, fieldUpdatedAt: {}, rev: rev });
  }
  const state = { sync: { rev: 10, updatedAt: null, meta: {}, log: entries, logMinRev: 0, conflicts: [] } };
  const page1 = syncApi.getChanges(state, { since: 3, limit: 4 });
  assert.deepStrictEqual(page1.changes.map(function (c) { return c.rev; }), [4, 5, 6, 7]);
  assert.strictEqual(page1.hasMore, true);
  assert.strictEqual(page1.truncated, false);
  const page2 = syncApi.getChanges(state, { since: 7, limit: 4 });
  assert.deepStrictEqual(page2.changes.map(function (c) { return c.rev; }), [8, 9, 10]);
  assert.strictEqual(page2.hasMore, false);
  const empty = syncApi.getChanges(state, { since: 10, limit: 4 });
  assert.deepStrictEqual(empty.changes, []);
  assert.strictEqual(empty.hasMore, false);
  const trunc = syncApi.getChanges({ sync: { rev: 10, log: entries, logMinRev: 9 } }, { since: 2, limit: 2 });
  assert.strictEqual(trunc.truncated, true);
  assert.strictEqual(trunc.hasMore, true);
  assert.deepStrictEqual(trunc.changes.map(function (c) { return c.rev; }), [3, 4]);
  // 同一 rev 的多条变更（同一次追加）必须全部命中
  const dupEntries = [{ rev: 1 }, { rev: 2 }, { rev: 2 }, { rev: 3 }];
  const dupState = { sync: { rev: 3, log: dupEntries, logMinRev: 0 } };
  assert.deepStrictEqual(syncApi.getChanges(dupState, { since: 1 }).changes.map(function (c) { return c.rev; }), [2, 2, 3]);
  assert.deepStrictEqual(syncApi.getChanges(dupState, { since: 2 }).changes.map(function (c) { return c.rev; }), [3]);
});
