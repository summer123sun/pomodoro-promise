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
 *
 * ===== 批次 4 / P1-9 升级说明 =====
 * 1) alpha 不再被砍掉。旧版 normalizeHex() 直接把 #AARRGGBB 的 alpha 砍掉，
 *    于是 #CCFFFFFF 被当成纯白算，玻璃色一律按「不透明白」处理，比值虚高。
 *    现在保留 alpha，并在算对比度前把带 alpha 的颜色**合成到其实际背板**上
 *    （over(fg, bg)），背板取法见下方 BACKDROP_TOKEN 的说明。
 * 2) 覆盖范围从「一半 token」扩到玻璃系列（glass_*）。glass_* 是 Android 独有材质色，
 *    Windows Theme/Colors.xaml 里没有对应键（见 colors.xml 注释），
 *    所以它们的「两端」指的是 Android 浅色 / 夜色两份色板；两列都会被算。
 * 3) 深色口径如实标注：深色模式其实没有实现（values-night/colors.xml 与 values/colors.xml
 *    逐项同值，Windows Colors.Dark.xaml 与 Colors.xaml 亦同值）。
 *    脚本保留「夜色 == 浅色」这条现状约束，但不再让人误以为在跑深色检查，
 *    详见下面 DARK_MODE_NOTE 的输出。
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

/**
 * 解析颜色 -> { r, g, b, a }，a 为 0..1。
 * 支持 #RGB / #RRGGBB / #AARRGGBB（Android colors.xml 与 WPF <Color> 都是 AARRGGBB）。
 */
function parseColor(v) {
  let s = (v || '').trim();
  if (s.startsWith('#')) s = s.slice(1);
  if (s.length === 3) s = s.split('').map((c) => c + c).join('');
  if (s.length === 6) s = 'FF' + s;              // 不透明，隐含 alpha=FF
  if (s.length !== 8) return null;
  return {
    a: parseInt(s.slice(0, 2), 16) / 255,
    r: parseInt(s.slice(2, 4), 16),
    g: parseInt(s.slice(4, 6), 16),
    b: parseInt(s.slice(6, 8), 16),
  };
}

/** Android colors.xml -> { name: '#AARRGGBB' } */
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

/** WPF ResourceDictionary -> { key: '#AARRGGBB' }（只取 <Color>，Brush 由对齐检查另行核对） */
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

/**
 * 归一化为 #AARRGGBB。
 * 旧版会把 8 位的 alpha 直接砍掉（#CCFFFFFF -> #FFFFFF），导致玻璃色被当成不透明纯白。
 * 现在保留 alpha，两端对齐检查也按 AARRGGBB 逐项比（6 位会补成 FF）。
 */
function normalizeHex(v) {
  let s = (v || '').trim();
  if (s.startsWith('#')) s = s.slice(1);
  if (s.length === 3) s = s.split('').map((c) => c + c).join('');
  if (s.length === 6) s = 'FF' + s;
  return '#' + s.toUpperCase();
}

function srgb(c) {
  const v = c / 255;
  return v <= 0.03928 ? v / 12.92 : Math.pow((v + 0.055) / 1.055, 2.4);
}

function luminance(c) {
  return 0.2126 * srgb(c.r) + 0.7152 * srgb(c.g) + 0.0722 * srgb(c.b);
}

/** WCAG 对比度 */
function contrast(a, b) {
  const l1 = luminance(a);
  const l2 = luminance(b);
  const hi = Math.max(l1, l2);
  const lo = Math.min(l1, l2);
  return (hi + 0.05) / (lo + 0.05);
}

/** 把带 alpha 的前景合成到不透明背板上（src-over） */
function over(fg, bg) {
  const a = fg.a;
  return {
    a: 1,
    r: Math.round(fg.r * a + bg.r * (1 - a)),
    g: Math.round(fg.g * a + bg.g * (1 - a)),
    b: Math.round(fg.b * a + bg.b * (1 - a)),
  };
}

function toHex(c) {
  const h = (n) => n.toString(16).toUpperCase().padStart(2, '0');
  return '#' + h(c.r) + h(c.g) + h(c.b);
}

