# [LOCKED] PLAN-3 — 桌面端阶段：Windows 原生客户端（WPF / .NET 10）

> 状态：LOCKED（父会话 ALIGN 裁决后批准锁定，2026-12-03）
> 上游规范：`docs/SPEC.md`（用户拥有；本计划仅**追加** §13，其余一字不动）
> 关键架构决策（不可推翻）：**桌面端完全离线自包含**——R1~R15 在 C# 里实现一份，不依赖 Node 服务端、不依赖网络
> 参考项目对照：`server/domain/rules.js` / `server/domain/stats.js` / `server/domain/timer.js` / `server/store.js` / `server/api/*` 逐函数移植

---

## 0. 需求复述

在现有仓库旁新增 `windows/`，做一个**真正能跑起来的 Windows 原生客户端**：

- **架构**：完全离线自包含。领域规则 R1~R15 在 C# 里实现一份，单 exe 就能用，**不依赖 Node 服务端、不依赖网络**。
- **范围**：便签式悬浮计时器 + 托盘常驻 + 完整四页面板（今日 / 清单 / 回顾 / 设置），三条都要。
- **技术栈**：.NET 10 + WPF + C#。**明确拒绝 Web 套壳**——不用 Electron / WebView2 承载 UI（启动快、常驻内存低是硬诉求）。
- **数据**：本地 JSON（`%APPDATA%\PomodoroPromise\state.json`），与 `server/data/state.json` **同构**；原子写（临时文件 + 原子替换）；文件损坏则备份并以初始状态启动。
- **依赖白名单**：`AvalonEdit` 6.3.1.120 + `Hardcodet.NotifyIcon.Wpf` 2.0.1（传递依赖实测 = 0）+ 官方 xunit 测试模板。
- **禁止范围**：不做云同步、多人协作、排行榜、账号体系；**不做**参考项目里「`!p` 前缀把便签当 PowerShell 脚本执行」这类任意代码执行能力。

---

## 1. 文件清单

### 1.1 新建 —— `windows/` 解决方案（4 个工程）

