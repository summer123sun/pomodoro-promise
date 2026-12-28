# PLAN-14 立体感与动效强化

日期：2026-12-27
用户要求：卡片太素/背景原因显得很平面、没立体感，自行优化；今日任务页感觉空，多加动画特效，自行安排。

## 0. 边界
- 不改 engine/local/sync/account/model/service/net 语义与接口；不新增 Gradle 依赖；不 commit / restore / clean；不改 Windows 端。
- 不新增 color token（禁止改 colors.xml / values-night），透明度用 Paint.setAlpha / Color.argb(alpha, Color.red(existing), …) 等复用既有 token，禁止硬编码 #RRGGBB；新增 vector / drawable 只用既有 token。
- 行尾：既有 LF 保持 LF（fragment_list.xml、ListFragment.java、PLAN-14.md 等），既有 CRLF 保持 CRLF（strings.xml、SPEC.md、activity_task_detail.xml、item_today_task_row.xml、TaskDetailActivity.java）；新增 Java/XML CRLF。
- SPEC.md 只追加（§24 起），删除列必须 0；PLAN-14 记录各阶段。
- 动画一律尊重 Motion.animationsEnabled()；View/Drawable detach 或不可见时停止 ticker，不泄漏；控制 onDraw 开销（缓存 shader/paint/bitmap），避免明显掉帧。
- 不新增 lucian 元素（沿用既有）。

## 1. 背景氛围 + 票根/浮卡立体层次（H1，清单页与共享材质）

### 1.1 自绘页面背景 PageBackdropDrawable（新 ui/PageBackdropDrawable.java）
- 替换清单页根背景（ListFragment 根视图 setBackground(new PageBackdropDrawable(ctx))）：保留顶部 header_start → paper 的暖纸渐变；
- 叠加 2~3 枚大尺寸柔光色斑（tile_tomato / indigo / teal / tile_amber 等既有 token + setAlpha，RadialGradient 柔边），缓慢漂移呼吸（12~18s 周期）；
- 叠加极细纸纹颗粒（预生成小 tile Bitmap + BitmapShader 平铺，ink / line_strong 极低 α，约 4~6%）与底部轻微暗角（line_strong 低 α 从底部向上渐变），让卡片从背景“浮”起来；
- 与滚动联动视差：ListFragment 的 ScrollView onScrollChanged 回调把滚动量传给 backdrop（setScrollOffset），色斑与纸纹按 0.1~0.2 系数反向缓移，形成纵深；
- 静态（动画关闭）时仍保留色斑/纸纹/暗角；detach 停 ticker。缓存 shader/paint/bitmap。

### 1.2 TicketDrawable 深度升级（opt-in，不破坏其他页）
- 新增可选开关（如 setDepthEnabled(true) / setLift(float)），默认保持既有观感；在清单页任务卡（ListFragment.bindTicketCard 等）与今日任务页（TaskDetailActivity.applyRowPaper / applyEditPaper / applyNewFormPaper）启用；
- 启用后：两层投影（近距 contact shadow 偏移 0,2dp 较深 + 远距 ambient shadow 偏移 0,6~8dp 扩散更淡，颜色用 glass_shadow / scrim token 派生），纸面叠加极轻垂直渐变（顶部纯白 → 底部带一点点暖纸色 tile_tomato/paper 低 α 或 line 低 α）、顶部 1dp 内高光（glass_hi）与底部纸厚边缘线（line_strong 低 α），做出纸张厚度与悬浮层次；
- 纸面区域、撕口、虚线、文字位置不得被破坏；不得因阴影外扩被父容器裁切（阴影需画在视图边界内，必要时通过扩大绘制内边距实现并保持文字 padding 足够）。

### 1.3 清单页舞台与白浮卡层次
- 舞台 TicketFanView：选中卡与侧卡层次拉开——侧卡 translationY 10→14dp、scale 0.88→0.86、alpha 0.92→0.88；选中卡 elevation 略增、投影使用暖灰（outlineAmbientShadowColor/outlineSpotShadowColor 用 @color/line_strong 或现有暖色 token）；切换选中时弹簧回弹更明显并带轻微 rotationX 3D 回稳（尊重动画开关）；
- 选中任务卡常驻轻漂浮（translationY ±3~4dp、周期约 5s）与周期光泽扫过（每 7~10s 一次斜向高光，低 α，一次扫过后停一会儿再扫；关闭动画静态）；侧卡保持既有摇摆/漂浮装饰；
- 浮卡（overview_card / current_card / 三张入口卡）：bg_float_card 升级为带轻微底部纸面渐变/内阴影与顶部高光的层次；elevation 12→16dp，outline shadow 颜色改暖灰（line_strong）使投影更明显；hover/按压缩放沿用 Motion.pressSquash；
- 三张入口卡加周期微光扫过（错峰，一次一次扫，不花哨）；当前任务卡与总览卡进入视口时的入场（上浮/淡入/3D 轻翻）保持并略加强；
- LiquidGlassPanelView 外部再加一层柔和落影（如用 elevation + 暖灰 outline，或在 onDraw 底部外侧留带内绘制），让玻璃大卡整体悬浮。

