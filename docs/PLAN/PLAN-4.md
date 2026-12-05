# [LOCKED] PLAN-4 — 同步机制（安卓 ↔ Windows，Node 服务端为中枢）+ 安卓端打磨（后台响铃 / 正式包）

> 状态：LOCKED（父会话 ALIGN 裁决后批准锁定，2026-12-06）
> 上游规范：`docs/SPEC.md` §14（用户拥有；本计划只**追加** §14，§0~§13 一字不动）
> 不可推翻的裁决：**同步两端 = 安卓端 ↔ Windows 端，中枢 = Node 服务端**；**冲突策略 = 字段级 LWW，以服务端时间戳为准**；**打磨 1~3 项本批做**（深色主题等留下一批）。

---

## 0. 需求复述

本批三件事：

1. **WS-1 同步机制**：Node 服务端升级为同步中枢（权威状态 + 全局 rev + 变更日志 + 冲突记录），新增 3 个 `/api/sync/*` 端点；安卓端加「本地缓存 + 待推送队列 + 离线可用」；Windows 端加「可选同步客户端」。两端的合并规则**必须逐字节一致**，纳入既有 parity 双实现比对。
2. **WS-2 安卓后台可靠响铃**：前台服务常驻通知 + 通知栏显示剩余时间 + 以服务端 `endsAt` 为唯一时间基准到点响铃 + ack 与休息衔接不重复。
3. **WS-3 可安装的正式包**：keystore 签名、`release` signingConfig、版本 1.1.0/2、「关于」页、已签名 APK 产出与安装验证。

硬约束：零新增第三方运行时依赖；不改 `public/`；不改 `server/domain/` 既有规则语义；不改 `windows/` 既有 UI 结构与规则实现；构建离线；只 commit 不 push；不打包 zip。

---

## 1. 文件清单

### 1.1 新建 —— 服务端同步模块

| # | 路径 | 核心改动点 |
|---|---|---|
| S1 | `server/sync/entities.js` | 实体视图抽取：`extractEntities(state)` → `{ path: envelope }`；envelope = `{ value, updatedAt, fieldUpdatedAt }`；path 形如 `activityList/a_x`、`settings/pomodoroMinutes`、`today/committed/a_x`；`value` 只含业务字段 |
| S2 | `server/sync/merge.js` | 字段级 LWW：`mergeEntity(a, b)`（a=服务端侧，b=客户端侧）→ `{ value, updatedAt, fieldUpdatedAt, conflicts }`；含删除裁决、缺失时间戳、相等时间戳、客户端新增各分支 |
| S3 | `server/sync/stamp.js` | 差分捕获：`stampDiff(before, after, now)` → `{ changes, stamped }`；逐 path 逐字段比较，变化字段盖服务端时钟；实体新增 / 实体消失（`value: null`） |
| S4 | `server/sync/log.js` | `ensureSync(state, now)` 迁移补齐；`appendChanges(state, changes)` 分配 rev、裁剪 `sync.log` 至 500 条、累加 `sync.conflicts` |
| S5 | `server/api/sync.js` | 3 个端点处理：`state` / `changes` / `push`；push 内做规则校验（活动预估等）并做字段级 LWW |
| S6 | `server/__tests__/sync.test.js` | 新增单测：端点契约、变更日志裁剪、LWW 全分支、冲突记录、迁移语义 |

### 1.2 修改 —— 服务端

| # | 路径 | 核心改动点 |
|---|---|---|
| S7 | `server/index.js` | 挂 3 个 `/api/sync/*` 路由；`readState()` 调 `ensureSync`（迁移）；`withState()` 前后加 `stampDiff` 变更捕获（**既有端点业务语义不变**） |

### 1.3 新建 —— Windows 端

| # | 路径 | 核心改动点 |
|---|---|---|
| W1 | `windows/src/PomodoroPromise.Domain/SyncMerger.cs` | **与 `server/sync/*` 逐字节一致**的抽取 / 合并 / 差分（纯函数，供 parity 比对） |
| W2 | `windows/src/PomodoroPromise.Domain/SyncConfig.cs` | sidecar `sync.json`：`pp_server` / `pp_token` / `lastRev` / `autoSync` / 各 path 的 `fieldUpdatedAt` |
| W3 | `windows/src/PomodoroPromise.Domain/SyncClient.cs` | `System.Net.Http` 客户端：`GetState` / `GetChanges` / `Push`（**零新依赖**） |
| W4 | `windows/src/PomodoroPromise.App/Core/SyncCoordinator.cs` | 编排：push / pull / 冲突汇总 / 退避；**主动拉取**（定时 10 秒 + 窗口获得焦点，走增量端点 `since=lastRev`）；未配置服务器时**完全不影响**现有行为 |