| # | 路径 | 核心改动点 |
|---|---|---|
| D1 | `windows/.gitignore` | 新建：忽略 `bin/` `obj/` `publish/`。**不改根 `.gitignore`**（既有文件不动） |
| D2 | `windows/README.md` | 新建：环境要求、构建命令、发布命令、运行方式、验证脚本用法、PS5.1 脚本需 UTF-8 **BOM** 的说明、数据文件位置 |
| D3 | `windows/PomodoroPromise.sln` | 新建：4 个工程 |
| D4 | `windows/src/PomodoroPromise.Domain/PomodoroPromise.Domain.csproj` | `net10.0`，**零 WPF 依赖**（保证规则层不依赖 UI，且 parity/xunit 可引用） |
| D5 | `windows/src/PomodoroPromise.Domain/RuleError.cs` | `RuleError`：对齐 `rules.js` 的 `RuleError`（含 `StatusCode = 400`） |
| D6 | `windows/src/PomodoroPromise.Domain/SlotKind.cs` | `SlotKind` 枚举 ↔ `"box"/"circle"/"triangle"`（与 JS `KIND` 常量一一对应） |
| D7 | `windows/src/PomodoroPromise.Domain/Models.cs` | `AppState/Settings/ActivityItem/TodayState/CommittedEntry/Slot/Mark/UnplannedUrgent/RecordRow/ReviewStages/TimerState/PendingReestimate`。**含服务端实际有、SPEC §6 jsonc 未写的动态字段**（`used` `pendingReestimate` `pendingFill` `stages` `settled` `ringing`） |
| D8 | `windows/src/PomodoroPromise.Domain/Rules.cs` | `rules.js` **1:1 移植**：`pad2/localDate/nowIso/uid/createInitialState/validateEstimate/buildSlots/commitActivities/pickActivity/markInterruption/finishActivity/undoFinish/findCommitted/drawX/applyReestimate/emptySlotsLeft/consumedSlots/reservedSlots/computeEstimateError/countReestimates/recordFor/newRecord/upsertRecord/finalizeDay/ensureCurrentDay/refreshTodayRecord`（26 个） |
| D9 | `windows/src/PomodoroPromise.Domain/Stats.cs` | `stats.js` **1:1 移植**：`shiftDate/avgDailyPomodoros/drumBufferRope/totalPomodoros/avgPomodorosPerActivity/avgLeadTimeDays/buildStats`（7 个） |
| D10 | `windows/src/PomodoroPromise.Domain/TimerEngine.cs` | `timer.js` **1:1 移植**：`KINDS/startTimer/pauseTimer/resumeTimer/stopTimer/remainingSeconds/settleIfDue/settle/ackTimer/timerState`（9 个） |
| D11 | `windows/src/PomodoroPromise.Domain/StateStore.cs` | `store.js` **1:1 移植**：`load/save/clearCache/ensureDir` + 损坏备份（`state.json.corrupt-<epochMs>`） |
| D12 | `windows/src/PomodoroPromise.Domain/StateJson.cs` | `System.Text.Json` 映射：键名与**属性顺序**对齐服务端对象字面量顺序；宽容反序列化（忽略未知字段）；`today.notes`（唯一扩展） |
| D13 | `windows/src/PomodoroPromise.Domain/JsMath.cs` | JS 数值语义对齐：`JsRound(x) = floor(x + 0.5)`（**C# 默认银行家舍入与 JS 不同，必须显式实现**） |
| D14 | `windows/src/PomodoroPromise.Domain/IClock.cs` | 可注入时钟（`UtcNow` / `LocalNow`）：parity 用固定时钟，生产用系统时钟 |
| D15 | `windows/src/PomodoroPromise.Domain/AppService.cs` | `server/api/*`（5 模块）**语义移植**：activities/today/timer/records/settings 的用例层，含 R5 拆分 warning、R10 超流量软提示、回顾 notes 文案、settings 取值范围校验、import 覆盖语义。**置于 Domain 工程内**（纯逻辑，parity runner 与测试均需引用） |
| D16 | `windows/src/PomodoroPromise.App/PomodoroPromise.App.csproj` | `net10.0-windows` + `UseWPF`；依赖 `AvalonEdit` 6.3.1.120、`Hardcodet.NotifyIcon.Wpf` 2.0.1；`ApplicationIcon=Resources/app.ico` |
| D17 | `windows/src/PomodoroPromise.App/App.xaml` `App.xaml.cs` | 资源字典合并；`OnStartup`：单实例锁 → 加载状态 → 建 `AppController` → 主面板 + 便签 + 托盘 |
| D18 | `windows/src/PomodoroPromise.App/app.manifest` | DPI 感知（PerMonitorV2） |
| D19 | `windows/src/PomodoroPromise.App/Resources/app.ico` | **程序化生成并入库**的番茄图标（多尺寸 16/32/48/256），供 exe / 窗口 / 托盘统一使用。生成脚本见 D34 |
| D20 | `windows/src/PomodoroPromise.App/Core/AppController.cs` | 持有唯一 `AppState` 内存副本；写操作 → 原子落盘 → `StateChanged` 事件 → 全视图重渲染；读路径等价 `server/index.js` 的 `readState()`（`ensureCurrentDay` → `settleIfDue` → dirty 才落盘） |
| D21 | `windows/src/PomodoroPromise.App/Core/SingleInstanceGuard.cs` | `Mutex` 单实例锁（Q5 批准） |
| D22 | `windows/src/PomodoroPromise.App/Core/IconFactory.cs` | 从 `app.ico` 用 `BitmapDecoder` 取指定尺寸帧（托盘用 16/32），供 `TaskbarIcon.IconSource` |
| D23 | `windows/src/PomodoroPromise.App/Core/SoundService.cs` | `SystemSounds.Exclamation`（响铃）/ `SystemSounds.Hand`（作废），受 `soundEnabled` 控制；**零外部音频文件** |
| D24 | `windows/src/PomodoroPromise.App/Shell/MainWindow.xaml(.cs)` `ShellViewModel.cs` | 主面板：左侧导航（今日/清单/回顾/设置）+ 顶栏（日期 / 今日番茄数 / 作废数 / 便签开关）+ 内容区 |
| D25 | `windows/src/PomodoroPromise.App/Views/TodayView.xaml(.cs)` | 环形计时器 + 当前活动卡（slots 符号行 + marks 行）+ 今日待办 + 计划外紧急 + R6 重估内联提示。语义 1:1 对齐 `public/js/views/today.js` |
| D26 | `windows/src/PomodoroPromise.App/Views/ListView.xaml(.cs)` | 活动表格（新增/编辑/删除/预估/期限/U 标记）+ 勾选提交今日承诺。对齐 `public/js/views/list.js` |
| D27 | `windows/src/PomodoroPromise.App/Views/ReviewView.xaml(.cs)` | 记录表四列 + 统计 + 鼓-缓冲区-绳子 + 四阶段按钮 + **AvalonEdit 今日笔记（Markdown）**。对齐 `public/js/views/review.js` |
| D28 | `windows/src/PomodoroPromise.App/Views/SettingsView.xaml(.cs)` | 用户名/时长/间隔/缓冲区天数/音效开关 + 导出/导入 + 数据文件路径。对齐 `public/js/views/settings.js` |
| D29 | `windows/src/PomodoroPromise.App/Controls/SlotView.xaml(.cs)` | 符号渲染：**复刻 `android/app/src/main/java/com/xy/promisepromise/ui/SlotsView.java`** 的几何与配色（17dp 形状、圆角 2dp、描边 1.8dp、X 红色 `#E4572E`、X 内缩 0.32），**严格按 `slots` 数组顺序不重排**（§9.2 + §12.5） |
| D30 | `windows/src/PomodoroPromise.App/Controls/TimerRing.xaml(.cs)` | 环形进度：**复刻 `public/js/timer.js`** 的 SVG 环（r=88、stroke 12、旋转 -90°、倒数语义） |
| D31 | `windows/src/PomodoroPromise.App/Sticky/StickyWindow.xaml(.cs)` | 悬浮便签：展开态 / 胶囊态（44px 宽）、拖动、贴边 24px 内折叠并吸附、悬停 ToolTip 预览、单击展开、拖离脱离贴边、Topmost、不进任务栏 |
| D32 | `windows/src/PomodoroPromise.App/Tray/TrayIconService.cs` | Hardcodet `TaskbarIcon`：常驻不占任务栏、右键菜单（显示主面板 / 显示-隐藏便签 / 退出）、左键切换主面板 |
| D33 | `windows/src/PomodoroPromise.App/Theme/Colors.xaml` `Controls.xaml` | 主题：番茄红 `#E4572E`、纸感背景 `#F7F3EC`、卡片 `#FFFDF9`、墨色 `#33302C`、次要 `#8A8178`、线 `#E3DCD1`、ok `#3F7D58`、warn `#B26A1F`、danger `#C0392B`（**对齐 `public/styles.css`**） |
| D34 | `windows/src/PomodoroPromise.Parity/PomodoroPromise.Parity.csproj` `Program.cs` | parity 侧 runner：读 `cases.json` → 调 Domain/AppService → 输出 `cs-output.json`（与 JS 侧同形状） |
| D35 | `windows/tests/PomodoroPromise.Domain.Tests/PomodoroPromise.Domain.Tests.csproj` | `net10.0` + xunit（官方模板）+ `Microsoft.NET.Test.Sdk` |
| D36 | `windows/tests/PomodoroPromise.Domain.Tests/RulesTests.cs` | **移植** `server/__tests__/rules.test.js`（12 个用例），同输入同期望值 |
| D37 | `windows/tests/PomodoroPromise.Domain.Tests/StatsTests.cs` | **移植** `server/__tests__/stats.test.js`（6 个用例） |
| D38 | `windows/tests/PomodoroPromise.Domain.Tests/StateStoreTests.cs` | 新增 6 个：原子写不留 tmp、损坏文件备份并以初始状态启动、跨天日切归档等 |
| D39 | `windows/tools/parity/cases.json` | 共享用例集：R1/R3/R4/R5/R6/R7/R8/R9/R10/R11/R12/R13/R14 + 惰性日切 + 惰性结算 + 活动改预估 slots 重算 + settings 范围校验 + import 校验 + 回顾 notes（≥ 30 条） |
| D40 | `windows/tools/parity/parity.js` | Node 侧：monkey-patch `global.Date` 固定时钟（**仅脚本内生效，`server/` 一行不动**）→ 调 `server/domain/*.js` + `server/api/*` → 输出 `js-output.json` |
| D41 | `windows/tools/parity/parity.ps1` | 双端跑 → 归一化 id → **逐字节比对**（canonical JSON + 原始键序序列两重比对） |
| D42 | `windows/tools/verify/ui-verify.ps1` | PS 5.1 + `UIAutomationClient`：按 `AutomationId` 定位 → `InvokePattern.Invoke()` → 逐步回读断言；驱动完整业务流程 |
| D43 | `windows/tools/verify/capture.ps1` | **窗口级截图**：`PrintWindow(PW_RENDERFULLCONTENT)` + `GetWindowRect` 裁剪；**禁止整屏抓屏** |
| D44 | `windows/tools/verify/capture-tray.ps1` | UIA 取托盘图标 `BoundingRectangle` → **只裁那一个小方块**，不抓整个通知区 |
| D45 | `windows/tools/IconGen/IconGen.csproj` `Program.cs` | 程序化生成 `app.ico` 的入库脚本（WPF 渲染番茄字形 → PNG → 手工组装 ICO 容器） |

