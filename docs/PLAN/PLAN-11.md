# PLAN-11 票根物语：借鉴「存根」的 UI 全面精修

日期：2026-12-26
依据：存根 0.8.6.1（Flutter + Impeller + 自写着色器）实拍截图 `images/android/r4/cg_*.png`；用户授权「把软件 UI 做得好看，不做任何限制」。

## 0. 原则与边界
- 不改业务引擎 `engine/*`、`local/*`、`sync/*`、`account/*`、`model/*`、`service/*`、`net/*` 的语义与接口调用；不 commit、不 `git restore/clean`。
- 配色仍然只用 Tomato Focus 单套 Token（`values/colors.xml` 与 `values-night/colors.xml` 同值）；尽量不新增颜色 token，需要纸色时复用 `tile_*`、`line`、`paper`、`card`、`tomato_soft` 等。
- 保持原生 Java 11 + XML View、零新增 Gradle 依赖；字体文件作为资源加入（不算依赖）；不使用 Kotlin/Compose/ViewBinding。
- 保留 theme-shots.js 依赖的 id：`nav_today/nav_list/nav_review/nav_settings/ring/btn_add/btn_tracked/row_account/et_server/btn_onboarding_skip`，以及 `root/container/nav/nav_shell/nav_indicator/btn_primary/tv_date/tv_date_overline/tv_current_title/tv_stat_today/tv_stat_voided/tv_stat_remaining/et_search/filter_*/activity_container/btn_commit/btn_internal/btn_external/btn_finish/btn_undo_finish/btn_reestimate/btn_transaction/btn_stop` 等既有业务 id（以当前代码实际存在为准，只换皮不删 id）。
- `docs/SPEC.md` 只追加（§21 起），`git diff --numstat docs/SPEC.md` 删除列必须为 0。
- 既有 CRLF 文件保持 CRLF；新增 XML/Java 用 CRLF；PLAN 文档用 LF。
- `node tools/contrast-check.js` 必须 0 未达标 / 0 token 不一致；不改 Windows 端 XAML。
- 实现类改动由 Task 工具调用小A（agent-0b7ab1b5a0f8）执行；模拟器实拍验收由主线完成。

## 1. 设计语言：番茄票根（Ticket Focus）
借鉴存根的物理隐喻，但换到番茄承诺语境，保持暖白 Tomato Focus 配色：
- **票根**：圆角纸面（22dp），中段左右各一个半圆撕口，撕口之间一条虚线撕痕，底部可选锯齿；票根分上下两联（主联信息 + 存根联数字/操作）。
- **印章**：倾斜 -10° 的双线圆角印章（白描边 drawable + backgroundTint 变色），用于「已完成」「专注中」「打断 N」「节奏正常」等状态，替代普通小标签。
- **刻度尺红针**：清单页票扇下方放一周日期刻度尺（刻度线 + 日号 + 圆点），一根番茄红细针指向今天。
- **水波焦散**：回顾日历面板内加程序生成的静态水波焦散纹理（低透明度），点日期有扩散涟漪；不做实时折射着色器。
- **扇形叠卡**：今日任务呈票根扇形，选中票居中竖直，左右相邻票旋转 ±7°、缩放 0.88、错位露出纸边；可左右滑动或点侧边票切换。
- **玻璃克制**：毛玻璃只用于悬浮底栏、顶栏圆按钮、弹层背景；信息卡用纯纸面高对比，不把内容埋在玻璃里。

## 2. 字体与排版
- 中文全局字体换成 **MiSans**（从存根 APK 提取的同款：Regular/Medium/Semibold/Bold，MiSans 为免费商用字体）；建立 `res/font/misans.xml` 字体族并在主题 `android:fontFamily` 应用，确保全 App 默认生效。
- 数字使用 **Nunito**（700/800/900，OFL 许可）：倒计时中心数字、今日番茄/作废/剩余统计数字、票根进度数字、日历日号与当日番茄数、回顾摘要数字、印章数字等所有视觉主角数字统一用 Nunito；新建样式 `PP.Number` 与 `PP.NumberSmall`。
- 许可证文件放 `android/app/src/main/assets/licenses/`（Nunito-OFL.txt 等）；来源与许可在 PLAN 文档记录。
- 字体文件复制自 `tmp/cungen/ex/assets/flutter_assets/assets/fonts/`，重命名为全小写 ASCII 放到 `android/app/src/main/res/font/`。

