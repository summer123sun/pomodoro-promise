'use strict';

/**
 * Pomodoro Promise —— HTTP 服务入口 + 路由分发。
 * 只用 Node 标准库（node:http / node:fs），零第三方依赖。
 */

const http = require('node:http');
const fs = require('node:fs');
const path = require('node:path');

const config = require('./config');
const store = require('./store');
const rules = require('./domain/rules');
const timer = require('./domain/timer');
const activitiesApi = require('./api/activities');
const todayApi = require('./api/today');
const timerApi = require('./api/timer');
const recordsApi = require('./api/records');
const settingsApi = require('./api/settings');
const syncApi = require('./api/sync');
const common = require('./api/_common');
const entities = require('./sync/entities');
const stamp = require('./sync/stamp');
const log = require('./sync/log');

const MIME = {
  '.html': 'text/html; charset=utf-8',
  '.css': 'text/css; charset=utf-8',
  '.js': 'text/javascript; charset=utf-8',
  '.json': 'application/json; charset=utf-8',
  '.svg': 'image/svg+xml',
  '.png': 'image/png',
  '.ico': 'image/x-icon'
};

/**
 * 变更捕获（SPEC §14.7）：写后差分 -> 给变化字段盖服务端时钟时间戳 -> rev +1 -> 追加变更日志。
 * 既有端点的业务语义不变，只是多记一份账。
 */
function captureChanges(beforeEnts, state) {
  const now = rules.nowIso();
  const stamped = stamp.diffEnvelopes(beforeEnts, entities.extractEntities(state), now);
  log.appendChanges(state, stamped.changes, now);
  return stamped;
}

/** 读取状态 -> 惰性日切 -> 惰性结算（任何读请求都会推进计时） */
function readState() {
  let state = store.load();
  if (!state) {
    state = rules.createInitialState();
    log.ensureSync(state, rules.nowIso());
    store.save(state);
    return state;
  }
  const beforeEnts = entities.extractEntities(state);
  let dirty = false;
  if (rules.ensureCurrentDay(state)) dirty = true;
  if (timer.settleIfDue(state)) dirty = true;
  if (log.ensureSync(state, rules.nowIso())) dirty = true;
  if (dirty) {
    captureChanges(beforeEnts, state);
    store.save(state);
  }
  return state;
}

/** 写操作：读取 -> 执行 -> 落盘（原子写） -> 返回完整新状态 */
function withState(fn, options) {
  const state = readState();
  const opts = options || {};
  const beforeEnts = opts.noCapture ? null : entities.extractEntities(state);
  let result;
  try {
    result = fn(state);
  } catch (err) {
    return common.fail(err);
  }
  rules.refreshTodayRecord(state);
  if (!opts.noCapture) captureChanges(beforeEnts, state);
  store.save(state);
  return result;
}

function sendJson(res, status, payload) {
  const body = JSON.stringify(payload);
  res.writeHead(status, {
    'Content-Type': 'application/json; charset=utf-8',
    'Content-Length': Buffer.byteLength(body)
  });
  res.end(body);
}

function sendError(res, err) {
  const payload = common.fail(err);
  sendJson(res, payload.status || 400, payload);
}

function readBody(req) {
  return new Promise(function (resolve, reject) {
    let raw = '';
    req.on('data', function (chunk) {
      raw += chunk;
      if (raw.length > 1024 * 512) { reject(new Error('请求体过大')); req.destroy(); }
    });
    req.on('end', function () {
      if (!raw.trim()) return resolve({});
      try { resolve(JSON.parse(raw)); } catch (e) { reject(new Error('请求体不是合法 JSON')); }
    });
    req.on('error', reject);
  });
}

