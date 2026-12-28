#!/usr/bin/env node
/**
 * WCAG 2.1 对比度实测（SPEC §15.7 / §20.5 · Tomato Focus 色板）
 *
 * 零依赖：直接解析四份色板文件（Android values / values-night、Windows Colors / Colors.Dark），
 * 逐对计算对比度并输出表格；同时校验 31 个 token 在四份色板中逐项一致。
 *   node tools/contrast-check.js            # 打印表格 + 汇总
 *   node tools/contrast-check.js --json     # 机器可读
 *
 * 阈值：text >= 4.5；largeText >= 3.0（主按钮 18sp bold，按 WCAG 大字号判定）；
 *       graphic >= 3.0；decorative 不适用（仅装饰，不承载信息）。
 * 退出码：0 = 全部达标且 token 一致；1 = 有未达标项或 token 不一致。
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

/** WPF ResourceDictionary -> { key: '#RRGGBB' }（只取 <Color>，Brush 由对齐检查另行核对） */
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
const aNight = parseAndroid(read(ANDROID_NIGHT));
const wLight = parseWpf(read(WIN_LIGHT));
const wDark = parseWpf(read(WIN_DARK));

// Android 资源名 <-> WPF 键名（31 token = 核心 12 + 派生 5 + 共享 14；PLAN-9 §2）
const MAP = [
  // 核心 12（tomato_soft 仅 Android 颜色 / Windows 仅 Brush，不进 MAP）
  ['tomato', 'TomatoColor'],
  ['tomato_dark', 'TomatoDarkColor'],
  ['on_primary', 'OnPrimaryColor'],
  ['paper', 'PaperColor'],
  ['card', 'CardColor'],
  ['ink', 'InkColor'],
  ['muted', 'MutedColor'],
  ['line', 'LineColor'],
  ['line_strong', 'LineStrongColor'],
  ['ok', 'OkColor'],
  ['warn', 'WarnColor'],
  ['danger', 'DangerColor'],
  // 派生可读色 5（PLAN-9 §2.2）
  ['muted_ink', 'MutedInkColor'],
  ['tomato_text', 'TomatoTextColor'],
  ['ok_text', 'OkTextColor'],
  ['warn_text', 'WarnTextColor'],
  ['stat_text', 'StatTextColor'],
  // 共享 14（PLAN-9 §2.3）
  ['indigo', 'IndigoColor'],
  ['indigo_soft', 'IndigoSoftColor'],
  ['amber', 'AmberColor'],
  ['teal', 'TealColor'],
  ['deep', 'DeepColor'],
  ['deep_2', 'Deep2Color'],
  ['on_deep', 'OnDeepColor'],
  ['on_deep_muted', 'OnDeepMutedColor'],
  ['tile_tomato', 'TileTomatoColor'],
  ['tile_indigo', 'TileIndigoColor'],
  ['tile_amber', 'TileAmberColor'],
  ['tile_teal', 'TileTealColor'],
  ['header_start', 'HeaderStartColor'],
  ['header_end', 'HeaderEndColor'],
];

const THRESHOLD = { text: 4.5, largeText: 3.0, graphic: 3.0, decorative: 0 };

// ---- 待测对（PLAN-9 §2.5：文字 4.5 / 大字号 3.0 / 图形 3.0 / 装饰豁免） ----
const PAIRS = [
  // 文字（>= 4.5）
  ['ink', 'paper', 'text', '正文 on 页面底'],
  ['ink', 'card', 'text', '正文 on 卡片底'],
  ['muted_ink', 'paper', 'text', '次要文字 on 页面底'],
  ['muted_ink', 'card', 'text', '次要文字 on 卡片底'],
  ['danger', 'paper', 'text', '错误文字 on 页面底'],
  ['danger', 'card', 'text', '错误文字 on 卡片底'],
  ['tomato_text', 'paper', 'text', '珊瑚强调文字 on 页面底'],
  ['tomato_text', 'card', 'text', '珊瑚强调文字 on 卡片底'],
  ['ok_text', 'paper', 'text', '完成状态文字 on 页面底'],
  ['ok_text', 'card', 'text', '完成状态文字 on 卡片底'],
  ['warn_text', 'paper', 'text', '提醒文字 on 页面底'],
  ['warn_text', 'card', 'text', '提醒文字 on 卡片底'],
  ['stat_text', 'paper', 'text', '统计强调文字 on 页面底'],
  ['stat_text', 'card', 'text', '统计强调文字 on 卡片底'],
  ['on_deep', 'deep', 'text', '深底浅字 on deep'],
  ['on_deep', 'deep_2', 'text', '深底浅字 on deep_2'],
  ['on_deep_muted', 'deep', 'text', '深底次文字 on deep'],
  ['on_deep_muted', 'deep_2', 'text', '深底次文字 on deep_2'],
  ['ink', 'header_start', 'text', '头部文字 on header_start'],
  ['ink', 'header_end', 'text', '头部文字 on header_end'],

  // 大字号文字（>= 3.0）：主按钮文字 18sp bold，按 WCAG 大字号判定
  ['on_primary', 'tomato_dark', 'largeText', '主按钮文字（18sp bold）on tomato_dark'],
  ['on_primary', 'tomato', 'largeText', '主按钮文字（18sp bold）on tomato'],

  // 图形 / 图标（>= 3.0）
  ['line_strong', 'paper', 'graphic', '输入框边框 on 页面底'],
  ['line_strong', 'card', 'graphic', '输入框边框 on 卡片底'],
  ['tomato', 'card', 'graphic', '番茄标记 on 卡片底'],
  ['ok', 'card', 'graphic', '完成标记 on 卡片底'],
  ['indigo', 'paper', 'graphic', '统计强调标记 on 页面底'],
  ['indigo', 'card', 'graphic', '统计强调标记 on 卡片底'],
  ['tomato_text', 'tile_tomato', 'graphic', '珊瑚图标 on tile_tomato'],
  ['stat_text', 'tile_indigo', 'graphic', '统计蓝图标 on tile_indigo'],
  ['warn_text', 'tile_amber', 'graphic', '提醒琥珀图标 on tile_amber'],
  ['ok_text', 'tile_teal', 'graphic', '休息绿图标 on tile_teal'],

  // 装饰（豁免）：muted #96918A 仅占位 / 装饰 / 大号辅助；线、容器底不承载信息
  ['line', 'paper', 'decorative', '分隔线 on 页面底（装饰，不承载信息）'],
  ['card', 'paper', 'decorative', '卡片底 on 页面底（非交互容器）'],
  ['muted', 'paper', 'decorative', '占位 / 装饰 / 大号辅助 on 页面底（小字用 muted_ink）'],
  ['muted', 'card', 'decorative', '占位 / 装饰 / 大号辅助 on 卡片底（小字用 muted_ink）'],
];