### 1.4 修改 —— Windows 端

| # | 路径 | 核心改动点 |
|---|---|---|
| W5 | `windows/src/PomodoroPromise.App/Core/AppController.cs` | 写操作后记录 `fieldUpdatedAt`（本地待推送）；不改变既有 UI 结构与规则实现 |
| W6 | `windows/src/PomodoroPromise.App/Views/SettingsView.xaml` | 设置页**追加**一张「同步」卡片（地址 / 令牌 / 立即同步 / 「自动同步（定时 + 启动 + 获得焦点）」开关 / **可配置间隔，默认 10 秒** / 冲突提示区） |
| W7 | `windows/src/PomodoroPromise.App/Views/SettingsView.xaml.cs` | 读写同步配置、触发立即同步、展示冲突提示 |
| W8 | `windows/src/PomodoroPromise.Parity/Program.cs` | 新增 `sync.*` op 分发 |
| W9 | `windows/tools/parity/parity.js` | 新增 `sync.*` op 分发；比较状态时剥离 `state.sync` 段 |
| W10 | `windows/tools/parity/cases.json` | 新增 sync 用例（≥ 12 条），既有 46 条不动 |

### 1.5 新建 —— 安卓端

| # | 路径 | 核心改动点 |
|---|---|---|
| A1 | `android/app/src/main/java/com/xy/promisepromise/sync/SyncStore.java` | `SharedPreferences` 缓存完整 state JSON + 待推送队列 + rev / 上次同步时间 |
| A2 | `android/app/src/main/java/com/xy/promisepromise/sync/SyncClient.java` | 同步 API 调用 + 指数退避；**不做任何规则裁决** |
| A3 | `android/app/src/main/java/com/xy/promisepromise/service/PomodoroService.java` | 前台服务：常驻通知（按秒更新剩余时间）+ 以服务端 `endsAt` 为基准到点响铃 |
| A4 | `android/app/src/main/java/com/xy/promisepromise/service/Notifications.java` | 通知构建（常驻 + 到点）+ `RingtoneManager` 默认提示音（**不引入外部音频文件**） |
| A5 | `android/app/src/main/java/com/xy/promisepromise/ui/AboutFragment.java` | 「关于」页：版本、构建时间、许可证、规则来源 |
| A6 | `android/app/src/main/res/layout/fragment_about.xml` | 「关于」页布局 |
| A7 | `android/tools/verify/background-ring.ps1` | 零依赖实测脚本：adb + `uiautomator dump` + `input tap`，验证通知/倒计时/响铃 |

### 1.6 修改 —— 安卓端

| # | 路径 | 核心改动点 |
|---|---|---|
| A8 | `android/app/src/main/AndroidManifest.xml` | 权限（`FOREGROUND_SERVICE` / `FOREGROUND_SERVICE_SPECIAL_USE` / `POST_NOTIFICATIONS`）+ `PomodoroService` 声明（`specialUse` + 子类型） |
| A9 | `android/app/build.gradle` | `versionName 1.1.0` / `versionCode 2`；`release` 加 `signingConfig`（凭证读 `local.properties`）；`buildConfigField` 构建时间 |
| A10 | `android/app/src/main/java/com/xy/promisepromise/ui/AppController.java` | 离线检测、待推送队列、ack 与前台服务**协同且不重复 ack**、恢复在线重试、**主动拉取调度**（前台可见 8 秒一次 + `onResume` 必拉，走增量端点 `since=lastRev`） |
| A11 | `android/app/src/main/java/com/xy/promisepromise/ui/Prefs.java` | 缓存 / 队列 / rev / 上次同步时间 的键 |
| A12 | `android/app/src/main/java/com/xy/promisepromise/ui/TodayFragment.java` | 顶栏同步状态条（已同步 rev=N ｜ 待推送 M 条 ｜ 上次同步时间）+ 离线状态条；**拉到变更后无闪烁合并**（不整页重建，保留滚动位置 / 输入焦点） |
| A13 | `android/app/src/main/java/com/xy/promisepromise/ui/SettingsFragment.java` | 同步设置、后台响铃开关、「关于」入口 |
| A14 | `android/app/src/main/res/layout/fragment_today.xml` | 同步状态条 + 离线条布局 |
| A15 | `android/app/src/main/res/layout/fragment_settings.xml` | 同步设置 + 后台响铃开关 + 关于按钮 |
| A16 | `android/app/src/main/res/values/strings.xml` | 新增字符串（同步状态、离线、关于、通知渠道等） |
| A17 | `android/app/src/main/java/com/xy/promisepromise/MainActivity.java` | 「关于」页跳转（返回栈） |

