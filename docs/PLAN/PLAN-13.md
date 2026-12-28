# PLAN-13 清单页液态玻璃与今日任务清单重做

日期：2026-12-27
用户要求（原话要点）：
1. 今日活动大卡片做成模糊的液态玻璃效果；里面的总览换成更高级一点的动画，不要直接像这样显示数字。
2. 任务详情页改造：用户点最上面的任务卡跳转进去，显示今天一天的任务清单，可编辑，双击进入编辑状态；不要进度和操作（不属于这一页）；「新建任务」按钮放在这个页面里面、最后一个任务的下面。
3. 清单页当前任务卡：不需要上面的详情、开始、更多操作，只需要显示当前任务；需要几个番茄、内部打断、外部打断都要有对应的表示；设计好看一点，不用勾勾叉叉方框这种；多加动画特效。

## 0. 边界
- 不改 engine/local/sync/account/model/service/net 语义与接口调用；不 commit、restore/clean，不加 Gradle 依赖。
- Tomato Focus 单套配色；不新增 color token（透明度用 setAlpha / Paint.setAlpha 或复用既有 token），禁止硬编码 #RRGGBB。
- 既有 CRLF 保持 CRLF、LF 保持 LF；新增 XML/Java 用 CRLF；SPEC 只追加（§23 起）删除列 0；PLAN 文档 LF。
- 实现由 Task 工具调用小A（agent-0b7ab1b5a0f8），主线模拟器实拍验收。

## 1. 任务详情页 → 「今日任务清单」（G1）
- 入口：点清单页顶部选中的任务卡进入该页（保留原 TaskDetailActivity 文件/清单注册，标题改为「今日任务」/副标题当前日期 + 「任务清单」小印章；左上圆形玻璃返回 btn_detail_back）。空态大加号卡点击也进入该页。移除清单页舞台右上角的悬浮「＋」圆按钮（新建任务入口迁入详情页）。
- 页面内容：
  - 顶部小提示「双击任务可编辑」（12sp muted_ink，轻量动效）。
  - 今日任务清单：数据来自 today.committed（今天承诺任务），按现有顺序逐行展示。行内容只显示任务名称（MiSans Bold 16~17sp）+ 小号「预估 n 个番茄」（Nunito 数字，muted_ink），不做进度、不做打断、不做任何操作按钮。行样式可为票根/纸面行，带轻微入场错峰动画；不留删除/完成按钮在行外。
  - 双击行进入编辑状态：单击仅轻微按压反馈（不编辑）；双击（GestureDetector onDoubleTap）把该行原地切换为编辑卡片（或展开编辑区）：任务名称 et_title、预估番茄步进（btn_estimate_minus / et_estimate / btn_estimate_plus，1~99，Nunito）、计划外 sw_unplanned，已有任务编辑不提供日期切换（保持原 deadline 不变）；保存 btn_detail_save（保存）与取消 btn_detail_cancel；编辑态内可放「删除任务」文字按钮（btn_detail_delete，二次确认后调用现有删除接口/逻辑）。保存调用现有更新接口，成功后退出编辑并刷新列表；取消还原。同一时间只允许一行处于编辑态（或新建表单打开时关闭其他编辑）。
  - 新建任务按钮：放在最后一个任务行的下面（列表末尾），玻璃/主色胶囊按钮，id `btn_add`，文案「＋ 新建任务」。点击后在按钮下方展开新建任务票根表单（不跳新页）：任务名称 et_title、预估番茄步进（1~99）、日期 今天/未来（btn_date_today / btn_date_future + 未来日期行 et_deadline 点击 DatePickerDialog minDate=明天，ISO yyyy-MM-dd）、计划外 sw_unplanned，提交按钮 btn_detail_save（文案「创建任务」）与取消 btn_detail_cancel。
    * 新建且日期=今天：保存后沿用自动 POST /api/today/commit（当前已承诺 id + 新 id 去重）逻辑，出现在今日任务清单中；
    * 新建日期=未来：不自动提交，保存后从今日清单隐藏（后续在「未来任务」里可见），列表仍旧正常刷新；
    * 空清单时：列表区显示简洁空态文案（如「今天还没有任务，点下面新建一个」），下方仍显示新建任务按钮。
  - 保存/编辑/删除后重新读取 AppState 刷新页面；返回清单页时 ListFragment.onResume 刷新（已具备）。
  - 彻底移除该页原有进度（SlotsView/预估完成文字）、打断汇总、提示、以及开始专注/回到计时/完成/撤销/追加预估/事务钟/停止/加入承诺等操作区块和逻辑引用（保留文件里不再使用的旧 id 无意义；布局中删除）。旧 TaskDetailActivity 里引用的 AppController 方法可精简但不得改业务引擎。
