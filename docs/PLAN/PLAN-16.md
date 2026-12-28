# PLAN-16 计时页再升级：超大圆环叙事动效 + 液态玻璃流动按钮

日期：2026-12-27（下半场）
用户要求：
1. 不要显示任务名称，只显示时间（防止长名字超宽）；
2. 圆环差一点感觉，继续增加特效动画，包括时间显示也要优化：例如时间变少时圆环有什么变化；可以增加动物、植物或其他元素；
3. 圆环太小，再大一点；
4. 下面按钮太素，要有设计感和趣味：液态玻璃、流动变化。

## 0. 边界
- 不改 engine/local/sync/account/model/service/net 语义与接口；不加 Gradle 依赖；不 commit / restore / clean；不改 Windows 端；不改清单页/任务详情页。
- Tomato Focus 单色板；不新增 color token（不改 colors.xml / values-night）；透明度用 Paint.setAlpha / Color.argb(alpha, existing) 派生；禁止硬编码 #RRGGBB；新增 vector 只用既有 token。
- 行尾：保持各文件实际既有行尾（fragment_today.xml / TodayFragment.java / TimerRingView.java / PLAN-16.md 为 LF；strings.xml / SPEC.md 为 CRLF；新增文件 CRLF）。
- SPEC.md 只追加（§26 起），删除列 0；PLAN-16 记录。
- 动画尊重 Motion.animationsEnabled()，关闭时静态终态；detach/不可见停 ticker/取消动画器；缓存 Paint/Shader/Path/Bitmap；onDraw 不分配对象。
- theme-shots 依赖：计时页 ring、btn_primary 保留可见。

## 1. 圆环与时间（J1：fragment_today.xml / TimerRingView / TodayFragment）
### 1.1 去掉任务名
- 环内不再绘制任务名（包括「还没有选择任务」文案）；无当前任务时按钮仍显示「去清单选任务」、状态小字可用「待开始」或「未选任务」（选一个不新增太多文案：状态保持待开始即可，或新增 timer_ring_status_no_task「先选一个任务」——二选一由小A取简）。
- 删除环内标题相关绘制/字段与标题切换动画；无障碍 contentDescription 仍含类型+状态+剩余时间（不含任务名）。
### 1.2 环更大
- 圆环视图放大到约 344~352dp（或按屏宽自适应：宽度 = min(屏宽 - 24dp, 352dp)，高度同宽；layout 默认 348dp，代码在窄屏自动缩放）；HALO_PAD 可略缩（12~14dp）让环实际直径约 310~320dp；主按钮宽约 256dp 高约 64dp，间距约 28~32dp；整页仍垂直居中。
- 环内玻璃盘相应放大；空间重新排版：类型小字（专注/短休息/长休息/事务番茄钟）→ 超大倒计时 → 状态小字（待开始/专注中/已暂停/休息中）→ 底部番茄苗成长插画（见 §1.4）。
### 1.3 时间显示优化
- 倒计时用 Nunito ExtraBold 约 76~82sp（tnum，不跳字），ink（休息 ok_text 可选）。
- 每秒变化时给数字轻微脉动（alpha/scale 1.0→1.018→1.0，约 120~160ms，柔和；不要每秒大幅动画干扰）；禁用动画时静态。
- 最后 60 秒：数字颜色转 tomato_text / tomato_dark 且末端光晕略强；最后 10 秒：数字心跳缩放（每 1s 一次 1.0→1.06→1.0）+ 环末端光晕/内盘边缘泛红呼吸加速，形成“倒计时紧迫感”；这些状态在恢复/重新开始时复原。
- 每秒刷新由现有 controller 通知驱动（不改业务），TimerRingView 内部可在 setProgress 时比较 remaining 变化触发脉冲。
### 1.4 时间变少的叙事动效（新增动植物/成长元素）
- 环内底部「番茄苗成长」插画（Canvas 自绘或复用 deco_sprout/deco_tomato_garden 静态素材+自绘叠加；建议在 TimerRingView 内用 Path/Paint 自绘，约 56~64dp 宽，位于状态小字下方、玻璃盘内底部）：
  * 阶段按已用时间比例 elapsed = 1 - remaining/total（空闲按 0）：
    - 0~25%：土里冒出的嫩芽（两片小叶）
    - 25~50%：长高的小苗（茎+叶）
    - 50~75%：开花/青果（小番茄青绿果，teal/ok）
    - 75~100%：成熟红番茄果（tomato 实心+高光+叶子）＋小星光
  * 阶段切换有 260~320ms 弹跳/成长过渡；接近完成（>90%）成熟番茄轻微摇摆/星光闪烁；暂停时静止；空闲静态嫩芽；关闭动画静态。
  * 颜色全部用既有 token（ok/ok_text/teal/tomato/tomato_dark/tomato_text/line_strong/ink 等）。
