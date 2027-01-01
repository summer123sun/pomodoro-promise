'use strict';
/**
 * 安卓端主题截图（浅色 × 四个页面；本项目不做深色模式，系统切深色时应用仍用浅色板）。
 * 用 adb exec-out screencap 抓**设备屏幕**（不涉及桌面），输出 PNG。
 *
 * 用法：node theme-shots.js [输出目录]
 */

const { execFileSync } = require('child_process');
const fs = require('fs');
const path = require('path');

const ADB = process.env.PP_ADB || 'D:\\Users\\summer\\Downloads\\Android\\Sdk\\platform-tools\\adb.exe';
const PKG = 'com.xy.promisepromise';
const OUT = process.argv[2] || 'D:\\summer\\maxmin\\images';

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

function findById(nodes, id) {
  return nodes.find((n) => n.id === PKG + ':id/' + id) || null;
}

function tapId(id) {
  for (let i = 0; i < 10; i++) {
    const node = findById(parseNodes(dumpXml()), id);
    if (node) {
      const c = center(node.bounds);
      if (!c) { sleep(600); continue; }
      adb(['shell', 'input', 'tap', String(c[0]), String(c[1])]);
      sleep(1300);
      return true;
    }
    sleep(600);
  }
  console.log('  [warn] not found: ' + id);
  return false;
}

function shot(name) {
  if (!fs.existsSync(OUT)) fs.mkdirSync(OUT, { recursive: true });
  const buf = adb(['exec-out', 'screencap', '-p'], { encoding: null });
  const file = path.join(OUT, name + '.png');
  fs.writeFileSync(file, buf);
  console.log('SHOT ' + file);
}

/** 页面 + 该页的特征控件 id（用于确认真的切过去了）。 */
const PAGES = [
  ['nav_today', 'android-today', 'ring'],
  ['nav_list', 'android-list', 'btn_add'],
  ['nav_review', 'android-review', 'btn_tracked'],
  ['nav_settings', 'android-settings', 'row_account']
];

adbQuiet(['shell', 'settings', 'put', 'global', 'animator_duration_scale', '0']);
adbQuiet(['shell', 'pm', 'grant', PKG, 'android.permission.POST_NOTIFICATIONS']);

// 只拍浅色一套：不做深色模式，深色截图与浅色完全相同
for (const mode of ['no']) {
  const label = 'light';
  adbQuiet(['shell', 'cmd', 'uimode', 'night', mode]);
  sleep(1800);
  adbQuiet(['shell', 'am', 'force-stop', PKG]);
  sleep(800);
  adb(['shell', 'am', 'start', '-n', PKG + '/.MainActivity']);
  sleep(3500);
  // 首次启动（或清空数据后）会先显示引导页：检测到跳过按钮就先跳过
  if (findById(parseNodes(dumpXml()), 'btn_onboarding_skip')) {
    tapId('btn_onboarding_skip');
    sleep(1800);
  }
  for (const [nav, name, probe] of PAGES) {
    // 切页后用特征控件确认真的切过去了（最多重试 3 次）
    for (let attempt = 0; attempt < 3; attempt++) {
      tapId(nav);
      sleep(1400);
      if (findById(parseNodes(dumpXml()), probe)) break;
      console.log('  [warn] page not ready: ' + name);
    }
    shot(name + '-' + label);
  }
}
adbQuiet(['shell', 'cmd', 'uimode', 'night', 'no']);
console.log('done');
