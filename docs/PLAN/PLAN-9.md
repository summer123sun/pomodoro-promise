# PLAN-9 · Tomato Focus 设计系统 + 四页布局重构

> 状态：进行中（用户 2026-12-26 给出新结构、新配色与动画清单；配色**只用这一种**，深浅切换后续再做）
> 基线：HEAD `fb6df52` + PLAN-7 / PLAN-8 阶段 1 未提交改动
> 执行：实现类改动由小A（agent-0b7ab1b5a0f8）分三步完成；不 commit、不回滚已有改动

## 1. 用户决定（2026-12-26）

1. 页面顺序与默认页：**第 1 页清单（默认）→ 第 2 页计时器 → 第 3 页回顾 → 第 4 页设置**；`nav_today` id 保留，标题改「计时」。
2. 清单页：不要全部平铺；每个功能做成卡片、有立体感；用户选择/操作用弹出面板（BottomSheet / Dialog）承载。
3. 计时页：与清单页联动——用户在清单选任务点开始，或计时页对当前活动点开始，时间就开始；不再是旧的三段布局。
4. 回顾页：不直接照搬书里的词「鼓 · 缓冲区 · 绳子」，换成用户能看懂的说法（规则语义不变）。
5. 通用要求：液态玻璃质感、3D 层叠卡片、悬浮式交互；动画 = 页面进入、3D 卡片层叠、玻璃质感、底部导航、日历交互。
6. 配色：**Tomato Focus Design System**，现在只用这一套（后续再做主题切换）。

## 2. Tomato Focus 色板（唯一方案；浅/深资源写同值）

### 2.1 用户指定基础/功能色（一字不改）

| 角色 | 值 | token |
|---|---|---|
| 页面背景 | `#F7F3ED` | `paper` |
| 主要卡片 | `#FFFFFF` | `card` |
| 主要文字 | `#292724` | `ink` |
| 次要文字 | `#96918A` | `muted`（仅占位 / 装饰 / 大号辅助，不用作小字正文） |
| 专注主色 | `#E76F51` | `tomato` |
| 专注深色 | `#C95D48` | `tomato_dark` |
| 休息颜色 | `#A8B8A0` | `teal`（语义=休息色，token 名沿用避免大改） |
| 完成状态 | `#6D9B78` | `ok` |
| 统计强调 | `#7887C8` | `indigo`（语义=统计强调） |
| 提醒颜色 | `#E6A15D` | `amber`（语义=提醒色） |

### 2.2 派生可读色（为满足 4.5:1；不改用户原色）

| token | 值 | 用途 | 对比度 paper / card |
|---|---|---|---|
| `muted_ink` | `#726D66` | 实际次要文字（说明、副标题、标签） | 4.64 / 5.13 |
| `tomato_text` | `#B04E38` | 珊瑚强调文字 / 小图标 | 4.76 / 5.26 |
| `ok_text` | `#48745A` | 完成状态文字 / 图标（浅底） | 4.84 / 5.36 |
| `warn_text` | `#965E1C` | 提醒文字 / 图标（浅底） | 4.85 / 5.36 |
| `stat_text` | `#5E5A8F` | 统计强调文字 | 5.70 / 6.30 |
| `danger` | `#B8432E` | 错误 / 危险 | 4.90 / 5.41 |
| `line` | `#ECE5DB` | 发丝线 / 虚线（装饰） | — |
| `line_strong` | `#938A7E` | 输入框边框 / 强边界（图形 ≥3） | 3.08 / 3.40 |
| `tomato_soft` | `#26E76F51` | 主色淡底（15% alpha） | — |
| `on_primary` | `#FFFFFF` | 主按钮文字（按钮文字 **18sp bold**，按 WCAG 大字号 3:1 判定） | 对 tomato 3.09 / tomato_dark 4.08 |

### 2.3 共享 14 token（保持既有 token 名；Windows 键 `<Pascal>Color`+`Brush` 同值）

| token | 值 | 用途 |
|---|---|---|
| `indigo` | `#7887C8` | 统计强调填充 / 柱状图 / 选中指示器 / 图标（图形 ≥3） |
| `indigo_soft` | `#E9EBF7` | 统计淡底 / 选中胶囊 / 环轨道 |
| `amber` | `#E6A15D` | 提醒填充 / 图标底（上面放 ink 文字 6.82） |
| `teal` | `#A8B8A0` | 休息色填充（上面放 ink 文字 7.11） |
| `deep` | `#47527A` | 深蓝灰强调卡渐变起点（当前活动重点卡 / 节奏卡 / AI 预留卡） |
| `deep_2` | `#586494` | 深蓝灰强调卡渐变终点 |
| `on_deep` | `#FFFFFF` | 深底浅字（对 deep 7.62 / deep_2 5.73） |
| `on_deep_muted` | `#E4E8F6` | 深底次文字（对 deep 5.x / deep_2 4.68） |
| `tile_tomato` | `#FBE7E1` | 珊瑚图标底块 |
| `tile_indigo` | `#EAECF8` | 统计蓝图标底块 |
| `tile_amber` | `#FCF1E2` | 提醒琥珀图标底块 |
| `tile_teal` | `#EBF1E7` | 休息绿图标底块 |
| `header_start` | `#FCEDE6` | 页面顶部柔光渐变起点（ink 文字 13.05） |
| `header_end` | `#F7F3ED` | 顶部渐变终点 / 接页面底 |

