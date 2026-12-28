# PLAN-17 计时页立体化：分层动态氛围背景 + 3D 圆环 + 液态玻璃按钮 2.0

日期：2026-12-27（晚场）
用户要求：
1. 背景太空了，增加动画特效；
2. 整个页面太平面，要有立体感；
3. 按钮太素，增加动画特效；
4. 不会设计就上网找参考。

参考（已查）：
- Liquid Glass button anatomy（https://liquidglassdesign.com/blog/liquid-glass-button）：玻璃按钮六要素 = fill / tint / rim light（边缘光，左上最亮）/ specular highlight / shadow / readable label；"厚板"观感 = 顶边强高光 + 底部深色带；按压 = 从指尖开始向内发光 + 轻微下压 + 阴影收紧；静息态克制、交互时点亮。
- Aduok：layered box-shadows + flattened 3D tilt（https://www.aduok.in/blog/how-to-build-liquid-glass-buttons）。
- 立体感通用手法：投影分离（悬空高度）/ 厚底侧壁 / 倒角高光 / 内凹阴影 / 前景遮挡（bokeh 景深）/ 视差。

## 0. 边界
- 不改 engine/local/sync/account/model/service/net 语义与接口；不加 Gradle 依赖；不 commit / restore / clean；不改 Windows 端；不改清单页 / 任务详情页 / 回顾页 / 设置页（PageBackdropDrawable 默认行为不变）。
- Tomato Focus 单色板；不新增 color token（不改 colors.xml / values-night）；透明度用 Paint.setAlpha / Color.argb(alpha, existing)；禁止硬编码 #RRGGBB。
- 行尾：保持各文件实际既有行尾（fragment_today.xml / TodayFragment.java / TimerRingView.java / PLAN-17.md 为 LF；LiquidButtonDrawable.java / SPEC.md 为 CRLF；新增文件 CRLF）。
- SPEC.md 只追加（§27.1 / §27.2 / §27.3），删除列 0。
- 动画尊重 Motion.animationsEnabled()（关闭时静态终态）；不可见 / detach 停 ticker 与动画器；Paint/Shader/Path/Matrix/RectF 字段复用，onDraw 不分配对象（粒子用单位 RadialGradient + Matrix 缩放平移，参考 TimerRingView 现有做法）。
- theme-shots 依赖：ring、btn_primary 保留可见；点击圆环 = 主操作、暂停必须走打断流程、清单选卡联动不变。
- 计时页仍然只有「大圆环 + 单一主按钮」两个交互控件，不新增任何文字 / 按钮 / 卡片。
- 圆环实际外径不缩小（当前 348dp 视图外径约 320dp；本轮视图可加大到 356dp、外径约 328dp，为投影 / 厚底留空间）。
- 背景新增层次颜色克制：普通粒子 / 云 / 坡 α 峰值 ≤ 46；整体是"氛围"，不能盖过圆环与数字。

## 1. K1：计时页分层动态氛围背景（新 ui/TimerAmbientView.java + fragment_today.xml + TodayFragment）
目标：填满大片留白、补齐纵深层次，持续缓慢动画，不新增控件、不挡触摸。

### 1.1 结构
- 新增 ui/TimerAmbientView.java（View；两种模式 MODE_BACK / MODE_FRONT，同文件两类视图实例）：
  * today_root（FrameLayout）内顺序：ambient_back（MODE_BACK）→ today_scroll → ambient_front（MODE_FRONT）；均 match_parent、importantForAccessibility="no"、不可点击不可聚焦（前景层 onTouchEvent 返回 false，保证主按钮与圆环点击、滑动不受影响）。
  * 接口：setFocus(float cxPx, float cyPx, float outerRadiusPx)（TodayFragment 在布局完成 / 滚动 / 尺寸变化后把 ring 中心与环外半径传进来，坐标相对 today_root：getLocationInWindow 差值）；setTimerState(int state, boolean urgent)（0 空闲 / 1 运行 / 2 暂停 / urgent = 运行且剩 ≤10s；驱动强度与涟漪快慢）；setScrollOffset(int dy)。
  * 自身 ticker：onAttachedToWindow / onVisibilityChanged / onWindowVisibilityChanged 启停，尊重 Motion.animationsEnabled()；动画关闭或焦点未就绪时画静态终态（t=0）。