## 3. 自绘与公共组件（新增）
- `ui/TicketDrawable.java`（或 `ui/TicketCardView.java`）：自定义 Drawable/FrameLayout，支持纸色（纯色或 deep 渐变）、撕口位置（比例）、半圆半径、虚线颜色/间距、底部锯齿、可选内高光边；阴影用柔光近似（注意硬件加速可用性，必要时软件层仅用于静态票面）。
- 印章：`drawable/bg_stamp_ring.xml`（外粗内细双线圆角框，白色描边可 tint）＋布局里 TextView `rotation="-10"`、`letterSpacing`、`textStyle=bold`；需要时加 `ui/StampView` 封装（可点击时做盖章回弹动画：scale 1.3→1 + rotation 回弹）。
- `ui/TicketFanView.java`：FrameLayout 叠卡容器。`setCards(views, selectedIndex)`、侧卡点击、左右滑动切换、弹簧动画（尊重系统动画开关）、子 View 顺序/层级/旋转/缩放/平移；`clipChildren=false`。事件回调通过调用方绑定的 OnClickListener 处理，不改变原有 pick 逻辑。
- `ui/WaterCausticDrawable.java`（或 GlassCalendarView 内部生成）：程序生成 256×256 左右的焦散纹理 Bitmap（正弦叠加脊线网络），作为日历面板底纹，低 alpha，按面板尺寸缩放/平铺；缓存不再重复生成。
- `GlassCalendarView` 扩展：日期格显示日号（Nunito）+ 小号当日番茄数；今天用 tomato_text + 下划线；点选日期时画 1~2 圈水波扩散涟漪（约 500ms，尊重动画开关）；其余现有光斑/错峰入场/切月动效保留。

## 4. 页面改造
### 4.1 清单页（fragment_list.xml / ListFragment.java）
- 页头：保持紧凑无大字，左侧日期（MiSans Semibold）+ 今日承诺印章/票签，右侧「＋ 设计任务」玻璃按钮（保留 btn_add）。
- Hero：今日任务改为 TicketFanView 票根扇形（每张票根用 TicketDrawable；纸色三套轮换：白纸票 / 深蓝灰票 / tile 浅色票；票面内容：图标块、标题、进度「已完成 n / 预估 m」、状态印章「专注中/已完成」、打断印章「打断 N」）。下方放一周刻度尺 + 番茄红针指今天。
- 选中切换：点击侧边票或左右滑动 → 切换选中并沿用原 POST /api/today/pick 逻辑（计时中锁定提示不变）；选中动画：弹簧旋转/位移/缩放。
- 任务简况卡 current_card：改为票根下半联样式（撕口+虚线），保留全部 id（current_title/current_metrics/current_slots/current_marks/current_notice/current_lock_hint/current_empty_hint/current_action_row/btn_start_focus/btn_more）；current_marks 保留只读详细展示；主按钮空闲「开始专注」/计时忙「回到计时」逻辑不变。
- 入口卡（未来任务/全部任务/计划外紧急）：三张紧凑入口卡改成票签/存根行样式（左侧色块图标 + 标题/摘要 + 右侧数量 + chevron），保留 card_future/card_activities/card_urgent 与对应 summary id。
- 设计任务弹窗 dialog_activity.xml：改成票根纸面弹窗（撕口/虚线装饰、标题「设计任务/编辑任务」、番茄数量步进/输入、今天/未来印章式切换、日期行、计划外开关、取消/保存）；保留全部既有 id（et_title/et_estimate/et_deadline/sw_unplanned/btn_date_today/btn_date_future/等）与保存逻辑（今天任务自动 commit、未来任务不 commit）。