### 1.4 清单页装饰动效
- 背景层可在舞台右上/刻度尺旁增加 1~2 个极低存在感的漂浮小元素（复用 deco_float_leaf / deco_float_cloud / deco_float_bubble 等或 backdrop 内绘制的小光点），缓慢游动/摇摆，不拦截触摸、不抢主视觉（关闭动画静态）。

## 2. 「今日任务」页丰富与动效（H2，TaskDetailActivity + activity_task_detail.xml + item_today_task_row.xml）
- 背景：detail_root 使用 PageBackdropDrawable（与清单页同款色斑呼吸 + 纸纹 + 暗角），标题区与列表不再显得空；
- 任务行立体与入场：行票根启用 TicketDrawable 深度（阴影/渐变/高光/底边），入场改为错峰 3D 上浮（rotationX 8°→0 + translationY + 淡入，约 70ms 错峰）；保存刷新后重新错峰入场；
- 行装饰：每行右上角或左下角放 1 个极淡的小装饰 vector（复用 deco_float_sparkle / deco_float_leaf 等，低透明度）或票根号（如「NO.01」小字，muted_ink），轻漂浮/摇摆，不干扰任务名与预估；
- 双击进入编辑：编辑卡以 scale 0.96→1 + 淡入 + 轻翻（spring）展开；取消/保存切回行时行回弹；
- 新建按钮 btn_add：主色胶囊加周期扫光 + 按压缩放（pressSquash）；点击展开新建表单 (new_task_card) 用弹性翻入（rotationX 6→0 + 上浮 + 淡入），收起后退场；表单票根启用深度；
- 空态升级：tv_detail_empty 从单行灰字升级为「空态组合」：复用票根虚线框或柔和光晕 + 插画（deco_sprout 或 deco_tomato_garden 等既有素材，居中 120dp 左右）+ 轻摇摆/漂浮动画 + 文案「今天还没有任务，点下面新建一个」，保持 tv_detail_empty id 与可见性逻辑；
- 页尾信息签（填补底部留白）：在新建按钮 + 新建表单下方放一枚轻票根/胶囊「今日共 n 个任务 · 预计 m 个番茄」（数字跟随 today.committed 实时刷新，数值变化有弹跳/滚动动画；空时显示「今天还是一张白纸」之类温和文案或保持 0 值；id 如 tv_detail_footer / detail_footer_card），下方可配一枚缓慢漂浮的淡色装饰插画（如 deco_tomato_garden 低 α 或 deco_float_* 组合）；
- 顶部提示「双击任务可编辑」/印章/返回按钮保持；标题旁或顶部空白可加 1~2 个轻漂浮装饰；
- 本轮仍不加进度/打断/操作区块，行常态仍只显示任务名 + 预估番茄（+ 装饰性票根号/小装饰）。

## 3. 实施与验收
- H1（小A）：§1 清单页立体与动效 + SPEC §24.1 + PLAN-14 记录；构建 + 68 单测 + 对比度 + SPEC 删除列 0。
- H2（小A）：§2 今日任务页丰富与动效 + SPEC §24.2 + PLAN-14 记录；构建 + 单测 + 对比度 + SPEC 删除列 0。
- H3（主线）：模拟器实拍（清单页上下屏、今日任务页列表/空态/编辑态、多帧或中途帧确认动画），按反馈小修收口。

## 4. 实施记录

### H1（小A，2026-12-27）

