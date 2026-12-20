#!/usr/bin/env node
/**
 * WCAG 2.1 对比度实测（SPEC §15.7）
 *
 * 零依赖：直接解析两端（Android / Windows）色板文件，逐对计算对比度，输出表格并给出是否达标。
 *   node tools/contrast-check.js            # 打印表格 + 汇总
 *   node tools/contrast-check.js --json     # 机器可读
 *
 * 退出码：0 = 全部达标；1 = 有未达标项。
 */
'use strict';

const fs = require('fs');
const path = require('path');

const ROOT = path.resolve(__dirname, '..');
const ANDROID_LIGHT = path.join(ROOT, 'android/app/src/main/res/values/colors.xml');
const ANDROID_NIGHT = path.join(ROOT, 'android/app/src/main/res/values-night/colors.xml');
const WIN_LIGHT = path.join(ROOT, 'windows/src/PomodoroPromise.App/Theme/Colors.xaml');
const WIN_DARK = path.join(ROOT, 'windows/src/PomodoroPromise.App/Theme/Colors.Dark.xaml');

function read(p) {
  if (!fs.existsSync(p)) return null;
  return fs.readFileSync(p, 'utf8');
}

/** Android colors.xml -> { name: '#RRGGBB' } */
function parseAndroid(xml) {
  const out = {};
  if (!xml) return out;
  const re = /<color\s+name="([^"]+)"\s*>([^<]+)<\/color>/g;
  let m;
  while ((m = re.exec(xml)) !== null) {
    out[m[1]] = normalizeHex(m[2]);
  }
  return out;
}

/** WPF ResourceDictionary -> { key: '#RRGGBB' } */
function parseWpf(xml) {
  const out = {};
  if (!xml) return out;
  const re = /<Color\s+x:Key="([^"]+)"\s*>([^<]+)<\/Color>/g;
  let m;
  while ((m = re.exec(xml)) !== null) {
    out[m[1]] = normalizeHex(m[2]);
  }
  return out;
}

function normalizeHex(v) {
  let s = (v || '').trim();
  if (s.startsWith('#')) s = s.slice(1);
  if (s.length === 8) s = s.slice(2);           // AARRGGBB -> RRGGBB
  if (s.length === 3) s = s.split('').map((c) => c + c).join('');
  return '#' + s.toUpperCase();
}

function srgb(c) {
  const v = c / 255;
  return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
}

