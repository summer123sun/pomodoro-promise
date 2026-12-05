'use strict';
// 安卓后台响铃实测（SPEC §14.12）
// 1) 用 API 准备：建活动 -> 承诺 -> 设为当前 -> 番茄钟设为 1 分钟
// 2) 在 App 里按「开始番茄钟」-> 立刻 HOME（切后台）-> 锁屏
// 3) 抓前台服务常驻通知（应含剩余时间且逐秒变化）
// 4) 等到点，抓响铃通知 + 服务端状态（ack + 自动衔接休息）
const { execFileSync } = require('child_process');
const http = require('http');
const ADB = 'D:\\Users\\summer\\Downloads\\Android\\Sdk\\platform-tools\\adb.exe';
const TOKEN = 'pp-test-token';
const PORT = 3017;
const HOST = '127.0.0.1';

function adb(args, opts) {
  return execFileSync(ADB, args, Object.assign({ encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 }, opts || {}));
}
function adbQuiet(a) { try { adb(a); } catch (e) {} }
function sleep(ms) { execFileSync(process.execPath, ['-e', 'setTimeout(()=>{},' + ms + ')']); }

function api(method, path, body) {
  return new Promise((resolve, reject) => {
    const data = body === undefined ? null : JSON.stringify(body);
    const headers = { Authorization: 'Bearer ' + TOKEN };
    if (data) { headers['Content-Type'] = 'application/json'; headers['Content-Length'] = Buffer.byteLength(data); }
    const req = http.request({ host: HOST, port: PORT, path: path, method: method, headers: headers }, (res) => {
      let b = '';
      res.on('data', (c) => b += c);
      res.on('end', () => { try { resolve(JSON.parse(b)); } catch (e) { reject(e); } });
    });
    req.on('error', reject);
    if (data) req.write(data);
    req.end();
  });
}

function dumpNodes() {
  adbQuiet(['shell', 'uiautomator', 'dump', '/sdcard/pp-ui.xml']);
  const xml = adb(['exec-out', 'cat', '/sdcard/pp-ui.xml']);
  if (process.env.PP_DEBUG_DUMP) { console.log('XML_HEAD ' + JSON.stringify(xml.slice(0, 240))); console.log('XML_LEN ' + xml.length); }
  const out = [];
  const re = /<node\b[^>]*>/g;
  let m;
  while ((m = re.exec(xml)) !== null) {
    const tag = m[0];
    const attr = (n) => { const mm = tag.match(new RegExp(n + '="([^"]*)"')); return mm ? mm[1] : ''; };
    out.push({ id: attr('resource-id'), text: attr('text'), bounds: attr('bounds') });
  }
  return out;
}
function center(b) {
  const m = b.match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/);
  return m ? [Math.round((+m[1] + +m[3]) / 2), Math.round((+m[2] + +m[4]) / 2)] : null;
}
function tapId(id) {
  for (let i = 0; i < 6; i++) {
    const n = dumpNodes().find((x) => x.id === 'com.xy.promisepromise:id/' + id);
    if (n) { const c = center(n.bounds); adb(['shell', 'input', 'tap', String(c[0]), String(c[1])]); sleep(900); return; }
    adbQuiet(['shell', 'input', 'swipe', '540', '1700', '540', '700', '300']);
    sleep(700);
  }
  throw new Error('id not found ' + id);
}
function notifications() {
  const out = adb(['shell', 'dumpsys', 'notification', '--noredact']);
  const lines = out.split('\n');
  const hits = [];
  for (let i = 0; i < lines.length; i++) {
    if (lines[i].indexOf('com.xy.promisepromise') >= 0 || lines[i].indexOf('番茄钟') >= 0) {
      hits.push(lines[i].trim());
    }
  }
  return hits;
}
function dumpText() {
  const out = adb(['shell', 'dumpsys', 'notification', '--noredact']);
  const m = out.match(/android\.text=String \(([^)]*)\)/g) || [];
  const t = out.match(/android\.title=String \(([^)]*)\)/g) || [];
  return { texts: m, titles: t };
}

