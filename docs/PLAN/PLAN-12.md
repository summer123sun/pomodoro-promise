# PLAN-12 清单页重构：卡片舞台 + 今日活动浮卡 + 任务详情页

日期：2026-12-27
用户要求（原文要点）：
1. 顶部一整块（日期、今日承诺印章、设计任务按钮、「今日任务」标题）都不需要。
2. 任务卡片：印章与「已完成 / 预估」不需要，上面只显示任务名称；空白处增加动物、植物等装饰与特效；多做几套卡片样式。
3. 用户点击卡片进入新的「任务详情页」设置任务（新增页面）。
4. 下方改为「今日活动」：首先是今日总览情况，然后其他内容自行安排；页面是上下结构；下方一整部分用一张大卡片包裹，里面的小卡片悬浮在大卡片上，体现立体感；下方卡片要与上方任务卡明显不同风格。

## 0. 边界
- 不改 engine/local/sync/account/model/service/net 语义与接口调用；不 commit、不 restore/clean，不加 Gradle 依赖。
- Tomato Focus 单套配色；沿用 MiSans / Nunito；不新增 color token（需要透明度在代码 setAlpha / Paint.setAlpha，或复用既有 token）。
- 保留 theme-shots 依赖 id：nav_*、ring、btn_add（改挂到新的「新建任务」卡/入口上，必须仍可被 uiautomator 找到）、btn_tracked、row_account、et_server、btn_onboarding_skip；其余既有业务 id 尽量保留（current_*、btn_start_focus、btn_more、card_future/card_activities/card_urgent、tv_*_summary 等）。
- 移除仅清单页内部使用的 tv_list_date / tv_promise_badge / tv_today_tasks_title（theme-shots 不探测这些 id）。
- SPEC 只追加（§22 起），删除列 0；既有 CRLF 保持 CRLF，新增 XML/Java 用 CRLF；PLAN 文档 LF。
- 实现通过 Task 工具调用小A（agent-0b7ab1b5a0f8），主线实拍验收。

## 1. 上半部分：卡片舞台（无头部）
- 删除顶部整块：tv_list_date、tv_promise_badge、btn_add 胶囊、tv_today_tasks_title 全部移除；清单页从卡片舞台直接开始（顶部留状态栏安全间距）。
- 舞台：TicketFanView 放大版任务卡（约 190×268dp）扇形叠放，选中卡居中，相邻卡旋转 ±7°、错位、缩放 0.88 露出纸边；可左右滑动或点侧卡切换选中（沿用 pick 逻辑与计时锁定提示）。
- 卡片只显示**任务名称**（MiSans Bold 21~22sp，最多 3 行，居中或上部左对齐），不再显示状态印章、打断印章、「已完成 n / 预估 m」、图标块。撕口与虚线保留在下方约 0.72 处，虚线以下是「插画存根区」。
- 六套卡片样式按索引轮换（title 颜色随纸色）：
  0 番茄园：tile_tomato 纸 + 番茄藤/番茄/叶子插画（ink 字）
  1 夜色猫：deep→deep_2 渐变纸 + 猫/月亮/星星插画（on_deep 字）
  2 薄荷叶：tile_teal 纸 + 龟背竹/大片叶子插画（ink 字）
  3 奶油小鸟：tile_amber 纸 + 枝头小鸟/太阳插画（ink 字）
  4 云朵鲸鱼：tile_indigo 纸 + 鲸鱼/水柱/云朵插画（ink 字）
  5 白纸兔：card 白纸 + 兔子/胡萝卜/小花插画（ink 字）
  另第 7 套可加「蝴蝶花园」（白纸/浅粉 + 蝴蝶与花）——至少 6 套。