- 环外环绕「小蝴蝶」（自绘简笔蝴蝶或复用 deco_float_butterfly，约 18~22dp，沿环外缘缓慢绕行，周期约 16~20s；运行时明显、扇翅轻动并有 2~3 个淡色尾随光点；暂停/空闲停在环侧轻摆或淡出）。飞舞时不遮挡、不拦截触摸。
- 环外再点缀 1~2 个极低 α 漂浮小叶子/小云（复用 deco_float_leaf / deco_float_cloud 或在 View 内自绘；缓慢漂浮摇摆；关闭动画静态）。
- 进度弧：已流逝段在轨道上留一条极细的“已走过”轨迹（低 α line_strong 或 tomato_soft 细线/短虚线），剩余段保持渐变弧；时间越少剩余弧越短、末端光晕越显眼；保留刻度渐亮与微光粒子。
### 1.5 交互保留
- 点击圆环 = 主操作（开始/暂停→打断窗口/继续/去清单）；按压缩放回弹；按住/拖动环面拖尾高光 400ms 淡出；纯视觉不改业务。

## 2. 液态玻璃流动按钮（J2：新 ui/LiquidButtonDrawable.java + TodayFragment + fragment_today.xml）
- btn_primary（MaterialButton，id 不变）换成新自绘液态玻璃胶囊背景（约 256~264dp × 62~66dp，圆角 32dp），实现为可动画 Drawable（Animatable/setVisible 控制 ticker，尊重动画开关，detach/onStop 停）：
  * 玻璃底：主色渐变（空闲/暂停中=继续态：tomato→tomato_dark；运行中暂停态：deep→deep_2；无任务去清单态：可用深/主色或中性 glass，保持可读）；
  * 内部流动：2 层低 α 乳白/亮色正弦波在按钮内缓慢横向流动（或液态高光斑缓慢游移），周期 4~6s；顶部玻璃高光弧 + 1dp 内描边（on_primary/glass_hi 低 α）+ 底部柔和落影/外发光（tomato 或 indigo 低 α 光晕）；
  * 周期斜向扫光（每 6~8s 一次，500~600ms）；状态切换瞬间触发一次液面涌动/波纹脉冲（约 450ms）；按下时有液态涟漪/压缩回弹（沿用 Motion.pressSquash + 可选波纹）；
  * 文字 on_primary 白色粗体 18~19sp + PlayPauseDrawable #007 图标（on_primary 白；去清单态按底色选可读对比），带细小投影保证可读；保留 btn_primary 文本四态与变形动画。
- 运行中按钮（暂停任务）为 deep→deep_2 液态玻璃，与番茄环形成对比；切回空闲/继续恢复番茄液态玻璃。
- 不新增/不改既有 color token；如用颜色一律既有 token + alpha。

## 3. 实施与验收
- J1（小A）：§1 + SPEC §26.1 + PLAN-16 记录；构建 + 68 单测 + 对比度 + SPEC 0 删除。
- J2（小A）：§2 + SPEC §26.2 + PLAN-16 记录；构建 + 单测 + 对比度 + SPEC 0 删除。
- K（主线）：模拟器实拍（空闲/运行中/最后阶段可注入短时长?/暂停/无任务/清单联动/打断窗口）+ 小修收口。

