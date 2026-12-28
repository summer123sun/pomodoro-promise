# PLAN-10 · 第二轮布局调整（任务卡 / 计时页 / 日历特效 / 去大标题）

> 状态：执行中（用户 2026-12-26 15:25 最新反馈）
> 基线：HEAD `fb6df52` + PLAN-7/8/9 未提交改动（Tomato Focus 色板、四页已重构、68 单测通过、对比度 0/0）
> 执行：小A（agent-0b7ab1b5a0f8）；不 commit、不 restore/clean；不改引擎/local/sync/account/model/service/net 语义；不改 Windows UI；零新增依赖/位图/字体

## 1. 用户要求

1. **清单页**：顶部任务卡改**竖版**，做**多套样式**。流程改为：进入页面有「设计任务」按钮 → 任务可选日期**今天 / 未来** → 点击弹出详细设置对话框 → 保存后顶部显示「今日任务」→ 用户**选中任务**后，下方显示该任务的**简略情况**，不要像现在这样全部平铺展开。
2. **计时页**：不要卡片包圆环。圆环**独立放最上面**并加特效动画；开始按钮**融入背景不显眼**；其他选项收进「今日番茄」**小按钮**（放开始按钮下面，点击展开，可设置当前任务）；运行中主按钮显示「暂停」时，**点击弹出打断选择窗口**（内部打断 / 外部打断 → 记下打断事项 → 标记并暂停）；此功能归计时页，清单页只**显示**打断标记。顶行大字都不要。
3. **回顾页**：日历太单调，增加特效动画。
4. **通用**：所有页面顶行大字都不需要；所有页面都要有过渡动画。

## 2. 清单页方案

- **页头**（无大标题「清单」）：小号日期/说明 + 今日承诺玻璃胶囊 + **「设计任务」按钮**（保留 `btn_add` id，文字「设计任务」）。
- **设计任务对话框**（`dialog_activity.xml` 重排 + `ListFragment.showActivityDialog`）：
  - 字段：任务标题（完成后的状态）、预估番茄数、**日期选择（今天 / 未来）**、计划外（U）开关；选「未来」时用 `DatePickerDialog`（material appcompat 自带）选未来日期（minDate=明天）。
  - 日期写入既有 `deadline` 字段（ISO `yyyy-MM-dd`，引擎只存不用，无需改引擎）：今天 → 今天日期；未来 → 所选日期。
  - 保存：POST `/api/activities`（title / estimate / deadline / unplanned，沿用现有请求体）。若日期=今天，紧接着把新活动加入今日承诺（POST `/api/today/commit`，沿用 `commitSelection` 的请求体格式：在现有已承诺 id 基础上加入新 id）→ 回到页面即出现在顶部「今日任务」。未来任务不自动提交。编辑已有任务同样支持改日期。
- **今日任务区（顶部）**：来源 = `today.committed`。用**竖版卡片**（portrait，约 150dp 宽 × 196dp 高，横向滑动露出下一张；或 2 列网格，任选其一但必须是竖版），**至少 3 套样式**按索引轮换：① 深蓝灰渐变玻璃卡（`bg_deep_card` + on_deep 字）② 白玻璃卡 + 珊瑚色块/进度条 ③ 浅色 tile 拼色卡（tile_tomato / tile_indigo / tile_teal / tile_amber 底 + 深色字）；卡片内容：图标块、标题（最多 2 行）、预估进度「n / m」、完成 ✓ / 打断标记小点。选中卡上浮高亮（描边 + 缩放/抬升）。无任务显示引导占位卡（点击打开设计任务）。
  - 点卡片：POST `/api/today/pick` 设为当前活动（运行/暂停时禁止切换，沿用原提示）；选中后下方简况卡更新。
