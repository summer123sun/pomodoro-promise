# PLAN-6 — 安卓端 UI 精简优化 + 本地账号 + 易上手改造（仅 Android）

> 状态：**已完成**（2026-12-23；仅 Android 已实施，验证见 README / USER-MANUAL 与提交历史）
> 范围：**只改安卓端**（`android/`）；Windows 端、`fixtures/golden/`、对等同步协议与账本、规则引擎语义均不动。
> 用户已确认：「账号」= **本地账号**（设备本地，离线可用，不进入状态文件与同步账本）；本次先出规划文档，确认后再按阶段实施。
> 上游规范：`docs/SPEC.md` §15（视觉与无障碍）、§18（双端本地优先与对称局域网同步）；SPEC 只可追加，§0~§18 既有内容不改。
> 起点 commit：`e603d09`（双端架构收口后的 main）

---

## 0. 需求复述与目标

用户目标（仅安卓端）：

| # | 目标 | 说明 |
|---|---|---|
| G1 | **UI 干净整洁简约** | 去掉按钮堆叠、行内胶囊按钮、长段说明；统一间距/层级/组件样式；每屏一个明确主行动 |
| G2 | **功能完善** | 清单搜索/筛选、安卓端本地数据导出/导入、统一反馈提示、删除确认、空状态行动按钮等 |
| G3 | **加一个账号** | **本地账号**：昵称 / 头像 / 加入天数 / 累计统计 / 编辑 / 重置本地数据；离线可用，不进同步账本 |
| G4 | **让用户易上手** | 首次启动欢迎引导 + 3 步说明 + 空状态引导 + 文案短句化 + 关键路径一键直达 |

成功标准：新用户首次打开 30 秒内知道「写清单 → 提交今日承诺 → 开始专注」三步；四个 Tab 无横向滚动、无冗余胶囊按钮、无旧「服务端/rev/待推送」字样；现有 52 个 JVM 单测与对等同步行为不变。

---

## 1. 现状与问题（含证据）

| 区域 | 现状问题 | 证据 |
|---|---|---|
| 今日页 | 顶部残留旧同步文案；计时操作 5 个按钮塞在 `HorizontalScrollView`；当前活动卡内再放完成/撤销/内部中断/外部中断两行按钮；重估行常驻占用 | `fragment_today.xml:22`（`已同步 rev=0 ｜ 待推送 0 条`）；`fragment_today.xml:57-108`；`TodayFragment` 引用 19 个控件 id |
| 清单页 | 顶部 2 行长说明；每行「编辑 / 删除」两个描边胶囊按钮；无搜索/筛选；提交按钮常驻无计数 | `fragment_list.xml:21-25`；`item_activity.xml:36-58`；`ListFragment` |
| 设置页 | 同步说明/地址/令牌/立即同步、计时设置、后台响铃、关于混排成长表单，长说明多段 | `fragment_settings.xml:15-181`；`SettingsFragment` 仅 `et_server`/`et_token` 等 16 个 id |
| 回顾页 | 记录表/统计/鼓−缓冲区−绳子/四步回顾分区较平，四步按钮不是步骤条 | `fragment_review.xml`；`ReviewFragment` |
| 全局 | 所有文案硬编码在 Java/XAML 字符串里；无账号；无首次引导；`MainActivity.onCreate` 直接进今日页并请求通知权限 | `strings.xml` 只有 `app_name`；`MainActivity.java:51-60`；`Prefs.java` 无首次运行标记 |
| 旧架构残留 | `Prefs.java` 注释仍写「Web 端 localStorage['pp_token']」；`NoticeHolder` 仍保留旧冲突提示前缀 | `Prefs.java:6-9`；`NoticeHolder.java:31-47` |

---

## 2. 设计原则与硬约束

