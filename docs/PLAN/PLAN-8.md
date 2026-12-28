# PLAN-8 · Liquid Glass 3D UI 改版 + 多账号数据隔离 + 回顾 AI 接口预留

> 状态：进行中（阶段 1 样板页由小A执行；阶段 2 待用户确认样板视觉后铺开）
> 基线：HEAD `fb6df52` + 第三轮（PLAN-7 / SPEC §19）未提交改动
> 用户决定（2026-12-25 问卷）：本地多账号·数据隔离；允许先跳过体验（游客）；AI 仅预留接口；视觉为 Liquid Glass 3D UI（参考图在 `参考界面图/`）

## 1. 背景与目标

- 用户反馈上一轮 UI 过于扁平、配色单调；方向改为 **Liquid Glass + 3D Skeuomorphism + Soft UI + Layered Cards + Spatial UI**（参考图：暖棕渐变头部、奶油白圆角面板、3D 层叠卡片、玻璃圆形按钮、悬浮胶囊底栏、蓝紫重点卡、多彩图标块）。
- 技术结论：扁平不是技术限制，是 SPEC §15 自设（12dp 圆角 / 1px 描边 / 1~2dp elevation / 单一纸色）。原生 Java + XML View + 现有 material 1.10 可实现除「真实背景模糊」外全部效果；玻璃用「半透明底 + 白色细描边 + 顶部高光 + 柔和阴影 + 层叠渐变」表达，API 31+ 可对装饰背景加轻度 RenderEffect 模糊，minSdk 30 降级不模糊。
- 功能侧：底部导航改为 **清单（第 1，默认）→ 计时器（第 2）→ 回顾 → 设置**；账号改为本地多账号注册/登录（数据按账号隔离），可换头像（相册图/预设）；回顾页新增 AI 分析卡并预留接口（本轮不发真实请求）。

## 2. 设计 Token

### 2.1 色板（浅 / 深；Android + Windows + contrast-check 三处同步）

核心 12 token（覆盖第三轮值）：

| token | 浅色 | 深色 | 用途 |
|---|---|---|---|
| tomato | #B5432A | #D08462 | 番茄红：计时进度、品牌标记 |
| tomato_dark | #9C3820 | #C96A4A | 主按钮底 |
| tomato_soft | #1AB5432A | #29D08462 | 主色淡底 |
| on_primary | #FFF8F1 | #1A120E | 主按钮文字 / Material onPrimary |
| paper | #F6F0E8 | #141218 | 页面底（暖米白） |
| card | #FFFFFF | #221D2A | 卡片 / 奶油面板 |
| ink | #221A16 | #F6F1EA | 正文 |
| muted | #6B5F57 | #B7ADB8 | 次要文字 |
| line | #EADFD2 | #3A3343 | 发丝线 / 轨道（装饰） |
| line_strong | #8A7A6B | #9A9184 | 输入框 / 强边界 |
| ok | #2F7D5B | #5DA97A | 成功 |
| warn | #A85B12 | #E0A24A | 警告 |
| danger | #B3261E | #FF6B5E | 错误 |

新增共享 token（Android 名 / Windows 键 `<Pascal>Color`+`<Pascal>Brush`）：

| token | 浅色 | 深色 | 用途 |
|---|---|---|---|
| indigo | #4F46E5 | #A5B4FC | 选中态、图表、AI 强调 |
| indigo_soft | #E7E4FF | #2A2550 | 靛蓝淡底（图标块 / 指示器） |
| amber | #B45309 | #FBBF24 | 琥珀强调 / 图标 / 图表 |
| teal | #0F766E | #5EEAD4 | 青绿强调 / 图标 / 图表 |
| deep | #2E2A5C | #3B3470 | 深蓝紫强调卡渐变起点 |
| deep_2 | #3F3888 | #4A4390 | 深蓝紫强调卡渐变终点 |
| on_deep | #FFF8F1 | #FFF8F1 | 深底 / 暖棕头部上的浅色文字 |
| on_deep_muted | #D6D1F2 | #D6D1F2 | 深底次文字 |
| tile_tomato | #FBE3DA | #3A2620 | 番茄色图标底块 |
| tile_indigo | #E3E0FD | #2A2648 | 靛蓝图标底块 |
| tile_amber | #FCEBCB | #3A2F1C | 琥珀图标底块 |
| tile_teal | #D5F0EA | #183A36 | 青绿图标底块 |
| header_start | #6E3A28 | #3A2433 | 页面头部渐变起点（白字过 4.5） |
| header_end | #95573A | #5A3348 | 页面头部渐变终点（白字过 4.5） |

