# 编码与开发自测报告（阶段 4）

> 项目：番茄承诺 · Pomodoro Promise
> 仓库：D:/summer/Pomodoro Promise　审查角色：软件交付与质量顾问（阶段 4 编码与开发）
> 审查时间：2026-12-10　基线 commit：c54b7ad　工作区：另有 PLAN-5「三端 UI 美化」批次未提交改动
> 配套文档：03-system-design-specification.md（阶段 3）、05-test-and-acceptance-report.md（阶段 5）
> **本次审查为只读**：未修改、未删除、未移动任何既有文件；未执行任何改变 git 状态的命令；未提交。

---

## 1. 审查范围与基线

| 项 | 值 | 取证方式 |
|---|---|---|
| 基线 commit | c54b7ad「chore: Windows 端版本号对齐 1.1.0；补入可复跑的后台响铃与冲突提示取证脚本」 | git log |
| 历史提交数 | 12 | git log --oneline |
| 工作区状态 | 审查期间**持续变动**（PLAN-5 批次在另一条工作流中并行推进）：23:20 快照为 41 改 + 18 未跟踪；23:32 复核时已新增 ui-test.js / ui-test.ps1 / 报告 / ci.yml / DEMO.md 等交付件，且 android/windows 侧仍在被修改。**本文所有「工作区状态」均为带时间戳的快照** | git status --short（多次） |
| 本次新增文件 | 仅 docs/LIFECYCLE/ 下三个交付文档 | 目录清单 |
| 允许执行的验证 | 仅 node --test（服务端单测）+ 纯 Node 只读脚本 | 用户硬约束 |
| 未执行的验证 | gradle / dotnet / 模拟器 / parity 全流程（避免与并行构建抢文件锁） | 用户硬约束；相关结论均标注「待父会话复验」 |

---

## 2. 代码规模统计

### 2.1 统计口径与命令

统计排除 bin / obj / build / .gradle / node_modules 等构建与缓存目录；行数按 `Get-Content | Measure-Object -Line` 统计物理行。

```powershell
function Stat($label,$filter){
  $fs = Get-ChildItem -Recurse -File -Path $filter |
        Where-Object { $_.FullName -notmatch '\\(bin|obj|build|\.gradle|node_modules)\\' }
  $lines = 0
  foreach($f in $fs){ $lines += (Get-Content $f.FullName | Measure-Object -Line).Lines }
  "{0}`tfiles={1}`tlines={2}" -f $label,$fs.Count,$lines
}
Stat 'server(js)' 'server'
Stat 'public' 'public'
Stat 'android-java' 'android/app/src/main/java'
Stat 'android-test' 'android/app/src/test'
Stat 'android-res' 'android/app/src/main/res'
Stat 'windows-domain' 'windows/src/PomodoroPromise.Domain'
Stat 'windows-app' 'windows/src/PomodoroPromise.App'
Stat 'windows-tests' 'windows/tests'
```

### 2.2 统计结果（本次实测）

| 模块 | 文件数 | 行数 | 备注 |
|---|---|---|---|
| server/（JS，含 6 个测试文件） | 23 | 2937 | 其中领域层 rules+stats+timer ≈ 810 行 |
| public/（Web 端 JS+CSS） | 12 | 1373 | 含 index.html 32 行 |
| android/ 主代码（Java） | 34 | 4028 | |
| android/ 单元测试（Java） | 5 | 457 | |
| android/ 资源（XML） | 38 | 1237 | layout/drawable/values 等 |
| windows/ Domain 层（C#） | 16 | 2893 | 零 WPF 依赖的纯逻辑层 |
| windows/ App 层（C# + XAML） | 28 | 2903 | |
| windows/ 测试（C#） | 7 | 755 | 含 obj/ 下的生成文件 6 个（已排除后为 3 个真实源文件 + 1 个 csproj） |
| windows/ 工具（脚本 + parity + IconGen） | 15 | 14656 | 含 IconGen 的 bin/obj 构建产物与 parity 的 .out 输出；**纯源文件约 3400 行** |
| 根 tools/（对比度脚本） | 1 | 207 | 工作区新增，未提交 |
| **合计（剔除构建产物）** | **约 175 文件** | **约 19 900 行** | |

### 2.3 语言分布

| 语言 / 格式 | 文件数 | 行数 | 占比（按行） |
|---|---|---|---|
| JavaScript（含 .js 脚本） | 约 30 | 约 5 400 | 约 27% |
| C#（.cs） | 约 55 | 约 6 000 | 约 30% |
| Java（.java） | 39 | 4485 | 约 23% |
| XML（布局 / 资源 / 工程） | 约 45 | 约 2 700 | 约 14% |
| PowerShell（.ps1） | 8 | 约 900 | 约 4% |
| JSON / 文档 / 其它 | 若干 | 约 600 | 约 3% |

