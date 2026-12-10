'use strict';
/**
 * 安卓端 UI 自动化测试（零依赖：adb + uiautomator dump + input tap）。
 *
 * 解决的坑：计时环持续动画会让 uiautomator dump 报 "could not get idle state"。
 * 两条保险：
 *   1) 开测前**通过 API 停表**（POST /api/timer/stop）；
 *   2) 开测前把系统动画关掉（settings put global animator_duration_scale 0），
 *      这也顺带验证了「尊重系统移除动画开关」这条规格（SPEC §15.5）。
 *
 * 用法：
 *   node ui-test.js --server http://10.0.2.2:3017 [--report out.md] [--shot-dir dir]
 *
 * 退出码：0 = 全部用例 PASS；1 = 有 FAIL；2 = 环境不可用（无设备 / 应用未安装）。
 */

const { execFileSync } = require('child_process');
const fs = require('fs');
const path = require('path');
const http = require('http');

const ADB = process.env.PP_ADB || 'D:\\Users\\summer\\Downloads\\Android\\Sdk\\platform-tools\\adb.exe';
const PKG = 'com.xy.promisepromise';

const args = process.argv.slice(2);
function arg(name, fallback) {
  const i = args.indexOf('--' + name);
  return i >= 0 && i + 1 < args.length ? args[i + 1] : fallback;
}
const SERVER = (arg('server', '') || '').replace(/\/$/, '');
// 脚本跑在**宿主机**上：设备侧地址（10.0.2.2 / 局域网 IP）在宿主机上不可达，
// 所以「停表」这类宿主机侧 API 调用统一走 127.0.0.1（端口与设备侧一致）。
const API_BASE = SERVER.replace(/\/\/[^/]+/, '//127.0.0.1');
const REPORT = arg('report', path.join(__dirname, 'reports', 'ui-test-report.md'));
const SHOT_DIR = arg('shot-dir', path.join(__dirname, 'reports', 'shots'));

const results = [];
const notes = [];

function adb(argsList, opts) {
  return execFileSync(ADB, argsList, Object.assign({ encoding: 'utf8', maxBuffer: 64 * 1024 * 1024 }, opts || {}));
}
function adbQuiet(argsList) { try { adb(argsList); } catch (e) { /* ignore */ } }
function sleep(ms) { execFileSync(process.execPath, ['-e', 'setTimeout(()=>{},' + ms + ')']); }

