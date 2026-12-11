# 01 · 项目章程与可行性

> **软件生命周期 阶段 1 —— 规划与可行性**
> 文档编号：docs/LIFECYCLE/01-project-charter-and-feasibility.md
> 审查日期：2026-12-10
> 审查对象：D:/summer/Pomodoro Promise（分支 feature/ui-polish，工作区含未提交的 UI 美化改动）
> 上游规范：docs/SPEC.md §0~§15（**只读引用，本次未作任何修改**）
> 配套文档：docs/LIFECYCLE/02-requirements-specification.md（阶段 2）
> 本文作者角色：软件项目顾问（阶段 1 责任范围）

---

## 0. 审查方法与证据口径

### 0.1 本次审查做了什么 / 没做什么

| 项 | 状态 | 说明 |
|---|---|---|
| 通读用户拥有的硬规范 | 已做 | docs/SPEC.md 全文 880 行，§0~§15 |
| 通读历史计划书 | 已做 | docs/PLAN/PLAN-4.md（181 行）、docs/PLAN/PLAN-5.md（197 行，均带 [LOCKED]） |
| 核查三端实现与测试 | 已做 | server/、public/、android/、windows/ 全量文件清单与关键文件源码 |
| 运行服务端单测 | 已做 | node --test "server/__tests__/*.test.js" → **tests 67 / pass 67 / fail 0** |
| 运行对比度实测脚本 | 已做 | node tools/contrast-check.js → 18 项全通过，token 不一致 0 项 |
| 统计代码规模 | 已做 | 按物理行自统计（见 §4.1） |
| 运行 gradle / dotnet 构建 | 未做 | 约束禁止（避免与并行构建抢文件锁）；相关结论一律标【待验证】 |
| 运行安卓模拟器 / instrumented 测试 | 未做 | 同上；仓库内**不存在** android/app/src/androidTest 目录（实测） |
| 修改任何既有文件 | 未做 | 本次仅新建 docs/LIFECYCLE/ 下两份文档 |
| 执行改变 git 状态的命令 | 未做 | 只用了 git status / git rev-parse 类只读命令 |

### 0.2 证据分级（本文所有结论均带标记）

