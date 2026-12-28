# PLAN-7 — Android 视觉方向重做（照抄 Sebastian Fritze 编辑风）

> 状态：**进行中**（2026-12-25 开始）
> 起点 commit：`fb6df52`（第二轮工作区已整体回滚，见「背景」）
> 范围：Android 视觉 + 色板三处同步（Android / Windows / contrast-check.js / SPEC 追加） + 首页精简；规则引擎、同步协议、账号数据、fixtures 零改动。
> 上游规范：`docs/SPEC.md` §15（视觉与无障碍）；本 PLAN 的色板变更是用户 2026-12-25 批准的偏离，按「SPEC 只可追加」在 §19 登记。

## 0. 用户决定（2026-12-25）

1. 前两轮未提交改动**全部回滚到 HEAD**（已执行；含 Windows 主题、contrast-check.js、新增控件/资源、images/）。
2. **允许换 Android 色板**，三处同步：Android `values/colors.xml` + `values-night/colors.xml`、Windows `Theme/Colors*.xaml`、`tools/contrast-check.js`；并在 SPEC 末尾追加偏离登记；README 色板表同步。
3. 视觉参考：awwwards minimal 获奖站 **Sebastian Fritze**（https://sebastianfritze.com/ ，https://www.awwwards.com/sites/sebastian-fritze ）。
   实测值：背景 `#F4EFE6`、墨字 `#1F1C18`、次要字 `#6B6358`、细线 `#D8CFBF`；标题 = 细衬线大写字（Meshed Display 300，-0.01em），正文 = Instrument Sans。
4. **首页只留：日期 + 计时环 + 主按钮**。删除：问候语（tv_greeting）、头像（tv_avatar）、三格统计卡、当前活动卡、今日待办、计划外紧急。原今日页的其余功能**移到清单页**（保证 R15 移动端可完成全部操作）。
5. 组件与动效使用 **lucian-uxui**：`#466 Focus mode`、`#007 Play–pause morph`、`#416 Tabs`、`#426 Stats`、`#014 To-do checklist`（保留每个组件首行注释）。
6. 本轮效果图只截 **2~4 张**（浅色首页 + 有数据清单 + 回顾 + 深色首页）。

## 1. 新色板（token 名称不变，取值替换）

| token | 浅色 | 深色 | 用途 |
|---|---|---|---|
| tomato | `#B5432A` | `#D08462` | 进度环 / 选中标记（非文字） |
| tomato_dark | `#9C3820` | `#C96A4A` | 浅色主按钮底（深色主按钮用 tomato） |
| tomato_soft | `#1AB5432A` | `#29D08462` | 选中态淡底 |
| on_primary | `#F7F2E8` | `#1A120E` | 主按钮文字 |
| paper | `#F4EFE6` | `#16130F` | 页面底（取自参考站） |
| card | `#FBF7EF` | `#201C17` | 卡片/浮层底 |
| ink | `#1F1C18` | `#F4EFE6` | 正文 |
| muted | `#6B6358` | `#A79F92` | 次要文字 |
| line | `#D8CFBF` | `#38322A` | 细线 / 装饰边 |
| line_strong | `#8A8175` | `#9A9184` | 输入框边框 |
| ok | `#3F7D58` | `#5DA97A` | 成功标记（非文字） |
| warn | `#B26A1F` | `#E0A24A` | 警告标记（非文字） |
| danger | `#C0392B` | `#FF6B5E` | 危险/错误文字 |

- Android 新增：`tomato_light` 不新增；`ic_launcher_background` 保持 `#E4572E` 不改。
- Windows：12 个主 token + 对应 Brush 同步；`SubtleColor` 浅 `#EDE6DA` / 深 `#26221C`；`CapsuleColor/CapsuleLineColor` 浅 `#EDE6DA/#D8CFBF`、深 `#26221C/#3A342C`（只换色，不动结构）。
- contrast-check.js：保留 12 token 对齐检查与全部 18 行配对，只改标签/注释文案；**不删任何既有配对**。

## 2. 视觉语言（照抄要点，落成 Android 样式）