- **任务简况卡**（选中任务下方，单张白玻璃卡，不平铺所有任务）：
  - 选中任务标题、预估/已完成、slots（SlotsView）、**中断标记 `current_marks` 只读显示**（撇号/减号或「内部打断 n · 外部打断 n」与最近事项）、状态（计时中锁定提示 `current_lock_hint` / `current_notice`）。
  - 主按钮「开始专注」`btn_start_focus`（同现有联动：设置当前 + POST `/api/timer/start` + 切计时 Tab，或无当前时 pick 后再 start）；「更多操作」`btn_more` → BottomSheet（`sheet_current_actions.xml`）：完成活动 `btn_finish`、撤销完成 `btn_undo_finish`、追加预估格 `reestimate_row/reestimate_count/btn_reestimate`、事务钟 40 分钟 `btn_transaction`、放弃（作废）`btn_stop`。**移除内部中断 `btn_internal` / 外部中断 `btn_external`**（移到计时页）。
- **入口卡（紧凑，不平铺）**：
  - 「未来任务」入口卡/胶囊：数量摘要，点击 BottomSheet 列出 `deadline > 今天` 的未完成任务（卡片行，点击编辑/删除，可勾选提交到今日承诺）。
  - 「全部任务」入口卡/胶囊：点击 BottomSheet，内含搜索 `et_search`、筛选 `filter_all/open/done/unplanned` + `filter_indicator`、活动列表 `activity_container`（原活动行卡片、复选/更多菜单）、底部 `btn_commit`「提交今日承诺」；保留全部原 id 与业务（搜索、筛选、勾选、提交、编辑、删除）。
  - 「计划外紧急」入口卡（保留 `card_urgent` / sheet_urgent / `urgent_container`）。
  - 移除主页面平铺的 今日待办 长卡、活动清单长卡、底部固定 `btn_commit`（移入「全部任务」弹层）。
- 保留 id：`btn_add`、`et_search`、`filter_all/open/done/unplanned`、`filter_tabs`、`filter_indicator`、`activity_container`、`todo_container`（如仍被逻辑引用可移入今日任务相关弹层/保留隐藏）、`urgent_container`、`btn_commit`、`current_*`、`btn_start_focus`、`btn_more`、`btn_finish`、`btn_undo_finish`、`btn_reestimate`、`reestimate_row`、`reestimate_count`、`btn_transaction`、`btn_stop`、`todo_lock_notice` 等。

## 3. 计时页方案

- **页头**：不要大标题「计时」；顶部一行小号日期（`tv_date_overline/tv_date` 保留）+ 今日番茄计数可保留小徽章或并入下方小按钮。
- **独立圆环**（`ring`，置顶，无卡片包裹；尺寸约 220~240dp）：
  - 特效/动画：环外柔光光晕（缓慢呼吸/随进度变色）、进度末端圆点/光晕、环内高光弧或扫光（一次性/低速循环，尊重关闭动画）、中心大倒计时（tnum）+ 状态/类型小字；休息状态用 `teal` 休息色，专注`tomato`。保留 `TimerRingView` 现有接口/连续插值/无障碍，可新增方法。
- **当前任务**：环下方一行小号当前任务标题（`tv_current_title` 保留，可点击/不可点？并保留 `timer_current_slots` 或简化为进度文字）；无活动时显示提示。
- **融入背景的开始按钮**（`btn_primary` 保留 id）：不要全宽大珊瑚条；做成半透明玻璃/幽灵胶囊（`bg_glass_button` / 透明底 + 细边 + ink 或 tomato_text 文字 + 小播放/暂停图标），宽约 170~190dp 居中，按压缩放；状态：空闲「开始专注」/ 运行「暂停」/ 暂停「继续」/ 无活动「去清单选活动」。点击逻辑：运行中点击 **不再直接暂停** → 打开打断选择窗口（见下）。
- **打断选择窗口**（计时页专属）：
  - 点击运行中的「暂停」→ BottomSheet「是什么打断了你？」：① 内部打断（走神 / 想起别的事）② 外部打断（别人 / 突发事情）；附「继续专注」取消。
  - 选择类型 → 打开记录对话框（沿用 `dialog_mark.xml`：打断事项标题 + 记到今日待办/活动清单，保留原 id `input / hint / ` 等）→ 确认后 POST `/api/today/mark`（type / title / place，沿用原 showMarkDialog 逻辑）→ 再 POST `/api/timer/pause`（暂停计时）；列表页刷新后显示打断标记。保留 `btn_internal` / `btn_external` id 可放该 BottomSheet 或保留在 sheet 布局里供逻辑绑定（只要不再出现在清单页）。
  - 暂停后主按钮显示「继续」→ POST `/api/timer/resume`。