1. **色彩 token 冻结**：不改 `android/app/src/main/res/values/colors.xml` 与 `values-night/colors.xml` 的取值——`tools/contrast-check.js` 校验 Android 与 Windows 两端逐项一致，改值会破坏两端契约；`node tools/contrast-check.js` 必须保持 0 未达标 / 0 不一致。
2. **零新增第三方依赖**：继续使用 Material3 + appcompat + 现有自绘控件（`SlotsView`、`TimerRingView`、`EmptyStateView`、`Motion`）。
3. **规则/同步零改动**：`engine/*`、`local/*` 的业务语义、`sync/*`、对等协议与账本不动；本地账号是纯展示与设备本地数据，**不写入 `state_json`、`peer_ledger`，不参与 `SyncEntities` 与 `SyncMerger`**，否则会破坏 Windows 兼容与 golden 夹具。
4. **只改 Android**：不改 `windows/`、`fixtures/golden/`、`docs/SPEC.md` §0~§18、历史快照；如确需规范补记，只在 SPEC 末尾追加。
5. **保持脚本兼容**：`android/tools/verify/theme-shots.js` 依赖控件 id：`nav_today`、`ring`、`nav_list`、`btn_add`、`nav_review`、`btn_tracked`、`nav_settings`、`et_server`；本轮改版**保留这些 id**（同步子页的地址输入仍用 `et_server`），脚本即无需改；若必须调整，同提交内更新该脚本并在验证记录中说明。
6. **视觉基线**：先截当前四页浅/深色基线图（模拟器或真机 + `theme-shots.js`），改造后同条件复拍对比；不凭旧截图判断。
7. **文案**：新增/修改文案进入 `res/values/strings.xml`；旧页面逐步迁移常用字符串；文案短句化（说明性长句改一句话 + 需要时弹层解释）。
8. **无障碍与触控**：触控目标 ≥ 48dp、图标/自绘控件补 `contentDescription`、正文对比度沿用冻结 token、尊重系统「移除动画」。

---

## 3. 文件清单

### 3.1 新增（Android）

| # | 路径 | 作用 |
|---|---|---|
| A1 | `android/app/src/main/java/com/xy/promisepromise/account/Profile.java` | 本地账号模型：`nickname`、`avatarKey`、`createdAt`、`onboarded`（首启引导是否完成） |
| A2 | `android/app/src/main/java/com/xy/promisepromise/account/ProfileStore.java` | 独立 `SharedPreferences`（文件 `pomodoro_promise_account`）读写与校验；与 `Prefs`、`LocalStore` 完全隔离 |
| A3 | `android/app/src/main/java/com/xy/promisepromise/ui/OnboardingActivity.java`（或全屏 Fragment/Dialog） | 首次启动欢迎页：3 步简介 + 昵称/头像色选择 + 「开始使用」/「跳过」 |
| A4 | `android/app/src/main/java/com/xy/promisepromise/ui/AccountFragment.java` | 设置 → 账号页：头像/昵称/加入天数/累计番茄/编辑昵称/重置本地数据 |
| A5 | `android/app/src/main/res/layout/activity_onboarding.xml` | 引导页布局（单页步骤、简洁图形） |
| A6 | `android/app/src/main/res/layout/fragment_account.xml` | 账号页布局 |
| A7 | `android/app/src/main/res/layout/dialog_edit_nickname.xml` | 编辑昵称/头像色弹窗 |
| A8 | `android/app/src/main/res/layout/fragment_sync_settings.xml` | 设置 → 局域网同步子页（保留 `et_server`/`et_token`/`btn_sync_now` 等 id） |
| A9 | `android/app/src/main/java/com/xy/promisepromise/ui/SyncSettingsFragment.java` | 同步子页逻辑（从 `SettingsFragment` 拆出） |
| A10 | `android/app/src/main/java/com/xy/promisepromise/util/BackupFiles.java` | 本地数据导出/导入的 JSON 文件读写（SAF `ACTION_CREATE_DOCUMENT` / `ACTION_OPEN_DOCUMENT`） |
| A11 | 测试：`android/app/src/test/java/com/xy/promisepromise/account/ProfileStoreTest.java` | 本地账号读写/默认值/校验/与同步账本隔离（不写 `state_json`/`peer_ledger`） |
| A12 | 测试：`android/app/src/test/java/com/xy/promisepromise/ui/ListFilterTest.java` | 清单搜索/筛选纯函数逻辑（关键词/全部/未完成/已完成/计划外） |

### 3.2 修改（Android）

