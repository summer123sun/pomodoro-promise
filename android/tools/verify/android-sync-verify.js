'use strict';
/**
 * 安卓端 UI 自动化验证（零依赖：adb + uiautomator dump + input tap）。
 *
 * 覆盖：
 *   1. 启动应用 -> 设置页填服务器地址与令牌 -> 保存
 *   2. 读同步状态条（已同步 rev / 待推送 / 上次同步）
 *   3. 本地写（番茄钟分钟 -> 27）-> 确认推送到服务端
 *   4. 截图存档
 */
const { execFileSync } = require('child_process');
const fs = require('fs');
const path = require('path');
const http = require('http');

const ADB = process.env.PP_ADB || 'D:\\Users\\summer\\Downloads\\Android\\Sdk\\platform-tools\\adb.exe';
const PKG = 'com.xy.promisepromise';
const SERVER = process.env.PP_SERVER || 'http://10.0.2.2:3017';
const TOKEN = process.env.PP_TOKEN || 'pp-test-token';
const HOST = process.env.PP_HOST_ADDR || '127.0.0.1';
const PORT = process.env.PP_HOST_PORT || '3017';
const SHOT_DIR = process.env.PP_SHOT_DIR || 'D:\\summer\\maxmin\\images\\pomodoro-android';

function adb(args, opts) {
  return execFileSync(ADB, args, Object.assign({ encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 }, opts || {}));
}

function adbQuiet(args) {
  try { adb(args); } catch (e) { /* ignore */ }
}

function dumpXml() {
  adbQuiet(['shell', 'uiautomator', 'dump', '/sdcard/pp-ui.xml']);
  return adb(['exec-out', 'cat', '/sdcard/pp-ui.xml']);
}

function parseNodes(xml) {
  const out = [];
  const re = /<node\b[^>]*>/g;
  let m;
  while ((m = re.exec(xml)) !== null) {
    const tag = m[0];
    const attr = (name) => {
      const mm = tag.match(new RegExp(name + '="([^"]*)"'));
      return mm ? mm[1] : '';
    };
    out.push({
      id: attr('resource-id'), text: attr('text'), desc: attr('content-desc'),
      bounds: attr('bounds'), clickable: attr('clickable')
    });
  }
  return out;
}

function center(bounds) {
  const m = bounds.match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/);
  if (!m) return null;
  return [Math.round((Number(m[1]) + Number(m[3])) / 2), Math.round((Number(m[2]) + Number(m[4])) / 2)];
}

function findById(nodes, id) {
  const full = PKG + ':id/' + id;
  return nodes.find((n) => n.id === full) || null;
}

function findByText(nodes, text) {
  return nodes.find((n) => n.text === text || n.desc === text) || null;
}

function tap(node) {
  const c = center(node.bounds);
  if (!c) throw new Error('bad bounds: ' + node.bounds);
  adb(['shell', 'input', 'tap', String(c[0]), String(c[1])]);
  sleep(800);
}

function tapId(id) {
  let node = null;
  for (let attempt = 0; attempt < 6; attempt++) {
    const nodes = parseNodes(dumpXml());
    node = findById(nodes, id);
    if (node) break;
    // 目标在屏幕外 -> 向下滚一屏再找
    adbQuiet(['shell', 'input', 'swipe', '540', '1700', '540', '700', '300']);
    sleep(700);
  }
  if (!node) throw new Error('id not found: ' + id);
  tap(node);
}

function hideKeyboard() {
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_BACK']);
  sleep(400);
}

function setField(id, value) {
  tapId(id);
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_MOVE_END']);
  for (let i = 0; i < 40; i++) adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_DEL']);
  adbQuiet(['shell', 'input', 'text', value]);
  sleep(500);
}

function sleep(ms) { execFileSync(process.execPath, ['-e', 'setTimeout(()=>{},' + ms + ')']); }

function shot(name) {
  if (!fs.existsSync(SHOT_DIR)) fs.mkdirSync(SHOT_DIR, { recursive: true });
  const buf = adb(['exec-out', 'screencap', '-p'], { encoding: null });
  const p = path.join(SHOT_DIR, name);
  fs.writeFileSync(p, buf);
  console.log('SHOT ' + p);
}

function syncStatus() {
  const nodes = parseNodes(dumpXml());
  const n = findById(nodes, 'tv_sync_status');
  if (!n) return '<missing>';
  return n.text || ('<empty bounds=' + n.bounds + '>');
}

function getState() {
  return new Promise((resolve, reject) => {
    const req = http.request({
      host: HOST, port: Number(PORT), path: '/api/state', method: 'GET',
      headers: { Authorization: 'Bearer ' + TOKEN }
    }, (res) => {
      let body = '';
      res.on('data', (c) => { body += c; });
      res.on('end', () => { try { resolve(JSON.parse(body)); } catch (e) { reject(e); } });
    });
    req.on('error', reject);
    req.end();
  });
}

(async function main() {
  console.log('=== 1. launch ===');
  adbQuiet(['shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS']);
  adbQuiet(['shell', 'am', 'force-stop', PKG]);
  sleep(1000);
  adbQuiet(['shell', 'am', 'start', '-n', PKG + '/.MainActivity']);
  sleep(4000);

  console.log('=== 2. connect ===');
  tapId('nav_settings');
  sleep(800);
  setField('et_server', SERVER);
  setField('et_token', TOKEN);
  hideKeyboard();
  tapId('btn_save_server');
  sleep(5000);
  console.log('SYNC_STATUS ' + syncStatus());
  shot('01-settings-connected.png');

  console.log('=== 3. android write: pomodoroMinutes -> 27 ===');
  setField('et_pomodoro', '27');
  hideKeyboard();
  tapId('btn_save_settings');
  sleep(5000);
  console.log('SYNC_STATUS_AFTER_WRITE ' + syncStatus());
  shot('02-after-android-write.png');

  console.log('=== 4. server state ===');
  const state = await getState();
  console.log('SERVER_POMODORO_MINUTES ' + state.state.settings.pomodoroMinutes);
  console.log('SERVER_REV ' + state.state.sync.rev);
  console.log('SERVER_ACTIVITY_COUNT ' + state.state.activityList.length);
})().catch((e) => { console.error('FAILED ' + e.message); process.exit(1); });