(async function main() {
  console.log('=== 0. start server (child) ===');
  const { spawn } = require('child_process');
  const server = spawn('D:\\Users\\summer\\node.exe', [require('path').resolve(__dirname, '../../../server/index.js')], {
    env: Object.assign({}, process.env, {
      PP_DATA_FILE: 'D:/summer/Pomodoro Promise/tmp/sync-test/state.json',
      PP_HOST: '0.0.0.0', PP_PORT: '3017', PP_TOKEN: 'pp-test-token'
    }),
    stdio: 'ignore'
  });
  await new Promise((r) => setTimeout(r, 3000));
  console.log('SERVER_UP ' + server.pid);
  console.log('=== 1. prepare via API ===');
  const act = await api('POST', '/api/activities', { title: '后台响铃实测活动', estimate: 1 });
  const id = act.activity.id;
  console.log('ACTIVITY_ID ' + id);
  await api('POST', '/api/today/commit', { activityIds: [id] });
  await api('POST', '/api/today/pick', { activityId: id });
  await api('PUT', '/api/settings', { pomodoroMinutes: 1, shortBreakMinutes: 1 });
  console.log('PREPARED pomodoroMinutes=1');

  console.log('=== 2. start timer in app, then go to background ===');
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_WAKEUP']);
  sleep(800);
  adbQuiet(['shell', 'wm', 'dismiss-keyguard']);
  sleep(800);
  adbQuiet(['shell', 'am', 'force-stop', 'com.xy.promisepromise']);
  sleep(1000);
  adbQuiet(['shell', 'am', 'start', '-n', 'com.xy.promisepromise/.MainActivity']);
  sleep(5000);
  tapId('nav_today');
  sleep(800);
  tapId('btn_start');
  sleep(2000);
  const st1 = await api('GET', '/api/timer/state');
  console.log('TIMER_STATUS ' + st1.timer.status + ' endsAt=' + st1.timer.endsAt);
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_HOME']);
  sleep(2000);
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_POWER']);  // 锁屏
  sleep(2000);

  console.log('=== 3. foreground notification while locked ===');
  const n1 = dumpText();
  console.log('NOTIF_TITLES ' + JSON.stringify(n1.titles.slice(0, 4)));
  console.log('NOTIF_TEXTS ' + JSON.stringify(n1.texts.slice(0, 4)));
  sleep(5000);
  const n2 = dumpText();
  console.log('NOTIF_TEXTS_AFTER_5S ' + JSON.stringify(n2.texts.slice(0, 4)));

  console.log('=== 4. wait for the bell ===');
  await new Promise((r) => setTimeout(r, 65000));
  const n3 = dumpText();
  console.log('NOTIF_TEXTS_AFTER_RING ' + JSON.stringify(n3.texts.slice(0, 8)));
  const st2 = await api('GET', '/api/timer/state');
  console.log('TIMER_AFTER status=' + st2.timer.status + ' kind=' + st2.timer.kind + ' ringing=' + st2.timer.ringing + ' settled=' + JSON.stringify(st2.timer.settled));
  const st3 = await api('GET', '/api/state');
  console.log('TODAY_POMODOROS ' + st3.state.today.pomodorosCompleted);
  console.log('SLOT_FILLED ' + st3.state.today.committed[0].slots.filter((s) => s.filled).length);
  console.log('SHOTS');
  adb(['exec-out', 'screencap', '-p'], { encoding: null });
  const buf = adb(['exec-out', 'screencap', '-p'], { encoding: null });
  require('fs').writeFileSync('D:/summer/maxmin/images/pomodoro-android/03-background-ring.png', buf);
  console.log('SHOT saved');
  try { server.kill(); } catch (e) {}
})().catch((e) => { console.error('FAILED ' + e.message); process.exit(1); });
