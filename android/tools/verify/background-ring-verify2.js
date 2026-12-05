'use strict';
// 独立取证 v2：绕开 uiautomator（计时环持续动画 -> dump 等不到 idle 失败）
// 路径：API 启动计时 -> 重启应用（AppController 发现服务端计时在跑 -> 拉起前台服务）
//       -> HOME -> 锁屏 -> 轮询通知直到响铃 -> 截图 + 落盘通知 dump
const { execFileSync } = require('child_process');
const fs = require('fs');
const http = require('http');

const ADB = 'D:\\Users\\summer\\Downloads\\Android\\Sdk\\platform-tools\\adb.exe';
const PKG = 'com.xy.promisepromise';
const TOKEN = 'pp-test-token';
const SHOTS = 'D:/summer/maxmin/images/pomodoro-android/';
const LOG = 'D:/summer/Pomodoro Promise/tmp/ring-evidence2.log';

function adb(args, opts) { return execFileSync(ADB, args, Object.assign({ encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 }, opts || {})); }
function adbQuiet(a) { try { adb(a); } catch (e) {} }
function sleep(ms) { execFileSync(process.execPath, ['-e', 'setTimeout(()=>{},' + ms + ')']); }
function say(s) { const line = new Date().toISOString() + ' ' + s; console.log(s); fs.appendFileSync(LOG, line + '\n'); }
function shot(name) {
  try {
    const buf = adb(['exec-out', 'screencap', '-p'], { encoding: null });
    fs.writeFileSync(SHOTS + name, buf);
    say('SHOT ' + SHOTS + name + ' (' + buf.length + ' bytes)');
  } catch (e) { say('SHOT_FAILED ' + name); }
}
function api(method, path, body, attempt) {
  attempt = attempt || 0;
  return new Promise(function (resolve, reject) {
    const agent = new http.Agent({ keepAlive: false });
    const data = body === undefined ? null : JSON.stringify(body);
    const headers = { Authorization: 'Bearer ' + TOKEN };
    if (data) { headers['Content-Type'] = 'application/json'; headers['Content-Length'] = Buffer.byteLength(data); }
    const req = http.request({ host: '127.0.0.1', port: 3017, path: path, method: method, headers: headers, agent: agent }, function (res) {
      let b = '';
      res.on('data', function (c) { b += c; });
      res.on('end', function () { agent.destroy(); try { resolve(JSON.parse(b)); } catch (e) { reject(e); } });
    });
    req.on('error', function (e) {
      agent.destroy();
      if (attempt < 4) { sleep(800); resolve(api(method, path, body, attempt + 1)); } else reject(e);
    });
    if (data) req.write(data);
    req.end();
  });
}
function notifDump() { try { return adb(['shell', 'dumpsys', 'notification', '--noredact']); } catch (e) { return ''; } }
function notifInfo(dump) {
  const titles = (dump.match(/android\.title=String \(([^)]*)\)/g) || []).map(function (s) { return s.replace(/^.*\(/, '').replace(/\)$/, ''); });
  const texts = (dump.match(/android\.text=String \(([^)]*)\)/g) || []).map(function (s) { return s.replace(/^.*\(/, '').replace(/\)$/, ''); });
  return {
    titles: titles,
    texts: texts,
    fg: /ID_FOREGROUND|pp_timer[^_]/.test(dump),
    ring: /pp_timer_ring/.test(dump),
    ringTitle: /pp_timer_ring/.test(dump) ? (dump.match(/NotificationRecord\([^)]*pp_timer_ring[^)]*\)/) || [''])[0] : ''
  };
}
function svcState() {
  try {
    const d = adb(['shell', 'dumpsys', 'activity', 'services', PKG]);
    const m = d.match(/ServiceRecord\{[^}]*\}[^\n]*isForeground=(\w+)[^\n]*foregroundId=(\d+)/);
    const t = d.match(/types=(\S+)/);
    return { isForeground: m ? m[1] : '?', foregroundId: m ? m[2] : '?', types: t ? t[1] : '?' };
  } catch (e) { return { isForeground: 'ERR', foregroundId: '?', types: '?' }; }
}