- J1 实施记录（小A，2026-12-27）：fragment_today.xml（ring_wrap 348dp×348dp，btn_primary 保持 244×58dp、marginTop 30dp，注释更新）；TimerRingView.java（HALO_PAD 18→14；去掉任务名及 setTaskTitle / 标题绘制与切换动画；环内排版 类型 -86dp / 倒计时 78sp -22dp / 状态 +36dp / 番茄苗基线 +116dp；每秒 140ms 轻脉冲、最后 60s tomato_text 变色 + 末端光晕增强、最后 10s 心跳 1.0→1.06 + 盘缘泛红 0.8s 呼吸；番茄苗 4 阶段 300ms 弹性生长、>90% 摇摆星光；环外蝴蝶 19dp 18s 绕行 + 尾随光点、暂停/空闲停驻轻摆；叶云低 α 漂浮；已流逝轨迹 1.5dp line_strong；ticker 在页面可见且允许动画时维持，强度由 energy 区分）；TodayFragment.java（窄屏 min(屏宽−24dp,348dp) 下限 220dp 缩放；删除 currentEntry / setTaskTitle 调用）；docs/SPEC.md（仅追加 §26.1）。未改 strings.xml / colors.xml / 按钮样式 / 业务层；未加依赖；无硬编码色值。验证：:app:assembleDebug :app:testDebugUnitTest BUILD SUCCESSFUL（68 tests / 0 failures）；contrast-check 36 行配对 / 31 token 0 未达标 / 0 不一致；SPEC 删除列 0；行尾：fragment_today.xml / TodayFragment.java / TimerRingView.java / PLAN-16.md LF，strings.xml / SPEC.md CRLF。

- J2 实施记录（小A，2026-12-27）：新增 ui/LiquidButtonDrawable.java（CRLF，implements Animatable；260×66dp 视图内 4/2/4dp 内缩胶囊、圆角 30~32dp；番茄 tomato→tomato_dark / 深蓝 deep→deep_2 / 中性 glass_fill→card 三套玻璃底；顶部弧面高光 + 底部内阴影 + 1.25dp 内描边 + 4 层外发光；2 层乳白正弦液带 4.8s/5.8s 反向错相 + 2 枚柔光斑 8.6s/9.6s；每 6.8s 一次 0.56s 斜向扫光，首轮延迟 2.4s；pulse/burst 450ms 涌动 + 波纹；setFlowBoost(1.3) 运行中略快；Motion.animationsEnabled 关闭时静态终态；setVisible/start/stop 控制 ticker，onDraw 不分配对象，颜色全取 token + alpha）；fragment_today.xml（LF：btn_primary 改为 260×66dp LinearLayout 容器，marginTop 30dp，clickable/focusable + contentDescription；内含 ImageView btn_primary_icon 24dp 与 TextView btn_primary_label 18sp MiSans bold on_primary + scrim 轻阴影）；TodayFragment.java（LF：LiquidButtonDrawable 作 btnPrimary 背景；空闲/暂停中/去清单 = STYLE_TOMATO 白字白图标，运行中 = STYLE_DEEP 白字白图标；PlayPauseDrawable 改设 btnPrimaryIcon；状态切换 burst/pulse + setFlowBoost；移除周期 Motion.sheen / sheenLoop，保留入场 enterStagger(90ms) + 240ms 一次 sheen(30dp, 110, 4/2/4/4dp)；onStart setVisible(true)+start()，onStop / onDestroyView setVisible(false)+stop()；applyPrimaryText 同步 label 与 contentDescription + 200ms 淡入）；移除 PP.Button.Focus 使用（styles.xml 定义保留）；docs/SPEC.md（仅追加 §26.2）。未改 TimerRingView / 圆环布局与文字 / strings.xml / colors.xml / values-night / 清单页 / 任务详情页 / 业务层；未加依赖；未新增 color token；无硬编码色值。验证：:app:assembleDebug :app:testDebugUnitTest BUILD SUCCESSFUL（68 tests / 0 failures / 0 errors）；contrast-check 36 行配对 / 31 token 0 未达标 / 0 不一致；SPEC 删除列 0；行尾：LiquidButtonDrawable.java CRLF，fragment_today.xml / TodayFragment.java / PLAN-16.md LF，SPEC.md CRLF。