Android 独有材质 token（不进 contrast-check / Windows；阶段 1 修订按 #001 / #474 配方调整）：glass_fill（浅 #80FFFFFF / 深 #6B1C1A28）、glass_line（#80FFFFFF / #33FFFFFF）、glass_g1（#A8FFFFFF / #33FFFFFF）、glass_g2（#29FFFFFF / #08FFFFFF）、glass_g3（#66FFFFFF / #1AFFFFFF）、glass_hi（#F2FFFFFF / #80FFFFFF）、glass_rim（#A6FFFFFF / #29FFFFFF）、glass_shadow（#33000000 / #66000000）、nav_glass（#E6FFFFFF / #E6221D2A）、glass_glow_warm（#59F59E0B / #4DFBBF24）、glass_glow_cool（#59A78BFA / #4DA5B4FC）、glass_glow_rose（#4DD08462 / #4DD08462）、glass_stroke（保留：浅 #F2FFFFFF / 深 #33FFFFFF）、glass_highlight（保留：浅 #66FFFFFF / 深 #1AFFFFFF）、sheet_strip（#F3EEE8 / #1B1722）。

对比度：既有 18 行配对与阈值不变；新增 16 行（indigo/amber/teal 对 paper/card、on_deep 与 on_deep_muted 对 deep/deep_2、on_deep 对 header_start/header_end、四组图标色对图标底块）。实测：浅/深全部通过（最低 on_deep/header_end 5.39）。

### 2.2 形状 / 间距 / 字阶 / 阴影

- 圆角：主视觉卡 28dp；卡片 24dp；内嵌小卡 20dp；按钮/输入 16dp（主按钮胶囊 28dp）；图标块 14dp；悬浮底栏胶囊 34dp；玻璃圆按钮 50%（圆形）。
- 间距：页面左右 20dp；卡片内 20dp；卡间距 14~16dp；分区上 24dp。
- 字阶（系统 sans，无衬线；移除衬线编辑风）：Display 44sp heavy（页面大标题 / 大数字）；H1 28sp bold；H2 18sp semibold；Section 15sp bold；Body 15sp；Muted 13sp；Caption 12sp；Overline 11sp（字距 0.08）。数字 `tnum`。
- 阴影：卡片 4~6dp；重点卡 / 玻璃圆按钮 8~10dp；悬浮底栏 12dp；配 outlineAmbientShadowColor / outlineSpotShadowColor（API 28+）。
- 渐变：页面背景 `header_start → header_end → paper` 垂直渐变（顶部约 42% 为暖棕，下接过页面底）；深色 `#3A2433 → #5A3348 → #141218`；深蓝紫强调卡 `deep → deep_2`（135°）；主按钮 tomato → tomato_dark。
- 玻璃材质：半透明底 + 1dp 白色低透明描边 + 顶部 1/3 渐变高光 + 柔和阴影；只用于头部圆按钮、悬浮底栏、重点徽章，不做全屏玻璃。

## 3. 公共组件（零新增依赖）

