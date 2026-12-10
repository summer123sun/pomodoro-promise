# 测试与验收报告（阶段 5）

> 项目：番茄承诺 · Pomodoro Promise
> 仓库：D:/summer/Pomodoro Promise　审查角色：软件交付与质量顾问（阶段 5 测试与验收）
> 审查时间：2026-12-10　基线 commit：c54b7ad　工作区：PLAN-5「三端 UI 美化」批次进行中
> 配套文档：03-system-design-specification.md（阶段 3）、04-coding-and-self-test-report.md（阶段 4）
> **本次为只读审查**：仅执行 node --test 与纯 Node 只读脚本；未跑 gradle / dotnet / 模拟器，相关结论标注「待父会话复验」。

---

## 1. 测试策略与分层

### 1.1 分层策略

| 层 | 验证对象 | 手段 | 工具（零依赖路线） | 本次状态 |
|---|---|---|---|---|
| **单元测试 L1** | 领域规则 R1~R15、计时状态机、统计、原子写、JSON 解析、符号判定 | 纯函数 / 领域对象直接断言 | Node 内置 `node:test`；JUnit 4（JVM）；xunit | 服务端 **本次实测**；安卓 / Windows **既有记录，待复验** |
| **契约测试 L2** | HTTP 端点形状、错误码、鉴权、同步 3 端点契约 | 起真实 `http.Server`，用 `fetch` 打真实请求；测试数据文件隔离到独立临时目录 | Node 内置 fetch + node:test | 服务端 **本次实测**（api/auth/sync 三个文件） |
| **集成测试 L3** | 概要设计的模块间协作：领域层↔API 层↔存储层↔同步层 | 同一输入分别喂给 JS 规则与 C# 规则，输出 JSON **逐字节比对**（canonical JSON + 原始键序两重比对） | `windows/tools/parity/`（62 例） | **产物复核通过**（62/0）；**当前代码全量重跑待父会话复验** |
| **系统测试 L4** | 端到端业务流程、跨端同步、双向可见性 | 真实窗口 / 真实模拟器驱动 + 状态回读断言 | Windows：`UIAutomationClient`（按 `AutomationId` 定位 + `InvokePattern`）；Android：`adb` + `uiautomator dump` + `input tap` | **既有记录**（SPEC §12.7、PLAN-4 §5）；**待父会话复验** |
| **验收测试 L5** | 系统需求与业务目标是否达成 | 逐条对照 SPEC §7 / §9 / §12 / §13 / §14 核验，给「通过 / 有条件通过 / 不通过」 | 本文档 §5 | 本次完成 |
| **UI 自动化 L6** | 界面可达性与关键交互 | **零依赖路线**：adb + uiautomator + PrintWindow | `android/tools/verify/`、`windows/tools/verify/` | 脚本**已存在**；PLAN-5 的 `ui-test.js`/`ui-test.ps1`/报告 **尚未产出** |

### 1.2 零依赖路线的具体体现（这是本项目的测试风格约束，不是妥协）

| 约束 | 落地方式 | 出处 |
|---|---|---|
| 不引入测试框架 | 安卓用 JUnit 4（既有依赖）；Windows 用 xunit 官方模板；服务端用 Node 内置 `node:test` | SPEC §3、§13.2 |
| 安卓 UI 自动化不用 Appium / Espresso | `adb` + `uiautomator dump` 解析 XML + `input tap` / `input text`；**API 驱动停表**规避 dump 因动画失败 | `android/tools/verify/ui.js:1-14`、PLAN-5 §4 |
| Windows UI 自动化不用 WinAppDriver | PowerShell 5.1 + `UIAutomationClient`，按 `AutomationProperties.AutomationId` 定位 | `windows/tools/verify/ui-verify.ps1`、PLAN-3 C11 |
| **截图不泄露用户桌面** | 主面板：`PrintWindow(PW_RENDERFULLCONTENT)` 只渲染目标窗口；托盘：UIA 取 `BoundingRectangle` 只裁小方块；**禁止整屏抓屏** | `windows/tools/verify/capture.ps1:7`、`capture-tray.ps1`、PLAN-3 C12 |
| 对比度不靠目测 | `node tools/contrast-check.js` 直接解析两端色板 XML 计算 WCAG 对比度 | SPEC §15.7；**本次实测通过（0 项不达标、0 项 token 不一致）** |

### 1.3 测试数据隔离

| 端 | 机制 | 证据 |
|---|---|---|
| 服务端 | `PP_DATA_FILE` 指向 `fs.mkdtempSync` 独立临时目录；`test.after` 中 `fs.rmSync` 清理 | `server/__tests__/api.test.js:9-12`、`auth.test.js:9-13` |
| Windows | `PP_DATA_FILE` / `PP_SYNC_FILE` 环境变量指向工作目录 | `windows/tools/verify/conflict-notice3.ps1:9-14` |
| Android | 应用私有 SharedPreferences；端到端脚本用独立服务端数据文件 | `android/tools/verify/android-sync-verify.ps1` |

> **本次执行未污染仓库**：跑完 67 个用例后 `git status --short` 与跑之前完全一致（无新增改动）。

---

## 2. 测试计划与用例清单

> 说明：编号 `TC-S-xx` = 服务端单元；`TC-C-xx` = HTTP 契约；`TC-P-xx` = parity 双实现；`TC-A-xx` = 安卓；`TC-W-xx` = Windows；`TC-SY-xx` = 同步。**「命令」列给出可直接执行、可复现的命令**。

### 2.1 服务端单元与契约（本次已执行）