| # | 路径 | 改动点 |
|---|---|---|
| M1 | `res/values/styles.xml` | 新增组件样式：`PP.Button.Primary`（实心 `tomato_dark`）、`PP.Button.Secondary`（文字/描边弱化）、`PP.Button.Danger`、`PP.ListRow`、`PP.RowLabel`、`PP.RowValue`、`PP.Chip`；统一 8dp 栅格与 16dp 页边距 |
| M2 | `res/values/themes.xml` | Material3 组件形状/颜色收敛（按钮圆角、BottomNavigation 选中指示、Snackbar token），不改色值 |
| M3 | `res/values/strings.xml` | 收纳本轮新增/修改文案；逐步替换各 Fragment 硬编码中文 |
| M4 | `res/layout/activity_main.xml` | 顶部轻量栏（问候/当前账号头像入口）或各页内页头；底部导航维持 4 Tab；可选：未配对提示点 |
| M5 | `res/layout/fragment_today.xml` + `TodayFragment.java` | 精简为：页头（问候+日期）→ 计时环（主视觉）→ 当前活动（标题/标记/格子）→ 主按钮（开始/暂停/继续随状态切换）→ 次级操作区（事务钟、完成、撤销、内部/外部中断、重估）→ 今日待办 → 计划外紧急；移除顶部旧同步文案（`fragment_today.xml:22`）与横向滚动按钮条 |
| M6 | `res/layout/fragment_list.xml` + `ListFragment.java` + `item_activity.xml` | 顶部短提示 + 搜索框 + 分段筛选（全部/未完成/已完成/计划外）；行内去掉「编辑/删除」胶囊按钮：点行编辑、长按菜单或滑动删除（带确认）；底部固定主按钮「提交今日承诺（已选 n）」；保留 `btn_add` id |
| M7 | `res/layout/fragment_settings.xml` + `SettingsFragment.java` | 重排为分组行式：**账号**（头像/昵称，进入账号页）、**计时**（番茄钟/短休息/长休息/每几个钟/缓冲区天数/音效，行式或步进器）、**同步**（状态摘要 + 进入同步子页）、**关于**（进入关于页）；去掉大段长说明 |
| M8 | `res/layout/fragment_account.xml` 等（见 A5~A9） | 账号页与同步子页、引导页接入 |
| M9 | `res/layout/fragment_review.xml` + `ReviewFragment.java` | 记录表/统计/仪表分区更轻；四步回顾改为步骤条（当前步高亮 + 进度文字）；保留 `btn_tracked` id |
| M10 | `MainActivity.java` | 首次启动判断 `ProfileStore.onboarded()`，未完成时展示引导；Fragment 切换与返回栈（账号/同步/关于子页）统一处理；通知权限改为**在用户首次开始番茄钟时**再请求（或保留首启但引导后请求），避免冷启动即弹窗 |
| M11 | `ui/Prefs.java`、`ui/NoticeHolder.java` | 清理旧 Web/服务端注释与旧「部分本地改动被服务端」前缀（`NoticeHolder` 文案改为中性提示，保持 `NoticeHolderTest` 通过或同步更新测试） |
| M12 | `ui/EmptyStateView.java` | 支持主行动按钮点击回调与副标题短句；各页空状态接入（今日空 →「去清单挑选活动」跳清单 Tab；清单空 →「新增第一个活动」；回顾空 → 短引导） |
| M13 | `res/layout/item_today_entry.xml`、`item_urgent.xml`、`item_record.xml`、`dialog_activity.xml`、`dialog_mark.xml` | 统一圆角/间距/字体层级；去掉多余描边与胶囊；输入框统一 `bg_input` |
| M14 | `res/menu/menu_bottom_nav.xml` | 保持四 Tab 与顺序不变 |
| M15 | `android/tools/verify/theme-shots.js` | 仅在 id 变化时同步更新（优先不改） |

---

## 4. 分阶段实施步骤与验收

### WS-A 设计系统与全局外壳

1. 建立组件样式与统一间距（M1、M2、M13）。
2. 抽取本轮文案到 `strings.xml`（M3），清理旧架构残留文案（M11）。
3. 今日页移除旧同步状态与横向滚动操作条，改为单主按钮 + 次级操作区（M5）。
4. 空状态统一为「短标题 + 一句引导 + 一个主行动」（M12）。

**验收**：四页无 `HorizontalScrollView` 操作条、每屏至多一个实心主按钮；浅/深色下正文与按钮对比度保持 `contrast-check.js` 0/0；所有触控目标 ≥ 48dp。

### WS-B 四页重构