- 背景：`bg_page_gradient.xml`（页面渐变）、`bg_sheet_top.xml`（奶油白顶部圆角面板）、`bg_glass_circle.xml`（玻璃圆按钮）、`bg_glass_capsule.xml`（玻璃胶囊）、`bg_deep_card.xml`（蓝紫渐变卡）、`bg_tile_*.xml`（彩色图标块）、`bg_primary_gradient.xml`（主按钮渐变）。
- `ui/CardStackView.java`：3D 层叠卡堆（前景白卡 + 2~3 张倾斜错位粉彩背景卡；左右拖动跟手、松手惯性回弹/切换；空闲时可切换当前活动，计时中锁定；`CardStackView` 不承载业务，只回调 `onCardSelected(activityId)`）。
- `ui/TimerRingView.java` 升级：粗圆头进度环（tomato→amber 渐变 SweepGradient 可选）+ 无衬线粗体倒计时 + 环内类型/状态标签；保持 `setProgress` 接口、连续插值、无障碍朗读。
- `ui/Motion.java` 扩展：`SPRING` 插值（PathInterpolator 0.34,1.56,0.64,1）、`staggerIn(View...)`、`pressScale(View)`（按压缩小 0.96，松开回弹；不拦截点击）、`enterUp(View, delay)`；全部尊重 ANIMATOR_DURATION_SCALE。
- 悬浮玻璃底栏：`activity_main.xml` 改 FrameLayout + 悬浮胶囊容器（玻璃底 + 12dp 阴影）+ 透明 `BottomNavigationView`（保留 id `nav` 与 `menu_bottom_nav`）+ 会滑动的选中胶囊指示器（`nav_indicator`，选中项切换时翻译+缩放动画）。
- 颜色/主题：`themes.xml` Material 角色切到 indigo / tomato；`styles.xml` 重写 PP.* 样式为圆角卡片、胶囊按钮、玻璃输入、彩色标签等（保留全部既有样式名，避免布局引用断裂）。

## 4. 页面与动效

全局：页面进入——背景渐变淡入、标题上浮、卡片按层级错峰上浮+弹性缩放、主卡轻弹；卡片点击缩小回弹、拖动跟手；切页 180ms 淡入+8dp 上移；底栏指示器滑动；系统关闭动画时一律不播。

- **计时器页（第 2 页，阶段 1 样板）**：暖棕渐变头部（大号“计时”/日期 + 玻璃胶囊显示今日番茄）；中部 3D 层叠卡堆（前景白卡=当前活动：图标块、标题、预估番茄/已完成、虚线分隔、大数字；背景粉彩卡扇形叠放；无承诺时显示引导卡）；下部奶油白圆角面板（拖拽把手、三格小统计、升级版计时环 `ring`、渐变主按钮 `btn_primary`）。保留 id `ring`/`btn_primary`/`tv_date`/`tv_date_overline`/`tv_current_title` 与三态逻辑（开始/暂停/继续/去清单）。
- **清单页（第 1 页，默认）**：渐变头部（标题 + 日期 + 玻璃圆形 `btn_add`）；奶油面板内：深蓝紫“当前活动/今日承诺”重点卡 + 下划线筛选 tabs + 玻璃搜索框 + 彩色图标块分区（活动清单/今日待办/计划外紧急）+ 白色大圆角活动卡（图标块、标题、预估、勾选）+ 底部提交胶囊按钮。保留 `btn_add`、`filter_tabs`、`et_search`、`activity_container`、`btn_commit` 等全部 id 与业务逻辑。
- **回顾页**：头部 + Bento 卡（三格统计 `stat_*`、近 7 日柱状图 `MiniBarChartView`、鼓-缓冲区-绳子 `rope` 深蓝紫卡）、记录表、四步回顾（`btn_tracked` 等 + `stage_indicator`）、新增 AI 分析卡（深蓝紫渐变 + 玻璃徽章“接口已预留” + 按钮 `btn_ai_analyze` + 结果区 `tv_ai_result`）。
- **设置页**：渐变头部 + 账号玻璃卡（头像/昵称/登录态）+ 分组白卡（每行 40dp 彩色图标底块 + 标题 + 说明 + chevron）+ 新增“AI 分析设置（预留）”行。
- **子页 / 弹窗 / 引导 / 空状态**：统一玻璃输入、大圆角白卡、胶囊按钮、彩色图标块；保留全部既有 id 与空状态「图形 + 一句引导 + 一个主行动按钮」。
- **登录/注册页（新）**：渐变背景 + 奶油白大圆角卡 + 登录/注册分段切换 + 用户名/密码/昵称输入 + 主按钮 + “先跳过，以游客体验”文字按钮。游客进入主界面；注册成功自动登录。