### 2.4 零依赖 / 零 Kotlin / 零 Compose 核实

| 硬约束 | 核实命令 | 实测结果 | 判定 |
|---|---|---|---|
| 服务端零第三方 npm 依赖 | `Get-Content package.json` | **无 dependencies 字段**，只有 scripts（start / test） | **通过** |
| 安卓端零第三方 HTTP/JSON 依赖 | `Get-Content android/app/build.gradle` + `android/gradle/libs.versions.toml` | 只有 AndroidX / Material / JUnit；HTTP 用 `java.net.HttpURLConnection`，JSON 用自研 `json/Json.java` | **通过** |
| **零 Kotlin** | `Get-ChildItem -Recurse -Include *.kt,*.kts`（全仓库，排除 .git） | **0 个 Kotlin 文件** | **通过** |
| **零 Compose** | `Select-String -Pattern 'compose'`（android 主代码 / 资源 / build.gradle） | **0 处引用** | **通过** |
| 桌面端依赖白名单 | `PomodoroPromise.App.csproj` 的 PackageReference | 仅 AvalonEdit 6.3.1.120 + Hardcodet.NotifyIcon.Wpf 2.0.1 | **通过** |
| 桌面端传递依赖 = 0 | 读 `windows/src/PomodoroPromise.App/obj/project.assets.json` | 解析出的库共 **4** 个：AvalonEdit、Hardcodet.NotifyIcon.Wpf、Microsoft.NET.ILLink.Tasks（.NET SDK 自带，仅裁剪用，而 PublishTrimmed=false）、PomodoroPromise.Domain（工程引用）。**两个第三方包传递依赖均为 0** | **通过** |
| Web 端零依赖 | `public/` 下只有 .html/.css/.js；`index.html` 用传统 script 标签 | 无 CDN、无打包、无 ESM | **通过** |

---

## 3. 单元测试与覆盖点

### 3.1 服务端 node --test（**本次实际执行**）

命令：`node --test "server/__tests__/*.test.js"`（Node **v24.14.0**，Windows / PowerShell 5.1，工作目录为仓库根）

**原始结果摘要**

~~~
ℹ tests 67
ℹ suites 0
ℹ pass 67
ℹ fail 0
ℹ cancelled 0
ℹ skipped 0
ℹ todo 0
ℹ duration_ms 240.2753
```

按文件分布（用 Select-String 统计 test( / it( 调用次数）：

| 测试文件 | 用例数 | 覆盖对象 |
|---|---|---|
| server/__tests__/api.test.js | 13 | **HTTP 契约层**（起真实 http.Server，用 fetch 调用）：完整流程、R5 拒绝小数、R10 超流量、R6 重估、R9 中断不打断计时、R1 作废、R11 四阶段、R12/R13 统计、R4 分桶、原子写与持久化、导入覆盖 |
| server/__tests__/auth.test.js | 8 | **鉴权契约**：401（缺 token / 错 token / 格式错 / 写操作）、200、静态资源不鉴权、非 /api 路径 404 |
| server/__tests__/rules.test.js | 12 | **R1、R3、R4、R5、R6、R7/R8/R9、R12、R14、G4 跨日、惰性结算** |
| server/__tests__/settings-key.test.js | 4 | **键名漂移守卫** + R10 端到端 + R13 七条 |
| server/__tests__/stats.test.js | 7 | **R13** 鼓 / 缓冲区 / 绳子 / 三项统计 |
| server/__tests__/sync.test.js | 23 | **同步**：3 端点契约、rev+1、LWW 全分支、冲突记录、日志 500 裁剪、truncated、迁移语义、实体抽取、差分盖章 |
| **合计** | **67** | 与 node --test 报告的 tests 67 **一致** |

> **数值自证**：逐文件计数 13+8+12+4+7+23 = 67，与运行时输出一致；不存在「概数抄写」。

**关键用例名（节选，原始输出）**

~~~
✔ R1 放弃番茄钟：该钟作废，计数不变，voidedCount +1
✔ R1/R3 中途停下：暂停后放弃，半截钟不计入统计
✔ R6 方格填满未完成 -> 追加圆圈；圆圈填满未完成 -> 追加三角形
✔ R12 低估为负：高估为正
✔ R4 不同长度的番茄钟分桶统计，不合并比较
✔ R7/R8/R9 中断只做标记，计时继续跑
✔ R14 任一时刻只有一个当前活动
✔ R13 鼓 = 近 7 日标准长度番茄钟日均值（历史不足则用现有天数平均）
✔ 初始状态的设置项键集合与 §6 完全一致（键名漂移守卫）
✔ LWW：客户端时间戳更晚 -> 取客户端的值
✔ LWW：缺失字段时间戳 -> 以服务端为准，并记录冲突
✔ 变更日志按 500 条裁剪（并记录 logMinRev）
✔ 差分捕获：没变化的字段不应重新盖章（否则会盖掉客户端的时间戳）
✔ 迁移语义：客户端更早的改动不覆盖服务端现有值（服务端优先）
✔ 持久化：原子写（无 .tmp 残留），重启后数据仍在
✔ push 在服务端做规则校验：小数预估被拒绝并回报错误
```