(async function main() {
  fs.writeFileSync(LOG, '');
  say('=== 0. 复位：停掉当前计时 ===');
  const st0 = await api('GET', '/api/timer/state');
  if (st0.timer.status === 'running') { await api('POST', '/api/timer/stop', {}); say('stopped previous timer'); }
  await api('PUT', '/api/settings', { pomodoroMinutes: 1, shortBreakMinutes: 1, longBreakMinutes: 1 });
  const s0 = await api('GET', '/api/state');
  say('POMOS_BEFORE ' + s0.state.today.pomodorosCompleted);

  say('=== 1. API 准备并启动 1 分钟计时 ===');
  const act = await api('POST', '/api/activities', { title: '响铃取证-' + Date.now(), estimate: 1 });
  const id = act.activity.id;
  await api('POST', '/api/today/commit', { activityIds: [id] });
  await api('POST', '/api/today/pick', { activityId: id });
  const started = await api('POST', '/api/timer/start', { activityId: id, kind: 'focus' });
  say('TIMER_STARTED status=' + (started.timer ? started.timer.status : '?') + ' endsAt=' + (started.timer ? started.timer.endsAt : '?'));

  say('=== 2. 重启应用：让它从服务端发现计时在跑并拉起前台服务 ===');
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_WAKEUP']);
  sleep(500);
  adbQuiet(['shell', 'wm', 'dismiss-keyguard']);
  sleep(500);
  adbQuiet(['shell', 'am', 'force-stop', PKG]);
  sleep(1500);
  adbQuiet(['shell', 'am', 'start', '-n', PKG + '/.MainActivity']);
  sleep(7000);
  const svc = svcState();
  say('SERVICE isForeground=' + svc.isForeground + ' foregroundId=' + svc.foregroundId + ' types=' + svc.types);
  let d0 = notifDump();
  let i0 = notifInfo(d0);
  say('NOTIF_FG titles=' + JSON.stringify(i0.titles.slice(0, 4)) + ' texts=' + JSON.stringify(i0.texts.slice(0, 6)));
  shot('05-background-foreground-service.png');

  say('=== 3. 切后台 + 锁屏 ===');
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_HOME']);
  sleep(1500);
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_POWER']);
  sleep(2000);

  say('=== 4. 锁屏期间轮询：等响铃 ===');
  const seen = {};
  let ringSeen = false;
  for (let i = 0; i < 50; i++) {
    sleep(1500);
    const dump = notifDump();
    const info = notifInfo(dump);
    const key = info.titles.join('|') + '#' + info.texts.join('|');
    if (!seen[key]) {
      seen[key] = true;
      say('NOTIF[' + (i * 1.5) + 's] titles=' + JSON.stringify(info.titles.slice(0, 4)) + ' texts=' + JSON.stringify(info.texts.slice(0, 6)) + ' ringChannel=' + info.ring);
    }
    if (info.ring && !ringSeen) {
      ringSeen = true;
      say('RING_NOTIFICATION_DETECTED at ' + (i * 1.5) + 's');
      fs.writeFileSync('D:/summer/Pomodoro Promise/tmp/notification-ring-dump.txt', dump);
      shot('06-ring-moment.png');
    }
    const st = await api('GET', '/api/timer/state');
    if (st.timer.settled) { say('SERVER_SETTLED at ' + (i * 1.5) + 's settled=' + JSON.stringify(st.timer.settled)); }
    if (ringSeen && st.timer.settled) break;
  }

  say('=== 5. 服务端最终回读 ===');
  const st2 = await api('GET', '/api/timer/state');
  say('TIMER_AFTER status=' + st2.timer.status + ' kind=' + st2.timer.kind + ' settled=' + JSON.stringify(st2.timer.settled));
  const st3 = await api('GET', '/api/state');
  say('TODAY_POMODOROS ' + st3.state.today.pomodorosCompleted);
  const entry = st3.state.today.committed.filter(function (e) { return e.activityId === id; })[0];
  say('SLOT_FILLED ' + (entry ? entry.slots.filter(function (s) { return s.filled; }).length : 'n/a'));
  const svc2 = svcState();
  say('SERVICE_AFTER isForeground=' + svc2.isForeground + ' types=' + svc2.types);
  fs.writeFileSync('D:/summer/Pomodoro Promise/tmp/notification-final-dump.txt', notifDump());
  shot('07-after-ring.png');
  say('RING_SEEN ' + ringSeen);
  say('DONE');
})().catch(function (e) { say('FAILED ' + (e && e.stack ? e.stack : e)); process.exitCode = 1; });