## 5. 多账号（本地、数据隔离）

- `account/PasswordHasher.java`：PBKDF2WithHmacSHA256 + 16 字节随机盐（SecureRandom），记录 iterations（建议 120000）/salt/hash（Base64），MessageDigest.isEqual 常量时间比较；不存明文。
- `account/AuthStore.java`：独立 SharedPreferences `pomodoro_promise_auth`；保存账号表（username、scopeId、salt、hash、iterations、createdAt）与当前会话 username（可为空=游客）。纯 Java + Persistence 接口，便于 JVM 单测。提供 register/login/logout/changePassword/currentUser/currentScope/账号列表。
- **数据隔离**：scope = `guest`（未登录，沿用旧默认文件，兼容历史数据）或 `u_<id>`（注册账号）。
  - `LocalStore` 增构造 `LocalStore(Context, String scope)`：guest → 原文件 `pomodoro_promise_local`；注册 → `pomodoro_promise_local_u_<id>`。
  - `Prefs` 增构造 `Prefs(Context, String scope)`：guest → 原文件 `pomodoro_promise`；注册 → `pomodoro_promise_u_<id>`（每账号各自同步地址/令牌/后台响铃）。
  - `ProfileStore` 增构造 `ProfileStore(Context, String scope)`：guest → 原 `pomodoro_promise_account`；注册 → `pomodoro_promise_account_u_<id>`（各自昵称/头像/加入时间）。
  - `LocalEngine(Context, String scope)`、`PomodoroService` 按当前会话 scope 创建引擎；切换/退出登录前停止前台服务并重建 MainActivity/AppController（`recreate()`），旧账号状态保留在其文件。
  - AuthStore 只管凭据与会话；ProfileStore 管当前 scope 的展示档案；Profile 新增 `username`、`avatarFile` 字段（可空，向后兼容），旧字段 DEFAULT_NICKNAME / AVATAR_KEYS / 现有 ProfileStoreTest 断言保留。
- 头像：`account/AvatarStore.java` 把系统选择器返回的图片用 ImageDecoder 居中裁方、缩到 512px、写 JPEG 到 `filesDir/avatars/<scope>_<ts>.jpg`；删除旧文件；文件名白名单校验。显示：有 avatarFile → 圆角/圆形图（RoundedBitmapDrawable）；否则 → 预设色块 + 首字。预设仍保留 tomato/ok/ink 三色键。
- 账号页：游客显示“未登录 · 游客体验” + 去登录/注册；已登录显示头像/昵称/@username/加入天数/累计番茄；可改昵称、换头像（相册/预设）、改密码、退出登录、重置本数据（仅当前账号）、重看引导。设置页账号行同步。
- 登录门槛：未登录不强制跳登录页；MainActivity 直接以 guest scope 进入；账号页/设置页提供登录/注册入口；首次启动仍保留原引导（游客可跳过）。

## 6. 回顾 AI 接口（仅预留）

- `ai/AiAdvisor.java`：接口 `String id(); boolean available(); AiAdvice analyze(AiDigest digest);`。
- `ai/AiDigest.java`：从 AppState / records / todayRecord / stats 构建只读摘要（近 14 天记录行：日期/番茄/预估误差/重估次数/回顾阶段；今日番茄、作废、当前/已完成活动数、中断次数与计划外数；三项均值 + 鼓-缓冲区状态；不含密码、头像、同步令牌）；`toJsonText()` 纯 Java。
- `ai/AiAdvice.java`：结果模型（available、title、body、provider）。
- `ai/StubAiAdvisor.java`：available()=false，返回“AI 接口已预留，尚未接入模型服务”；本阶段不发起任何网络请求、不存 API Key。
- 回顾页 AI 卡：深蓝紫渐变卡 + 徽章“预留接口” + 摘要说明 + 按钮 `btn_ai_analyze`，点击后调用 `StubAiAdvisor` 并在 `tv_ai_result` 展示占位提示；设置页新增“AI 分析（预留）”说明行。
- 单元测试：`ai/AiDigestTest` 验证摘要字段与不包含敏感字段。

## 7. 规范 / 校验 / 文档

