# 系统设计说明书（阶段 3）

> 项目：番茄承诺 · Pomodoro Promise（把《番茄工作法图解》落成可运行应用）
> 仓库：D:/summer/Pomodoro Promise　审查角色：软件交付与质量顾问（阶段 3 系统设计）
> 审查时间：2026-12-10　基线 commit：c54b7ad（工作区另有 PLAN-5 未提交改动，文中逐处标注）
> 上游规范：docs/SPEC.md §0~§15（用户拥有，只读）　执行计划：docs/PLAN/PLAN-1..5.md
> 配套文档：04-coding-and-self-test-report.md（阶段 4）、05-test-and-acceptance-report.md（阶段 5）

---

## 0. 本文档的方法论与证据规则

1. **只读审查**：全部结论来自仓库内既有文件与本次实际执行的只读 / 测试命令，不修改任何既有文件。
2. **行号可追溯**：引用实现时给出「路径:行号」；引用规范时给出「SPEC §x.y」。
3. **数字自统计**：文件数、行数、端点数、用例数均由本次命令实际统计得出（命令见 04 报告 §2），不使用概数。
4. **设计缺失如实写**：实现先行、设计未登记的条目集中列在 §4.2「设计覆盖度自评」，不粉饰。
5. **未跑构建的结论一律标注**：gradle / dotnet / 模拟器相关结论均引用仓库内既有记录并标注「待父会话复验」。

---

## 1. 概要设计

### 1.1 整体架构

系统由**一个权威服务端 + 三个非权威客户端**组成。服务端是同步中枢与规则真源；三个客户端中，Web 端与 Android 端**完全依赖服务端裁决**，Windows 端则**自带一套完整规则实现**（离线自包含），并通过同步协议与中枢对接。

~~~mermaid
graph TB
    subgraph Web["Web 端 · 零依赖原生 HTML/CSS/JS"]
        WV["index.html + public/js/*<br/>四视图：今日/清单/回顾/设置<br/>全局命名空间 PP，script 顺序加载"]
        WS["public/js/symbols.js<br/>符号渲染（§9.2）"]
    end

    subgraph Android["Android 端 · Java + XML 视图"]
        AF["ui/*Fragment + TimerRingView + SlotsView<br/>只做 UI + API 调用"]
        AC["ui/AppController<br/>离线检测 / 待推送队列 / 主动拉取 8s"]
        AP["service/PomodoroService<br/>前台服务 · 以服务端 endsAt 为唯一时间基准"]
        AJ["json/Json.java 自研纯 Java JSON 解析器"]
    end

    subgraph Win["Windows 端 · .NET 10 + WPF + C#"]
        WF["四页面板 + 悬浮便签 + 托盘常驻"]
        WD["PomodoroPromise.Domain<br/>Rules/Stats/TimerEngine/StateStore<br/>自实现完整 R1~R15（离线自包含）"]
        WS2["SyncCoordinator<br/>定时 10s + 启动 + 获得焦点 主动拉取"]
    end

    subgraph Server["Node 服务端 · 零第三方依赖（唯一真源）"]
        R["server/domain/rules.js<br/>R1~R15 规则"]
        S["server/domain/stats.js<br/>鼓-缓冲区-绳子"]
        T["server/domain/timer.js<br/>计时状态机"]
        SY["server/sync/*<br/>entities/merge/stamp/log<br/>字段级 LWW + 变更日志 + 冲突记录"]
        API["server/api/*（6 模块）<br/>26 个 /api/* 端点"]
        ST["server/store.js<br/>原子写 + 损坏备份"]
    end

    FS[("data/state.json<br/>权威状态 + sync 账本")]

    Web -- "HTTP/JSON + Bearer token<br/>写操作返回完整新状态" --> API
    Android -- "同上（§12.1 只做 UI+API，不重实现规则）" --> API
    Win -. "可选同步客户端（默认关闭）<br/>只依赖协议，不依赖服务端代码" .-> SY
    API --> R
    API --> S
    API --> T
    API --> SY
    R & S & T --> ST
    SY --> ST
    ST --> FS
    SY --> FS

    style Server fill:#FFF3EC,stroke:#E4572E
    style Win fill:#F2F6F2,stroke:#3F7D58
    style Android fill:#F7F3EC,stroke:#8A7F71
    style Web fill:#F7F3EC,stroke:#8A7F71
~~~

**三条核心架构决策**