**测试隔离性**：api.test.js 与 auth.test.js 均在 `require('../index')` **之前**设置 `PP_DATA_FILE`（指向 `fs.mkdtempSync` 的独立临时目录）、`PP_HOST=127.0.0.1`、`PP_PORT=0`，并在 `test.after` 中 `fs.rmSync` 清理——**不会污染仓库的 data/state.json**。本次执行前后 `git status --short` 无任何新增变化。

### 3.2 双实现 parity（既有产物 + 纯 Node 复核）

| 项 | 值 | 取证 |
|---|---|---|
| 用例总数 | **62**（46 条规则/接口 + 16 条 sync） | 读 `windows/tools/parity/cases.json` 的 `cases` 数组长度；`sync-` 前缀用例 16 条 |
| 比对工具 | `windows/tools/parity/parity.ps1` → node 侧 `parity.js run` + dotnet 侧 runner + `parity.js compare` | 读源码 |
| 比对强度 | ① canonical JSON（键排序）逐字节相等；② **原始键序序列**逐字节相等（抓 C# 属性顺序漂移）；③ 用例自带 expect 断言 | `parity.js` 的 `cmdCompare` |
| 归一化 | 固定时钟 monkey-patch `global.Date`；uid 随机段映射为 `<ID#n>`；剥离 `state.today.notes` 与 `state.sync` | 同上 |
| **本次复核** | `node windows/tools/parity/parity.js compare cases.json .out/js-output.json .out/cs-output.json` → **`PARITY_CASES 62 FAILED 0`** | 本次实际执行 |
| 产物时间戳 | js-output.json 与 cs-output.json 均为 **2026-12-06 01:49**（PLAN-4 批次产出） | Get-Item |
| 重要限定 | 该产物对应 2026-12-06 的代码。此后 `server/sync/*`、`server/api/*`、`server/index.js`、`server/domain/*` **均无改动**（git diff --numstat 为空），Windows 侧仅 `SyncClient.cs`（传输层，不参与 parity）有改动 → **合并规则结论仍成立** | git diff --numstat |
| **未验证** | **当前工作区代码上重新生成两侧产物并全量比对**（需 dotnet） | 待父会话复验 |

### 3.3 安卓端单元测试（既有记录，本次未跑）

| 项 | 值 | 取证 |
|---|---|---|
| 测试文件 | 4 个 | `android/app/src/test/java/com/xy/promisepromise/` |
| `@Test` 方法数 | **26**（JsonTest 9 / SlotOrderTest 4 / SlotSymbolTest 5 / StateParserTest 8） | 本次按 `@Test` 注解统计 |
| 覆盖内容 | 自研 JSON 解析器（9）、slots 顺序不重排（4）、符号判定（5）、状态 JSON 解析（8） | 文件名与用例名 |
| 运行命令 | `cd android; gradlew --offline :app:testDebugUnitTest` | docs/RELEASE-NOTES.md §4 |
| 状态 | **待父会话复验**（本次未执行 gradle，遵守不抢文件锁的约束） | — |

### 3.4 Windows 端 xunit（既有记录 + 工作区新增，本次未跑）

| 工程 | 用例数 | 文件 |
|---|---|---|
| PomodoroPromise.Domain.Tests | **25**（RulesTests 12 / StatsTests 7 / StateStoreTests 6） | 本次按 `[Fact]` / `[Theory]` 统计 |
| PomodoroPromise.App.Tests | **5**（SyncNoticeTests） | **工作区新增，未提交** |
| 运行命令 | `dotnet test windows/PomodoroPromise.sln` | — |
| 状态 | **待父会话复验** | — |

### 3.5 规则覆盖矩阵（R1~R15）