| ID | 目标 | 前置条件 | 步骤 | 预期结果 | 命令 |
|---|---|---|---|---|---|
| TC-S-01 | R1 放弃作废 | 有一活动 + 今日承诺 | start(focus) → stop(void) | pomodorosCompleted 不变；voidedCount +1；status=idle | `node --test "server/__tests__/*.test.js"` |
| TC-S-02 | R3 中途停下 | 计时 running | start → pause → stop(void) | 半截钟不计入任何统计 | 同上 |
| TC-S-03 | R4 分桶 | 有 25 与 40 分钟两种钟 | 各结算一次 | `pomodorosByMinutes` 分两桶；40 分钟不进 25 分钟的日计数 | 同上 |
| TC-S-04 | R5 整数预估 | 无 | validateEstimate(1.5 / -1 / 100 / "x") | 抛 RuleError，statusCode=400 | 同上 |
| TC-S-05 | R6 重估序列 | 承诺 2 格活动 | 画满 2 格 → 再画 | 先追加 circle，level=1；再满 → 追加 triangle，level=2 | 同上 |
| TC-S-06 | R6 重估数量 | 同上 | reestimateCount=2 | 追加 **2** 个 circle（不是固定 1） | 同上 |
| TC-S-07 | R7/R8/R9 中断 | 计时 running | mark(internal/external) | 标记落库；**endsAt 不变**；计时继续 | 同上 |
| TC-S-08 | R10 超流量软提示 | 历史日均产能较低 | commit 超出总量 | 返回 warnings，**不阻断**（200） | 同上 |
| TC-S-09 | R11 四阶段 | 当日有记录 | review 依次四阶段 | stages 逐项置 true；visualized 后 reviewed=true | 同上 |
| TC-S-10 | R12 误差符号 | 已完成活动 | 完成消耗多于预留 | estimateError 为负；高估为正 | 同上 |
| TC-S-11 | R12 重估次数 | 1 条活动有 circle | countReestimates | = 1 | 同上 |
| TC-S-12 | R13 鼓 | 构造历史记录 | avgDailyPomodoros | = 窗口内日均；无历史 → 退回当日值 | 同上 |
| TC-S-13 | R13 绳子 | 缓冲区 vs 目标 | drumBufferRope | 过剩 / 萧条 / 平衡三态判定正确 | 同上 |
| TC-S-14 | R14 唯一当前活动 | 2 条承诺 | pick 另一条 | currentActivityId 唯一 | 同上 |
| TC-S-15 | G4 跨日 | 昨日有数据 | 跨自然日后读状态 | 昨日归档进 records；今日待办清空 | 同上 |
| TC-S-16 | 惰性结算 | 计时到点但未 ack | 读状态 | 自动结算（不依赖前端回执） | 同上 |
| TC-S-17 | 键名守卫 | 无 | 读初始状态设置键 | 键集合与 §6 **完全一致**（多/少/拼错都失败） | 同上 |
| TC-C-01 | 状态端点 | 服务起 | GET /api/state | 200，ok=true，含 settings/activityList/today | 同上（api.test.js） |
| TC-C-02 | 鉴权 401 | PP_TOKEN 非空 | 不带 / 带错 / 格式错 token | 均 401 且 error=未授权 | 同上（auth.test.js） |
| TC-C-03 | 静态资源不鉴权 | PP_TOKEN 非空 | GET / 与 /styles.css 与 /js/api.js | 200，且 **不是** 401 | 同上 |
| TC-C-04 | 非 /api 路径 | 同上 | GET /not-exist-path | 404（**不是** 401） | 同上 |
| TC-C-05 | 原子写 + 持久化 | 无 | 写后检查文件 | state.json 存在；**无 .tmp 残留**；清缓存重读数据不变 | 同上 |
| TC-C-06 | 导入覆盖 | 无 | POST /api/import | 覆盖成功；格式不正确 → 400 | 同上 |

### 2.2 双实现 parity（JS ↔ C#，62 例）

| ID | 目标 | 代表用例 | 预期 | 命令 |
|---|---|---|---|---|
| TC-P-01 | R1/R3 作废与暂停后放弃 | r1-void, r1-void-after-pause | 两侧输出逐字节一致 | `windows/tools/parity/parity.ps1` |
| TC-P-02 | R5 预估校验全分支 | r5-validate-{zero,three,string,fraction-rejected,negative-rejected,too-large-rejected,nonnumber-rejected} | 一致 | 同上 |
| TC-P-03 | R6 重估 | r6-reestimate-first-tier, r6-reestimate-needs-split, r6-reestimate-count-not-one | 一致 | 同上 |
| TC-P-04 | R7/R8/R9 中断 | r7-internal-mark, r8-external-mark, r9-mark-does-not-stop-timer | 一致 | 同上 |
| TC-P-05 | R10 承诺与超量提示 | r10-commit-activities, r10-commit-merge-keeps-progress, r10-commit-overflow-warning | 一致 | 同上 |
| TC-P-06 | R11 回顾 | r11-review-four-stages, r11-review-invalid-stage | 一致 | 同上 |
| TC-P-07 | R12 口径 | r12-estimate-error-sign, r12-reestimate-count | 一致 | 同上 |
| TC-P-08 | R13 统计 | r13-drum-average, r13-no-history-falls-back, r13-rope-target, r13-rope-scarce, r13-build-stats | 一致 | 同上 |
| TC-P-09 | R14 | r14-pick-single-current | 一致 | 同上 |
| TC-P-10 | R4 分桶 | r4-buckets-not-merged | 一致 | 同上 |
| TC-P-11 | 惰性日切 / 惰性结算 | g4-day-rollover, lazy-settle | 一致 | 同上 |
| TC-P-12 | API 层语义 | api-activities-* / api-today-* / api-timer-full-flow / api-records-list / api-settings-* 共 12 例 | 一致 | 同上 |
| TC-P-13 | 同步实体抽取 | sync-extract-entities, sync-extract-no-meta | 一致 | 同上 |
| TC-P-14 | LWW 各分支 | sync-merge-{client-newer-wins, equal-timestamp-server-wins, missing-timestamp-server-wins, client-only-field-wins, client-new-entity, client-delete-newer, client-delete-conflict, server-deleted-client-older, server-deleted-client-newer, settings-field-level, settings-block, today-field-wrapper} 共 12 例 | 一致 | 同上 |
| TC-P-15 | 差分捕获 | sync-stamp-diff-mixed, sync-stamp-diff-no-change | 一致 | 同上 |

### 2.3 同步（§14）