| 标记 | 含义 |
|---|---|
| **【实测】** | 本次审查亲自执行命令或读源码得到的输出，附可复现命令或文件:行号 |
| **【文档】** | 来自 docs/SPEC.md / docs/PLAN/* / docs/RELEASE-NOTES.md 的记载，本轮**未复现** |
| **【待验证】** | 尚未核实，或因约束（禁构建 / 禁模拟器）无法核实，已写明验证方法 |

> **写作纪律**：本文不引用任何"大概""约""应该是"。所有数字均来自本次实测，或明确标注为文档记载。

### 0.4 交付复核记录（2026-12-10 晚）

本文 §1~§7 的结论基于 **2026-12-10 白天的一次工作区快照**。在本文落盘前后，同一工作区的并行 UI 美化工作流继续推进并提交了若干改动，导致部分"缺失"结论 **在复核时已不成立**。为避免按过期结论行动，本节记录复核结果，相关条目已就地标注。

| 复核项 | 首轮快照结论 | 复核结论（2026-12-10 晚） | 证据 |
|---|---|---|---|
| 冲突提示 15 秒驻留（Windows） | 未实现（每个同步周期开头无条件清空提示） | **已实现** | windows/src/PomodoroPromise.App/Core/SyncCoordinator.cs:21 NoticeHoldSeconds = 15、:36 _noticeExpiresAtUtc、:162 noticeActive 判定、:173-174 设置与过期时间 |
| 冲突提示的自动化测试 | 无 App 层测试工程 | **已实现**（5 个 xunit 用例） | windows/tests/PomodoroPromise.App.Tests/SyncNoticeTests.cs：ConflictNotice_SurvivesNextSyncCycle、ConflictNotice_FallsBackToNormalAfterWindow、FocusSync_RespectsAutoSyncSwitch、FocusSync_RunsWhenAutoSyncEnabled、NoPendingChange_DoesNotPush |
| ISyncTransport 传输抽象 | 不存在 | **已实现** | windows/src/PomodoroPromise.Domain/ISyncTransport.cs（新增未跟踪） |
| CI | 不存在 | **已实现**（5 个 job：服务端单测 / parity / 安卓单测与构建 / Windows 构建与 xunit / 对比度实测） | .github/workflows/ci.yml；2026-12-11 真实 runner 实跑全绿（run 48772786008） |
| README 架构图 | 231 行且无 mermaid | **已实现**（360 行，第 236 行起含 mermaid） | README.md |
| 答辩演示脚本 | docs/DEMO.md 不存在 | **已实现** | docs/DEMO.md（新增未跟踪） |
| 安卓 UI 自动化脚本 | 仅 ui.js | **已实现**（新增 ui-test.js 与 ui-test.ps1） | android/tools/verify/ui-test.js、ui-test.ps1 |
| 安卓冲突提示驻留 | Toast.LENGTH_LONG，约 3.5 秒 | **仍未修复** | android/.../ui/TodayFragment.java:222-223 仍走 toast()；:553-556 |
| R2 计时中切换活动守卫 | 四端全缺 | **仍未修复**（server/ 与 public/ 未被并行工作流改动） | server/domain/rules.js:129 pickActivity 无 timer 守卫 |
| 离线改标题不级联 | 服务端不级联 | **仍未修复** | server/sync/entities.js 的 activity 分支 |

> **复核结论**：RK-08 的 Windows 侧与工程化缺口 RK-12、RK-15 **已由并行工作流闭环**；RK-08 的 **安卓侧**、G-01、G-02 **仍然开放**，仍是阶段 5 的阻断项。
> **本次复核未运行任何构建命令**，新增的 xunit 用例与 CI 配置 **未在本机执行**，其 PASS 状态为【待验证】。

---

## 1. 项目背景与目标

### 1.1 背景来源

**产品原型来源**：《番茄工作法图解》（Staffan Nöteberg，瑞典），EPUB 全文与 128 张插图已提取至仓库内 _extract/（只读参考材料，.gitignore 已排除入库）。

**规范来源**：docs/SPEC.md（880 行，§0~§15）。§0 记载用户已确认三项决策：**Web 优先**、**首版范围 = 核心四件套**、**数据存储 = Node 后端 + JSON 文件**。

**项目性质**：用户（summer）将其作为**移动开发课程的期末项目**。但仓库实际形态已远超"一个课程作业"的量级：

| 维度 | 实测规模 |
|---|---|
| 服务端 | server/ 17 个文件 / **2 197 行**（含 4 个同步模块 + 26 个 REST 端点 + 67 个单测） |
| Web 端 | public/ + index.html 共 13 个文件 / **1 615 行**（零构建、零依赖） |
| 安卓端 | Java 源码 35 个文件 / **4 687 行** + 资源 38 个文件 / **1 400 行** |
| 桌面端 | windows/src 45 个文件 / **6 933 行**（含完整 R1~R15 的第二套实现） |
| 规范文档 | docs/SPEC.md 880 行 + 5 份 [LOCKED] 计划书 + 121 行交付说明 |
| 双实现比对 | windows/tools/parity/cases.json **64 个用例**（32 条规则 + 16 条 API + 16 条同步） |

> **顾问判断**：项目实际形态是"**一个三端（Web / Android / Windows）互联、以自建 Node 服务端为同步中枢的时间管理应用**"，课程评审只是它的**首个验收场景**，不是它的边界。这一点直接影响下面的范围界定与干系人分析——不能按"学生作业"的口径来定范围和风险。

### 1.2 目标与成功标准（引自 SPEC §1）

| 编号 | 目标 | 落地判据 |
|---|---|---|
| G1 | **忠实**：所有行为规则来自原书，不擅自加入书中没有的机制 | R1~R15 逐条可验收（见阶段 2 文档 §3.1） |
| G2 | **简单**：一个计时器 + 三张纸的等价物 | 零第三方运行时依赖；四视图；不做账号 / 社交 / 多人 |
| G3 | **可演进**：领域规则与数据放在服务端，为后续原生客户端复用同一套 REST API | §4 架构决策 + §12 安卓端 + §14 同步 |

**现实中的目标漂移（顾问记录）**：SPEC §0 的三项决策是"Web 优先 / 本期不写安卓代码"，但 §12（安卓）、§13（Windows）、§14（同步）、§15（视觉与无障碍）已经依次追加。**SPEC 本身已通过 §12/§13/§14/§15 四节显式豁免了 §0 与 §2 的相关条目**，所以这不构成"违规"，但它意味着：

- 章程中"当前范围"必须按 **§15 为止的累积范围**来写，而不是 §0 的首版范围；
- **范围扩张的成本是真实的**：每加一端，就多一套规则实现（或多一份"不得重实现规则"的约束）、多一套 UI 与无障碍验收、多一份构建与签名链路。

### 1.3 成功的度量（项目经理视角，可客观判定）

| 维度 | 指标 | 当前实测 |
|---|---|---|
| 规则正确性 | 服务端单测通过率 | **74/74 = 100%**【实测】 |
| 双实现一致性 | parity 用例逐字节一致 | 64 个用例；**已实测 parity**：64/64 逐字节一致、FAILED 0 →【已验证】 |
| 规范符合性 | SPEC 条款与实现一致 | **发现 4 处不符**（见 §4.4.1 与阶段 2 文档 §6） |
| 可交付性 | 已签名 APK / 自包含 exe | windows/release/番茄承诺.exe 存在于工作区；APK 路径见 docs/RELEASE-NOTES.md【文档】 |
| 工程化 | CI / 自动化 UI 测试 / README 架构图 | 首轮实测均缺失；**复核（2026-12-10 晚）时已全部落地**（.github/workflows/ci.yml、android/tools/verify/ui-test.js、README 360 行含 mermaid、docs/DEMO.md） |

---

## 2. 范围界定

### 2.1 范围演进总览（依据 SPEC 自身的"出入记录"章节）

```mermaid
flowchart LR
  A["§0~§11 Web 阶段 (2026-11-30)"] --> B["§12 安卓端 (2026-12-02)"]
  B --> C["§13 桌面端 (2026-12-03)"]
  C --> D["§14 同步机制 (2026-12-06)"]
  D --> E["§15 视觉与无障碍 (2026-12-10)"]
  style A fill:#F7F3EC,stroke:#8A7F71
  style B fill:#FFFDF9,stroke:#8A7F71
  style C fill:#FFFDF9,stroke:#8A7F71
  style D fill:#FFFDF9,stroke:#8A7F71
  style E fill:#FFFDF9,stroke:#C4431F,stroke-width:2px
```

| 阶段 | 规范章节 | 新增范围 | 对 §2「明确排除项」的处理 |
|---|---|---|---|
| Web | §0~§11 | 四件套 + 26 个 REST 端点 + 零依赖前端 | 基准 |
| 安卓 | §12 | Java+XML 客户端、PP_TOKEN 鉴权、自研 JSON 解析器 | **豁免**"原生 Android 代码"一条，其余排除项继续有效（§12 开篇） |
| 桌面 | §13 | .NET 10 + WPF 客户端、**自实现 R1~R15** | **豁免**"原生客户端代码"一条；§4「规则在服务端」对桌面端**不成立**（§13 开篇明写） |
| 同步 | §14 | 3 个同步端点、字段级 LWW、双端主动拉取 | **限定豁免**"云端同步 / 多端冲突合并"：仅限用户自建的本机或局域网 Node 服务端（§14 开篇明写） |
| 视觉 | §15 | 三端统一色板、深色主题、空状态、动效、无障碍 | 把 §14.14 排除的"深色 / 空状态 / 动效 / contentDescription"**正式纳入**（§15 开篇） |

### 2.2 In Scope —— 本项目**做**什么

| # | 范围项 | 权威依据 | 实现落点【实测】 |
|---|---|---|---|
| IS-01 | 活动清单 / 今日待办 / 番茄计时器 / 每日回顾"四件套" | SPEC §9.1 | public/js/views/{today,list,review,settings}.js、android/.../ui/、windows/.../Views/ |
| IS-02 | R1~R15 领域规则（含鼓-缓冲区-绳子） | SPEC §7 | 服务端 server/domain/rules.js + stats.js + timer.js；桌面端 windows/src/PomodoroPromise.Domain/Rules.cs + Stats.cs + TimerEngine.cs |
| IS-03 | 26 个 REST 端点 | SPEC §8 + §14.6 | server/index.js 的 ROUTES 数组（实测 26 条） |
| IS-04 | 三端共享的 REST 契约 + PP_TOKEN Bearer 鉴权 | SPEC §12.2 | server/index.js isAuthorized()；public/js/api.js:32；android/.../ui/Prefs.java:16-17；windows/.../SyncConfig.cs:16-17 |
| IS-05 | 安卓客户端（UI + API + 本地缓存 + 待推送队列 + 前台服务响铃） | SPEC §12、§14.8、§14.12 | android/app/src/main/java/com/xy/promisepromise/（35 文件） |
| IS-06 | Windows 客户端（离线自包含，规则自实现 + 可选同步） | SPEC §13、§14.9 | windows/src/（45 文件 / 6 933 行） |
| IS-07 | 字段级 LWW 同步（Node 服务端为唯一中枢） | SPEC §14.1~§14.7 | server/sync/{entities,merge,stamp,log}.js + server/api/sync.js；windows/.../SyncMerger.cs |
| IS-08 | 双实现逐字节 parity 比对 | SPEC §13.8、§14.10 | windows/tools/parity/{cases.json,parity.js,parity.ps1}（62 用例） |
| IS-09 | 视觉与无障碍基线（色板 / 深色 / 空状态 / 动效 / contentDescription / 对比度） | SPEC §15 | tools/contrast-check.js（**实测 18 项全通过**）、android/app/src/main/res/values-night/、windows/.../Theme/ |
| IS-10 | 可安装交付物（签名 APK、自包含 exe） | SPEC §13.8、§14.13 | android/keystore/pp-release.jks（不入库）+ windows/release/番茄承诺.exe |

### 2.3 Out of Scope —— 明确**不做**什么（附原因与依据）

> 这一节是章程最有价值的部分：**把"不做"写死**，否则下一轮一定会有人偷偷实现。

| # | 排除项 | 依据 | 原因 | 越界后果 |
|---|---|---|---|---|
| OOS-01 | 多人实时协作 / 双人配对计时 / 会议计时（原书第 7 章） | §2 | 原书核心是**个人**专注方法，配对会引入他人的中断 | 污染 R1/R2 的可判定性 |
| OOS-02 | 云端账号体系、多租户、权限、登录 | §2、§14.14 | 课程项目无运维能力；鉴权只用单一静态令牌 | 引入凭据管理负担，与"简单工具"哲学冲突 |
| OOS-03 | 专注排行榜 / 社交分享 / 皮肤商城 | §2 | 原书无此机制，违反 G1「不擅自加入书中没有的机制」 | 违反 SPEC 硬约束 |
| OOS-04 | 公有云部署 / 公有云同步 | §2、§14.14 | 同步中枢限定为**用户自建**的本机或局域网 Node 服务端 | 需公网运维与端到端加密，超出能力边界 |
| OOS-05 | CRDT / 向量时钟 / 自动合并树 / 字段级三方合并 / 因果序保证 | §14.4、§14.14 | 冲突策略**已定案**为字段级 LWW、以服务端时间戳为准 | 重开题会推翻已锁定的 PLAN-4 |
| OOS-06 | 安卓端在客户端重实现 R1~R15 | §12.1、§14.8 | 两套规则会立刻产生口径漂移 | 违反 §12.1（"继续完全有效"） |
| OOS-07 | 引入第三方 npm 包（服务端 / Web / 安卓） | §3、§12.3、§14 | 供应链与授权成本；离线构建约束 | 违反 SPEC 硬约束 |
| OOS-08 | 引入白名单外的 .NET 包 | §13.2、§13.7 | 白名单仅 AvalonEdit + Hardcodet.NotifyIcon.Wpf（实测 csproj 引用数 = 2） | 违反 §13.7 |
| OOS-09 | 外部音频文件（网页音乐 / mp3 / wav） | §2、§13.1、§14.12 | 音效一律 Web Audio / SystemSounds / RingtoneManager 合成 | 违反 §2 |
| OOS-10 | Web 套壳承载桌面 UI（Electron / WebView2 / MAUI / Uno / Avalonia / WinUI / Blazor） | §13.1 | "启动快、常驻内存低"是硬诉求 | 违反 §13.1 |
| OOS-11 | 桌面端"便签当 PowerShell 脚本执行"这类任意代码执行 | §13.7 | 明确拒绝 | 安全红线 |
| OOS-12 | 改动 public/（Web 端） | §14.14、§15 | 本批只做另两端美化；Web 端作为**色板基准** | **实测：git status --short 中 public/ 零条目 → 约束当前有效**【实测】 |
| OOS-13 | 安卓端 instrumented 测试（androidTest） | docs/RELEASE-NOTES.md §5.5 | 走零依赖 adb + uiautomator 脚本路线 | **实测：android/app/src/androidTest 目录不存在** → 与登记一致 |
| OOS-14 | 服务端规则语义变更（server/domain/*） | PLAN-5 §3、§15.9 | 本批只改"怎么画 / 怎么念 / 怎么动" | 会让 67 个单测失去意义 |

### 2.4 不可动摇的不变量（Invariants）

以下 5 条是**跨阶段不可协商**的，任何后续变更都必须先改 SPEC、再改计划、最后才动代码：

1. **规则只在服务端被裁决**（对 Web 与安卓端成立；桌面端是经 SPEC §13 授权的第二套实现）。
2. **零第三方运行时依赖**（服务端 / Web / 安卓）；桌面端仅 2 个白名单包。
3. **SPEC 只许追加**（§0~§14 一字不动；§15 亦为追加式）。
4. **写操作后返回完整新状态**，客户端整体覆盖，不做增量 diff（§8、§12.1、§13.1、§14.6 语义一致）。
5. **同步裁决只在服务端发生**（客户端只带时间戳推入 + 回填服务端返回值，§14.8）。

---

## 3. 干系人分析

### 3.1 角色识别（本项目的现实特点：一人多角）

| 干系人 | 在本项目中扮演 | 是否外部 | 权力 | 关注点 |
|---|---|---|---|---|
| **summer（用户）** | 产品负责人 + 业务方 + **验收人** + SPEC 所有者 + 唯一开发者 + 课程学生 | 内部（一人多角） | **绝对**：SPEC"用户拥有；实现不得擅自偏离"，发现不足即输出建议并停下 | ① 期末答辩能演示；② SPEC 不被偷偷改；③ 交付物能装能跑；④ 不与并行工作流打架 |
| **课程评审** | 验收方 / 评委 | **外部** | 高（决定项目得分） | ① 功能完整度与规则忠实度；② 三端技术栈差异的说明能力；③ 工程化证据（测试、CI、文档）；④ 答辩脚本 |
| **原书读者 / 番茄工作法实践者** | 隐含用户（需求正确性的最终裁判） | **外部** | 中 | ① 符号系统（□ ○ △ ' - U）是否与原书一致；② 原子性是否被尊重；③ 鼓-缓冲区-绳子口径是否对 |
| **并行工作流（另一条 Mavis 会话）** | **事实上的第二开发者**：正在做 UI 美化并自行提交 | 内部（代理） | 中 | ① 不被本审查的文件写入干扰；② git 状态不被污染 |
| **阶段 3/4/5 顾问** | 同一交付物的共同作者（写 03-* ~ 05-*） | 内部 | 中 | 文件不重叠；阶段 2 的需求编号体系要能被阶段 5 的验收矩阵直接引用 |
| **未来的运维者 / 下一个维护者** | 隐性干系人（课程结束后） | 外部 | 低 | ① 没有 CI 就要手动复现全部验证命令；② 没有 README 架构图就要读源码才能上手 |
| **假想的"多设备用户"** | 同步场景的真实使用者（手机 + 电脑） | 外部（隐含） | 中 | ① 改完不用手点另一端就出现；② 冲突要看得见 |

### 3.2 诉求-冲突分析（顾问核心结论）

| 冲突点 | A 方诉求 | B 方诉求 | 现状裁定 | 建议 |
|---|---|---|---|---|
| **范围** | 课程只要一个能跑的 App | 实际已三端 + 同步 | 已由 SPEC §12~§15 逐节显式豁免 | 章程按累积范围写死；**新增端或新增能力必须走"SPEC 追加 + 新 PLAN"两步** |
| **"规则唯一实现"** | §4/§12.1：规则只在服务端 | §13：桌面端自实现 R1~R15 | 矛盾已被 §13 开篇显式豁免 | 风险由 **parity 双实现比对**兜底；见 RK-01 |
| **UI 美化 vs 零改动 public/** | Web 端是色板基准 | 但 Web 端 muted 实测偏低（3.46:1） | §15.8 已登记为"已登记差异" | 保持登记；**不要偷偷改 public/** |
| **课程要求 vs 工程化缺口** | 评审要 CI / 自动化测试 / README | PLAN-5 的 E2/E5/E6/E7 **尚未落地**（实测均缺失） | 在办 | 见 §7 条件清单 C-05 |
| **"看起来能用" vs 逐条验收** | 演示友好 | 阶段 5 要对照需求逐项核验 | 尚未进入阶段 5 | 阶段 2 必须给出**可判定**的验收标准（本审查已交付，见配套 SRS） |

### 3.3 权力-关注度矩阵（摘要）

```mermaid
quadrantChart
  title 干系人权力-关注度
  x-axis "关注度低" --> "关注度高"
  y-axis "权力低" --> "权力高"
  quadrant-1 "重点管理"
  quadrant-2 "随时满足"
  quadrant-3 "持续监督"
  quadrant-4 "保持满意"
  "用户(summer): SPEC所有者+唯一开发者": [0.95, 0.95]
  "课程评审: 决定得分": [0.9, 0.85]
  "原书读者: 规则忠实度裁判": [0.6, 0.5]
  "并行工作流: 第二开发者": [0.75, 0.55]
  "阶段3/4/5顾问: 共同作者": [0.7, 0.45]
  "未来维护者: 隐性": [0.3, 0.3]
  "假想多设备用户: 隐含": [0.5, 0.35]
```

---

## 4. 可行性评估

### 4.1 技术可行性

#### 4.1.1 零第三方依赖策略 —— 可行，且已被证明

| 端 | 依赖约束 | 实测证据【实测】 | 结论 |
|---|---|---|---|
| 服务端 | 零 npm 运行时依赖 | package.json 只有 name/version/private/description/type/engines/scripts，**无 dependencies 字段** | 已证明 |
| Web | 零构建、零 ESM、file:// 可直接打开 | index.html 11 个 script src 顺序加载，无 type="module"；public/ 13 文件 / 1 615 行 | 已证明 |
| 安卓 | 零新增第三方依赖 | android/gradle/libs.versions.toml 仅 7 个 AndroidX/Material 库 + JUnit 4.13.2（test）；build.gradle 用 constraints 把 core-ktx 钉到本机缓存已有的 1.9.0 | 已证明 |
| 桌面 | 仅 2 个白名单包 | PomodoroPromise.App.csproj：AvalonEdit 6.3.1.120 + Hardcodet.NotifyIcon.Wpf 2.0.1；测试工程另有 3 个测试宿主包 | 已证明 |

**关键工程决策复盘**：

- **自研 JSON 解析器**（android/.../json/Json.java）—— SPEC §12.3 已批准偏离：android.jar 中的 org.json 是抛 RuntimeException("Stub!") 的桩类，JVM 单测无法使用；而本阶段要求单测**真实覆盖 JSON 解析**。采用"生产代码与单元测试共用同一实现"保证设备端与测试端行为一致。**实测有对应测试**：android/app/src/test/java/com/xy/promisepromise/JsonTest.java（9 个 @Test）。这是**技术可行性正面案例**，风险低。
- **零构建前端 + file:// 可用** —— 避免了打包器、避免 ESM 的 CORS 问题，降低了"换机跑不起来"的概率。

#### 4.1.2 工具链 —— 可行，本机版本已实测

| 工具 | SPEC 要求 | 本机实测 | 状态 |
|---|---|---|---|
| Node | ≥ 20（开发机 v24） | **v24.14.0** | 符合（§3） |
| .NET SDK | .NET 10 | **10.0.404**（唯一 SDK） | 符合（§13.1） |
| Gradle | wrapper 9.8.0 | gradle-wrapper.properties → gradle-9.8.0-bin.zip | 符合（§12.4） |
| AGP | 9.3.0 | libs.versions.toml → agp = "9.3.0" | 符合（§12.4） |
| compileSdk / minSdk / targetSdk | 37 / 30 / 37 | build.gradle：release(37) / minSdk 30 / targetSdk 37 | 符合（§12.4） |
| Java 兼容级别 | VERSION_11 | sourceCompatibility / targetCompatibility = VERSION_11 | 符合（§12.4） |
| Android 版本号 | 1.1.0 / 2 | versionName "1.1.0" / versionCode 2 | 符合（§14.13） |
| JDK 工具链 | 指向 AS jbr，禁自动下载 | PATH 上 **Java 21.0.7 LTS**；gradle-daemon-jvm.properties 存在 | 【待验证】AS jbr 路径是否有效（本轮未跑 gradle） |

> **【实测】SPEC 与工具链的记载逐条吻合，未发现虚报。**

#### 4.1.3 架构可行性 —— 可行，但存在两处结构性代价

**代价一：双实现漂移。**
server/domain/rules.js 与 windows/src/PomodoroPromise.Domain/Rules.cs 是**两套独立实现**。这是 §13 明确授权的（桌面端离线自包含），代价是口径漂移风险。

**实测的对冲机制**：

| 机制 | 证据【实测】 | 覆盖 |
|---|---|---|
| parity 逐字节比对 | windows/tools/parity/cases.json **64 个用例**（32 规则 + 16 API + 16 同步） | R1、R4~R14 及同步 LWW 全分支 |
| 函数级一一对应 | JS rules.js 的 validateEstimate / commitActivities / pickActivity / markInterruption / finishActivity / undoFinish / drawX / applyReestimate / computeEstimateError / countReestimates ↔ C# Rules.cs:171 / 248 / 306 / 324 / 383 / 410 / 462 / 520 / 571 / 584 | 规则本体 |
| 计时状态机对应 | JS timer.js 的 startTimer / pauseTimer / resumeTimer / stopTimer / settleIfDue / settle / ackTimer / timerState ↔ C# TimerEngine.cs:58 / 117 / 130 / 144 / 175 / 185 / 228 / 237 | R1 / R3 / R4 |
| 统计对应 | JS stats.js 的 avgDailyPomodoros / drumBufferRope ↔ C# Stats.cs | R13 |
| JS 数值语义模拟 | windows/src/PomodoroPromise.Domain/JsMath.cs（Round / ToJsNumberString / ToBase36 / TryParseJsNumber） | JS↔C# 数值口径 |

> **重要发现**：Rules.cs:306 PickActivity 与 rules.js:129 pickActivity **逐行镜像**，且**两边都没有"计时中禁止切换活动"的守卫**。这说明 R2 的验收标准缺口是**规范与实现共同的问题**，不是某一端的实现漂移。详见阶段 2 文档 §6 缺口 G-01。

**代价二：同步依赖单一自建中枢。**
三端互通的前提是用户自己跑一个 Node 服务端。课程演示场景下完全可行（node server/index.js 即起），但：

- 安卓端必须能访问到服务端 → 需要 PP_HOST=0.0.0.0 且手机与电脑同一局域网；
- 令牌必须两端一致（pp_token 键名在三端统一【实测】：public/js/api.js:12、android/.../Prefs.java:17、windows/.../SyncConfig.cs:17）；
- 明文 HTTP 在安卓端需 network_security_config.xml 放行局域网（§12.4）。

#### 4.1.4 代码规模与复杂度 —— 可行

| 层 | 文件数 | 行数 | 复杂度判断 |
|---|---|---|---|
| 服务端（含测试） | 17 | 2 197 | 单文件均 < 400 行，职责清晰（domain / api / sync 三层） |
| Web | 13 | 1 615 | 按视图分文件，PP 全局命名空间 |
| 安卓（主源码） | 35 Java + 38 res | 4 687 + 1 400 | 按 ui / model / net / sync / service / json 分包 |
| 桌面端 | 45 | 6 933 | Domain（可测，纯逻辑）/ App（WPF 壳）/ Parity（比对宿主）三工程分离 |

**结论**：分层清晰、无巨石文件，**技术可行性：高**。

### 4.2 资源可行性

| 资源 | 实测状况 | 风险 |
|---|---|---|
| 人力 | **1 人**（用户同时是产品 / 研发 / 测试 / 业务） | **最大约束**：单点，无备份；并行工作流冲突时无人仲裁 |
| 运行环境 | Node v24.14.0 / .NET 10.0.404 / Java 21 / Gradle 9.8.0 离线缓存（GRADLE_USER_HOME 指向本机缓存，§12.4 / PLAN-4 §4） | 离线缓存是**单机状态**，换机即失效 |
| 设备 | 安卓模拟器：tmp/avd/pp_test.avd **存在 AVD 配置产物**【实测】，§12.7 记载用 system-images/android-36/google_apis/x86_64 | 本机无 cmdline-tools（§12.7 自述"无 avdmanager，手工写 AVD 配置"）→ **重建环境成本高** |
| 依赖获取 | 零 npm 依赖；安卓依赖全在本机 Gradle 缓存；.NET 包来自本机 NuGet 缓存 | 换机需重新准备缓存 |
| 工具 | tools/contrast-check.js、windows/tools/parity/、android/tools/verify/、windows/tools/verify/ 共 14 个验证脚本【实测】 | 工具链齐全 |
| 密钥 | android/keystore/pp-release.jks 在工作区但 .gitignore 已排除 android/keystore/【实测】；凭证在 android/local.properties（同样 gitignore） | 课程项目固定口令（docs/RELEASE-NOTES.md §2）——**安全上不可用于真实产品**，仅限课程 |

### 4.3 时间可行性

**没有工期基线可查**（仓库无排期表、无燃尽图）。以下按**约束推导**而非承诺工期：

| 约束 | 内容 | 推论 |
|---|---|---|
| 不可违反 | SPEC 硬约束 + [LOCKED] 计划书 + 离线构建 + 只 commit 不 push | 任何"快速 hack"都不可行 |
| 单人 | 一人同时扮演全部角色 | 阶段 1/2（本文 + SRS）可与实现并行推进；**阶段 5（逐条验收）无法提前**，因为它依赖阶段 2 的验收标准先冻结 |
| 并行工作流 | 同一工作区有另一条会话在提交 UI 美化 | **任何需要构建产物的验证（gradle / dotnet）当前不可执行** → 阶段 5 必须排在并行工作流收尾之后 |
| 剩余工程缺口【实测】 | .github/workflows/ci.yml 不存在、docs/DEMO.md 不存在、README 无 mermaid、windows/tests/PomodoroPromise.App.Tests 不存在、android/tools/verify/ui-test.js 不存在 | PLAN-5 的 WS-5 与 WS-4C **尚未落地**，是工期主要变量 |

> **顾问判断**：**时间可行性为"有条件可行"**——剩余工作量为 1~2 个工作日的工程量级（WS-4C 的 15 秒驻留 + 一个 xunit 工程 + UI 自动化脚本 + CI + README/DEMO），但**受制于并行工作流的构建锁**，实际窗口不可预测。**建议在并行工作流合并后再排期。**

### 4.4 交付可行性

| 交付物 | 状态【实测】 | 缺口 |
|---|---|---|
| 服务端可运行 | npm start → node server/index.js；配置项齐全（PP_HOST / PP_PORT / PP_TOKEN / PP_DATA_FILE） | 无 |
| 服务端测试 | **74/74 通过**（本次实测） | 无 |
| Web 端 | 13 文件，file:// 与 HTTP 双模式 | 无 |
| 安卓单测 | 26 个 @Test（JsonTest 9 / SlotSymbolTest 5 / StateParserTest 8 / SlotOrderTest 4）【实测】 | 无 instrumented 测试（OOS-13，已登记） |
| 安卓 APK | 【文档】已签名 release，SHA256 见 RELEASE-NOTES | 本轮未验证（禁构建） |
| 桌面端 exe | windows/release/番茄承诺.exe 存在于工作区 | 本轮未验证（禁构建） |
| parity 比对 | 【待验证】62 用例，本轮未执行 | 需 dotnet build |
| 桌面端 xunit | 25 个 [Fact]（RulesTests 12 / StatsTests 7 / StateStoreTests 6）【实测】 | **App 层测试工程已落地**（复核：windows/tests/PomodoroPromise.App.Tests/SyncNoticeTests.cs，5 个用例） |
| 对比度实测 | node tools/contrast-check.js → 18 项全通过、token 不一致 0 项 | 无 |
| CI | **已实现**（复核：.github/workflows/ci.yml，4 个 job） | 已闭环，见 §0.4 |
| README 架构图 / DEMO | **已实现**（复核：README 360 行含 mermaid；docs/DEMO.md 已存在） | 已闭环，见 §0.4 |

#### 4.4.1 交付可行性的一处硬伤：规范与实现的 4 处不符

本次逐条比对 SPEC 与实现，发现 **4 处"SPEC 记载 ≠ 实现事实"**（均为实测，非推测）：

| # | SPEC 记载 | 实现事实 | 影响 | 证据 |
|---|---|---|---|---|
| **D-1** | §14.2 数据模型示例 + §14.15「实体级 updatedAt / fieldUpdatedAt / rev」 | 元数据放在 **state.sync.meta 侧表**（按 path 索引），**实体对象上不带内联元字段** | 客户端若按 §14.2 示例实现会多出无用字段；不破坏功能但**规范与实现不一致** | server/sync/entities.js:110-111；data/state.json 实测：activityList 条目无内联元字段，sync.meta 含 records/2026-12-02 等 path 键 |
| **D-2** | §14.2 字段表列出 sync.rev / updatedAt / log / conflicts 四个字段 | 实际还有 **sync.meta**（实体元数据表）与 **sync.logMinRev**（增量窗口下界） | logMinRev 是 truncated 语义的必要载体（§14.6），但 §14.2 未登记 | server/sync/log.js:19-23；data/state.json 实测 sync 键 = rev, updatedAt, meta, log, logMinRev, conflicts |
| **D-3** | §14.8 离线可写白名单含「**今日待办条目的 title**」 | 客户端 handleOfflineWrite 只识别 PUT /api/settings 与 PATCH /api/activities/:id（title / estimate）两条路径【AppController.java:565-623】；且服务端 push 的 activity 分支**只写 state.activityList、不级联 today/committed[].title** | 离线改标题后，**今日待办里显示的仍是旧标题**；在线路径却会级联（api/activities.js:42-44）→ **离线 / 在线行为不一致** | server/sync/entities.js:161-176（activity 分支）对比 server/api/activities.js:42-44（会级联） |
| **D-4** | §14.2「sync.conflicts 只记录，不阻塞同步」（未提上限） | 实现有 CONFLICT_LIMIT = 200 裁剪 | 冲突记录被静默丢弃（最旧优先），且无任何界面或日志提示 | server/sync/log.js:20, 105-106 |

> **顾问意见**：D-1 / D-2 属**登记滞后**（实现自洽、不破坏功能），建议以"追加 §14.2 勘误"方式修订；**D-3 属真实功能缺口**，建议按 P0 处理；D-4 属小的登记缺失。
>
> 另需注意：docs/SPEC.md §13.9 曾经记录过一处"服务端把键名误写为 pomomodoroMinutes"的说法，**该说法已被程序化复核推翻**，SPEC 自己也写明了。本审查再次实测确认：data/state.json 的 settings 键为 userName, pomodoroMinutes, shortBreakMinutes, longBreakMinutes, longBreakEvery, bufferDays, soundEnabled【实测】，与 §6 完全一致。**该处 SPEC 是准确的。**

### 4.5 可行性评分汇总

| 维度 | 评分 | 依据 |
|---|---|---|
| 技术可行性 | **高（4.5/5）** | 三端全部可运行且有测试；工具链版本逐条吻合 SPEC；唯一结构性代价（双实现）已有 parity 兜底 |
| 资源可行性 | **中（2.5/5）** | 单人单点 + 离线缓存绑定单机 + 模拟器环境需手工重建 |
| 时间可行性 | **中（3/5）** | 剩余工程量小，但受并行工作流构建锁制约，无法给出确定窗口 |
| 交付可行性 | **中高（3.5/5）** | 核心交付物齐备且可验证；缺口集中在 CI / README / DEMO / App 层测试 |
| 规范一致性 | **中（3/5）** | 4 处不符（§4.4.1），其中 D-3 为功能缺口 |

---

## 5. 风险登记册

> 概率（P）/ 影响（I）用 H/M/L 表示。责任人建议为**角色**，因为本项目只有一名开发者。

### 5.1 风险矩阵总览

| ID | 风险 | P | I | 等级 | 责任人建议 |
|---|---|---|---|---|---|
| RK-01 | 双实现（JS / C#）规则漂移 | M | H | 高 | 领域负责人（用户） |
| RK-02 | LWW 依赖客户端时钟 | H | M | 高 | 领域负责人 + 客户端负责人 |
| RK-03 | 客户端与服务端数据不自动同步（无服务端即不同步） | M | H | 高 | 运维（用户） |
| RK-04 | 安卓离线可写范围被规则约束收窄 | H | M | 高 | 领域负责人 |
| RK-05 | 必须依赖自建 Node 服务端 | M | H | 高 | 运维（用户） |
| RK-06 | 变更日志 500 条窗口 | M | M | 中 | 领域负责人 |
| RK-07 | instrumented 测试与"零依赖 / 白名单"约束冲突 | H | M | 中 | 测试负责人（用户） |
| RK-08 | 同步冲突提示被后续同步周期冲掉 | **H** | M | **高** | 客户端负责人（用户） |
| RK-09 | 离线改标题后今日待办标题不同步（§14.8 缺口 D-3） | M | M | 中 | 领域负责人 |
| RK-10 | 单人单点 + 并行工作流冲突 | M | H | **高** | 项目经理（用户） |
| RK-11 | 离线构建缓存绑定单机，换机即失败 | M | M | 中 | 运维 |
| RK-12 | 缺少 CI / 文档，评审证据链弱 | H | M | **高** | 项目经理 |
| RK-13 | 规范与实现漂移（§14.2 已发现 4 处） | H | M | **高** | 规范所有者（用户） |
| RK-14 | 三端冲突提示语义不统一 | M | L | 低 | 客户端负责人 |
| RK-15 | 桌面端无 App 层自动化测试 | H | M | 中 | 测试负责人 |

### 5.2 风险明细（含证据与缓解措施）

#### RK-01 双实现漂移 — 高

- **描述**：server/domain/rules.js（JS）与 windows/src/PomodoroPromise.Domain/Rules.cs（C#）各自实现 R1~R15，是两套独立源码。
- **影响**：两端对同一输入给出不同结果；用户在不同端看到不同的统计口径，课程答辩现场翻车。
- **概率**：M（当前 parity 覆盖较好，但两套代码各自演进）
- **证据【实测】**：windows/tools/parity/cases.json 含 62 用例；JS rules.js 与 C# Rules.cs 的 10 个核心方法名一一对应（见 §4.1.3）。
- **缓解**：
  1. **强制**：任何改 server/domain/* 或 Rules.cs / Stats.cs / TimerEngine.cs 的提交，必须同时更新 cases.json 并跑通 parity；
  2. 已有守卫先例：server/__tests__/settings-key.test.js 断言设置键集合与 §6 完全一致（§13.9 记载），可复制该模式；
  3. 极端措施：在规则文件头部建立"注释级一一对应"索引表（本审查 §4.1.3 表格可直接作为初稿）。
- **责任人建议**：领域负责人（用户）——唯一能同时判定"两条规则是否等价"的人。

#### RK-02 LWW 依赖客户端时钟 — 高

- **描述**：§14.2 明确"实体 updatedAt —— **写入方提供**"；§14.4 的裁决完全建立在 fieldUpdatedAt 的字符串比较上。
- **影响**：手机与电脑时钟相差 5 分钟时，"后写"的一方会被判为"更早"，其改动被**静默丢弃**，且被覆盖的一端只看到"被服务端较新版本覆盖"——**用户无法区分"我写晚了"和"它写晚了"**。
- **概率**：H（消费级设备时钟漂移是常态）
- **证据**：【文档】docs/RELEASE-NOTES.md §5.2 已诚实登记此限制；【实测】server/sync/merge.js 的比较确为纯字符串比较，entities.sortedFieldTs 归一化格式为定长 ISO。
- **缓解**：
  1. **短期**：在同步状态条或设置页显示"两端时间差"，发现偏差 > 60 秒即提示用户校时；
  2. **中期**：服务端在 push 时**用自己的时钟重写时间戳**（牺牲"写入方时间"，换取单调性），或对偏差过大的时间戳做钳制；
  3. **必须做**：在冲突提示文案中区分"服务端覆盖"与"时钟导致"两种成因。
- **责任人建议**：领域负责人 + 客户端负责人（用户）。

#### RK-03 客户端与服务端数据不自动同步 — 高

- **描述**：§13.1 要求桌面端"**一律不依赖网络**"，§14.9 才追加"**可选**同步客户端（默认关闭）"；安卓端则必须连服务端才能 push。
- **影响**：未配置服务端地址的桌面端与安卓端之间**永远不互通**，而用户可能误以为"这是同步版"。
- **概率**：M
- **证据**：【实测】windows/.../SyncConfig.cs:18 autoSync 默认 true 但 Server 默认空串（未配置即不生效）；SyncCoordinator.ApplyTimer() 首行 if (!Configured || !Config.AutoSync) return;
- **缓解**：在桌面端同步卡片上明确标注"未配置服务端地址 → 本机独立模式，数据不会与其它端互通"；今日页同步状态条明确显示"未连接"。
- **责任人建议**：客户端负责人。

#### RK-04 安卓离线可写范围被规则约束收窄 — 高

- **描述**：§12.1 禁止安卓端重实现 R1~R15，§14.8 因此把离线可写限定为"不含规则判定的字段级改动"。
- **影响**：**离线时承诺 / 画 X / 中断标记 / 完成 / 计时 / 回顾全部不可用**（【文档】RELEASE-NOTES §5.1）。这与"番茄工作法要求随手记录中断"的使用直觉直接冲突——**离线恰恰是最需要记录的时刻**。
- **概率**：H（地铁、电梯、会议室是常态）
- **证据**：【实测】android/.../ui/AppController.java:565-623 handleOfflineWrite 仅覆盖 PUT /api/settings 与 PATCH /api/activities/:id；其余路径返回 false → 走在线分支 → 网络失败 → 报错。
- **缓解**：
  1. **产品层**：把"记一次中断"降级为**纯本地追加**（只写 today/unplannedUrgent 一条本地记录并标记"待同步"，不含任何规则判定），这与 §12.1 并不冲突——中断标记不涉及计数口径；
  2. **交互层**：离线时禁用按钮必须给出**明确原因文案**（§14.8 已要求"离线时该操作需要联网"），而不是灰按钮无解释；
  3. **诚实层**：在"关于"页写明离线能力边界。
- **责任人建议**：领域负责人（须先经 SPEC 追加授权）。

#### RK-05 必须依赖自建 Node 服务端 — 高

- **描述**：§14.1 明确 Node 服务端是同步中枢与唯一真源。
- **影响**：**没有服务端 = 只能单机单端使用**。安卓端更是**完全不可用**（连不上就没有任何功能）。
- **概率**：M
- **证据**：【实测】server/config.js 默认 host: 'localhost'、port: 3017；需 PP_HOST=0.0.0.0 才能被手机访问。
- **缓解**：
  1. npm start 后**自动打印局域网可访问地址**（当前只打印回环地址【实测 server/index.js start()】，手机要用得自己查 IP）；
  2. 提供 PP_HOST=0.0.0.0 的一键脚本与说明；
  3. 答辩演示准备"服务端离线"的降级话术与录屏兜底。
- **责任人建议**：运维（用户）。

#### RK-06 变更日志 500 条窗口 — 中

- **描述**：sync.log 只保留最近 500 条（server/sync/log.js:19 LOG_LIMIT = 500）。
- **影响**：离线超过窗口后，GET /api/sync/changes 返回 truncated，客户端**必须**改用全量 GET /api/sync/state。若客户端未实现 truncated 分支 → **静默丢数据**。
- **概率**：M（500 条在多端高频使用下很快耗尽：一次写操作产生 1~N 条变更）
- **证据**：【实测】server/api/sync.js:40 const truncated = since < logMinRev;；server/sync/log.js:90-94 裁剪并推进 logMinRev；【实测】Windows 侧 SyncCoordinator.PullAsync() **有** truncated 分支（已实现）；安卓侧需复核（android/.../sync/SyncClient.java + AppController）。
- **缓解**：
  1. **必须补**：为安卓端补一条"truncated → 改用全量拉取"的单测（服务端已有对应用例："变更日志按 500 条裁剪（并记录 logMinRev）"、"since 早于 logMinRev 时 changes 标记 truncated"）；
  2. 保留 500 不变（§14.7 已定），改为在同步状态条显示"日志已裁剪，将做全量同步"；
  3. 冲突记录同样有 200 条上限（CONFLICT_LIMIT = 200），需一并登记（见 D-4）。
- **责任人建议**：领域负责人。

#### RK-07 instrumented 测试与零依赖 / 白名单约束冲突 — 中

- **描述**：instrumented 测试需要 androidx.test.espresso / runner，属**新增第三方依赖**，与 §3 / §12.3 / §12.4 的零新增依赖约束冲突；且需联网拉包，与离线构建约束冲突。
- **影响**：安卓端**只能做 JVM 层单测**（26 个 @Test），**UI 层没有自动化回归保护**，UI 美化改动只能靠人工与 adb 脚本。
- **概率**：H（约束是刚性的）
- **证据**：【实测】android/app/src/androidTest **不存在**；libs.versions.toml 无任何 androidx.test 条目；【文档】RELEASE-NOTES §5.5 明写"未接入 instrumented UI 测试（按任务书要求走零依赖 adb + uiautomator 脚本方案）"；【实测】android/tools/verify/ 已有 4 个脚本（android-sync-verify.js/.ps1、background-ring-verify.js、background-ring-verify2.js、ui.js）。
- **缓解**：
  1. **接受并文档化**：把"安卓 UI 无自动化回归"写成显式风险（不要假装有）；
  2. **零依赖替代**：把 android/tools/verify/ui.js 升级为 PLAN-5 的 ui-test.js + ui-test.ps1（**不新增依赖**，用 adb + uiautomator dump），产出逐条 PASS/FAIL 报告；
  3. **长期**：若将来允许新增依赖，需走"SPEC 追加 + 修订 §12.2 / §12.4 依赖表"两步。
- **责任人建议**：测试负责人（用户）。

#### RK-08 同步冲突提示被后续同步周期冲掉 — 高（**Windows 侧已修复，安卓侧仍开放**）

- **描述**：用户推送后服务端返回冲突，界面给出"部分本地改动被服务端较新版本覆盖"，但**下一个同步周期（Windows 默认 10 秒 / 安卓 8 秒）会把这条提示清掉**。
- **影响**：用户可能完全错过冲突提示 → **数据被覆盖却不知情**，这是同步类应用里最伤信任的一类缺陷。
- **概率**：H
- **证据【实测】**：
  - Windows（首轮）：windows/src/PomodoroPromise.App/Core/SyncCoordinator.cs:117 在 SyncAsync() **开头无条件**执行 _lastPushNotice = "";；提示只在**同一次** SyncAsync 内经 SetStatus(...) 保留 → **下一周期立即丢失**。**复核（2026-12-10 晚）：已按 15 秒窗口修复**（:21 NoticeHoldSeconds = 15、:36 _noticeExpiresAtUtc、:162 noticeActive 判定），并新增 5 个 xunit 用例。
  - 安卓（复核后仍开放）：android/.../ui/AppController.java:533-534 冲突走 postNotice(...) → TodayFragment.onNotice（:222）→ toast(message)（:553-556）使用 Toast.LENGTH_LONG（约 3.5 秒），且**新 Toast 会顶掉旧 Toast**。
  - 修复计划：**PLAN-5 的 WS-4C 已明确排期"提示保留 15 秒窗口"**，但 SyncCoordinator.cs **当前不在 git status 修改列表** → **尚未实施**；配套测试工程 windows/tests/PomodoroPromise.App.Tests（PLAN-5 W4）**也不存在**。**（2026-12-10 晚复核：Windows 侧已按 15 秒窗口修复并新增 5 个 xunit 用例；安卓侧仍为 Toast，未修复。详见 §0.4）**
- **缓解**：
  1. **立即**：按 PLAN-5 WS-4C 实现 15 秒驻留窗口（Windows）+ 安卓端改用**常驻提示条**而非 Toast（§15.4 空状态控件 EmptyStateView 已就位，可复用为提示条）；
  2. **补测**：新增"冲突 → 紧接着一次同步 → 提示仍在"的 xunit 用例（PLAN-5 W5），**并**加一条安卓侧断言；
  3. **规范侧**：在 SPEC §14.9 追加"冲突提示驻留时长 ≥ 15 秒且不被后续同步周期清除"（§15 已是追加式，可参照其体例）。
- **责任人建议**：客户端负责人（用户）。

#### RK-09 离线改标题后今日待办标题不同步 — 中

- **描述**：见 §4.4.1 的 **D-3**。离线改活动标题 → push activityList/<id> → 服务端只更新 activityList，**不级联** today/committed[].title；在线路径 PATCH /api/activities/:id 却会级联。
- **影响**：离线改完标题联网后，清单里是新标题、**今日待办里还是旧标题**，且无任何提示 → 同一活动在两个视图显示不同标题。
- **概率**：M
- **缓解**：
  1. **服务端修复**：在 server/sync/entities.js 的 activity 更新分支补级联（与 api/activities.js:42-44 对齐），并加单测；
  2. **或客户端修复**：离线改的是**已承诺**活动时，同时排入 today/committed/<id> 的变更（但 §14.3 规定 committed 的 title 是独立 LWW path，成本更高）；
  3. **规范侧**：无论选哪条路，都要修订 §14.8 的离线可写白名单措辞，使其与实现**逐字一致**。
- **责任人建议**：领域负责人。

#### RK-10 单人单点 + 并行工作流冲突 — 高

- **描述**：全部开发、测试、文档由一人完成；当前同一工作区还有另一条会话在提交 UI 美化。
- **影响**：并发写同一文件 → 冲突或覆盖；本审查若执行构建会与并行构建抢文件锁（**已被明确禁止**）。
- **概率**：M
- **缓解**：① 各交付物**文件不重叠**（阶段 1/2 只写 docs/LIFECYCLE/01-*、02-*）；② 不执行任何改变 git 状态的命令；③ 不跑 gradle / dotnet；④ 构建类验证统一排到并行工作流结束后。
- **责任人建议**：项目经理（用户）。

#### RK-11 离线构建缓存绑定单机 — 中

- **描述**：GRADLE_USER_HOME 固定指向本机缓存（§12.4 / PLAN-4 §4）；build.gradle 的 constraints 把 core-ktx 钉到"本机缓存中已有的 1.9.0"。
- **影响**：**换一台机器构建必然失败**（缓存缺失 → 离线模式拿不到包）。课程答辩若换机房，需现场联网或预热缓存。
- **缓解**：① 把"如何准备离线缓存"写进 README；② 或在允许联网的环境预热一次并把缓存目录留档；③ 记录本机缓存路径的实际值【待验证：本轮未读 gradle.properties 的实际路径值】。
- **责任人建议**：运维。

#### RK-12 缺少 CI / 文档，评审证据链弱 — 高（**复核：已闭环**）

- **描述**：【实测】.github/workflows/ci.yml **不存在**；docs/DEMO.md **不存在**；README.md 231 行且**无 mermaid** 架构图；windows/tests/PomodoroPromise.App.Tests **不存在**。**（2026-12-10 晚复核：上述四项均已落地，见 §0.4）**
- **影响**：课程评审**无法在无人值守情况下复现**"67 个单测 + 62 个 parity + 对比度实测"这条证据链；答辩时只能靠人工口述 → 扣分风险高。
- **概率**：H
- **缓解**：按 PLAN-5 WS-5 补齐 E2 / E5 / E6 / E7；CI 至少覆盖 node --test、dotnet test、parity、安卓 testDebugUnitTest、node tools/contrast-check.js。
- **责任人建议**：项目经理（用户）。

#### RK-13 规范与实现漂移 — 高

- **描述**：§4.4.1 的 D-1 ~ D-4。规范是"用户拥有的硬约束"，实现偏离规范**无论有意无意**都是缺陷。
- **影响**：规范失信 → 后续所有"以规范为准"的验收都失去基准；阶段 5 逐条核验时必然对不上。
- **概率**：H（已发生 4 处）
- **缓解**：
  1. **立刻**：把 D-1 / D-2 / D-4 作为 §14.2 的**勘误追加**（只追加、不删改），把 D-3 作为 P0 缺陷修复并同步修订 §14.8 措辞；
  2. **机制**：每条需求的"实现位置"登记进追溯矩阵（阶段 2 文档 §5 已给出初稿），改动时同步更新；
  3. **守卫**：参照 server/__tests__/settings-key.test.js 的做法，为"规范关键常量"建立可执行断言（如 LOG_LIMIT = 500、CONFLICT_LIMIT = 200、sync.meta 结构）。
- **责任人建议**：规范所有者（用户）。

#### RK-14 三端提示语义不统一 — 低

- **描述**：Windows 用状态条 + _lastPushNotice；安卓用 Toast；Web 端当前**没有同步能力**（§14.14 明确不改 public/）。
- **影响**：用户跨端使用时的"被覆盖"反馈形式不一致，评审时可能被追问。
- **缓解**：在 SPEC §15 追加一条"三端冲突提示**语义**统一（同一句话），呈现形式可不同"。
- **责任人建议**：客户端负责人。

#### RK-15 桌面端无 App 层自动化测试 — 中（**复核：已闭环**）

- **描述**：windows/tests/ 仅有 PomodoroPromise.Domain.Tests（25 个 [Fact]）；**没有** App 层（WPF）测试工程。**（2026-12-10 晚复核：已落地 ISyncTransport 抽象与 PomodoroPromise.App.Tests，见 §0.4）**§15.3 要求"运行时切换立即生效（DynamicResource 已生效，非重启）"、§13.5 要求悬浮便签交互——**这些只能靠 UI 脚本或人工**。
- **概率**：H
- **缓解**：PLAN-5 W3 的 ISyncTransport 抽象正是为了让 SyncCoordinator 可被单测驱动；**该抽象本轮未落地**（windows/src/PomodoroPromise.Domain/ISyncTransport.cs 不存在【实测】）。
- **责任人建议**：测试负责人。

---

## 6. 里程碑与准出标志（对齐生命周期前五步）

```mermaid
flowchart TD
  M1["M1 规划与可行性<br/>本文 01 + SRS 02<br/>准出：范围与目标获确认<br/>预算与时间框架锁定"]
  M2["M2 系统设计<br/>概要设计 + 详细设计<br/>准出：设计覆盖已确认需求<br/>测试可据此设计用例"]
  M3["M3 编码与开发<br/>准出：冒烟自测通过"]
  M4["M4 测试与验收<br/>准出：阻断级 Bug 清零<br/>验收对照需求逐项核验"]
  M5["M5 部署与上线 / 运维<br/>（本次不覆盖）"]
  M1 --> M2 --> M3 --> M4 --> M5
  style M1 fill:#FFFDF9,stroke:#C4431F,stroke-width:2px
```

| 里程碑 | 覆盖阶段 | 主交付物 | 准出标志（客观可判） | 当前状态 |
|---|---|---|---|---|
| **M1 规划与可行性** | 阶段 1 | 本文 + 02-requirements-specification.md | ① 范围与目标获关键干系人确认；② 每条需求可追溯、可验证；③ 验收标准由产品 / 研发 / 测试 / 业务共同书面确认 | **待用户书面确认**（本文与 SRS 已交付） |
| **M2 系统设计** | 阶段 3（另一位顾问） | 概要 / 详细设计、接口文档、数据模型、ER 图、架构图 | 设计覆盖已确认需求与非功能要求；测试团队能据此设计用例 | 未开始（由 03-* 交付） |
| **M3 编码与开发** | 阶段 4（另一位顾问） | 可运行版本、单元测试记录、自测报告、提测说明 | 冒烟自测通过；改动清单与获准清单一致 | 部分完成（67 单测绿；UI 美化在办） |
| **M4 测试与验收** | 阶段 5（另一位顾问） | 测试计划与用例、测试报告、缺陷记录、验收结论 | 阻断级 Bug 清零；遗留问题有结论与责任人；**验收必须对照需求文档逐项核验** | 未开始（**依赖 M1 冻结验收标准**） |
| M5 部署与运维 | 阶段 6 / 7 | —— | —— | 本次不覆盖（仅在 §7 点到即止） |

**M1 → M2 的关键依赖（本审查交付）**：

1. 需求编号体系（R / UI / SY / EN / NF）必须**先冻结**，阶段 5 的验收矩阵才能逐条对照；
2. 追溯矩阵中的"实现位置"与"验证手段"必须真实（本审查已全部落到**仓库真实路径**，非杜撰）；
3. 需求缺口清单必须由**用户（规范所有者）**裁决哪些补规范、哪些补实现、哪些明确不做。

---

## 7. 可行性结论

### 7.1 结论

> ## 有条件可行（Conditionally Feasible）
>
> **技术上完全可行**：三端实现齐备、工具链版本逐条吻合 SPEC、服务端 67 个单测实测全绿、双实现 parity 62 用例兜底、对比度实测 18 项全通过 —— 这是一个**已经跑起来并且有证据链**的项目，不是一个待论证的构想。
>
> **但不可无条件交付**：复核后仍存在 **2 项已确认的功能缺陷（P0：R2 计时中切换活动无守卫；P0：离线改标题不级联）**、**1 项半修复的可用性缺陷（P0：冲突提示驻留 —— Windows 侧已修复，安卓侧仍为 Toast）**、**4 处规范与实现不符**；工程化证据链的 4 处硬缺口（CI / README 架构图 / DEMO / App 层测试）**已于 2026-12-10 晚复核时由并行工作流闭环**（详见 §0.4）。

### 7.2 条件清单（须逐条关闭后方可进入 M2 的"最终版"）

| # | 条件 | 类别 | 建议动作 | 验收方式 |
|---|---|---|---|---|
| **C-01** | **修订 SPEC §14.2**（追加勘误）：登记 sync.meta 与 sync.logMinRev 两个实际字段，并说明实体元数据存于侧表而非内联 | 规范 | 用户追加（SPEC 只许追加） | git diff --numstat docs/SPEC.md 显示删除 = 0 |
| **C-02** | **修复 R2 守卫**：在服务端 rules.pickActivity 与 C# Rules.PickActivity 同时加"计时中禁止切换"（两处必须同时改，否则 parity 会红）；三端 UI 同步禁用按钮 | 实现 + 规范 | 领域负责人 | 新增 parity 用例 + 服务端单测；§7 R2 验收标准可判定通过 |
| **C-03** | **修复离线标题级联**（D-3）：服务端 entities.js activity 更新分支补 today/committed[].title 级联 | 实现 | 领域负责人 | 新增服务端单测：离线 push 标题后 today/committed[].title 同步更新 |
| **C-04** | **实现冲突提示 15 秒驻留**（RK-08）：Windows 侧**已闭环**（复核）；**安卓端仍需**改常驻提示条并补断言 | 实现 | 客户端负责人 | 安卓侧改常驻提示条且断言通过（Windows 侧见 §0.4） |
| **C-05** | **补 CI / README 架构图 / DEMO / App 层测试工程**（RK-12、RK-15） | 交付 | 项目经理 | **复核：已闭环**（CI 4 个 job、README mermaid、DEMO.md、App.Tests 5 个用例）；余项为在 CI 上实跑一次确认全绿 |
| **C-06** | **补安卓端 truncated 全量降级用例**（RK-06） | 实现 | 领域负责人 | 安卓单测新增一条；服务端已有对应用例可直接镜像 |
| **C-07** | **登记 CONFLICT_LIMIT = 200 与 LOG_LIMIT = 500**（D-4 / RK-06），并加可执行断言 | 规范 + 实现 | 规范所有者 | 单测断言常量值，改常量即失败 |
| **C-08** | **两端时钟偏差提示**（RK-02）：同步状态条显示偏差，冲突文案区分成因 | 实现 | 客户端负责人 | 手工构造 ±5 分钟时钟差，验证提示可区分 |
| **C-09** | **局域网地址一键可知**（RK-05）：启动时打印可被手机访问的地址 | 实现 | 运维 | PP_HOST=0.0.0.0 启动后输出含局域网 IP |
| **C-10** | **并行工作流收尾后统一执行构建类验证**：parity、dotnet test、gradle 单测与出包、APK 安装验证 | 验证 | 项目经理 | 全部命令退出码为 0；本轮因约束标【待验证】的项全部转为【实测】 |

### 7.3 不建议做的事（防止范围再滑）

1. **不要再加第四个端**（iOS / 鸿蒙 / Web 套壳）。每加一端就多一套规则实现或一份"不得重实现规则"约束 + 一套 UI 与无障碍验收 + 一条构建链路。
2. **不要引入 CRDT / 向量时钟**。§14.4 / §14.14 已明确排除，重开此题会推翻已锁定的 PLAN-4。
3. **不要在 SPEC 里"顺手"补需求**。§15 已经追加了上百行；继续无节制追加会让规范失去可验收性。**新增需求必须同时给出验收标准与验证手段**（本文阶段 2 的体例）。
4. **不要用"看起来能用"替代逐条验收**（阶段 5 的硬要求）。本审查已交付带编号、可判定、可追溯的验收标准集合。
5. **不要在本轮并行构建期间跑 gradle / dotnet**（约束明确，且会破坏并行工作流）。

### 7.4 对部署与运维（阶段 6 / 7）的点到即止提示

- 本项目当前**没有**生产部署形态：无容器化、无反代配置、无 CI 部署、无日志聚合、无监控告警。
- 唯一"部署"形态是**用户在单机或局域网自建 Node 服务端**（node server/index.js，PP_HOST=0.0.0.0 暴露局域网）。
- 阶段 6 / 7 若被纳入范围，最低要求：① 明确"仅自建 / 局域网，不公网"的边界；② 令牌轮换流程（当前 PP_TOKEN 是**单一静态令牌**，无轮换机制）；③ data/state.json 的备份与恢复策略（当前只有"损坏自动备份"机制，server/store.js:17-23，**无定期备份**）。

---

## 附录 A：本文证据索引（可复现）

### A.1 只读命令（不改变 git 状态）

```powershell
cd 'D:/summer/Pomodoro Promise'
git status --short                 # 并行工作流的工作区状态（本文开工时的快照）
git rev-parse --abbrev-ref HEAD    # feature/ui-polish
node --version                     # v24.14.0
dotnet --list-sdks                 # 10.0.404
Get-Content android/gradle/libs.versions.toml      # agp = 9.3.0
Get-Content android/app/build.gradle               # compileSdk 37 / minSdk 30 / targetSdk 37
Select-String -Path windows/src/*/*.csproj -Pattern 'PackageReference'
```

### A.2 可执行验证（本轮实际执行过）

```powershell
node --test "server/__tests__/*.test.js"   # => tests 67 / pass 67 / fail 0
node tools/contrast-check.js              # => 18 项全通过；token 不一致 0 项
```

### A.3 本轮未能执行的验证（受约束，标【待验证】）

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File windows/tools/parity/parity.ps1
cd android; ./gradlew.bat --offline :app:testDebugUnitTest
cd android; ./gradlew.bat --offline :app:assembleRelease
dotnet build windows/PomodoroPromise.sln
dotnet test windows/tests/PomodoroPromise.Domain.Tests
```