function luminance(hex) {
  const h = hex.replace('#', '');
  const r = srgb(parseInt(h.slice(0, 2), 16));
  const g = srgb(parseInt(h.slice(2, 4), 16));
  const b = srgb(parseInt(h.slice(4, 6), 16));
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** WCAG 对比度 */
function contrast(a, b) {
  const l1 = luminance(a);
  const l2 = luminance(b);
  const hi = Math.max(l1, l2);
  const lo = Math.min(l1, l2);
  return (hi + 0.05) / (lo + 0.05);
}

// ---- 色板 ----
const aLight = parseAndroid(read(ANDROID_LIGHT));
const aDark = parseAndroid(read(ANDROID_NIGHT));
const wLight = parseWpf(read(WIN_LIGHT));
const wDark = parseWpf(read(WIN_DARK));

// Android 资源名 <-> WPF 键名
const MAP = [
  ['tomato', 'tomato', 'TomatoColor'],
  ['tomato_dark', 'tomato_dark', 'TomatoDarkColor'],
  ['on_primary', 'on_primary', 'OnPrimaryColor'],
  ['paper', 'paper', 'PaperColor'],
  ['card', 'card', 'CardColor'],
  ['ink', 'ink', 'InkColor'],
  ['muted', 'muted', 'MutedColor'],
  ['line', 'line', 'LineColor'],
  ['line_strong', 'line_strong', 'LineStrongColor'],
  ['ok', 'ok', 'OkColor'],
  ['warn', 'warn', 'WarnColor'],
  ['danger', 'danger', 'DangerColor'],
];

function pick(map, name, androidName) {
  if (map === 'android') return aLight[androidName] || aDark[androidName] || null;
  return wLight[name] || wDark[name] || null;
}

// ---- 待测对 ----
// kind: text(>=4.5) / graphic(>=3) / decorative(不适用)
const PAIRS = [
  ['ink', 'paper', 'text', '正文 on 页面底'],
  ['ink', 'card', 'text', '正文 on 卡片底'],
  ['muted', 'paper', 'text', '次要文字 on 页面底'],
  ['muted', 'card', 'text', '次要文字 on 卡片底'],
  ['danger', 'paper', 'text', '错误文字 on 页面底'],
  ['danger', 'card', 'text', '错误文字 on 卡片底'],
  ['on_primary', 'tomato_dark', 'text', '浅色主按钮文字 on tomato-dark'],
  ['on_primary', 'tomato', 'text', '深色主按钮文字 on tomato'],
  ['line_strong', 'paper', 'graphic', '输入框边框 on 页面底'],
  ['line_strong', 'card', 'graphic', '输入框边框 on 卡片底'],
  ['tomato', 'paper', 'graphic', '番茄红标记 on 页面底'],
  ['tomato', 'card', 'graphic', '番茄红标记 on 卡片底'],
  ['ok', 'paper', 'graphic', '成功标记 on 页面底'],
  ['ok', 'card', 'graphic', '成功标记 on 卡片底'],
  ['warn', 'paper', 'graphic', '警告标记 on 页面底'],
  ['warn', 'card', 'graphic', '警告标记 on 卡片底'],
  ['line', 'paper', 'decorative', '分隔线 on 页面底（装饰，不承载信息）'],
  ['card', 'paper', 'decorative', '卡片底 on 页面底（非交互容器）'],
];

function valueOf(mode, token, androidName) {
  if (mode === 'light') {
    if (mode === 'light' && token === 'on_primary') return aLight[androidName] || null;
  }
  return null;
}

function resolve(mode, token, androidName, wpkKey) {
  if (mode === 'light') {
    if (token === 'on_primary') {
      // 浅色主题主按钮底是 tomato-dark、文字是 on_primary
      return { fg: aLight[androidName], bg: aLight.tomato_dark };
    }
    if (token === 'tomato_dark' || token === 'tomato') {
      return { fg: aLight[token], bg: aLight.card };
    }
    return { fg: aLight[androidName] || aLight[token], bg: aLight[token === 'on_primary' ? 'card' : token] };
  }
  return null;
}

const rows = [];
for (const [fgToken, bgToken, kind, label] of PAIRS) {
  const entry = MAP.find((m) => m[0] === fgToken || m[1] === bgToken);
  // 前景 token -> android 资源名 / wpf 键
  const fgMap = MAP.find((m) => m[0] === fgToken) || [fgToken, fgToken, null];
  const bgMap = MAP.find((m) => m[0] === bgToken) || [bgToken, bgToken, null];

  let lightFg = aLight[fgMap[1]];
  let lightBg = aLight[bgMap[1]];
  let darkFg = aDark[fgMap[1]];
  let darkBg = aDark[bgMap[1]];

  // 主按钮：浅色底 tomato-dark；深色底 tomato
  if (fgToken === 'on_primary') {
    lightFg = aLight.on_primary; lightBg = aLight.tomato_dark;
    darkFg = aDark.on_primary; darkBg = aDark.tomato;
  }

  const threshold = kind === 'text' ? 4.5 : (kind === 'graphic' ? 3 : 0);
  const lightRatio = lightFg && lightBg ? contrast(lightFg, lightBg) : null;
  const darkRatio = darkFg && darkBg ? contrast(darkFg, darkBg) : null;
  const pass = kind === 'decorative' ? true
    : (lightRatio !== null && darkRatio !== null && lightRatio >= threshold && darkRatio >= threshold);

  rows.push({
    label, fg: fgToken, bg: bgToken, kind,
    threshold: kind === 'decorative' ? '不适用' : threshold.toFixed(1),
    light: lightRatio === null ? null : Number(lightRatio.toFixed(2)),
    dark: darkRatio === null ? null : Number(darkRatio.toFixed(2)),
    pass,
  });
}

// ---- 两端（Android / Windows）token 对齐检查 ----
const align = [];
for (const [androidName, _x, wpfKey] of MAP) {
  const aL = aLight[androidName];
  const wL = wLight[wpfKey];
  const aD = aDark[androidName];
  const wD = wDark[wpfKey];
  align.push({
    token: androidName,
    androidLight: aL, windowsLight: wL,
    androidDark: aD, windowsDark: wD,
    lightMatch: !!aL && !!wL && aL === wL,
    darkMatch: !!aD && !!wD && aD === wD,
  });
}

// ---- 输出 ----
const asJson = process.argv.includes('--json');
if (asJson) {
  console.log(JSON.stringify({ rows, align }, null, 2));
} else {
  console.log('=== WCAG 对比度实测（SPEC §15.7）===');
  console.log('| 前景 | 背景 | 用途 | 阈值 | 浅色 | 深色 | 结论 |');
  console.log('|---|---|---|---|---|---|---|');
  for (const r of rows) {
    const verdict = r.kind === 'decorative' ? '不适用（装饰性）' : (r.pass ? '通过' : '**不通过**');
    console.log('| ' + r.fg + ' | ' + r.bg + ' | ' + r.label + ' | ' + r.threshold + ' | '
      + (r.light === null ? 'n/a' : r.light.toFixed(2)) + ' | '
      + (r.dark === null ? 'n/a' : r.dark.toFixed(2)) + ' | ' + verdict + ' |');
  }
  console.log('');
  console.log('=== 两端 token 对齐（浅色 / 深色）===');
  for (const a of align) {
    console.log('  ' + a.token.padEnd(14)
      + ' android ' + String(a.androidLight).padEnd(9) + ' windows ' + String(a.windowsLight).padEnd(9)
      + ' | night android ' + String(a.androidDark).padEnd(9) + ' windows ' + String(a.windowsDark).padEnd(9)
      + ' | ' + (a.lightMatch && a.darkMatch ? '一致' : '不一致'));
  }
  const failed = rows.filter((r) => !r.pass);
  const misaligned = align.filter((a) => !a.lightMatch || !a.darkMatch);
  console.log('');
  console.log('结论：对比度未达标 ' + failed.length + ' 项；token 不一致 ' + misaligned.length + ' 项。');
  if (failed.length) {
    for (const r of failed) console.log('  不达标：' + r.label + ' 浅=' + r.light + ' 深=' + r.dark + ' 阈值=' + r.threshold);
  }
  if (misaligned.length) {
    for (const a of misaligned) console.log('  不一致：' + a.token);
  }
  if (failed.length || misaligned.length) process.exit(1);
}