| ID | 目标 | 步骤 | 预期 | 命令 |
|---|---|---|---|---|
| TC-SY-01 | 3 端点契约 | GET /api/sync/state；GET /api/sync/changes?since=0；POST /api/sync/push | 出参形状符合 §14.6 | `node --test "server/__tests__/*.test.js"` |
| TC-SY-02 | rev 单调 +1 | 连续写两次 | rev 每次 +1；changes 按 rev 升序 | 同上 |
| TC-SY-03 | LWW 六分支 | 构造更晚 / 相等 / 缺时间戳 / 仅客户端有 / 仅服务端有 | 与 §14.4 裁决表一致 | 同上 |
| TC-SY-04 | 删除裁决 | 客户端删（更晚 / 更早）；服务端删 | 生效 / 保持 + delete 冲突 | 同上 |
| TC-SY-05 | 冲突记录 | 触发服务端胜出 | 写入 sync.conflicts，**不阻塞同步** | 同上 |
| TC-SY-06 | 日志裁剪 | 写入 > 500 条 | log 只剩 500；logMinRev 记录被裁 rev | 同上 |
| TC-SY-07 | truncated | since < logMinRev | changes 返回 truncated=true（客户端须转全量） | 同上 |
| TC-SY-08 | 迁移语义 | 载入无 fieldUpdatedAt 的旧状态 | 服务端补齐时间戳；更早的客户端改动**不覆盖** | 同上 |
| TC-SY-09 | push 规则校验 | push 小数预估 / 未知路径 | 拒绝该条并回报错误，其余照常 | 同上 |
| TC-SY-10 | 双向可见（手机写→电脑看到） | 手机新建活动；**电脑不重启、不做任何写操作** | ≤10 秒后电脑端出现同一活动；证据含 rev 变化 | `android/tools/verify/android-sync-verify.ps1` + `windows/tools/verify/sync-verify.ps1` |
| TC-SY-11 | 双向可见（电脑写→手机看到） | 电脑新建活动 / 改设置；**手机不重启、不做任何写操作** | ≤10 秒后手机端出现；证据含 rev 变化 | 同上 |
| TC-SY-12 | 同字段冲突提示 | 两端改同一字段 | 按 LWW 裁决；**被覆盖的一端**出现冲突提示（Android 提示条 / Windows 界面提示） | `windows/tools/verify/conflict-notice3.ps1` |
| TC-SY-13 | 冲突提示驻留（WS-4C） | 触发冲突 → 紧接一次同步 | 提示**至少 15 秒内**不被冲掉 | `dotnet test windows/PomodoroPromise.sln`（SyncNoticeTests 5 例） |
| TC-SY-14 | 增量而非全量 | 观察同步请求 URL | 命中 `/api/sync/changes?since=<lastRev>`，**since 递增** | 抓包 / 日志 |
| TC-SY-15 | 安卓离线可写范围 | 断网 | 改设置标量 / 活动标题 / 预估 / 今日待办标题 → 允许；承诺 / 画 X / 中断 / 完成 / 计时 / 回顾 → **禁用并提示** | `android/tools/verify/android-sync-verify.ps1` |
| TC-SY-16 | 后台响铃 | 模拟器启动短钟 → 切后台 / 锁屏 | 通知出现且倒计时走字 → 到点响铃 → `POST /api/timer/ack` **只发生一次** | `android/tools/verify/background-ring-verify2.js` |

### 2.4 安卓 / Windows / Web（系统层）

| ID | 目标 | 预期 | 命令 |
|---|---|---|---|
| TC-A-01 | 四视图可达 | 今日 / 清单 / 回顾 / 设置 均可切换渲染 | `node android/tools/verify/ui.js`（PLAN-5 的 ui-test.js 尚未产出） |
| TC-A-02 | 符号渲染 | 方格 / 圆 / 三角 + X + 撇号 + 减号 + U 与服务端 slots 顺序一致 | 安卓 JUnit SlotOrderTest / SlotSymbolTest |
| TC-A-03 | JSON 解析 | 自研解析器对嵌套 / 转义 / 数值边界的处理 | 安卓 JUnit JsonTest（9 例） |
| TC-W-01 | 四页面板完整流程 | 新建活动 → 勾选提交今日承诺 → 启动番茄钟 → 放弃作废（计数不增、作废 +1）→ 清单编辑/删除 → 回顾四阶段（reviewed=true）→ 设置保存生效，**每步有回读断言** | `powershell -NoProfile -ExecutionPolicy Bypass -File windows/tools/verify/ui-verify.ps1` |
| TC-W-02 | 便签形态 | 置顶、可拖动、贴边 24px 内折叠成 44px 胶囊、悬停 ToolTip、单击展开、拖离脱离贴边 | 同上（PLAN-3 DoD D5） |
| TC-W-03 | 托盘 | 常驻不占任务栏、图标可见、右键菜单可用、Explorer 重启后可恢复 | 同上（PLAN-3 DoD D6） |
| TC-W-04 | 截图隐私 | 交付截图画面中**不得出现用户桌面的任何其他内容** | `capture.ps1` / `capture-tray.ps1` |
| TC-W-05 | 单实例锁 | 第二个进程启动时把已有主面板带到前台，而非直接退出 | `windows/src/.../Core/SingleInstanceGuard.cs` |
| TC-UI-01 | 对比度 | 正文/次要文字/按钮文字 ≥ 4.5:1；非文字标记 ≥ 3:1 | `node tools/contrast-check.js`（**本次实测通过**） |
| TC-UI-02 | 响应式 375px | 四件套全部可操作（R15） | 人工 / 截图验收（**无自动化用例**） |

---

## 3. 实际执行结果

### 3.1 本次实际执行（服务端）

命令与环境：

~~~
命令：node --test "server/__tests__/*.test.js"
工作目录：D:summerPomodoro Promise
Node：v24.14.0
Shell：Windows PowerShell 5.1（windows-powershell）
时间：2026-12-10
~~~

**原始结果（未加工）**

~~~
ℹ tests 67
ℹ suites 0
ℹ pass 67
ℹ fail 0
ℹ cancelled 0
ℹ skipped 0
ℹ todo 0
ℹ duration_ms 240.2753
~~~

**逐用例结果（全 67 条，节选 24 条关键用例）**