- 装饰插画：新增 vector drawable（deco_*.xml，使用 @color 引用，扁平/线描可爱风、占卡片存根区约 60~100dp 高，可带 1~2 个独立图层）；入场/停留时做轻微动效（例如上下漂浮 ±4dp、左右摇摆 ±3°、3~6s 往返，尊重 Motion.animationsEnabled()，detach 时取消 Animator 防止泄漏）。
- 「新建任务」入口：卡组末尾追加一张虚线票根样式的加号卡（大号 tomato 「＋」+ 小芽装饰，可带 id btn_add；不要叫任务名称样式），点它进入任务详情页「新建任务」模式；没有今日承诺任务时舞台直接显示这张新建卡作为引导。theme-shots 需能找到 btn_add。
- 一周刻度尺保留在卡组下方（仍纯装饰）。
- 交互：点选中的任务卡 → 打开 TaskDetailActivity（编辑该任务）；点侧卡 → 先切换选中（沿用原 pick 逻辑）；滑动切换；计时运行/暂停中点击侧卡仍提示锁定。加号卡点击 → TaskDetailActivity（新建）。

## 2. 新增「任务详情页」（TaskDetailActivity）
- 新 Activity：ui/TaskDetailActivity.java + res/layout/activity_task_detail.xml，注册到 AndroidManifest（主题沿用 App 主题，状态栏一致）。
- 头部：左上圆形玻璃返回按钮 btn_detail_back；标题「任务详情」/「新建任务」（18sp，非大字）；右上番茄票小印章装饰。
- 表单区（票根纸面或浮卡）：
  - 任务名称 et_title（提示「完成后的状态，例如『客厅整洁』」）
  - 预估番茄 et_estimate（Nunito 数字，带 − / ＋ 步进可点）
  - 日期：今天 / 未来 两枚胶囊切换（btn_date_today / btn_date_future）+ 选未来时的日期行 et_deadline（点击 DatePickerDialog，minDate=明天）；保存写入既有 deadline 字段（ISO yyyy-MM-dd）
  - 计划外 sw_unplanned 开关（沿用 switch_thumb/switch_track）
- 已有任务额外显示（按状态）：
  - 进度与番茄格（SlotsView + 「预估 n 个番茄 · 已完成 m」）与打断汇总（内部/外部数量 + 最近事项）
  - 提示：needsSplit / pendingReestimate（只读显示）
  - 操作按钮（复用现有逻辑与 id 命名）：回到计时/开始专注 btn_start_focus（沿用 pick→start→切计时 Tab 流程）；完成/撤销完成 btn_finish / btn_undo_finish；追加预估 reestimate_row / reestimate_count / btn_reestimate；停止/作废 btn_stop；转记 btn_transaction；删除任务 btn_detail_delete（仅未承诺任务或确认后，复用现有删除接口/弹层确认）；若该任务属于今天且尚未承诺，显示「加入今日承诺」btn_detail_commit（POST /api/today/commit）。
  - 正在计时/暂停时：开始按钮文案「回到计时」，切换操作与锁定逻辑沿用 ListFragment 现有判断；其余动作的显隐沿用 sheet_current_actions 规则（btn_transaction 与 btn_stop 的显隐等）。
- 保存：底部固定或内容末尾主按钮 btn_detail_save（新建「创建任务」/编辑「保存」）；点击校验（名称必填、预估 1~99 等沿用原 showActivityDialog 校验），保存后：
  - 新建且日期=今天：沿用「保存成功后自动 POST /api/today/commit」逻辑（当前已承诺 id + 新 id 去重）；
  - 新建日期=未来：不自动提交；编辑不改提交逻辑；
  - 保存成功 finish() 返回清单页；清单页 onResume/数据监听刷新。
- 开始专注：沿用 pick→timer/start（先确保 activityId 当前）→ 关闭详情页并让 MainActivity 切到 nav_today Tab（可用 Intent extra/onNewIntent 或 ActivityResult，实现稳妥即可）。
- 详情页视觉与表面和清单页一致（暖纸底 + 票根卡/浮卡），不需要底部导航栏。

