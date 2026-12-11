# 02 · 需求规格说明书（SRS）

> **软件生命周期 阶段 2 —— 需求分析**
> 文档编号：docs/LIFECYCLE/02-requirements-specification.md
> 编制日期：2026-12-10
> 上游规范：docs/SPEC.md §0~§15（**只读引用，未作任何修改**）
> 上游文档：docs/LIFECYCLE/01-project-charter-and-feasibility.md（阶段 1）
> 下游消费者：docs/LIFECYCLE/03-*（系统设计）、04-*（编码与开发）、05-*（测试与验收）
> 作者角色：软件项目顾问（阶段 2 责任范围）

---

## 0. 阅读说明

### 0.1 本文档解决什么问题

软件生命周期最容易被跳过、也最容易在测试阶段引发扯皮的一环，就是需求分析。本文档的目标是把 SPEC 里的**规则叙述**转成**可判定、可追溯、可测**的需求条目，并诚实地指出：

1. 哪些需求**已经实现并有验证手段**；
2. 哪些需求**实现了但与 SPEC 记载不一致**；
3. 哪些需求**实现缺失**；
4. 哪些需求 **SPEC 未写但项目实际已具备**（应补规范）；
5. 哪些需求 **应有而未具备**（应补实现或补规范）。

### 0.2 证据口径（与阶段 1 文档一致）

**【实测】** 本轮亲自执行或读源码确认 ｜ **【文档】** SPEC / PLAN / RELEASE-NOTES 记载，本轮未复现 ｜ **【待验证】** 受约束未能核实，已写明验证方法。

### 0.3 本轮实际执行的验证

| 命令 | 结果 |
|---|---|
| node --test "server/__tests__/*.test.js" | **tests 67 / pass 67 / fail 0 / skipped 0** |
| node tools/contrast-check.js | 18 项全通过；token 不一致 0 项 |
| 源码统计 | server 17 文件 2 197 行；public 13 文件 1 615 行；android 35 Java + 38 res；windows/src 45 文件 6 933 行 |
| 测试统计 | parity 62 例（46 + 16）；Windows xunit 25 个 Fact；Android 26 个 Test；**androidTest 目录不存在**；复核时新增 App.Tests 5 个 Fact（见 §0.4） |

**未执行（约束）**：gradle 构建、dotnet 构建与测试、parity 比对、安卓模拟器验证。

### 0.4 交付复核记录（2026-12-10 晚）

本文 §3~§7 的结论基于 **2026-12-10 白天的一次工作区快照**。在本文落盘前后，同一工作区的并行 UI 美化工作流继续推进并提交了若干改动，导致部分缺失结论 **在复核时已不成立**。为避免按过期结论行动，本节记录复核结果，相关条目的状态已就地标注。

| 复核项 | 首轮快照结论 | 复核结论（2026-12-10 晚） | 证据 |
|---|---|---|---|
| SY-15 / UI-20 冲突提示驻留（Windows） | 未实现（每周期开头无条件清空提示） | **已实现** | windows/src/PomodoroPromise.App/Core/SyncCoordinator.cs:21 NoticeHoldSeconds = 15、:36 _noticeExpiresAtUtc、:162 noticeActive 判定、:173-174 |
| SY-15 / UI-20 冲突提示驻留（安卓） | Toast.LENGTH_LONG，约 3.5 秒 | **仍未修复** | android/.../ui/TodayFragment.java:222-223 仍走 toast()；:553-556 |
| SY-15 / UI-20 配套自动化测试 | 无 App 层测试工程 | **已实现**（5 个 xunit 用例） | windows/tests/PomodoroPromise.App.Tests/SyncNoticeTests.cs：ConflictNotice_SurvivesNextSyncCycle、ConflictNotice_FallsBackToNormalAfterWindow、FocusSync_RespectsAutoSyncSwitch、FocusSync_RunsWhenAutoSyncEnabled、NoPendingChange_DoesNotPush |
| SY-13 可注入传输层 | 无 ISyncTransport | **已实现** | windows/src/PomodoroPromise.Domain/ISyncTransport.cs（新增未跟踪） |
| G-13 工程化证据链 | 无 CI、无 README 架构图、无 DEMO、无 App 层测试 | **已闭环** | .github/workflows/ci.yml（5 个 job：服务端单测 / parity / 安卓单测与构建 / Windows 构建与 xunit / 对比度实测）；README.md 360 行含 mermaid（第 236 行起）；docs/DEMO.md；android/tools/verify/ui-test.js 与 ui-test.ps1 |
| R2 计时中切换活动守卫 | 四端全缺 | **仍未修复** | server/domain/rules.js:129 pickActivity 无 timer 守卫；server/ 与 public/ 未被并行工作流改动 |
| G-02 离线改标题不级联 | 服务端不级联 | **仍未修复** | server/sync/entities.js 的 activity 分支只写 state.activityList |
| D-1 ~ D-4 规范与实现不符 | 4 处 | **仍为 4 处**（本次复核未改变 server/ 与 docs/SPEC.md 的相关部分） | 见阶段 1 文档 §4.4.1 |

> **复核结论**：SY-15 与 UI-20 由未达标降为 **部分达标**（Windows 侧闭环、安卓侧未闭环）；G-13 关闭；G-01、G-02 **仍然开放**，是阶段 5 的阻断项。
> **本次复核未运行任何构建命令**，新增的 xunit 用例与 CI 配置 **未在本机执行**，其 PASS 状态为【待验证】。
> （CI 侧已于 2026-12-11 在真实 runner 实跑全绿，见 §G-13 与 P0-5 行。）

---

## 1. 需求编号体系与追溯规则

### 1.1 编号规则

| 前缀 | 类别 | 含义 | 编号示例 |
|---|---|---|---|
| **R** | 规则类 | 来自《番茄工作法图解》的行为规则，**沿用 SPEC §7 既有 R1~R15，编号与含义一字不改** | R1 |
| **UI** | 界面类 | 视觉、布局、交互、无障碍呈现 | UI-01 |
| **SY** | 同步类 | 对应 SPEC §14 同步机制 | SY-01 |
| **EN** | 工程类 | 构建、依赖、发布、持久化、代码规范 | EN-01 |
| **NF** | 非功能类 | 性能、可靠性、可用性、可访问性、兼容性、安全、可维护性 | NF-01 |
| **AC** | 验收标准 | 挂在某条需求下的可判定判据，编号 = 需求号 + 序号 | AC-R1-1 |
| **G** | 需求缺口 | 本次审查新发现、SPEC 未记载的问题 | G-01 |

### 1.2 追溯规则（双向）

- **正向**：需求编号 → SPEC 章节 → 实现位置（文件 / 类 / 函数）→ 验证手段（测试文件 / verify 脚本）→ 当前状态。
- **反向**：SPEC 章节 → 本文档需求编号 → 实现位置。**SPEC 的每一节都必须在 §5 矩阵中至少出现一次**；未出现的章节视为"不产生需求"，需在 §5 表尾显式声明。

### 1.3 优先级（MoSCoW）

| 记号 | 含义 | 判定标准 |
|---|---|---|
| **Must** | 缺失即项目不成立 | 违反 SPEC 硬约束；或核心四件套不可用；或规则语义错误 |
| **Should** | 缺失影响质量但不阻断交付 | 可用性、可维护性、体验类 |
| **Could** | 有余力再做 | 锦上添花 |
| **Won't** | 本期明确不做 | 已登记于 SPEC §2 / §13.7 / §14.14 / §15.9；**本条目与"遗漏"无关** |

---

## 2. 用户故事与优先级

> 格式：As a … I want … so that … ｜ 验收标准指向 §3 对应编号。

### 2.1 Web 端（首版形态）

| 故事号 | 用户故事 | 优先级 | 端 | 验收标准 |
|---|---|---|---|---|
| US-W01 | As a 番茄工作法实践者, I want 把要做的事写成完成后的状态并预估需要几个番茄钟, so that 我能在承诺前看清工作量 | Must | Web | AC-R5-1, AC-R5-2 |
| US-W02 | As a 实践者, I want 从活动清单里挑选今天要做的并提交为今日承诺, so that 今天只有少数几件事 | Must | Web | AC-R10-1 |
| US-W03 | As a 实践者, I want 启动一个 25 分钟番茄钟并看到环形进度与倒计时, so that 我能在不盯着钟的情况下保持专注 | Must | Web | AC-UI-03-1 |
| US-W04 | As a 实践者, I want 中途被打断时可以记一笔并让当前钟继续跑, so that 我不因记录而惩罚自己 | Must | Web | AC-R7-1, AC-R8-1, AC-R9-1 |
| US-W05 | As a 实践者, I want 记一个外部中断并把它落到清单里标 U, so that 突发事项不会凭空消失 | Must | Web | AC-R8-1 |
| US-W06 | As a 实践者, I want 每天结束时走完回顾四步并留下记录, so that 我能看到自己的预估误差 | Must | Web | AC-R11-1, AC-R12-1 |
| US-W07 | As a 实践者, I want 看到鼓、缓冲区与绳子三个数值, so that 我知道该多承诺还是少承诺 | Must | Web | AC-R13-1 |
| US-W08 | As a 实践者, I want 关闭浏览器再打开数据还在, so that 我的记录是可靠的 | Must | Web | AC-EN-03-1 |
| US-W09 | As a 实践者, I want 在手机上也能完成全部核心操作, so that 我在通勤路上也能用 | Should | Web | AC-R15-1 |
| US-W10 | As a 谨慎的用户, I want 给本地服务加一个访问令牌, so that 局域网里别人不能改我的数据 | Should | Web | AC-SY-19-1, AC-NF-06-1 |
| US-W11 | As a 实践者, I want 用空格开始或暂停、用 Esc 放弃, so that 不用低头看屏幕 | Should | Web | AC-UI-05-1 |

### 2.2 安卓端

| 故事号 | 用户故事 | 优先级 | 端 | 验收标准 |
|---|---|---|---|---|
| US-A01 | As a 手机用户, I want 打开 App 就能看到今天并直接开始计时, so that 启动成本足够低 | Must | Android | AC-UI-01-1, AC-R1-1 |
| US-A02 | As a 手机用户, I want 把 App 切到后台后仍然能在到点时收到通知与响铃, so that 锁屏时也不会错过番茄钟结束 | Must | Android | AC-UI-18-1, AC-UI-18-2 |
| US-A03 | As a 手机用户, I want 计时以服务端时间为准, so that 改手机时间也不会让钟跑偏 | Must | Android | AC-SY-01-2 |
| US-A04 | As a 手机用户, I want 在地铁里也能改个设置或活动标题, so that 离线时不至于什么都做不了 | Should | Android | AC-SY-09-1, AC-SY-08-1 |
| US-A05 | As a 手机用户, I want 离线时明确知道哪些操作不可用以及为什么, so that 我不会以为是 App 坏了 | Must | Android | AC-SY-09-2, AC-NF-03-2 |
| US-A06 | As a 手机用户, I want 电脑上改的东西在我手机上自动出现, so that 两端不用来回手点 | Must | Android | AC-SY-11-1, AC-SY-18-2 |
| US-A07 | As a 手机用户, I want 我的改动被服务端覆盖时明确看到提示, so that 我知道哪些改动没生效 | Must | Android | AC-SY-15-1 |
| US-A08 | As a 视障用户, I want 屏幕朗读器念出剩余时间与格数, so that 我能独立使用计时器 | Should | Android | AC-NF-04-3 |
| US-A09 | As a 系统深色模式用户, I want App 自动切深色, so that 夜里不刺眼 | Should | Android | AC-UI-11-1 |
| US-A10 | As a 首次使用者, I want 看到图形化空状态与一个能直接点的按钮, so that 知道第一步做什么 | Should | Android | AC-UI-07-2 |

### 2.3 Windows 桌面端

| 故事号 | 用户故事 | 优先级 | 端 | 验收标准 |
|---|---|---|---|---|
| US-D01 | As a 桌面用户, I want 装上就能用、不依赖服务端, so that 断网也能记我的番茄钟 | Must | Windows | AC-EN-11-1, AC-SY-13-3 |
| US-D02 | As a 桌面用户, I want 悬浮小窗一直挂在屏幕边缘并显示剩余时间, so that 切到别的窗口也看得到 | Must | Windows | AC-UI-16-1, AC-UI-16-2 |
| US-D03 | As a 桌面用户, I want 托盘常驻且 Explorer 重启后能恢复, so that 程序不会莫名消失 | Must | Windows | AC-UI-17-1, AC-UI-17-2 |
| US-D04 | As a 桌面用户, I want 电脑上记的东西和手机自动互通, so that 两台设备不用重复记录 | Must | Windows | AC-SY-14-1, AC-SY-18-1 |
| US-D05 | As a 桌面用户, I want 本地改动被覆盖时提示能停留足够久, so that 我来得及看清 | Must | Windows | AC-SY-15-1, AC-SY-15-2 |
| US-D06 | As a 键盘用户, I want 能用 Tab 和 Enter 完成全部操作, so that 不必依赖鼠标 | Should | Windows | AC-NF-04-4 |
| US-D07 | As a 桌面用户, I want 在回顾页写今日笔记（Markdown）, so that 每天能留下想法 | Should | Windows | AC-UI-19-1 |
| US-D08 | As a 桌面用户, I want 主题能跟随系统或手动切换, so that 白天夜里都合适 | Should | Windows | AC-UI-11-2 |
| US-D09 | As a 桌面用户, I want 同一天在两端记的数据口径完全一致, so that 统计不会因端而异 | Must | Windows | AC-SY-16-1, AC-EN-12-1 |

