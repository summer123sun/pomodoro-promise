# PLAN-15 计时页重做：大圆环计时器 + 单一主按钮

日期：2026-12-27
用户要求（原话要点）：
1. 计时页最上方的字不需要；
2. 整个页面就是一个大圆环计时，或者设计更炫酷、更有交互性、更有设计感的计时器；
3. 下面就是开始任务 / 暂停任务，其他多余按钮都不需要了；
4. 清单页选择什么任务，计时页就是对应任务的番茄钟。

## 0. 边界
- 不改 engine/local/sync/account/model/service/net 语义与接口调用；不加 Gradle 依赖；不 commit / restore / clean；不改 Windows 端。
- Tomato Focus 单套配色；不新增 color token（不改 colors.xml / values-night）；透明度用 Paint.setAlpha / Color.argb(alpha, existing) 派生；禁止硬编码 #RRGGBB；新增 vector 只用既有 token。
- 行尾：既有 LF 保持 LF（fragment_today.xml、TodayFragment.java、PLAN-15.md 等），既有 CRLF 保持 CRLF（strings.xml、SPEC.md、TimerRingView.java 实测为 CRLF，按文件真实行尾保持）；新增文件用 CRLF。
- SPEC.md 只追加（§25 起），删除列必须 0；PLAN-15 末尾记录实施。
- 动画尊重 Motion.animationsEnabled()；View detach / onStop 停 ticker；缓存 Paint/Shader/Path，避免明显掉帧。
- theme-shots.js 依赖：计时页特征 id ring、btn_primary（必须保留且可见）；nav_today 探 ring。

## 1. 计时页布局重写（fragment_today.xml + TodayFragment）
### 1.1 删除
- 顶部日期行 timer_header（tv_date_overline / tv_date / tv_header_count）全部移除；TodayFragment 的 renderDate / header 引用清理。
- 当前任务块 timer_current（tv_current_title / tv_current_sub / timer_current_slots）移除（任务名改到圆环内展示，见 §2）。
- 「今日番茄」迷你票签 btn_today_toggle（tv_today_toggle_label / tv_today_toggle_count）移除；其弹层 sheet_today_stats.xml 与 item_today_pick.xml 保留文件但无入口，TodayFragment 里 openTodaySheet / renderTodaySheet / rebuildPickRows / onPickRowClick / clearTodaySheetRefs / remainingEstimate 等死代码清理（todaySheet/pick* 字段一并删）。
- 隐藏的 tv_swipe_hint 与 timer_tear_divider 虚线分隔可移除。
- 保留：today_scroll（ScrollView）、ring（TimerRingView，id 不变）、btn_primary（MaterialButton，id 不变）。
### 1.2 新布局结构
- 根 FrameLayout 背景改由 TodayFragment 在 onViewCreated 设 new PageBackdropDrawable(requireContext())（同清单页/今日任务页：纸纹 + 柔光色斑 + 暗角；onStart setVisible(true,false)、onStop setVisible(false,false)，可加滚动视差）。
- ScrollView today_scroll（fillViewport=true、overScrollMode=never、clipToPadding=false）→ 内层 LinearLayout width match_parent、height wrap_content 居中（用外层 minHeight/gravity 使内容垂直居中：建议 LinearLayout height="match_parent"? 在 ScrollView fillViewport 下子布局可 match_parent；设置 gravity="center_horizontal|center_vertical"、paddingStart/End=page_padding、paddingTop/Bottom 24dp）。
- 垂直内容只有两块：
  * 大圆环区（FrameLayout ring_wrap，约 320dp×320dp 居中；见 §2 自绘 + 叠加文字）。
  * 主按钮 btn_primary（约 244dp 宽 × 58dp 高，圆角胶囊，marginTop 约 28dp，居中）。
- 无其他按钮、无票签、无卡片包裹。
### 1.3 主按钮 btn_primary（唯一操作）
- 文案（新增字符串，追加 strings.xml 末尾）：
  * 空闲有当前任务：「开始任务」 timer_btn_start_focus
  * 运行中：「暂停任务」 timer_btn_pause_focus（点击仍先弹打断选择窗口 → 记录 → mark → pause，保持原业务）
  * 暂停中：「继续任务」 timer_btn_resume_focus（POST /api/timer/resume）
  * 无当前任务：「去清单选任务」 timer_btn_go_list（切清单 Tab + Toast today_need_current，同原行为）
  * 休息中（shortBreak/longBreak，若业务可能出现）：运行中仍「暂停任务」/暂停中「继续任务」，空闲时按原 ring 状态。
