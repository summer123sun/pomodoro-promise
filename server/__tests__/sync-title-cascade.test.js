'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

/**
 * SY-09-AC3：离线改活动标题时，今日待办条目的标题必须同步更新，
 * 与在线路径（PATCH /api/activities/:id）产生同一结果。
 */

const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pp-cascade-'));
process.env.PP_DATA_FILE = path.join(tmpDir, 'state.json');
process.env.PP_HOST = '127.0.0.1';
process.env.PP_PORT = '0';

const server = require('../index');

const NEW_TS = '2999-01-01T00:00:00.000Z';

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

function committedTitle(state, id) {
  const entry = (state.today.committed || []).find(function (e) { return e.activityId === id; });
  return entry ? entry.title : null;
}

test('离线改标题：今日待办条目标题随活动一起更新（与在线路径同结果）', async function () {
  const created = await call('POST', '/api/activities', { title: '旧标题', estimate: 1 });
  const id = created.data.activity.id;
  await call('POST', '/api/today/commit', { activityIds: [id] });

  const before = await call('GET', '/api/state');
  assert.strictEqual(committedTitle(before.data.state, id), '旧标题');

  const pushed = await call('POST', '/api/sync/push', {
    baseRev: 0,
    changes: [{
      path: 'activityList/' + id,
      value: { title: '新标题', estimate: 1 },
      updatedAt: NEW_TS,
      fieldUpdatedAt: { title: NEW_TS, estimate: NEW_TS }
    }]
  });
  assert.strictEqual(pushed.status, 200);

  const activity = pushed.data.state.activityList.find(function (x) { return x.id === id; });
  assert.strictEqual(activity.title, '新标题', '活动清单标题应更新');
  assert.strictEqual(committedTitle(pushed.data.state, id), '新标题', '今日待办标题应同步更新');
});

test('在线改标题：今日待办条目标题同样更新（对照口径）', async function () {
  const created = await call('POST', '/api/activities', { title: '在线旧标题', estimate: 1 });
  const id = created.data.activity.id;
  await call('POST', '/api/today/commit', { activityIds: [id] });

  const patched = await call('PATCH', '/api/activities/' + id, { title: '在线新标题' });
  assert.strictEqual(patched.status, 200);
  assert.strictEqual(committedTitle(patched.data.state, id), '在线新标题');
});