- 现有 PageBackdropDrawable（底色渐变 + 3 柔光色斑 + 纸纹 + 暗角 + 2 光点）作为 today_root 背景保留不变；TimerAmbientView 只叠加计时页专属层次。

### 1.2 MODE_BACK 层次（按绘制顺序；颜色全部 token + alpha；以焦点 (fx,fy) 与环外半径 R 为基准）
1) 景深背光：径向渐变圆 (fx,fy)，半径 R×1.65：card α 150 → card α 56（0.55）→ 0；让圆环从纸面"浮"出来。
2) 极光旋转光环：以 (fx,fy) 为中心的 SweepGradient 圆环（半径约 R×1.18，带宽约 22dp；分 3~4 层同心描边做柔边），颜色分段 tomato / indigo / amber 低 α（峰值 36~46）透明间隔；42s 转一圈，整体 6s 轻呼吸；用 Matrix 旋转 shader local matrix，不重建 shader。
3) 同心涟漪：3 圈从 R×1.02 扩散到 R×1.02 + 76dp 的细环，错相 1/3；α 从约 34 衰减到 0，线宽 1.4→2.6dp；颜色循环 tomato / teal / amber；周期：空闲 7.2s、运行 5.6s、最后 10s 2.2s；暂停静止低 α。
4) 底部草坡：两层柔和丘坡（后坡 ok α 20、前坡 teal α 32，高度约 90~130dp 与 55~80dp，正弦起伏 + 极慢横向漂移），前坡 5~7 根细草叶摇曳（±5°，3~4s 错相，ok_text α 46）；填满按钮下方的大片留白，呼应环内番茄苗。
5) 流云：3 朵自绘柔云（3 圆 + 椭圆，参考环外小云画法），位置左上 / 右上 / 右中，indigo α 22~26 / teal α 20，30~44s 缓慢横移 + 上下轻浮。
6) 上浮光尘（花粉）：12 枚柔光点从底部缓慢上浮（9~22dp/s，横向 sin 摇摆 8~26dp，尺寸 1.5~3.6dp，颜色 amber / tomato / teal / indigo 轮换，α 峰值 34~70 闪烁），循环；running 更亮，paused / idle 稍暗。
7) 星芒：6 枚四角星，分布上半与两侧（避开圆环中心区），闪烁周期 3.2~5.2s 错相（scale 0.35→1.0、α ≤ 70），颜色 amber / teal；极慢漂移 ±4dp。

### 1.3 MODE_FRONT 前景层（形成前景遮挡景深）
- 5 枚大尺寸虚化光斑（半径 14~34dp，α 峰值 12~22，颜色 amber / tomato / teal / indigo / card），分布在四周与下半屏（避开环内数字与按钮文字），20~34s 缓慢漂移（幅度 14~26dp）；2 枚前景小星芒闪烁。整体 α 很低，只做"空气里悬浮的光"，不遮挡阅读。

### 1.4 TodayFragment 接线
- 绑定 ambient_back / ambient_front；布局后（view.post / OnLayoutChangeListener）计算 ring 中心与 R 传给两层；滚动监听追加 setScrollOffset；render() 调 setTimerState(running ? 1 : paused ? 2 : 0, running && 剩余≤10s)；onStart/onStop 仅控制 backdrop/liquid 既有逻辑（环境层靠自身可见性启停）。
- 不改业务逻辑 / 状态机 / 请求链路。

## 2. K2：圆环 3D 立体化（TimerRingView + TodayFragment / fragment_today.xml）
目标：圆环像一枚悬浮在纸面上的玻璃仪表盘：有投影、有厚度、有倒角、能轻浮、能随拖动 3D 倾斜。

### 2.1 尺寸与落影
- fragment_today.xml ring_wrap 348dp→356dp；TodayFragment 缩放上限同步 356dp（min(屏宽−24dp, 356dp)，下限 220dp）；HALO_PAD_DP 14 保持，环外径约 328dp（不缩小）。
- 落影（绘制在光晕之前、最底层，固定于纸面不随漂浮移动）：
  * 宽柔环境影：径向渐变圆 (cx, cy+12dp)，半径 R×1.06，line_strong α 34→0；
  * 贴地接触影：(cx, cy+7dp)，半径 R×0.99，ink α 22→0（或 line_strong）；
  * 阴影随环漂浮高度微调（环上浮 → 阴影略淡略收；下沉 → 略深略展）；超出视图部分自然裁切（外层 α 已衰减到 0 附近）。