### 2.4 服务端

| 故事号 | 用户故事 | 优先级 | 端 | 验收标准 |
|---|---|---|---|---|
| US-S01 | As a 客户端, I want 每次写操作都返回完整新状态, so that 我不需要自己算增量 | Must | 服务端 | AC-EN-04-1 |
| US-S02 | As a 客户端, I want 规则判定只发生在服务端一处, so that 三端行为必然一致 | Must | 服务端 | AC-SY-01-1 |
| US-S03 | As a 同步中枢, I want 任何写入都留下变更日志, so that 客户端能增量拉取 | Must | 服务端 | AC-SY-06-1, AC-SY-07-1 |
| US-S04 | As a 同步中枢, I want 冲突被记录但不阻塞同步, so that 一次冲突不会卡死两端 | Must | 服务端 | AC-SY-03-3 |
| US-S05 | As a 运维者, I want 服务端配置全部走环境变量, so that 换机器不用改代码 | Must | 服务端 | AC-EN-15-1 |
| US-S06 | As a 开发者, I want 核心规则有可执行断言, so that 改动破坏规则时会立刻失败 | Must | 服务端 | AC-EN-13-1 |

### 2.5 明确不做（Won't）—— 与阶段 1 文档 §2.3 一致

Won't 不在本文档展开需求，只登记来源，供阶段 5 验收时做"不得出现"式检查：OOS-01 ~ OOS-14（见阶段 1 文档 §2.3）。

---

## 3. 功能需求与验收标准

> **验收标准的写法纪律**：
> 1. 每条 AC 必须**可观察**（有明确的界面元素、API 字段、文件内容或命令输出）；
> 2. 每条 AC 必须**可判定**（二值结论：通过 / 不通过）；
> 3. 禁止"运行正常""体验良好""性能尚可""基本可用"这类不可测表述；
> 4. 凡需要人工判定的，必须写清**谁在什么环境下看什么**。

### 3.1 规则类需求（R1~R15，来源 SPEC §7）

---

#### R1 原子性
- **来源**：SPEC §7 R1（原书第 4 章「原子性」）｜**端**：服务端（权威）+ 三端 UI ｜**优先级**：Must
- **需求描述**：番茄钟一旦被打断或主动放弃，该钟作废，不计入任何统计，必须重新开始一个完整钟。
- **验收标准**：
  - **AC-R1-1**：对一个 running 的 focus 钟调用 POST /api/timer/stop {"reason":"void"}。*判定方法*：调用前后各 GET 一次 /api/state，比对 JSON 字段。*期望结果*：today.pomodorosCompleted **不变**；timer.voidedCount **恰好 +1**；today.pomodorosByMinutes **未新增任何键**；timer.status = idle。
  - **AC-R1-2**：pause 之后再 stop。*期望结果*：与 AC-R1-1 相同（暂停不改变作废语义）。
  - **AC-R1-3**：三端 UI 放弃后。*期望结果*：当前页出现可识别的"该番茄钟已作废"提示；回顾页当日番茄数**不增加**。
- **实现位置**：server/domain/timer.js:62 stopTimer（并在 :88 settleIfDue 前做惰性结算）；windows/src/PomodoroPromise.Domain/TimerEngine.cs:144 StopTimer
- **验证手段**：server/__tests__/rules.test.js；parity 用例 r1-void、r1-void-after-pause、r1-running-timer-state
- **状态**：已实现【实测：67 个单测全绿】

#### R2 单活动专注
- **来源**：SPEC §7 R2（原书第 3 章）｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：一个番茄钟内不切换活动；提前完成则用剩余时间做过度学习，不切换。
- **验收标准**：
  - **AC-R2-1**：计时进行中，"设为当前活动"入口。*判定方法*：在 Web（今日页）、安卓（今日页）、Windows（今日页）各启动一个番茄钟，查看对应条目上的"设为当前活动"控件状态。*期望结果*：该控件**不可用 / 置灰 / 不可点**，并给出说明文案。
  - **AC-R2-2**：计时进行中，服务端调用 POST /api/today/pick。*判定方法*：直接调用接口。*期望结果*：返回 400 与可识别的错误信息，today.currentActivityId **保持不变**。
  - **AC-R2-3**：响铃或进入休息后，切换活动。*期望结果*：允许切换，today.currentActivityId 更新为新活动。
- **实现位置**：server/domain/rules.js:129 pickActivity；windows/.../Rules.cs:306 PickActivity；public/js/views/today.js:176-180；android/.../ui/TodayFragment.java:371-387；windows/.../Views/TodayView.xaml.cs:233
- **验证手段**：parity 用例 r14-pick-single-current（仅覆盖 R14 唯一性，**未覆盖 R2 计时中守卫**）
- **状态**：**未实现**。服务端与 C# 的 pickActivity 均**只检查在今日待办中与已完成**，**不检查 timer.status**；三端 UI 的 pick 按钮在计时中**未禁用**。详见 §6 缺口 G-01【实测】

#### R3 不中途休息
- **来源**：SPEC §7 R3 ｜**端**：服务端 ｜**优先级**：Must
- **需求描述**：番茄钟中途停下即作废，不把半截钟计入统计。
- **验收标准**：
  - **AC-R3-1**：查询 records 中任一行。*判定方法*：GET /api/records。*期望结果*：不存在"小于完整长度"的 focus 记录；pomodorosByMinutes 中只出现完整长度键（25 / 40 等）。
  - **AC-R3-2**：pause 后长时间不 resume 再 stop。*期望结果*：同 AC-R1-2（作废、计数不变）。
- **实现位置**：server/domain/timer.js:88 settleIfDue / :96 settle（只有 endsAt 到期才计入）
- **验证手段**：server/__tests__/rules.test.js；parity 用例 lazy-settle
- **状态**：已实现【实测】

#### R4 计数口径（按长度分桶）
- **来源**：SPEC §7 R4 ｜**端**：服务端 ｜**优先级**：Must
- **需求描述**：完成的番茄钟数 = 完整走完的钟数；不同长度分桶统计，不合并比较。
- **验收标准**：
  - **AC-R4-1**：先完成一个 25 分钟 focus，再完成一个 40 分钟 transaction。*判定方法*：强制时间流逝后结算。*期望结果*：today.pomodorosByMinutes["25"] = 1，today.pomodorosByMinutes["40"] = 1，**today.pomodorosCompleted = 1**（只计标准长度）。
- **实现位置**：server/domain/timer.js:96 settle（按 timer.minutes 分桶）
- **验证手段**：parity 用例 r4-buckets-not-merged
- **状态**：已实现【实测】

#### R5 预估单位
- **来源**：SPEC §7 R5 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：预估只能是整数个番茄钟；小于 1 记为 0；大于 7 必须拆分（UI 强提示）。
- **验收标准**：
  - **AC-R5-1**：POST /api/activities {"estimate":1.5}。*期望结果*：400，错误文案明确指出"必须是整数个番茄钟，不能用小数"。
  - **AC-R5-2**：POST /api/activities {"estimate":0}。*期望结果*：200，创建成功且 estimate = 0。
  - **AC-R5-3**：POST /api/activities {"estimate":8}。*期望结果*：200 成功，但响应中的 warnings 含"建议拆分成多个活动"的提示文本。
  - **AC-R5-4**：三端清单页新增活动时输入小数。*期望结果*：输入框拒绝该值或提交前给出同义提示。
- **实现位置**：server/domain/rules.js:70 validateEstimate；server/api/activities.js:70 warningsFor（>7 提示）；服务端硬上限 99（未在 SPEC 登记，见 G-06）
- **验证手段**：parity 用例 r5-validate-zero / -three / -string / -fraction-rejected / -negative-rejected / -too-large-rejected / -nonnumber-rejected；server/__tests__/rules.test.js
- **状态**：已实现【实测】（"上限 99"为实现事实，SPEC 未登记）

#### R6 重估序列
- **来源**：SPEC §7 R6 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：方格填满未完成 → 追加圆圈；圆圈填满仍未完成 → 追加三角形；三角形仍不够 → 提示拆分活动。
- **验收标准**：
  - **AC-R6-1**：某活动预估 3 格且全部填满后仍未完成。*期望结果*：slots 长度由 3 增至 5，新增 2 个 kind = circle；reestimateLevel = 1。
  - **AC-R6-2**：圆圈也填满仍未完成。*期望结果*：新增 kind = triangle，reestimateLevel = 2。
  - **AC-R6-3**：三角形仍不够。*期望结果*：needsSplit = true，且 UI 出现"建议拆分活动"文案。
  - **AC-R6-4**：三端渲染。*期望结果*：方格 / 圆圈 / 三角形按 slots 数组**原顺序**排列，不自行重排。
- **实现位置**：server/domain/rules.js:213 drawX、:235 markNeedsReestimate、:248 applyReestimate；public/js/symbols.js:13 slotNode / :27 slotsRow；android/.../ui/SlotsView.java；windows/.../Controls/SlotView.cs
- **验证手段**：parity 用例 r6-reestimate-first-tier / r6-reestimate-needs-split / r6-reestimate-count-not-one；android SlotOrderTest.java（4 个用例）、SlotSymbolTest.java（5 个用例）
- **状态**：已实现【实测】

#### R7 内部中断标记
- **来源**：SPEC §7 R7 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：内部中断记撇号，并把该事项写入"计划外紧急"或活动清单（标 U）。
- **验收标准**：
  - **AC-R7-1**：POST /api/today/mark {"type":"internal","title":"打电话订票","place":"today"}。*期望结果*：对应承诺条目 internalMarks 长度 +1；today.unplannedUrgent 长度 +1；条目标题右侧显示撇号。
  - **AC-R7-2**：place = list。*期望结果*：activityList 长度 +1 且该条目 unplanned = true。
- **实现位置**：server/domain/rules.js:138 markInterruption；public/js/symbols.js:34 marksRow；android TodayFragment.java:518
- **验证手段**：parity 用例 r7-internal-mark
- **状态**：已实现【实测】

#### R8 外部中断标记
- **来源**：SPEC §7 R8 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：外部中断记减号，并同样落库。
- **验收标准**：
  - **AC-R8-1**：POST /api/today/mark {"type":"external",...,"place":"list"}。*期望结果*：externalMarks 长度 +1；activityList 长度 +1 且 unplanned = true；条目标题右侧显示减号。
- **实现位置**：server/domain/rules.js:138 markInterruption（type = external 分支）
- **验证手段**：parity 用例 r8-external-mark
- **状态**：已实现【实测】

#### R9 中断不打断计时
- **来源**：SPEC §7 R9 ｜**端**：服务端 ｜**优先级**：Must
- **需求描述**：内部或外部中断只做标记，当前钟继续跑。
- **验收标准**：
  - **AC-R9-1**：计时中调用 /api/today/mark，随后 GET /api/timer/state。*期望结果*：status 仍为 running，remainingSeconds **与标记前一致**，endsAt 未变。
- **实现位置**：server/domain/rules.js:138 markInterruption（不触碰 timer）
- **验证手段**：parity 用例 r9-mark-does-not-stop-timer
- **状态**：已实现【实测】

#### R10 承诺制
- **来源**：SPEC §7 R10 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：今日待办由用户从活动清单挑选；预估总和超过"番茄钟日流量"时给软提示，不阻断。
- **验收标准**：
  - **AC-R10-1**：POST /api/today/commit {"activityIds":["a_1","a_2"]}。*期望结果*：today.committed 长度 = 2；每个条目的 slots 长度 = 对应活动的 estimate；被选活动的 committedOn = 今日日期。
  - **AC-R10-2**：重复提交同一批活动（已有进度）。*期望结果*：**已完成格数不丢失**（slots[0].filled 仍为 true）。
  - **AC-R10-3**：提交量远超日均产能。*期望结果*：请求**成功**（不阻断），且响应 warnings 数组非空。
- **实现位置**：server/domain/rules.js:92 commitActivities；server/api/today.js:7 commit
- **验证手段**：parity 用例 r10-commit-activities / r10-commit-merge-keeps-progress / r10-commit-overflow-warning；server/__tests__/settings-key.test.js（端到端验证软提示触发）
- **状态**：已实现【实测】

#### R11 每日回顾四步
- **来源**：SPEC §7 R11 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：回顾的四个阶段在界面可走完并留痕。
- **验收标准**：
  - **AC-R11-1**：依次 POST /api/review，stage 取 tracked → recorded → processed → visualized。*期望结果*：每步返回 ok；最终 records[0].stages 四个阶段全部为 true，且 records[0].reviewed = true。
  - **AC-R11-2**：stage 传非法值（如 bogus）。*期望结果*：400，错误信息包含"未知的回顾阶段：bogus"。
  - **AC-R11-3**：三端回顾页。*期望结果*：四个阶段按钮**各自可见且可点击**，点击后有已完成的持久痕迹。