## 3. 下半部分：今日活动大卡 + 悬浮小卡
- 大卡片 `today_activity_panel`（整段包住下半部分）：背景 bg_activity_panel（deep→deep_2 渐变，圆角 32dp，可加柔和内高光/外阴影），与上方浅色票根形成强对比。在大卡顶部：左「今日活动」（MiSans Bold 20sp，on_deep），右小字日期（on_deep_muted，如「12月26日 · 周六」）。
- 大卡内小卡全部悬浮样式（白/浅色圆角 22dp、elevation 10~14dp、玻璃阴影、与上方票根纸面明显不同：不使用撕口/虚线）：
  1) 今日总览浮卡 `overview_card`：今日番茄（Nunito 大数字，来自 today.pomodorosCompleted）+ 已完成/承诺总数（completed/committed）+ 今日打断总数（内部+外部 marks 合计）+ 进度条（已完成任务占比）；文案自行组织简洁易懂；新增 id：overview_card / tv_overview_pomos / tv_overview_done / tv_overview_marks / overview_progress。
  2) 当前选中任务浮卡 `current_card`：保留全部既有 id 与逻辑（current_title、current_metrics、current_slots、current_marks、current_notice、current_lock_hint、current_empty_hint、current_action_row、btn_start_focus、btn_more）；加「详情 ›」入口 btn_current_detail 打开任务详情页；视觉改为悬浮白卡（不再用 TicketDrawable）。空态 current_empty_hint 保持。
  3) 快捷入口三张悬浮小卡（card_future / card_activities / card_urgent，保留 tv_future_summary / tv_activity_count / tv_urgent_summary 与点击弹层逻辑）：一行三列的圆角浮卡或 2+1 排布，每张有色块图标 + 标题 + 摘要，悬浮阴影；与上方票根明显不同。
- 大卡底部留出被悬浮底栏遮挡的间距（约 24dp + nav 高度已在 container padding，保持可见可滚动）。
- 保持原有弹层：sheet_future / sheet_activities / sheet_urgent / sheet_current_actions 仍可用（逻辑不变）。

## 4. 实施步骤
- F1（小A）：清单页上半部分（去头部、六套插画任务卡、加号卡 btn_add）+ TicketFanView 尺寸/几何适配 + 任务详情页 TaskDetailActivity 完整功能（新建/编辑/操作/保存/提交/开始专注）+ manifest + SPEC §22.1 + PLAN-12 记录；构建+68 单测+对比度+SPEC 删除列 0。
- F2（小A）：清单页下半部分（今日活动 deep 大卡 + 今日总览浮卡 + current_card 浮卡化 + 三张快捷入口浮卡）+ SPEC §22.2 + PLAN-12 记录；构建+单测+对比度。
- F3（主线）：模拟器实拍（清单上下两屏、任务卡多套样式、详情页新建/编辑、今日总览、浮卡层次、底栏）并回报；小修收口。

## 5. 验收
- 构建 BUILD SUCCESSFUL、68 tests 通过；contrast-check 0/0；SPEC 删除列 0；行尾保持；无硬编码色值。
- 清单页顶部不再有日期/今日承诺/设计任务/今日任务标题；任务卡只显示任务名称 + 插画装饰；至少 6 套样式轮换且有轻微动效；加号卡可新建；点任务卡进详情页可编辑并保存；下方今日活动大卡 + 浮卡立体层次成立且与上方票根风格区分。