- `docs/SPEC.md` 末尾追加 §20（只追加，删除列恒为 0）：20.1 设计语言与 token；20.2 组件与动效；20.3 对 §15 的偏离（圆角/阴影/描边/动效时长/多色调色板/头部渐变/胶囊底栏）；20.4 Lucian UX/UI 组件移植（已写：#053 / #001 / #474 / #039 / #041）；后续阶段：20.5 页面顺序与默认页（清单第一、计时器第二）；20.6 本地多账号与数据隔离（替代 §14.14 的“不做登录”）；20.7 AI 接口预留；20.8 未改动的底线（对比度/无障碍/48dp/移除动画/forceDarkAllowed/引擎与同步语义/零新增依赖）。
- `tools/contrast-check.js`：原 12 token 与 18 行配对原样保留；新增 14 token 对齐与 16 行配对。目标 0 未达标 / 0 不一致。
- Windows `Colors.xaml` / `Colors.Dark.xaml`：12 核心值更新 + 14 新 token 的 Color/Brush 同值；不改 Windows UI。
- `README.md` 色板/功能表同步；`docs/PLAN/PLAN-8.md` 本文件；`docs/USER-MANUAL.md` 如有冲突后续同步（阶段 4）。
- 验证：`assembleDebug` + `testDebugUnitTest`；对比度脚本；`git diff --numstat docs/SPEC.md` 删除列为 0；theme-shots 依赖 id（`nav_today/nav_list/nav_review/nav_settings/ring/btn_add/btn_tracked/row_account/et_server`）保留；真机/模拟器浅深截图目检。

## 8. 阶段与所有权

- **阶段 1（小A，本次）**：PLAN-8、SPEC §20.1~20.4、色板（Android/Windows/contrast-check）、dimens/styles/themes、基础 drawable、Motion/PressScale/CardStackView/TimerRingView、活动主壳（悬浮玻璃底栏+指示器，暂不改菜单顺序/默认页）、计时页样板（fragment_today + TodayFragment + strings）。验收：构建 + 单测 + 对比度 + SPEC 删除列 0 + 模拟器/真机浅深截图。
- **阶段 2（用户确认样板后，小A）**：菜单顺序与默认页（清单第一、nav_today 更名“计时器”）、清单/回顾/设置/子页/弹窗/引导/空状态全部换新、MiniBarChartView、theme-shots.js 适配（如需）；SPEC §20.5。
- **阶段 3（小A）**：本地多账号与数据隔离（PasswordHasher/AuthStore/AvatarStore/scope 存储/登录注册页/账号页/设置页/测试）；SPEC §20.6。
- **阶段 4（小A）**：AI 预留接口 + 回顾 AI 卡 + 设置行 + 测试；SPEC §20.7~20.8；README/USER-MANUAL；最终构建/截图验收。

## 9. 明确不做

- 不引入 Kotlin / Compose / 新第三方依赖 / 新字体；不新增位图资源（只增 vector 与 drawable）。
- 不改规则引擎 R1~R15 语义、同步协议、golden 夹具。
- 本轮不实现真实 LLM 网络调用、不存 API Key（AI 仅预留接口）。
- 不做云端账号/多设备账号漫游；本地账号仅本机凭据。
- 不修改 Windows 端 UI（只同步共享色值）。


## 10. Lucian UX/UI 组件移植清单（用户要求：公共组件从库里找）

所有元素已用技能 CLI 取回，原文缓存于 `tmp/lucian/round4/lucian-<ID>.html`；移植规则：
- 保留元素首行版权注释：`Lucian UX/UI Prompt #ID Title · MIT License · https://lucianlabs.dev/uxui-prompt/#ID`（Java 放文件首行；XML 放声明后的首行注释）。
- 结构、形状、动效数值（时长/曲线/延迟/位移比例）按元素原文移植，只替换框架（CSS→Android 属性动画/Canvas/XML drawable）、数据与颜色 token；颜色一律映射到 §2.1 色板（不直接写死原文色值）。