### 2.2 厚度与倒角
- 侧壁（厚底）：在 track 之前画一个向下偏移约 5.5dp 的圆环侧壁（同半径、笔宽 = stroke+1dp；纵向渐变：专注 tomato_dark → tomato_text α ~235；休息 ok_text → ok α ~235），上面的正面轨道会盖住上半，只露出底部厚度；再加一条底部外缘暗线（line_strong 低 α）。
- 玻璃盘内凹感：盘内顶部内阴影（line_strong 低 α 渐变弧）+ 底部内高光弧（on_primary α ~200，约 2dp→1.2dp）加强"下沉的玻璃盘"；盘底也可加 3.5dp 偏移侧壁（card 偏暖 / line_strong 低 α）做出托盘厚度。
- 倒角高光：轨道外缘加 1.6dp 细弧，SweepGradient 让左上最亮（on_primary α ~170）→ 右下淡出；与现有弧面高光叠加形成玻璃管立体感。
- 超大数字：给 clockPaint 加柔和投影（ink / ok_text α ~40~46，y 偏移约 2dp，radius 约 2.5dp），不改变字号与排版；tnum 不跳字、每秒脉冲 / 最后 60s / 10s 逻辑不变。

### 2.3 悬浮与 3D 倾斜（交互，纯视觉）
- 轻浮：整体（除纸面落影外）缓慢上下浮动：空闲 ±3.2dp / 5.6s，运行 ±2.4dp / 4.6s，暂停 ±1.2dp / 6.4s；落影同步微调。触摸拖动时淡出漂浮偏移（以拖动为主）。
- 拖动 3D 倾斜：拖动超过 touchSlop 后，按触点在环内的相对位置给视图施加 3D 倾斜：rotationY = clamp(dx/半宽, −1..1)×8°，rotationX = clamp(−dy/半高, −1..1)×8°（setCameraDistance 取约 8×视图高度 px 避免透视畸变）；松手 / 取消 / 淡出后 380ms 弹簧回正，不改业务、不改变 tap/drag 判定与点击回调。
- 保留：按压缩放 0.97 回弹、拖尾高光、开始冲击波、蝴蝶 / 叶云 / 番茄苗 / 时间动效；新增 public float getOuterRadiusPx() 供 K1 环境层读取。

## 3. K3：液态玻璃主按钮 2.0（LiquidButtonDrawable + fragment_today.xml + TodayFragment）
目标：从"带波浪的胶囊"升级为有厚底、有边缘流光、有气泡、按压会从指尖点亮发光的 3D 液态玻璃按钮。

### 3.1 布局与立体厚底
- fragment_today.xml btn_primary：264dp × 74dp（marginTop 30→26dp，与圆环视觉间距不变），视图内：顶部 3dp、左右 5dp、底部 10dp 留白；胶囊正面高约 61dp、圆角 ≈ 30.5dp。
- 绘制层次（由后到前）：
  1) 地面落影：胶囊形多层柔影（向下 3~8dp，ink / line_strong 低 α 6~16，3 层扩散）；
  2) 厚底（侧壁 / lip）：整体下移 5.5dp 的胶囊，纵向渐变：番茄 = tomato_dark→tomato_text；深蓝 = deep→deep 叠 ink α ~90（或 deep→stat_text 低亮）；下方再压 1dp 更暗边；
  3) 正面：主渐变（番茄 tomato→tomato_dark；深蓝 deep→deep_2，顶部略亮）+ 顶部弧面高光（on_primary α 120→32→0）+ 左上小椭圆镜面高光（on_primary α ~150）+ 底部内阴影（glass_shadow α 64）+ 底部内反射细弧（on_primary α 40）；
  4) 内部流动（全部裁剪在正面胶囊内）：3 层正弦液带（新增第 3 层，反向；第一层波峰加 1.2dp on_primary α ~70 的"液面亮边"）+ 2 枚柔光斑 + 气泡 6 枚（半径 1.2~2.8dp，自下而上 3.2~5.6s 错相，圆环描边 on_primary α ~80 + 高光点，两端淡入淡出；flowBoost 加快）；
  5) 周期斜向扫光（保留，α 提升到 ~86）；
  6) 边缘流光：沿胶囊描边 1.6dp 的 SweepGradient 亮段（on_primary α 峰值 ~200）5.2s 绕行一圈（SweepGradient + Rotate Matrix）；
  7) 1.25dp 内描边（rim 上亮下柔）+ 外发光 4 层（番茄 tomato / 深蓝 indigo；运行中随 2.8s 呼吸明暗微动）。