function serveStatic(req, res, pathname) {
  if (pathname === '/favicon.ico') {
    // 不提供 favicon 文件，返回 204 以免浏览器控制台出现 404（DoD 1 要求无控制台报错）
    res.writeHead(204);
    res.end();
    return;
  }
  let rel = pathname === '/' ? 'index.html' : pathname.replace(/^\/+/, '');
  if (rel === 'index.html') rel = 'index.html';
  else if (rel.indexOf('public/') === 0) rel = rel;
  else rel = path.join('public', rel);
  const full = path.resolve(config.rootDir, rel);
  if (full !== config.rootDir && full.indexOf(config.rootDir + path.sep) !== 0) {
    sendJson(res, 403, { ok: false, error: '禁止访问' });
    return;
  }
  fs.stat(full, function (err, st) {
    if (err || !st.isFile()) {
      sendJson(res, 404, { ok: false, error: '页面不存在' });
      return;
    }
    const type = MIME[path.extname(full).toLowerCase()] || 'application/octet-stream';
    res.writeHead(200, { 'Content-Type': type, 'Cache-Control': 'no-cache' });
    fs.createReadStream(full).pipe(res);
  });
}

const ROUTES = [
  { method: 'GET', pattern: /^\/api\/state$/, handler: function (state) { return common.ok(state); } },
  { method: 'GET', pattern: /^\/api\/settings$/, handler: function (state) { return settingsApi.get(state); } },
  { method: 'PUT', pattern: /^\/api\/settings$/, handler: function (state, body) { return settingsApi.update(state, body); } },
  { method: 'GET', pattern: /^\/api\/activities$/, handler: function (state) { return activitiesApi.list(state); } },
  { method: 'POST', pattern: /^\/api\/activities$/, handler: function (state, body) { return activitiesApi.create(state, body); } },
  { method: 'PATCH', pattern: /^\/api\/activities\/([^/]+)$/, handler: function (state, body, m) { return activitiesApi.update(state, m[1], body); } },
  { method: 'DELETE', pattern: /^\/api\/activities\/([^/]+)$/, handler: function (state, body, m) { return activitiesApi.remove(state, m[1]); } },
  { method: 'POST', pattern: /^\/api\/today\/commit$/, handler: function (state, body) { return todayApi.commit(state, body); } },
  { method: 'POST', pattern: /^\/api\/today\/pick$/, handler: function (state, body) { return todayApi.pick(state, body); } },
  { method: 'POST', pattern: /^\/api\/today\/mark$/, handler: function (state, body) { return todayApi.mark(state, body); } },
  { method: 'POST', pattern: /^\/api\/today\/slot$/, handler: function (state, body) { return todayApi.slot(state, body); } },
  { method: 'POST', pattern: /^\/api\/today\/finish$/, handler: function (state, body) { return todayApi.finish(state, body); } },
  { method: 'POST', pattern: /^\/api\/today\/undo-finish$/, handler: function (state, body) { return todayApi.undoFinish(state, body); } },
  { method: 'POST', pattern: /^\/api\/timer\/start$/, handler: function (state, body) { return timerApi.start(state, body); } },
  { method: 'POST', pattern: /^\/api\/timer\/pause$/, handler: function (state) { return timerApi.pause(state); } },
  { method: 'POST', pattern: /^\/api\/timer\/resume$/, handler: function (state) { return timerApi.resume(state); } },
  { method: 'POST', pattern: /^\/api\/timer\/stop$/, handler: function (state, body) { return timerApi.stop(state, body); } },
  { method: 'GET', pattern: /^\/api\/timer\/state$/, handler: function (state) { return timerApi.state(state); } },
  { method: 'POST', pattern: /^\/api\/timer\/ack$/, handler: function (state) { return timerApi.ack(state); } },
  { method: 'GET', pattern: /^\/api\/records$/, handler: function (state) { return recordsApi.list(state); } },
  { method: 'POST', pattern: /^\/api\/review$/, handler: function (state, body) { return recordsApi.review(state, body); } },
  { method: 'GET', pattern: /^\/api\/stats$/, handler: function (state) { return recordsApi.stats(state); } },
  { method: 'POST', pattern: /^\/api\/import$/, handler: function (state, body) { return settingsApi.importState(state, body); } },
  // ---- 同步端点（SPEC §14.6）：服务端是同步中枢，LWW 裁决在这里发生 ----
  { method: 'GET', pattern: /^\/api\/sync\/state$/, handler: function (state) { return syncApi.getState(state); } },
  { method: 'GET', pattern: /^\/api\/sync\/changes$/, handler: function (state, body, m, query) { return syncApi.getChanges(state, query); } },
  // push 自己管 rev 与日志（时间戳用客户端提供值），因此跳过通用变更捕获，避免服务端时钟把客户端的裁决结果盖掉
  { method: 'POST', pattern: /^\/api\/sync\/push$/, noCapture: true, handler: function (state, body) { return syncApi.push(state, body); } }
];