- 样式：主色填充胶囊（tomato 底 + on_primary 白字，可用 materialButtonBackgroundTint/backgroundTintList 或新 style PP.Button.Focus 复用 token），配 PlayPauseDrawable #007（图标色改 on_primary 白色；去清单时可切 ghost 样式 ink 字，按小A实现保持可读对比）；elevation + 暖灰 outline shadow（line_strong）或深度阴影；Motion.pressSquash；周期微光扫过（Motion.sheen 每 8~10s 一次）；状态切换时图标变形动画保留，文案变化可带轻微淡入/滑动。
- 保留无障碍：contentDescription / 文本可读。

## 2. 大圆环计时器（TimerRingView 升级 + 环内任务/时间信息）
### 2.1 环内信息（任务名 / 倒计时 / 状态 / 类型）
- 大圆环视图约 320dp（padding 由 Halo 预留在内），环实际直径约 270dp；环内玻璃盘区域直径约 230~240dp。
- 环内垂直居中排版（可用 TimerRingView 自绘或 FrameLayout 叠加 TextView；要求中文任务名支持 ellipsize 两行以内、Nunito 倒计时不跳字）：
  * 顶部小字：类型标签（专注 / 短休息 / 长休息 / 事务番茄钟），11~12sp，muted_ink；休息时可用 ok_text 色。
  * 任务名：当前任务标题（MiSans Bold 15sp，ink，居中，最多 2 行 ellipsize end；无当前任务显示「还没有选择任务」muted_ink，点击环/按钮跳清单）。任务切换时标题做一次上滑淡入/弹入（尊重动画开关）。
  * 中间倒计时：Nunito ExtraBold 约 62~68sp，tnum，ink（休息时 ok_text / 专注 tomato_text 均可，保持对比）；每秒刷新。
  * 底部状态小字：待开始 / 专注中 / 已暂停（12sp muted_ink）。
- a11y：ring contentDescription 包含类型 + 状态 + 剩余时间（沿用原无障碍）。
- 保留 TimerRingView 类名/构造/setProgress 重载/无障碍契约；可新增 setTaskTitle(...) / setCenterTextVisible(...) 等；setProgress 保持兼容（旧 kindLabel/statusLabel 参数继续接收或忽略但显示不重复）。
### 2.2 视觉升级（更炫酷）
- 主环：轨道 12~14dp 圆头（indigo_soft 或 line 玻璃轨道 + 内侧细高光/内阴影层次）；进度弧更粗圆头，颜色用既有 token 渐变（专注 tomato → tomato_dark；休息 teal → ok_text；用 SweepGradient/LinearGradient 或双层弧叠加）；进度末端发光球（RadialGradient 光晕 + 内核高光 + 呼吸胀缩）。
- 环内玻璃盘：淡玻璃圆面（card/paper 高 α + 径向高光 + 底部内阴影 + 极细描边），与清单页液态玻璃/纸面材质呼应，让大圆环像悬浮玻璃仪表盘。
- 环外刻度：保留/加强 60 格刻度（12 格主刻度略长），进度末端附近刻度渐亮或随进度点亮（弱化远处），增加“仪表感”。
- 状态相关动效（尊重动画开关；关闭时静态终态）：
  * 运行中：环外暖光晕 2.8s 呼吸；旋转微光弧 7s 一圈；沿环 2~3 颗微光粒子/小光点（tomato / amber / teal 低 α）错相绕行（8~14s 一圈，或围绕环缘漂浮）；进度末端光点呼吸更明显；最后 60 秒/最后 10 秒可让末端光晕略加强（若实现简单可选）。
  * 暂停中：光晕停/减弱、粒子淡出、进度弧略降亮（或叠一层淡白罩），末端光点静止，整体“屏息”感。
  * 空闲：静态柔光 + 满环/整时长显示（沿用原口径：空闲时环显示一个完整番茄时长，剩余=总时长）。
