'use strict';
/**
 * 安卓端 UI 操作 CLI（零依赖：adb + uiautomator dump + input tap）。
 *
 * 用法：
 *   node ui.js connect <server> <token>      连接设置页并保存
 *   node ui.js set <fieldId> <value> <saveId> 填字段并点击保存按钮（saveId 可空）
 *   node ui.js get <fieldId>                 读字段当前值
 *   node ui.js status                        打印同步状态条
 *   node ui.js shot <name>                   截图
 */
const { execFileSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const ADB = process.env.PP_ADB || 'D:\\Users\\summer\\Downloads\\Android\\Sdk\\platform-tools\\adb.exe';
const PKG = 'com.xy.promisepromise';
const SHOT_DIR = process.env.PP_SHOT_DIR || 'D:\\summer\\maxmin\\images\\pomodoro-android';

function adb(args, opts) {
  return execFileSync(ADB, args, Object.assign({ encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 }, opts || {}));
}
function adbQuiet(args) { try { adb(args); } catch (e) { /* ignore */ } }
function sleep(ms) { execFileSync(process.execPath, ['-e', 'setTimeout(()=>{},' + ms + ')']); }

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
    out.push({ id: attr('resource-id'), text: attr('text'), desc: attr('content-desc'), bounds: attr('bounds') });
  }
  return out;
}
function center(bounds) {
  const m = bounds.match(/\[(\d+),(\d+)\]\[(\d+),(\d+)\]/);
  if (!m) return null;
  return [Math.round((Number(m[1]) + Number(m[3])) / 2), Math.round((Number(m[2]) + Number(m[4])) / 2)];
}
function findById(nodes, id) { return nodes.find((n) => n.id === PKG + ':id/' + id) || null; }
function tap(node) {
  const c = center(node.bounds);
  if (!c) throw new Error('bad bounds ' + node.bounds);
  adb(['shell', 'input', 'tap', String(c[0]), String(c[1])]);
  sleep(800);
}
function tapId(id) {
  let node = null;
  for (let i = 0; i < 6; i++) {
    node = findById(parseNodes(dumpXml()), id);
    if (node) break;
    adbQuiet(['shell', 'input', 'swipe', '540', '1700', '540', '700', '300']);
    sleep(700);
  }
  if (!node) throw new Error('id not found: ' + id);
  tap(node);
}
function setField(id, value) {
  tapId(id);
  adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_MOVE_END']);
  for (let i = 0; i < 40; i++) adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_DEL']);
  adbQuiet(['shell', 'input', 'text', value]);
  sleep(500);
}
function hideKeyboard() { adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_BACK']); sleep(400); }
function openSettings() { tapId('nav_settings'); sleep(800); }
function valueOf(id) {
  const n = findById(parseNodes(dumpXml()), id);
  return n ? n.text : '<missing>';
}

const cmd = process.argv[2];
if (cmd === 'connect') {
  openSettings();
  setField('et_server', process.argv[3]);
  setField('et_token', process.argv[4]);
  hideKeyboard();
  tapId('btn_save_server');
  sleep(4000);
  console.log('SYNC_STATUS ' + valueOf('tv_sync_status'));
} else if (cmd === 'set') {
  openSettings();
  setField(process.argv[3], process.argv[4]);
  if (process.argv[5]) { hideKeyboard(); tapId(process.argv[5]); sleep(3500); }
  console.log('FIELD_VALUE ' + valueOf(process.argv[3]));
  console.log('SYNC_STATUS ' + valueOf('tv_sync_status'));
} else if (cmd === 'get') {
  openSettings();
  console.log('FIELD_VALUE ' + valueOf(process.argv[3]));
} else if (cmd === 'status') {
  console.log('SYNC_STATUS ' + valueOf('tv_sync_status'));
} else if (cmd === 'shot') {
  if (!fs.existsSync(SHOT_DIR)) fs.mkdirSync(SHOT_DIR, { recursive: true });
  const buf = adb(['exec-out', 'screencap', '-p'], { encoding: null });
  const p = path.join(SHOT_DIR, process.argv[3]);
  fs.writeFileSync(p, buf);
  console.log('SHOT ' + p);
} else {
  console.error('unknown command');
  process.exit(2);
}