| 元素 | 用途（本项目） | 落点 |
|---|---|---|
| #053 Swipeable card stack | 计时页 3D 层叠卡堆：后卡 translateY 14dp×d、scale 1−0.05×d；拖动跟手 x/y×0.4、rotate x×0.07°；甩出 translate ±420dp、−40dp、rotate ±28°、550ms cubic-bezier(.3,.6,.4,1)；回弹 spring cubic-bezier(.34,1.56,.64,1) 500ms；左右「上一项/下一项」提示随拖动渐显 | `ui/CardStackView.java`（替换阶段 1 手写几何/动效） |
| #001 Liquid glass button | 玻璃材质配方：150° 三段渐变 + 顶部高光带 + 内描边 + 外投影；按下 squash scale(1.03,.92) 回弹 spring 550ms；扫光 sheen 1.1s | `bg_glass_circle.xml`、`bg_glass_capsule.xml`、`bg_glass_button.xml`、`Motion.pressSquash(View)` |
| #474 Glass music player | 磨砂玻璃卡配方（半透明底、1px 玻璃线、顶部 1px 高光、大柔和外阴影、背后暖/冷径向光晕）+ 46dp 圆形墨色按钮按压 0.9/1.06 + 拖拽条加粗 | `bg_glass_card.xml`（AI 卡/账号卡）、`bg_stack_glow.xml`（卡堆背后光晕）、玻璃圆按钮 |
| #039 Sliding pill tabs | 底栏选中胶囊：宽度=选中项宽、位置=选中项 offsetLeft，transform/width 500ms spring 滑动；后续清单筛选 tabs 同款 | `MainActivity.java` + `nav_indicator`；阶段 2 清单筛选 `TabsIndicatorView` |
| #041 Notched bottom tab bar | 底栏指示器弹簧物理（每帧 a=(target−x)×0.16−v×0.42，静止阈值 0.3px），选中图标上浮/标签渐显节奏 | `MainActivity.java` 指示器运动 |
| #048 Swipe-linked underline tabs | 清单筛选下划线随滑动拉伸（阶段 2 可选增强） | 阶段 2 `TabsIndicatorView` |
| #095 Bar chart that changes shape | 回顾页“近 7 日番茄”柱状图（阶段 2）：柱宽/高度在数据切换时连续过渡、平均线、轴标签 | 阶段 2 `ui/MiniBarChartView.java` |
| #099 Activity rings that lap | 回顾/清单进度环（阶段 2 可选：鼓-缓冲区或预估完成度） | 阶段 2 |
| #403 Email sign-in form | 登录表单：浮动标签、聚焦外圈 accent-soft、错误红线下扫 + shake 450ms、眼睛开合、按钮收缩成圆形成功 | 阶段 3 登录/注册页 |
| #062 Sign-in card feedback | 登录卡片：按钮 busy 旋转→成功对勾、错误卡片 shake 500ms、欢迎切换 | 阶段 3 登录/注册页 |
| #069 Avatar crop editor | 换头像：圆形裁切预览、拖动/缩放 | 阶段 3 头像选择/裁切 |
| #224 AI answer with traceable sources | 回顾 AI 卡：分句/结论徽章式的建议排版（阶段 4，本轮为占位态） | 阶段 4 回顾 AI 卡 |
| #235 AI TL;DR that folds long text | 回顾 AI 卡：摘要扫光/折叠轮廓（阶段 4 可选） | 阶段 4 |
| #452 AI prompt box | 后续真实接入 AI 时的追问输入框（本轮不启用） | 预留 |
| #466 Focus mode / #007 Play–pause morph / #416 Tabs / #426 Stats / #014 To-do checklist | 第三轮已移植：计时环 / 播放暂停变形 / 下划线 tabs / 数字滚动 / 勾选删除线（保留版权注释） | 已有文件 |

阶段 1 修订要求：CardStackView 改为 #053 的堆叠几何与拖动/甩出/回弹数值；玻璃背景按 #001/#474 配方重写；底栏指示器按 #039/#041 的 500ms spring/弹簧物理滑动；主按钮按下用 #001 的 squash(1.03,.92)；卡堆后加 #474 风格的暖冷径向光晕；并在对应文件首行保留版权注释。