/**
 * 背板（backdrop）取法 —— 半透明玻璃色必须落到真实背板上再算。
 *
 * BACKDROP_TOKEN = 'paper'（页面暖白纸底）
 *   来源：android/app/src/main/res/values/colors.xml 的 <color name="paper">#F7F3ED</color>
 *        （SPEC §20.5 Tomato Focus 色板基准，与 Windows Theme/Colors.xaml 的 PaperColor 同值）。
 *   依据：页面底 drawable res/drawable/bg_page_gradient.xml 的渐变末端色就是 @color/paper
 *        （顶部是 header_start #FCEDE6，更暖一档；两者亮度接近，结论不随背板在二者间切换而改变，
 *          故对关键玻璃行额外用 header_start 复核一遍）。
 *   清单页 / 回顾页 / 反思页的玻璃卡（GlassCardView / GlassCardDrawable / bg_card.xml）
 *   都叠在这一层暖白纸底上，所以「玻璃填充 + 文字」的真实底色是
 *   玻璃色按 alpha 合成到 paper 之后的颜色，而不是玻璃色本身。
 *
 * 'deep'（#47527A 深色卡）只在 PP.Button.Glass 这类「深色卡上的玻璃按钮」上用到，
 * 作为可覆盖背板单独指定。
 */
const BACKDROP_TOKEN = 'paper';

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
// 每一行：[前景 token, 背景 token, 判定类别, 用途说明, 可选背板 token]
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

  // ===== 玻璃系列（批次 4 新增覆盖）=====
  // 玻璃「填充」承载文字：底色 = 玻璃色按 alpha 合成到页面暖白纸底（paper）之后的实际颜色。
  // 承载文字的玻璃卡：GlassCardDrawable（玻璃卡面板）/ GlassPanelDrawable（面板）/ bg_card.xml（清单页主卡）
  ['ink', 'glass_warm', 'text', '卡片正文 on 玻璃卡底（glass_warm，玻璃卡面板填充）'],
  ['muted_ink', 'glass_warm', 'text', '卡片次要文字 on 玻璃卡底（glass_warm）'],
  ['tomato_text', 'glass_warm', 'text', '珊瑚强调文字 on 玻璃卡底（glass_warm）'],
  ['stat_text', 'glass_warm', 'text', '回顾页统计强调文字 on 玻璃卡底（glass_warm）'],
  ['ok_text', 'glass_warm', 'text', '完成状态文字 on 玻璃卡底（glass_warm）'],
  ['warn_text', 'glass_warm', 'text', '提醒文字 on 玻璃卡底（glass_warm）'],
  ['ink', 'glass_warm_fill', 'text', '清单页主卡正文 on glass_warm_fill（半透明，落到页面暖白纸底）'],
  ['muted_ink', 'glass_warm_fill', 'text', '清单页主卡次要文字 on glass_warm_fill'],
  ['ink', 'glass_warm_fill', 'text', '清单页主卡正文 on glass_warm_fill（背板改取页面顶 header_start 复核）', 'header_start'],
  ['ink', 'glass_fill', 'text', '玻璃底正文 on glass_fill（落到页面暖白纸底）'],
  ['muted_ink', 'glass_fill', 'text', '玻璃底次要文字 on glass_fill（落到页面暖白纸底）'],
  ['ink', 'glass_fill', 'text', '玻璃按钮文字 on glass_fill（落到 deep 深色卡）', 'deep'],

  // 玻璃「描边」：1dp 白色玻璃斜面高光，不承载状态信息（组件边界由填充与背板的高对比承担），
  // 按 WCAG 1.4.11 归为装饰性，豁免阈值；但实测比值照样打印出来备查，不藏。
  ['glass_rim', 'glass_fill', 'decorative', '玻璃按钮描边 glass_rim on 玻璃填充底（装饰性斜面高光）'],
  ['glass_stroke', 'paper', 'decorative', '面板描边 glass_stroke on 页面底（装饰性斜面高光）'],
  ['glass_line', 'paper', 'decorative', '玻璃描边 glass_line on 页面底（装饰性斜面高光）'],
  ['glass_refract', 'paper', 'decorative', '亮边内侧冷色折射 glass_refract on 页面底（装饰）'],
  ['glass_hi', 'paper', 'decorative', '顶部白色高光 glass_hi on 页面底（装饰）'],
  ['nav_glass', 'paper', 'decorative', '底栏悬浮玻璃胶囊底 nav_glass on 页面底（装饰性容器底）'],
  ['glass_shadow', 'paper', 'decorative', '玻璃落影 / 按压涟漪 glass_shadow on 页面底（装饰性阴影与瞬时反馈）'],

  // 装饰（豁免）：muted #96918A 仅占位 / 装饰 / 大号辅助；线、容器底不承载信息
  ['line', 'paper', 'decorative', '分隔线 on 页面底（装饰，不承载信息）'],
  ['card', 'paper', 'decorative', '卡片底 on 页面底（非交互容器）'],
  ['muted', 'paper', 'decorative', '占位 / 装饰 / 大号辅助 on 页面底（小字用 muted_ink）'],
  ['muted', 'card', 'decorative', '占位 / 装饰 / 大号辅助 on 卡片底（小字用 muted_ink）'],
];