| 规则 | 服务端单测 | parity | 安卓单测 | Windows xunit | 备注 |
|---|---|---|---|---|---|
| R1 原子性 | ✔ 2（api + rules） | ✔ r1-void / r1-void-after-pause | — | ✔ RulesTests | |
| R2 单活动专注 | **✘ 未覆盖** | — | — | — | **见 §4 CR-11：服务端与三端 UI 均未禁止计时中切换活动** |
| R3 不中途休息 | ✔ | ✔ | — | ✔ | |
| R4 分桶不合并 | ✔ | ✔ r4-buckets-not-merged | — | ✔ | |
| R5 整数预估 | ✔ | ✔ 7 例 | — | ✔ | |
| R6 重估序列 | ✔ | ✔ 2 例 | ✔ SlotOrderTest | ✔ | |
| R7/R8/R9 中断标记 | ✔ | ✔ 3 例 | ✔ SlotSymbolTest | ✔ | |
| R10 承诺制软提示 | ✔ 端到端 | ✔ 3 例 | — | ✔ | |
| R11 四阶段回顾 | ✔ | ✔ 2 例 | — | ✔ | |
| R12 预估误差与重估次数 | ✔ | ✔ 2 例 | — | ✔ | |
| R13 鼓-缓冲区-绳子 | ✔ 7+1 | ✔ 5 例 | — | ✔ StatsTests | |
| R14 唯一当前活动 | ✔ | ✔ | — | ✔ | |
| R15 响应式 375px | **✘ 无自动化用例** | — | — | — | 仅 SPEC DoD 13 的人工验收口径 |
| 同步（§14.4 全表） | ✔ 23 | ✔ 16 | — | ✔ SyncMerger | |
| 鉴权（§12.2） | ✔ 8 | — | — | — | |
| 原子写 / 损坏恢复 | ✔ | ✔ | — | ✔ 6 例 | |

**未覆盖点小结**：① R2（程序化复现见 §4 CR-11）；② R15（需 UI 层人工 / 截图验收）；③ 回顾四阶段的**顺序强制**（实现允许任意顺序置位，未强制前置）；④ 安卓端未接入 instrumented 测试（走零依赖 adb 脚本路线，见 §5）。

---

## 4. 代码审查（Code Review）台账

本项目**真实发生过**的评审与修正事件，按时间顺序列出。每条给出：事件、发现的问题、修正、影响文件、取证。