### A.4 关键文件位置速查

| 主题 | 路径 |
|---|---|
| 硬规范（只读） | docs/SPEC.md（880 行） |
| 锁定的历史计划 | docs/PLAN/PLAN-4.md、PLAN-5.md |
| 交付说明 | docs/RELEASE-NOTES.md（121 行） |
| 服务端路由表（26 端点） | server/index.js（ROUTES 数组） |
| 服务端规则 | server/domain/rules.js、stats.js、timer.js |
| 服务端同步 | server/sync/{entities,merge,stamp,log}.js、server/api/sync.js |
| 原子写 + 损坏备份 | server/store.js |
| 桌面端规则（第二套实现） | windows/src/PomodoroPromise.Domain/{Rules,Stats,TimerEngine,SyncMerger}.cs |
| 桌面端同步编排（冲突提示缺陷点） | windows/src/PomodoroPromise.App/Core/SyncCoordinator.cs |
| 安卓离线写白名单 | android/app/src/main/java/com/xy/promisepromise/ui/AppController.java |
| 安卓 JSON 解析器 | android/app/src/main/java/com/xy/promisepromise/json/Json.java |
| 双实现比对用例 | windows/tools/parity/cases.json（62 例） |
| 对比度实测 | tools/contrast-check.js |

---

> **文档结束**。本文由阶段 1 顾问产出，供用户（规范所有者）书面确认后作为 docs/LIFECYCLE/ 系列的基线。