- 本页不需要底部导航；顶部返回按钮可 finish() 回到清单页。清单页点击侧卡仍先切换选中；点选中卡进入本页。

## 2. 今日活动大卡：液态玻璃 + 总览动画 + 当前任务图形化（G2）
### 2.1 液态玻璃大卡
- 新增 ui/LiquidGlassPanelView.java（FrameLayout 容器，setWillNotDraw(false)），替换 today_activity_panel 的背景：
  - 浅色磨砂液态玻璃：圆角 32dp；底层为半透明乳白渐变 + 若干大尺寸柔光彩色光斑（用 @color/tile_tomato、@color/tile_indigo、@color/tile_teal、@color/tile_amber、@color/tomato_soft 等 token 低透明度 + RadialGradient 柔和绘制，边缘柔化）；顶部边缘高光、1dp 玻璃描边（@color/glass_rim/glass_hi 可用）；
  - 光斑缓慢漂移/呼吸（8~14s 周期，尊重 Motion.animationsEnabled()；关闭动画时静态）；可选一条很淡的斜向高光扫过（6~8s 一次，低透明度）；detach 时停动画；
  - 面板内大标题「今日活动」与日期改为 ink / muted_ink 保证在浅色玻璃上可读（对比检查），下面是悬浮白卡（保持 elevation 10~14dp + glass_shadow）。
  - 注意不能明显掉帧（onDraw 只画少量渐变形状；缓存 shader/Paint）。
### 2.2 今日总览 → 高级动画可视化（overview_card）
- 不再直接摆大数字静态文字。改为：
  * 左侧 96~108dp 圆形「番茄液面球」自定义 View（新 ui/LiquidOrbView.java）：圆形玻璃容器内动态液面（两层正弦波，缓慢起伏/上升），外圈进度弧；中心用滚动数字（新 ui/RollingNumberView.java 或 OdometerTextView 改造）显示今日番茄数，进入页面/数值变化时数字由 0 滚动到目标值；
  * 右侧两条可视化指标：① 完成进度：分段胶囊条或圆点进度（已完成/承诺总数，超过则全满），填充带弹性动画 + 小标签「已完成 x / y」；② 打断：小圆珠/波纹计数（今日内部+外部打断总数），珠子逐个弹出、有呼吸脉冲；小标签「今日打断 n 次」；
  * 数值变化时都平滑过渡；关闭动画时直接显示最终状态。保留 overview_card id；原 tv_overview_pomos 可挂在滚动数字/液面球容器或隐藏，tv_overview_done / tv_overview_marks 可保留在标签中（id 尽量保留）。