- 页面 = 暖米白纸面；分区块用 1dp `line` 发丝线 + 留白，不用渐变、不用大圆角胶囊、不用彩色大卡片。
- 标题：`serif` 字体，大字号（首页日期数字 30~40sp），英文大写；中文标题 serif 回退时保持 normal weight。
- 小号说明/标签：11sp、`letterSpacing 0.12`、`muted`、全大写英文（中文加字距）。
- 正文 15~16sp `ink`；次要 13sp `muted`；数字 `tnum`。
- 卡片保留 12dp 圆角 + 1dp line 描边（§15.2 不变）；主按钮 12dp 圆角（不做药丸）。
- 主色（砖红 tomato/tomato_dark）只出现在：进度环、选中指示、主按钮。
- 动效沿用 §15.5 数值（150ms / 8dp / stagger 20ms / 切页 120ms 淡入），尊重系统移除动画；lucian 组件内部交互动效按其代码保留。
- 深浅色跟随系统（`values-night`）、`forceDarkAllowed=false`。
- 触控目标 ≥48dp；自绘控件/图标 `contentDescription` 补全。

## 3. 页面结构

### 首页 Today（fragment_today.xml + TodayFragment.java）
- 只保留四样：顶部日期（小号大写 + 大号 serif 日期）、中部 `TimerRingView`（id 保持 `ring`，倒计时 serif 大数字 + 状态/当前活动一行）、底部主按钮（id `btn_primary`，开始/暂停/继续，lucian #007 变形）。
- 无当前活动时主按钮文案「去清单选活动」→ 切到清单 Tab；计时中/有活动时开始专注。
- 移除：`tv_greeting`、`tv_avatar`、`notice_banner`（提示改由 Toast/清单页展示）、三格统计、当前活动卡、今日待办、计划外紧急（整体迁往清单页）。
- 不再有今日页空状态（SPEC §15.4 偏离见 §19 登记）。

### 清单页 List（fragment_list.xml + ListFragment.java）
- 保留原清单功能：标题、`btn_add`、搜索、`PillTabs`→ 改为 lucian `#416 Tabs`（全部/未完成/已完成/计划外）、筛选列表、底部 `btn_commit`（提交今日承诺）。
- 新增（从今日页迁移，id 保持原 id 便于逻辑复用）：当前活动操作区（`current_title`、`current_marks`、`current_slots`、`reestimate_row/btn_reestimate`、`btn_finish`、`btn_undo_finish`、`btn_internal`、`btn_external`、`btn_stop`、`btn_transaction`）；今日待办 `todo_container`（`item_today_entry` + `btn_pick`）；计划外紧急 `urgent_container`。
- 逻辑从 TodayFragment 迁移，调用相同的 AppController 方法，不改领域语义。

### 回顾 / 设置 / 引导 / 弹窗
- 仅换皮：细线、米白、衬线数字、无药丸/无渐变；保留全部 id 与交互逻辑（`btn_tracked`、`row_account`、`et_server`、tab id `nav_today/nav_list/nav_review/nav_settings` 必须保留，theme-shots.js 才能跑）。
- 回顾页统计三格改 lucian `#426 Stats` 的数字滚动/发丝线；清单行用 `#014 To-do checklist` 的勾选动效。
- 底部导航仍用 `BottomNavigationView` + `menu_bottom_nav.xml`（4 Tab 顺序不变），只改样式（米白底、顶部细线、选中墨色+番茄点）。

## 4. 文件与所有权

- 设计系统层：`res/values/colors.xml`、`values-night/colors.xml`、`windows/.../Colors*.xaml`、`tools/contrast-check.js`、`docs/SPEC.md` 末尾 §19、`README.md` 色板表。
- UI 层：`res/values/styles.xml`、`themes.xml`、`dimens.xml`、`layout/*`、`drawable/*`、`color/*`、`ui/*.java`、`MainActivity.java`。
- 测试/验证：`gradlew testDebugUnitTest`、`gradlew assembleDebug`、`node tools/contrast-check.js`、模拟器 2~4 张截图。

## 5. 明确不做

- 不改 `engine/*`、`local/*`、`sync/*`、`account/*`、`fixtures/*` 语义；不新增依赖；不引入图片资源；不做 Compose/Kotlin。
- 不删既有验证脚本依赖的 id；不改 theme-shots.js 的探测逻辑（保持可跑）。
- 不动 SPEC §0~§18 原文（只在末尾追加 §19）。