1. **今日**：结构自上而下：问候/日期 → 计时环（`ring`）→ 当前活动（标题/标记/`SlotsView`）→ 主按钮 → 次级操作（事务钟/完成/撤销/内部中断/外部中断/重估，统一为紧凑行或折叠区）→ 今日待办 → 计划外紧急；计时中锁定提示保留。
2. **清单**：顶部搜索 + 分段筛选（纯函数逻辑可单测）；点行编辑；删除用确认弹窗或行内菜单；底部固定「提交今日承诺（已选 n）」，未选时禁用；保留 `btn_add`。
3. **回顾**：记录表列宽稳定；统计三项一行；鼓-缓冲区-绳子保留必要说明；四步回顾改步骤条/四段进度按钮（保留 `btn_tracked`）。
4. **设置**：改为分组行式；「局域网同步」拆为子页（`et_server`、`et_token`、保存、立即同步、状态、上次同步）；计时设置保留原有校验范围；关于入口保留。

**验收**：今日页首屏（不滚动）能看到计时环、当前活动与主按钮；清单筛选切换即时生效；设置页不需要滚动即可看到账号/计时/同步/关于四组入口；所有旧交互能力（开始/暂停/继续/放弃/事务钟/完成/撤销/中断/重估/提交承诺/回顾四步/设置保存/同步）仍可达且行为一致。

### WS-C 本地账号（用户已确认：本地账号）

- **存储**：`SharedPreferences` 文件 `pomodoro_promise_account`（独立于 `pomodoro_promise` 与 `pomodoro_promise_local`）；字段：`nickname`（默认「番茄同学」，最多 20 字符，去首尾空白）、`avatarKey`（预设色/字母头像键，默认 `tomato`）、`createdAt`（ISO 时间）、`onboarded`（bool）。
- **隔离**：不进入 `state_json`、`peer_ledger`、`SyncEntities`、`SyncMerger`，也不上传/不随同步传输；重置应用数据会一并清除。
- **入口**：今日页顶部问候「{昵称}，{早上好/下午好/晚上好}」+ 头像色点（点击进入账号页）；设置 → 账号行。
- **账号页**：头像（字母 + 预设色）、昵称、加入天数（按 `createdAt` 本地自然日计算）、累计完成番茄（来自本地 `records` / `LocalEngine` 现有接口，只读统计，不新增规则）、编辑昵称/头像色、重置本地数据（二次确认：清空本机状态与账本并保留账号或一并清空可选，默认保留账号）。
- **不做**：密码、手机号、登录注册、云同步、多账号切换（避免把账号写入账本/破坏同步）；若未来要云端账号需单独立项并重新引入服务端。
- **测试**：`ProfileStoreTest` 覆盖默认值、昵称裁剪/长度、`onboarded` 切换、损坏/缺省容错、与 `LocalStore`/`Prefs` 键空间隔离（断言不写 `state_json`/`peer_ledger`）。

### WS-D 易上手与功能完善

1. **首次启动引导**（`onboarded=false` 时）：
   - 一步式欢迎卡：标题「欢迎使用番茄承诺」+ 3 条短说明（写清单 → 提交今日承诺 → 开始专注）；
   - 可选填昵称与选择头像色（可跳过，默认值兜底）；
   - 「开始使用」写入 `onboarded=true` 并进入今日页；「跳过」同样写入标记直接进入；
   - 已引导用户不再展示；设置 → 账号页提供「重看新手引导」入口（可选，实现简单时加）。
2. **空状态引导**：今日无当前活动/无待办 → 「去清单挑选活动」按钮切到清单 Tab；清单为空 → 「新增第一个活动」直接弹新增框；回顾无数据 → 一句话说明何时产生记录。
3. **通知权限时机**：从冷启动立即请求改为引导完成后、首次开始番茄钟前请求（用户拒绝时仍可前台计时，设置页提示后台响铃受限）。
4. **清单搜索与筛选**：关键词匹配活动标题（忽略大小写/空白）；筛选项：全部 / 未完成 / 已完成 / 计划外（可组合）；纯函数实现 + 单测（`ListFilterTest`）。
5. **本地数据导出/导入（Android）**：
   - 设置 → 数据（或关于上方）：「导出本机数据」用 SAF 写 `pomodoro-promise-android-<日期>.json`（内容为本机状态 JSON，结构与 Windows `state.json` 同构）；「导入数据（覆盖当前）」读取 JSON，校验顶层结构后替换本机状态并重建账本基线（按现有 `LocalStore`/`LocalEngine` 写入路径，避免绕过规则与账本一致性），二次确认且提示不可撤销；
   - 仅本机文件，不联网；导入失败给出明确错误文案，不改动现有数据。