### 1.2 修改 —— 仅 `docs/` 两处

| # | 路径 | 核心改动点 |
|---|---|---|
| M1 | `docs/SPEC.md` | **仅在末尾追加** `## 13. 桌面端阶段（Windows 客户端）`。§0~§12 **一字不动**。自证：`git diff --numstat docs/SPEC.md` → 新增 = 追加行数，**删除 = 0** |
| M2 | `docs/PLAN/PLAN-3.md` | 本文件（新建，末尾 `[LOCKED]`） |

### 1.3 明确不动的文件

`server/`、`public/`、`android/`、根 `.gitignore`、`package.json`、`docs/SPEC.md` 的 §0~§12、`docs/PLAN/PLAN-1.md`、`docs/PLAN/PLAN-2.md` —— **一字不动**。

---

## 2. Blocking edges（执行顺序依赖）

```
D4..D15 (Domain 层代码)
   └─阻塞→ D34 (Parity runner 引用 Domain)
   └─阻塞→ D36..D38 (xunit 引用 Domain)
D39 + D40 + D34 + D41 (parity 四件套)
   └─阻塞→ 【中途检查点】
D16..D33 (WPF 应用层，引用 Domain)
   └─阻塞→ D35? 否（测试不依赖 UI）
D45 (IconGen) ─→ 生成 D19 (app.ico) ─→ D16 引用
D42 + D43 + D44 (验证脚本)
   └─阻塞→ 依赖 D16..D33 全部就绪（要驱动真实窗口）
发布 (dotnet publish) ─→ 依赖 D16..D33 + D19 全部就绪
```

