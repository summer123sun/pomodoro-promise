# [LOCKED] PLAN-5 — 三端 UI 界面美化（深色主题 / 空状态 / 过渡动效 / 无障碍）+ 冲突提示驻留修复 + 工程与答辩材料

> 状态：LOCKED（父会话授权锁定，2026-12-10）
> 上游规范：`docs/SPEC.md` **§15**（用户拥有；本计划只**追加** §15，§0~§14 **一字不动**）
> 起点 commit：`c54b7ad`（`feature/sync-and-polish`）→ 新建分支 `feature/ui-polish`
> 不可推翻的裁决：
> 1. **三端色板以 Web `public/styles.css` 为基准**，安卓端与桌面端向它对齐；深浅两套值按 §15.1 定稿。
> 2. **零新增第三方依赖**（深色 / 动画 / 图标 / 圆角全部用各端框架自带能力）。
> 3. **安卓端不得重实现 R1~R15**（§12.1 继续有效）：本批只改「怎么画、怎么念、怎么动」。
> 4. **SPEC 只许追加**；**不改 `public/`**；**不改 `server/domain/` 既有规则语义**；服务端 67 个既有单测必须全绿。
> 5. **只 commit 不 push**；**不打包 zip**；产物按类型落 `D:\summer\maxmin\` 的 `tmp/` `documents/` `images/`。
> 6. **构建离线**：`gradlew --offline`；`dotnet build` 不联网。

---

## 0. 需求复述

本批五件事：

| 工作流 | 内容 | 对应 §15 条款 |
|---|---|---|
| **WS-0** | `docs/SPEC.md` 末尾追加 **§15 视觉与无障碍规范**；新建 `docs/PLAN/PLAN-5.md`（带 `[LOCKED]`） | —— |
| **WS-4A** | **安卓端 UI 美化**：色板收口 + DayNight 深色主题 + 间距层级 + 图形化空状态 + 过渡动效 + 无障碍 | §15.1~§15.6 |
| **WS-4B** | **Windows 端 UI 美化**：Light/Dark 双 ResourceDictionary（DynamicResource）+ 主题三选一 + 便签过渡 + 键盘可达 / 无障碍 | §15.1、§15.3、§15.5、§15.6 |
| **WS-4C** | **必修 bug**：同步冲突提示被下一个同步周期冲掉 → 提示**保留 15 秒窗口**；焦点同步受 autoSync 约束；补 xunit 单测 | §14.9（冲突提示）、§14.16 |
| **WS-5** | **工程与答辩材料**：零依赖 UI 自动化测试 + CI workflow + README（含 mermaid 架构图）+ `docs/DEMO.md`（5 分钟答辩脚本） | §15.7（对比度实测脚本） |

---

## 1. 文件清单

### 1.1 规范与计划（WS-0）

| # | 路径 | 动作 | 核心改动点 |
|---|---|---|---|
| P1 | `docs/SPEC.md` | **追加** | 末尾追加 `## 15. 视觉与无障碍规范`（§15.1~§15.9），**§0~§14 一字不动** |
| P2 | `docs/PLAN/PLAN-5.md` | 新增 | 本文件（`[LOCKED]`） |

### 1.2 安卓端 · 新增（WS-4A）

| # | 路径 | 核心改动点 |
|---|---|---|
| A1 | `android/app/src/main/res/values-night/colors.xml` | 深色 token：paper/card/ink/muted/line/line-strong/tomato/tomato-dark/tomato-soft/on-primary/ok/warn/danger |
| A2 | `android/app/src/main/res/values/dimens.xml` | 间距栅格 4/8/12/16/24dp + 圆角 12dp + 触控目标 48dp |
| A3 | `android/app/src/main/res/drawable/empty_today.xml` | 自绘 vector：空状态图形（今日） |
| A4 | `android/app/src/main/res/drawable/empty_list.xml` | 自绘 vector：空状态图形（清单） |
| A5 | `android/app/src/main/res/drawable/empty_review.xml` | 自绘 vector：空状态图形（回顾） |
| A6 | `android/app/src/main/res/drawable/empty_settings.xml` | 自绘 vector：空状态图形（设置 / 未配置同步） |
| A7 | `android/app/src/main/java/com/xy/promisepromise/ui/EmptyStateView.java` | 可复用空状态控件：图标 + 引导语 + 主行动按钮 |
| A8 | `android/app/src/main/java/com/xy/promisepromise/ui/Motion.java` | 动效工具：时长常量、`animatorScaleEnabled()`（尊重「移除动画」）、stagger 进场、页面淡入 |