- 按压（state_pressed，经 onStateChange 读取）：正面下压 3.5dp（厚底 lip 收窄）、落影收紧变淡；同时触发「指尖内发光」：利用 Drawable.setHotspot(x,y)（View 触摸时自动回传）记录按压点，在按压点画 on_primary 径向柔光（半径约 1.4×胶囊高，α 峰值 ~110），松开后 260ms 淡出；按压释放后弹性回位。
- 周期性 pulse / burst / setFlowBoost / setVisible / start / stop / STYLE_* / Animatable 契约全部保留；新增 setUrgent(boolean)：运行且剩 ≤10s 时外发光与边缘流光按 0.8s 快脉冲且改 tomato 色，平时复原；渲染层 TodayFragment 传入。
- 保留：四态文案、#007 图标变形动画、contentDescription、Motion.pressSquash、无障碍对比度。

## 4. 实施与验收
- K1（小A）：§1 + SPEC §27.1 + PLAN-17 记录；构建 + 单测 + 对比度 + SPEC 0 删除 + 无硬编码色值 + 行尾。
- K2（小A）：§2 + SPEC §27.2 + PLAN-17 记录；同上验证。
- K3（小A）：§3 + SPEC §27.3 + PLAN-17 记录；同上验证。
- K 验收（主线）：模拟器实拍——空闲首屏、运行中、末段（注入 state_timer_late）、暂停态；间隔约 1s 两帧确认背景/按钮动画在动；按压 / 拖动倾斜帧；点击主按钮与圆环回归（打断弹层）；dumpsys gfxinfo 抽看帧耗时无明显飙升；与旧图对比确认圆环未变小、主按钮文字居中可读。

- K1 实施记录（小A，2026-12-27）：新增 ui/TimerAmbientView.java（CRLF，自绘 View，MODE_BACK / MODE_FRONT 两模式；today_root 内 ambient_back → today_scroll → ambient_front，两实例 match_parent、importantForAccessibility="no"、clickable / focusable=false、onTouchEvent 恒返回 false 触摸穿透）：MODE_BACK = 景深背光（card 径向渐变 R×1.65，α150→56(0.55)→0）+ 极光旋转光环（SweepGradient 圆环 R×1.18、带宽 22dp、3 层同心描边柔边，tomato α42 / indigo α40 / amber α38，42s 一圈 + 6s 呼吸，Matrix 旋转 local matrix）+ 同心涟漪 3 圈（R×1.02 → +76dp，错相 1/3，α34→0，线宽 1.4→2.6dp，tomato/teal/amber，周期 空闲 7.2s / 运行 5.6s / 末段 2.2s，暂停静止低 α）+ 底部草坡（后坡 ok α20 约 93~131dp、前坡 teal α32 约 51~77dp，正弦起伏 + 极慢横向漂移；前坡 6 根草叶 ±5°、3.1~4.0s 错相、ok_text α46）+ 流云 3 朵（3 圆 + 椭圆，indigo α26/22、teal α20，34~44s 漂移）+ 上浮光尘 12 枚（9.5~22dp/s、摇摆 8~26dp、1.5~3.6dp、amber/tomato/teal/indigo 轮换，α 峰值 34~46 闪烁）+ 四角星芒 6 枚（上半与两侧，3.2~5.0s 错相，scale 0.35→1.0，α ≤70，amber/teal，漂移 ±4dp）；MODE_FRONT = 5 枚虚化光斑（14~34dp，α 峰值 12~22，amber/tomato/teal/indigo/card，四周与下半屏，21~34s 漂移 14~26dp）+ 2 枚前景小星芒（α ≤34）。接口 setFocus / setTimerState(state, urgent) / setScrollOffset / setMode；自身 ticker（ValueAnimator 1s INFINITE Linear + SystemClock 相位，仅 invalidate）由 onAttachedToWindow / onVisibilityChanged / onWindowVisibilityChanged / onDetachedFromWindow 启停；Motion.animationsEnabled 关闭或焦点未就绪画静态终态 t=0 且不启动 ticker；Paint/Path/Matrix/Shader 字段复用、径向渐变单位半径 + Matrix 缩放平移、onDraw 不分配对象；颜色仅 R.color.amber/card/indigo/ok/ok_text/teal/tomato + alpha 派生，无新增 token / 无 #RRGGBB。fragment_today.xml（LF：today_root 内新增 ambient_back / ambient_front 两个 TimerAmbientView，保留 today_scroll / ring / btn_primary 等全部既有 id 与结构）。TodayFragment.java（LF：绑定两层并设前景 MODE_FRONT；view.post + today_root OnLayoutChangeListener + 滚动监听里用 getLocationInWindow 差值传 ring 中心与 ring.getOuterRadiusPx()；滚动监听追加 ambient.setScrollOffset；render() 传 setTimerState(running ? 1 : paused ? 2 : 0, running && 剩余 ≤10s)；onDestroyView 移除监听并清理引用）。TimerRingView.java（LF：仅新增只读 public float getOuterRadiusPx()，不改绘制）。docs/SPEC.md（CRLF，仅追加 §27.1）。偏差说明：§1.2 光尘 α 峰值 34~70 与 §0「普通粒子 α 峰值 ≤46」冲突，按 §0 边界收敛为 34~46（代码 DUST_MAX_ALPHA=46 夹取）。未改 TimerRingView 绘制 / LiquidButtonDrawable / colors.xml / values-night / strings.xml / 其他页面 / Windows 端；未加依赖；未 commit / restore / clean。验证：:app:assembleDebug :app:testDebugUnitTest BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；contrast-check 36 行配对 / 31 token，0 未达标 / 0 不一致；SPEC 删除列 0；行尾：TimerAmbientView.java（新增）CRLF，fragment_today.xml / TodayFragment.java / TimerRingView.java / PLAN-17.md LF，SPEC.md CRLF。