- **今日番茄小按钮**（放开始按钮下面，小号玻璃胶囊）：「今日番茄 N」→ 点击展开（BottomSheet 或就地展开动画）面板：三格统计（`tv_stat_today / tv_stat_voided / tv_stat_remaining` + label 保留）+ **设置当前任务**：今日承诺任务列表（点选 → POST `/api/today/pick`，运行/暂停时禁用并提示）+ 「去清单」入口。收起时只显示小胶囊。
- 保留 `tv_header_count`（如移除请保证 Java 不 NPE，可改为面板内/隐藏）；`tv_swipe_hint` 保留隐藏即可；不要大卡片包环/包按钮。

## 4. 回顾页日历特效

- `GlassCalendarView` 增强（保留 #431 版权首行与原有交互）：
  - 卡片底加淡渐变/柔光装饰（玻璃光斑，走 token）；
  - 日期格入场错峰缩放淡入；选中日期：弹簧滑动 + 脉冲光圈（扩散 alpha 环）+ 轻微 scale 1.06→1；
  - 今天：呼吸小圆点/光环（有限循环或一次性脉冲，尊重关闭动画）；
  - 有记录日：小圆点发光/淡入；切月：网格横向滑入 + 轻微 rotationY 透视（8°→0）+ 淡入；
  - 选中日期摘要区文字切换淡入/上滑。
- 页面其余结构/用词/逻辑不变。

## 5. 通用

- **去掉所有页面顶行大字**：清单/计时/回顾/设置四个 Tab 页移除大号 Hero/ScreenTitle（「清单」「计时」「回顾」「设置」）；改为紧凑顶部行：小号页面标签或日期 + 右侧操作（如设计任务/今日承诺胶囊）。子页（计时设置/同步/账号/关于）与引导页若有大号标题，统一缩小为 18~20sp 顶栏（保留返回按钮与 id）。
- **所有页面过渡动画**：四个 Tab 页、设置子页、账号/关于/同步/计时设置、引导页都保留/补齐进入动画（stagger / enterUp3D / sheen）；切 Tab 与打开子页有过渡；尊重系统关闭动画。
- 颜色走 token，小字用 muted_ink，深底用 on_deep / on_deep_muted；动效不得引入对比度问题。

## 6. SPEC / 验证

- 实现完追加 `docs/SPEC.md` §20.9（第二轮布局调整：清单任务卡流程与设计任务日期、计时页独立圆环/背景开始按钮/打断窗口/今日番茄小按钮、回顾日历特效、去大标题与页面过渡），只追加、CRLF、删除列 0。
- 构建 + 68 单测通过；`node tools/contrast-check.js` 0 未达标 / 0 不一致；模拟器实拍四页与关键交互。
- 不做：多账号/AI 预留（后续阶段）；主题切换；Windows UI。

## 实施记录

### D1：清单页重构（2026-12-26，小A）