### 2.3 当前任务卡（current_card）简化 + 新图形表示
- 删除/隐藏：顶部「当前任务」标题行与「详情 ›」入口（btn_current_detail）、current_action_row（开始专注/回到计时 + 更多操作）、current_notice、current_lock_hint；卡片只展示当前任务。保留 current_title；空态 current_empty_hint 保留；current_card 仍为白色悬浮圆角卡 + elevation。
- 番茄数量表示：新增 ui/TomatoTokensView.java（或等效自定义 View）：按「共需 n 个番茄」绘制一排番茄图形（Canvas 画番茄圆果 + 叶子/蒂），已完成（usedSlots 或 slot filled）用 @color/tomato 实心 + 高光，未完成用描边/浅色（@color/line_strong 或 tomato_soft 填充 + tomato_text 轮廓）；支持动画：首次出现逐个弹入（stagger + OvershootInterpolator），数据变化时弹跳；关闭动画时静态。标签「共需 n 个番茄 · 已完成 k」用 MiSans + Nunito 数字（保留 current_metrics id）。
- 打断表示：新增两枚独立的小徽章（保留 current_marks 容器 id）：内部打断 = 思想/走神气泡图标（新增 vector ic_inner_thought.xml）+「内部 n」；外部打断 = 铃铛图标（新增 vector ic_outer_bell.xml）+「外部 n」；分别用 tile_tomato + tomato_text 与 tile_indigo + stat_text 着色；n>0 时徽章有轻呼吸/弹跳动画，n=0 时低饱和静态；不要把内部/外部用一个撇号/减号或纯文本混在一起。
- 当前任务卡整体加轻微漂浮/进场动画（如 shadow/translationY 缓慢呼吸 6s，尊重动画开关）。
- 清单页其余部分（舞台卡片、刻度尺、三张入口浮卡、sheet_* 弹层）不改；removed 逻辑引用需清理保证编译。

## 3. 实施步骤
- G1（小A）：TaskDetailActivity 改为今日任务清单（双击编辑 + 内联新建任务 btn_add 在最后任务下方 + 保存/删除逻辑）+ 清单页移除悬浮加号、点击卡进入详情页/空态进入详情页 + SPEC §23.1 + PLAN-13 记录；构建+68 单测+对比度+SPEC 删除列 0。
- G2（小A）：液态玻璃大卡 + LiquidOrbView/RollingNumberView 总览动画 + current_card 简化与 TomatoTokensView、内外部打断徽章图标 + 动效 + SPEC §23.2 + PLAN-13 记录；构建+单测+对比度。
- G3（主线）：模拟器实拍验证（清单页玻璃大卡/总览动画静态帧/当前任务卡/今日任务清单/双击编辑/新建任务）并小修收口。

## 4. 验收
- 构建 BUILD SUCCESSFUL、68 tests 通过；contrast-check 0/0；SPEC 删除列 0；无硬编码色值；行尾保持。
- 清单页：无悬浮加号；点任务卡进入今日任务清单；今日活动大卡呈模糊液态玻璃；总览为动态可视化（液面球/滚动数字/进度动画/打断珠）；当前任务卡无详情/开始/更多操作，只有标题、番茄图形数量、内部/外部打断徽章，无勾叉方框。
- 今日任务清单：显示今日任务、双击行可编辑保存、新建任务按钮在最后任务下方且可新建（今天自动加入清单，未来不加入），无进度与操作区块。