### 1.7 修改 —— 根目录 / 文档

| # | 路径 | 核心改动点 |
|---|---|---|
| D1 | `docs/SPEC.md` | **仅在末尾追加 §14**（已完成：233 行新增 / 0 行删除） |
| D2 | `docs/PLAN/PLAN-4.md` | 本文件 |
| D3 | `docs/RELEASE-NOTES.md` | 交付说明：keystore 别名/密码、重新生成方法、APK 路径与 SHA256、安装步骤 |
| D4 | `.gitignore` | 新增 `android/keystore/` |

### 1.8 不入库 / 产物

| 路径 | 说明 |
|---|---|
| `android/keystore/pp-release.jks` | 签名密钥库（**不入库**，`.gitignore` 已加） |
| `android/local.properties` | 签名凭证（**已在 .gitignore**） |
| `D:\summer\maxmin\tmp\*.apk` | 已签名 release APK 归档 |
| `D:\summer\maxmin\images\*.png` | 实测截图 |
| `D:\summer\maxmin\documents\*.md` | 交付文档 |

---

## 2. 执行顺序与 blocking edges

```
S0  分支 feature/sync-and-polish（从 feature/windows-client）
    ↓
S1  server/sync/{entities,merge,stamp,log}.js   （纯函数，先写）
    ↓  (S1 阻塞 S2/S3/S4)
S2  server/api/sync.js  +  server/index.js 路由/变更捕获
    ↓
S3  server/__tests__/sync.test.js  →  服务端单测全绿（≥ 55）
    ↓  (S3 阻塞 W1)
W1  windows/.../SyncMerger.cs   （与 S1 逐字节对齐）
    ↓
W8/W9/W10  parity 新增 sync.* op + 用例  →  parity 全绿（46 + 新增）
    ↓
W2/W3/W4/W5/W6/W7  Windows 同步客户端 + 设置项
    ↓
A1/A2/A10/A11/A12/A13/A14/A15/A16  安卓离线队列 + 同步状态 UI
    ↓
A3/A4/A8  安卓前台服务 + 通知 + 权限
    ↓
A5/A6/A17 + A9  「关于」页 + 版本提升 + 签名配置
    ↓
A7  实测脚本 → 模拟器验证（后台响铃 / 双端互通）
    ↓
D3/D4  交付说明 + .gitignore
    ↓
S4  产出已签名 APK → 归档 → SHA256 → adb install 验证
    ↓
REVIEW  审查清单 → 报父会话 → commit（不 push）
```

blocking edges 要点：`S1 → S2`（合并逻辑先于端点）；`S1 → W1`（两套实现必须同源对齐）；`S3 → W1`（服务端语义先钉死再移植）；`A3/A4 → A10`（服务先于控制器协同）；`A9 → S4`（签名配置先于出包）。

## 3. 影响范围

- **不触碰**：`public/`（Web 端一行不改）；`server/domain/rules.js` / `stats.js` / `timer.js`（规则语义零改动）；`windows/` 既有四页面板与规则实现（只**追加**同步设置项与旁路模块）；`server/api/` 既有 5 个模块的业务逻辑。
- **会改变响应体形状**：服务端 `/api/state` 等既有端点返回的 state 里，实体上会**多出** `updatedAt` / `fieldUpdatedAt` / `rev` 三个元字段，顶层多出 `sync` 段。Web 端按已知字段渲染，多余键不影响；安卓端按已知字段解析，同理。**既有字段名与语义一律不动**。
- **parity 风险**：C# 侧 `AppState` **不新增** sync 字段（同步账本放 sidecar `sync.json`），因此 C# 序列化出的 state 键集合与 JS 保持一致；parity 比较时额外剥离 `state.sync` 段（比照既有 `state.today.notes` 的处理）。