- 状态切换过渡：开始瞬间环形冲击波（从环向外扩散并淡出，约 500ms）+ 进度弧弹性起转；继续/暂停时平滑过渡；任务切换时环内任务名与进度轻微弹入。
- 环内文字不能与刻度/弧重叠；不同屏宽不溢出（环固定 320dp 在 360dp 宽屏也需不超屏：若屏宽 < 360dp 用 304dp 或 layout 自适应）。
### 2.3 交互性（纯视觉，不改业务状态）
- 点击圆环本体 = 触发与 btn_primary 相同的 onPrimaryClick 逻辑（开始 / 暂停→打断窗口 / 继续 / 去清单）；按下有缩放回弹（约 0.97→1 spring）。
- 触摸/拖动环面：在触点角度处点亮一段跟随手指的高亮光弧（拖尾，松手约 400ms 淡出）；仅视觉反馈，不改变计时剩余时间，不触发业务请求。区分 tap（触发主操作）与 drag（仅拖尾）。TimerRingView 提供回调/监听接口给 TodayFragment 绑定 onClick 即可。
- 从清单切任务：today.currentActivityId 变化时，环内任务名更新并播放切换动效；开始计时用该任务 id（原有）。

## 3. 清单页选择 → 计时页对应任务
- 清单页点侧卡 / 左右滑动 → onTaskCardClick → 非 busy 时 POST /api/today/pick → today.currentActivityId；点选中卡仍进入今日任务详情页。
- 计时页：当前任务 = s.today.currentEntry()，回退遍历 committed 找 timer.activityId 对应项（沿用原逻辑）；startFocus 仍用 s.today.currentActivityId 作为 activityId。
- 实拍需验证：清单选 B 卡 → 切计时 Tab 显示 B 的任务名；点开始任务 → 计时中环运行；暂停 → 打断窗口流程仍可用；继续；结束/休息显示正常（如可注入）。

## 4. 实施与验收
- I1（小A）：§1/§2/§3 实现 + SPEC §25 + PLAN-15 记录；构建 + 68 单测 + 对比度 + SPEC 删除列 0。
- I2（主线）：模拟器实拍（计时页空闲/运行中/暂停中/无任务，清单选任务联动，打断窗口），按观感小修收口。

## I1 实施记录（小A，2026-12-27）

- 布局：fragment_today.xml 整文件重写（LF）：today_root（无 background，代码设 PageBackdropDrawable）→ today_scroll（fillViewport / overScrollMode never / clipToPadding false）→ 垂直居中 LinearLayout（padding 20/24/20/24dp）→ ring_wrap（match_parent 宽 × 320dp 高，内 TimerRingView id=ring match_parent）→ btn_primary（PP.Button.Focus，244×58dp，marginTop 28dp）。删除 timer_header / timer_current / btn_today_toggle / tv_swipe_hint / timer_tear_divider；保留 today_scroll / ring / btn_primary；sheet_today_stats.xml、item_today_pick.xml 文件保留无入口。
- 环内信息：TimerRingView 自绘（不叠加 TextView），StaticLayout 最多 2 行 ellipsize end（宽 min(180dp, 1.6×盘半径)）；类型 11.5sp MiSans Medium（-74dp）、任务名 MiSans Bold 15sp（-40dp，无任务 muted_ink「还没有选择任务」timer_ring_no_task）、倒计时 Nunito ExtraBold 64sp tnum（+22dp，专注 ink / 休息 ok_text）、状态 12sp（+70dp：待开始 / 专注中 / 已暂停，timer_ring_status_*）。标题切换 300ms spring 上滑 7dp + 淡入（首次不播）。contentDescription = 类型 · 状态 · 剩余 X 分 Y 秒。
- 环视觉：描边 13dp、HALO_PAD 18dp（中心线直径 271dp、玻璃盘 238dp）；indigo_soft 轨道 + 纵向高光 / 内阴影叠层；SweepGradient（-90° 起）双色进度弧（tomato→tomato_dark→tomato；teal→ok_text→teal）+ on_primary 高光弧 + 休息 ok_text 托底；末端 RadialGradient 发光球（单位半径缓存 + Matrix）；玻璃盘 card 216α + 径向高光 + 底部内阴影 + 1.2dp 渐变细描边；60 刻度（12 主刻度）末端 ±28° 渐亮。
- 环动效参数：外光晕 2.8s 呼吸（运行 0.46+0.54×breathe，暂停 0.26，空闲 0.42）；旋转微光 7s 一圈 26°（α(70+70×breathe)×energy）；3 粒子 9 / 11.5 / 13s 错相 0 / 0.37 / 0.71 绕行 ±3dp；末端光晕呼吸 + 最后 60s 1.25× / 10s 1.55×；energy 420ms 过渡；开始冲击波 500ms（扩散 26dp、α150×(1-p)²）+ 弧脉冲 520ms + 弹性起转（springInterpolator）；暂停弧 α156 降亮、粒子淡出、末端静止；空闲静态柔光；Motion.animationsEnabled() 关闭时全部静态终态；单 ticker + 缓存 Paint / Shader / Matrix / StaticLayout，detach / 不可见取消并停 ticker。
- 环交互：tap（≤600ms、位移 ≤ touchSlop、落在环外缘 +16dp 内）→ performClick → OnRingClickListener → onPrimaryClick；按下 0.97（120ms）→ 1（340ms spring）；按住 / 拖动 ±24° 高亮光弧拖尾随手指，松手 400ms 淡出；纯视觉不改计时 / 不发请求；DOWN 在环外交还 ScrollView。
- TodayFragment：整文件重写（LF）；删除 openTodaySheet / renderTodaySheet / rebuildPickRows / onPickRowClick / clearTodaySheetRefs / renderDate / renderCurrent / remainingEstimate 及 todaySheet / stat* / pick* 字段；保留打断流程（showInterruptSheet → showMarkDialog → mark → pause）、currentEntry 回退、startFocus 用 today.currentActivityId；主按钮四态（timer_btn_start_focus / timer_btn_pause_focus / timer_btn_resume_focus / timer_btn_go_list），PP.Button.Focus（tomato 底 + on_primary 白字 / 图标、58dp、29dp 圆角、elevation 8dp、line_strong outline shadow）；PlayPauseDrawable 默认 on_primary，running 变化时变形；文案变化独立 ValueAnimator 200ms 淡入；pressSquash；sheen(29dp, 130) 入场 240ms + 周期 9s（onStop / onDestroyView 取消）；入场 Motion.enterStagger(90ms, ring_wrap, btn_primary)；页面背景 PageBackdropDrawable + 滚动视差。
- strings.xml（CRLF）末尾追加 8 条：timer_btn_start_focus / timer_btn_pause_focus / timer_btn_resume_focus / timer_btn_go_list / timer_ring_no_task / timer_ring_status_idle / timer_ring_status_running / timer_ring_status_paused；styles.xml（LF）末尾追加 PP.Button.Focus。
- §3 联动核查：ListFragment.onTaskCardClick 非选中卡在非 timerBusy 时 POST /api/today/pick 并更新 selectedActivityId；onFanStubSelect 委托 onTaskCardClick；syncSelection 跟随 today.currentActivityId；onStartFocusClick 先 pick 再 start。已正确，未改清单页。
- 未改 ListFragment / 清单页 / 任务详情页 / engine / local / sync / account / model / service / net；未加 Gradle 依赖；未新增 color token；无硬编码 #RRGGBB；未 commit / restore / clean。
- 验证：:app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；contrast-check → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0。