### 4.2 计时页（fragment_today.xml / TodayFragment.java / TimerRingView.java）
- 圆环保持独立置顶 240dp 不包卡：保留光晕/呼吸/进度高光/旋转微光；新增外圈细刻度环（60 个短刻度，番茄/teal 随状态）与中心倒计时 Nunito ExtraBold；状态小字（专注中/已暂停/休息）保持。
- 当前任务信息区：tv_current_title + 进度文字用票根下联风格（细虚线分隔），保留 tv_current_title/slots 等 id。
- 主按钮保持融入背景的幽灵胶囊（PP.Button.Ghost，Nunito/MiSans semibold，字距略松），文案/点击逻辑不变（暂停→打断选择）。
- 「今日番茄」按钮改为迷你票签形状（小票根，左右小缺口），点击打开 sheet_today_stats；弹层改成票根纸面弹层：三格统计数字用 Nunito（保留 tv_stat_today/voided/remaining），今日任务选择列表行票签化（保留 today_pick_container/tv_today_pick_lock/btn_today_go_list/btn_today_close）。
- 打断选择窗口 sheet_interrupt：改为票根下联弹层（顶部撕口/虚线、标题「是什么打断了你？」、内部/外部两张大票签选项卡、取消；保留 btn_internal/btn_external/btn_interrupt_cancel 与逻辑）；记录弹窗 dialog_mark 换成票根纸面弹窗（保留原输入 id 与按钮逻辑）。
- 所有计时/打断/mark/pause/resume 业务逻辑一行不改。

### 4.3 回顾页（fragment_review.xml / ReviewFragment.java / GlassCalendarView.java）
- 日历面板：加静态水波焦散底纹 + 日期格显示「日号 + 当日番茄数」；今天 tomato_text 数字 + 下划线；选中格白玻璃+ tomato 描边；点选涟漪。
- 选中日摘要：改成票根行（左侧日期块：日号 Nunito 大数字 + 星期；虚线；右侧「n 个番茄 · 已完成 m」+ 撕口存根），保留现有 id。
- 「节奏与余量」deep 卡 → 深蓝灰票根（撕口+虚线+右侧旋转印章显示 节奏正常/待办偏多/待办偏少），保留 review_section_rope/review_rope_fmt 等字符串与 id。
- 每日记录：改成票根存根行列表（每条：日期 + 完成/预估 + 状态印章/数字），保留既有列 id 与表格数据；今日回顾四步保留但统一票根风排版。
- 保留用词本地化结果与全部逻辑/统计计算。

### 4.4 设置页与子页（fragment_settings.xml 等）
- 设置页重构为存根式极简分组列表：分组白卡（圆角 22dp，组间距 14dp），每行：左侧 36dp 圆角色块图标 + 中间标题（15sp semibold ink）+ 副标题（12sp muted_ink）+ 右侧当前值（13sp muted_ink）+ chevron；开关行右侧 SwitchCompat；不删任何既有 id（row_account、btn_tracked、各开关、数据导入导出按钮等全部保留），业务逻辑不改。
- 子页（计时设置/同步/账号/关于/引导）：统一字体、分组列表风格与票根细节（保留既有 id：et_server、btn_onboarding_skip 等）。

### 4.5 底栏与全局
- 底栏保持悬浮玻璃胶囊，选中项白色浮起圆块 + tomato 图标/文字；未选中 muted_ink；保留所有 nav_* id 与 nav_indicator。
- 弹层统一票根纸面风格；全局页面切换过渡保留；票扇入场/选中弹性、印章回弹、水波涟漪作为新增动效。
- 全站字体应用 MiSans；无硬编码颜色（新增色值仅允许用 `@color/` 既有 token 或透明度）。

## 5. 实施步骤
- E1（小A）：字体资源 + 主题排版 + TicketDrawable/印章/WaterCaustic 公共件 + 清单页票根重构（含设计任务弹窗、入口卡）+ SPEC §21.1 + PLAN-11 记录；构建+68 单测+对比度+SPEC 删除列 0。
- E2（小A）：计时页精修（刻度环/Nunito 数字/票签按钮/票根弹层）、打断与记录弹窗、回顾页（水波日历/票根摘要/深色票根/每日记录票根行）、设置页分组列表与子页统一、底栏打磨 + SPEC §21.2；构建+单测+对比度+SPEC 删除列 0。
- E3（主线）：模拟器安装实拍四页 + 关键弹层/打断流程，回报截图；小修收口。