### 2.4 Android 独有材质 token（同值写入 values 与 values-night）

`glass_fill #CCFFFFFF`、`glass_line #F2FFFFFF`、`glass_g1 #B3FFFFFF`、`glass_g2 #4DFFFFFF`、`glass_g3 #80FFFFFF`、`glass_hi #F2FFFFFF`、`glass_rim #B3FFFFFF`、`glass_shadow #29000000`、`nav_glass #F2FFFFFF`、`glass_glow_warm #4DE76F51`、`glass_glow_cool #3D7887C8`、`glass_glow_rose #33E6A15D`、`glass_stroke #F2FFFFFF`、`glass_highlight #66FFFFFF`、`sheet_strip #EFE9E0`、`scrim #66292420`（BottomSheet 遮罩，如需要）。

### 2.5 映射到 Android / Windows / 对比度脚本

- Android `values/colors.xml` 与 `values-night/colors.xml` 写同一套 Tomato Focus 值（用户：现在只要这一种，主题切换后续再做）；`forceDarkAllowed=false` 保持。
- Windows `Theme/Colors.xaml` 与 `Colors.Dark.xaml` 写同一套值（26 个共享 token 的 Color 与 Brush 同值；Windows 专用键不动）。
- `tools/contrast-check.js`：MAP 扩充派生 5 token（`muted_ink` / `tomato_text` / `ok_text` / `warn_text` / `stat_text`，Windows 键 `MutedInkColor` / `TomatoTextColor` / `OkTextColor` / `WarnTextColor` / `StatTextColor` 同步加进 xaml）；PAIRS 按新色板重排并保持既有语义行数与覆盖：文字 4.5、图形 3.0、装饰豁免；`on_primary` 两行按「按钮 18sp bold 大字号」阈值 3.0；`muted` 两行降为装饰豁免（实际小字用 `muted_ink` 行测试）；`ink` 对 `header_start/header_end` 新增 text 行。脚本必须输出 **0 未达标 / 0 token 不一致**，退出码 0。
- 标题 / 文字不能放在 `indigo` / `tomato` / `ok` / `warn` 纯色块上（浅色下文字对比不足）；这些颜色只做填充、图形、进度，需要文字时用 ink 或对应 `*_text`。

### 2.6 圆角 / 阴影 / 玻璃

- 圆角：主卡 28dp、卡片 24dp、内嵌 20dp、按钮/输入 16dp、胶囊 28dp、底栏 34dp、tile 14dp。
- 阴影：卡片 6dp、悬浮卡/玻璃 10dp、底栏 12dp；阴影色 `glass_shadow`。
- 玻璃：白卡 = `card` + 顶部 1/3 高光 + 1dp 暖白描边（`line`/白色）+ 柔阴影；深色强调卡 = `deep → deep_2` 135° + 玻璃高光。
- 背景 `bg_page_gradient`：`header_start → header_end（约 35%）→ paper`。

## 3. 通用组件与动画（零新增依赖）

- **玻璃卡组件**：`bg_glass_card_v2` / 统一 `bg_card`（白卡 + 顶部高光 + 细边 + 阴影）；图标块 `bg_tile_*`。
- **3D 层叠**：保留 `CardStackView`（#053）作为可复用层叠卡组件，计时/清单的「当前活动」卡使用层叠立体效果（前景卡 + 2 层浅色后卡，可按压缩放/上浮）。
- **弹出选择/操作**：`BottomSheetDialog`（material 自带，零新依赖）+ 玻璃圆角面板 `bg_sheet_panel`；清单页的当前活动操作、今日待办选择、计划外紧急都用弹出面板；新增/编辑活动、中断记录、删除确认沿用 Dialog 但换玻璃样式。
- **页面进入动画**：`Motion.enterUp / staggerIn`：标题下移淡入 + 卡片按序上浮 + 缩放弹性；切 Tab 120ms 淡入。
- **玻璃质感动画**：进入 / 按下时玻璃高光扫过（`Motion.sheen(View)`：在卡片/主按钮上叠一条低透明高光带单向扫过，600ms，不循环；系统关闭动画时不播）。
- **3D 卡片层叠动画**：卡片入场错位缩放 + 按压弹簧；CardStackView 拖动/回弹保留。
- **底部导航动画**：保留 #039/#041 弹簧胶囊指示器，颜色改 `indigo` 淡底 + 白卡/玻璃。
- **日历交互动画**：移植 lucian **#431 Date picker**（原文 `tmp/lucian/round4/lucian-431.html`）：月标题 + 前后月切换横向滑入、点日期选中圆弹簧滑到位、今天圆点、有记录日标点；↓ 新增 `ui/GlassCalendarView.java` 放回顾页。
- 所有动画尊重系统「移除动画」（`Motion.animationsEnabled`）。