~~~
✔ GET /api/state 返回完整状态
✔ POST /api/activities 拒绝小数预估
✔ POST /api/activities 预估 > 7 返回拆分提示（不阻断）
✔ 完整流程：建活动 -> 勾选 -> 提交为今日待办 -> 出现方格
✔ POST /api/today/mark 记中断标记且不打断计时
✔ POST /api/timer/stop 作废：不计数，voidedCount +1
✔ POST /api/today/slot 画 X 并触发重估
✔ POST /api/review 四阶段留痕并置 reviewed
✔ GET /api/stats 返回鼓-缓冲区-绳子与三项统计
✔ GET /api/records 返回记录表（日期倒序 + 今日实时行）
✔ PUT /api/settings 更新设置并校验范围
✔ 持久化：原子写（无 .tmp 残留），重启后数据仍在
✔ POST /api/import 覆盖状态
✔ PP_TOKEN 非空时：缺少 Authorization 头 -> 401 未授权
✔ 静态资源不鉴权：/styles.css 与 /js/api.js 可直接访问
✔ R1 放弃番茄钟：该钟作废，计数不变，voidedCount +1
✔ R1/R3 中途停下：暂停后放弃，半截钟不计入统计
✔ R6 方格填满未完成 -> 追加圆圈；圆圈填满未完成 -> 追加三角形
✔ R12 低估为负：高估为正
✔ R4 不同长度的番茄钟分桶统计，不合并比较
✔ R7/R8/R9 中断只做标记，计时继续跑
✔ R14 任一时刻只有一个当前活动
✔ 初始状态的设置项键集合与 §6 完全一致（键名漂移守卫）
✔ R10「超过日均产能」软提示端到端触发（回归：静默失效不报错）
✔ R13 鼓 = 近 7 日标准长度番茄钟日均值（历史不足则用现有天数平均）
✔ LWW：客户端时间戳更晚 -> 取客户端的值
✔ LWW：时间戳相等 -> 以服务端为准，并记录冲突
✔ 变更日志按 500 条裁剪（并记录 logMinRev）
✔ 差分捕获：没变化的字段不应重新盖章（否则会盖掉客户端的时间戳）
✔ 迁移语义：客户端更早的改动不覆盖服务端现有值（服务端优先）
✔ push 在服务端做规则校验：小数预估被拒绝并回报错误
~~~

**副作用核查**：执行前后 `git status --short` 完全一致，**未产生任何仓库改动**（测试数据文件写在系统临时目录，测试结束自行清理）。

### 3.2 本次实际执行（parity 产物复核，纯 Node，不触发 dotnet 构建）

命令：

~~~
node windows/tools/parity/parity.js compare windows/tools/parity/cases.json windows/tools/parity/.out/js-output.json windows/tools/parity/.out/cs-output.json
~~~

结果：

~~~
PARITY_CASES 62 FAILED 0
~~~

**限定条件（必须随结论一起读）**：

1. 这是对 **2026-12-06 01:49 产出的既有产物**做复核，**不是**在当前工作区重新生成；
2. 自 2026-12-06 起，`server/sync/*`、`server/api/*`、`server/index.js`、`server/domain/*` 的 `git diff --numstat` **均为空**（规则与合并逻辑未变）；Windows 侧仅 `SyncClient.cs`（HTTP 传输层，不参与 parity 比对）有改动 → **合并规则一致性结论仍成立**；
3. **完整重跑（需要 dotnet）待父会话复验**。

### 3.3 本次实际执行（对比度）

命令：`node tools/contrast-check.js` → 输出 **「对比度未达标 0 项；token 不一致 0 项」**，且三端 token 浅/深两套逐项**一致**（tomato / tomato-dark / on-primary / paper / card / ink / muted / line / line-strong / ok / warn / danger 全部对齐）。与 SPEC §15.7 记录一致。

### 3.4 本次实际执行（R13 口径与 R2 行为复核）

**R13 口径实测**（直接调用 `server/domain/stats.js`）：

~~~
构造：距今 1/2/3/6/7/8/20 天各一条记录（各 10 个番茄），today.pomodorosCompleted = 2
avgDailyPomodoros(7) = 10        → 窗口外的第 7、8、20 天不参与
构造：仅第 1 天 6 个、第 2 天 12 个
avgDailyPomodoros(7) = 9         → 只对「有记录的天」取平均
无任何历史记录
avgDailyPomodoros(7) = 2         → 退回当日值
~~~

**结论**：实现窗口 = `[今天-6, 今天-1]`（**6 个自然日**），当日记录**不参与**平均。与 SPEC §7 R13 字面「近 7 日」相差一天（详见 04 报告 D-6）。两套实现一致（parity `r13-drum-average`），属口径定义问题。

**R2 行为实测**（直接调用领域层）：

~~~
state = 初始状态 + 两个活动（a_1 / a_2）→ commitActivities → pickActivity(a_1) → startTimer(focus, a_1)
timer.status = running, timer.activityId = a_1
调用 pickActivity(a_2) → **未抛错**，today.currentActivityId 变为 a_2
timer.activityId 仍为 a_1
~~~

**结论**：R2「一个番茄钟内不切换活动」在**服务端未强制**；且结算时画 X 落在原活动（a_1），与界面焦点（a_2）不一致。三端 UI 的「切换当前活动」按钮均**无禁用逻辑**（Android 仅对 finish / undo / mark 做条件禁用，pick 不在其中）。

### 3.5 引用既有记录的结果（**待父会话复验**）