/**
 * 已知豁免清单：形如 'fg|bg|kind' 的键。命中且未豁免即视为门禁失败。
 * 本轮（P1-9）没有调色，也没有新增豁免；留空以便后续把真实不达标项挂进来而不是悄悄放过。
 */
const WAIVERS = [];

const DARK_MODE_NOTE = [
  '深色未实现：暂要求夜色与浅色同值。',
  '  · 事实：android/app/src/main/res/values-night/colors.xml 与 values/colors.xml 逐项同值；',
  '    windows/src/PomodoroPromise.App/Theme/Colors.Dark.xaml 与 Colors.xaml 亦同值。',
  '  · 所以下表的「夜(同浅)」列不是深色模式实测，只是浅色值的复算；',
  '    把它当成深色门禁会得到虚假的安全感（这正是旧版脚本让人误以为在跑深色检查的地方）。',
  '  · 现状约束保留：token 对齐检查仍要求「夜色 == 浅色」，等深色模式真正落地后它才会变成深色门禁。',
].join('\n');

/** 计算一对前景/背景在给定背板上的实际对比度 */
function evalPair(fgHex, bgHex, backdropHex) {
  const fg = parseColor(fgHex);
  const bg = parseColor(bgHex);
  const back = parseColor(backdropHex);
  if (!fg || !bg || !back) return null;
  // 背景若带 alpha，先合成到背板，得到真实底色
  const realBg = bg.a >= 1 ? bg : over(bg, back);
  // 前景若带 alpha，再合成到真实底色
  const realFg = fg.a >= 1 ? fg : over(fg, realBg);
  return {
    ratio: contrast(realFg, realBg),
    fgHex: toHex(realFg),
    bgHex: toHex(realBg),
    backdrop: backdropHex,
  };
}