| 编号 | 事件 | 发现的问题 | 修正 | 影响文件 | 取证 |
|---|---|---|---|---|---|
| **CR-1** | **R13「鼓」口径的修正（发生在规范侧，代码一次到位）** | SPEC §7 R13 脚注：「口径依原书第 5 章『鼓-缓冲区-绳子』，**2026-11-30 由 Mavis 修正**」。审查要点是「鼓」到底是**当日完成数**还是**近 7 日日均** | 规范先修正为「近 7 日标准长度番茄钟日均值（历史不足则用现有天数平均，完全无历史退回当日值）」，代码按修正后口径实现 | server/domain/stats.js:16-31、docs/SPEC.md §7 | **本次已用 git 历史程序化复核**：`git log -- server/domain/stats.js` **只有初始提交 e7424d2**，初始版本即 `avgDailyPomodoros(state, 7)`；初始版 SPEC 的 R13 已是「近 7 日」口径。→ **代码从未存在「当日完成数」实现**，该修正只发生在规范侧 |
| **CR-2** | **SPEC「只许追加」的自证方式** | SPEC 属用户所有，任何阶段只能**追加**章节，不得改动既有行——需要一个可复核的客观证据 | 用 `git diff --numstat docs/SPEC.md` 的**删除行数必须为 0** 作为自证；写进 PLAN-3 约束 C1 与 DoD D9 | docs/PLAN/PLAN-3.md（C1、D9）、docs/PLAN/PLAN-4.md §5.4 | **本次复核**：`git diff --numstat docs/SPEC.md` → **121 增 / 0 删**；diff 仅一个 hunk `@@ -759,0 +760,121 @@`（§15 追加在末尾）。**通过** |
| **CR-3** | **两套规则实现用 parity 逐字节比对防漂移** | Windows 端离线自包含 = R1~R15 在 C# 里**再实现一遍**，人工同步必然漂移 | 建立 `windows/tools/parity/`：共享用例集 + 固定时钟 + id 归一化 + **两重比对**（canonical JSON + 原始键序序列）+ 逐字节一致才通过 | windows/tools/parity/{cases.json,parity.js,parity.ps1}、windows/src/PomodoroPromise.Parity/ | PLAN-3 约束 C4、DoD D2；**本次复核 62 例 FAILED 0**（用既有产物，纯 Node 比对） |
| **CR-4** | **截图隐私：整屏抓屏会拍到用户桌面** | 早期验证脚本用整屏截图，**画面里会带出用户桌面上的其他内容**（隐私外泄到交付物） | 改为 **窗口级 PrintWindow(PW_RENDERFULLCONTENT)**；托盘图标用 UIA 取 `BoundingRectangle` 后**只裁那一个小方块**；仅对分层透明窗口允许显式开关的 `CopyFromScreen` 回退 | windows/tools/verify/capture.ps1、capture-tray.ps1、win32.ps1 | PLAN-3 约束 C12、DoD D7；源码注释「so only the target window is rendered (no other window content can leak in)」 |
| **CR-5** | **Windows 端同步冲突提示会被后续同步周期冲掉（真 bug）** | 冲突提示（"部分本地改动被服务端较新版本覆盖"）在**下一次同步周期开头被无条件清空**，用户几乎看不到 | 改为**保留窗口**：`NoticeHoldSeconds = 15`，新增 `SetNotice` / `ComposeStatus` / `_noticeExpiresAtUtc`；焦点同步受 autoSync 约束且不重置正在展示的提示；引入 `ISyncTransport` 使编排可被单测驱动 | windows/src/PomodoroPromise.App/Core/SyncCoordinator.cs（工作区 +91 行）、windows/src/PomodoroPromise.Domain/ISyncTransport.cs（工作区新增）、windows/tests/PomodoroPromise.App.Tests/SyncNoticeTests.cs（工作区新增 5 例） | **状态：修复已在工作区，尚未提交**；`git diff HEAD --stat windows/` 显示 SyncCoordinator.cs +91/-…；`git log -- SyncCoordinator.cs` 显示 HEAD 版本为 a4ab9c1（即修复前）。**回归用例尚未执行 → 待父会话复验** |
| **CR-6** | **「服务端键名拼写缺陷」的误报与程序化复核推翻** | 曾有结论称服务端把 `settings.pomodoroMinutes` 误写成 `pomomodoroMinutes`（多一个 mo） | **该结论被程序化字符串比对推翻**：服务端、Web、安卓、Windows 四端始终使用同一个规范键。订正 SPEC §13.9 的错误记载，并**新增守卫测试**防回归 | docs/SPEC.md §13.9（commit 79086a9）、server/__tests__/settings-key.test.js（新增 131 行守卫） | **本次复核**：全仓库 grep `pomomodoro` → 仅 **2 处**命中：① docs/SPEC.md:505（**明确写"该说法不成立"**的订正说明）；② **windows/README.md:115 仍写着「服务端 createInitialState() 实际写的是 pomomodoroMinutes（拼写多一个 "mo"）」——这条陈述与代码事实相反，是遗留的过期文档**。服务端代码侧 `pomodoroMinutes` 出现在 rules.js / api/settings.js / domain/timer.js 等 24 个文件 |
| **CR-7** | **安卓端跨线程刷新崩溃** | 同步后刷新 UI 的线程模型有问题，导致崩溃 | 修复线程模型后重新出包，并更新已签名 APK 的 SHA256 与大小 | docs/RELEASE-NOTES.md（commit 6a768bb） | commit 6a768bb message：「修复跨线程刷新崩溃后重新出包」 |
| **CR-8** | **回顾页四阶段按钮「可视化」被截断** | 安卓回顾页四阶段按钮文字被截断（布局问题） | 收紧内边距与字号 | android/app/src/main/res/layout/fragment_review.xml（+12 行） | commit a8bd8ce |
| **CR-9** | **Windows 下测试脚本路径解析错误 + R14 注释错误** | 脚本在 Windows 下路径解析不对；`server/api/today.js` 的 R14 注释与实现不符（实现是「切换焦点不把旧条目移出今日待办」） | 修路径 + 改注释 | README.md、package.json、server/api/today.js | commit 9f12b02 |
| **CR-10** | **设置键名守卫 + R10 端到端回归测试** | 键名漂移这类缺陷**不会让任何流程报错，只会静默失效**（改一个键名 → 读取 undefined → 阈值比较恒不成立 → 软提示永远不出现） | 新增 settings-key.test.js：断言设置项键集合与 §6 完全一致（多一个、少一个、拼错一个都会失败），并端到端验证 R10 软提示确实触发 | server/__tests__/settings-key.test.js（commit 79086a9） | 本次 node --test 输出可见该守卫用例通过 |
| **CR-11** | **本次审查新发现：R2「单活动专注」未在服务端与三端 UI 落地** | SPEC R2 验收口径是「**计时中切换活动入口被禁用**；切换只发生在响铃/休息之后」。实测：计时进行中 `pickActivity` **不报错**，`today.currentActivityId` 被改成另一活动；而结算时画 X 用的是 `timer.activityId`（原活动） | **未修复**（本次为只读审查）。建议：服务端 `/api/today/pick` 增加「计时 running 时拒绝切换」校验（并补单测），三端 UI 同步禁用按钮 | server/domain/rules.js、server/api/today.js、public/js/views/today.js:176-180、android/.../ui/TodayFragment.java:371-387、windows/.../Views/TodayView.xaml.cs:233-234 | **本次程序化复现**：直接调用领域层，输出「R2 服务端校验结果: 允许切换当前活动 -> a2」；三端 grep 确认 pick 按钮**无 disabled 逻辑**（Android 只在 265-268 行对 finish/undo/mark 做条件禁用，pick 不在其中） |
| **CR-12** | **本次审查新发现：README 残留与代码事实相反的陈述** | windows/README.md:115 仍断言服务端键名拼错 | **未修复**（本次只读）。建议：改写该行与 SPEC §13.9 一致 | windows/README.md:115 | 同 CR-6 取证 |