## 6. 验收清单
- 构建：`./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest` → BUILD SUCCESSFUL，68 单测通过。
- 对比度：`node tools/contrast-check.js` → 0 未达标 / 0 token 不一致。
- SPEC：`git diff --numstat docs/SPEC.md` 删除列 0。
- 行尾：既有 CRLF 保持 CRLF；新增 XML/Java CRLF。
- 实拍：清单（票扇+刻度尺+简况票根+入口卡）、设计任务弹窗、计时（刻度环+幽灵按钮+票签今日番茄）、今日番茄弹层、打断选择与记录弹窗、回顾（水波日历+票根摘要+深色票根）、设置分组列表。
- 逻辑：清单 pick/start→计时→暂停→打断→记事项→自动暂停、设计任务今天自动 commit 等既有链路保持可用。

## 7. 变更记录
- 2026-12-26 创建 PLAN-11。
- 2026-12-26 E1（小A）：完成字体基础（MiSans/Nunito 字体资源与字体族、themes.xml 全局 @font/misans、全项目 sans-serif 替换、PP.Number/PP.NumberSmall、许可证 assets/licenses/Nunito-OFL.txt + MiSans-NOTICE.txt）；新增公共件 TicketDrawable / StampView（bg_stamp_ring）/ WaterCausticDrawable / TicketFanView；清单页票根重构（TicketFanView 票扇 + item_ticket_card 三套纸色 + 印章、周刻度尺、current_card 白纸票根 + 动态撕痕、card_future/activities/urgent 票签行、空态票根）；设计任务弹窗票根化（TicketDrawable 纸面 + 透明窗口 + 标题/专注票印章 + bg_ticket_input + 取消/保存内嵌按钮，保存/今天自动 commit 链路不变）；SPEC 追加 §21.1。验证：assembleDebug + 68 单测通过、contrast-check 0 未达标 / 0 不一致、SPEC 删除列 0。
- 2026-12-26 E2（小A）：计时页精修（TimerRingView 外圈 60 刻度环 + Nunito/MiSans 字体、票根下联虚线、幽灵主按钮字距、今日番茄迷你票签 + Nunito 数字）；打断选择弹层 / 记事项弹窗 / 今日番茄弹层票根纸面化（TicketDrawable 白纸 + 撕口虚线 + 印章，保留 btn_internal/btn_external/btn_interrupt_cancel/input 与 mark→pause 链路）；回顾页（GlassCalendarView 水波焦散底纹 + Nunito 日号/今日番茄数与下划线 + 白玻璃选中 + 500ms 双层涟漪 + setDayCounts；票根式选中日摘要、深蓝灰节奏票根 + 旋转状态印章、每日记录票根存根行、四步票签编号）；设置页分组白卡列表（22dp bg_group_card、36dp 图标、右侧当前值、保留全部既有 id）与计时设置/同步/账号/关于/引导子页统一；底栏白色浮起指示块 + tomato_text 选中色；SPEC 追加 §21.2。验证：assembleDebug + 68 单测通过、contrast-check 0 未达标 / 0 不一致、SPEC 删除列 0。
- 2026-12-26 E3（小A）：实拍验收小修——底栏 nav_indicator 降至 Z=0 / nav 提至 2dp 释出选中 tab 图标文字；清单页 current_tear_anchor 移至 current_metrics 后并动态取中点（不压指标 / 打断文字）；打断弹层副标题加 sheet_interrupt_hint 动态定位撕痕；记录弹窗去掉布局重复虚线 + 动态撕痕 + 按钮加粗统一间距 + ADJUST_PAN 防键盘遮挡；设置页 tv_timer_summary 放宽至 160dp 两行；周刻度尺 46→54dp + 4dp 底距。验证：assembleDebug + 68 单测通过、contrast-check 0 未达标 / 0 不一致、SPEC 追加 §21.3（删除列 0）。