- 背景：新增 ui/PageBackdropDrawable.java（CRLF）——暖纸渐变 header_start → header_end → paper + 3 枚柔光色斑（tile_tomato / indigo / teal，漂移 24/18/20dp、周期 15/17/12.5s、呼吸 0.72~1.0）+ 128px 纸纹 tile BitmapShader（ink / line_strong α10~17 ≈ 4~6.7%）+ 底部 line_strong 暗角（底部 24%）+ 2 枚小光点（amber / teal，α58/66，周期 9.5/11.5s）；setScrollOffset 视差 0.15 / 0.18 / 0.10；单 ValueAnimator ticker 由 setVisible 启停，关闭动画静态；ListFragment 根视图 setBackground，ScrollView 通过 ViewTreeObserver.OnScrollChangedListener 传入 scrollY；fragment_list.xml 根移除 bg_page_gradient。
- 票根深度：TicketDrawable 新增 setDepthEnabled(boolean)（默认 false）+ setLift(float dp 2~6.5，默认 6）；ListFragment.bindTicketCard 为七套任务卡启用。纸面内边距左/右/上 3dp、底 8dp（纸宽与标题位置不变，纸底边 265→260dp、撕口 149.7→146.9dp）；投影画在视图边界内：contact scrim α78 偏移 0,2dp 外扩 1dp + ambient scrim α44/α22 偏移 0.9×/1×lift 外扩 ≤1.8dp；纸面叠层：顶部 card α72 → 46% 透明 → 底部 tile_tomato α66 垂直渐变、底部 4dp line_strong α46 内阴影、底部 1.2dp line_strong α84 纸厚线、顶部 1dp glass_hi α0.85 内高光；getOutline 深度模式取纸面圆角矩形。其他页面（Review / Today / 弹窗 / TaskDetail）默认关闭不受影响。
- 舞台：TicketFanView 侧卡 translationY 14dp / scale 0.86 / alpha 0.88；选中卡 elevation 15dp；22dp 圆角 outline（纸面内缩 3/3/3/8dp）+ outline shadow 颜色 line_strong；切换选中 420ms + Motion.springStrongInterpolator，rotationX 5.5°/2.2°→0（结束强制归 0）；选中卡常驻漂浮 0↔-3.5dp / 5s；周期低 α 扫光 Motion.sheen(22dp, alpha 64, 内缩 3/3/3/8dp) 每 8.2s（首次 1.6s）；generation 防旧回调；detach / setCards 取消。
- 浮卡：bg_float_card 升级五层（card → 底部 tomato_soft 暖纸微渐变 → 底部 glass_shadow 内阴影 → 顶部 glass_hi 高光 → 1dp line 边）；overview_card / current_card / 三入口卡 elevation 16dp + line_strong outline；today_activity_panel elevation 16dp + line_strong outline，LiquidGlassPanelView 增加 32dp 圆角 outline provider；overview_card / current_card 入场加强为 enterUp3D(28dp, 0.94, 11°, 520ms)；三入口卡错峰周期扫光 Motion.sheen(22dp, alpha 56) —— future 2.6s/11s、activities 5.8s/13s、urgent 9.0s/12s；onDestroyView 取消。
- 装饰：PageBackdropDrawable 内 2 枚极低存在感光点（舞台右上 0.86w/0.14h、刻度尺左 0.10w/0.46h），缓慢游动，关闭动画静态，不拦截触摸。
- 文件：新增 ui/PageBackdropDrawable.java（CRLF）；修改 ui/TicketDrawable.java、ui/TicketFanView.java、ui/Motion.java、ui/LiquidGlassPanelView.java、res/drawable/bg_float_card.xml（CRLF），ui/ListFragment.java、res/layout/fragment_list.xml、docs/SPEC.md（仅追加 §24.1，CRLF）、docs/PLAN/PLAN-14.md（LF）。未改 TaskDetailActivity / activity_task_detail.xml / item_today_task_row.xml / item_ticket_card.xml / strings.xml / colors.xml / values-night / engine / local / sync / account / model / service / net；未加 Gradle 依赖；未新增 color token；无硬编码 #RRGGBB；未 commit / restore / clean。
- 验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL，68 tests / 0 failures / 0 errors；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；行尾：ListFragment / fragment_list / PLAN-14 LF，TicketDrawable / TicketFanView / Motion / LiquidGlassPanelView / bg_float_card / PageBackdropDrawable / SPEC CRLF。

### H2（小A，2026-12-27）

- 背景：activity_task_detail.xml 的 detail_root 改为 FrameLayout（内部 LinearLayout 保留全部既有 id），移除 bg_page_gradient；TaskDetailActivity.setupBackdrop() 设 PageBackdropDrawable，detail_scroll 通过 OnScrollChangedListener 传 scrollY → setScrollOffset（视差 0.15 / 0.18 / 0.10）；onStart / onStop 切换 backdrop.setVisible 启停 ticker，onDestroy 移除监听并置空。
- 行深度票根：applyRowPaper / applyEditPaper / applyNewFormPaper 启用 TicketDrawable 深度模式（setDepthEnabled(true) + setLift(6f)；newForm 补 setHighlightEnabled(true)）；item_today_task_row 的 task_row_view 改 FrameLayout（padding 18/14/18/16dp），撕口比例按深度纸面内边距 (3dp / 8dp) 换算。
- 进入场：Motion.enterUp3D(root, index * 70ms, 20dp, 0.96, 8°, 420ms)；保存 / 删除 / 新建成功后 lastSignature=null → 重建同样错峰入场。
- 行装饰：右上 task_row_no「NO.%02d」（Nunito Bold 10sp、muted_ink、alpha 0.72）alpha 0.55↔0.85 轻呼吸（2700~3300ms）；右下 task_row_deco 16dp deco_float_sparkle（alpha 0.5）漂浮 2.4dp（2600~3040ms）+ 摇摆 ±5°（2200~2500ms）；tag(R.id.task_deco) + rowAnimators 管理，rebuildRows / detach 取消，关闭动画静态。
- 编辑动效：openEdit 用 enterEdit3D（0.96→1 + 淡入 + rotationX 6°→0 + 10dp，340ms spring，结束强制 rotationX 0）；exitEditState 切回行 playRowRebound（scale 1→1.02 120ms → 1 300ms spring）；取消时 flushPendingRebuild 无重建则仅回弹，保存 / 删除走重建错峰入场。
- btn_add：保留 pressSquash；addSheenLoop 首次 1.4s 后每 8.8s 调 Motion.sheen(btnAdd, 28dp, 96)（600ms 一次不常驻），onDestroy removeCallbacks；new_task_card 展开 enterNewFormCard（rotationX 6°→0 + 16dp + 0.97 + 淡入，360ms spring），收起 collapseNewFormCard 反向 200ms 后 GONE 归位（newFormOpen 防误隐藏），新建成功立即隐藏归位。
- 空态：tv_detail_empty 升为 LinearLayout 组合（id 不变）：bg_ticket_add_dash 虚线票根框内居中 iv_detail_empty_deco（deco_sprout 124×82dp，alpha 0.95）+ tv_detail_empty_text（原「今天还没有任务，点下面新建一个」）；首次显示 enterUp3D(14dp / 0.96 / 6° / 380ms)；插画漂浮 4dp / 3200ms + 摇摆 ±3.5° / 2400ms，隐藏 / 关闭动画时静态。
- 页尾信息签：detail_footer_card（applyFooterPaper：TicketDrawable 无撕口深度模式 lift 4.5dp）+ tv_detail_footer；updateFooter 每次 render 刷新 n = committed.size()、m = Σ estimateOf（与行同口径），数字 Nunito Bold（withNunitoDigits）；detail_footer_fmt / detail_footer_empty 追加 strings.xml 末尾；数值变化 bounceFooter 1→1.07→1（110ms + 340ms spring），首次不弹。页尾 iv_detail_footer_deco（deco_tomato_garden 112×75dp，alpha 0.42）漂浮 4dp / 4400ms + 摇摆 ±3° / 3300ms；顶层 deco_detail_top_sparkle（14dp，alpha 0.4，top|end 30/98dp）与 deco_detail_top_cloud（30dp，alpha 0.24，top|end 68/28dp）轻漂浮；pageAnimators 统一取消，关闭动画静态。
- 文件：修改 ui/TaskDetailActivity.java、res/layout/activity_task_detail.xml、res/layout/item_today_task_row.xml、res/values/strings.xml（均 CRLF），docs/SPEC.md（仅追加 §24.2，CRLF）、docs/PLAN/PLAN-14.md（LF）；未新增文件。未改 ListFragment / 清单页 / item_ticket_card / colors.xml / values-night / engine / local / sync / account / model / service / net；未加 Gradle 依赖；未新增 color token；无硬编码 #RRGGBB；未 commit / restore / clean。
- 验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL，68 tests / 0 failures / 0 errors；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0（仅追加 §24.2）；行尾：TaskDetailActivity / activity_task_detail / item_today_task_row / strings / SPEC CRLF，PLAN-14 LF。

### H3（小A，2026-12-27）

- 背景：H1/H2 实拍反馈清单页与今日任务页背景下半部灰绿 / 灰褐色雾感（teal 色斑 α62、cy 0.86h 覆盖下半屏 + 暗角自 0.76h 起 α40）。
- 修改 ui/PageBackdropDrawable.java（CRLF）：BLOB_ALPHA teal 62→28、indigo 48→40（tile_tomato 236 不变）；BLOB_CY_FRAC teal 0.86→0.96；vignette 起始 h*0.76→h*0.86（onBoundsChange 与 draw 两处）、line_strong α40→22；半径 / 呼吸 / 漂移 / 纸纹 / 视差 / 光点 / ticker 启停逻辑不变。
- 文件：修改 ui/PageBackdropDrawable.java、docs/SPEC.md（仅追加 §24.3，CRLF）、docs/PLAN/PLAN-14.md（LF，追加 H3 记录）；未新增文件；未改其他页面 / 布局 / 动效，未改 engine / local / sync / account / model / service / net；未加依赖；未新增 color token；无硬编码 #RRGGBB；未 commit / restore / clean。
- 验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL，68 tests / 0 failures / 0 errors；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；行尾：PageBackdropDrawable / SPEC CRLF，PLAN-14 LF。