## G1 实施记录（小A，2026-12-27）
- 改动文件：android/app/src/main/res/layout/activity_task_detail.xml（重写，CRLF）、android/app/src/main/java/com/xy/promisepromise/ui/TaskDetailActivity.java（重写，CRLF）、android/app/src/main/res/layout/item_today_task_row.xml（新增，CRLF）、android/app/src/main/res/values/strings.xml（末尾追加 detail_title_tasks / detail_stamp_tasks / detail_hint_double_tap / detail_empty_tasks / detail_add_task / detail_estimate_fmt，CRLF）、android/app/src/main/res/layout/fragment_list.xml（移除舞台右上角悬浮 btn_add 并更新注释，LF）、android/app/src/main/java/com/xy/promisepromise/ui/ListFragment.java（移除 btnAddFab，openTaskDetail(null) 传 EXTRA_OPEN_NEW=true，LF）、android/app/src/main/res/layout/item_ticket_add_card.xml（注释，CRLF）、docs/SPEC.md（仅追加 §23.1，CRLF）。
- 实现要点：今日任务清单页数据 = AppState.today.committed，行只显示任务名称 + 「预估 n 个番茄」，票根纸面行 + Motion.enterUp 错峰入场；单击仅前景 ripple 按压反馈，GestureDetector.onDoubleTap 原地切换编辑卡片（et_title / 预估 1~99 步进 / sw_unplanned / btn_detail_save / btn_detail_cancel / btn_detail_delete 二次确认）；保存 PATCH /api/activities/{id}（原 deadline 原样回传）+ commitTodayIfNeeded；列表末尾 btn_add 展开 new_task_card（日期 今天/未来 + DatePickerDialog minDate=明天），今天保存后 POST /api/today/commit（已承诺 id + 新 id 去重），未来不提交不进入今日清单；空清单 tv_detail_empty；同一时间只允许一行编辑，行编辑与新建表单互斥；onResume 刷新；旧进度 / 打断 / 提示 / 开始专注 / 回到计时 / 完成 / 撤销 / 追加预估 / 事务钟 / 停止 / 加入承诺区块与引用全部清理；未改 engine/local/sync/account/model/service/net、未加依赖、未新增 color token、无硬编码 #RRGGBB、未 commit。
- 验证：gradlew --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL，68 tests / 0 failures / 0 errors；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0、新增列 680（仅追加 §23.1）；行尾：fragment_list / ListFragment LF，activity_task_detail / item_today_task_row / TaskDetailActivity / strings / item_ticket_add_card / SPEC CRLF，PLAN-13 LF。

## G2 实施记录（小A，2026-12-27）
- 新增文件：android/app/src/main/java/com/xy/promisepromise/ui/LiquidGlassPanelView.java、LiquidOrbView.java、RollingNumberView.java、TomatoTokensView.java、SegmentProgressView.java、MarkBeadsView.java，android/app/src/main/res/drawable/ic_inner_thought.xml、ic_outer_bell.xml（均 CRLF）。
- 改动文件：android/app/src/main/res/layout/fragment_list.xml（LF：today_activity_panel 改为 LiquidGlassPanelView，移除 bg_activity_panel 背景；overview_card 改为液面球+滚动数字+分段进度+打断珠；current_card 删标题行/详情/操作行/提示/锁定提示/SlotsView，加 current_tokens 番茄图形与两枚打断徽章；标题 ink、日期 muted_ink）、android/app/src/main/java/com/xy/promisepromise/ui/ListFragment.java（LF：新 View 绑定与 renderOverview/renderDetail 重写；清理 btnCurrentDetail/btnStartFocus/btnMore/currentNotice/currentLockHint/currentSlots/currentActionRow、marksSummary/marksSymbols/latestMark 及不可达的 sheet_current_actions Java 代码；当前任务卡漂浮与徽章呼吸/弹跳动画，onDestroyView 取消）、android/app/src/main/res/values/strings.xml（CRLF，末尾追加 overview_marks_today_fmt / current_tokens_fmt / current_inner_fmt / current_outer_fmt）、docs/SPEC.md（仅追加 §23.2，CRLF）。
- 实现要点：LiquidGlassPanelView = FrameLayout setWillNotDraw(false)，onDraw 画半透明乳白渐变 + 6 枚 RadialGradient 光斑（tile_tomato/tile_indigo/tile_teal/tile_amber/tomato_soft/indigo，9~14s 漂移与呼吸）+ 白色磨砂蒙层 + 顶部高光 + 7.2s 斜向扫光 + 1dp line α150/glass_rim 描边，缓存 shader/Paint，Motion.animationsEnabled() 关闭时静态，detach/不可见停 ticker；LiquidOrbView 104dp 玻璃球内两层正弦液面（高度=done/total）+ 气泡 + 外圈进度弧 + 780ms 弹性上升；RollingNumberView 900ms 滚动今日番茄数；SegmentProgressView 最多 12 段分段胶囊 720ms 弹性填充；MarkBeadsView 内部(tomato)/外部(indigo) 打断珠逐个弹入 + 呼吸脉冲；TomatoTokensView Canvas 番茄（圆果+叶+蒂+高光，已完成 tomato 实心、未完成 tomato_soft 填充+tomato_text 轮廓），首次错峰弹入、新增/新完成弹跳；当前任务卡删到仅标题 + 番茄图形 + 「共需 n 个番茄 · 已完成 k」+ 内部/外部徽章，徽章 n>0 呼吸/弹跳、n=0 低饱和静态，卡片整体 translationY 6s 呼吸。
- 未决 / 说明：sheet_current_actions.xml 布局保留未改，但清单页 btn_more 删除后无入口，其 Java 打开/绑定代码按「不留死代码」清理；bg_activity_panel.xml 保留文件不再引用；旧字符串 current_section_title / current_detail_entry / list_start_focus / list_back_to_timer / list_btn_more / list_marks_summary / list_marks_latest 保留未删。
- 验证：gradlew --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL，68 tests；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；改动/新增文件无硬编码 #RRGGBB；行尾 fragment_list / ListFragment LF，新增 Java / XML 与 strings CRLF，SPEC CRLF，PLAN-13 LF；未加依赖、未改 engine/local/sync/account/model/service/net、未 commit。

