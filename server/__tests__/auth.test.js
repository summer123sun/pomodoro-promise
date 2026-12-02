'use strict';

const test = require('node:test');
const assert = require('node:assert');
const fs = require('node:fs');
const path = require('node:path');
const os = require('node:os');

/**
 * 鉴权契约测试：PP_TOKEN 非空时，/api/* 必须带 Authorization: Bearer <token>。
 * 必须在 require('../index') 之前设置 PP_TOKEN —— config 在模块加载时读取环境变量。
 * 独立数据文件，避免污染真实 data/state.json。
 */
const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), 'pp-auth-test-'));
process.env.PP_DATA_FILE = path.join(tmpDir, 'state.json');
process.env.PP_HOST = '127.0.0.1';
process.env.PP_PORT = '0';
process.env.PP_TOKEN = 'test-token-123';

const server = require('../index');

const TOKEN = 'test-token-123';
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

function call(method, url, body, token) {
  const headers = { 'Content-Type': 'application/json' };
  if (token) headers['Authorization'] = 'Bearer ' + token;
  const opts = { method: method, headers: headers };
  if (body !== undefined) opts.body = JSON.stringify(body);
  return fetch(base + url, opts).then(function (res) {
    return res.text().then(function (text) {
      let data = null;
      try { data = text ? JSON.parse(text) : null; } catch (e) { data = null; }
      return { status: res.status, data: data, raw: text };
    });
  });
}

test('PP_TOKEN 非空时：缺少 Authorization 头 -> 401 未授权', async function () {
  const r = await call('GET', '/api/state');
  assert.strictEqual(r.status, 401);
  assert.strictEqual(r.data.ok, false);
  assert.strictEqual(r.data.error, '未授权');
});

test('PP_TOKEN 非空时：错误的 Bearer token -> 401', async function () {
  const r = await call('GET', '/api/state', undefined, 'wrong-token');
  assert.strictEqual(r.status, 401);
  assert.strictEqual(r.data.ok, false);
  assert.strictEqual(r.data.error, '未授权');
});

test('PP_TOKEN 非空时：正确的 Bearer token -> 200 且返回完整状态', async function () {
  const r = await call('GET', '/api/state', undefined, TOKEN);
  assert.strictEqual(r.status, 200);
  assert.strictEqual(r.data.ok, true);
  assert.ok(r.data.state.settings);
  assert.ok(Array.isArray(r.data.state.activityList));
  assert.ok(r.data.state.today);
});

test('PP_TOKEN 非空时：写操作同样需要鉴权', async function () {
  const no = await call('POST', '/api/activities', { title: '无鉴权', estimate: 1 });
  assert.strictEqual(no.status, 401);
  const yes = await call('POST', '/api/activities', { title: '有鉴权', estimate: 1 }, TOKEN);
  assert.strictEqual(yes.status, 200);
  assert.ok(yes.data.activity.id);
});

test('Authorization 头格式错误（裸 token，无 Bearer 前缀）-> 401', async function () {
  const res = await fetch(base + '/api/state', { headers: { 'Authorization': TOKEN } });
  assert.strictEqual(res.status, 401);
});

test('静态资源不鉴权：首页 / 可直接访问', async function () {
  const res = await fetch(base + '/');
  assert.strictEqual(res.status, 200);
  const text = await res.text();
  assert.ok(text.indexOf('<html') >= 0, '首页应返回 HTML');
});

test('静态资源不鉴权：/styles.css 与 /js/api.js 可直接访问', async function () {
  const css = await fetch(base + '/styles.css');
  assert.strictEqual(css.status, 200, '静态 CSS 不应鉴权');
  assert.ok(css.headers.get('content-type').indexOf('text/css') >= 0);
  const js = await fetch(base + '/js/api.js');
  assert.strictEqual(js.status, 200, '静态 JS 不应鉴权');
  assert.ok(js.headers.get('content-type').indexOf('javascript') >= 0);
});

test('非 /api 路径一律不鉴权（不存在路径仍走静态分支 -> 404 而不是 401）', async function () {
  const res = await fetch(base + '/not-exist-path');
  assert.strictEqual(res.status, 404, '静态分支应返回 404');
});