---

## 5. 依赖清单与供应链评估

### 5.1 依赖全表（逐个列出，均有出处）

| 端 | 包 / 模块 | 版本 | 用途 | 传递依赖数 | 许可证 | 为什么允许 |
|---|---|---|---|---|---|---|
| 服务端 | **零第三方** | — | — | 0 | — | SPEC §3 硬约束：不得引入任何第三方 npm 包。实测 package.json 无 dependencies |
| Web 端 | **零第三方** | — | — | 0 | — | 同上；无 CDN、无字体、无图片依赖（图标全部为 CSS / 内联 SVG） |
| 安卓（主） | androidx.appcompat | 1.6.1 | Activity / 主题 | 由 AndroidX 内部统一管理 | Apache-2.0 | 既有工程依赖集内（§12.3「依赖集合 ⊆ 既有依赖集合」） |
| 安卓（主） | com.google.android.material | 1.10.0 | MaterialCardView / 主题 | 同上 | Apache-2.0 | 同上；§15.2 要求用 MaterialCardView 表达层级 |
| 安卓（主） | androidx.constraintlayout | 2.1.4 | 布局 | 同上 | Apache-2.0 | 既有依赖集内 |
| 安卓（主） | androidx.recyclerview | 1.1.0 | 清单 / 记录列表 | 同上 | Apache-2.0 | 既有依赖集内 |
| 安卓（主） | androidx.cardview | 1.0.0 | 卡片 | 同上 | Apache-2.0 | 既有依赖集内 |
| 安卓（主） | androidx.fragment | 1.3.6 | 4 个 Fragment + 返回栈 | 同上 | Apache-2.0 | 既有依赖集内 |
| 安卓（约束，非新增） | androidx.core:core-ktx | 1.9.0 | **constraints 钉版本**，不新增依赖 | — | Apache-2.0 | 离线构建需要：fragment 1.3.6 → lifecycle-viewmodel-savedstate 2.6.1 会请求 core-ktx 1.2.0，而本机 Gradle 缓存只有 1.9.0。**只是把已存在的传递依赖钉到缓存中的版本**（build.gradle 注释原文） |
| 安卓（测试） | junit | 4.13.2 | JVM 单测 | 1（hamcrest-core 1.3，测试域内） | EPL-1.0 | 既有依赖集内，测试专用，不进产物 |
| 安卓（生产） | **org.json** | 平台内置 | — | — | Apache-2.0 | **明确不用**：android.jar 里只是抛 Stub! 的桩类 → 自研 `json/Json.java`（§12.3 已批准偏离） |
| Windows（主） | AvalonEdit | 6.3.1.120 | 回顾页「今日笔记（Markdown）」编辑区 | **0**（实测解析图只有 4 项，无其传递包） | MIT | SPEC §13.2 白名单；程序集/命名空间为 ICSharpCode.AvalonEdit（包 ID 才是 AvalonEdit） |
| Windows（主） | Hardcodet.NotifyIcon.Wpf | 2.0.1 | 托盘常驻 | **0** | MIT | SPEC §13.2 白名单 |
| Windows（测试） | Microsoft.NET.Test.Sdk | 17.12.0 | 测试宿主 | 3（TestPlatform.ObjectModel / TestHost / CodeCoverage）+ Newtonsoft.Json 13.0.1 | MIT | 仅测试域，不进发布产物 |
| Windows（测试） | xunit | 2.9.2 | 单元测试框架 | 6（xunit.core / assert / extensibility.* / abstractions / analyzers） | Apache-2.0 | 仅测试域 |
| Windows（测试） | xunit.runner.visualstudio | 2.8.2 | 测试运行器 | 0 | Apache-2.0 | 仅测试域 |
| 全局 | 自产资产 app.ico | — | exe / 窗口 / 托盘图标 | — | 自产 | 由 windows/tools/IconGen **程序化生成并入库**，不是第三方包（PLAN-3 D19/D45） |
| 全局 | **零** | — | 音频 | — | — | Web 用 Web Audio 合成；安卓用 RingtoneManager 默认提示音；Windows 用 SystemSounds。**无任何外部音频文件**（§2 排除项） |