- **实现位置**：server/api/records.js:27 review / :51 buildReview；server/domain/rules.js:291 recordFor / :306 upsertRecord；android ReviewFragment.java；windows/.../Views/ReviewView.xaml.cs
- **验证手段**：parity 用例 r11-review-four-stages / r11-review-invalid-stage
- **状态**：已实现【实测】。注：SPEC §8 的表把入参写作 {date}，实现为 {date, stage}，SPEC §12.6 已登记此出入 —— **合规**。

#### R12 记录表字段
- **来源**：SPEC §7 R12 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：记录表字段为日期、番茄钟数、预估误差、重估次数。
- **验收标准**：
  - **AC-R12-1**：某日预留 5 格实际用了 3 格。*期望结果*：该日 estimateError = **+2**（正数 = 高估）。
  - **AC-R12-2**：预留 3 格实际用 5 格。*期望结果*：estimateError = **−2**（负数 = 低估）。
  - **AC-R12-3**：当日有 1 个活动出现圆圈或三角形。*期望结果*：reestimates = 1。
  - **AC-R12-4**：三端回顾页表格。*期望结果*：四列齐全且数值与 GET /api/records 一致。
- **实现位置**：server/domain/rules.js:273 computeEstimateError / :283 countReestimates；public/js/views/review.js:40 recordsTable / :80 reOf / :71 errOf
- **验证手段**：parity 用例 r12-estimate-error-sign / r12-reestimate-count
- **状态**：已实现【实测】

#### R13 鼓-缓冲区-绳子
- **来源**：SPEC §7 R13 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：鼓 = 近 7 日标准长度番茄钟日均（不足 7 天用现有天数平均；完全无历史退回当日值）；缓冲区 = 未完成活动的预估总和；目标缓冲区 = 鼓 × bufferDays；实际大于目标为过剩，小于目标为萧条。
- **验收标准**：
  - **AC-R13-1**：3 天历史分别为 6 / 4 / 5，当前日 0 个。*期望结果*：drum = 5（= 15 / 3），buffer = 未完成活动 estimate 之和，target = drum × bufferDays，status = surplus（当 buffer 大于 target）。
  - **AC-R13-2**：完全无历史记录。*期望结果*：drum 退回当日值（today.pomodorosCompleted），hasHistory = false。
  - **AC-R13-3**：缓冲区不足。*期望结果*：status = scarce。
  - **AC-R13-4**：三端回顾页。*期望结果*：同时显示鼓、缓冲区、目标三个数值与偏差提示；**判定只用日均鼓，不用当日番茄数**。
- **实现位置**：server/domain/stats.js:16 avgDailyPomodoros / :37 drumBufferRope；public/js/views/review.js:106 ropeBlock / :86 statsBlock；windows/.../Domain/Stats.cs
- **验证手段**：parity 用例 r13-drum-average / r13-no-history-falls-back / r13-rope-target / r13-rope-scarce / r13-build-stats
- **状态**：已实现【实测】

#### R14 当下清单是二进制的
- **来源**：SPEC §7 R14 ｜**端**：服务端 + 三端 UI ｜**优先级**：Must
- **需求描述**：任一时刻只允许一个"当前活动"；选新活动时旧的自动落回清单。
- **验收标准**：
  - **AC-R14-1**：依次 pick a_1、pick a_2。*期望结果*：today.currentActivityId = a_2，且**不存在**第二个"当前"字段。
  - **AC-R14-2**：pick 一个不在今日待办中的活动。*期望结果*：400，错误信息可识别。
- **实现位置**：server/domain/rules.js:129 pickActivity；windows/.../Rules.cs:306 PickActivity
- **验证手段**：parity 用例 r14-pick-single-current
- **状态**：已实现【实测】（"唯一性"已实现；"计时中禁止切换"未实现，见 R2）

#### R15 响应式可用
- **来源**：SPEC §7 R15 + §9.3 ｜**端**：Web ｜**优先级**：Must
- **需求描述**：移动端视口下可完成全部核心操作。
- **验收标准**：
  - **AC-R15-1**：浏览器视口宽度设为 375 px。*判定方法*：依次完成"新建活动 → 勾选提交今日承诺 → 启动番茄钟 → 记一次中断 → 走完回顾四步"五个动作。*期望结果*：五个动作**全部可完成**，无横向滚动条，无控件被裁切。
  - **AC-R15-2**：桌面视口。*期望结果*：内容居中单列，最大宽度约 960 px，底部 Tab 栏可见。