| 决策 | 内容 | 依据 |
|---|---|---|
| 规则在服务端 | 原子性、计数口径、预估序列、统计、鼓-缓冲区-绳子全部由服务端裁决；客户端不持有业务规则 | SPEC §4、§12.1 |
| 桌面端例外 | Windows 端是**第二套规则实现**（离线自包含，不调 /api/*），与 Node 实现**函数级一一对应** | SPEC §13.1、§13.6 |
| 同步中枢 | Node 服务端持有 rev / 变更日志 / 冲突记录，字段级 LWW 裁决在此发生；客户端只回填服务端返回值 | SPEC §14.1、§14.4 |

> **一致性风险（设计明示）**：Windows 端规则与同步合并规则都存在**第二套实现**。项目用 windows/tools/parity/ 的双实现逐字节比对工具钉死（详见 §2.1）。

### 1.2 三端角色与权威性

| 端 | 技术栈 | 权威性 | 规则实现位置 | 网络 |
|---|---|---|---|---|
| Node 服务端 | Node.js 标准库（node:http / node:fs） | **唯一真源** | server/domain/* | 监听 HTTP，默认 localhost:3017 |
| Web 端 | 原生 HTML+CSS+ES5+（无打包、无 ESM） | 非权威 | 无（纯展示） | 依赖服务端 |
| Android 端 | Java 11 + XML 视图 + AndroidX | 非权威 | 无（§12.1 禁止） | 依赖服务端；离线时只读缓存 + 有限队列 |
| Windows 端 | .NET 10 + WPF + C# | 非权威（同步时） | PomodoroPromise.Domain（自实现 R1~R15） | **不依赖**；同步客户端可选、默认关闭 |

**权威性判定**：Windows 端在**未配置同步**时是「离线权威」（本地规则 + 本地文件）；**配置同步后**降级为「服务端权威副本」，LWW 裁决以服务端为准。

### 1.3 模块划分

#### 服务端 server/（23 文件 / 2937 行，含测试）

| 路径 | 职责 | 关键出口 |
|---|---|---|
| server/index.js | HTTP 入口、路由表、鉴权、静态资源、写前后变更捕获 | ROUTES（26 条，:142）、readState()（:49）、withState()（:70）、captureChanges()（:41）、isAuthorized()（:206） |
| server/config.js | 端口 / 监听地址 / 令牌 / 数据文件路径，全部走环境变量 | PP_HOST / PP_PORT / PP_TOKEN / PP_DATA_FILE |
| server/store.js | 状态读写、内存缓存、原子写、损坏备份 | load()（:13）、save()（:29） |
| server/domain/rules.js | R1~R15 领域规则（纯函数，不碰 HTTP / FS） | 27 个导出 |
| server/domain/stats.js | 鼓-缓冲区-绳子与三项统计 | avgDailyPomodoros()（:16）、drumBufferRope()（:37） |
| server/domain/timer.js | 计时器状态机（idle/running/paused）、惰性结算、分桶计数 | KINDS（:5）、startTimer()（:15）、settle()（:96）、stopTimer()（:62） |
| server/api/_common.js | 统一响应包装 ok(state, extra) / fail(err) | 全端点统一 {ok,state} |
| server/api/activities.js | 活动清单增删改查、R5 拆分提示 | — |
| server/api/today.js | 承诺 / 选中 / 中断标记 / 画 X / 完成 / 撤销、R10 超流量软提示 | — |
| server/api/timer.js | 计时器启停 / 暂停 / 恢复 / 放弃 / 回执 | — |
| server/api/records.js | 记录表、四阶段回顾、统计、回顾文案 | — |
| server/api/settings.js | 设置读写 + 取值范围校验 + 导入覆盖 + SETTING_KEYS 守卫清单 | validateValue() |
| server/api/sync.js | 3 个同步端点（state / changes / push）+ push 内规则校验 | — |
| server/sync/entities.js | 实体视图抽取 path → envelope，元数据集中存 state.sync.meta | META_KEYS（:16）、TODAY_FIELDS（:19）、extractEntities()（:68） |
| server/sync/merge.js | 字段级 LWW 合并（§14.4 全表） | isNewer()（:20）、fillFromEntityTs()（:51）、mergeEntity()（:69） |
| server/sync/stamp.js | 写前 / 写后差分捕获，给变化字段盖服务端时钟 | diffEnvelopes()（:21） |
| server/sync/log.js | 全局 rev、日志裁剪、冲突记录、旧状态迁移补齐 | LOG_LIMIT=500（:19）、CONFLICT_LIMIT=200（:20）、ensureSync()（:31）、appendChanges()（:62） |
| server/__tests__/*.test.js | 6 个测试文件 / **67 个用例** | 见阶段 4 / 阶段 5 报告 |

#### Web 端 public/（12 文件 / 1373 行）

~~~
public/js/util.js     通用工具（DOM/日期/格式化）      PP.util
public/js/api.js      后端 API 封装 + pp_token 注入     PP.api
public/js/state.js    前端状态 + 整体重渲染调度         PP.store
public/js/symbols.js  原书符号系统渲染（§9.2）         PP.symbols
public/js/sound.js    Web Audio 合成铃音               PP.sound
public/js/timer.js    SVG 环形进度 + MM:SS 倒数        PP.timer
public/js/views/*.js  四视图渲染                       PP.views.*
public/js/app.js      入口：视图切换 / 重渲染 / 快捷键   PP.app
~~~

加载顺序（public/js/app.js:3-7 注释明示）：util → api → state → symbols → sound → timer → views/* → app。
**不使用 ES Modules**——file:// 下 ESM 会被 CORS 拦截，「双击 index.html 就能跑」是硬目标（SPEC §3）。

#### Android 端 android/（主代码 34 Java / 4028 行 + 资源 38 XML / 1237 行）

| 包 | 职责 |
|---|---|
| ui/ | 4 个 Fragment（今日 / 清单 / 回顾 / 设置）+ 关于页、AppController（轮询 / 离线 / 队列 / 主动拉取 8s）、Prefs、SlotsView（自绘符号）、TimerRingView（自绘环）、EmptyStateView、Motion（动效，工作区新增） |
| net/ | ApiClient（HttpURLConnection）、ApiException |
| json/ | **自研纯 Java JSON 解析器** Json.java / JsonWriter.java（生产与单测共用同一实现） |
| model/ | 状态数据类（AppState / Settings / ActivityItem / CommittedEntry / Slot / Mark / UnplannedItem / RecordRow / TimerState / Stats / DrumBufferRope） |
| sync/ | SyncStore（SharedPreferences 缓存 + 待推送队列 + last_rev）、SyncClient（拉取 / 推送，不做规则裁决） |
| service/ | PomodoroService（前台服务，specialUse）、Notifications（常驻通知 + 系统默认提示音） |
| tools/verify/ | 零依赖 UI 自动化脚本（adb + uiautomator dump + input tap） |

**合规核实**：model/Stats.java、model/DrumBufferRope.java 只做 **JSON 反序列化 + 中文标签映射**，不参与任何计算；统计值全部来自 GET /api/stats。**未发现客户端重实现 R1~R15**（§12.1 合规）。

#### Windows 端 windows/（Domain 16 文件 / 2893 行；App 28 文件 / 2903 行）

| 工程 | 职责 |
|---|---|
| PomodoroPromise.Domain | 纯逻辑（**零 WPF 依赖**，保证 parity / xunit 可引用）：Rules.cs、Stats.cs、TimerEngine.cs、StateStore.cs、AppService.cs、StateJson.cs、JsMath.cs、IClock.cs、Models.cs、RuleError.cs、SlotKind.cs、SyncMerger.cs、SyncConfig.cs、SyncClient.cs、ISyncTransport.cs（工作区新增） |
| PomodoroPromise.App | WPF 应用层：Shell/MainWindow、Views/{Today,List,Review,Settings}View、Controls/{SlotView,TimerRing}、Sticky/StickyWindow、Tray/TrayIconService、Core/{AppController,SingleInstanceGuard,IconFactory,SoundService,SyncCoordinator,ThemeManager}、Theme/{Colors.xaml,Colors.Dark.xaml,Controls.xaml} |
| PomodoroPromise.Parity | parity C# 侧 runner（输出 cs-output.json） |
| tests/PomodoroPromise.Domain.Tests | xunit：Rules 12 + Stats 7 + StateStore 6 = **25** |
| tests/PomodoroPromise.App.Tests | xunit：SyncNoticeTests 5（**工作区新增，未提交**） |
| tools/parity | 双实现比对：cases.json（62 例）、parity.js、parity.ps1 |
| tools/verify | UI 自动化与取证：ui-verify.ps1、capture.ps1、capture-tray.ps1、sync-verify.ps1、conflict-notice*.ps1 |

### 1.4 技术选型与理由

| 选型 | 理由（可验证） | 代价 / 风险 |
|---|---|---|
| **Node.js 标准库**（node:http / node:fs） | 为一个小 REST API 引入 Express 会增加供应链与授权成本，与原书「尽量让工具简单」的哲学冲突（SPEC §3）。package.json 无 dependencies 字段 | 路由 / 鉴权 / 静态资源需手写（server/index.js:142-205） |
| **原生 HTML/CSS/JS，script 顺序加载 + 全局 PP** | file:// 下 ESM 被 CORS 拦截；全局命名空间是「双击即跑」的唯一稳妥解（SPEC §3） | 无模块化、无 tree-shaking；靠加载顺序约束（public/js/app.js:3） |
| **JSON 文件 + 原子写**（临时文件 + rename） | 断电 / 崩溃不写坏文件；用户已选（SPEC §3） | 单进程单文件，不支持并发写（Windows 端用 Mutex 单实例锁补偿） |
| **Web Audio 合成音效** | 零音频文件依赖（SPEC §2 排除外部音频） | 需用户手势解锁 AudioContext |
| **安卓端自研纯 Java JSON 解析器** | android.jar 里的 org.json 只是抛 RuntimeException("Stub!") 的桩类，JVM 单测无法使用；而单测又必须真实覆盖 JSON 解析（SPEC §12.3 已批准偏离）。生产与单测共用同一实现，保证设备端与测试端行为一致 | 自研解析器需自行保证正确性（现有 9 个 JsonTest 用例覆盖） |
| **Java + XML 视图（不用 Kotlin / Compose）** | 课程项目技术栈约束 + 零新增第三方依赖（SPEC §12.3）；Compose 需要额外 Kotlin / Compose 依赖 | 无声明式 UI 优势；深色主题需手工维护 values-night/ |
| **.NET 10 + WPF 而非 Electron / 跨平台框架** | 「启动快、常驻内存低」是硬诉求，明确拒绝 Web 套壳（SPEC §13.1、§13.7）。自包含单 exe 双击即跑，不依赖已装 .NET | 仅 Windows；发布体积 60MB+（PLAN-3 §5 R1 已登记） |
| **Windows 端第二套规则实现 + parity 逐字节比对** | 满足「完全离线自包含」硬诉求；漂移风险用工具钉死而不是靠人工同步 | 维护两套实现 = 双倍改动面；parity 必须覆盖全部规则差异点 |
| **同步用字段级 LWW（不用 CRDT / 向量时钟）** | 显式排除（SPEC §14.4 / §14.14）；单机单用户场景下 LWW 足够 | 依赖客户端时钟，**无时钟校准**（已知限制，见阶段 5 §4） |

### 1.5 同步协议设计

#### 1.5.1 契约要点

| 项 | 设计 |
|---|---|
| 三个端点 | GET /api/sync/state（全量 + rev）、GET /api/sync/changes?since=&limit=（增量）、POST /api/sync/push（推入 + 服务端 LWW 裁决） |
| 版本号 | sync.rev 全局单调递增，**每次写入 +1**（不是每实体 +1），见 server/sync/log.js:62 |
| 变更日志 | sync.log 按 rev 升序，**只保留最近 500 条**（LOG_LIMIT，log.js:19）；被裁掉条目的最大 rev 记入 sync.logMinRev，客户端 since 小于它时服务端返回 truncated:true，客户端须退回全量拉取 |
| 字段时间戳 | fieldUpdatedAt 是「字段名 → ISO 时间戳」的映射，**字段级 LWW 的落地载体**；统一 YYYY-MM-DDTHH:mm:ss.sssZ 定长格式 → 字典序即时间序（server/sync/merge.js:9-12） |
| 实体级时间戳 | updatedAt = 其所有字段时间戳的最大值；一个都没有时取 A/B 各自 updatedAt 的较大者 |
| 冲突记录 | sync.conflicts[] 元素为 path / type / field / serverTs / clientTs，**只记录不阻塞同步**，上限 **200 条**（CONFLICT_LIMIT，log.js:20） |
| 元数据落点 | **实现偏离 SPEC**：元数据统一存 state.sync.meta[path]，**不内联到实体对象上**（server/sync/entities.js:8-13 说明理由：内联会破坏「settings 只有 7 个键」的回归守卫）。详见 §4.2 D-1 |
| 不参与 LWW | timer（永远以服务端为准，客户端不得推送）、activityList / today.committed 的**数组顺序**（服务端维护，新实体追加到末尾） |
| 写入即变更 | 服务端**任何**写操作都走同一条「变更捕获」路径：写前快照 → 写后差分 → 盖服务端时钟 → rev+1 → 追加日志 → 落盘（server/index.js:41-86）。既有端点业务语义不变 |
| 推送例外 | POST /api/sync/push 标记 noCapture:true（server/index.js:200-202），因为时间戳用客户端提供值，避免服务端时钟盖掉裁决结果 |

#### 1.5.2 裁决规则表（SPEC §14.4，实现见 server/sync/merge.js:69-200）

| 情形 | 裁决 | 记冲突 |
|---|---|---|
| 客户端字段时间戳更晚 | 取**客户端**值 | 否 |
| 时间戳相等 | 取**服务端**值 | 是（type=field） |
| 任一方缺该字段时间戳 | 取**服务端**值 | 是 |
| 字段只在服务端有 | 取服务端值 | 否 |
| 字段只在客户端有 | 取**客户端**值，时间戳用客户端提供值 | 否 |
| 实体只在服务端有 | 保持服务端不变 | 否 |
| 实体只在客户端有 | 取客户端（新增） | 否 |
| 客户端删（value=null）且更晚 | 删除生效 | 否 |
| 客户端删但更早 | 保持服务端值 | 是（type=delete） |
| 服务端已删、客户端仍有值 | 客户端更晚 → 复活，否则保持删除 | 复活否 / 否则是 |

#### 1.5.3 时序图

**手机写 → 服务端 → 电脑拉取**

~~~mermaid
sequenceDiagram
    autonumber
    participant A as Android 端
    participant S as Node 服务端(权威)
    participant W as Windows 端

    A->>S: POST /api/sync/push {baseRev, changes:[{path,value,updatedAt,fieldUpdatedAt}]}
    Note over S: mergeEntity(a=服务端, b=客户端) 逐字段 LWW<br/>服务端值更晚或相等 → 取服务端值并记 conflicts
    S-->>A: {ok, rev, applied[], merged[], conflicts[], state}
    Note over A: 本地被返回的 state 整体覆盖<br/>（不增量 diff，符合 §8 语义）
    A->>A: 清空待推送队列，记录 lastRev=rev

    loop Windows 定时 10s / 启动 / 获得焦点（§14.9 主动拉取）
        W->>S: GET /api/sync/changes?since=lastRev
        S-->>W: {ok, rev, changes[], hasMore, truncated}
        alt truncated=true（since 早于 logMinRev）
            W->>S: GET /api/sync/state
            S-->>W: {ok, rev, state} 全量覆盖
        else 正常增量
            W->>W: SyncMerger.MergeEntity（与服务端同一套规则）→ 合并进本地
        end
    end
    Note over W: 电脑端不重启、不做任何写操作，也能看到手机的新活动（§14.16）
~~~

**电脑写 → 服务端 → 手机拉取**

~~~mermaid
sequenceDiagram
    autonumber
    participant W as Windows 端
    participant S as Node 服务端(权威)
    participant A as Android 端

    W->>W: 本地写操作 → AppController 捕获 before/after
    W->>W: SyncMerger.StampDiff(before, after, now) → 记录待推送队列 + 本地 meta
    W->>S: POST /api/sync/push {baseRev, changes:[...]}
    Note over S: 服务端做字段级 LWW；<br/>若服务端值更晚 → 覆盖客户端 + 记冲突
    S-->>W: {ok, rev, applied[], merged[], conflicts[], state}
    alt conflicts 非空
        W->>W: SetNotice("部分本地改动被服务端较新版本覆盖")<br/>保留 15 秒窗口（WS-4C 修复，工作区未提交）
    end
    W->>W: 本地被 state 整体覆盖

    loop Android 前台可见 8s + onResume 必拉（§14.8 主动拉取）
        A->>S: GET /api/sync/changes?since=lastRev
        S-->>A: {ok, rev, changes[], hasMore, truncated}
        A->>A: 增量合并进当前 UI（无闪烁，不整页重建）
    end
    Note over A: 手机端不重启、不做任何写操作，也能看到电脑的改动（§14.16）
~~~

### 1.6 数据模型

#### 1.6.1 ER 图（与 data/state.json 同构）

~~~mermaid
erDiagram
    APP_STATE ||--|| SETTINGS : "1:1 settings"
    APP_STATE ||--o{ ACTIVITY_ITEM : "activityList"
    APP_STATE ||--|| TODAY : "1:1 today"
    APP_STATE ||--o{ RECORD_ROW : "records"
    APP_STATE ||--|| TIMER_STATE : "1:1 timer"
    APP_STATE ||--|| SYNC_LEDGER : "1:1 sync"

    TODAY ||--o{ COMMITTED_ENTRY : "committed"
    TODAY ||--o{ UNPLANNED_URGENT : "unplannedUrgent"

    COMMITTED_ENTRY ||--o{ SLOT : "slots[]"
    COMMITTED_ENTRY ||--o{ MARK : "internalMarks[]"
    COMMITTED_ENTRY ||--o{ MARK : "externalMarks[]"

    ACTIVITY_ITEM }o--|| COMMITTED_ENTRY : "activityId"

    SYNC_LEDGER ||--o{ SYNC_META : "meta[path]"
    SYNC_LEDGER ||--o{ SYNC_LOG_ENTRY : "log[] 最近500条"
    SYNC_LEDGER ||--o{ SYNC_CONFLICT : "conflicts[] 最近200条"

    APP_STATE {
        int version
        string settings
        array activityList
        object today
        array records
        object timer
        object sync
    }
    SETTINGS {
        string userName
        int pomodoroMinutes
        int shortBreakMinutes
        int longBreakMinutes
        int longBreakEvery
        int bufferDays
        bool soundEnabled
    }
    ACTIVITY_ITEM {
        string id PK
        string title
        int estimate
        string deadline
        bool unplanned
        bool done
        string doneAt
        string createdAt
        string committedOn
    }
    TODAY {
        string date
        array committed
        array unplannedUrgent
        string currentActivityId
        int pomodorosCompleted
        object pomodorosByMinutes
    }
    COMMITTED_ENTRY {
        string activityId PK
        string title
        array slots
        bool completed
        int used
        array internalMarks
        array externalMarks
        int reestimateLevel
        object pendingReestimate
        bool pendingFill
        bool needsSplit
    }
    SLOT {
        string kind "box circle triangle"
        bool filled
    }
    MARK {
        string id PK
        string at
        string title
    }
    UNPLANNED_URGENT {
        string id PK
        string title
        string from "internal external"
        string at
        bool done
    }
    RECORD_ROW {
        string date PK
        int pomodoros
        int estimateError
        int reestimates
        bool reviewed
        object stages
    }
    TIMER_STATE {
        string status "idle running paused"
        string kind "focus shortBreak longBreak transaction"
        int minutes
        string activityId
        string startedAt
        string endsAt
        int remainingSeconds
        int voidedCount
        object settled
        bool ringing
    }
    SYNC_LEDGER {
        int rev
        string updatedAt
        object meta
        array log
        int logMinRev
        array conflicts
    }
    SYNC_META {
        string path PK
        string updatedAt
        object fieldUpdatedAt
        int rev
    }
    SYNC_LOG_ENTRY {
        string path
        object value
        string updatedAt
        object fieldUpdatedAt
        int rev
    }
    SYNC_CONFLICT {
        string path
        string type "field delete"
        string field
        string serverTs
        string clientTs
    }
~~~

**ER 图与实现的差异（实现多出的字段，已在 §4.2 登记）**：COMMITTED_ENTRY 的 used / pendingReestimate / pendingFill / needsSplit；RECORD_ROW.stages；TIMER_STATE 的 settled / ringing；ACTIVITY_ITEM.doneAt；SYNC_LEDGER 的 meta / logMinRev。SPEC §13.3 已登记前六项为「服务端实现中实际存在、§6 示例未列出」的动态字段；meta 与 logMinRev 是 §14 阶段的实现选择（§14.2 未登记）。

#### 1.6.2 数据字典

| 实体 | 字段 | 类型 | 含义 / 约束 |
|---|---|---|---|
| **SETTINGS** | userName | string(≤40) | 用户名；validateValue 截断到 40 字符 |
| | pomodoroMinutes | int 1~180 | 标准番茄钟长度；R4 分桶基准 |
| | shortBreakMinutes | int 1~60 | 短休息 |
| | longBreakMinutes | int 1~120 | 长休息 |
| | longBreakEvery | int 1~12 | 每 N 个番茄钟一次长休息 |
| | bufferDays | int 1~90 | R13 目标缓冲区 = 鼓 × bufferDays |
| | soundEnabled | bool | 音效开关；键集合由 server/api/settings.js 的 SETTING_KEYS 守卫 |
| **ACTIVITY_ITEM** | id | string a_xxx | 主键；uid('a') 生成 |
| | title | string | 只写「完成后的状态」（原书口径） |
| | estimate | int ≥0 且 ≤99 | 预估番茄数；**必须整数**（R5）；>7 触发拆分提示（不阻断） |
| | deadline | ISO 日期 / null | 最后期限 |
| | unplanned | bool | 原书 U 标记 |
| | done / doneAt | bool / ISO | 完成即移出清单，done=true 归档保留 |
| | createdAt / committedOn | ISO / 日期或 null | 创建时间 / 被选入哪一天 |
| **COMMITTED_ENTRY** | activityId | string | 外键 → ACTIVITY_ITEM.id |
| | slots[] | {kind, filled} | kind ∈ box / circle / triangle；按顺序渲染不重排 |
| | completed | bool | 完成即整行划掉 |
| | used | int | 已消耗格数（= filled 计数） |
| | internalMarks[] / externalMarks[] | {id,at,title} | R7 撇号 / R8 减号；R9 不打断计时 |
| | reestimateLevel | int 0~2 | 0=未重估 1=圆圈 2=三角形；到 2 后再满 → needsSplit |
| | pendingReestimate | {next,count} / null | 待应用的二次 / 三次预估 |
| | pendingFill | bool | 已消耗但无处安放的 X |
| | needsSplit | bool | 提示拆分活动（R6 末段） |
| **TODAY** | date | YYYY-MM-DD | **本地自然日**（localDate()），跨日惰性切换 |
| | currentActivityId | string / null | R14 二进制：任一时刻唯一 |
| | pomodorosCompleted | int | **当日完成的标准长度番茄钟数**（「鼓」的数据源之一） |
| | pomodorosByMinutes | 分钟数 → 计数 | R4 分桶，不同长度**不合并** |
| **RECORD_ROW** | date | YYYY-MM-DD | 主键 |
| | pomodoros | int | 当日标准长度番茄数 |
| | estimateError | int | **预留方格总数 − 实际消耗**（正=高估，负=低估） |
| | reestimates | int | 当天出现圆圈 / 三角形的活动条数 |
| | reviewed | bool | 走到 visualized 阶段置 true |
| | stages | 四阶段布尔 | R11 留痕：tracked / recorded / processed / visualized |
| **TIMER_STATE** | status | idle / running / paused | 状态机当前态 |
| | kind | focus / shortBreak / longBreak / transaction | 事务钟 40 分钟 |
| | minutes | int 1~240 | 本次钟长 |
| | startedAt / endsAt | ISO / null | **服务端时钟**；客户端唯一时间基准 |
| | remainingSeconds | int | 暂停时使用 |
| | voidedCount | int | 当日作废计数（R1） |
| | settled | {at,kind,minutes,activityId} / null | 惰性结算的幂等标记 |
| | ringing | bool | 已到点未回执 |
| **SYNC_LEDGER** | rev | int | 全局单调版本号 |
| | updatedAt | ISO | 服务端最后写入时刻 |
| | meta | path → {updatedAt, fieldUpdatedAt, rev} | **实现选择**：元数据集中存放 |
| | log | 数组 | 变更日志，**上限 500** |
| | logMinRev | int | 被裁剪条目的最大 rev（判定 truncated） |
| | conflicts | 数组 | 冲突记录，**上限 200** |

---

## 2. 详细设计要点

### 2.1 领域层函数映射表（server/domain/rules.js ↔ windows/src/PomodoroPromise.Domain/Rules.cs）

C# 侧把 JS 的模块级函数收进 Rules 类（注入 IClock），方法名为 **PascalCase**，语义一一对应。下表函数名均从两侧源码**实际读出**。

| JS（rules.js） | C#（Rules.cs） | 行号(JS) | 行号(C#) | 说明 |
|---|---|---|---|---|
| pad2(n) | Pad2(int) | :21 | :86 | 补零 |
| localDate(date) | FormatLocalDate(DateTime) / LocalDate() | :26 | :93 / :99 | 本地自然日 |
| nowIso() | NowIso() | :31 | :102 | ISO 毫秒串 |
| uid(prefix) | Uid(string) | :34 | :105 | id 生成（parity 前归一化） |
| createInitialState() | CreateInitialState() | :32 | :117 | 初始状态（键序对齐） |
| （隐式） | NewTodayState(date) | — | :152 | 空的 today 结构 |
| validateEstimate(raw) | ValidateEstimate(object?) | :70 | :171 | R5 整数校验（含 JS Number 语义转换） |
| buildSlots(estimate) | BuildSlots(int) | :78 | :231 | 预估 → 方格序列 |
| commitActivities(state, ids) | CommitActivities(state, ids) | :91 | :248 | R10 承诺（合并语义保留进度） |
| pickActivity(state, id) | PickActivity(state, id) | :139 | :306 | R14 唯一当前活动 |
| markInterruption(state, payload) | MarkInterruption(state, MarkInput?) | :148 | :324 | R7/R8/R9 中断标记 |
| finishActivity(state, id) | FinishActivity(state, id) | :184 | :383 | 划掉 + 移出清单 |
| undoFinish(state, id) | UndoFinish(state, id) | :194 | :410 | 撤销完成 |
| findCommitted(state, id) | FindCommitted(state, id) | :205 | :429 | 查今日待办条目 |
| emptySlotsLeft(entry) | EmptySlotsLeft(entry) | :209 | :434 | 是否还有空格 |
| consumedSlots(entry) | ConsumedSlots(entry) | :213 | :439 | 已消耗格数 |
| reservedSlots(entry) | ReservedSlots(entry) | :217 | :444 | 预留方格数（只数 box） |
| （隐式） | NextTier(level) | — | :450 | 0→circle, 1→triangle, 2→null |
| drawX(state, id) | DrawX(state, id) | :232 | :462 | 画 X / 触发重估 |
| （隐式） | MarkNeedsReestimate(entry) | — | :495 | R6 重估判定（JS 内联在 drawX） |
| applyReestimate(state, id, count) | ApplyReestimate(state, id, count) | :248 | :520 | 应用二 / 三次预估 |
| computeEstimateError(committed) | ComputeEstimateError(committed) | :276 | :571 | R12 预估误差（符号约定一致） |
| countReestimates(committed) | CountReestimates(committed) | :287 | :584 | R12 重估次数 |
| recordFor(state, date) | RecordFor(state, date) | :295 | :595 | 查记录行 |
| newRecord(date) | NewRecord(date) | :301 | :600 | 新记录行 |
| upsertRecord(state, record) | UpsertRecord(state, record) | :311 | :620 | 写回记录行 |
| finalizeDay(state) | FinalizeDay(state) | :322 | :643 | 关闭一天固化数据 |
| ensureCurrentDay(state) | EnsureCurrentDay(state) | :335 | :656 | 惰性日切 |
| refreshTodayRecord(state) | RefreshTodayRecord(state) | :355 | :678 | 今日记录实时刷新 |

**配套辅助类**（JS 侧内联、C# 侧独立成类）：JsMath.cs（JsRound = floor(x+0.5)，对齐 JS 非银行家舍入）、IClock.cs（可注入时钟，parity 用固定时钟）、StateJson.cs（键序对齐 + 宽容反序列化）、RuleError.cs（StatusCode=400，对齐 JS RuleError）。

**stats.js ↔ Stats.cs**

| JS | C# | 行号(JS/C#) |
|---|---|---|
| shiftDate(dateStr, delta) | ShiftDate(string,int) | :5 / :43 |
| avgDailyPomodoros(state, days) | AvgDailyPomodoros(state,int) | :16 / :58 |
| drumBufferRope(state) | DrumBufferRope(state) | :37 / :85 |
| totalPomodoros(state) | TotalPomodoros(state) | :60 / :116 |
| avgPomodorosPerActivity(state) | AvgPomodorosPerActivity(state) | :70 / :129 |
| avgLeadTimeDays(state) | AvgLeadTimeDays(state) | :78 / :137 |
| buildStats(state) | BuildStats(state) | :89 / :155 |

**timer.js ↔ TimerEngine.cs**

| JS | C# | 行号(JS/C#) |
|---|---|---|
| KINDS | KINDS | :5 / :36 |
| （隐式） | DefaultMinutes(state,kind) | — / :48 |
| startTimer(state,payload) | StartTimer(state,payload) | :15 / :58 |
| pauseTimer(state) | PauseTimer(state) | :50 / :117 |
| resumeTimer(state) | ResumeTimer(state) | :58 / :130 |
| stopTimer(state) | StopTimer(state) | :62 / :144 |
| remainingSeconds(state) | RemainingSeconds(state) | :77 / :163 |
| settleIfDue(state) | SettleIfDue(state) | :88 / :175 |
| settle(state) | Settle(state) | :96 / :185 |
| ackTimer(state) | AckTimer(state) | :129 / :228 |
| timerState(state) | TimerState(state) | :136 / :237 |

**store.js ↔ StateStore.cs**

| JS | C# | 行号(JS/C#) |
|---|---|---|
| load() | Load() | :13 / :44 |
| save(state) | Save(state) | :29 / :73 |
| clearCache() | ClearCache() | :37 / :83 |
| ensureDir(file) | EnsureDir(file) | :7 / :88 |

### 2.2 计时器状态机（server/domain/timer.js）

~~~mermaid
stateDiagram-v2
    [*] --> idle
    idle --> running: startTimer(kind,minutes,activityId)<br/>focus 必须有未完成的今日待办条目
    running --> paused: pauseTimer<br/>remainingSeconds = 按 endsAt 计算
    paused --> running: resumeTimer<br/>endsAt = now + remainingSeconds
    running --> idle: settleIfDue()（endsAt 到点，惰性结算）<br/>或 ackTimer()
    paused --> idle: stopTimer(reason=void) → R1 作废
    running --> idle: stopTimer(reason=void) → R1 作废<br/>voidedCount+1，计数不变
    running --> running: markInterruption()<br/>R9 中断只标记，计时继续
    running --> running: ackTimer() → ringing=false
    idle --> idle: startTimer 抛错「已有计时器在运行」
~~~

**状态不变量**

| 不变量 | 保障位置 |
|---|---|
| 同时最多一个 running 计时器 | timer.js:23（startTimer 抛 RuleError） |
| 作废的钟**不计入任何统计** | timer.js:62-77（stopTimer 只加 voidedCount） |
| focus 钟必须绑定一个未完成的今日待办条目 | timer.js:29-36 |
| 结算**只发生一次** | timer.settled 标记（timer.js:88-94）+ ringing 标记 |
| R4 分桶：只有标准长度计入 pomodorosCompleted | timer.js:96-124（minutes === std 才 +1） |
| 事务钟（transaction）只进分桶，不进日计数 | timer.js:121-123 |
| 结算时自动给对应活动画一个 X | timer.js:117-120（调 rules.drawX） |

**惰性结算**：settleIfDue() 由**任何读请求**触发（server/index.js:55、server/api/timer.js:26），保证「关掉浏览器 / 杀掉 App 再打开」不会漏计。

### 2.3 同步合并算法伪代码（字段级 LWW + 缺失时间戳迁移语义）

~~~text
mergeEntity(A, B):                       # A = 服务端/权威侧, B = 客户端侧
    if B is null:                        # 客户端根本没有这个实体
        return A (值/时间戳原样)         # 不记冲突
    if A is null:                        # 客户端新增实体
        ft = {每个字段: B.fieldUpdatedAt[f] ?? B.updatedAt}
        return {value: B.value, updatedAt: max(B.updatedAt, max(ft)), fieldUpdatedAt: ft}
                                          # 不记冲突

    if A.value is null and B.value is null:
        return A                         # 双方都删

    if A.value is null:                  # 服务端已删，客户端还有值
        if B.updatedAt > A.updatedAt:    # 客户端更晚 → 复活
            return 复活(B)
        else:
            return A + conflict{type:"delete", serverTs:A.updatedAt, clientTs:B.updatedAt}

    if B.value is null:                  # 客户端请求删除
        if B.updatedAt > A.updatedAt:    # 客户端更晚 → 删除生效
            return {value:null, updatedAt:B.updatedAt}
        else:
            return A + conflict{type:"delete", ...}

    # 双方都有值 → 逐字段裁决
    merged = {}; mergedTs = {}; conflicts = []
    for f in (keys(A.value) ∪ keys(B.value)):
        if f ∈ A and f ∉ B:
            merged[f] = A[f]; mergedTs[f] = A.ts[f]
        elif f ∉ A and f ∈ B:
            merged[f] = B[f]; mergedTs[f] = B.ts[f] ?? B.updatedAt     # 客户端新增字段
        elif B.ts[f] > A.ts[f]:
            merged[f] = B[f]; mergedTs[f] = B.ts[f]                    # 客户端更新
        else:                                                          # 相等 / 缺失 / 客户端更早
            merged[f] = A[f]; mergedTs[f] = A.ts[f]
            if A[f] != B[f]:
                conflicts += {type:"field", field:f, serverTs:A.ts[f], clientTs:B.ts[f]}
    return {value: merged, updatedAt: max(mergedTs.values), fieldUpdatedAt: mergedTs,
            conflicts: conflicts}
~~~

**差分捕获（写后盖章）伪代码**

~~~text
diffEnvelopes(before, after, now):      # before/after 是 path→envelope 视图
    for path in (keys(before) ∪ keys(after)):
        A = before[path]; B = after[path]
        if B is null:                   # 实体消失
            emit {path, value:null, updatedAt:now, fieldUpdatedAt:{}}
        elif A is null:                 # 实体新增
            ft = {每个字段: now}; emit {path, value:B.value, updatedAt:now, fieldUpdatedAt:ft}
        else:
            changed = {f | 值深度比较不同（含存在/不存在之差）}
            if changed 为空: continue   # 未变化的字段**绝不重新盖章**
            ft = B.fieldUpdatedAt ∪ {changed 字段: now}
            emit {path, value:B.value, updatedAt:max(ft), fieldUpdatedAt:ft}
~~~

> **关键约束**：未变化的字段不重新盖时间戳——否则会把客户端较新的时间戳覆盖成服务端时刻，导致「客户端刚改的字段被自己判为旧」。该行为由 server/__tests__/sync.test.js 的「差分捕获：没变化的字段不应重新盖章」用例守护。

**迁移语义（§14.5）**：服务端首次加载旧状态（无 sync 段 / 实体无 fieldUpdatedAt）时，ensureSync()（server/sync/log.js:31）为**每个参与 LWW 的实体补齐** fieldUpdatedAt（初值 = 迁移时刻）、updatedAt 同值、rev = 0。结果：**迁移前产生的客户端改动不覆盖服务端现有值**（时间戳更早 → 服务端优先）；迁移后产生的改动正常覆盖。

### 2.4 原子写与损坏恢复（server/store.js ↔ StateStore.cs）

~~~mermaid
sequenceDiagram
    participant W as 写操作方
    participant S as store.js / StateStore.cs
    participant F as state.json

    W->>S: save(state)
    S->>S: ensureDir(dirname)  # 递归建目录
    S->>F: 写 state.json.tmp（JSON.stringify(state, null, 2)）
    Note over S,F: 临时文件与目标文件同目录 → rename 是同卷原子操作
    S->>F: fs.renameSync(tmp → state.json)
    Note over S: 崩溃安全点：写 tmp 期间断电 → 目标文件仍是旧版
    S->>S: cache = state
~~~

**损坏恢复**

| 场景 | JS（server/store.js:13-27） | C#（StateStore.cs:44-72） |
|---|---|---|
| 文件不存在 | 返回 null → 调用方建初始状态 | 返回 null → 同 |
| 文件解析失败 | renameSync(file, file + '.corrupt-' + Date.now()) → 备份 → console.error → 以初始状态启动 | 备份为 state.json.corrupt-<epochMs> → 以初始状态启动 → 记录 LastCorruptBackupPath 并在界面提示（SPEC §13.3） |
| 备份失败 | catch 忽略，继续以初始状态启动 | — |
| 写入中途断电 | 目标文件保持旧版（tmp 未 rename） | 同（原子替换） |

**一致性保障**：server/__tests__/api.test.js 的「持久化：原子写（无 .tmp 残留），重启后数据仍在」用例断言目标文件存在、**.tmp 不残留**、清缓存重读后数据不变；Windows 端 StateStoreTests.cs 有对应 6 个用例。

### 2.5 符号渲染约定（§9.2 / §12.5 / §13.4 三端一致）

| 符号 | 判定（**唯一数据依据 = slots 数组**） | 画法 | Web（§9.2） | Android（§12.5） | Windows（§13.4） |
|---|---|---|---|---|---|
| □ | kind=box 且 filled=false | 空心方格 | public/js/symbols.js | ui/SlotsView.java | Controls/SlotView.cs |
| 方格内 X | kind=box 且 filled=true | 方格内红色 X（#E4572E） | 同 | 同 | 同 |
| ○ | kind=circle | 空心圆 | 同 | 同 | 同 |
| 圆内 X | kind=circle 且 filled=true | 圆内红 X | 同 | 同 | 同 |
| △ | kind=triangle | 空心三角 | 同 | 同 | 同 |
| 三角内 X | kind=triangle 且 filled=true | 三角内红 X | 同 | 同 | 同 |
| 撇号 | 该活动 internalMarks 非空 | 标题右侧撇号（每个标记一个字形） | 同 | 同 | 同 |
| 减号 | 该活动 externalMarks 非空 | 标题右侧减号（每个标记一个字形） | 同 | 同 | 同 |
| U | unplanned=true | 活动清单条目前缀 | 同 | 同 | 同 |
| 整行划掉 | completed=true | 划掉该行 | 同 | 同 | 同 |

**共同约束**：**严格按 slots 数组顺序渲染，客户端不重排、不另立标记规则**（§12.5 / §13.4 明文）。Windows 端几何直接复刻安卓端 SlotsView（形状 17dp、圆角 2dp、描边 1.8dp、X 内缩 0.32、墨色 #33322E）以保证三端视觉一致（§13.4 末段）。

**服务端语义支撑**：rules.buildSlots() 生成 box 序列；rules.drawX() 填充**下一个未填的 slot**；rules.applyReestimate() **追加** circle / triangle 到数组末尾；rules.countReestimates() 以「存在非 box 的 slot」计一次重估。

---

## 3. 接口文档

### 3.1 通用约定

| 项 | 约定 |
|---|---|
| 传输 | HTTP/1.1，Content-Type: application/json（请求与响应均是 JSON） |
| 鉴权 | PP_TOKEN 非空时，所有 /api/* 必须带 Authorization: Bearer <token>；缺失或错误 → **401** {ok:false, error:未授权}（server/index.js:206-220，常量时间比较）。静态资源（/、/styles.css、/js/*）**不鉴权** |
| 成功响应 | 200 + { ok:true, state:完整新状态, ...附加字段 }（写操作返回完整状态，前端整体重渲染） |
| 业务校验失败 | 400 + { ok:false, error:原因 }（RuleError.statusCode = 400） |
| 路径不存在 | 404 {ok:false, error:接口不存在}；路径存在但方法不匹配 → 405 {ok:false, error:方法不被允许} |
| 静态资源 | 200 + MIME；目录穿越 → 403；/favicon.ico → 204（避免控制台 404） |
| 配置 | PP_HOST（默认 localhost）、PP_PORT（默认 3017）、PP_TOKEN、PP_DATA_FILE |

### 3.2 端点全表（**共 26 个**，由 server/index.js:142-203 的 ROUTES 数组程序化统计）

#### A 组：SPEC §8 既有端点（22 个）

| # | 方法 | 路径 | 入参 | 出参（附加字段） | 错误码 |
|---|---|---|---|---|---|
| 1 | GET | /api/state | — | state | 401 |
| 2 | GET | /api/settings | — | settings | 401 |
| 3 | PUT | /api/settings | 设置对象（7 键） | settings | 400 / 401 |
| 4 | GET | /api/activities | — | activities（仅未完成） | 401 |
| 5 | POST | /api/activities | {title, estimate, deadline?, unplanned?} | activity, warnings[] | 400 / 401 |
| 6 | PATCH | /api/activities/:id | 局部字段 | activity, warnings[] | 400 / 401 |
| 7 | DELETE | /api/activities/:id | — | removed | 400 / 401 |
| 8 | POST | /api/today/commit | {activityIds:[]} | warnings[]（R10 超流量软提示） | 400 / 401 |
| 9 | POST | /api/today/pick | {activityId} | — | 400 / 401 |
| 10 | POST | /api/today/mark | {type, title, place, deadline?} | mark | 400 / 401 |
| 11 | POST | /api/today/slot | {activityId, reestimateCount?} | drawn 或 reestimated/kind/entry | 400 / 401 |
| 12 | POST | /api/today/finish | {activityId} | entry | 400 / 401 |
| 13 | POST | /api/today/undo-finish | {activityId} | entry | 400 / 401 |
| 14 | POST | /api/timer/start | {kind, minutes, activityId?} | timer | 400 / 401 |
| 15 | POST | /api/timer/pause | — | timer | 400 / 401 |
| 16 | POST | /api/timer/resume | — | timer | 400 / 401 |
| 17 | POST | /api/timer/stop | {reason:void} | timer | 400 / 401 |
| 18 | GET | /api/timer/state | — | timer | 401 |
| 19 | POST | /api/timer/ack | — | timer | 400 / 401 |
| 20 | GET | /api/records | — | records[]（倒序）, today（实时行） | 401 |
| 21 | POST | /api/review | {date, stage}，stage ∈ tracked/recorded/processed/visualized（缺省 recorded） | review（含 stats + notes） | 400 / 401 |
| 22 | GET | /api/stats | — | stats（三项统计 + drumBufferRope） | 401 |

#### B 组：SPEC 未登记、实现已有（**1 个**）

| # | 方法 | 路径 | 入参 | 出参 | 错误码 | 说明 |
|---|---|---|---|---|---|---|
| 23 | POST | /api/import | {state:完整状态} | imported:true | 400 / 401 | **覆盖式导入**（SPEC §13.3 桌面端口径；服务端同语义，见 server/api/settings.js 的 importState）。SPEC §8 表中**未登记**该端点，§14.15 仅以「实现实际 23 个」一句带过 |

#### C 组：SPEC §14.6 新增同步端点（**3 个**）

| # | 方法 | 路径 | 入参 | 出参 | 错误码 | 规范出处 |
|---|---|---|---|---|---|---|
| 24 | GET | /api/sync/state | — | {ok, rev, state} | 401 | §14.6（**新增**） |
| 25 | GET | /api/sync/changes | since（int，缺省 0）、limit（int，缺省 200，上限 500） | {ok, rev, changes[], hasMore, truncated} | 401 | §14.6（**新增**） |
| 26 | POST | /api/sync/push | {baseRev, changes[]} | {ok, rev, applied[], merged[], conflicts[], state} | 400 / 401 | §14.6（**新增**） |

> **计数自证**：server/index.js:142-203 的 ROUTES 数组共 **26** 条（本次用脚本统计 method + pattern 行数 = 26）。与 SPEC §14.15「§8 列 22 个 + /api/import 1 个 + 同步 3 个 = 26」一致。

---

## 4. 设计覆盖度自评（对照 SPEC §0~§14）

### 4.1 覆盖良好的部分

| SPEC 章节 | 设计支撑 | 证据 |
|---|---|---|
| §4 架构总览（规则在服务端） | 服务端领域层 + API 层完全落地 | server/domain/*、server/api/* |
| §6 数据模型 | 状态结构与 §6 一致；§6 未列的动态字段由 §13.3 追认 | rules.createInitialState()、Models.cs |
| §7 R1~R15 | 每条规则都有**唯一实现点**（服务端）+ 桌面端对应移植 + parity 用例 | §2.1 映射表、cases.json 62 例 |
| §8 REST 契约 | 22 个端点全部实现且语义一致 | §3.2 A 组 |
| §9 前端规格 | 四视图 + 符号渲染 + 倒数语义 + Web Audio 音效 | public/js/views/*、public/js/timer.js、public/js/sound.js |
| §11 配置化要求 | PP_HOST / PP_PORT 可配，未硬编码 127.0.0.1 | server/config.js:18-25 |
| §12 安卓端 | 职责边界、token 契约、零依赖、Java+XML、符号渲染全部落地 | android/ 全量 |
| §13 桌面端 | 职责边界、白名单、数据同构、原子写、损坏备份、便签 / 托盘形态全部落地 | windows/ 全量 |
| §14 同步 | 3 端点、rev、变更日志、LWW 全表、迁移语义、主动拉取、parity 扩展全部落地 | §1.5、server/sync/*、SyncMerger.cs |

### 4.2 **实现先行 / 设计缺失或偏离**（如实登记）

| 编号 | 条目 | 事实 | 出处 | 影响 | 建议 |
|---|---|---|---|---|---|
| **D-1** | **同步元数据落点与 SPEC §14.2 描述不同** | SPEC §14.2 写「实体 updatedAt / fieldUpdatedAt / rev **内联在实体对象上**」；实现改为**统一存 state.sync.meta[path]**，实体对象只保留业务字段 | server/sync/entities.js:8-13（注释明确说明理由：内联会破坏「settings 只有 7 个键」的回归守卫） | **中等**：§14.2 的状态样例无法直接用于验收；第三方按 §14.2 实现会与服务端不兼容 | SPEC 追加一条「§14.2 出入记录」，说明 sync.meta 为实际落点及理由 |
| **D-2** | sync.conflicts 上限 200 条未登记 | 实现有 CONFLICT_LIMIT = 200，SPEC §14.2 只说「只记录，不阻塞同步」 | server/sync/log.js:20 | 低 | SPEC §14.2 补一句上限 |
| **D-3** | sync.logMinRev 未登记 | 实现用它标记「被裁掉条目的最大 rev」，客户端据此判 truncated | server/sync/log.js:17,88-93 | 低 | 与 D-1 一并登记 |
| **D-4** | /api/import 未进 SPEC §8 表 | 实现有该端点（路由 23），SPEC §8 的 22 个端点表中没有；§14.15 仅写「实现实际 23 个」 | server/index.js:197、server/api/settings.js 的 importState | **中等**：契约缺口，第三方按 §8 实现会漏掉导入功能 | SPEC §8 追加一行（追加，不改既有行） |
| **D-5** | reestimateCount 未进 SPEC §8 表 | POST /api/today/slot 的 reestimateCount（二次预估数目，缺省 1）是实现扩展 | server/api/today.js:33-40 | 低 | 同 D-4 |
| **D-6** | R13「近 7 日」口径与字面差一天 | 实现窗口为 [今天-6, 今天-1] 共 **6 个自然日**，且**当日记录不参与平均**；只有「完全没有历史」才退回当日值。**本次已程序化实测确认**（实测脚本见阶段 5 §3.4） | server/domain/stats.js:16-31 | 低-中：两套实现一致（parity r13-drum-average 覆盖），属**口径定义**问题而非实现缺陷，但与 SPEC 字面「近 7 日」不符 | SPEC §7 R13 补一句口径定义；或把窗口改成 7 天 |
| **D-7** | §12.6「与 §8 的出入记录」不完整 | §12.6 只登记了 review.stage 与静态资源鉴权两处出入，未登记 reestimateCount、/api/import | docs/SPEC.md:456-464 | 低 | 补登记 |
| **D-8** | 变更捕获对 timer 与数组顺序的处理未在 §14.7 明文 | 实现把 timer 整体排除在 LWW 之外（§14.3 有「不参与 LWW」表述，但 §14.7 的差分规则本身未说） | server/sync/entities.js:19 | 低 | 视为 §14.3 已覆盖，可不改 |
| **D-9** | 同步配置的键名 / 文件位置未进数据字典 | pp_server / pp_token 存 sidecar sync.json；Android 端同键名存 SharedPreferences | windows/src/PomodoroPromise.Domain/SyncConfig.cs、android/.../ui/Prefs.java | 低 | 已在 §1.5 补充说明 |

### 4.3 设计自评结论

- **规则层设计**：覆盖充分。R1~R15 每条都有唯一实现点 + 明确验收口径 + parity / 单测双向钉死。
- **同步层设计**：**协议与算法设计完整**（裁决表、迁移语义、日志裁剪、冲突记录都有可执行定义），但**状态模型（§14.2）与实现不一致**（D-1~D-3），属「设计先行但被实现修正、修正未回写规范」。
- **接口层设计**：§8 覆盖 22 个，另有 2 个实现已有但未登记（D-4、D-5）。
- **未覆盖领域**：无。阶段 3 未发现「完全没有设计、纯靠代码猜」的功能。

---

## 5. 阶段 3 准出自评

| 准出条件（用户给定） | 判定 | 依据 |
|---|---|---|
| 设计覆盖了已确认的需求与非功能要求 | **有条件通过** | §4.1 覆盖良好；§4.2 存在 9 条实现先行 / 设计偏离，其中 D-1 / D-4 为**契约级缺口**（影响第三方按规范实现） |
| 测试团队能据此设计出测试用例，而不用等代码写完才「凭感觉」测 | **通过** | 本文档已给出：26 端点全表 + 错误码、R1~R15 的实现点与不变量、计时状态机图、LWW 裁决表与伪代码、原子写 / 损坏恢复流程、符号判定表、数据字典；阶段 5 的测试用例即据此逐条派生 |

**结论：阶段 3 有条件通过。** 条件：D-1（同步元数据落点）、D-4（/api/import 契约）需在 SPEC 中以**追加**方式补记（SPEC 为用户所有，追加不得改动既有行），补记后即可转为「通过」。

---

## 6. 待验证事项（本文档未取得证据的部分）

| 编号 | 事项 | 待验证方式 | 责任方 |
|---|---|---|---|
| V-1 | Windows 端 parity 全套（62 例）在**当前工作区代码**上重新跑通 | powershell -NoProfile -ExecutionPolicy Bypass -File windows/tools/parity/parity.ps1（需 dotnet 环境；**本次未跑**） | 父会话 |
| V-2 | dotnet test 全绿（Domain 25 + App 5 例） | dotnet test windows/PomodoroPromise.sln | 父会话 |
| V-3 | 安卓单测（26 例）全绿 | gradlew --offline :app:testDebugUnitTest | 父会话 |
| V-4 | 双端同步 §14.16 三条验收（手机写→电脑看到 / 电脑写→手机看到 / 同字段冲突）时间戳级证据 | android/tools/verify/android-sync-verify.ps1、windows/tools/verify/sync-verify.ps1 | 父会话 |
| V-5 | Windows UI 自动化（ui-verify.ps1）在最新 UI 改动后仍全绿 | 同脚本 | 父会话 |

---

## 7. 参考与引用

- 规范：docs/SPEC.md §0~§15（只读）
- 计划：docs/PLAN/PLAN-1.md ~ PLAN-5.md
- 交付记录：docs/RELEASE-NOTES.md
- 统计命令与原始输出：见 04-coding-and-self-test-report.md §2、05-test-and-acceptance-report.md §3