| 记录 | 来源 | 内容 |
|---|---|---|
| 服务端单测 67 个 | docs/RELEASE-NOTES.md §4 | `node --test 'server/__tests__/*.test.js'`（**本次已独立复跑，结论一致**） |
| parity 62 例全绿 | docs/RELEASE-NOTES.md §3.1 | 46 + 16 = 62（**本次已复核既有产物，FAILED 0**） |
| 安卓单测 | docs/RELEASE-NOTES.md §4 | `gradlew --offline :app:testDebugUnitTest`（**未复跑**） |
| 已签名 release APK | docs/RELEASE-NOTES.md §1 | 10,097,226 字节；SHA256 `C1161C78C35BADC3812DC5D8FF50BBBE8CD53C40CD235BD306C2E45136DA625E`；versionName 1.1.0 / versionCode 2；minSdk 30 / targetSdk 37；v1+v2+v3 签名；证书 SHA-256 `e8f551ca…5826`（**未复验**） |
| 安卓模拟器四视图 + R1 + 承诺 + 四阶段 | SPEC §12.7（2026-12-02） | 模拟器 37.1.11.0；系统镜像 API 36；四视图正常；放弃作废 voidedCount+1 且计数不变；回顾四阶段 reviewed=true（**未复跑**） |
| 双向同步 §14.16 三条 | PLAN-4 §5.8、docs/RELEASE-NOTES.md §3.1 | 要求时间戳级证据（rev 变化 + 界面新条目）（**未复跑**） |
| Windows UI 自动化全流程 | PLAN-3 DoD D4~D7 | ui-verify.ps1 / capture.ps1 / capture-tray.ps1（**未复跑；且工作区 UI 已改动**） |
| 对比度实测 | SPEC §15.7 | **本次已独立复跑，结论一致（0 项不达标）** |
| 安卓 UI 自动化（PLAN-5 新增） | android/tools/verify/reports/ui-test-report.md | 最新一次运行 **2026/12/10 23:32:19**，设备 sdk_gphone64_x86_64，服务端 http://10.0.2.2:3019：**2 PASS / 3 FAIL**。C1「四个页面可达」PASS（今日/清单/回顾/设置 OK）、C2「图形化空状态出现」PASS（今日页与清单页空状态=true，清单页主行动按钮「新增第一个活动」=true）、**C3「新建活动」FAIL**（清单里没找到新建的活动）、**C4「勾选并提交今日承诺」因前置失败跳过**、**EXC「id not found: nav_review」** |

---

## 4. 缺陷清单与已知限制

### 4.1 本次审查确认的现存缺陷

| ID | 缺陷 | 严重级 | 复现 | 影响 | 证据 |
|---|---|---|---|---|---|
| **BUG-01** | **R2「单活动专注」未落地**：计时进行中可切换当前活动，服务端不拒绝、三端 UI 不禁用 | **阻断（规则验收）** | 见 §3.4 | 界面焦点与实际结算对象不一致；违反 SPEC R2 验收口径 | server/domain/rules.js（pickActivity 无计时校验）、public/js/views/today.js:176-180、android/.../TodayFragment.java:371-387、windows/.../TodayView.xaml.cs:233-234 |
| **BUG-02** | **同步冲突提示修复未提交、回归用例未执行** | **阻断（交付闭环）** | 工作区 diff | 修复已写好（15 秒窗口）但未验证；基线 c54b7ad 仍是「提示几乎看不到」的状态 | `git log -- SyncCoordinator.cs`（仅 a4ab9c1）、`git diff HEAD --stat windows/`（+91 行未提交）、windows/tests/PomodoroPromise.App.Tests/SyncNoticeTests.cs（未跟踪） |
| **BUG-03** | **windows/README.md:115 仍陈述不存在的键名缺陷** | 中（文档误导） | grep `pomomodoro` | 与代码事实相反，会误导后续维护者与答辩评委 | grep 全仓库（不含本审查新增的 docs/LIFECYCLE/ 三份文档）仅 2 处命中：docs/SPEC.md:505（**明确写「该说法不成立」**的订正说明）与 **windows/README.md:115（仍陈述缺陷存在）** |
| **BUG-04** | **SPEC 与实现的契约缺口**：§14.2 描述元数据内联实体，实际存 `state.sync.meta`；`/api/import` 未进 §8 端点表 | 中（验收基线不唯一） | 对比 SPEC §14.2 与 server/sync/entities.js:8-13；SPEC §8 表 vs server/index.js:197 | 第三方按 SPEC 实现会不兼容；验收时「以哪边为准」存在歧义 | 同左 |
| **BUG-05** | **R13「近 7 日」实为 6 个自然日且不含当日** | 低（口径） | §3.4 实测 | 与规范字面不符；两套实现一致，不影响功能 | server/domain/stats.js:16-31 |
| **BUG-06** | **R15 响应式无自动化用例** | 低（覆盖缺口） | §2.4 矩阵 | 375px 可用性只能靠人工 / 截图验收 | SPEC DoD 13 |
| **BUG-07** | **PLAN-5 交付件全部未提交**：UI 自动化脚本（ui-test.js / ui-test.ps1 / 报告）、CI workflow（.github/workflows/ci.yml）、README mermaid 架构图、docs/DEMO.md **已产出但仍在工作区未入库** | 中（交付完整性） | **23:32 复核**：6 项 Test-Path 全部为 True；根 README 已含 mermaid 架构图（+129 行）；但 `git status` 中它们全部是未跟踪/未提交 | 提测基线无法冻结；已提交的 c54b7ad 不含任何 PLAN-5 成果 | 本次 Test-Path + git status 实测（**注：本条结论在本次审查过程中随并行批次进度更新过一次**） |
| **BUG-08** | **keystore 固定口令明文写入 docs/RELEASE-NOTES.md** | 低（供应链） | 读 RELEASE-NOTES.md §2 | 课程项目可接受；真实项目须改 CI Secret | docs/RELEASE-NOTES.md:19-23 |
| **BUG-09** | **新产出的安卓 UI 自动化当前不通过**：最新一次运行 **2 PASS / 3 FAIL**（C3「新建活动」FAIL、C4 因前置失败跳过、EXC `id not found: nav_review`） | 中（验收证据） | 读 android/tools/verify/reports/ui-test-report.md（执行时间 2026/12/10 23:32:19，设备 sdk_gphone64_x86_64） | 「四页可达」「空状态出现」已绿，但**核心写操作链（新建活动 → 勾选提交今日承诺）未跑通**，UI 层不能判验收通过 | android/tools/verify/reports/ui-test-report.md |

### 4.2 已知限制（设计取舍，非缺陷）