- **实现位置**：public/styles.css；index.html；public/js/views/*.js
- **验证手段**：**无自动化测试**（仓库无 UI 自动化框架；仅 windows/tools/verify/ui-verify.ps1 与 android/tools/verify/ui.js 覆盖另两端）
- **状态**：已实现（视觉层）【待验证】——**本轮未在浏览器中实测**，需人工按 AC-R15-1 走一遍

### 3.2 界面类需求（UI）

| 需求 | 描述（来源） | 验收标准（判定方法 + 期望结果） | 实现位置 | 验证手段 | 状态 |
|---|---|---|---|---|---|
| **UI-01** | 四视图结构：今日 / 清单 / 回顾 / 设置（§9.1） | AC-UI-01-1：四视图均可进入且内容非空；**端**：三端 | public/js/views/{today,list,review,settings}.js；android ui/；windows Views/ | 人工 + android/tools/verify/ui.js | 已实现 |
| **UI-02** | 符号渲染：方格 / 圆圈 / 三角形 / 内部撇号 / 外部减号 / U 前缀 / 整行划掉（§9.2、§12.5、§13.4） | AC-UI-02-1：同一状态下三端渲染的符号**种类与顺序一致**，且**严格按 slots 数组顺序**，客户端不重排 | public/js/symbols.js:13 / 27 / 34 / 46；android SlotsView.java；windows SlotView.cs | android SlotOrderTest / SlotSymbolTest（9 个用例） | 已实现 |
| **UI-03** | 计时器视觉：SVG 环形进度 + 居中倒计时 MM:SS，**倒数**（§9.3） | AC-UI-03-1：启动后 10 秒内读出两个数：环形进度按秒推进、倒计时**递减**且格式为 MM:SS | public/js/timer.js:24 ring / :16 kindLabel；android TimerRingView.java | 人工 | 已实现 |
| **UI-04** | 响应式：375 px 起可用；桌面居中单列最大 960 px；底部 Tab（§9.3） | AC-UI-04-1：同 AC-R15-1 / AC-R15-2 | public/styles.css | 人工 | 【待验证】 |
| **UI-05** | 快捷键：空格开始或暂停，Esc 放弃（需二次确认）（§9.3） | AC-UI-05-1：按空格则计时开始或暂停；按 Esc 则出现**确认对话框**，确认后才放弃 | public/js/app.js:92 toggleTimer / :109 voidTimer | 人工 | 已实现 |
| **UI-06** | 音效：Web Audio 合成，受 soundEnabled 控制；页面隐藏时用 document.title 闪烁（§9.3） | AC-UI-06-1：soundEnabled 为 false 时响铃不播声，为 true 时播铃音；页面切到后台时标题闪烁 | public/js/sound.js:20 bell / :40 thunk；public/js/timer.js:91 flashTitle | 人工 | 已实现 |
| **UI-07** | 空状态：每视图有清晰空状态与下一步引导（§9.3）；图形化空状态 = 自绘 vector + 一句引导 + 一个主行动按钮（§15.4） | AC-UI-07-1：Web 四视图各自有空状态文案。AC-UI-07-2：安卓四页均有**图形化**空状态，且**原纯文字提示不重复出现**；空状态主按钮**点击后真的能完成那件事** | public/js/views/*.js；android res/drawable/empty_*.xml 与 ui/EmptyStateView.java | android/tools/verify/ui.js | 安卓端已实现【实测：文件存在】；Web 端仅文字级（§14.14 明确不改 public/） |
| **UI-08** | 设置项：用户名、番茄与休息时长、长休息间隔、缓冲区天数、音效开关、导入导出（§9.1） | AC-UI-08-1：修改任一设置后刷新页面，值**保持**；且 GET /api/settings 与界面显示一致 | public/js/views/settings.js:84 form / :124 exportData / :137 importData；android SettingsFragment.java；windows SettingsView.xaml.cs | server/__tests__/settings-key.test.js（键集合断言） | 已实现 |
| **UI-09** | 三端统一色板 token（§15.1） | AC-UI-09-1：node tools/contrast-check.js 输出中"三端 token 对齐"每行均为一致，且 token 不一致计数 = 0 | public/styles.css；android res/values/colors.xml 与 values-night/colors.xml；windows Theme/Colors.xaml 与 Colors.Dark.xaml | **tools/contrast-check.js** | 已实现【实测：18 项全通过，token 不一致 0】 |
| **UI-10** | 间距栅格 4/8/12/16/24、圆角 12、描边 1px、分区标题 14 bold letterSpacing 0.04、等宽数字 tnum（§15.2） | AC-UI-10-1：安卓 dimens.xml 中存在 4/8/12/16/24 五档间距常量；界面使用 android:fontFeatureSettings = tnum | android res/values/dimens.xml；res/values/styles.xml | 文件核对 + 人工 | 已实现【实测：dimens.xml 存在】 |
| **UI-11** | 深色主题（§15.3） | AC-UI-11-1：安卓系统切深色则页面底色 / 卡片 / 文字 / 图标**全部**切换为 §15.1 深色值；forceDarkAllowed 为 false；状态栏与导航栏图标在深浅两套下都可见。AC-UI-11-2：Windows 设置页三选一，默认跟随系统，**切换立即生效**（无需重启） | android res/values-night/colors.xml、res/values/themes.xml；windows Theme/ThemeManager.cs（新建未跟踪）、Theme/Colors.Dark.xaml | android/tools/verify/ui.js；windows/tools/verify/ui-verify.ps1 | 部分实现【待验证】——文件已在工作区，但**未实测运行时效果** |
| **UI-12** | 过渡动效：环形连续插值、画 X 与填格 150 ms、列表 stagger 20 ms、切页 120 ms、便签 180 ms CubicEase；**尊重系统移除动画开关**（§15.5） | AC-UI-12-1：ANIMATOR_DURATION_SCALE 为 0 时**不播任何动画**；为 1 时环形进度**连续插值不跳变** | android ui/Motion.java；windows Sticky/StickyWindow.xaml | 人工 | 已实现【待验证】 |
| **UI-13** | 安卓无障碍：所有图标按钮 / ImageView / 自绘 View 必须有 contentDescription；自绘控件朗读语义化内容（§15.6） | AC-UI-13-1：对**无文字**控件，contentDescription **不得为空**；计时环朗读"剩余 12 分 30 秒"；预估格朗读"已完成 3 个番茄钟，还剩 2 格" | android TimerRingView.java、SlotsView.java、ui/EmptyStateView.java | 人工 + uiautomator dump | 已实现【待验证】 |
| **UI-14** | 桌面端无障碍：AutomationProperties.Name 与 HelpText、键盘可达、焦点可见（§15.6） | AC-UI-14-1：Tab 可遍历全部交互控件；Enter 与 Space 可激活；焦点可见；关键控件有 AutomationId | windows Shell/MainWindow.xaml(.cs)、Views/*.xaml(.cs) | windows/tools/verify/ui-verify.ps1 | 已实现【待验证】 |
| **UI-15** | 安卓同步状态条：已同步 rev=N、待推送 M 条、上次同步时间，另加离线状态条（§14.8） | AC-UI-15-1：今日页顶栏显示三个数值；离线时显示离线条 | android ui/TodayFragment.java:466；res/layout/fragment_today.xml | android/tools/verify/android-sync-verify.js | 已实现【待验证】 |
| **UI-16** | Windows 悬浮便签：置顶、可拖动、拖到屏边 24 px 内折叠为 44 px 宽胶囊并吸附、悬停 ToolTip 预览、单击展开、拖离可脱离（§13.5） | AC-UI-16-1：拖到屏幕边缘 24 px 内则宽度变为 44 px 且吸附贴边。AC-UI-16-2：悬停显示 ToolTip（活动标题 / 剩余时间 / 已用符号） | windows Sticky/StickyWindow.xaml(.cs) | windows/tools/verify/capture.ps1、capture-tray.ps1 | 已实现【待验证】 |
| **UI-17** | Windows 托盘：常驻不占任务栏；右键菜单为显示主面板 / 显示-隐藏便签 / 退出；Explorer 重启后图标可恢复（§13.5） | AC-UI-17-1：右键菜单三项齐全。AC-UI-17-2：结束 explorer.exe 并重启后，托盘图标**自动恢复** | windows Tray/TrayIconService.cs | windows/tools/verify/capture-tray.ps1 | 已实现【待验证】 |
| **UI-18** | 安卓前台服务：常驻通知**按秒显示剩余时间**，点通知回到应用；到点发通知 + 播系统默认提示音；**不重复 ack**；应用被杀重启后能从服务端恢复计时（§14.12） | AC-UI-18-1：切后台或锁屏后通知出现且倒计时**走字**。AC-UI-18-2：到点响铃，且 POST /api/timer/ack **只发生一次** | android service/PomodoroService.java、service/Notifications.java | android/tools/verify/background-ring-verify.js、background-ring-verify2.js | 已实现【文档 §12.7 记载模拟器验证通过；本轮未复现】 |
| **UI-19** | 桌面端每日笔记（Markdown），唯一允许的 state 扩展（§13.3） | AC-UI-19-1：回顾页可编辑今日笔记并**落盘保留**；导出文件中含 today.notes | windows Core/AppController.cs；Domain/Models.cs；AvalonEdit 编辑区 | 人工 | 已实现【待验证】 |
| **UI-20** | 冲突提示与拒绝提示的展示（§14.9、§14.16） | AC-UI-20-1：出现冲突时用户可**看到**提示，且提示**在至少 15 秒内不消失**（见 SY-15） | windows Core/SyncCoordinator.cs；android ui/TodayFragment.java:222 / :553 | windows/tools/verify/conflict-notice2.ps1、conflict-notice3.ps1、conflict-verify.ps1 | **部分达标**：Windows 侧已达标并有 xunit 覆盖（复核）；安卓侧未达标。见 §6 G-03 |

### 3.3 同步类需求（SY，对应 SPEC §14）

| 需求 | 描述（来源） | 验收标准 | 实现位置 | 验证手段 | 状态 |
|---|---|---|---|---|---|
| **SY-01** | 角色与拓扑：Node 服务端是同步中枢与唯一真源；安卓与 Windows 端是**可离线副本**，裁决结果一律取服务端返回（§14.1） | AC-SY-01-1：客户端对同一冲突的裁决结果与服务端返回**完全一致**（客户端不自行裁决）。AC-SY-01-2：计时以服务端 endsAt 为唯一时间基准，客户端不得自建计时 | server/api/sync.js；android service/PomodoroService.java；windows Domain/TimerEngine.cs | server/__tests__/sync.test.js；parity sync 用例 | 已实现【实测】 |
| **SY-02** | 3 个同步端点契约（§14.6） | AC-SY-02-1：GET /api/sync/state 返回 ok / rev / state；GET /api/sync/changes 返回 ok / rev / changes / hasMore / truncated；POST /api/sync/push 返回 ok / rev / applied / merged / conflicts / state，**字段名与类型逐一匹配** | server/api/sync.js:24 getState、:29 getChanges、:108 push | server/__tests__/sync.test.js | 已实现【实测】 |
| **SY-03** | 字段级 LWW 裁决全表（§14.4） | AC-SY-03-1：客户端时间戳更晚则取客户端。AC-SY-03-2：时间戳相等则取服务端。AC-SY-03-3：任一方缺时间戳则取服务端。AC-SY-03-4：仅客户端有的字段则取客户端。AC-SY-03-5：客户端删除且时间戳更晚则删除生效，否则保持并记 delete 冲突 | server/sync/merge.js mergeEntity；windows Domain/SyncMerger.cs:320 MergeEntity | **parity 16 条 sync 用例**（逐字节比对 JS 与 C#） | 已实现【待验证：未执行 parity】 |
| **SY-04** | 参与 LWW 的实体路径清单（§14.3） | AC-SY-04-1：路径集合恰为 activityList/id、today/committed/id、today/unplannedUrgent/id、records/date、settings/key、today/field；**timer 不参与 LWW** | server/sync/entities.js:124 parsePath | parity sync-extract-entities / sync-extract-no-meta | 已实现【实测】 |
| **SY-05** | 迁移语义：旧状态首次加载时补齐时间戳（§14.5） | AC-SY-05-1：旧状态加载后，每个 LWW 实体都有 fieldUpdatedAt；客户端**更早**的改动**不覆盖**服务端值 | server/sync/log.js ensureSync | server/__tests__/sync.test.js（迁移语义 2 条） | 已实现【实测】 |
| **SY-06** | 变更日志窗口 500 条与 truncated 语义（§14.7、§14.6） | AC-SY-06-1：写入超过 500 条后 sync.log 长度恰为 500，logMinRev 记录被裁掉的最大 rev。AC-SY-06-2：since 小于 logMinRev 时 truncated 为 true | server/sync/log.js:19 LOG_LIMIT、:90-94；server/api/sync.js:40 | server/__tests__/sync.test.js（裁剪与 truncated 各 1 条） | 已实现【实测】。**安卓端 truncated 降级分支需复核**（见 G-04） |
| **SY-07** | 写入即变更：服务端任何写操作都走同一条变更捕获路径（§14.6、§14.7） | AC-SY-07-1：任一既有写端点调用后 sync.rev **恰好 +1**，sync.log 追加本次变更 | server/index.js captureChanges / withState | server/__tests__/sync.test.js | 已实现【实测】。注：push 自身走 noCapture 以避免服务端时钟覆盖客户端裁决，**属有意偏离，已在代码注释登记** |
| **SY-08** | 安卓本地缓存 + 待推送队列 + 离线（§14.8） | AC-SY-08-1：断网后改设置则顶栏显示待推送 M 条；恢复网络自动 push 且本地被服务端返回的 state 整体覆盖 | android sync/SyncStore.java、sync/SyncClient.java、ui/AppController.java | android/tools/verify/android-sync-verify.js | 已实现【文档 §14.16 记载实测通过；本轮未复现】 |
| **SY-09** | 安卓离线可写范围（受 §12.1 收敛）（§14.8） | AC-SY-09-1：离线时可写仅限 settings/key 标量、活动的 title 与 estimate、今日待办条目的 title。AC-SY-09-2：离线时其余写操作**被禁用并提示**"离线时该操作需要联网" | android ui/AppController.java:565-623 handleOfflineWrite | android/tools/verify/android-sync-verify.js | **部分不符**：实现仅覆盖 settings 与活动 title / estimate，**今日待办条目的 title 无独立分支**；且服务端 push **不级联** today/committed 的 title。见 G-02 |
| **SY-10** | 指数退避重试 1s → 2s → 4s → 8s → 最长 30s（§14.8） | AC-SY-10-1：连续失败后重试间隔序列**严格**为 1 / 2 / 4 / 8 / 30 / 30… 秒 | android sync/SyncClient.java | 人工或脚本 | 已实现【待验证】 |
| **SY-11** | 安卓主动拉取：前台可见时定时（默认 8 秒，可配置）+ onResume 必拉，且**必须走增量端点**（§14.8） | AC-SY-11-1：日志中可见 GET /api/sync/changes?since= 递增的 lastRev，**不得**每次全量拉取 | android ui/AppController.java:57 SYNC_PULL_INTERVAL_MS = 8000L、:97 syncTick、:439 | android/tools/verify/android-sync-verify.js | 已实现【实测：间隔常量 8000ms，调用链存在】 |
| **SY-12** | 无闪烁合并：拉到的变更要无闪烁地并入当前 UI（§14.8） | AC-SY-12-1：轮询刷新后滚动位置、输入焦点、正在编辑的对话框**均不丢失**，且不整页重建 | android ui/TodayFragment.java | 人工 | 已实现【待验证】 |
| **SY-13** | Windows 同步客户端：仅依赖协议、零新依赖、配置存 sidecar sync.json、不写 state.json（§14.9、§13.3） | AC-SY-13-1：启用同步后 state.json **不含** sync 段，sync.json 含 pp_server / pp_token / lastRev / autoSync / pending。AC-SY-13-2：未配置服务器时行为**与纯离线完全一致**。AC-SY-13-3：未配置服务端时桌面端**仍可完整使用**（规则自实现） | windows Domain/SyncConfig.cs、Domain/SyncClient.cs、App/Core/SyncCoordinator.cs | windows/tools/verify/sync-verify.ps1 | 已实现【实测：SyncConfig 键名与默认值符合】 |
| **SY-14** | Windows 主动拉取：定时（默认 10 秒，可配置）+ 窗口获得焦点（§14.9） | AC-SY-14-1：默认间隔 10 秒；焦点触发一次增量拉取；使用 since=lastRev | windows App/Core/SyncCoordinator.cs:100 ApplyTimer / TriggerFocusSync | windows/tools/verify/sync-verify.ps1 | 已实现【实测】 |
| **SY-15** | 冲突提示：push 返回 conflicts 非空则界面提示"部分本地改动被服务端较新版本覆盖"（§14.9、§14.16） | AC-SY-15-1：两端改**同一字段**则被覆盖的一端**能看到**提示（安卓提示条 / Windows 界面提示）。AC-SY-15-2：提示**驻留不少于 15 秒**，且**不被下一个同步周期清除** | windows App/Core/SyncCoordinator.cs:117 / :156-159；android ui/AppController.java:533-534 到 TodayFragment.java:553 toast | windows/tools/verify/conflict-notice2.ps1、conflict-notice3.ps1、conflict-verify.ps1 | **部分修复**：Windows 侧已按 15 秒窗口实现并有 5 个 xunit 用例（复核）；**安卓侧仍用 Toast.LENGTH_LONG**，新 Toast 顶掉旧 Toast。见 G-03 |
| **SY-16** | parity 必须覆盖同步的差分捕获与合并（§14.10） | AC-SY-16-1：既有 46 条 parity 用例**全绿**；新增 sync 用例覆盖 §14.10 的 8 类场景；**状态快照剥离 state.sync 段** | windows/tools/parity/cases.json、parity.js、parity.ps1 | **parity 62 例**（46 + 16）【实测：用例数与 id 已核对】 | 已实现【待验证：本轮未执行 parity】 |
| **SY-17** | 服务端单测总数不少于 55（§14.11） | AC-SY-17-1：node --test 输出中 tests 不小于 55 且 pass 等于 tests、fail 为 0 | server/__tests__/*.test.js | **node --test** | 已实现【实测：**tests 67 / pass 67 / fail 0**】 |
| **SY-18** | 双向同步验收口径（§14.16，三条缺一不可） | AC-SY-18-1：手机写则电脑端**不重启、不做写操作**，10 秒内自动拉取后看到同样数据。AC-SY-18-2：电脑写则手机端**不重启、不做写操作**，10 秒内轮询后看到同样数据。AC-SY-18-3：同字段冲突按 LWW 裁决，被覆盖端出现提示。**证据必须时间戳级**：轮询前后 rev 变化 + 界面新条目 | 客户端主动拉取实现（SY-11 与 SY-14） | android/tools/verify/android-sync-verify.js；windows/tools/verify/sync-verify.ps1 | 已实现【文档 §14.16 与 PLAN-4 DoD 8 记载实测通过；本轮未复现】 |
| **SY-19** | 令牌与地址键名统一 pp_token 与 pp_server（§12.2、§14.8、§14.9） | AC-SY-19-1：三端使用**同一个令牌**；Web localStorage 的 pp_token、安卓 SharedPreferences 的 pp_token、Windows sync.json 的 pp_token **键名一致**；令牌**只存本机**不上传 | public/js/api.js:12 TOKEN_KEY；android ui/Prefs.java:16-17；windows Domain/SyncConfig.cs:16-17 | 跨端人工核对 + server/__tests__/auth.test.js | 已实现【实测：三处键名一致】 |

### 3.4 工程类需求（EN）

| 需求 | 描述（来源） | 验收标准 | 实现位置 | 验证手段 | 状态 |
|---|---|---|---|---|---|
| **EN-01** | 服务端与 Web 零第三方 npm 依赖（§3） | AC-EN-01-1：package.json **无 dependencies 字段**；npm ls --production 输出为空依赖 | package.json | 文件核对 | 已实现【实测】 |
| **EN-02** | 前端不打包不转译、单一全局命名空间 PP、**禁止 type=module**（§3） | AC-EN-02-1：index.html 中 **0 处** type=module；11 个 script 顺序加载；**双击 index.html 直接可用**（file 协议下不发跨域错误） | index.html；public/js/*.js | 文件核对 + 浏览器实测 | 已实现【实测：脚本标签为传统形式】 |
| **EN-03** | 原子写持久化：先写 .tmp 再 rename（§6、§10 DoD 12） | AC-EN-03-1：任何写操作后目录中**不存在**残留 .tmp；进程重启后数据完整 | server/store.js:31 save | server/__tests__/api.test.js（持久化：原子写用例） | 已实现【实测：该用例在 67 个中通过】 |
| **EN-04** | 写操作返回完整新状态（§8） | AC-EN-04-1：任一写端点的 200 响应体同时含 ok 为 true 与 state 对象，且 state 含 settings / activityList / today / records / timer | server/api/_common.js:4 ok | server/__tests__/api.test.js | 已实现【实测】 |
| **EN-05** | 状态文件损坏则备份为 state.json.corrupt-epochMs，并以初始状态启动且明确提示（§13.3） | AC-EN-05-1：人为写入非法 JSON，则服务端启动后生成 corrupt 备份文件、控制台输出提示、应用可用 | server/store.js:17-23 | 人工 | 已实现【实测：代码路径存在】 |
| **EN-06** | 安卓零新增第三方依赖；依赖集合是既有集合的子集（§12.3） | AC-EN-06-1：libs.versions.toml 中无 OkHttp / Retrofit / Gson / Room / Glide / Compose；build.gradle 的 constraints 只钉版本不新增 | android/gradle/libs.versions.toml；android/app/build.gradle | 文件核对 | 已实现【实测：7 个库均为既有 AndroidX / Material】 |
| **EN-07** | 安卓自研纯 Java JSON 解析器，生产代码与单测共用（§12.3 已批准偏离） | AC-EN-07-1：android.jar 的 org.json **不被**引用；Json.java 存在且被 JsonTest.java 覆盖（9 个用例） | android json/Json.java、json/JsonWriter.java | android JsonTest.java | 已实现【实测】 |
| **EN-08** | 安卓签名与版本号 + 关于页（§14.13） | AC-EN-08-1：versionName 1.1.0、versionCode 2；keystore 与 local.properties **均不入库**；关于页显示版本号、构建时间、许可证、规则来源 | android/app/build.gradle；ui/AboutFragment.java；res/layout/fragment_about.xml；.gitignore | 文件核对 + aapt dump badging | 已实现【实测：build.gradle 与 .gitignore 符合】 |
| **EN-09** | 桌面端依赖白名单仅 2 个包（§13.2） | AC-EN-09-1：App 工程的 PackageReference 恰为 AvalonEdit 与 Hardcodet.NotifyIcon.Wpf，传递依赖为 0 | windows/src/PomodoroPromise.App/PomodoroPromise.App.csproj | 文件核对 | 已实现【实测：实测恰好 2 条】 |
| **EN-10** | 桌面端单实例锁（§13.1） | AC-EN-10-1：同时启动两个进程，第二个**立即退出**并给出已在运行的提示；两个进程**不得**同时写同一份 state.json | windows Core/SingleInstanceGuard.cs | 人工 | 已实现【待验证】 |
| **EN-11** | 桌面端发布形态：单个自包含 exe，不依赖已装 .NET；**不得开启 PublishTrimmed**（§13.8） | AC-EN-11-1：在**未安装 .NET 运行时**的机器上双击 exe 可运行；产物为**单文件** | windows/src/PomodoroPromise.App/PomodoroPromise.App.csproj；windows/release/番茄承诺.exe | 人工 | 已实现【文档：release exe 存在；本轮未验证】 |
| **EN-12** | 仓库内提供**可运行的**双实现比对脚本（§13.8、§14.10） | AC-EN-12-1：执行 parity.ps1 后逐条输出通过或失败，退出码为 0；覆盖 R1 / R5 / R6 / R7 / R8 / R9 / R10 / R11 / R12 / R13 / R14 | windows/tools/parity/parity.js、parity.ps1、cases.json | parity.ps1 | 已实现【待验证：本轮未执行】 |
| **EN-13** | SPEC 只许追加，不删改（§12、§13、§14、§15 各节约定） | AC-EN-13-1：git diff --numstat docs/SPEC.md 的**删除行数为 0** | docs/SPEC.md | git diff --numstat | 已实现【实测：本轮未修改 SPEC】 |
| **EN-14** | 不改 public/（§14.14、§15.9） | AC-EN-14-1：git diff --numstat public/ 输出为空 | public/ | git diff | 已实现【实测：git status 中 public/ 零条目】 |
| **EN-15** | 服务端监听地址与端口必须配置化，不得硬编码 127.0.0.1（§11） | AC-EN-15-1：PP_HOST / PP_PORT / PP_TOKEN / PP_DATA_FILE 四个环境变量均生效；默认只监听回环 | server/config.js | 代码核对 + 启动验证 | 已实现【实测：config.js 四个变量齐全】 |
| **EN-16** | 统计与记录输出到回顾页，数值与服务端一致（§9.1、§7 R12、R13） | AC-EN-16-1：回顾页显示的日均番茄数、每活动均值、平均滞留天数、鼓-缓冲区-绳子四组数值与 GET /api/stats 完全一致 | server/api/records.js:47 statsOnly；server/domain/stats.js:88 buildStats | server/__tests__/stats.test.js；parity r13-build-stats | 已实现【实测】 |

---

## 4. 非功能需求（NF）

> 非功能需求同样必须可判定。性能尚快、易用之类不是需求；下表给出量化口径与验证手段。

### NF-01 性能

| 项 | 量化口径 | 验证手段 | 状态 |
|---|---|---|---|
| **AC-NF-01-1** | 服务端读接口（GET /api/state、/api/stats）在本地状态（不超过 1000 活动、365 记录）下，**单次响应小于 200 ms** | 人工计时（本轮未测） | 未量化 |
| **AC-NF-01-2** | 安卓端**仅在 status 为 running 时**每秒轮询 GET /api/timer/state，其余状态**不轮询** | 代码核对 android ui/AppController.java:424-429（polling 标志随 running 开关） | 已实现【实测】 |
| **AC-NF-01-3** | 安卓主动拉取间隔默认 8 秒、Windows 默认 10 秒，且**可配置** | 代码核对（8000L / IntervalSeconds 默认 10） | 已实现【实测】 |
| **AC-NF-01-4** | 环形进度**连续插值不跳变**（§15.5） | 人工观察 | 已实现【待验证】 |

### NF-02 可靠性

| 项 | 量化口径 | 验证手段 | 状态 |
|---|---|---|---|
| **AC-NF-02-1** | 服务端进程被强杀后重启，state.json **内容不丢、不损坏** | server/__tests__/api.test.js（持久化用例） | 已实现【实测】 |
| **AC-NF-02-2** | 写盘为原子操作：任何时刻断电后，state.json 要么是旧版本要么是完整新版本，**不得半截** | 代码核对 server/store.js:31（tmp + rename） | 已实现【实测】 |
| **AC-NF-02-3** | 状态文件损坏时自动备份并以初始状态启动，**不崩溃、不静默丢数据** | 人工 | 已实现【实测：代码路径存在】 |
| **AC-NF-02-4** | 服务端**任何写端点**的业务校验失败返回 400 与 ok 为 false 的错误体，**不得返回 5xx** | server/__tests__/api.test.js | 已实现【实测】 |
| **AC-NF-02-5** | 安卓前台服务被杀后重启，能从**服务端**恢复计时状态（§14.12） | android/tools/verify/background-ring-verify2.js | 已实现【待验证】 |

### NF-03 可用性

| 项 | 量化口径 | 验证手段 | 状态 |
|---|---|---|---|
| **AC-NF-03-1** | 任一业务校验失败都有**可识别的中文错误文案**，且三端呈现同一含义 | server/api/_common.js:8 fail；android 与 windows 错误转译 | 已实现【实测】 |
| **AC-NF-03-2** | 离线时**被禁用的操作必须附带原因文案**（§14.8） | android ui/AppController.java 与 TodayFragment | 已实现【待验证】 |
| **AC-NF-03-3** | 四视图均有空状态引导（Web 文字级、安卓图形级） | 见 UI-07 | 部分已实现 |
| **AC-NF-03-4** | 计时结束**到点必响**（服务端 endsAt 惰性结算 + 客户端到点提醒 + ack 后衔接休息），**不得重复 ack** | android/tools/verify/background-ring-verify.js | 已实现【文档 §12.7 记载；本轮未复现】 |

### NF-04 可访问性

| 项 | 量化口径 | 验证手段 | 状态 |
|---|---|---|---|
| **AC-NF-04-1** | 触控目标不小于 **48 dp** | android res/layout/*.xml 与 dimens.xml 核对 | 已实现【待验证】 |
| **AC-NF-04-2** | 对比度：正文、次要文字、按钮文字 **不小于 4.5:1**；非文字标记与非文字图形 **不小于 3:1**（WCAG 2.1） | **node tools/contrast-check.js** | 已实现【实测：18 项全部通过】 |
| **AC-NF-04-3** | 自绘控件实现 onInitializeAccessibilityNodeInfo，朗读语义化内容（剩余 X 分 Y 秒 / 已完成 N 个番茄钟，还剩 M 格） | android TimerRingView.java、SlotsView.java | 已实现【待验证】 |
| **AC-NF-04-4** | 桌面端全部交互控件键盘可达（Tab 顺序合理、Enter 与 Space 可激活、焦点可见） | windows/tools/verify/ui-verify.ps1 | 已实现【待验证】 |
| **AC-NF-04-5** | 字号一律用 sp 并跟随系统字体缩放；倒计时使用等宽数字 tnum 避免横向抖动 | android res/values/styles.xml | 已实现【待验证】 |

### NF-05 兼容性

| 项 | 量化口径 | 验证手段 | 状态 |
|---|---|---|---|
| **AC-NF-05-1** | 安卓 minSdk = 30、targetSdk = 37、compileSdk = 37 | android/app/build.gradle | 已实现【实测】 |
| **AC-NF-05-2** | 桌面端 .NET 10 + WPF + C#；不引入 Avalonia / Uno / MAUI / WinUI / Blazor / Electron / WebView2 | windows/src/*.csproj | 已实现【实测】 |
| **AC-NF-05-3** | 服务端 Node 不少于 20（本机 v24.14.0）；使用内置 node:test | package.json engines；实测 | 已实现【实测】 |
| **AC-NF-05-4** | 桌面端目标平台 win-x64；发布产物为**单文件自包含** | csproj 与 publish 参数 | 已实现【待验证】 |

### NF-06 安全

| 项 | 量化口径 | 验证手段 | 状态 |
|---|---|---|---|
| **AC-NF-06-1** | PP_TOKEN 非空时，所有 /api/ 请求缺令牌或错令牌则返回 **401** 与 ok 为 false、error 为"未授权"；静态资源（根路径、styles.css、js 目录）**不鉴权** | server/__tests__/auth.test.js | 已实现【实测】 |
| **AC-NF-06-2** | 令牌**只存本机**（Web localStorage、安卓 SharedPreferences、Windows sync.json），**不上传服务端** | 三端代码核对 | 已实现【实测】 |
| **AC-NF-06-3** | 令牌比较为**常量时间**比较，避免时序泄漏 | server/index.js timingSafeEqual | 已实现【实测】 |
| **AC-NF-06-4** | PP_TOKEN 为空时行为**完全不变**（本地单机不受影响） | server/__tests__/auth.test.js | 已实现【实测】 |
| **AC-NF-06-5** | keystore 与 local.properties **均不入库**；.gitignore 含 android/keystore/ 与 android/local.properties | .gitignore | 已实现【实测】 |
| **AC-NF-06-6** | 安卓明文 HTTP **仅放行局域网**，不全局放开 | android res/xml/network_security_config.xml | 已实现【待验证】 |
| **AC-NF-06-7** | 桌面端**不得**提供"便签当 PowerShell 脚本执行"这类任意代码执行能力（§13.7） | 代码核对 | 已实现【实测：未发现相关入口】 |
| **AC-NF-06-8** | 请求体大小有上限（防止内存耗尽） | server/index.js readBody（512 KB 上限） | 已实现【实测】 |

### NF-07 可维护性

| 项 | 量化口径 | 验证手段 | 状态 |
|---|---|---|---|
| **AC-NF-07-1** | 两套规则实现（JS 与 C#）对同一输入产出**逐字节一致**的输出 | windows/tools/parity/parity.ps1（62 例） | 已实现【待验证】 |
| **AC-NF-07-2** | 规范关键常量与键名有**可执行断言**，改错即测试失败（如 settings 键集合、LOG_LIMIT、CONFLICT_LIMIT） | server/__tests__/settings-key.test.js（键集合）；**LOG_LIMIT 与 CONFLICT_LIMIT 目前无断言** | 部分（见 G-05） |
| **AC-NF-07-3** | 单文件行数可控，领域层与传输层分离 | server/domain、server/api、server/sync 三层；Domain / App / Parity 三工程 | 已实现【实测】 |
| **AC-NF-07-4** | 改动服务端规则时，既有单测**全部**保持绿 | node --test 得到 67 pass | 已实现【实测】 |
| **AC-NF-07-5** | 服务端与桌面端**均**提供可重复执行的验证命令，并写进交付说明 | docs/RELEASE-NOTES.md 第 4 节（4 条复现命令） | 已实现【实测】 |

### NF-08 可移植性与零配置启动

| 项 | 量化口径 | 验证手段 | 状态 |
|---|---|---|---|
| **AC-NF-08-1** | Web 端**双击 index.html 即可用**（无需起服务、无需构建）；后端起服务后浏览器访问提示地址，界面完整渲染、无控制台报错 | index.html 与 public/js/api.js | 已实现【实测：脚本为传统加载】 |
| **AC-NF-08-2** | 桌面端产物在**无 .NET 运行时**的机器上可运行 | 见 EN-11 | 已实现【待验证】 |
| **AC-NF-08-3** | 安卓端可安装的**已签名 release APK**（不打包 zip） | 见 EN-08 | 已实现【文档 §14.13；本轮未验证】 |

---

## 5. 需求追溯矩阵

> **说明**：本矩阵覆盖全部 R 类（15 条）、全部 SY 类（19 条）、全部 EN 类（16 条）、全部 NF 类（8 组）、UI 类 20 条。实现位置与验证手段**均为本轮从仓库查出的真实路径**，未杜撰。

### 5.1 R 类（规则类）

| 需求 | SPEC | 实现位置（文件 : 行 / 类 : 方法） | 验证手段 | 状态 |
|---|---|---|---|---|
| R1 | §7 R1 | server/domain/timer.js:62 stopTimer；windows Domain/TimerEngine.cs:144 StopTimer | server/__tests__/rules.test.js；parity r1-void、r1-void-after-pause | 已实现【实测】 |
| R2 | §7 R2 | server/domain/rules.js:129 pickActivity；windows Domain/Rules.cs:306 PickActivity；public/js/views/today.js:176-180；android TodayFragment.java:371-387；windows TodayView.xaml.cs:233 | parity r14-pick-single-current（**未覆盖计时守卫**） | **未实现** |
| R3 | §7 R3 | server/domain/timer.js:88 settleIfDue、:96 settle | server/__tests__/rules.test.js；parity lazy-settle | 已实现【实测】 |
| R4 | §7 R4 | server/domain/timer.js:96 settle（按 minutes 分桶） | parity r4-buckets-not-merged | 已实现【实测】 |
| R5 | §7 R5 | server/domain/rules.js:70 validateEstimate；server/api/activities.js:70 warningsFor | parity r5-validate 系列 7 条；server/__tests__/rules.test.js | 已实现【实测】（硬上限 99 未登记） |
| R6 | §7 R6 | server/domain/rules.js:213 drawX、:235 markNeedsReestimate、:248 applyReestimate；public/js/symbols.js:13 与 :27；android SlotsView.java；windows SlotView.cs | parity r6 系列 3 条；android SlotOrderTest 与 SlotSymbolTest | 已实现【实测】 |
| R7 | §7 R7 | server/domain/rules.js:138 markInterruption；public/js/symbols.js:34 marksRow | parity r7-internal-mark | 已实现【实测】 |
| R8 | §7 R8 | server/domain/rules.js:138 markInterruption（external 分支） | parity r8-external-mark | 已实现【实测】 |
| R9 | §7 R9 | server/domain/rules.js:138（不触碰 timer） | parity r9-mark-does-not-stop-timer | 已实现【实测】 |
| R10 | §7 R10 | server/domain/rules.js:92 commitActivities；server/api/today.js:7 commit | parity r10 系列 3 条；server/__tests__/settings-key.test.js | 已实现【实测】 |
| R11 | §7 R11 | server/api/records.js:27 review、:51 buildReview；server/domain/rules.js:291 与 :306；android ReviewFragment.java；windows ReviewView.xaml.cs | parity r11 系列 2 条 | 已实现【实测】 |
| R12 | §7 R12 | server/domain/rules.js:273 computeEstimateError、:283 countReestimates；public/js/views/review.js:40 与 :71 与 :80 | parity r12 系列 2 条 | 已实现【实测】 |
| R13 | §7 R13 | server/domain/stats.js:16 avgDailyPomodoros、:37 drumBufferRope；public/js/views/review.js:86 与 :106；windows Domain/Stats.cs | parity r13 系列 5 条；server/__tests__/stats.test.js | 已实现【实测】 |
| R14 | §7 R14 | server/domain/rules.js:129 pickActivity；windows Domain/Rules.cs:306 | parity r14-pick-single-current | 已实现【实测】 |
| R15 | §7 R15 | public/styles.css；index.html；public/js/views/*.js | **无自动化**（人工） | 已实现【待验证】 |

### 5.2 SY 类（同步类）

| 需求 | SPEC | 实现位置 | 验证手段 | 状态 |
|---|---|---|---|---|
| SY-01 | §14.1 | server/api/sync.js；android service/PomodoroService.java；windows Domain/TimerEngine.cs | server/__tests__/sync.test.js；parity sync 系列 | 已实现【实测】 |
| SY-02 | §14.6 | server/api/sync.js:24、:29、:108 | server/__tests__/sync.test.js | 已实现【实测】 |
| SY-03 | §14.4 | server/sync/merge.js mergeEntity；windows Domain/SyncMerger.cs:320 MergeEntity | **parity 16 条 sync 用例**（逐字节） | 已实现【待验证：未执行】 |
| SY-04 | §14.3 | server/sync/entities.js:124 parsePath | parity sync-extract-entities 与 sync-extract-no-meta | 已实现【实测】 |
| SY-05 | §14.5 | server/sync/log.js ensureSync | server/__tests__/sync.test.js（2 条迁移用例） | 已实现【实测】 |
| SY-06 | §14.7 | server/sync/log.js:19 与 :90-94；server/api/sync.js:40 | server/__tests__/sync.test.js（裁剪 + truncated） | 已实现【实测】 |
| SY-07 | §14.6 与 §14.7 | server/index.js captureChanges / withState | server/__tests__/sync.test.js | 已实现【实测】 |
| SY-08 | §14.8 | android sync/SyncStore.java、sync/SyncClient.java、ui/AppController.java | android/tools/verify/android-sync-verify.js | 已实现【文档 §14.16】 |
| SY-09 | §14.8 | android ui/AppController.java:565-623 handleOfflineWrite | android/tools/verify/android-sync-verify.js | **部分不符**（G-02） |
| SY-10 | §14.8 | android sync/SyncClient.java（退避） | 人工或脚本 | 已实现【待验证】 |
| SY-11 | §14.8 | android ui/AppController.java:57（8000L）、:97、:439 | android/tools/verify/android-sync-verify.js | 已实现【实测】 |
| SY-12 | §14.8 | android ui/TodayFragment.java | 人工 | 已实现【待验证】 |
| SY-13 | §14.9 与 §13.3 | windows Domain/SyncConfig.cs、Domain/SyncClient.cs、App/Core/SyncCoordinator.cs | windows/tools/verify/sync-verify.ps1 | 已实现【实测】 |
| SY-14 | §14.9 | windows App/Core/SyncCoordinator.cs:100 ApplyTimer、TriggerFocusSync | windows/tools/verify/sync-verify.ps1 | 已实现【实测】 |
| SY-15 | §14.9 与 §14.16 | windows App/Core/SyncCoordinator.cs:117 与 :156-159；android ui/AppController.java:533-534 到 TodayFragment.java:222 与 :553 | windows/tools/verify/conflict-notice2.ps1、conflict-notice3.ps1、conflict-verify.ps1 | **部分修复**（Windows 已闭环 / 安卓未修复，G-03） |
| SY-16 | §14.10 | windows/tools/parity/cases.json（62 例）、parity.js、parity.ps1 | parity.ps1 | 已实现【待验证】 |
| SY-17 | §14.11 | server/__tests__/*.test.js（6 个文件） | **node --test** | **tests 67 / pass 67**【实测】 |
| SY-18 | §14.16 | 客户端主动拉取实现（SY-11 与 SY-14） | android-sync-verify.js；sync-verify.ps1 | 已实现【文档】 |
| SY-19 | §12.2、§14.8、§14.9 | public/js/api.js:12；android ui/Prefs.java:16-17；windows Domain/SyncConfig.cs:16-17 | server/__tests__/auth.test.js + 跨端核对 | 已实现【实测】 |

### 5.3 UI 类（界面类）

| 需求组 | SPEC | 实现位置 | 验证手段 | 状态 |
|---|---|---|---|---|
| UI-01 ~ UI-08（结构 / 符号 / 计时器 / 响应式 / 快捷键 / 音效 / 空状态 / 设置项） | §9.1、§9.2、§9.3、§12.5、§13.4、§15.4 | public/js/views 四个视图文件、public/js 的 symbols / timer / sound / state / api、public/styles.css；android app/src/main 的 java 与 res；windows src/PomodoroPromise.App 的 Views、Controls、Theme、Shell | android/tools/verify/ui.js；windows/tools/verify/ui-verify.ps1；android SlotOrderTest 与 SlotSymbolTest | 绝大多数已实现【实测】，响应式待人工验证 |
| UI-09（统一色板） | §15.1 | public/styles.css；android res/values/colors.xml 与 values-night/colors.xml；windows Theme/Colors.xaml 与 Colors.Dark.xaml | **tools/contrast-check.js** | **18 项全通过 / token 不一致 0**【实测】 |
| UI-10（间距栅格） | §15.2 | android res/values/dimens.xml、res/values/styles.xml | 文件核对 + 人工 | 已实现【实测：dimens.xml 存在】 |
| UI-11（深色主题） | §15.3 | android res/values-night、res/values/themes.xml；windows Theme/ThemeManager.cs（新建未跟踪）、Theme/Colors.Dark.xaml、App.xaml.cs | ui.js；ui-verify.ps1 | 已实现【待验证】 |
| UI-12（动效） | §15.5 | android ui/Motion.java（新建未跟踪）；windows Sticky/StickyWindow.xaml | 人工 | 已实现【待验证】 |
| UI-13 与 UI-14（无障碍） | §15.6 | android TimerRingView.java、SlotsView.java、ui/EmptyStateView.java；windows Shell/MainWindow.xaml(.cs)、Views/*.xaml(.cs) | uiautomator dump；ui-verify.ps1 | 已实现【待验证】 |
| UI-15（同步状态条） | §14.8 | android ui/TodayFragment.java:466；res/layout/fragment_today.xml | android-sync-verify.js | 已实现【待验证】 |
| UI-16 与 UI-17（便签 / 托盘） | §13.5 | windows Sticky/StickyWindow.xaml(.cs)；Tray/TrayIconService.cs；Core/SingleInstanceGuard.cs | capture.ps1；capture-tray.ps1 | 已实现【待验证】 |
| UI-18（前台服务响铃） | §14.12 | android service/PomodoroService.java、service/Notifications.java；AndroidManifest.xml | background-ring-verify.js 与 verify2.js | 已实现【文档 §12.7】 |
| UI-19（每日笔记） | §13.3 | windows Domain/Models.cs、Domain/StateJson.cs、Core/AppController.cs | 人工 | 已实现【待验证】 |
| UI-20（冲突提示展示） | §14.9 与 §14.16 | windows App/Core/SyncCoordinator.cs；android ui/TodayFragment.java | conflict-notice2.ps1、conflict-notice3.ps1 | **部分达标**（Windows 已闭环 / 安卓未修复，G-03） |

### 5.4 EN 类与 NF 类

| 需求组 | SPEC | 实现位置 | 验证手段 | 状态 |
|---|---|---|---|---|
| EN-01 ~ EN-05（零依赖 / 前端加载 / 原子写 / 返回完整状态 / 损坏备份） | §3、§6、§8、§13.3 | package.json；index.html；public/js/*.js；server/store.js；server/api/_common.js | node --test（api.test.js 等）；文件核对 | 全部已实现【实测】 |
| EN-06 ~ EN-08（安卓依赖 / JSON 解析器 / 签名与版本） | §12.3、§12.4、§14.13 | android/gradle/libs.versions.toml；android/app/build.gradle；android json/Json.java；ui/AboutFragment.java；.gitignore | android JsonTest.java（9 个用例）；文件核对 | 已实现【实测】 |
| EN-09 ~ EN-12（桌面依赖 / 单实例 / 发布形态 / parity 脚本） | §13.1、§13.2、§13.8、§14.10 | windows/src/PomodoroPromise.App/PomodoroPromise.App.csproj；Core/SingleInstanceGuard.cs；windows/tools/parity 三个文件 | 文件核对；parity.ps1；人工 | 已实现【待验证】 |
| EN-13 与 EN-14（SPEC 只追加 / 不改 public/） | §12、§13、§14、§15 | docs/SPEC.md；public/ | git diff --numstat | 已实现【实测】 |
| EN-15 与 EN-16（配置项化 / 统计输出一致） | §11、§9.1 | server/config.js；server/domain/stats.js:88 buildStats；server/api/records.js:47 | 代码核对；parity r13-build-stats | 已实现【实测】 |
| NF-01（性能） | §9、§12.1、§14.8、§14.9、§15.5 | android ui/AppController.java:57 与 :424-429；windows App/Core/SyncCoordinator.cs:100 | 代码核对 + 人工计时 | 部分已实现；响应时间基线**未量化** |
| NF-02（可靠性） | §6、§8、§12、§13.3、§14.12 | server/store.js；server/api/_common.js；android service/PomodoroService.java | node --test；人工 | 已实现【实测（部分待验证）】 |
| NF-03（可用性） | §9.3、§14.8、§14.12 | server/api/_common.js:8；android ui/AppController.java 与 TodayFragment.java | 人工 | 已实现【待验证】 |
| NF-04（可访问性） | §15.6、§15.7 | android TimerRingView 与 SlotsView、res/values/dimens.xml；windows Shell 与 Views；**tools/contrast-check.js** | contrast-check.js（实测 18 项通过）；uiautomator dump；ui-verify.ps1 | 对比度已实测通过；其余待验证 |
| NF-05（兼容性） | §12.4、§13.1、§13.8 | android/app/build.gradle；windows/src/*.csproj；package.json | 文件核对 | 已实现【实测】 |
| NF-06（安全） | §12.2、§12.4、§13.7 | server/index.js 的 isAuthorized、timingSafeEqual、readBody；三端令牌存储；.gitignore；android res/xml/network_security_config.xml | server/__tests__/auth.test.js；文件核对 | 已实现【实测（明文放行范围待验证）】 |
| NF-07（可维护性） | §13.8、§14.10 及各节约定 | server/__tests__/settings-key.test.js；windows/tools/parity/；docs/RELEASE-NOTES.md 第 4 节 | node --test；parity.ps1 | **规范常量断言不完整**（G-05） |
| NF-08（零配置启动） | §3、§13.8、§14.13 | index.html；public/js/api.js；windows/release/番茄承诺.exe | 浏览器实测；人工 | 已实现【待验证】 |

### 5.5 SPEC 章节反向覆盖核对（无遗漏声明）

| SPEC 章节 | 产生的需求 |
|---|---|
| §0 三项决策 | EN-01、EN-15、NF-08（注：§0 的"本期不写安卓代码"已被 §12 显式豁免，故不以 §0 为唯一依据） |
| §1 目标 | R1~R15、UI-01~UI-08 |
| §2 排除项 | Won't 集 OOS-01 ~ OOS-14（阶段 1 文档 §2.3） |
| §3 技术栈 | EN-01、EN-02、EN-15、NF-05、NF-08 |
| §4 架构 | SY-01、EN-04 |
| §5 目录结构 | EN-02、EN-03 |
| §6 数据模型 | EN-03、EN-04、EN-05、SY-04 |
| §7 规则清单 | R1~R15 |
| §8 API 契约 | EN-04、UI-08、NF-02-4（§8 的 22 行表对应 23 个端点；§14.6 新增 3 个同步端点，实测合计 26） |
| §9 前端规格 | UI-01~UI-08、R15 |
| §10 DoD | EN-01、EN-03、R1、R6、R13、NF-02 |
| §11 后续阶段 | EN-15 |
| §12 安卓端 | SY-08 ~ SY-12、UI-18、EN-06 ~ EN-08、NF-05-1 |
| §13 桌面端 | SY-13 ~ SY-16、UI-16、UI-17、UI-19、EN-09 ~ EN-12 |
| §14 同步 | SY-01 ~ SY-19、UI-15、UI-20 |
| §15 视觉与无障碍 | UI-09 ~ UI-14、NF-04-2 |

> **声明**：SPEC 全部 16 个章节（含 §0）均在本文档 §5.5 中有对应需求，**无遗漏章节**。

---

## 6. 需求缺口清单

> 缺口分两类：
> - **【实现缺口】**：SPEC 已写、实现未做或做得不一致 → 应改实现；
> - **【规范缺口】**：实现已有能力但 SPEC 未写，或应有而未写 → 应由用户追加 SPEC（SPEC 只许追加，不许删改）。

### 6.1 P0 级缺口（阻断阶段 5 逐条验收）

#### G-01 【实现缺口】R2「计时中禁止切换活动」在三端与服务端全部缺失

- **现状**：SPEC §7 R2 的可观察验收写明"计时中切换活动入口被禁用；切换只发生在响铃或休息之后"。实测：服务端 rules.js:129 pickActivity 与 C# Rules.cs:306 PickActivity **都只检查在今日待办中与已完成**，**不检查 timer.status**；三端 UI 的"设为当前活动"控件在计时中**未禁用**（public/js/views/today.js:176-180；android TodayFragment.java:371-387；windows TodayView.xaml.cs:233）。
- **为什么是 P0**：这是 SPEC **逐条可验收**表里的硬条款，也是原书第 3 章"当下清单"的核心纪律；阶段 5"对照需求逐项核验"时必然判不通过。
- **建议需求编号**：**R2-AC1 与 R2-AC2**（在 R2 下补充两条可判定 AC）；或新增 **EN-17 规则守卫对等性**。
- **建议描述**：
  > R2-AC1：番茄钟处于 running 或 paused 时，三端"设为当前活动"控件**必须不可用**并给出说明文案；服务端 POST /api/today/pick 在计时中**必须返回 400** 且 today.currentActivityId 不变。
  > R2-AC2：该项修改**必须同时**落在 server/domain/rules.js 与 windows/src/PomodoroPromise.Domain/Rules.cs 两处，并新增 1 条 parity 用例，保证双实现不漂移。

#### G-02 【实现缺口】离线改活动标题后，今日待办标题不同步（§14.8 口径与实现不符）

- **现状**：SPEC §14.8 把"今日待办条目的 title"列入安卓端离线可写范围。实测：客户端 handleOfflineWrite（android ui/AppController.java:565-623）**只识别** PUT /api/settings 与 PATCH /api/activities/id 两条路径，无独立的 today/committed 路径；且服务端 push 的 activity 分支（server/sync/entities.js:161-176）**只写 state.activityList，不级联 today/committed 的 title**，而在线路径 PATCH /api/activities/id **会级联**（server/api/activities.js:42-44）。
- **后果**：离线改完标题联网后，**清单显示新标题、今日待办显示旧标题**，且无任何提示。
- **建议需求编号**：**SY-09** 补充 AC，或新增 **SY-20 离线写与在线写的投影一致性**。
- **建议描述**：
  > SY-09-AC3：安卓端离线修改**已承诺活动**的标题后，联网同步完成时，服务端的 today/committed/<activityId>.title **必须与 activityList/<activityId>.title 一致**；在线与离线两条路径**必须产生同一结果**。
  > 验证：服务端单测——先 push 一条含 title 的 activityList 变更，断言 today/committed 中对应条目 title 同步更新。

#### G-03 【实现缺口】同步冲突提示驻留时长无要求：Windows 侧已修复，安卓侧仍会被后续提示冲掉

- **现状**：SPEC §14.9 只要求界面提示"部分本地改动被服务端较新版本覆盖"，**未规定驻留时长**，也未规定"不被后续同步周期清除"。**复核（2026-12-10 晚）**：Windows 侧**已修复**（SyncCoordinator.cs:21 NoticeHoldSeconds = 15、:36 _noticeExpiresAtUtc、:162 noticeActive 判定），并新增 5 个 xunit 用例；**安卓端仍开放** —— TodayFragment.java:222-223 仍走 toast()，使用 Toast.LENGTH_LONG（约 3.5 秒），且新 Toast 会顶掉旧 Toast。
- **为什么是 P0**：数据被覆盖而用户没看见，是同步类应用最伤信任的缺陷；阶段 5 验收 SY-15 会直接判不通过。
- **建议需求编号**：**SY-15** 补充 AC，或新增 **UI-20 提示驻留与不覆盖规则**。
- **建议描述**：
  > SY-15-AC3：冲突与拒绝提示的**驻留时长不少于 15 秒**，且**不得**被后续自动同步周期清除；用户主动触发的同步**不得**重置正在展示的提示。
  > SY-15-AC4：提示需以**可被自动化观察的方式**呈现（Windows：可测试的状态字段；安卓：常驻提示条，**不得**仅用 Toast）。
  > 验证：Windows xunit 用例"push 返回冲突则紧接着执行一次同步则提示仍在"；安卓侧同构断言。

### 6.2 P1 级缺口

#### G-04 【规范缺口 + 实现待复核】安卓端 truncated 降级分支未见单测

- **现状**：服务端已实现并测试 truncated（server/api/sync.js:40；sync.test.js 有"since 早于 logMinRev 时 changes 标记 truncated"用例）。Windows 侧 PullAsync() 有 truncated 分支【实测】。安卓端需复核是否有等价分支与测试。
- **建议需求编号**：**SY-06** 补充 AC-SY-06-3。
- **建议描述**：
  > AC-SY-06-3：客户端收到 truncated 为 true 时**必须**改用 GET /api/sync/state 全量拉取，且**不得**把 truncated 的增量结果当作完整结果应用。安卓端须有对应单元测试。

#### G-05 【规范缺口】规范关键常量无可执行断言，改错不报错

- **现状**：LOG_LIMIT = 500（server/sync/log.js:19）与 CONFLICT_LIMIT = 200（同文件 :20）直接写在实现里，**既未在 SPEC §14.2 字段表登记，也无单测断言**；§14.2 只提了 500 条日志窗口，冲突记录上限 200 完全未记载。参照物：settings-key.test.js 已为设置键集合建立了守卫模式。
- **建议需求编号**：新增 **EN-18 规范常量守卫**。
- **建议描述**：
  > EN-18：SPEC 中出现的量化常量（LOG_LIMIT=500、CONFLICT_LIMIT=200、bufferDays 默认 10、longBreakEvery 默认 4 等）**必须**有单测断言其值；改动常量而未同步 SPEC 的改动**必须**使测试失败。
  > 同步修订 SPEC §14.2：补充 sync.meta、sync.logMinRev 两个字段，并说明 sync.conflicts 的保留上限。

#### G-06 【规范缺口】预估硬上限 99 未登记

- **现状**：SPEC §7 R5 只说"大于 7 必须拆分（UI 强提示）"，**未写服务端硬上限**；实现 rules.validateEstimate 对大于 99 的输入直接拒绝（parity 用例 r5-validate-too-large-rejected 期望报错文案含"上限 99"）。
- **建议需求编号**：**R5** 补充说明，或新增 **EN-19 输入边界登记**。
- **建议描述**：
  > R5 补充：服务端对 estimate 的**硬上限为 99**；7 小于 estimate 且不大于 99 时**允许创建但必须返回拆分提示**（不阻断）；estimate 大于 99 时返回 400。UI 侧的"必须拆分"为提示性约束，不阻断输入。

#### G-07 【规范缺口】元数据存放位置与 §14.2 数据模型示例不符

- **现状**：SPEC §14.2 的示例把 updatedAt / fieldUpdatedAt / rev 写成**实体上的内联字段**，§14.15 也登记为"实体级"。实测：实现把三者统一放在 **state.sync.meta 侧表**（按 path 索引），实体对象上**没有**这些字段；data/state.json 实测亦如此。
- **影响**：不破坏功能（客户端不需要这些字段），但**规范与实现不一致**，阶段 5 逐条核对时会判"不符"。
- **建议需求编号**：**SY-04** 补充说明（建议以 SPEC 追加勘误处理）。
- **建议描述**：
  > SY-04 补充：实体的 updatedAt / fieldUpdatedAt / rev **不内联在业务对象上**，而是集中存放于 state.sync.meta（键为实体路径）。变更日志 sync.log 与冲突记录 sync.conflicts 同为顶层 sync 段字段；sync.logMinRev 记录被裁剪条目的最大 rev，是 truncated 判定的必要依据。

#### G-08 【规范缺口】冲突记录被静默裁剪，用户不可见

- **现状**：CONFLICT_LIMIT = 200，超出后最旧优先丢弃（server/sync/log.js:105-106）。SPEC 未登记该上限，也没有要求任何界面提示。
- **建议需求编号**：**SY-03** 补充 AC，或新增 **SY-21 冲突可见性**。
- **建议描述**：
  > SY-03-AC5：sync.conflicts 被裁剪时，**必须**在服务端日志中输出一次告警（含被丢弃条数），**不得**静默丢弃；被丢弃的冲突数**必须**可从某个计数接口或日志中查得。

### 6.3 P2 级缺口（规范已有或体验改进）

| # | 类型 | 现状 | 建议需求编号 | 建议描述 |
|---|---|---|---|---|
| G-09 | 【规范缺口】 | §14.8 离线可写白名单的第三项（今日待办条目的 title）在客户端**没有独立路径分支**，由活动 title 间接覆盖 | SY-09 | 在 §14.8 明确：离线可写路径为 settings/key 与 activityList/id 的 title 与 estimate；"今日待办条目的 title"**由活动条目 title 派生**，不作为独立 LWW path 推送。 |
| G-10 | 【规范缺口】 | 三端冲突提示**文案不同**（Windows"部分本地改动被服务端较新版本覆盖（N 处）"、安卓"部分本地改动被服务端较新版本覆盖：路径"） | UI-20 | 统一**语义**（同一句话），呈现形式可不同；并统一冲突计数的展示。 |
| G-11 | 【规范缺口】 | 服务端启动只打印回环地址，用户需自己查局域网 IP 才能让手机连上 | EN-15 | 启动时**同时打印局域网可访问地址**（如 http://192.168.x.x:3017/），或提供 PP_HOST=0.0.0.0 的一键脚本。 |
| G-12 | 【规范缺口】 | LWW 依赖客户端时钟，两端时钟偏差会导致静默覆盖，**无任何提示** | SY-03 | 新增客户端与服务端时钟偏差检测：偏差大于 60 秒时在同步状态条提示校时；冲突提示文案区分"服务端值较新"与"疑似时钟偏差"。 |
| G-13 | 【规范缺口】 | **复核：已闭环** —— CI（.github/workflows/ci.yml，5 个 job）、README mermaid 架构图、docs/DEMO.md、App 层测试工程均已落地 | EN-20 | **已于 2026-12-11 在真实 runner 实跑全绿**（run 48772786008，五个 job 全通过）；规范侧可把证据链登记为正式要求。 |
| G-14 | 【规范缺口】 | 安卓离线时承诺、画 X、中断标记、完成、计时、回顾全不可用，与"随手记录中断"的使用直觉冲突 | SY-09 / R7 | 评估"记一次中断"降级为**纯本地追加**（只写 today/unplannedUrgent 的一条本地记录并标记待同步，不含任何规则判定）——该行为与 §12.1 不冲突。**须先经 SPEC 追加授权。** |
| G-15 | 【规范缺口】 | 状态文件**无定期备份**策略，只有损坏时自动备份 | NF-02 | 增加：每次日切或每 N 次写入生成一份带时间戳的备份，保留最近 K 份；提供手工导出入口（Web 设置页已有导出，桌面端需补）。 |
| G-16 | 【规范缺口】 | 无响应时间基线与容量指标 | NF-01 | 定义：状态规模不超过 1000 活动与 365 记录时，读接口 P95 小于 200 ms；push 合并耗时小于 50 ms；明确不支持的规模上限。 |

### 6.4 缺口统计

| 类别 | P0 | P1 | P2 | 合计 |
|---|---|---|---|---|
| 【实现缺口】（改实现） | 3（G-01、G-02、G-03） | 0 | 0 | 3 |
| 【规范缺口】（改 SPEC，只能追加） | 0 | 5（G-04 ~ G-08） | 8（G-09 ~ G-16） | 13 |
| **合计** | **3** | **5** | **8** | **16** |

---

## 7. 阶段 2 准出判定与改进建议

### 7.1 准出条件对照（软件生命周期阶段 2）

| 准出条件（用户给定主线） | 本文档的达成情况 | 判定 |
|---|---|---|
| **范围与验收标准由产品、研发、测试、业务共同书面确认** | 本项目四个角色由**同一人**担任。本文档提供了全部待确认条目（§2 用户故事、§3 验收标准、§6 缺口清单、§7.3 待确认问题），但**尚未获得书面确认** | **待用户确认** |
| **每条需求可追溯** | 编号体系 5 类加追溯规则（§1.2）；§5 矩阵给出 SPEC 章节、实现位置（真实路径与行号）、验证手段、状态；§5.5 声明 **SPEC 全部 16 节无遗漏** | **达成** |
| **每条需求可验证** | 每条需求至少 1 条 AC；每条 AC 均含**判定方法与期望结果**；全部 AC 均指向具体的接口字段、文件路径、命令输出或界面元素；**无"运行正常""体验良好"类表述** | **达成** |
| **区分功能与非功能需求** | 功能类 R / UI / SY / EN 共 70 条；非功能类 NF 共 8 组（含 30 余条量化 AC） | **达成** |
| **明确验收标准（什么算做完）** | §3 全部需求均带 AC；状态字段区分"已实现【实测】/ 已实现【待验证】/ 部分不符 / 未实现" | **达成** |
| **需求优先级列表** | §2 MoSCoW：Must 26 条、Should 10 条（另有 Won't 14 条登记于阶段 1 文档） | **达成** |
| **用户故事或用例** | §2 共 36 条用户故事，格式 As a … I want … so that …，含端与优先级 | **达成** |

### 7.2 阶段 2 准出判定

> ## 有条件通过（Conditionally Passed）
>
> **判定理由**：
> 1. "可追溯""可验证""区分功能与非功能""明确验收标准""优先级列表""用户故事"六项准出要求**全部达成**，且全部内容基于本轮实测的仓库真实路径与真实命令输出，未发现编造；
> 2. **唯一未达成项是"由产品、研发、测试、业务共同书面确认"** —— 因为本项目四个角色由同一人担任，**确认动作只能由用户（规范所有者）本人完成**；
> 3. 另发现 **3 个 P0 级实现缺口**（复核后 G-03 的 Windows 侧已闭环，**安卓侧仍未闭环**）；其中 G-01（R2 守卫）、G-02（离线标题不级联）与 G-03 的**安卓侧**会直接导致**阶段 5 的逐条验收判不通过**，需在进入阶段 5 之前关闭。
>
> **结论**：本文档**可以作为 M1 里程碑的受控基线**进入 M2（系统设计），但**必须先由用户书面确认 §7.3 的 5 个问题**，并把 3 个 P0 缺口登记为阻断项。

### 7.3 需要用户书面确认的 5 个问题（最小集合）

| # | 问题 | 建议默认答案（若用户不回复即按此执行） | 影响范围 |
|---|---|---|---|
| **Q1** | G-01（R2 计时中切换活动无守卫）——补**实现**还是补**规范**？ | **补实现**：服务端与 C# 与三端 UI 同时加守卫，并加 1 条 parity 用例 | R2、阶段 5 验收 |
| **Q2** | G-02（离线改标题不级联）——服务端补级联，还是把 §14.8 白名单改成只覆盖 activityList 路径？ | **服务端补级联**（与在线路径行为一致，用户心智最一致） | SY-09、阶段 5 验收 |
| **Q3** | G-03（冲突提示驻留）——是否把"驻留不少于 15 秒且不被后续同步周期清除"**追加进 SPEC §14.9**？ | **追加进 §14.9**（PLAN-5 WS-4C 已按 15 秒排期，规范侧补一句即可闭环） | SY-15、UI-20、PLAN-5 D10 |
| **Q4** | §6 的 13 条【规范缺口】是否**一次性追加**为 SPEC §16（勘误与补充）？ | **追加为 §16**，只追加不删改，与 §15 体例一致 | 全局；避免阶段 5 逐条判"不符" |
| **Q5** | 是否接受**冻结本文档的编号体系**（R / UI / SY / EN / NF 加 AC 规则）作为阶段 3 至 5 的共同基准？ | **冻结**；后续新增需求只追加编号，不重排 | 阶段 3 / 4 / 5 的可追溯性 |

### 7.4 改进建议（按优先级）

#### P0（阻断阶段 5，必须在进入阶段 5 前关闭）

| # | 建议 | 责任 | 验收方式 |
|---|---|---|---|
| **P0-1** | 按 Q1 补 R2 守卫（server/domain/rules.js 与 windows Domain/Rules.cs **必须同时**，否则 parity 会红），三端 UI 同步禁用 | 领域负责人 | 新增 parity 用例与服务端单测；AC-R2-1 与 AC-R2-2 通过 |
| **P0-2** | 按 Q2 修 server/sync/entities.js 的 activity 分支，补 today/committed 的 title 级联并加单测 | 领域负责人 | 新增服务端单测；AC-SY-09-AC3 通过 |
| **P0-3** | 按 Q3 实现冲突提示 15 秒驻留：**Windows 侧已闭环**（复核）；**安卓侧改常驻提示条**（不得仅用 Toast）并补断言 | 客户端负责人 | 安卓侧常驻提示条 + 断言通过；Windows 侧见 §0.4 |
| **P0-4** | 按 Q4 追加 SPEC §16（13 条规范缺口勘误），只追加不删改 | 规范所有者 | git diff --numstat docs/SPEC.md 删除为 0 |
| **P0-5** | 补齐工程化证据链：CI、README mermaid 架构图、docs/DEMO.md、windows App 层测试工程 | 项目经理 | **复核：四项均已落地**；CI 已于 2026-12-11 在真实 runner 实跑确认全绿（run 48772786008） |

#### P1（应在本轮迭代内关闭）

| # | 建议 | 责任 | 验收方式 |
|---|---|---|---|
| **P1-1** | 复核并补齐安卓端 truncated 到全量降级分支及其单测（AC-SY-06-3） | 领域负责人 | 安卓单测新增 1 条 |
| **P1-2** | 为 LOG_LIMIT 与 CONFLICT_LIMIT 等规范常量建立可执行断言（EN-18） | 领域负责人 | 改常量即测试失败 |
| **P1-3** | 统一三端冲突提示语义与文案（UI-20） | 客户端负责人 | 三端文案对照表 |
| **P1-4** | 增加两端时钟偏差检测与提示（SY-03 补充） | 客户端负责人 | 手工构造正负 5 分钟时钟差验证 |
| **P1-5** | 启动时打印局域网可访问地址（EN-15 补充） | 运维 | PP_HOST=0.0.0.0 启动输出含局域网 IP |
| **P1-6** | 补 windows/src/PomodoroPromise.Domain/ISyncTransport.cs 抽象，让 SyncCoordinator 可被单测驱动（PLAN-5 W3） | 客户端负责人 | **复核：已落地**；余项为实跑 SyncNoticeTests 确认 5 个用例全绿（**本轮未执行**） |

#### P2（可排入下一轮）

| # | 建议 | 责任 |
|---|---|---|
| **P2-1** | 评估"离线记一次中断"的纯本地降级方案（G-14，需 SPEC 追加授权） | 领域负责人 |
| **P2-2** | 状态文件定期备份策略（G-15） | 领域负责人 |
| **P2-3** | 定义性能基线与容量上限（G-16 与 NF-01） | 项目经理 |
| **P2-4** | 桌面端补每日笔记的导出验证（UI-19 的落盘与导出链路） | 客户端负责人 |
| **P2-5** | 把 §5 追溯矩阵中的"实现位置"做成**可自动校验**的清单（脚本比对路径是否存在、行号是否仍命中），防止 SPEC 与实现继续漂移 | 项目经理 |

### 7.5 交给阶段 3 / 4 / 5 的接口（本文档的交付契约）

| 下游 | 从本文档取什么 | 交付形式建议 |
|---|---|---|
| **阶段 3（系统设计）** | §3 的 70 条功能需求与 §4 的 8 组非功能需求，作为"设计必须覆盖的需求全集"；§5 矩阵的实现位置，作为"已有实现的落点清单" | 概要与详细设计中每条模块标注其覆盖的需求编号 |
| **阶段 4（编码与开发）** | §6 的 P0 缺口作为本轮待办；§3 的 AC 作为自测脚本的断言来源 | 改动清单标注需求编号；提测说明逐条列出已自测的 AC |
| **阶段 5（测试与验收）** | §3 全部 AC 加 §5 矩阵加 §6 缺口清单，作为**验收矩阵的左列**；§5 的验证手段列作为测试用例的落点 | 验收结论必须逐条引用 AC 编号，**禁止"看起来能用"式结论** |

---

## 附录 B：本文档的统计与证据索引

### B.1 需求统计

| 类别 | 条数 | Must | Should | 已实现【实测】 | 已实现【待验证】 | 部分不符 | 未实现 |
|---|---|---|---|---|---|---|---|
| R（规则类） | 15 | 15 | 0 | 13 | 1（R15） | 0 | 1（R2） |
| UI（界面类） | 20 | 8 | 12 | 9 | 10 | 1（UI-20） | 0 |
| SY（同步类） | 19 | 17 | 2 | 14 | 3 | 2（SY-09、SY-15） | 0 |
| EN（工程类） | 16 | 12 | 4 | 12 | 4 | 0 | 0 |
| NF（非功能类） | 8 组 / 30 余条 AC | — | — | 4 组全实测 | 4 组待验证 | 1 组部分（NF-07） | 0 |
| **合计** | **70 条功能需求加 8 组非功能** | — | — | **48** | **18** | **3** | **1** |

### B.2 本轮执行的验证命令（可复现）

```powershell
cd 'D:/summer/Pomodoro Promise'
node --test "server/__tests__/*.test.js"     # => tests 67 / pass 67 / fail 0
node tools/contrast-check.js                # => 18 项全通过；token 不一致 0 项
git status --short                           # 只读
```

### B.3 本轮未执行、需在并行工作流结束后补跑的验证

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File windows/tools/parity/parity.ps1
dotnet test windows/tests/PomodoroPromise.Domain.Tests
cd android; ./gradlew.bat --offline :app:testDebugUnitTest
cd android; ./gradlew.bat --offline :app:assembleRelease
powershell -NoProfile -ExecutionPolicy Bypass -File android/tools/verify/android-sync-verify.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File windows/tools/verify/sync-verify.ps1
powershell -NoProfile -ExecutionPolicy Bypass -File windows/tools/verify/conflict-verify.ps1
```

### B.4 关键文件速查

| 主题 | 路径 |
|---|---|
| 硬规范（只读） | docs/SPEC.md（880 行，§0 至 §15） |
| 阶段 1 交付 | docs/LIFECYCLE/01-project-charter-and-feasibility.md |
| 需求追溯的实现锚点 | server/index.js（26 端点）、server/domain 的 rules 与 stats 与 timer、server/sync 四个模块、windows/src/PomodoroPromise.Domain 全部、android/app/src/main/java/com/xy/promisepromise 全部、public/js 全部 |
| 测试资产 | server/__tests__ 六个文件 67 用例、windows/tools/parity/cases.json 62 例、windows/tests/PomodoroPromise.Domain.Tests 四个文件 25 个 Fact、android/app/src/test 四个文件 26 个用例、tools/contrast-check.js |
| 验证脚本 | android/tools/verify 四个、windows/tools/verify 七个 |

---

> **文档结束**。阶段 2 交付。请用户（规范所有者）就 §7.3 的 Q1 至 Q5 给出书面确认；确认后本编号体系即可冻结，作为阶段 3 至 5 的共同基准。