---

## 4. 风险点与回滚方式

| 风险 | 影响 | 缓解 | 回滚 |
|---|---|---|---|
| 两套合并实现漂移 | 同步结果不一致 | parity 逐字节比对（新增 sync 用例 + 既有 46 条必须全绿） | 回退 W1，Windows 同步功能整体关闭 |
| 实体元字段污染业务状态 | Web 端 / 安卓端解析异常 | 元字段只在 LWW 实体上追加，字段名不与业务字段冲突；`settings` 单键包装不改动 `state.settings` 形状 | 关闭变更捕获（`server/index.js` 一处开关） |
| 安卓离线写越界（本地重实现规则） | 违反 §12.1 | 离线可写范围白名单化（§14.8），其余操作离线禁用 | 关闭离线写入，只保留只读缓存 |
| 前台服务耗电 / 被系统杀 | 响铃失效 | 服务只在前台服务存活时运行；被杀后重启从服务端恢复 | 关闭「后台响铃」开关 |
| 签名凭证泄漏 | 密钥外泄 | keystore 与 `local.properties` 均不入库；凭证只写交付说明 | 重新生成 keystore 并提升版本 |
| 构建需联网 | 违反离线约束 | `GRADLE_USER_HOME` 固定 + `gradlew --offline`；不新增依赖 | — |

---

## 5. Definition of Done（本 PLAN 的可观察验收）

1. `node --test server/__tests__/` **全绿**，服务端单测总数 **≥ 55**。
2. `windows/tools/parity/parity.ps1` **全绿**：既有 46 条 + 新增 sync 用例全部逐字节一致。
3. 三个同步端点按 §14.6 契约返回；`/api/sync/push` 的字段级 LWW 行为与 §14.4 全表一致；`/api/sync/changes` 的 `hasMore` / `truncated` 行为正确。
4. `git diff <本批起点> --numstat docs/SPEC.md` → **新增 = 追加行数，删除 = 0**。
5. 安卓：断网可改设置与活动标题 → 顶栏显示「离线 / 待推送 M 条」→ 恢复网络自动 push → 本地被服务端返回的 state 覆盖。
5b. **主动拉取真实在跑**：安卓端 `onResume` + 前台 8 秒轮询、Windows 端 10 秒定时 + 获得焦点，均命中 `GET /api/sync/changes?since=<lastRev>`；日志/抓包可见 `since` 递增，**不是**每次全量拉取。
6. 安卓：启动短钟 → 切后台 / 锁屏 → 通知出现且倒计时走字 → 到点响铃 → `POST /api/timer/ack` **只发生一次** 且自动衔接休息。
7. Windows：设置页填入服务端地址与令牌 → 「立即同步」→ 本地改动推到服务端；服务端较新时提示「部分本地改动被服务端较新版本覆盖」。
8. **双向同步实测（§14.16，三条都要，均不重启对应 App）**：
   - **手机写 → 电脑端看到**：手机新建活动 / 勾选承诺 / 记中断 → 电脑端**不重启、不做任何写操作** → ≤10 秒自动拉取后出现同样数据（给 rev 变化 + 截图）。
   - **电脑写 → 手机端看到**：电脑新建活动 / 改设置 → 手机端**不重启、不做任何写操作** → ≤10 秒轮询后出现同样数据（给 rev 变化 + 截图）。
   - **同字段冲突**：两端改同一字段 → 按 LWW 裁决（服务端时间戳为准）→ **被覆盖的一端**出现冲突提示（安卓端提示条 / Windows 端界面提示）。
   - 证据必须**时间戳级**（轮询前后 rev + 界面新条目），不接受口头结论。
9. 已签名 release APK 产出：`aapt dump badging` 图标正确；`adb install` 成功；启动正常；SHA256 已给出。
10. 交付说明 `docs/RELEASE-NOTES.md` 含 keystore 凭证与自行重新生成的方法。
11. Git：新分支 `feature/sync-and-polish`；**只 commit 不 push**；提交前改动清单已报父会话。