- 页头（`fragment_list.xml`）：去掉大标题「清单」；`tv_list_date` 改为 14sp 紧凑日期（「周六 · 12月26日」），右侧保留 `tv_promise_badge`（今日承诺 已完成/总数）与 `btn_add`（改为 PP.Button.Glass 玻璃胶囊，文字「＋ 设计任务」，点击仍打开新增活动对话框）。
- 今日任务竖版卡片区（`today_cards_scroll` / `today_cards_container` + 新 `item_task_card.xml` / `item_task_card_empty.xml`）：数据 = `today.committed`；150×196dp 竖版横滑；样式按索引 `i % 3` 轮换——A 深蓝灰玻璃（`bg_deep_card` + on_deep/on_deep_muted）、B 白玻璃 + 珊瑚进度条（`bg_card` + `bg_task_progress_track` / `bg_task_progress_fill` tomato 条）、C 浅色 tile 拼色（`bg_task_tile` 以 `backgroundTint` 轮换 tile_tomato/indigo/teal/amber + ink 字，图标块取对应 `*_text` 对比组合）；内容含图标块、标题（2 行）、底部「已完成 n / 预估 m」（tnum）、✓、打断撇号/减号；已完成划掉 + alpha 0.72。选中态 = `task_card_body` scale 1.04 + translationY -4dp + elevation 14dp + `task_ring` 珊瑚描边，弹簧动画（`Motion.springInterpolator`，尊重 `Motion.animationsEnabled`），body tag 记录目标缩放避免每秒刷新打断动画；选中卡以 `tag = activityId` 记录；默认选中 = `today.currentActivityId`，否则第一张；点卡计时中提示 `today_pick_lock_reason`，否则 POST `/api/today/pick`。无承诺显示引导竖版卡（点卡/按钮打开设计任务）。
- 任务简况卡（`current_card`，单张白玻璃卡）：标题、`current_metrics`（预估/已完成，沿用 `timer_current_metrics`）、`current_slots`（SlotsView 浅底）、`current_marks` 只读（撇号/减号 + 内部/外部数量 + 最近事项）、`current_notice`、`current_lock_hint`；`current_action_row` 含 `btn_start_focus`（PP.Button.PillPrimary 18sp 白字）与 `btn_more`（PP.Button.Pill），无选中时整行隐藏。开始专注：计时中→切计时 Tab；空闲且选中≠当前活动→`controller.write(POST /api/today/pick, WriteCallback)` 成功后链式 POST `/api/timer/start`，再切计时 Tab。
- 设计任务对话框（`dialog_activity.xml` + `showActivityDialog`）：标题「设计任务」/「编辑任务」；字段 `et_title` / `et_estimate` / 日期切换 `btn_date_today` / `btn_date_future`（胶囊，tomato_soft+tomato 描边选中态）/ `et_deadline`（复用为未来日期显示区，点击弹 `DatePickerDialog`，minDate = 明天，默认明天）/ `sw_unplanned`。回填规则：deadline 等于今天→今天；未来→未来+日期；无 deadline（或过去）→今天。保存写入 `deadline`（ISO `yyyy-MM-dd`），沿用 POST `/api/activities` / PATCH `/api/activities/{id}` 与原校验（标题必填、整数预估、引擎 >7 warning）；日期=今天时保存成功回调里取最新 state（新建按 beforeIds 差集取新 id），把当前 `today.committed` 的 id 列表 + 该 id 合并去重后 POST `/api/today/commit`（已承诺则跳过，失败沿用 controller onError 提示）；未来日期不自动提交。
- 入口卡（紧凑单行：tile 图标 + 标题 + 摘要 + chevron）：未来任务 `card_future` → 新 `sheet_future.xml`（`future_container`：deadline > 今天且未完成，item_activity 行可勾选/点击编辑/⋮ 删除，底部 `btn_future_commit` 复用提交逻辑）；全部任务 `card_activities` → 新 `sheet_activities.xml`（原搜索 `et_search`、`filter_all/open/done/unplanned`、`filter_tabs`、`filter_indicator`、`activity_container`、底部 `btn_commit` 与搜索/筛选/勾选/提交逻辑整体迁入，弹层列表高度封顶避免挤出按钮）；计划外紧急 `card_urgent` → 原 `sheet_urgent.xml` 不变。移除主页面「今日待办」长卡、活动清单长卡与底部固定 `btn_commit`；`sheet_current_actions.xml` 移除 `btn_internal` / `btn_external`，保留完成/撤销/重估/事务钟/作废。`sheet_todo_pick.xml` / `item_today_entry.xml` 未删除（暂未引用，待后续清理）。
- `AppController` 新增 `WriteCallback` 与 `write(method, path, body, callback)` 重载（状态刷新并通知监听者后主线程回调；失败仍走既有 postError），原 `write` 委托该重载，不改引擎/本地/同步语义。
- 验证：`:app:assembleDebug` BUILD SUCCESSFUL；68 单测全过；`node tools/contrast-check.js` 36 行 0 未达标 / 31 token 0 不一致（退出码 0）；未改 `docs/SPEC.md`、未改 Windows UI、未新增依赖/位图/字体、未 commit。