- K2 实施记录（小A，2026-12-27）：fragment_today.xml（LF）ring_wrap 348dp→356dp（注释同步 356dp）；TodayFragment.java（LF）圆环缩放上限 348→356（Math.max(220, Math.min(356, screenDp − 24))，HALO_PAD_DP 14 保持，环外径约 328dp 不缩小；K1 环境层 focus 接线未动）。TimerRingView.java（LF）绘制层次改造：纸面落影（最底层、光晕之前、固定纸面；宽柔环境影单位 RadialGradient 线性 Matrix 缩放置于 (cx, cy+12dp) 半径 R×1.06、line_strong 静止 α34→0；贴地接触影 (cx, cy+7dp) 半径 R×0.99、ink 静止 α22→0；烘焙 α40/26 × Paint alpha 0.85 实现静止 34/22，随浮高 alpha 0.5~1.0、半径 ×0.85~1.15，上浮略淡略收 / 下沉略深略展，超出视图自然裁切）；轻浮（除落影外整体 canvas.translate：空闲 ±3.2dp / 5.6s，运行 ±2.4dp / 4.6s，暂停 ±1.2dp / 6.4s；拖动超 touchSlop 后 floatDamp 260ms Decelerate 淡出为 0，松手 / 取消恢复为 1）；厚度侧壁（track 之前 canvas.translate 5.5dp 画同半径圆环，笔宽 stroke+1dp，纵向渐变 专注 tomato_dark→tomato_text α235 / 休息 ok_text→ok α235；底部外缘 22° 起 136° 的 1dp line_strong α64 暗线）；玻璃盘内凹（盘底向下 3.5dp 半径 discR 托盘侧壁 line_strong α46；盘内顶部内阴影弧 line_strong 横向渐变峰值 α58、宽 3.2dp、-155° 起 130°；底部内高光弧 on_primary 横向渐变峰值 α200、2dp + 1.2dp 双层，22° 起 136° / 30° 起 122°）；倒角高光（轨道外缘 ringOuterR−0.8dp、1.6dp 细弧，SweepGradient 0°=右顺时针，225° 左上最亮 on_primary α170 → 45° 右下淡出为 0，进度弧之后绘制）；超大数字 clockPaint 柔和投影（专注 ink / 休息 ok_text α44，y 偏移 2dp，radius 2.5dp；字号 / 排版 / tnum / 每秒脉冲 / 最后 60s / 10s 逻辑不变）；拖动 3D 倾斜（超 touchSlop 后 rotationY = clamp(dx/半宽, −1..1)×8°、rotationX = clamp(−dy/半高, −1..1)×8°，onSizeChanged setCameraDistance(8×视图高度 px)；松手 / 取消 380ms Motion.springInterpolator() 回正，关闭动画时直接归零并重置 floatDamp/rotation）；Motion.animationsEnabled 关闭时静态终态（无漂浮 / 无倾斜 / 落影静态）；新增 Paint / Shader / RectF 字段复用、onDraw 不分配对象；颜色仅既有 R.color.* token + withAlpha 派生，无新增 token / 无 #RRGGBB；不改 tap/drag 判定、点击回调、拖尾高光、按压缩放 0.97、冲击波、蝴蝶 / 叶云 / 番茄苗 / 时间动效、setProgress 三重重载、无障碍朗读契约。未改 LiquidButtonDrawable / colors.xml / values-night / strings.xml / 其他页面 / 其他 Windows 端；未加依赖；未 commit / restore / clean。偏差：无（侧壁全环绘制由正面轨道覆盖上半，顶部内缘保留少量侧壁厚度；落影用烘焙 α + Paint alpha 调制实现静止 α34/22）。验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；改动文件 grep 无 #RRGGBB（仅注释 lucian #007/#466/#001）无新增 color token；行尾：TimerRingView.java / TodayFragment.java / fragment_today.xml / PLAN-17.md LF，SPEC.md CRLF。