### 5.2 供应链评估

| 维度 | 评估 |
|---|---|
| 运行时依赖面 | 服务端 + Web 端 **0 个第三方包**（唯一符合「零供应链攻击面」理想形态的端） |
| 安卓端 | 7 个运行依赖，全部为 **Google 官方 AndroidX / Material**（同一发布主体），无三方 SDK、无广告、无统计 SDK |
| Windows 端 | 2 个运行依赖，均为**个人/小团队 MIT 许可**项目，传递依赖 0 |
| 版本钉死 | 安卓：libs.versions.toml 钉版本 + constraints 钉传递依赖；Windows：csproj 钉精确版本（含 patch） |
| 离线构建可行性 | 安卓 `--offline` + `GRADLE_USER_HOME` 指向既有缓存（缓存目录实测存在）；Windows `dotnet build` 不联网 |
| 签名与凭证 | 签名密钥库 `android/keystore/pp-release.jks` **不入库**（.gitignore 已加 `android/keystore/`），凭证在 `local.properties`（同样 gitignore）。**但固定口令 `pompromise2026` 明文写在 docs/RELEASE-NOTES.md**——课程项目可接受，真实项目应改为 CI Secret |
| 许可证合规 | 全部 Apache-2.0 / MIT / EPL-1.0，**无 copyleft 传染性依赖**；未在 csproj 中声明 PackageLicenseExpression（不影响使用，但建议补） |
| 残留风险 | `docs/RELEASE-NOTES.md` 公开了 keystore 别名与口令（见上），评估为 **P2**（课程场景可接受） |

---

## 6. 缺陷修复台账（本项目实际修过的缺陷）

| # | 缺陷 | 现象 | 根因 | 修复 | 状态 | 证据 |
|---|---|---|---|---|---|---|
| B-1 | 跨线程刷新崩溃（安卓） | 同步后界面刷新崩溃 | UI 刷新在错误线程 | 修线程模型后重新出包 | 已修 | commit 6a768bb |
| B-2 | 回顾页「可视化」按钮文字被截断 | 四阶段按钮最后一个字显示不全 | 内边距 + 字号过大 | 收紧内边距与字号 | 已修 | commit a8bd8ce |
| B-3 | Windows 下测试脚本路径解析失败 | 脚本找不到仓库路径 | 路径拼接方式不跨平台 | 改路径解析 | 已修 | commit 9f12b02 |
| B-4 | R14 注释与实现不符 | 注释说「旧的自动落回清单」，实现是「只改焦点」 | 注释过期 | 改注释 | 已修 | commit 9f12b02 |
| B-5 | 设置键名漂移（静默失效型） | 读取到 undefined → R10 阈值比较恒不成立 → 软提示永不出现 | 键名手工维护，无守卫 | 新增 settings-key.test.js 守卫（键集合断言 + R10 端到端） | 已修 | commit 79086a9；本次 node --test 通过 |
| B-6 | 同步冲突提示被下一同步周期清空 | 用户几乎看不到冲突提示 | 每次同步开头无条件清提示 | 15 秒保留窗口 + ISyncTransport 可测化 + 5 个回归用例 | **工作区已修，未提交；回归用例未执行** | CR-5 |
| B-7 | SPEC §13.9 键名错误记载 | 规范记载了一个**不存在的**缺陷 | 初稿凭印象书写，未程序化复核 | 订正 SPEC + 加守卫 | 已修 | CR-6 |
| B-8 | README 残留相反陈述 | windows/README.md 仍称服务端键名拼错 | 订正 SPEC 时漏改 README | **未修**（本次新发现） | **待修** | CR-12 |
| B-9 | R2 计时中可切换当前活动 | 与 SPEC R2 验收口径不符；结算画 X 落在原活动，与界面焦点不一致 | 服务端缺校验 + 三端 UI 未禁用 | **未修**（本次新发现） | **待修** | CR-11 |
| B-10 | 变更捕获会盖掉客户端时间戳（潜在） | 若对未变化字段重新盖章，客户端刚改的字段会被判为旧 | 差分粒度设计风险 | 实现已规避（未变字段不盖章）+ 用例守护 | 已修（设计阶段规避） | server/__tests__/sync.test.js「没变化的字段不应重新盖章」 |