## G3 实施记录（小A，2026-12-27）
- 改动文件：ui/ListFragment.java（LF，renderOverview 口径统一为今日番茄进度）、ui/LiquidGlassPanelView.java（CRLF，视觉强化）、ui/LiquidOrbView.java（CRLF，浅液面 + 浪尖高光 + 空轨道）、ui/TomatoTokensView.java（CRLF，放大 + 已完成番茄待机呼吸）、res/layout/fragment_list.xml（LF，current_tokens 48dp/marginTop 6dp，两枚徽章 34dp/图标 18dp/文字 13sp）、res/values/strings.xml（CRLF，末尾追加 overview_pomo_progress_fmt / overview_pomo_empty）、docs/SPEC.md（仅追加 §23.3，CRLF）。未新增文件。
- 口径：completedPomos = s.today.pomodorosCompleted；plannedPomos = Σ e.slots.size()（空按 0）；ratio = plannedPomos <= 0 ? 0f : min(1f, completedPomos / plannedPomos)；tvOverviewDone 空态「今日还没有番茄计划」/ 进度「已完成 x / y 个番茄」；tvOverviewPomos 仍 completedPomos；tvOverviewMarks / overviewBeads 仍 innerMarks / outerMarks。
- 视觉 / 动效：液态玻璃 8 光斑（tomato/indigo/teal/amber α96~118 + tile_* α150~200，半径 0.52~0.76、漂移 8~16dp、周期 8.5~14s、呼吸 0.80~1.00）、底 card α150→header_start α126、veil α24、顶部高光 64dp α236、底部内阴影 30dp α96、rim 1.2dp、扫光 7.2s α150；液面球无进度保留 REST_LEVEL 0.07 浅液面、浪尖玻璃高光 α214、空轨道 line_strong α82；番茄 38dp/cell 44dp、已完成呼吸 2.6s/0.035 错峰 0.17；徽章 34dp/18dp/13sp/padding 11~14dp。
- 未决点更新：G2 未决点中「overview 口径为 done/total 与中心数字 pomodorosCompleted 不一致、0/3 时液面球全空」已在本轮统一为今日番茄进度（液面球 / 分段进度 / 标签同一口径，中心数字为已完成番茄数）；sheet_current_actions.xml、bg_activity_panel.xml、旧字符串（current_section_title / current_detail_entry / list_start_focus / list_back_to_timer / list_btn_more / list_marks_summary / list_marks_latest / overview_done_fmt）仍保留未删。模拟器实拍复验由主线执行（本轮未启动模拟器）。
- 验证：gradlew --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；改动 diff 新增行无硬编码 #RRGGBB、无新增 color token；行尾保持（fragment_list / ListFragment / PLAN-13 LF，LiquidGlassPanelView / LiquidOrbView / TomatoTokensView / strings / SPEC CRLF）；未加依赖、未改 engine/local/sync/account/model/service/net、未 commit。