- K3 实施记录（小A，2026-12-27）：fragment_today.xml（LF）btn_primary 260×66dp / marginTop 30dp → 264×74dp / marginTop 26dp（注释同步：视图内 顶部 3dp / 左右 5dp / 底部 10dp 留白，正面胶囊高约 61dp、圆角 ≈ 30.5dp），id / clickable / focusable / contentDescription / btn_primary_icon / btn_primary_label 与内部结构 / 文本样式不变。LiquidButtonDrawable.java（CRLF，保留首行 lucian 注释）升级为液态玻璃 2.0：留白 3/5/10dp、圆角 30.5dp；绘制层次由后到前 = ① 地面落影 3 层（expand 3.0/1.6/0.6dp、dy 8.0/5.5/3.5dp、ink / line_strong α6/10/16，按压 ×0.65 收紧变淡）；② 厚底侧壁 lip 下移 5.5dp（番茄 tomato_dark→tomato_text；深蓝 deep→blend(ink α90, deep)；中性 glass_fill→line_strong；下方 1dp ink α72 暗边）；③ 正面（主渐变 tomato→tomato_dark / deep→deep_2 / glass_fill→card + 顶部弧面高光 on_primary 120→32→0 + 左上小椭圆镜面高光 on_primary α150 + 底部内阴影 glass_shadow α64 + 底部内反射细弧 on_primary α40，25° 起 130°）；④ 内部流动（clip 在正面胶囊内）：3 层正弦液带（新增第 3 层反向：方向 +1 / −1 / +1，基准 0.68 / 0.50 / 0.34h，振幅 3.2 / 2.2 / 1.8dp，波长 0.62 / 0.46 / 0.54w，周期 4.8 / 5.8 / 6.6s，α 系数 1 / 0.78 / 0.62；第一层波峰 1.2dp on_primary α70 液面亮边）+ 2 枚柔光斑 + 气泡 6 枚（半径 2.8 / 1.8 / 2.4 / 1.2 / 2.0 / 1.5dp，自下而上 5.6 / 4.4 / 5.0 / 3.2 / 4.8 / 3.8s 错相，描边 on_primary α80 + 高光点 α170，两端 16% 淡入淡出，flowBoost 加快）+ 按压指尖内发光；⑤ 周期斜向扫光（保留，α 78→86）；⑥ 边缘流光（沿胶囊描边 1.6dp 的 SweepGradient 亮段，on_primary α 峰值 200，5.2s 绕行一圈）；⑦ 1.25dp 内描边 + 外发光 4 层（tomato / indigo；运行中 2.8s 呼吸 ±16%；最后绘制并 clipOutPath 正面胶囊与厚底，仅保留外圈光晕）。按压：onStateChange 读 state_pressed → 正面下压 3.5dp（lip 5.5→2.0dp 收窄）、落影收紧变淡；按下 130ms Decelerate、松开 380ms 弹性过冲回位；setHotspot(x,y) 记录按压点 → on_primary 径向柔光（半径 1.4×胶囊高、α 峰值 110，unit RadialGradient + Matrix），松开 260ms 淡出；按压 / 发光进度由同一 ticker 驱动（无额外长驻动画器）。新增 setUrgent(boolean)：紧急时外发光与边缘流光 0.8s 快脉冲（α × 0.55~1.0）并改 tomato 色（预建 tomato SweepGradient，无 onDraw 分配），取消后复原。保留全部契约：STYLE_* / pulse / burst / setFlowBoost / setStyle / setVisible / start / stop / isRunning / Animatable / getTextColor / setAlpha / setColorFilter / getOpacity；Motion.animationsEnabled 关闭时静态终态；不可见 / stop 停 ticker 并取消瞬态动画；onDraw 不分配对象；颜色仅既有 token + alpha 派生（深蓝 lip 端色 = ink α90 叠 deep 混出），无 #RRGGBB / 无新增 token。TodayFragment.java（LF）：render() 的 liquid 分支追加 liquid.setUrgent(ambientUrgent)（= running && ringRemaining ≤ 10）；四态文案 / burst / pulse / flowBoost / PlayPauseDrawable / pressSquash / 入场 sheen / onStart / onStop / onDestroyView / K1 ambient 接线 / K2 ring 缩放（356dp）与倾斜均未动。docs/SPEC.md（CRLF，仅追加 §27.3）。未改 TimerRingView 绘制 / TimerAmbientView / colors.xml / values-night / strings.xml / 其他页面 / Windows 端；未加依赖；未 commit / restore / clean。偏差：§3.1 层次把外发光写在 ⑦（最后），实现为最后绘制并以 clipOutPath 裁掉正面胶囊与厚底，只在外圈显示（避免覆盖正面渐变）；深蓝厚底取「deep→deep 叠 ink α90」方案；第 3 层液带取与第 2 层反向（方向 +1/−1/+1）；深蓝主渐变保持既有方向 deep→deep_2；外发光呼吸用 setFlowBoost(>1.05) 判定运行中。验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；改动文件 grep 无 #RRGGBB（仅首行 lucian 注释）无新增 color token；行尾：LiquidButtonDrawable.java / SPEC.md CRLF，TodayFragment.java / fragment_today.xml / PLAN-17.md LF。