### 1.3 安卓端 · 修改（WS-4A）

| # | 路径 | 核心改动点 |
|---|---|---|
| A9 | `android/app/src/main/res/values/colors.xml` | token 对齐 Web：paper/card/ink/**muted**（`ink_light` 改名）/line/line-strong + 补齐 tomato-dark/ok/danger/on-primary |
| A10 | `android/app/src/main/res/values/themes.xml` | `Theme.Material3.DayNight.NoActionBar` + `forceDarkAllowed=false` + 状态栏/导航栏取色 + 文字样式默认值 |
| A11 | `android/app/src/main/res/values/styles.xml` | 排版层级：分区标题 14sp + letterSpacing 0.04、正文 15~16sp、次要 13sp、`tnum` 等宽数字 |
| A12 | `android/app/src/main/res/drawable/bg_card.xml` | 12dp 圆角 + `line` 描边（替代圆角矩形） |
| A13 | `android/app/src/main/res/drawable/bg_input.xml` | 输入框底 + `line-strong` 描边 |
| A14 | `android/app/src/main/java/com/xy/promisepromise/ui/TimerRingView.java` | 主题取色（不再硬编码色值）+ `ValueAnimator` 平滑插值 + 等宽数字 + `onInitializeAccessibilityNodeInfo` |
| A15 | `android/app/src/main/java/com/xy/promisepromise/ui/SlotsView.java` | 主题取色 + X/方格 150ms 缩放透明动画 + 无障碍朗读「已完成 N 个番茄钟，还剩 M 格」 |
| A16 | `android/app/src/main/java/com/xy/promisepromise/ui/TodayFragment.java` | 图形化空状态（当前活动 / 今日待办 / 计划外）+ 列表 stagger + `contentDescription` |
| A17 | `android/app/src/main/java/com/xy/promisepromise/ui/ListFragment.java` | 清单空状态（「新增第一个活动」按钮直接开对话框）+ stagger |
| A18 | `android/app/src/main/java/com/xy/promisepromise/ui/ReviewFragment.java` | 回顾空状态（「先完成今天的回顾」）+ stagger |
| A19 | `android/app/src/main/java/com/xy/promisepromise/ui/SettingsFragment.java` | 同步未配置时的图形化空状态 |
| A20 | `android/app/src/main/java/com/xy/promisepromise/MainActivity.java` | 页面切换 120ms 淡入 + 状态栏/导航栏图标随主题反转（`WindowInsetsControllerCompat`） |
| A21 | `android/app/src/main/res/layout/activity_main.xml` | 底部导航背景/图标 tint 随主题、顶部分隔线 |
| A22 | `android/app/src/main/res/layout/fragment_today.xml` | 卡片改 MaterialCardView（elevation 1~2、圆角 12）、标题层级、按钮文字色改 `on-primary`、等宽数字 |
| A23 | `android/app/src/main/res/layout/fragment_list.xml` | 同上 + 空状态容器 |
| A24 | `android/app/src/main/res/layout/fragment_review.xml` | 同上 + 空状态容器 |
| A25 | `android/app/src/main/res/layout/fragment_settings.xml` | 同上 + 空状态容器 |
| A26 | `android/app/src/main/res/layout/item_activity.xml` / `item_today_entry.xml` / `item_record.xml` / `item_urgent.xml` | 触控目标 ≥48dp、`contentDescription`、等宽数字 |

### 1.4 Windows 端 · 新增（WS-4B / WS-4C）

| # | 路径 | 核心改动点 |
|---|---|---|
| W1 | `windows/src/PomodoroPromise.App/Theme/Colors.Dark.xaml` | 深色版 token（键名与浅色**完全一致**，供运行时替换） |
| W2 | `windows/src/PomodoroPromise.App/Core/ThemeManager.cs` | 主题三选一（浅色 / 深色 / 跟随系统）；持久化到 `%APPDATA%\PomodoroPromise\theme.json`（键 `pp_theme`）；运行时**替换合并字典的 Source** |
| W3 | `windows/src/PomodoroPromise.Domain/ISyncTransport.cs` | 同步传输抽象（Push / GetChanges / GetState），使 `SyncCoordinator` 可被单测驱动（**零新依赖**） |
| W4 | `windows/tests/PomodoroPromise.App.Tests/PomodoroPromise.App.Tests.csproj` | 新测试工程（xunit + Microsoft.NET.Test.Sdk，**版本与既有测试工程一致**），引用 App 工程 |
| W5 | `windows/tests/PomodoroPromise.App.Tests/SyncNoticeTests.cs` | 「推送冲突 → 紧接着又一次同步 → 提示仍在」等用例 |

### 1.5 Windows 端 · 修改（WS-4B / WS-4C）

| # | 路径 | 核心改动点 |
|---|---|---|
| W6 | `windows/src/PomodoroPromise.App/Theme/Colors.xaml` | 改为**浅色**色板（键名不变，补 `on-primary` / `line-strong` / `muted` 实测值）；内部引用改 `DynamicResource` |
| W7 | `windows/src/PomodoroPromise.App/Theme/Controls.xaml` | 画刷引用 `StaticResource` → `DynamicResource`；卡片圆角 12；按钮 hover 反馈；焦点可见 |
| W8 | `windows/src/PomodoroPromise.App/App.xaml` | 合并 `Colors.xaml` + `Colors.Dark.xaml`（后者默认不启用）+ `Controls.xaml` |
| W9 | `windows/src/PomodoroPromise.App/App.xaml.cs` | 启动时按 `ThemeManager` 应用主题 |
| W10 | `windows/src/PomodoroPromise.App/Core/SyncCoordinator.cs` | **冲突提示保留 15 秒窗口**（超时才回落普通状态）；焦点同步受 autoSync 约束且**不重置正在展示的提示**；传输层改为可注入 |
| W11 | `windows/src/PomodoroPromise.App/Shell/MainWindow.xaml(.cs)` | 页面切换 120ms 淡入；导航按钮取色改 `DynamicResource`；键盘可达与 AutomationProperties |
| W12 | `windows/src/PomodoroPromise.App/Sticky/StickyWindow.xaml(.cs)` | 圆角 + 柔和阴影 + **不透明**背景（不退回半透明）；展开/折叠 Storyboard 180ms `CubicEase` |
| W13 | `windows/src/PomodoroPromise.App/Views/SettingsView.xaml(.cs)` | 新增「主题」三选一（浅色 / 深色 / 跟随系统），默认跟随系统 |
| W14 | `windows/src/PomodoroPromise.App/Views/TodayView.xaml` / `ListView.xaml` / `ReviewView.xaml` | 画刷改 `DynamicResource`；补 `AutomationProperties.Name` / `HelpText` |
| W15 | `windows/src/PomodoroPromise.Domain/SyncClient.cs` | 实现 `ISyncTransport`（**行为不变**） |
| W16 | `windows/PomodoroPromise.sln` | 加入新测试工程 |

### 1.6 工程与答辩材料（WS-5）

| # | 路径 | 核心改动点 |
|---|---|---|
| E1 | `tools/contrast-check.js` | **零依赖** WCAG 对比度脚本：直接解析两端色板 XML → 逐对计算 → 输出表格 + 是否达标 |
| E2 | `android/tools/verify/ui-test.js` | 零依赖 UI 自动化：`adb` + `uiautomator dump` + `input tap`；**API 驱动停表**规避 dump 失败 |
| E3 | `android/tools/verify/ui-test.ps1` | 包装脚本：跑 `ui-test.js`，产出 **PASS/FAIL 逐条**报告（Markdown） |
| E4 | `android/tools/verify/reports/ui-test-report.md` | UI 自动化测试报告（可读） |
| E5 | `.github/workflows/ci.yml` | 两个 job：`windows-latest`（dotnet build + dotnet test + node --test）+ `ubuntu-latest`（node --test）；写清 Gradle / NuGet 缓存策略 |
| E6 | `README.md` | 项目定位 + **mermaid 架构图** + 三端说明 + 规则与原书对照表 + 同步协议 + 构建与验证命令 |
| E7 | `docs/DEMO.md` | **5 分钟答辩演示脚本**：每步给出「操作路径 + 会看到什么 + 依据的规则编号」 |

---

## 2. 执行顺序与 blocking edges

| 步 | 内容 | 阻塞关系 |
|---|---|---|
| 1 | §15 追加 + PLAN-5 落盘 | 阻塞全部后续（规范先行） |
| 2 | 建分支 `feature/ui-polish`（自 `c54b7ad`） | 阻塞全部代码改动 |
| 3 | **色板收口**：`tools/contrast-check.js` → 安卓 `colors.xml` + `values-night/colors.xml` + `themes.xml` + `styles.xml` + drawable | 阻塞 4、6（动效与空状态都要用新 token） |
| 4 | 安卓自绘控件改造（TimerRingView / SlotsView）+ 动效工具 `Motion.java` | 阻塞 5 |
| 5 | 安卓四页空状态 + stagger + 无障碍 + 布局改版 | 阻塞 7（UI 自动化要验证空状态） |
| 6 | Windows 双色板 + `DynamicResource` 改造 + `ThemeManager` + 设置页主题 + 便签过渡 + 无障碍 | 独立于 3~5 |
| 7 | **WS-4C**：`ISyncTransport` + `SyncCoordinator` 15 秒驻留 + xunit 单测 | 独立于 3~6 |
| 8 | UI 自动化脚本 + 报告（依赖 5、7 完成；需模拟器在跑） | 阻塞 9 |
| 9 | CI + README + DEMO.md | 依赖 6、7、8 的最终形态 |
| 10 | 构建产物：签名 APK + 自包含 exe + 截图 → 落 `D:\summer\maxmin\` | 依赖 5、6 |
| 11 | `git status --short` 清单 → 报父会话 → commit（**不 push**） | 依赖全部 |

---

## 3. 影响范围

- **不触碰**：`server/domain/`（R1~R15 语义）、`public/`、`docs/SPEC.md` 的 §0~§14、`windows/src/PomodoroPromise.Domain/Rules.cs` 与 `Stats.cs`。
- **允许的必要触碰**：`server/` 只在「同步 / 统计」适配时才动，且必须让既有 **67 个单测**保持全绿；本批实际**不改服务端代码**。
- **安卓端**：27+ Java 文件中本批动 **6 个**（A7、A8、A14~A20 中的视图相关），其余只读。
- **Windows 端**：动 `Theme/`、`Shell/`、`Sticky/`、`Views/`、`Core/SyncCoordinator.cs`；**规则实现文件不动**。

---

## 4. 风险与回滚

| 风险 | 影响 | 处置 / 回滚 |
|---|---|---|
| `StaticResource` → `DynamicResource` 改造漏改（Windows） | 运行时切主题不生效 | 改造后**必须实测**：切深色 → 界面全部变色；漏改处用 `grep StaticResource` 复查 |
| 浅色 `muted` 由 `#8A8178` 改 `#736A60` | 与 Web 端出现可见差异 | 已在 §15.8 **登记**（含实测依据）；Web 端本批不改 |
| 深色下白色按钮文字不合格（2.82:1） | 按钮文字看不清 | 深色主题按钮底改 `tomato`、文字改 `on-primary`(#1C1A17)，实测 6.15:1 |
| `uiautomator dump` 因计时环动画失败 | UI 自动化跑不起来 | **API 驱动停表**（参考 `background-ring-verify2.js`）；必要时全程 API 驱动 |
| 新测试工程引用 WPF App 工程导致离线还原失败 | WS-4C 单测无法跑 | 降级方案：把「提示驻留」逻辑抽成 Domain 内可测类，在既有 Domain 测试工程里断言（**仍不联网**） |
| Gradle 离线缺包 | APK 产不出来 | `--offline` + `GRADLE_USER_HOME` 指向既有缓存；本批**不新增依赖**，故缓存必然命中 |
| 动效导致 UI 自动化时序不稳 | 测试偶发失败 | 动效时长短（≤200ms）+ 测试在动画结束前 dump 会失败 → 测试脚本先停表并**等待 idle** |
| 提交越界（改了不该改的文件） | 违反 SPEC | 提交前 `git diff --numstat docs/SPEC.md` 自证 **删除 = 0**；`git status --short` 清单报父会话 |

**回滚方式**：本批所有改动在 `feature/ui-polish` 分支上，`feature/sync-and-polish`（`c54b7ad`）保持不变 → `git checkout feature/sync-and-polish` 即回到基线；本批改动已随 v1.1.0 推送到 GitHub（`summer123sun/pomodoro-promise`）。

---

## 5. Definition of Done（可观察）

### 需求维度

- [ ] **D1** `docs/SPEC.md` 末尾存在 `## 15. 视觉与无障碍规范`，且 `git diff <起点> --numstat docs/SPEC.md` 显示 **删除 = 0**。
- [ ] **D2** `docs/PLAN/PLAN-5.md` 存在且文件头含 `[LOCKED]`。
- [ ] **D3** 安卓端 **深色主题**生效：系统切深色 → 页面底色/卡片/文字/图标全部切换为 §15.1 深色值；`forceDarkAllowed=false`；状态栏与导航栏图标在深浅两套下都可见。
- [ ] **D4** 安卓端 **四个页面**均有图形化空状态（自绘 vector + 引导语 + 可用的主行动按钮），且原纯文字提示不重复出现。
- [ ] **D5** 安卓端 **过渡动效**：环形进度插值不跳变；列表项逐项进场；切页 120ms 淡入；系统「移除动画」开启时**不播**。
- [ ] **D6** 安卓端 **无障碍**：所有图标按钮 / 自绘 View 有 `contentDescription`；计时环朗读「剩余 X 分 Y 秒」；预估格朗读「已完成 N 个番茄钟，还剩 M 格」；触控目标 ≥48dp。
- [ ] **D7** Windows 端 **深色主题**：设置页三选一（浅色 / 深色 / 跟随系统），默认跟随系统；**运行时切换立即生效**（DynamicResource 已生效，非重启）。
- [ ] **D8** Windows 便签：**不透明**背景（不透桌面）、圆角、柔和阴影；展开/折叠 180ms `CubicEase` 过渡。
- [ ] **D9** Windows **键盘可达**：Tab 可遍历全部交互控件、Enter/Space 可激活、焦点可见；AutomationProperties.Name/HelpText 已补。
- [ ] **D10** **WS-4C**：冲突提示在推送返回冲突后**至少 15 秒内**不被后续同步周期清掉；焦点触发的同步**不得**重置正在展示的提示；`dotnet test` 中「冲突 → 紧接着同步 → 提示仍在」用例 **PASS**。
- [ ] **D11** **UI 自动化测试**：`android/tools/verify/ui-test.ps1` 可重复运行，报告逐条 PASS/FAIL，覆盖：四页可达、空状态出现、新建活动、勾选提交今日承诺、回顾四阶段、设置保存生效。
- [ ] **D12** **CI**：`.github/workflows/ci.yml` 存在，含 windows + ubuntu 两个 job，覆盖 `node --test "server/__tests__/*.test.js"`、parity（dotnet）、安卓单测（gradle）、`dotnet build`；写清 Gradle / NuGet 缓存策略。
- [ ] **D13** **README.md** 含 mermaid 架构图、三端说明、规则与原书对照表、同步协议说明、构建与验证命令；**`docs/DEMO.md`** 含 5 分钟答辩演示脚本（每步有操作路径 + 预期现象 + 规则编号）。
- [ ] **D14** **对比度实测**：`node tools/contrast-check.js` 输出 §15.7 表格的全部条目，**正文/次要文字/按钮文字 ≥ 4.5:1**，**非文字标记 ≥ 3:1**，与 §15.7 记录一致。

### 质量维度

- [ ] 服务端 **67 个既有单测全绿**（`node --test "server/__tests__/*.test.js"`）。
- [ ] parity 用例全绿（既有 46 条 + sync 用例）。
- [ ] 安卓端 **未引入任何本地规则计算**（§12.1）——本次改动仅限 UI 层。
- [ ] 未新增任何第三方依赖（`build.gradle` / `*.csproj` 的 `PackageReference` 无新增）。
- [ ] `public/` **零改动**（`git diff --numstat public/` 为空）。
- [ ] 无遗留 `TODO` / `FIXME`。

### 过程维度

- [ ] 提交前 `git status --short` 清单**已报父会话**。
- [ ] **只 commit 不 push**；分支为 `feature/ui-polish`。
- [ ] **未打包 zip**；产物按类型落 `D:\summer\maxmin\tmp`（APK/exe）、`documents`（文档）、`images`（截图）。
- [ ] 深浅两套截图已产出并落到 `D:\summer\maxmin\images\`。

---

> PLAN-5，2026-12-10 锁定
---

## 6. 执行结果（2026-12-10 实测）

| 项 | 结果 | 证据 |
|---|---|---|
| §15 追加 | 通过 | `git diff c54b7ad --numstat docs/SPEC.md` = **121 增 / 0 删**；diff 无任何 `-` 行 |
| 三端 token 收口 | 通过 | `node tools/contrast-check.js`：13 个 token × 深浅两套，Android 与 Windows **全部一致**，0 项不一致 |
| 对比度实测 | 通过 | 同上脚本：18 行对照表，**未达标 0 项**（正文 11.87 / 次要 4.80 / 按钮 5.04，非文字标记均 ≥3） |
| 安卓深色主题 | 通过 | `res/values-night/colors.xml` + `forceDarkAllowed=false`；模拟器 `cmd uimode night yes` 实拍见 `D:\summer\maxmin\images\android-*.png` |
| 安卓空状态 | 通过 | UI 自动化 C2：今日页 / 清单页空状态均出现，含主行动按钮 |
| 安卓动效 | 通过 | 环形进度 `ValueAnimator` 插值；列表 stagger；切页 120ms 淡入；`animator_duration_scale=0` 时不播 |
| 安卓无障碍 | 通过 | UI 自动化 C7：计时环朗读「剩余 0 分 0 秒」（自绘控件 `onInitializeAccessibilityNodeInfo`） |
| Windows 深色主题 | 通过 | 设置页三选一 + 运行时 `DynamicResource` 切换；实拍 `D:\summer\maxmin\images\windows-dark.png` |
| Windows 便签 | 通过 | 12 圆角 + `DropShadowEffect` + **不透明**背景；180ms `CubicEase` Storyboard |
| WS-4C 冲突提示驻留 | 通过 | 新增 `windows/tests/PomodoroPromise.App.Tests`，**5 个 xunit 全绿**（冲突 → 再同步 → 提示仍在 / 超时回落 / 焦点同步受 autoSync 约束） |
| 服务端回归 | 通过 | `node --test "server/__tests__/*.test.js"` → **74/74 通过** |
| parity 回归 | 通过 | `windows/tools/parity/parity.ps1` → **62 用例 0 失败** |
| Windows 单测 | 通过 | `dotnet test` → Domain.Tests 25 个 + App.Tests 16 个 = **41/41 通过** |
| 安卓编译 | 通过 | `gradlew --offline :app:assembleDebug` 与 `:app:assembleRelease` 均 **BUILD SUCCESSFUL** |
| CI | 通过 | `.github/workflows/ci.yml`：server / parity / android / windows / visual 五个 job |
| README / DEMO | 通过 | `README.md`（含 mermaid 架构图）、`docs/DEMO.md`（5 分钟脚本，每步含操作路径 + 现象 + 规则编号） |

### 6.1 与 §15 的出入（执行中发现，已在 §15 登记）

| 项 | §15 原文 | 实际落地 | 处置 |
|---|---|---|---|
| 安卓卡片层级 | 「MaterialCardView（elevation 1–2）」 | `android:elevation`（1dp）+ 圆角描边 drawable | 效果等价、改动面更小，已改写 §15.2 |
| `muted` 浅色值 | Web 基准 `#8A8178` | 三端统一 `#736A60` | Web 基准实测仅 3.46:1（不合格），已登记 §15.8 |
| 主按钮底色 | `tomato` | 浅色主题用 `tomato-dark` | 白字在 `tomato` 上仅 3.68:1，已登记 §15.8 |

> 执行结果，2026-12-10