function handleApi(req, res, pathname, body, query) {
  let matched = null;
  let pathExists = false;
  for (const route of ROUTES) {
    const m = route.pattern.exec(pathname);
    if (!m) continue;
    pathExists = true;
    if (route.method === req.method) { matched = { route: route, m: m }; break; }
  }
  if (!matched) {
    sendJson(res, pathExists ? 405 : 404, { ok: false, error: pathExists ? '方法不被允许' : '接口不存在' });
    return;
  }
  if (req.method === 'GET') {
    const state = readState();
    let result;
    try { result = matched.route.handler(state, body, matched.m, query); } catch (err) { sendError(res, err); return; }
    sendJson(res, 200, result);
    return;
  }
  const result = withState(function (state) { return matched.route.handler(state, body, matched.m, query); }, { noCapture: !!matched.route.noCapture });
  if (!result || result.ok === false) {
    sendJson(res, (result && result.status) || 400, result || { ok: false, error: '请求无法处理' });
    return;
  }
  sendJson(res, 200, result);
}

/**
 * /api/* 鉴权：PP_TOKEN 非空时必须带 Authorization: Bearer <token>。
 * 静态资源（/、/styles.css、/js/*）不鉴权。
 * PP_TOKEN 为空时完全放行 —— 本地单机使用行为不变。
 */
function isAuthorized(req) {
  if (!config.token) return true;
  const header = req.headers['authorization'] || '';
  return timingSafeEqual(header, 'Bearer ' + config.token);
}

/** 常量时间比较，避免逐字符早退带来的时序泄漏 */
function timingSafeEqual(a, b) {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i += 1) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function createServer() {
  return http.createServer(function (req, res) {
    const parsed = new URL(req.url, 'http://localhost');
    const pathname = decodeURIComponent(parsed.pathname || '/');
    const query = {};
    parsed.searchParams.forEach(function (v, k) { query[k] = v; });
    if (pathname.indexOf('/api/') === 0) {
      if (!isAuthorized(req)) {
        sendJson(res, 401, { ok: false, error: '未授权' });
        return;
      }
      readBody(req).then(function (body) {
        handleApi(req, res, pathname, body, query);
      }).catch(function (err) {
        sendError(res, err);
      });
      return;
    }
    serveStatic(req, res, pathname);
  });
}

function start() {
  const server = createServer();
  server.listen(config.port, config.host, function () {
    const addr = server.address();
    const shown = addr.address === '::' || addr.address === '0.0.0.0' ? 'localhost' : addr.address;
    console.log('Pomodoro Promise 已启动');
    console.log('  访问地址: http://' + shown + ':' + addr.port + '/');
    console.log('  监听地址: ' + config.host + '（环境变量 PP_HOST / PP_PORT 可覆盖）');
    console.log('  数据文件: ' + config.dataFile);
  });
  server.on('error', function (err) {
    if (err.code === 'EADDRINUSE') console.error('端口 ' + config.port + ' 已被占用，请用 PP_PORT 指定其它端口');
    else console.error(err);
    process.exit(1);
  });
  return server;
}

if (require.main === module) start();

module.exports = { createServer: createServer, start: start, readState: readState };