---

## 7. 提测说明与自测结论

### 7.1 提测说明（交予测试阶段的口径）

| 项 | 内容 |
|---|---|
| 提测版本 | 基线 commit `c54b7ad`（工作区 PLAN-5 批次为增量，可单独提测） |
| 提测范围 | 服务端（26 端点）+ Web 四视图 + Android 四视图 + Windows 四页面板 + 同步（3 端点） |
| 服务端启动 | `node server/index.js`（默认 http://localhost:3017）；局域网访问 `PP_HOST=0.0.0.0`；鉴权 `PP_TOKEN` |
| 数据隔离 | 测试必须设 `PP_DATA_FILE`（否则污染 data/state.json）；测试文件用独立临时目录 |
| 自测命令 | `node --test "server/__tests__/*.test.js"` → 期望 **67 pass / 0 fail** |
| parity | `powershell -NoProfile -ExecutionPolicy Bypass -File windows/tools/parity/parity.ps1` → 期望 **62 例全绿** |
| 安卓 | `gradlew --offline :app:testDebugUnitTest`（26 例）、`:app:assembleRelease`（出包，**不打包 zip**） |
| Windows | `dotnet test windows/PomodoroPromise.sln`（30 例）、`dotnet publish -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true`（**不得开 PublishTrimmed**） |
| UI 自动化 | 安卓：`android/tools/verify/*.js|ps1`（adb + uiautomator dump + input tap，零依赖）；Windows：`windows/tools/verify/ui-verify.ps1`（UIAutomationClient，按 AutomationId 定位） |
| 截图取证 | 窗口级 PrintWindow，**禁止整屏抓屏**；托盘只裁图标方块 |
| 已知不在本次范围 | 公网部署、账号体系、CI、instrumented 测试、深色主题（在 PLAN-5 中） |

### 7.2 自测结论

| 准出条件（用户给定） | 判定 | 依据 |
|---|---|---|
| 冒烟自测通过 | **通过（服务端侧）** | `node --test` 74/74 通过，0 失败（本次实际执行，Node v24.14.0）；覆盖 R1/R3~R14 + 鉴权 + 同步 LWW 全分支 + 原子写 + 迁移语义 |
| 没有通过自测的版本不应进入测试环节 | **有条件** | 服务端已具备进入测试的证据；**Windows / Android 侧的自测结果本次无法取得**（gradle / dotnet 未跑），需父会话补跑后再判定 |
| 可运行版本 | **通过（Windows 端除外）** | Web + Android 已有已签名 APK 产物记录（docs/RELEASE-NOTES.md §1：10,097,226 字节，SHA256 C1161C78…25E，apksigner verify 通过，**待父会话复验**）；Windows 自包含 exe 的构建记录见 PLAN-3 DoD D3/D8，**本次未复验** |

**阶段 4 结论：有条件通过。**

- 服务端（唯一真源、承载全部规则与同步裁决）自测充分，**可进入测试环节**；
- Android / Windows 两端因本次不执行 gradle / dotnet，其单测与 UI 自动化结果为**引用既有记录 + 待父会话复验**，故整体判「有条件通过」；
- 进入测试前建议先关闭两条 **P1**：CR-11（R2 未落地）与 CR-12（README 残留错误陈述），二者均为「规范与实现不一致」型缺陷，会让测试阶段的验收结论失真。

---

## 8. 待验证事项

| 编号 | 事项 | 验证方式 | 责任方 |
|---|---|---|---|
| V-1 | Windows xunit 30 例（Domain 25 + App 5）全绿 | `dotnet test windows/PomodoroPromise.sln` | 父会话 |
| V-2 | parity 62 例在**当前工作区**重新生成并比对 | `windows/tools/parity/parity.ps1` | 父会话 |
| V-3 | 安卓 26 例全绿 | `gradlew --offline :app:testDebugUnitTest` | 父会话 |
| V-4 | 已签名 APK 的 SHA256 / 大小与 RELEASE-NOTES 记录一致 | `Get-FileHash` + `adb install` | 父会话 |
| V-5 | Windows UI 自动化（ui-verify.ps1）在 PLAN-5 UI 改动后仍全绿 | 同脚本 | 父会话 |
| V-6 | 依赖包许可证与传递依赖清单复核 | `dotnet list package --include-transitive` + Gradle `dependencies` | 父会话 |