6. **统一反馈**：成功/失败提示统一用 Snackbar 或现有提示条；删除活动/导入覆盖/重置数据均需二次确认；不提供「撤销删除」（当前无对应本地端点，避免承诺未实现能力）。
7. **文案精简**：把长说明压缩为一句话放界面，必要解释放点击问号/弹层；删除旧服务端/rev/待推送等残留。

### WS-E 验证、截图与文档

1. 改造前：用 `android/tools/verify/theme-shots.js`（需模拟器/真机 + adb，路径见 `docs/RELEASE-NOTES.md`）截四页浅/深基线图；改造后同条件复拍，检查无截断/重叠/横向滚动。
2. 单测：原有 10 个测试类 52 例保持全绿；新增 `ProfileStoreTest`、`ListFilterTest`（以及 `NoticeHolderTest` 若改文案则同步更新）；`cd android && ./gradlew.bat --offline :app:testDebugUnitTest --rerun-tasks`。
3. 构建：`assembleDebug` 与 `assembleRelease` 成功；`node tools/contrast-check.js` 输出 0 未达标 / 0 token 不一致。
4. 守门检查：`git diff --name-only` 确认只改 `android/`（外加本轮 `docs/`）；`windows/`、`fixtures/golden/`、`docs/SPEC.md` §0~§18 无改动。
5. 文档：实施完成后更新 `README.md`（安卓端能力说明）、`docs/USER-MANUAL.md`（安卓账号/引导/导入导出）与 `docs/DEMO.md`（安卓展示路径，如需要）；若涉及界面契约变化，仅向 `docs/SPEC.md` 末尾追加。

---

## 5. 实施顺序与交付物

| 顺序 | 内容 | 交付物 |
|---|---|---|
| 1 | 基线截图 + WS-A 设计系统与今日页 | 可编译 APK；对比截图 |
| 2 | WS-B 清单/回顾/设置/同步子页 | 可编译 APK；52 单测通过 |
| 3 | WS-C 本地账号 + 账号页 + 测试 | ProfileStore/AccountFragment + 新单测 |
| 4 | WS-D 引导/筛选/导出导入/文案 | Onboarding + ListFilter + BackupFiles + 新单测 |
| 5 | WS-E 验证、截图、文档、提交推送 | 验证记录 + commit（conventional commit 中文）+ CI 三 job 绿 |

提交建议：按阶段拆 commit（如 `feat(android): 精简今日页与清单页视觉层级`、`feat(android): 新增本地账号与首次启动引导`、`feat(android): 清单筛选与本地数据导出导入`、`docs(android): 更新安卓端使用手册与演示脚本`），每步可独立回退；不 force push。

---

## 6. 风险与应对

| 风险 | 应对 |
|---|---|
| 账号误入同步/账本 | `ProfileStore` 使用独立 SharedPreferences 文件；单测断言 `state_json`/`peer_ledger` 不变；`SyncEntities`/`SyncMerger` 不引用账号 |
| 改 `colors.xml` 破坏两端对比度契约 | 只复用现有 token；`node tools/contrast-check.js` 作为验收门槛 |
| 改 id 导致 `theme-shots.js` 失效 | 保留原有 8 个 id（`et_server` 迁到同步子页继续使用）；如改动同提交更新脚本 |
| 布局重构无真机可看 | 至少编译 + 单测 + 逻辑验证；有模拟器/真机时按 WS-E 截图；无设备时在交付中明确说明未做视觉截图验证 |
| 导出/导入破坏数据或账本 | 导入走现有本地写入与账本基线重建路径；先校验 JSON；二次确认；失败不改动当前数据 |
| 旧文案/测试耦合 | 修改 `NoticeHolder` 时同步更新 `NoticeHolderTest`；搜索 `服务端|rev=|待推送` 清理残留 |
| 过度设计 | 不加新依赖、不做多账号/云账号/撤销删除/复杂动画；以「一屏一个主行动」为准 |

---

## 7. 明确不做（本轮范围外）

- Windows 端任何改动；旧 Web/服务端任何恢复；对等同步协议、账本、字段级 LWW、golden 夹具改动。
- 云端账号、登录注册、密码/验证码、多设备账号漫游、多账号切换。
- 修改冻结色彩 token 或对比度阈值；引入第三方 UI/图标/网络库。
- 撤销删除、批量选择删除等需要新增本地端点的功能。

---

> 本计划为草案；实施前如用户对账号字段、引导步骤或导出/导入位置有调整，以用户确认结果为准。