## I2 收口小修（小A，2026-12-27）

- 环内任务名（TimerRingView）：根因为 titlePaint 为 Paint.Align.CENTER 却交给 StaticLayout 绘制，行偏移与对齐冲突导致标题左移越界且不居中。改为自绘折行 + 按行居中：最大宽度 = 2×discR − 36dp（约 202dp，两侧各 18dp 留白，严格在玻璃盘内）；按 measureText 断行（不拆代理对 / 英文数字单词，优先空格断行）；最多 2 行、末行超宽按字符回退加 …（连同省略号不超最大宽度）；行高 20dp，每行在行盒内垂直居中、cx 水平居中；1 行槽位 -40dp，2 行槽位 -44dp 且类型标签 -74dp → -82dp 上移，倒计时 +22dp / 状态 +70dp 位置稳定；无任务「还没有选择任务」走同一居中路径不越界；标题切换 300ms spring 上滑 7dp + 淡入保持；预排版缓存 titleLine1 / titleLine2 / titleTwoLines，onDraw 不分配对象；重建时机 attach / applyThemeColors / onSizeChanged / setTaskTitle。
- 状态文案：TodayFragment.statusText(t, kind) 运行中 shortBreak / longBreak → timer_ring_status_rest「休息中」；暂停仍「已暂停」；专注 / 事务番茄钟仍「专注中」。strings.xml（CRLF）末尾追加 timer_ring_status_rest。
- 未改 fragment_today.xml（自绘方案无需改布局）、业务引擎 / 接口、清单页 / 任务详情页；未加依赖；未新增 color token；无硬编码 #RRGGBB；未 commit。
- 验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL；node tools/contrast-check.js → 36 行配对 / 31 token，对比度未达标 0 项 / token 不一致 0 项；git diff --numstat docs/SPEC.md 删除列 0；行尾：fragment_today.xml / TodayFragment.java / TimerRingView.java / PLAN-15 LF，strings.xml / SPEC.md CRLF。