const rows = [];
for (const [fgToken, bgToken, kind, label, backdropToken] of PAIRS) {
  const back = backdropToken || BACKDROP_TOKEN;
  const lightBgToken = back;
  const light = evalPair(aLight[fgToken], aLight[bgToken], aLight[lightBgToken]);
  const dark = evalPair(aNight[fgToken], aNight[bgToken], aNight[lightBgToken]);
  const threshold = THRESHOLD[kind];
  let pass;
  if (light === null || dark === null) {
    pass = false;
  } else if (kind === 'decorative') {
    pass = true;
  } else {
    pass = light.ratio >= threshold && dark.ratio >= threshold;
  }
  const key = fgToken + '|' + bgToken + '|' + kind + '|' + (backdropToken || '');
  rows.push({
    label, fg: fgToken, bg: bgToken, kind,
    backdrop: back,
    threshold: kind === 'decorative' ? '不适用' : threshold.toFixed(1),
    light: light === null ? null : Number(light.ratio.toFixed(2)),
    dark: dark === null ? null : Number(dark.ratio.toFixed(2)),
    lightBgHex: light === null ? null : light.bgHex,
    darkBgHex: dark === null ? null : dark.bgHex,
    waived: WAIVERS.indexOf(key) >= 0,
    key,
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
  console.log(JSON.stringify({ rows, align, darkModeNote: DARK_MODE_NOTE }, null, 2));
} else {
  console.log('=== WCAG 对比度实测（SPEC §15.7 / §20.5 · Tomato Focus）===');
  console.log('');
  console.log('⚠ ' + DARK_MODE_NOTE);
  console.log('');
  console.log('背板：半透明玻璃色先按 alpha 合成到「页面暖白纸底」paper（#F7F3ED，' +
    '来源 android/app/src/main/res/values/colors.xml，页面底 bg_page_gradient.xml 末端色）再算对比度；' +
    '「实际底色」列给出合成后的真实底色。');
  console.log('');
  console.log('| 前景 | 背景 | 用途 | 阈值 | 实际底色 | 浅色 | 夜(同浅) | 结论 |');
  console.log('|---|---|---|---|---|---|---|---|');
  for (const r of rows) {
    const verdict = r.kind === 'decorative'
      ? '不适用（装饰性，实测比值见左）'
      : (r.pass ? '通过' : '**不通过**');
    console.log('| ' + r.fg + ' | ' + r.bg + ' | ' + r.label + ' | ' + r.threshold + ' | '
      + (r.lightBgHex === null ? 'n/a' : r.lightBgHex) + ' | '
      + (r.light === null ? 'n/a' : r.light.toFixed(2)) + ' | '
      + (r.dark === null ? 'n/a' : r.dark.toFixed(2)) + ' | ' + verdict + ' |');
  }
  console.log('');
  console.log('=== 两端 token 对齐（Android 浅 / Android 夜 / Windows 浅 / Windows 深，共 ' + align.length + ' token）===');
  console.log('（约束含义：深色未实现，暂要求夜色与浅色同值；不是深色模式实测。）');
  for (const a of align) {
    console.log('  ' + a.token.padEnd(14)
      + ' android ' + String(a.androidLight).padEnd(9) + ' windows ' + String(a.windowsLight).padEnd(9)
      + ' | night android ' + String(a.androidDark).padEnd(9) + ' windows ' + String(a.windowsDark).padEnd(9)
      + ' | ' + (a.match ? '一致' : '不一致'));
  }
  const failed = rows.filter((r) => !r.pass);
  const misaligned = align.filter((a) => !a.match);
  const glassRows = rows.filter((r) => r.fg.indexOf('glass_') === 0 || r.bg.indexOf('glass_') === 0
    || r.fg === 'nav_glass');
  const glassTextRows = glassRows.filter((r) => r.kind !== 'decorative');
  console.log('');
  console.log('=== 玻璃系列覆盖小结 ===');
  console.log('  玻璃相关行 ' + glassRows.length + ' 条，其中承载信息的（text/largeText/graphic）'
    + glassTextRows.length + ' 条，装饰性豁免 ' + (glassRows.length - glassTextRows.length) + ' 条。');
  console.log('  玻璃填充上的文字最小比值：'
    + Math.min.apply(null, glassTextRows.map((r) => Math.min(r.light, r.dark))).toFixed(2)
    + '（阈值 ' + Math.min.apply(null, glassTextRows.map((r) => Number(r.threshold))).toFixed(1) + '）。');
  console.log('');
  console.log('结论：共 ' + rows.length + ' 行配对 / ' + align.length + ' token；对比度未达标 '
    + failed.length + ' 项；token 不一致 ' + misaligned.length + ' 项。');
  if (failed.length) {
    for (const r of failed) {
      console.log('  不达标：' + r.label + ' 浅=' + r.light + ' 夜(同浅)=' + r.dark
        + ' 阈值=' + r.threshold + ' 实际底色=' + r.lightBgHex + (r.waived ? '（已豁免）' : ''));
    }
  }
  if (misaligned.length) {
    for (const a of misaligned) console.log('  不一致：' + a.token);
  }
  if (failed.length || misaligned.length) process.exit(1);
}