- K4 实施记录（小A，2026-12-27）：验收小修。ui/TimerAmbientView.java（CRLF）：底部草坡减淡——后坡 ok α20→14（HILL_BACK_H_DP 112→98、AMP1 14→13、AMP2 5 保持，约 80~116dp）；前坡 teal α32→23（HILL_FRONT_H_DP 64→53、AMP1 9→8、AMP2 4→3，约 42~64dp）；前坡草叶由直竖细棍改二次贝塞尔弯曲小草：6 根保持，高 8/11/7/12/9.5/10.5dp（7~12dp）、基部笔宽 1.2/1.5/1.3/1.6/1.4/1.2dp（1.2~1.6dp）、ok_text α 36/38/34/37/35/36（34~38，去掉 stateDim 调制），叶尖向一侧略弯（GRASS_BEND 交替 ±1：叶尖侧偏 0.34×len、控制点 0.12×len @ 52% 高度），摇摆 ±6°（原 ±5°）、周期 3.1~4.0s 错相保持；新增字段 grassPath 复用（onDraw 不分配）；动画 / 静态终态 / ticker / 其余层不变。ui/TimerRingView.java（LF）：CLOCK_SHADOW_ALPHA 44→34、CLOCK_SHADOW_RADIUS_DP 2.5→2.0dp，y 偏移 2dp 保持，其余不动。docs/SPEC.md（CRLF，仅追加 §27.4）。未改业务层 / 布局 / 其他页面 / colors.xml / values-night / strings.xml / Windows 端；未加依赖；未 commit / restore / clean。偏差：无。验证：cd android && ./gradlew.bat --offline :app:assembleDebug :app:testDebugUnitTest → BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；node tools/contrast-check.js → 36 行配对 / 31 token，0 未达标 / 0 不一致；git diff --numstat docs/SPEC.md 删除列 0；改动文件 grep 无 #RRGGBB / 无新增 color token；行尾：TimerAmbientView.java / SPEC.md CRLF，TimerRingView.java / PLAN-17.md LF。