| # | 限制 | 出处 | 后果 |
|---|---|---|---|
| L-1 | **安卓端离线可写范围被收窄**：因「客户端不得重实现 R1~R15」，离线时只允许改设置标量、活动标题 / 预估、今日待办标题；承诺 / 画 X / 中断 / 完成 / 计时 / 回顾**离线不可用** | SPEC §12.1、§14.8 | 离线体验明显弱于在线；这是**架构约束的必然收敛**，不是实现偷懒 |
| L-2 | **LWW 依赖客户端时钟，无校准** | SPEC §14.4；RELEASE-NOTES §5.2 | 两端时钟偏差会直接影响裁决结果；§14.4 只说「以服务端时间戳为准」，未定义时钟漂移的处理 |
| L-3 | **变更日志 500 条窗口** | SPEC §14.2；server/sync/log.js:19 | 客户端离线超过窗口 → `truncated` → 自动退回全量拉取（**有兜底，不会卡死**） |
| L-4 | **同分钟多次写同一字段以最后一次为准**（队列按 path 去重） | RELEASE-NOTES §5.4 | 极端并发下可能丢失中间态 |
| L-5 | **多屏跨屏贴边折叠未覆盖** | PLAN-5 / Windows 便签实现 | 便签在副屏边缘的行为无自动化验证 |
| L-6 | **托盘图标默认落在 Win11 溢出区** | 已知问题 | 需用户手动拖出；无自动化断言 |
| L-7 | **安卓未接入 instrumented 测试** | RELEASE-NOTES §5.5 | 走零依赖 adb + uiautomator 脚本路线；覆盖率低于 Espresso |
| L-8 | **同步不做因果序保证**（无向量时钟 / CRDT） | SPEC §14.4 明示排除 | 并发复杂场景可能丢更新 |
| L-9 | **回顾四阶段不强制顺序** | server/api/records.js | 可直接提交 visualized；但四阶段按钮在 UI 上是逐级可点的，影响有限 |

---

## 5. 验收结论（对照需求逐项核验）

> 口径：**通过** = 需求已实现且有本次或既有可核对的证据；**有条件通过** = 需求已实现，证据依赖本次未执行的构建 / 设备，需父会话复验；**不通过** = 需求未实现或与规范冲突（本次已程序化确认）。

### 5.1 领域规则（SPEC §7 R1~R15）

| 规则 | 验收口径 | 证据 | 结论 |
|---|---|---|---|
| **R1** 原子性 | 放弃后计数不变、voidedCount +1、UI 提示 | TC-S-01 ✔；TC-S-02 ✔；parity r1-void ✔；SPEC §12.7 模拟器实测记录 | **通过** |
| **R2** 单活动专注 | 计时中切换活动入口被禁用 | **§3.4 实测：服务端不拒绝、三端 UI 不禁用** | **不通过** |
| **R3** 不中途休息 | 记录中不存在小于完整长度的 focus 记录 | TC-S-02 ✔；parity ✔ | **通过** |
| **R4** 计数口径 | 40 分钟事务钟只进 40 分钟桶 | TC-S-03 ✔；parity r4-buckets-not-merged ✔ | **通过** |
| **R5** 预估单位 | 拒绝小数；>7 拆分提示 | TC-S-04 ✔；TC-C-01（预估>7 返回 warnings 不阻断）✔；parity 7 例 ✔ | **通过** |
| **R6** 重估序列 | 依次出现 ○ 与 △，level 递进 | TC-S-05/06 ✔；parity ✔ | **通过** |
| **R7** 内部中断 | 记撇号 + 事项落计划外紧急 | TC-S-07 ✔；parity r7 ✔ | **通过** |
| **R8** 外部中断 | 记减号 + 落库 | TC-S-07 ✔；parity r8 ✔ | **通过** |
| **R9** 中断不打断计时 | 标记后计时继续 | TC-S-07 ✔（断言 endsAt 不变）；parity r9 ✔ | **通过** |
| **R10** 承诺制 | 超额出现提示条（不阻断） | TC-S-08 ✔（端到端）；parity 3 例 ✔ | **通过** |
| **R11** 四阶段回顾 | 四阶段留痕 + reviewed=true | TC-S-09 ✔；parity ✔ | **通过** |
| **R12** 记录表四列 | 误差与重估次数自动计算 | TC-S-10/11 ✔；parity ✔ | **通过** |
| **R13** 鼓-缓冲区-绳子 | 三值显示 + 偏差提示 | TC-S-12/13 ✔（7 条）；parity 5 例 ✔ | **有条件通过**（口径定义与字面差一天，见 BUG-05；功能本身正确） |
| **R14** 唯一当前活动 | currentActivityId 唯一 | TC-S-14 ✔；parity ✔ | **通过** |
| **R15** 响应式 | 375px 下四件套可操作 | 无自动化用例；Windows 端不适用 | **待验证**（BUG-06） |

### 5.2 前端 / UI / 非功能（SPEC §9、§15）