## 4. 页面布局

### 4.1 清单页（第 1 Tab，默认；`nav_list` 排第一）
- 顶部：大标题「清单」+ 日期 + 玻璃胶囊「今日承诺 n/m」+ 右上玻璃圆形 `btn_add`（＋）。
- 卡片式分区（每块是一张悬浮玻璃/白卡，不再平铺长列表）：
  1. **当前活动 / 今日承诺卡**（深蓝灰 `deep→deep_2` 玻璃重点卡，3D 层叠）：活动标题（current_title）、预估方格（current_slots）、中断标记（current_marks）、状态提示（current_notice / todo_lock_notice）、**主按钮「开始专注」**（新增 `btn_start_focus`：设置当前活动并开始番茄钟 → 跳转计时 Tab）、**「更多操作」按钮**（`btn_more`：弹出 BottomSheet，内含 完成活动 btn_finish / 撤销完成 btn_undo_finish / 内部中断 btn_internal / 外部中断 btn_external / 追加预估格 reestimate_row(reestimate_count, btn_reestimate) / 事务钟40分钟 btn_transaction / 放弃（作废）btn_stop）。
  2. **今日待办卡**：显示摘要（数量 + 当前活动）+ 「选择今日任务」→ 弹出 BottomSheet，里面是 `todo_container`（点 ○ 设为当前活动，保留 btn_pick 语义）与锁定提示。空态在卡内一句引导。
  3. **计划外紧急卡**：摘要 + 弹出面板展示 `urgent_container`（可勾选处理）。空态一句。
  4. **活动清单卡**：搜索框 `et_search` + 4 个筛选 pill（`filter_all/open/done/unplanned` + `filter_indicator` 用 lucian #048 滑动下划线拉伸）+ 活动卡片列表 `activity_container`（每项独立白玻璃卡：图标块、标题、预估/期限、勾选框；行内更多菜单弹 Popup：编辑/删除）。
- 底部悬浮胶囊主按钮 `btn_commit`：「提交今日承诺（n）」。
- 保留全部既有 id 与业务调用（`/api/today/pick`、`/api/today/commit`、活动的增删改等语义不变）；被收进 BottomSheet 的视图：ListFragment 需在弹窗打开时绑定并渲染（不改变 LocalEndpoints 调用）。

### 4.2 计时页（第 2 Tab；`nav_today` 标题改「计时」）
- 顶部：大标题「计时」+ 日期 + 今日番茄玻璃胶囊。
- 当前活动 3D 层叠玻璃卡：图标块、标题、预估 n 番茄 / 已完成 k（无当前活动 → 引导卡 + 去清单按钮）。
- 计时环 `ring`（番茄色 `tomato`，休息时用 `teal` 休息色；轨道 `indigo_soft` / 淡灰）+ 中间状态/倒计时。
- 主按钮 `btn_primary`：空闲且有当前活动 →「开始专注」（直接开始）；运行中 →「暂停」；暂停 →「继续」；无活动 →「去清单选活动」。
- 三格统计做成悬浮玻璃小芯片：今日番茄 / 作废 / 预估剩余（`tv_stat_today/voided/remaining`）。
- 与清单联动：清单页 `btn_start_focus`（以及今日待办弹层选中后出现「开始专注」）→ 设置当前活动 + 开始番茄钟 → 切到计时 Tab。