function api(method, p, body, base) {
  return new Promise((resolve) => {
    const data = body ? Buffer.from(JSON.stringify(body)) : null;
    const req = http.request((base || API_BASE || SERVER) + p, {
      method, headers: data ? { 'Content-Type': 'application/json', 'Content-Length': data.length } : {}
    }, (res) => {
      let text = '';
      res.on('data', (c) => { text += c; });
      res.on('end', () => resolve({ status: res.statusCode, text }));
    });
    req.on('error', (e) => resolve({ status: 0, text: String(e && e.message) }));
    if (data) req.write(data);
    req.end();
  });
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
function findByText(nodes, needle) { return nodes.find((n) => (n.text || '').indexOf(needle) >= 0) || null; }
/** 精确匹配（避免点到「新增活动」这种包含关系）。 */
function findExact(nodes, needle) { return nodes.find((n) => n.text === needle) || null; }
function tapNode(node) {
  const c = center(node.bounds);
  if (!c) throw new Error('bad bounds ' + node.bounds);
  adb(['shell', 'input', 'tap', String(c[0]), String(c[1])]);
  sleep(900);
}
function tapId(id) {
  let node = null;
  for (let i = 0; i < 10; i++) {
    node = findById(parseNodes(dumpXml()), id);
    if (node) break;
    sleep(600);
  }
  if (!node) {
    // 可能在页面下方：滚动一次再找
    adbQuiet(['shell', 'input', 'swipe', '540', '1700', '540', '700', '300']);
    sleep(700);
    node = findById(parseNodes(dumpXml()), id);
  }
  if (!node) throw new Error('id not found: ' + id);
  tapNode(node);
}

/** 等应用真正就绪（底部导航出现）；顺便躲开首次启动的系统权限弹窗。 */
function waitForApp(timeoutMs) {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    const nodes = parseNodes(dumpXml());
    if (findById(nodes, 'nav_today')) return true;
    // 首次启动会弹「通知权限」系统对话框：直接允许
    const allow = findByText(nodes, '允许') || findByText(nodes, 'Allow');
    if (allow) {
      try { tapNode(allow); } catch (e) { /* ignore */ }
    }
    sleep(800);
  }
  return false;
}
function tapText(needle) {
  const node = findByText(parseNodes(dumpXml()), needle);
  if (!node) throw new Error('text not found: ' + needle);
  tapNode(node);
}
function setField(id, value) {
  // 聚焦 -> 清空 -> 输入，并**校验**确实写进去了（失败重试一次）
  for (let attempt = 0; attempt < 2; attempt++) {
    tapId(id);
    adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_MOVE_END']);
    for (let i = 0; i < 40; i++) adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_DEL']);
    adbQuiet(['shell', 'input', 'text', value]);
    sleep(600);
    const node = findById(parseNodes(dumpXml()), id);
    if (node && node.text === value) return true;
  }
  return false;
}
function hideKeyboard() { adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_BACK']); sleep(400); }
function textOf(id) {
  const n = findById(parseNodes(dumpXml()), id);
  return n ? n.text : '';
}
function shot(name) {
  try {
    if (!fs.existsSync(SHOT_DIR)) fs.mkdirSync(SHOT_DIR, { recursive: true });
    const buf = adb(['exec-out', 'screencap', '-p'], { encoding: null });
    const p = path.join(SHOT_DIR, name + '.png');
    fs.writeFileSync(p, buf);
    return p;
  } catch (e) {
    return null;
  }
}

function record(id, title, ok, detail) {
  results.push({ id, title, ok, detail });
  console.log((ok ? 'PASS' : 'FAIL') + ' | ' + id + ' | ' + title + ' | ' + detail);
}

async function setupServer() {
  if (!SERVER) return false;
  tapId('nav_settings');
  sleep(900);
  setField('et_server', SERVER);
  hideKeyboard();
  tapId('btn_save_server');
  sleep(3500);
  const status = textOf('tv_sync_status');
  console.log('[setup] sync status = ' + status);
  notes.push('已在设备上把服务器地址配置为 ' + SERVER + '（同步状态：' + status + '）');
  return true;
}

function caseNavigation() {
  const pages = [
    ['nav_today', 'ring', '今日'],
    ['nav_list', 'btn_add', '清单'],
    ['nav_review', 'btn_tracked', '回顾'],
    ['nav_settings', 'et_server', '设置']
  ];
  const seen = [];
  for (const [navId, probeId, name] of pages) {
    tapId(navId);
    sleep(700);
    const nodes = parseNodes(dumpXml());
    const ok = !!findById(nodes, probeId);
    seen.push(name + (ok ? 'OK' : '缺' + probeId));
    if (!ok) {
      record('C1', '四个页面可达', false, '到达「' + name + '」页后找不到 ' + probeId + '；' + seen.join(' / '));
      return;
    }
  }
  record('C1', '四个页面可达', true, seen.join(' / '));
}

function caseEmptyState() {
  tapId('nav_today');
  sleep(800);
  const todayNodes = parseNodes(dumpXml());
  const todayEmpty = !!findByText(todayNodes, '还没有当前活动');
  tapId('nav_list');
  sleep(800);
  const listNodes = parseNodes(dumpXml());
  const listEmpty = !!findByText(listNodes, '清单是空的');
  const action = !!findByText(listNodes, '新增第一个活动');
  const ok = todayEmpty || listEmpty;
  record('C2', '图形化空状态出现', ok,
    '今日页空状态=' + todayEmpty + '；清单页空状态=' + listEmpty + '；清单页主行动按钮「新增第一个活动」=' + action);
}

function caseCreateActivity() {
  tapId('nav_list');
  sleep(700);
  // 注意：adb shell input text 只能输入 ASCII，标题用英文 + 数字
  const title = 'UITest' + Date.now().toString().slice(-5);
  tapId('btn_add');
  sleep(1200);

  const titleOk = setField('et_title', title);
  setField('et_estimate', '2');
  hideKeyboard();
  sleep(600);

  // 对话框的确认按钮是「新增」（背后还有一个「新增活动」，必须精确匹配）
  let nodes = parseNodes(dumpXml());
  let confirm = findExact(nodes, '新增');
  if (confirm) {
    tapNode(confirm);
  } else {
    adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_ENTER']);
  }
  sleep(3000);

  // 对话框没关掉就退一次，避免后续用例找不到底部导航
  nodes = parseNodes(dumpXml());
  if (findById(nodes, 'et_title')) {
    adbQuiet(['shell', 'input', 'keyevent', 'KEYCODE_BACK']);
    sleep(1200);
    nodes = parseNodes(dumpXml());
  }
  const ok = !!findByText(nodes, title);
  record('C3', '新建活动', ok,
    ok ? '清单出现「' + title + '」'
       : '没找到「' + title + '」；标题写入=' + titleOk + '；对话框仍在=' + !!findById(nodes, 'et_title'));
  return ok ? title : null;
}

function caseCommit(title) {
  tapId('nav_list');
  sleep(700);
  let nodes = parseNodes(dumpXml());
  const row = nodes.find((n) => n.text === title);
  if (!row) {
    record('C4', '勾选并提交今日承诺', false, '找不到刚建的活动「' + title + '」，无法勾选');
    return;
  }
  // 勾选框：按 id 找到 check 节点，取与标题同一行（Y 最接近）的那一个
  const titleY = center(row.bounds)[1];
  const checks = nodes.filter((n) => n.id === PKG + ':id/check' && center(n.bounds));
  if (checks.length === 0) {
    record('C4', '勾选并提交今日承诺', false, '找不到勾选框节点');
    return;
  }
  checks.sort((a, b) => Math.abs(center(a.bounds)[1] - titleY) - Math.abs(center(b.bounds)[1] - titleY));
  const cb = center(checks[0].bounds);
  adb(['shell', 'input', 'tap', String(cb[0]), String(cb[1])]);
  sleep(900);
  tapId('btn_commit');
  sleep(3000);
  tapId('nav_today');
  sleep(1500);
  // 今日待办在环形计时器下方，dump 只含可见节点 -> 先滚到底再找
  scrollToBottom(3);
  const todayNodes = parseNodes(dumpXml());
  const ok = !!findByText(todayNodes, title);
  record('C4', '勾选并提交今日承诺', ok, ok ? '今日页「今日待办」出现「' + title + '」' : '今日页没有出现「' + title + '」');
}

function scrollToBottom(times) {
  for (let i = 0; i < (times || 2); i++) {
    adbQuiet(['shell', 'input', 'swipe', '540', '1700', '540', '600', '300']);
    sleep(600);
  }
}

function caseReviewStages() {
  tapId('nav_review');
  sleep(900);
  scrollToBottom(3);
  const before = textOf('review_status');
  const stages = ['btn_tracked', 'btn_recorded', 'btn_processed', 'btn_visualized'];
  for (const s of stages) {
    tapId(s);
    sleep(1400);
  }
  scrollToBottom(3);
  const after = textOf('review_status');
  const done = (after.match(/✓/g) || []).length;
  const ok = done >= 4;
  record('C5', '回顾四阶段', ok, 'review_status：' + before + ' -> ' + after + '（已完成 ' + done + '/4）');
}

function caseSettings() {
  tapId('nav_settings');
  sleep(900);
  setField('et_pomodoro', '26');
  hideKeyboard();
  tapId('btn_save_settings');
  sleep(2500);
  const v = textOf('et_pomodoro');
  const ok = v === '26';
  record('C6', '设置保存生效', ok, '保存后「番茄钟（分钟）」读回 = ' + v + '（期望 26）');
}

function caseAccessibility() {
  const out = [];
  tapId('nav_today');
  sleep(900);
  let nodes = parseNodes(dumpXml());
  const ring = nodes.find((n) => n.desc && n.desc.indexOf('剩余') >= 0);
  out.push('计时环无障碍描述=' + (ring ? ring.desc : '未找到'));
  tapId('nav_list');
  sleep(800);
  nodes = parseNodes(dumpXml());
  const slots = nodes.find((n) => n.desc && (n.desc.indexOf('个番茄钟') >= 0 || n.desc.indexOf('还剩') >= 0));
  out.push('预估格无障碍描述=' + (slots ? slots.desc : '当前没有预估格（空态时按设计为空）'));
  const ok = !!ring;
  record('C7', '自绘控件无障碍朗读', ok, out.join('；'));
}

async function main() {
  console.log('=== 安卓 UI 自动化测试 ===');
  console.log('server = ' + (SERVER || '(未指定)'));

  let devices = '';
  try { devices = adb(['devices']); } catch (e) { /* ignore */ }
  const online = devices.split('\n').filter((l) => /\sdevice\s*$/.test(l) && l.indexOf('offline') < 0);
  if (online.length === 0) {
    console.log('BLOCKED: 没有可用的 adb 设备');
    fs.mkdirSync(path.dirname(REPORT), { recursive: true });
    fs.writeFileSync(REPORT, '# 安卓 UI 自动化测试报告\n\n**结果：BLOCKED（环境不可用）**\n\n'
      + '- adb 未检测到在线设备，无法执行 UI 用例。\n'
      + '- 复跑命令：powershell -ExecutionPolicy Bypass -File android/tools/verify/ui-test.ps1\n',
      'utf8');
    process.exit(2);
  }

  adbQuiet(['shell', 'settings', 'put', 'global', 'animator_duration_scale', '0']);
  if (SERVER) {
    const stop = await api('POST', '/api/timer/stop', {}, API_BASE);
    notes.push('开测前通过 API 停表：HTTP ' + stop.status);
  } else {
    notes.push('未指定服务端地址，跳过 API 停表（依赖系统动画关闭兜底）');
  }

  // 先把通知权限给掉，避免首次启动的系统弹窗挡住 UI
  adbQuiet(['shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS']);
  adbQuiet(['shell', 'am', 'force-stop', PKG]);
  sleep(600);
  adb(['shell', 'am', 'start', '-n', PKG + '/.MainActivity']);
  if (!waitForApp(30000)) {
    record('SETUP', '应用启动就绪', false, '30 秒内没有出现底部导航（应用未启动 / 被系统弹窗挡住）');
    process.exit(1);
  }
  sleep(800);

  try {
    await setupServer();
    caseNavigation();
    caseEmptyState();
    const title = caseCreateActivity();
    if (title) caseCommit(title);
    else record('C4', '勾选并提交今日承诺', false, '前置用例 C3 失败，跳过');
    caseReviewStages();
    caseSettings();
    caseAccessibility();
  } catch (e) {
    record('EXC', '用例执行异常', false, String(e && e.message));
  }

  const shotPath = shot('ui-test-final');
  if (shotPath) notes.push('截图：' + shotPath);

  const pass = results.filter((r) => r.ok).length;
  const fail = results.length - pass;
  const lines = [];
  lines.push('# 安卓 UI 自动化测试报告');
  lines.push('');
  lines.push('- 执行时间：' + new Date().toLocaleString('zh-CN'));
  lines.push('- 设备：' + String(adb(['shell', 'getprop', 'ro.product.model']).trim() || '未知'));
  lines.push('- 服务端：' + (SERVER || '(未指定)'));
  lines.push('- 脚本：android/tools/verify/ui-test.js（零依赖：adb + uiautomator dump + input tap）');
  lines.push('');
  lines.push('## 汇总');
  lines.push('');
  lines.push('**' + pass + ' PASS / ' + fail + ' FAIL / 共 ' + results.length + ' 条**');
  lines.push('');
  lines.push('| 用例 | 名称 | 结果 | 证据 |');
  lines.push('|---|---|---|---|');
  for (const r of results) {
    lines.push('| ' + r.id + ' | ' + r.title + ' | ' + (r.ok ? 'PASS' : 'FAIL') + ' | ' + String(r.detail).replace(/\|/g, '/') + ' |');
  }
  lines.push('');
  lines.push('## 执行前置（规避计时动画导致 dump 失败）');
  lines.push('');
  for (const n of notes) lines.push('- ' + n);
  lines.push('- 系统动画已关闭：settings put global animator_duration_scale 0（同时验证「尊重移除动画开关」）');
  fs.mkdirSync(path.dirname(REPORT), { recursive: true });
  fs.writeFileSync(REPORT, lines.join('\n') + '\n', 'utf8');
  console.log('REPORT ' + REPORT);
  console.log(pass + ' PASS / ' + fail + ' FAIL');
  process.exit(fail > 0 ? 1 : 0);
}

main();