## 6. 实施记录
- F1（小A，2026-12-27）：已完成清单页上半部分与任务详情页。去头部（移除 list_header / tv_list_date / tv_promise_badge / 顶部 btn_add 胶囊 / tv_today_tasks_title，保留 week_ruler）；item_ticket_card 重建为 190×268dp 只显示 task_title，撕口虚线 0.72，存根区放 7 套 deco_* 插画（番茄园 / 夜色猫 / 薄荷叶 / 奶油小鸟 / 云朵鲸鱼 / 白纸兔 / 蝴蝶花园）并按索引轮换，插画漂浮 ±4dp + 摇摆 ±3° 动效（尊重 Motion.animationsEnabled，重建 / detach / onDestroyView 取消 Animator）；新增 item_ticket_add_card（btn_add 虚线票根加号卡）并始终停在右侧相邻位保证可见可点，空态仅显示加号卡；TicketFanView 侧卡偏移按 190dp 适配并保持 ±7° / 0.88；点选中卡 / 列表行 / 空态打开 TaskDetailActivity，侧卡与滑动沿用 pick 逻辑与锁定提示，onResume 刷新；新增 TaskDetailActivity + activity_task_detail.xml（表单 / 步进 / 日期胶囊 + DatePicker / 计划外开关 / 进度与打断汇总 / 提示 / 开始专注（pick→start→切计时 Tab）/ 完成 / 撤销完成 / 追加预估 / 事务钟 / 放弃 / 加入今日承诺 / 删除确认 / 新建今天自动 commit / 编辑保存），MainActivity 支持 EXTRA_SELECT_TAB 经 onNewIntent 切 nav_today，AppController 新增共享 shared()，manifest 注册 exported=false。新增字符串 20 个、deco 8 个 vector 与 bg_ticket_add_dash；未改 engine/local/sync/account/model/service/net，未加依赖、未新增 color token、无硬编码 #RRGGBB、未 commit。验证：assembleDebug + testDebugUnitTest BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；contrast-check 0 未达标 / 0 不一致；SPEC 仅追加 §22.1，git diff --numstat docs/SPEC.md 删除列 0；既有 CRLF / LF 保持，新增 XML / Java 为 CRLF。
- F2（小A，2026-12-27）：已完成清单页下半部分与舞台加号修正。舞台：`TicketFanView` 移除 `TAG_ADD_CARD` 右侧固定特判，恢复普通扇形（选中卡 rotation 0° 端正居中、左上一张 + 右下一张，右侧点按 / 右滑 = 下一张、左侧点按 / 左滑 = 上一张，pick 与计时锁定逻辑不变）；有今日承诺时卡组只放任务卡，新建入口为舞台右上角悬浮圆形玻璃按钮 `btn_add`（`today_stage` 容器，46dp，`bg_add_fab` oval `nav_glass` + `glass_hi` 高光 + `glass_stroke` 描边，`ic_plus` tint `tomato`，elevation 6dp + `glass_shadow`，距顶 12dp / 右边距 16dp，点击打开 `TaskDetailActivity` 新建）；空态舞台居中显示 `item_ticket_add_card`（`btn_add` 点击新建）并隐藏悬浮圆按钮。下半部分：`fragment_list.xml` 将 `current_card` 与三张入口卡整体包入 `today_activity_panel`（新增 `bg_activity_panel`：`deep` → `deep_2` 垂直渐变 + 32dp 圆角 + `glass_hi` 顶部高光 + `glass_rim` 描边，内边距 16/18dp、卡间距 12dp、底部 margin 24dp，`view_week_ruler` 不动）；标题行「今日活动」20sp bold `on_deep` + 右侧 `tv_activity_date`（动态「M月d日 · 周X」12sp `on_deep_muted`）；新增 `overview_card` 今日总览浮卡（`tv_overview_pomos` Nunito 42sp `tomato_text`、`tv_overview_done` 已完成 x/y、`tv_overview_marks` 打断 n 次、`overview_progress` 圆角进度条 `bg_overview_progress`）；`current_card` 改 `bg_float_card` 白卡 22dp + elevation 12dp + `glass_shadow`，移除 `current_tear_anchor` 与 `setupCurrentCardTicket / updateCurrentCardTear / scheduleCurrentTearUpdate`，顶部加「当前任务」+ `btn_current_detail`（详情 › 打开详情页编辑，空态隐藏），保留 `current_* / btn_start_focus / btn_more` 全部逻辑；`card_future / card_activities / card_urgent` 改一行三列悬浮白卡（36dp 彩色图标块 + 14sp semibold `ink` 标题 + 11sp `muted_ink` 两行摘要，保留 `tv_*_summary` 与弹层逻辑，紧急卡短标题「紧急事项」、空态「暂无紧急事项」）；新增字符串 8 个（`list_detail_empty` 文案同步改为指向「＋」新建任务）、drawable 4 个（均为 CRLF）；未改 engine/local/sync/account/model/service/net，未加依赖、未新增 color token、无硬编码 #RRGGBB、未 commit。验证：assembleDebug + testDebugUnitTest BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；contrast-check 36 行配对 / 31 token，0 未达标 / 0 不一致；SPEC 仅追加 §22.2，git diff --numstat docs/SPEC.md 删除列 0；行尾保持（fragment_list / ListFragment LF，strings / TicketFanView CRLF，新增 XML CRLF）。
- F3（小A，2026-12-27）：已完成实拍验收小修。① `bg_activity_panel` 顶部发白原因 = 第二层 `glass_hi`（`#F2FFFFFF`，95% 白）叠加在 `deep` 渐变上；移除该高光层，只保留 `deep` → `deep_2` 垂直渐变（顶部 #47527A、底部 #586494）+ 32dp 圆角 + 1dp `glass_rim` 内描边，白色标题 `on_deep` 与日期 `on_deep_muted` 清晰可读，未改 color token。② `btn_add` 唯一性：舞台右上角悬浮圆按钮 `btn_add` 始终可见（空态也显示），为视图树唯一 `btn_add`；`item_ticket_add_card` 内层点击区域 id 改为 `add_ticket_body`（整卡点击新建），`ListFragment` 空态绑定 / `bindAddTicketCard` 改用 `add_ticket_body` 且不再置 GONE；有任务点悬浮圆按钮、空态点大卡均打开 `TaskDetailActivity` 新建模式。③ 悬浮圆按钮 46dp → 44dp，marginTop 12dp → 8dp，marginEnd 16dp → 14dp；核对 `overview_progress`（轨道 line + 进度 tomato）0 时仅轨道、>0 有填充，逻辑无需改。未新增文件、未改 engine/local/sync/account/model/service/net、未加依赖、未新增 color token、无硬编码 #RRGGBB、未 commit。验证：assembleDebug + testDebugUnitTest BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；contrast-check 0 未达标 / 0 不一致；SPEC 仅追加 §22.3，git diff --numstat docs/SPEC.md 删除列 0；行尾保持（fragment_list / ListFragment LF，item_ticket_add_card / bg_activity_panel CRLF，SPEC CRLF，PLAN-12 LF）。
- F4（小A，2026-12-27）：已完成实拍后任务卡观感小修。`item_ticket_card.xml` 重排：撕口 + 虚线由 0.72 上移至 0.56（仅 `bindTicketCard` 的 `setTearFraction(0.56f)`，加号卡 0.72 不动），主插画 `task_deco` 放大到 140×96dp 居中（七套 `deco_*.xml` 等比 ≈140×93dp，位于撕口以下下半部分不被裁切）；标题 `task_title` 仍 21sp Bold 最多 3 行、`layout_marginEnd=28dp` 给右上角装饰让位；新增 `task_float_a`（右上角 24dp，top|end，marginTop 14dp / marginEnd 12dp）与 `task_float_b`（左边缘 20dp，bottom|start，marginStart 3dp / marginBottom 42dp），`clickable=false / focusable=false / importantForAccessibility=no` 不拦截点击；新增 6 个小装饰 vector（`deco_float_leaf / sparkle / butterfly / bubble / paw / cloud`，仅 @color token，无 #RRGGBB），七套各 2 枚并用 `setImageTintList` 着色（番茄园：叶+星；夜色猫：星 tile_amber + 泡泡 tile_teal；薄荷叶：叶+泡泡；奶油小鸟：云+星；云朵鲸鱼：泡泡+云；白纸兔：爪印+叶；蝴蝶花园：蝴蝶+星）。`ListFragment.startCardFloatAnimation`：主插画漂浮 ±4dp / 摇摆 ±2° / 缩放 0.98↔1.02，小装饰漂浮 ±4dp / 摇摆 ±4° / 缩放 0.96↔1.04，全部 REVERSE INFINITE（往返周期 3.3~4.9s），按 index 与 slot 用不同 startDelay / 时长错开相位；尊重 `Motion.animationsEnabled()`，关闭动画时复位静止帧；同 View 先按 tag 取消旧 Animator，detach 时取消并从 `cardAnimators` 移除，重建 / `onDestroyView` 统一取消；加号卡小芽沿用原 `startCardDecoAnimation` 不动。未改业务逻辑 / 其他页面 / 加号卡 / TicketFanView / TaskDetailActivity / 今日活动大卡，未加依赖、未新增 color token、未 commit。验证：`cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest` → BUILD SUCCESSFUL，68 tests / 0 failures / 0 errors；`node tools/contrast-check.js` → 0 未达标 / 0 一致（36 行配对 / 31 token）；SPEC 仅追加 §22.4，`git diff --numstat docs/SPEC.md` 删除列 0；行尾保持（fragment_list / ListFragment LF，item_ticket_card 与新增 deco_float_* CRLF，SPEC CRLF，PLAN-12 LF）。