| 编号 | 需求 | 证据 | 结论 |
|---|---|---|---|
| UI-1 | 四视图结构 | Web public/js/views/*；Android 4 Fragment + 关于页；Windows 4 页面板 | **有条件通过**（Windows UI 自动化未在最新 UI 改动后复跑） |
| UI-2 | 符号渲染（§9.2/§12.5/§13.4 三端一致） | 服务端 slots 为唯一依据；Android SlotOrder/SlotSymbol 单测 9 例；parity 覆盖；Windows 复刻安卓几何 | **有条件通过**（Windows 端视觉一致性靠复刻而非自动化断言） |
| UI-3 | 倒数语义 + 环形进度 | 三端均按 endsAt 插值倒数 | **有条件通过** |
| UI-4 | 深色主题 / 空状态 / 动效 / 无障碍（§15） | 工作区已实现（values-night、Colors.Dark.xaml、EmptyStateView、Motion、contentDescription）；**对比度已实测达标** | **有条件通过**（**批次未提交、未构建、未复跑**；PLAN-5 DoD D3~D9 未逐项取证；且新产出的 UI 自动化当前 3/5 失败，见 BUG-09） |
| UI-5 | 对比度实测（§15.7） | **本次实测：0 项不达标、0 项 token 不一致** | **通过** |
| UI-6 | 音效零外部文件 | Web Audio 合成 / RingtoneManager 默认音 / SystemSounds | **通过** |
| UI-7 | 截图隐私（不泄露桌面） | PrintWindow 窗口级 + 托盘裁剪 | **有条件通过**（脚本已就位，交付截图需复验） |
| NF-1 | 服务端零第三方依赖 | package.json 无 dependencies（实测） | **通过** |
| NF-2 | 安卓零 Kotlin / 零 Compose / 零新增依赖 | grep 实测 0 个 .kt、0 处 compose | **通过** |
| NF-3 | 桌面端依赖白名单 | 解析图 4 项，第三方仅 2 个且传递依赖 0 | **通过** |
| NF-4 | 原子写 + 损坏恢复 | TC-C-05 ✔（无 .tmp 残留、重启数据在）；Windows StateStoreTests 6 例（未复跑） | **有条件通过** |
| NF-5 | 单实例锁（桌面端） | SingleInstanceGuard（Mutex） | **有条件通过**（未复跑） |

### 5.3 同步（SPEC §14）

| 编号 | 需求 | 证据 | 结论 |
|---|---|---|---|
| SY-1 | 3 个同步端点契约（§14.6） | TC-SY-01 ✔（服务端实测） | **通过** |
| SY-2 | rev +1 / 变更日志 / 裁剪 / truncated | TC-SY-02/06/07 ✔ | **通过** |
| SY-3 | 字段级 LWW 全表（§14.4） | TC-SY-03/04 ✔（服务端）+ parity 12 例 ✔（双实现一致） | **通过** |
| SY-4 | 冲突记录（只记录不阻塞） | TC-SY-05 ✔ | **通过** |
| SY-5 | 迁移语义（§14.5） | TC-SY-08 ✔ | **通过** |
| SY-6 | push 规则校验 | TC-SY-09 ✔ | **通过** |
| SY-7 | 安卓主动拉取（8s + onResume）、Windows 主动拉取（10s + 启动 + 焦点） | 代码层已实现（AppController.java:57、SyncCoordinator.ApplyTimer/TriggerFocusSync）；**本次未抓包验证** | **有条件通过** |
| SY-8 | 双向可见（§14.16 三条） | 既有记录称已取证；**本次未复跑** | **有条件通过** |
| SY-9 | 冲突提示在**被覆盖的一端**可见 | 修复在工作区（BUG-02），回归用例未跑 | **有条件通过** |
| SY-10 | 安卓离线可写范围白名单 | 实现存在；未在离线状态逐项验证 | **有条件通过** |
| SY-11 | parity 覆盖同步合并（§14.10 的 8 类） | 16 条 sync 用例，62 全绿（既有产物复核） | **有条件通过**（当前代码重跑待复验） |

### 5.4 阻断级 Bug 是否清零

| 判定 | 说明 |
|---|---|
| **未清零（但已收敛到 1 项确认 + 2 项待验证）** | ① **BUG-01（R2 未落地）** = 确认存在的规则级缺陷，**可程序化复现**，需修复后复验；② **BUG-02（冲突提示修复未提交未验证）** = 修复已在工作区但回归用例未执行、变更未入库，**尚不能计入「已闭环」**；③ **BUG-09（安卓 UI 自动化 3/5 失败）** = 新产出的 UI 自动化证据链不完整，写操作链未跑通。其余历史缺陷（B-1~B-7、B-10）均已修复并有证据。 |

### 5.5 遗留问题与责任人建议

| # | 遗留项 | 建议责任人 | 建议动作 | 目标批次 |
|---|---|---|---|---|
| L-1 | R2 未落地（BUG-01） | 服务端 + 三端 UI 负责人 | 服务端 `pickActivity` 增加「计时 running 时拒绝切换」并补单测；三端 pick 按钮按 `timer.status` 禁用 | 立即（阻断验收） |
| L-2 | 冲突提示修复未提交未验证（BUG-02） | Windows 端负责人 | 跑 `dotnet test`（SyncNoticeTests 5 例）+ 重跑 ui-verify.ps1，随后单独提交 | 立即 |
| L-3 | SPEC 契约缺口（BUG-04） | 规范所有者（Mavis）+ 交付顾问 | 在 SPEC **追加**（不改既有行）§14.2 出入记录（sync.meta 落点、冲突上限 200、logMinRev）与 §8 的 `/api/import`、`reestimateCount` 两行 | 下一批 |
| L-4 | README 残留错误陈述（BUG-03） | Windows 端负责人 | 改写 windows/README.md:115，与 SPEC §13.9 一致 | 立即 |
| L-5 | R13 口径（B-05） | 规范所有者 | 二选一：改 SPEC 措辞为「近 6 个自然日（不含当日）」，或把窗口改为 7 天并同步两侧实现 + parity 用例 | 下一批 |
| L-6 | Android / Windows / parity 未在当前工作区复验（§3.5） | 父会话 | 按 §3.5 表逐条复跑并回填结果 | 立即 |
| L-7 | PLAN-5 交付件未提交 + UI 自动化未全绿（BUG-07 / BUG-09） | PLAN-5 负责人 | 把已产出的 6 项交付件**提交入库**；修 ui-test.js 的 C3（新建活动未出现在清单）与 EXC（`id not found: nav_review`），重跑到全绿并回填报告 | 本批收尾 |
| L-8 | R15 无自动化（BUG-06） | Web / Android 负责人 | 至少对 375px 视口出一组截图证据 | 下一批 |
| L-9 | keystore 口令明文（BUG-08） | 交付负责人 | 课程场景保留但标注「仅教学用」；真实发布须改 CI Secret | 可选 |

---

## 6. 阶段准出判定与改进建议

### 6.1 阶段 3 / 4 / 5 准出判定

| 阶段 | 准出条件（用户给定） | 判定 | 理由 |
|---|---|---|---|
| **3 系统设计** | 设计覆盖已确认需求与非功能要求；测试团队能据此设计用例 | **有条件通过** | 测试用例已可从设计文档逐条派生（26 端点全表 + 规则不变量 + 裁决表 + 状态机 + 数据字典）；但存在 9 条「实现先行 / 设计偏离」，其中 sync.meta 落点与 `/api/import` 属**契约级缺口**（03 报告 D-1、D-4） |
| **4 编码与开发** | 冒烟自测通过；没有通过自测的版本不应进入测试环节 | **有条件通过** | 服务端 67/67 实测通过，可进入测试；Android / Windows 因本次不跑 gradle / dotnet，其自测结果为引用记录 + 待复验；且工作区 PLAN-5 批次仍在变动，**提测基线未冻结** |
| **5 测试与验收** | 阻断级 Bug 清零；遗留问题有明确结论与责任人；验收必须对照需求文档逐项核验 | **不通过** | **BUG-01（R2 未落地）可程序化复现，属规则级不通过项**；BUG-02（冲突提示修复）尚未验证入库；BUG-09（新产出的安卓 UI 自动化当前 2 PASS / 3 FAIL，写操作链未跑通）；Android / Windows / parity 三项关键证据未复验。**阻断级 Bug 未清零**，故本阶段不能判通过 |

> 综合结论：**阶段 5 = 不通过（可复验后转有条件通过）**。完成 L-1、L-2、L-6 三项后，阶段 5 可望转为「有条件通过」；再完成 L-3、L-7 后可判「通过」。

### 6.2 改进建议

**P0（阻断验收，必须先做）**

1. **实现 R2 的服务端校验与三端 UI 禁用**（BUG-01）——在 `rules.pickActivity` 或 `/api/today/pick` 增加「计时 running → 抛 RuleError」并补一条服务端单测；三端 pick 按钮按 `timer.status === 'running'` 禁用。证据要求：新增单测通过 + 复现脚本输出由「允许切换」变为「拒绝切换」。
2. **关闭冲突提示缺陷的闭环**（BUG-02）——跑 `dotnet test windows/PomodoroPromise.sln`（含新增 5 例 SyncNoticeTests）与 `windows/tools/verify/conflict-notice3.ps1`，确认「冲突 → 紧接一次同步 → 提示仍在」通过后**单独提交**（不与 UI 美化批次混提）。
3. **补齐当前工作区的构建与测试复验**（§3.5）——`gradlew --offline :app:testDebugUnitTest`、`dotnet test windows/PomodoroPromise.sln`、`windows/tools/parity/parity.ps1`、`node tools/contrast-check.js`，把结果回填本报告 §3.5 表。**这是「没有通过自测的版本不应进入测试环节」的执行前提。**
4. **冻结提测基线**——PLAN-5 批次完成并提交后，用一个明确 commit 作为提测基线；当前「HEAD=已交付基线 / 工作区=在建批次」的双轨状态会让验收结论失真。收尾条件：ui-test.js / ui-test.ps1 / 报告、CI workflow、README mermaid、docs/DEMO.md 五项齐备。
5. **消解 SPEC 与实现的契约歧义**（BUG-04）——SPEC **只追加**地补记：§14.2 的 sync.meta 实际落点、冲突上限 200、logMinRev；§8 表追加 `/api/import` 与 `reestimateCount` 两行。补记前，验收以「实现为准 + 出入登记」的方式裁决。

**P1（质量与可维护性）**

1. 修正 `windows/README.md:115` 的过期陈述（BUG-03），并把 README 的「已知问题」表与本报告 §4 对齐。
2. 为 R13 口径二选一并同步两侧实现与 parity 用例（BUG-05）；若改窗口长度，parity 需新增一条「窗口边界」用例。
3. 为 R15 补一组 375px 视口截图证据，或在验收清单中明确标注「人工验收项」（BUG-06）。
4. 关闭 PLAN-5 收尾（BUG-07 / BUG-09）：把已产出的 ui-test.js / ui-test.ps1 / 报告、CI workflow、README 架构图、docs/DEMO.md **提交入库**（当前全部停留在工作区），并把 UI 自动化从 **2 PASS / 3 FAIL** 修到全绿——尤其 C3「新建活动」与 EXC「id not found: nav_review」。
5. 把「键名守卫」这类**静默失效型**缺陷的思路推广：在 `server/api/settings.js` 之外，对 `today` 顶层字段与 `committed` 条目字段也加键集合断言。

**P2（可选 / 远期）**

1. keystore 固定口令移出公开文档，改 CI Secret（BUG-08）。
2. 引入时钟校准或服务端时间下发，降低 LWW 对客户端时钟的依赖（L-2）。
3. 把 parity 纳入 CI 常规门禁（当前只在 PLAN-5 的 CI 计划中，且尚未产出）。
4. 补 instrumented 测试或明确把「零依赖 UI 自动化」定为正式验收手段并写进规范。

---

## 7. 附录：本次执行的命令清单（可复现）

| # | 命令 | 结果 |
|---|---|---|
| 1 | `node --version` | v24.14.0 |
| 2 | `node --test "server/__tests__/*.test.js"` | tests 67 / pass 67 / fail 0 |
| 3 | `node windows/tools/parity/parity.js compare windows/tools/parity/cases.json windows/tools/parity/.out/js-output.json windows/tools/parity/.out/cs-output.json` | PARITY_CASES 62 FAILED 0 |
| 4 | `node tools/contrast-check.js` | 对比度未达标 0 项；token 不一致 0 项 |
| 5 | `git diff --numstat docs/SPEC.md` | 121 / 0（纯追加 ✓） |
| 6 | `git diff --numstat public/ server/domain/ server/sync/ server/api/ server/index.js` | 全部为空（零改动 ✓） |
| 7 | `git status --short` | 41 改 + 18 未跟踪（PLAN-5 在建） |
| 8 | grep `pomomodoro` 全仓库 | 仅 docs/SPEC.md:505（订正说明）与 windows/README.md:115（错误陈述）；另加本审查新增的三份 LIFECYCLE 文档 |
| 9 | grep `compose` + `*.kt` 全仓库 | 0 处 / 0 个 |
| 10 | 读 `windows/src/PomodoroPromise.App/obj/project.assets.json` | 解析库 4 项（第三方 2，传递依赖 0） |
| 11 | 直接调用 `server/domain/stats.js` 验证 R13 窗口 | 窗口 [今天-6, 今天-1] |
| 12 | 直接调用 `server/domain/rules.js` 验证 R2 | 计时中允许切换（BUG-01） |