const rows = [];
for (const [fgToken, bgToken, kind, label] of PAIRS) {
  const lightFg = aLight[fgToken];
  const lightBg = aLight[bgToken];
  const darkFg = aNight[fgToken];
  const darkBg = aNight[bgToken];
  const threshold = THRESHOLD[kind];
  const lightRatio = lightFg && lightBg ? contrast(lightFg, lightBg) : null;
  const darkRatio = darkFg && darkBg ? contrast(darkFg, darkBg) : null;
  let pass;
  if (lightRatio === null || darkRatio === null) {
    pass = false;
  } else if (kind === 'decorative') {
    pass = true;
  } else {
    pass = lightRatio >= threshold && darkRatio >= threshold;
  }
  rows.push({
    label, fg: fgToken, bg: bgToken, kind,
    threshold: kind === 'decorative' ? '不适用' : threshold.toFixed(1),
    light: lightRatio === null ? null : Number(lightRatio.toFixed(2)),
    dark: darkRatio === null ? null : Number(darkRatio.toFixed(2)),
    pass,
  });
}

// ---- 四份色板 token 对齐检查（Android 浅 / Android 夜 / Windows 浅 / Windows 深） ----
const align = [];
for (const [androidName, wpfKey] of MAP) {
  const aL = aLight[androidName] || null;
  const wL = wLight[wpfKey] || null;
  const aD = aNight[androidName] || null;
  const wD = wDark[wpfKey] || null;
  align.push({
    token: androidName,
    androidLight: aL, windowsLight: wL,
    androidDark: aD, windowsDark: wD,
    match: !!aL && !!wL && !!aD && !!wD && aL === wL && aD === wD && aL === aD,
  });
}

// ---- 输出 ----
const asJson = process.argv.includes('--json');
if (asJson) {
  console.log(JSON.stringify({ rows, align }, null, 2));
} else {
  console.log('=== WCAG 对比度实测（SPEC §15.7 / §20.5 · Tomato Focus）===');
  console.log('| 前景 | 背景 | 用途 | 阈值 | 浅色 | 深色 | 结论 |');
  console.log('|---|---|---|---|---|---|---|');
  for (const r of rows) {
    const verdict = r.kind === 'decorative'
      ? '不适用（装饰性）'
      : (r.pass ? '通过' : '**不通过**');
    console.log('| ' + r.fg + ' | ' + r.bg + ' | ' + r.label + ' | ' + r.threshold + ' | '
      + (r.light === null ? 'n/a' : r.light.toFixed(2)) + ' | '
      + (r.dark === null ? 'n/a' : r.dark.toFixed(2)) + ' | ' + verdict + ' |');
  }
  console.log('');
  console.log('=== 两端 token 对齐（Android 浅 / Android 夜 / Windows 浅 / Windows 深，共 ' + align.length + ' token）===');
  for (const a of align) {
    console.log('  ' + a.token.padEnd(14)
      + ' android ' + String(a.androidLight).padEnd(9) + ' windows ' + String(a.windowsLight).padEnd(9)
      + ' | night android ' + String(a.androidDark).padEnd(9) + ' windows ' + String(a.windowsDark).padEnd(9)
      + ' | ' + (a.match ? '一致' : '不一致'));
  }
  const failed = rows.filter((r) => !r.pass);
  const misaligned = align.filter((a) => !a.match);
  console.log('');
  console.log('结论：共 ' + rows.length + ' 行配对 / ' + align.length + ' token；对比度未达标 '
    + failed.length + ' 项；token 不一致 ' + misaligned.length + ' 项。');
  if (failed.length) {
    for (const r of failed) {
      console.log('  不达标：' + r.label + ' 浅=' + r.light + ' 深=' + r.dark + ' 阈值=' + r.threshold);
    }
  }
  if (misaligned.length) {
    for (const a of misaligned) console.log('  不一致：' + a.token);
  }
  if (failed.length || misaligned.length) process.exit(1);
}