**关键路径**：Domain 层 → xunit 绿 → parity 绿 → **中途检查点** → WPF 应用层 → 图标 → 发布 → 真实运行验证 → 截图 → 清理 → commit。

---

## 3. 约束清单（违反即返工）

| # | 约束 |
|---|---|
| C1 | **SPEC 只许追加**：§13 追加在 `docs/SPEC.md` 末尾，§0~§12 一字不动；用 `git diff --numstat` 自证删除行数 = 0 |
| C2 | **规则双实现逐条对齐**：C# 领域层与 `server/domain/rules.js` + `server/domain/stats.js` + `server/domain/timer.js` **函数级对照**（同名函数、同常量、同边界条件、同 `localDate` 口径） |
| C3 | **测试必须移植**：`server/__tests__/` 中规则相关用例移植成 xunit，**同样的输入、同样的期望值** |
| C4 | **parity 可运行**：同一批输入分别喂给 JS 规则与 C# 规则，输出 JSON 比对必须一致 |
| C5 | **数据同构 + 原子写 + 损坏恢复**：结构同 `server/data/state.json`；临时文件 + 原子替换；损坏则备份并以初始状态启动 |
| C6 | **UI 技术**：WPF（.NET 10）+ C#。**不得**使用 Avalonia / Uno / MAUI / WinUI / Blazor / Electron / WebView2 |
| C7 | **音效**：用 .NET 自带 `SystemSounds`，**不得引入外部音频文件** |
| C8 | **禁止范围**：不做云同步、多人协作、排行榜、账号体系；**不做**「`!p` 前缀把便签当 PowerShell 脚本执行」这类任意代码执行能力 |
| C9 | **不改既有代码**：`server/`、`public/`、`android/`、根 `.gitignore` 一字不动 |
| C10 | **依赖白名单**：仅 `AvalonEdit` 6.3.1.120 + `Hardcodet.NotifyIcon.Wpf` 2.0.1 + 官方 xunit 模板；**任何第 4 个 NuGet 包必须先向父会话申请** |
| C11 | **AutomationId 硬约束**：所有需要自动化驱动的关键控件，XAML 里**必须**写 `AutomationProperties.AutomationId`（否则 `ui-verify.ps1` 定位不到） |
| C12 | **截图硬约束**：**一律禁止整屏抓屏**。主面板用 `PrintWindow`；便签若因 `WS_EX_LAYERED` 导致 `PrintWindow` 返回空白，**允许回退**到对便签矩形的 `CopyFromScreen`（便签 Topmost，不会有他窗盖住它——这是安全前提）；托盘用 UIA 取 `BoundingRectangle` 后只裁那一个小方块 |
| C13 | **发布**：`PublishTrimmed` **不得开启**（WPF 不支持裁剪，会出坏包）；保持 self-contained 单文件 |
| C14 | **Git**：从 `feature/android-client` 新建 `feature/windows-client`；**只 commit、不 push**；不得把 `windows/` 之外的东西误提交 |
| C15 | **交付物归档**：exe → `D:\summer\maxmin\tmp\`；文档 → `D:\summer\maxmin\documents\`；截图 → `D:\summer\maxmin\images\pomodoro-windows\`。**不要创建 zip / 压缩包** |
| C16 | **不造轮子**：先复用既有资产——`server/domain/*`、`server/store.js`、`android/.../SlotsView.java` 的符号几何（SPEC §12.5）、`public/js/` 的交互语义、`public/styles.css` 的主题色 |

---

## 4. Definition of Done（可观察）

| # | 验收标准 |
|---|---|
| **D1** | `dotnet build` 与 `dotnet test` 全绿；**xunit 用例数 ≥ 24**（12 rules + 6 stats + 6 store）；断言值与 JS 版逐条对齐 |
| **D2** | **parity 双实现比对全绿**：同一批输入，JS 与 C# 输出逐字节一致；覆盖 R1/R5/R6/R7/R8/R9/R10/R11/R12/R13/R14 + 补充用例 |
| **D3** | 自包含单文件 exe 产出成功；**把 exe 复制到别处直接运行**，确认无 .NET 环境依赖 |
| **D4** | **真实运行验证（非「未验证」）**：`ui-verify.ps1` 驱动真实窗口走通「新建活动 → 清单勾选并提交今日承诺 → 启动番茄钟 → 放弃作废（番茄计数**不增**、作废 +1，验证 R1）→ 清单编辑/删除 → 回顾四阶段走完（`reviewed=true`）→ 设置保存并生效」，每步都有可核对的回读断言 |
| **D5** | **便签形态验收**：置顶、可拖动、贴边 24px 内折叠成 44px 胶囊、悬停 ToolTip 预览、单击展开、拖离脱离贴边——逐条实操并留证据 |
| **D6** | **托盘验收**：常驻不占任务栏、图标可见、右键菜单（显示主面板/显示-隐藏便签/退出）可用、Explorer 重启后图标可恢复 |
| **D7** | **截图交付**：主面板四页 + 便签展开态 + 便签胶囊贴边态 + 托盘，存 `D:\summer\maxmin\images\pomodoro-windows\`；**画面里不得出现用户桌面的任何其他内容** |
| **D8** | **交付物归档**：exe 复制到 `D:\summer\maxmin\tmp\`；构建/运行/验证说明写到 `D:\summer\maxmin\documents\`（README 已足够详细则只告知路径）；**不建 zip** |
| **D9** | **SPEC §13** 追加完成且 `git diff --numstat docs/SPEC.md` 删除行数 = 0 |
| **D10** | **清理**：`tmp/probe`、`tmp/probe-pub` 等临时探针产物清空；`git status` 干净 |
| **D11** | **Git**：新建分支 `feature/windows-client`，只 commit 不 push；commit 前向父会话汇报改动清单 |

---

## 5. 风险与回滚

| # | 风险 | 等级 | 应对 | 回滚 |
|---|---|---|---|---|
| R1 | 单文件 exe 体积（self-contained 约 60MB+） | 低 | 已实测可行；**不追求更小**（更小只能放弃自包含，违背裁决 1） | 无需回滚 |
| R2 | 透明便签窗口 `PrintWindow` 返回空白（`WS_EX_LAYERED` 已知行为） | 中 | EXECUTE 实测；空白则回退 `CopyFromScreen`（Topmost 前提，安全） | 切换截图实现，不影响功能 |
| R3 | 托盘图标不在应用窗口内，`PrintWindow` 拿不到 | 中 | UIA 取 `BoundingRectangle` 精确裁剪；辅证 = 托盘右键菜单窗口单独截图 | 同上 |
| R4 | 托盘图标在 Explorer 重启后丢失 | 低 | 监听 `TaskbarCreated` 重建；托盘验收项含此条 | — |
| R5 | 两端数据不共享（客户端 `%APPDATA%` vs 服务端 `server/data/`） | 中 | 导出/导入按**同构格式**实现，保证可手工互通；不做自动同步（裁决 Q8） | — |
| R6 | C# `System.Text.Json` 与 JS `JSON.stringify` 的 double 最短往返表示可能不一致 | 低 | parity 直接暴露；必要时在 parity 层统一数值格式口径 | 调整序列化设置 |
| R7 | C# 属性顺序 vs JS 对象字面量顺序漂移 | 低 | parity 第②重比对（原始键序序列）专抓；C# 按服务器同样顺序声明 | 调整属性声明顺序 |
| R8 | 找不到便签窗口句柄（不进任务栏 → 无 `MainWindowHandle`） | 低 | `EnumWindows` + `GetWindowThreadProcessId` 按 PID 过滤 + `IsWindowVisible` | — |
| R9 | PS 5.1 脚本含中文 → 必须 UTF-8 **BOM**，否则乱码 | 低 | 所有 `.ps1` 统一带 BOM（`[System.IO.File]::WriteAllText($p,$s,(New-Object System.Text.UTF8Encoding $true))`，命令本身纯 ASCII）；写进 README | — |
| R10 | 单实例锁导致「已运行」误判无法启动 | 低 | Mutex 命名含 `Local\`；已有实例时把主面板窗口带到前台（`SetForegroundWindow`）而非直接退出 | 去掉锁 |
| R11 | `dotnet publish` 产物在无 SDK 机器上缺依赖 | 低 | D3 要求实际把 exe 复制到别处运行验证 | — |

---

## 6. 执行步骤

| 步 | 内容 | 检查点 |
|---|---|---|
| 1 | 写 `docs/PLAN/PLAN-3.md`（本文件，落盘 + 末尾 `[LOCKED]`） | — |
| 2 | `docs/SPEC.md` 末尾追加 §13；`git diff --numstat` 自证纯追加 | — |
| 3 | 建解决方案与 4 个工程骨架；建 `windows/.gitignore`、`windows/README.md` | — |
| 4 | Domain 层：`RuleError` `SlotKind` `Models` `JsMath` `IClock` `StateJson` | — |
| 5 | Domain 层：`Rules.cs`（26 函数）+ `Stats.cs`（7）+ `TimerEngine.cs`（9） | — |
| 6 | Domain 层：`StateStore.cs`（原子写 + 损坏恢复）+ `AppService.cs`（api/* 语义） | — |
| 7 | xunit：`RulesTests`（12 移植）+ `StatsTests`（6 移植）+ `StateStoreTests`（6 新增）→ `dotnet test` 全绿 | **用例数 ≥ 24** |
| 8 | parity：`cases.json` + `parity.js` + `ParityRunner` + `parity.ps1` → 逐字节比对全绿 | **parity 全绿** |
| 9 | **向父会话汇报中途检查点**（测试数 + parity 结论） | **★ 唯一强制回话点** |
| 10 | WPF 应用层：工程配置 + `App.xaml` + 主题 + `AppController` + `SoundService` + `IconFactory` | — |
| 11 | `SlotView` + `TimerRing` 控件（复刻安卓几何与 Web 环形） | — |
| 12 | 四页面板（今日/清单/回顾/设置），全部控件写 `AutomationId` | — |
| 13 | 悬浮便签（展开/胶囊/拖动/贴边/悬停预览/展开）+ 托盘服务 | — |
| 14 | `IconGen` 生成 `app.ico` → 接入 exe/窗口/托盘 | — |
| 15 | `dotnet publish -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true`（**不开 Trimmed**） | 产物存在 |
| 16 | 复制 exe 到 `D:\summer\maxmin\tmp\`；**复制到别处运行验证无 .NET 依赖** | D3 |
| 17 | `ui-verify.ps1` 驱动真实窗口走完整业务流程（每步回读断言） | D4 |
| 18 | 便签形态逐条实操 + 托盘验收（含 Explorer 重启恢复） | D5 / D6 |
| 19 | 截图：主面板四页 + 便签展开 + 便签胶囊 + 托盘 → `D:\summer\maxmin\images\pomodoro-windows\` | D7（画面无他窗内容） |
| 20 | 文档 → `D:\summer\maxmin\documents\` | D8 |
| 21 | 清理 `tmp/probe`、`tmp/probe-pub`；`git status` 干净 | D10 |
| 22 | 建分支 `feature/windows-client`；汇报改动清单 → commit（**不 push**） | D11 |

---

## 7. 依赖白名单（§13 与本计划共同口径）

| 包 | 版本 | 用途 | 传递依赖 |
|---|---|---|---|
| `AvalonEdit` | 6.3.1.120 | 回顾页「今日笔记（Markdown）」编辑区。**程序集/命名空间为 `ICSharpCode.AvalonEdit`**（包 ID 才是 `AvalonEdit`） | 0 |
| `Hardcodet.NotifyIcon.Wpf` | 2.0.1 | 托盘常驻 | 0 |
| xunit（官方测试模板） | 随模板 | 单元测试 | 仅测试宿主 |
| `Microsoft.NET.Test.Sdk` | 随模板 | 测试宿主 | 仅测试宿主 |

> 自产资产：`app.ico`（D19，由 D45 程序化生成）——**不是第 4 个 NuGet 包**。

---

## 8. 交付物归档位置（用户全局硬规则）

| 类型 | 路径 |
|---|---|
| 自包含单 exe | `D:\summer\maxmin\tmp\` |
| 构建/运行/验证说明 | `D:\summer\maxmin\documents\`（若 `windows/README.md` 已足够详细则只告知路径） |
| 截图 | `D:\summer\maxmin\images\pomodoro-windows\` |
| 压缩包 | **不创建**（用户明确纠正过「没要求打包就不要擅自打包」） |

---

[LOCKED]