### 4.3 回顾页（第 3 Tab）
- 顶部：大标题「回顾」+ 日期。
- **日历卡**（GlassCalendarView，#431）：月切换、日期格、今天圆点、有记录日标点；点日期选中弹簧动画 + 下面显示当日记录摘要（番茄数 / 预估偏差 / 追加预估次数 / 回顾步骤完成情况）。
- 统计 3 张玻璃小卡（`stat_avg_daily / stat_avg_per_activity / stat_avg_lead`，数字用 `stat_text` 或 ink，强调用 `indigo` 条形）。
- **节奏卡**（原「鼓 · 缓冲区 · 绳子」，id `rope` 保留；深蓝灰渐变卡 + 玻璃）：
  - 标题：鼓 · 缓冲区 · 绳子 → **「节奏与余量」**
  - 文案：鼓 →「近 7 日日均」；缓冲区 →「待办预估」；目标 →「建议上限」；状态 → 过剩→「待办偏多」、萧条→「待办偏少」、平衡→「节奏正常」；今日番茄 →「今日已完成」。
  - 新格式：`近 7 日日均 %1$s 个 · 待办预估 %2$d 个 · 建议上限 %3$d 个（按 %4$d 天）· %5$s · 今日已完成 %6$d 个`（%5$s 用新状态文案，不改 DrumBufferRope 里的 status key）。
- **记录表卡**：表头 日期 / 番茄数 / 预估偏差 / 追加预估次数；行可点跳到今日回顾（原逻辑）。
- **今日回顾卡**：四步按钮 `btn_tracked / btn_recorded / btn_processed / btn_visualized` + `stage_indicator` + 状态文案；保留原逻辑。
- 不改回顾/统计/规则引擎的任何计算与接口调用。

### 4.4 设置页（第 4 Tab）与子页
- 顶部「设置」+ 账号玻璃卡（头像/昵称/本地账号说明，`row_account`）。
- 分组悬浮白卡（行 = 彩色图标块 + 标题 + 摘要 + 箭头）：计时设置 `row_timer`、局域网同步 `row_sync`、后台响铃开关、数据（导出 `row_export` / 导入 `row_import`）、关于 `row_about`。保留全部 id。
- 子页（计时设置、局域网同步、本地账号、关于）与首次引导、活动弹窗、中断弹窗、编辑昵称弹窗统一 Tomato Focus 玻璃卡 + 胶囊按钮 + 彩色图标块；保留 id `et_server`、`btn_onboarding_skip`、`row_account` 等 theme-shots 依赖 id。
- 不改账号/同步/导出导入的业务逻辑（多账号与 AI 预留仍是后续阶段）。

## 5. 实施顺序（小A 分三步，每步构建 + 单测）

1. **步骤 A**：Tomato Focus 色板三处同步 + contrast-check 重排 + 主题/样式/drawable 基础换色 + 菜单顺序（清单第一）与默认 Tab、nav_today 标题「计时」+ SPEC §20.5。
2. **步骤 B**：清单页（卡片化 + 弹出面板 + 开始专注联动）+ 计时页（联动版）+ 公共弹出/玻璃/动画组件（含 sheen、BottomSheet）。
3. **步骤 C**：回顾页（日历 #431 + 用词 + 节奏卡）+ 设置页及子页/引导/弹窗换新 + SPEC §20.6~§20.8 + 全量验证。

## 6. 明确不做

- 不做深浅主题切换 UI（只此一套配色；values-night 与 light 同值）。
- 不改规则引擎 R1~R15、local/*、sync/*、account/*、model/*、service/*、net/* 的业务语义；不改 Windows UI（只同步色值）；不新增第三方依赖、位图、字体；不 commit。
- 多账号登录注册/数据隔离（阶段 3）、AI 分析预留接口（阶段 4）另行执行。

## 7. 变更记录

- 2026-12-26 收尾打磨（模拟器实拍验收，无 SPEC 变化、不改业务语义与接口调用）：
  1. 清单页无当前活动时隐藏 `btn_start_focus`（整行 `current_action_row`）与 `btn_more`，仅保留空态引导文案（深蓝灰卡上统一 `on_deep_muted` / `on_deep` / `tile_tomato` / `tile_amber`，不用 `muted_ink`）。
  2. 清单页 `btn_commit` 从覆盖层改为底部停靠区（根布局：顶部固定标题 + `ScrollView(weight=1)` + 底部停靠区），滚动内容不再被遮挡；胶囊主按钮 + 16dp 边距 + 8dp elevation。
  3. 计时页无当前活动时隐藏卡内 `btn_timer_go_list`（整卡点击跳清单 + 底部主按钮「去清单选活动」已足够）。
  4. 次级/弹层/空态按钮统一玻璃胶囊：`PP.Button.Pill` / `PP.Button.Compact` / `PP.Button.Secondary` / `PP.Button.Danger` 改为 22dp 圆角 + `paper` 浅底 + 1dp `line_strong` 细边 + ink/danger 字 14sp bold；新增 `PP.Button.PillPrimary`（实色 `tomato_dark` + 白字 18sp bold）用于弹层主操作「完成活动」；`EmptyStateView` 程序化按钮同步（主行动实心 18sp bold / 次级玻璃胶囊）；`reestimate_count` 输入内容 ink、hint muted。