### D2：计时页重构 + 回顾日历特效 + 全站去大标题与页面过渡（2026-12-26，小A）

- 计时页布局（`fragment_today.xml`）：移除大标题「计时」与 `LayeredCardsView` 大卡（`card_stack / timer_current_card / timer_current_icon / timer_panel / btn_timer_go_list`）；保留紧凑日期行 `tv_date_overline` 12sp / `tv_date` 15sp bold、`tv_header_count` 隐藏、`tv_swipe_hint` 隐藏；独立圆环 `ring`（240dp 居中、无卡片包裹）；`timer_current` 无卡片区（`tv_current_title` 17sp bold ≤2 行、`tv_current_sub`、`timer_current_slots`，无当前活动显示 `timer_no_current` 可点跳清单）；幽灵主按钮 `btn_primary`（`PP.Button.Ghost` 196×50dp 透明底 + 1dp `line_strong` + `ink` 字/图标，保留 `PlayPauseDrawable` 与 `Motion.pressSquash`）；「今日番茄」小按钮 `btn_today_toggle`（`PP.Button.Glass` 38dp 玻璃胶囊，文字 `timer_header_count`）。
- `TimerRingView`：保留 `setProgress` 三个重载 / `Motion.RING` 连续插值 / 无障碍朗读 / 空闲满进度逻辑；新增环外径向柔光光晕（20dp 内边距、按状态色 tomato/teal、2.8s 呼吸往返）、进度末端光晕 + 高光圆点、沿进度移动的旋转微光弧（7s）；全部尊重 `Motion.animationsEnabled`（关闭时静态不画微光）；色值全部 token。
- 主按钮四态：空闲有当前「开始专注」→ POST `/api/timer/start`；运行中「暂停」→ 打开打断选择窗口（不直接暂停）；暂停「继续」→ POST `/api/timer/resume`；无当前「去清单选活动」→ 切 `nav_list`。
- 打断流程：新 `sheet_interrupt.xml`（`GlassSheet` + `bg_sheet_panel`，标题「是什么打断了你？」+`btn_internal` / `btn_external` / `btn_interrupt_cancel`）→ 选类型后 `dialog_mark.xml`（`hint / input`，AlertDialog negative 取消 / neutral 记到活动清单 / positive 记到今日待办）→ 确认后先 POST `/api/today/mark`（type/title/place）→ `AppController.WriteCallback` 成功且计时仍运行再 POST `/api/timer/pause`；取消记录或取消窗口保持运行；mark 失败不暂停；`onStop` 关闭弹层/对话框。
- 今日番茄弹层：新 `sheet_today_stats.xml`（三格 `tv_stat_today / tv_stat_voided / tv_stat_remaining` 含 `_label`、`tv_today_pick_lock`、`today_pick_container` 行 `item_today_pick.xml`：`pick_title / pick_check`、`btn_today_go_list`、`btn_today_close`）；`TodayFragment` 打开时绑定并渲染，关闭清理引用；controller 刷新时若打开同步更新；点选 `today.committed` → 运行/暂停中提示 `today_pick_lock_reason`，否则 POST `/api/today/pick {activityId}`；列表按 `pickSignature` 仅变化时重建，高度封顶约 216dp。
- 回顾日历特效（`GlassCalendarView.java` + `ReviewFragment.java` + `fragment_review.xml`）：保留 #431 版权首行与全部交互；新增玻璃光斑装饰（`glass_glow_warm / glass_glow_cool` token）、日期格按行错峰（+45ms）0.86→1 淡入一次、选中圆弹簧滑动 + scale 1.06→1 + `pulseRing` 扩散脉冲光圈、今天呼吸柔光光环（2.2s，只重绘今天格）、有记录日 `indigo` 柔光外圈 + `stat_text` 柔光小点、切月 ±44dp 滑入 + rotationY ±8°→0 + 淡入、当日摘要变化时淡入 + 4dp 上移（260ms）；全部尊重动画开关，颜色走 token。
- 全站去大标题与过渡：回顾页 `review_header`、设置页 `settings_header` 改 `PP.CardTitle` 15sp + 12sp 说明紧凑行；`view_subpage_header.xml` 标题 18sp；`activity_onboarding.xml` 标题 32sp→22sp；计时页新进入动画 `Motion.enterStagger(70L, timer_header, ring, timer_current, btn_primary, btn_today_toggle)` + 140ms `Motion.sheen`；其余页面/子页/引导保留既有入场动画；切 Tab 与打开子页 `fade_in/fade_out` 120ms 保留且尊重动画开关。清单页沿用 D1 无大标题。
- 其他：`PlayPauseDrawable` 新增颜色构造重载（默认 `on_primary` 兼容，计时页用 `ink`）；`strings.xml` 追加 10 条文案；`styles.xml` 新增 `PP.Button.Ghost`；`docs/SPEC.md` 末尾仅追加 §20.9（CRLF，删除列 0）。
- 验证：`:app:assembleDebug` BUILD SUCCESSFUL；68 单测 0 失败 / 0 错误；`node tools/contrast-check.js` 36 行 0 未达标 / 31 token 0 不一致（退出码 0）；新/改布局与 Java 无硬编码色值（仅 token/掩码/透明端点）；行尾保持（`fragment_today.xml` / `TodayFragment.java` / `TimerRingView.java` / `fragment_review.xml` / `styles.xml` LF；`GlassCalendarView.java` / `ReviewFragment.java` / `fragment_settings.xml` / `view_subpage_header.xml` / `activity_onboarding.xml` / `strings.xml` CRLF）；保留 lucian 版权注释行；未改 engine/local/sync/account/model/service/net 语义与接口调用、未改 Windows UI、未新增依赖/位图/字体、未 commit。
- D2 实拍验收小修（2026-12-26，小A）：今日任务竖版卡打断标记改为文字「打断 N」（A `tile_tomato` / B `tomato_text` / C `ink`，N==0 GONE，新增 `list_task_marks`）；简况卡锁定提示 paused 用新增 `today_lock_notice_paused`；`list_marks_latest` 去前导空格 + `marksSummary` 补空格修复汇总间距；`dialog_activity.xml` 的 `sw_unplanned` 加 `app:thumbTint` / `app:trackTint`（新增 `res/color/switch_thumb.xml` / `switch_track.xml`，根布局补 `xmlns:app`）；`docs/SPEC.md` 仅追加 §20.10；构建 + 68 单测通过、对比度 0 未达标 / 0 不一致；引擎 / 模型 / 同步 / 服务语义未动，未新增依赖，未 commit。
- 验收收口小修（2026-12-26，小A）：任务简况卡主按钮 `btn_start_focus` 文案随计时状态切换——`ListFragment.renderDetail` 每次渲染按 `isTimerBusy(s)` 设置：运行中 / 暂停中显示新增 `list_back_to_timer`「回到计时」，空闲显示 `list_start_focus`「开始专注」；`onStartFocusClick` 点击逻辑不变（计时中仍为切到计时 Tab）。

