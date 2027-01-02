# 交付说明 —— 同步机制与移动端打磨阶段（Run A）与 Run B 增量（发布版 v1.1.0）

> 对应计划：`docs/PLAN/PLAN-4.md`（[LOCKED]）起；Run B 增量与 Windows 端形态升级见本文 §6 / §7
> 规范：`docs/SPEC.md` §14（同步）、§15（UI）、§16 / §17（契约追加）
> 日期：2026-12-06（Run A 首版记录）｜2026-12-11（Run B 增量、GitHub Release `v1.1.0` 发布、CI 全绿）
> 本文结构：§1~§5 = Run A 阶段的签名包与同步能力；§6 = Run B 增量；§7 = Windows 端形态升级与发布；§8 = GitHub Actions CI 修复与全绿

---

## 1. 已签名安装包

| 项 | 值 |
|---|---|
| 文件名 | `PomodoroPromise-1.1.0-release.apk` |
| 归档路径 | `D:\summer\maxmin\tmp\PomodoroPromise-1.1.0-release.apk`（**不打包 zip**） |
| 构建产物 | `android/app/build/outputs/apk/release/app-release.apk` |
| 大小 | 10,115,711 字节（约 9.6 MB） |
| SHA256 | `05F2C07584F7C8568239EDB486A503477BB11D2C1F49B03B12F45A6A80459195` |
| package | `com.xy.promisepromise` |
| versionName / versionCode | `1.1.0` / `2` |
| minSdk / targetSdk / compileSdk | 30 / 37 / 37 |
| 签名 | v1 + v2 + v3（`apksigner verify` 通过） |
| 证书 SHA-256 | `e8f551ca7b98e3a7922c0399937629b4788d8d5cf8ae8246623b577d5da25826` |

安装与验证：

```powershell
& 'D:\Users\summer\Downloads\Android\Sdk\platform-tools\adb.exe' install -r 'D:\summer\maxmin\tmp\PomodoroPromise-1.1.0-release.apk'
& 'D:\Users\summer\Downloads\Android\Sdk\platform-tools\adb.exe' shell am start -n com.xy.promisepromise/.MainActivity
```

---

## 2. 签名密钥库（课程项目固定口令）

| 项 | 值 |
|---|---|
| 路径 | `android/keystore/pp-release.jks`（**不入库**，`.gitignore` 已加 `android/keystore/`） |
| 别名 | `pp-release` |
| 库口令 / 密钥口令 | `pompromise2026` / `pompromise2026`（**课程项目固定口令，仅教学用**） |
| 算法 | RSA 2048，SHA384withRSA，有效期 10,000 天 |
| 主体 | `CN=Pomodoro Promise, OU=Mobile Development Course Project, O=Pomodoro Promise, L=Beijing, ST=Beijing, C=CN` |

> ⚠️ **仅教学用**：上表口令是**课程项目公开的固定口令**，任何人拿到本文档都能用它给本仓库签名。**对外发布必须改用 CI Secret**（keystore 存 base64、口令存 Actions Secrets）并**更换口令**。
> 最小改动提示：**只改口令、不换密钥对**（`keytool -storepasswd` / `-keypasswd`）时**证书不变**，已发布的 APK 仍可**覆盖安装**，**无需重签重发**；只有 `genkeypair` 换 keystore 才会换证书（此时须先卸载旧包或提升 versionCode）。

凭证同时写在 `android/local.properties`（该文件已在 `.gitignore` 内）：

```properties
# 以下 PP_* 为课程项目固定凭证，仅教学用；对外发布须更换口令并改用 CI Secret
PP_STORE_FILE=D:/summer/Pomodoro Promise/android/keystore/pp-release.jks
PP_STORE_PASSWORD=pompromise2026
PP_KEY_ALIAS=pp-release
PP_KEY_PASSWORD=pompromise2026
```

> 上面的 `#` 注释行是本说明**追加的「仅教学用」标注**，口令字面值未做任何改动（构建依赖它）；实际 `local.properties` 可省略该注释行。

### 自行重新生成

```powershell
& 'D:\Users\summer\Downloads\Android\AndroidStudio\jbr\bin\keytool.exe' -genkeypair -v -keystore 'android\keystore\pp-release.jks' -alias 'pp-release' -keyalg RSA -keysize 2048 -validity 10000 -storepass '<新口令>' -keypass '<新口令>' -dname 'CN=Pomodoro Promise, OU=Mobile Development Course Project, O=Pomodoro Promise, L=Beijing, ST=Beijing, C=CN'
# 然后同步修改 android/local.properties 里的四个 PP_* 键，再重新 assembleRelease
```

> 注意：**换了密钥库就不能覆盖安装旧包**（签名不一致），需先卸载旧包
> （`adb uninstall com.xy.promisepromise`）或提升 versionCode。

---

## 3. 本批新增能力速览

### 3.1 同步（SPEC §14）

| 端 | 能力 |
|---|---|
| 服务端 | `GET /api/sync/state`、`GET /api/sync/changes?since=`、`POST /api/sync/push`；全局 rev + 变更日志（最近 500 条）+ 冲突记录；**既有写操作也会记录变更** |
| 安卓端 | 本地缓存（SharedPreferences，存完整 state JSON）+ 待推送队列 + 离线标记 + 指数退避重试；**前台可见时 8 秒增量拉取 + onResume 必拉**；今日页顶栏显示「已同步 rev=N ｜ 待推送 M 条 ｜ 上次同步时间」 |
| Windows 端 | 设置页「同步」卡片（地址 / 令牌 / 立即同步 / 自动同步开关 / 间隔默认 10 秒）；**定时 + 启动 + 获得焦点**三处主动拉取；冲突提示「部分本地改动被服务端较新版本覆盖」；未配置地址时**完全离线**，行为与原来一致 |

冲突裁决：**字段级 last-write-wins，以服务端时间戳为准**。服务端与桌面端各有一套实现，
用 `windows/tools/parity/` 的双实现逐字节比对工具钉死（**64 个用例全绿**：既有 62 + 新增 2 条 R2 计时守卫）。

### 3.2 后台可靠响铃（SPEC §14.12）

- 前台服务 `com.xy.promisepromise.service.PomodoroService`（`foregroundServiceType="specialUse"`，
  子类型已在 manifest 声明「番茄钟计时提醒」）。
- 常驻通知按秒显示**剩余时间**（时间基准是服务端 `endsAt`，服务不自建计时）。
- 到点发高优先级通知 + 播**系统默认通知音**（不引入外部音频文件）。
- 响铃与 `POST /api/timer/ack` 由 `AppController.notifyRung(settledAt, kind)` 统一去重，
  **ack 只发生一次**，随后自动衔接短/长休息。
- 应用被杀后重启会从服务端恢复计时状态并重新拉起前台服务。

### 3.3 「关于」页

设置页 →「关于本应用」：版本、versionCode、构建时间、包名、规则来源（《番茄工作法图解》/ Staffan Nöteberg）、
同步机制说明、许可证。

---

## 4. 复现验证命令

```powershell
# 服务端单测（74 个）
node --test 'server/__tests__/*.test.js'

# 双实现逐字节比对（64 个用例）
powershell -NoProfile -ExecutionPolicy Bypass -File windows\tools\parity\parity.ps1

# 安卓单测（34 个）
cd android; $env:GRADLE_USER_HOME='D:\Users\summer\Downloads\Android\.gradle'
.\gradlew.bat --offline :app:testDebugUnitTest

# 安卓正式包（离线构建）
.\gradlew.bat --offline :app:assembleRelease
```

---

## 5. 已知限制（诚实记录）

1. **离线可写范围被收窄**：安卓端**不得**在本地重实现 R1~R15（§12.1），因此离线时只允许提交
   「不含规则判定」的字段级改动（设置项标量、活动标题 / 预估、今日待办标题）；
   承诺 / 画 X / 中断标记 / 完成 / 计时 / 回顾等操作离线时**不可用**。
2. **时钟依赖**：LWW 用写入方的本地时钟，两端设备时钟偏差会直接影响裁决结果（本批未做时钟校准）。
3. **变更日志窗口 500 条**：客户端离线超过窗口后 `/api/sync/changes` 返回 `truncated`，客户端自动退回全量拉取。
4. **同分钟内的多次写入**：客户端连续改同一字段时，以最后一次为准（队列按 path 去重）。
5. 安卓端**未**接入 instrumented UI 测试（按任务书要求走零依赖 adb + uiautomator 脚本方案）。

---

## 6. Run B 增量（2026-12-11）：UI 美化 + 生命周期审查整改

### 6.1 三端 UI 界面美化（SPEC §15）

- **深色主题**：安卓 `values-night/` + DayNight、Windows `Colors.Dark.xaml` + `ThemeManager`；Web 端按 §14.14 不做深色。
- **空状态图形化**：安卓 `EmptyStateView`（自绘图标 + 说明 + 主行动按钮）、Windows 同构空状态。
- **过渡动效**：安卓 `Motion.java` + `res/anim/`，进场动效按条目 id 去重，不重复播放。
- **无障碍**：自绘控件（计时环 / 预估格）补 `contentDescription`；对比度脚本实测 18 项全通过（0 项不达标、0 项 token 不一致）。
- **三端 token 统一**：以 Web `styles.css` 为基准统一 13 个色标，浅深两套三端逐项一致。

### 6.2 生命周期前五步顾问审查的 P0 整改（见 `docs/LIFECYCLE/06`）

| 缺陷 | 整改 |
|---|---|
| R2「单活动专注」未落地 | 服务端 `pickActivity` + C# `PickActivity` 计时守卫（错误文案逐字节一致）+ 三端 UI 禁用 + 2 条 parity 用例 + 5 条服务端单测 |
| 离线改标题不级联 | `server/sync/entities.js` 补 `today/committed[].title` 级联 + 2 条服务端单测 |
| 安卓冲突提示仅 Toast | 改为常驻提示条（`NoticeHolder`，纯 Java 可 JVM 单测，8 例）；冲突提示不被后续同步周期清除 |
| `windows/README.md` 陈述不存在的键名缺陷 | 已订正，并补「与服务端同步」小节 |
| 契约缺口（§14.2 / §8） | SPEC **追加** §16（元数据落点、常量登记、`/api/import` 与 `reestimateCount`、R13 窗口口径）——`git diff --numstat docs/SPEC.md` = **226 增 / 0 删** |

### 6.3 本轮复验实测

| 验证项 | 结果 |
|---|---|
| 服务端单测 | **74 / 74** |
| 双实现 parity（逐字节） | **64 / 64，FAILED 0** |
| Windows xunit | **41 / 41**（Domain 25 + App 16） |
| 安卓 JVM 单测 | **34 / 34** |
| 安卓 UI 自动化 | **7 PASS / 0 FAIL** |
| 对比度实测 | 18 项全通过，未达标 0 项 |

### 6.4 本轮产物

| 产物 | 大小 | SHA256 |
|---|---|---|
| `PomodoroPromise-1.1.0-release.apk`（GitHub Release 附件） | 10,115,711 B | `05F2C07584F7C8568239EDB486A503477BB11D2C1F49B03B12F45A6A80459195` |
| `PomodoroPromise-1.1.0.exe`（GitHub Release 附件） | 75,926,963 B | `F44BAAB45499865B0FC04D1FE491510672D3C784E13119B7F759FE8B581E79A7` |

> APK 签名（v1+v2+v3）与证书不变（证书 SHA-256 `e8f551ca…5826`），可**覆盖安装**上一版包。

---

## 7. Windows 端形态升级与 GitHub 发布（2026-12-11）

### 7.1 Windows 客户端重新设计（参考 PaperTodo v3.31，clean-room 实现）

- 悬浮便签胶囊由 **60×156 竖条** 升级为 **210×46 DIP 横向药丸**（半粒外形：贴边侧直角、另一侧全圆），拖到边缘 24 DIP 内四向吸附；
- 新增**可交互悬停预览卡**（独立无边框浮窗）：计时环 + 今日待办可直接勾选 + 画 X + 开始/暂停/继续/放弃，全部走既有领域服务，UI 层零规则重算；
- **多显示器正确性**：`MonitorFromPoint` / `GetMonitorInfo` / `GetDpiForMonitor`，贴边落点、预览卡夹取、胶囊尺寸按指针所在显示器；
- 纸感统一：主窗口与今日分区 16 圆角 + 统一阴影 token，新增 `ShadowColor` / `CapsuleColor` / `CapsuleLineColor`，浅深两套键名完全一致；
- 无缝隙交接：单击胶囊展开便签并打开/聚焦主窗口「今日」视图。
- 契约登记：SPEC **追加 §17**（增 98 行 / 删 0 行），§17.6 记录与 §13.5「44px 竖条胶囊」的**有意偏离**。

### 7.2 顺带修复的既有缺陷

1. 折叠动画把 `Opacity` 动画到 0 且 `FillBehavior=HoldEnd` 钉死 → 分层窗口整窗 alpha=0，**旧胶囊既不可见也不可命中**；
2. 拖拽把物理像素位移直接加到 DIP 坐标（150% DPI 下窗口飞离指针）；
3. 圆角切角处命中死区（自动化脚本抓取点正好落在透明区）；
4. 预览卡首次打开渲染为空（`Render()` 的 `IsLoaded` 守卫早于 `Show()`）。

### 7.3 本轮复验

| 验证项 | 结果 |
|---|---|
| Windows xunit | **41 / 41**（Domain 25 + App 16，新增 11 条胶囊几何单测） |
| Windows UI 自动化 | `VERIFY_RESULT ALL_PASS` |
| 双实现 parity | 64 / 64，FAILED 0 |
| 对比度实测 | 18 项全通过，未达标 0 项 |

### 7.4 GitHub 发布

- 仓库：`summer123sun/pomodoro-promise`（公开），Release `v1.1.0` 附安卓 APK 与 Windows 自包含单文件 exe；
- `main` 已快进到 `feature/windows-redesign`（`6ed8147`），组员 clone 后默认即最新完整版本。

---

## 8. GitHub Actions CI 修复与全绿（2026-12-11）

### 8.1 三轮排障实录

| 轮次 | run | 结论 | 卡点 |
|---|---|---|---|
| 第 1 轮 | `48771030820`（main / `6ed8147`） | 3 / 5 | 服务端单测把 glob 加了引号（Node 20 不展开 glob，报 `Could not find ... *.test.js`）；`setup-android@v3` 默认安装已被 Google 下线的 `tools` 包 |
| 第 2 轮 | `48771603545`（main / `c039d95`） | 4 / 5 | `android/gradlew` 在 git 索引里是 `100644`（Windows 端 `core.fileMode=false` 丢了可执行位）→ runner 上 `./gradlew` 报 `Permission denied`（exit 126） |
| 第 3 轮 | `48772786008`（main / `7fb2f17`） | **5 / 5 全绿** | — |

### 8.2 修复项

1. **可执行位**：`android/gradlew` 索引模式 `100644 → 100755`，workflow 再兜底 `chmod +x`；另加 `.gitattributes` 把 `android/gradlew` 钉为 LF（CRLF 会让 Linux runner 无法执行脚本）。
2. **守护进程 JDK**：Gradle 守护进程要求 JDK 25（`gradle/gradle-daemon-jvm.properties: toolchainVersion=25`），而 runner 原先只装 JDK 21，且 `auto-download=false` 会直接失败 → CI 改由 `actions/setup-java` 提供 JDK 25。
3. **Android SDK 包名**：公共 SDK 仓库里 API 37 平台的包名是 `platforms;android-37.0`，**不存在** `platforms;android-37`（旧命名，写错只会报 `Failed to find package`）。
4. **本机路径外泄**：`android/gradle.properties` 里写死的本机 jbr 绝对路径会随公开仓库分发泄露本机目录结构 → 改为在注释中说明由各机器写入用户级 `$GRADLE_USER_HOME/gradle.properties`（本机已写入，安卓 JVM 单测本地复跑 `BUILD SUCCESSFUL`）。
5. **Windows 产物空转**：`windows` job 只 `dotnet build` 不产生 `publish/` 目录，artifact 上传步骤一直报 `No files were found ... No artifacts will be uploaded` → 补 `dotnet publish`。
6. **服务端 glob**：glob 不加引号交给 bash 展开，与 Node 版本无关。

### 8.3 第三轮实测结论与产物

| job | 结果 |
|---|---|
| 服务端单测（Node，零依赖） | success |
| 双实现 parity（服务端 JS ↔ Windows C#） | success（64 / 64，FAILED 0） |
| 安卓单测 + 构建 | success（JVM 单测 + debug APK 构建） |
| Windows 端构建 + 单测 | success（41 / 41 + publish + artifact 上传） |
| 对比度实测（SPEC §15.7） | success（18 项，未达标 0） |

CI 产物（Actions 页可下载）：

| artifact | 大小 |
|---|---|
| `pomodoro-promise-debug-apk` | 4,639,338 B |
| `pomodoro-promise-windows-release` | 70,321,497 B |

> 仍存**非阻塞告警**：`actions/checkout@v4` / `setup-node@v4` / `setup-dotnet@v4` / `cache@v4` 目标 Node 20 已被 GitHub 弃用（强制以 Node 24 运行）。本轮**不动**这些 action 主版本——它们仍可用且四个 job 已验证通过，不为消除告警而引入未验证的变量。

## 9. v1.2.0（2026-12-21）：双端本地优先 + 对称局域网同步

> 对应架构迁移阶段0~4（提交 `9ceb9d5` / `b226f21` / `89805d3` / `eaa4a04` / 本次阶段4收口提交）；`docs/SPEC.md` 追加 §18（仅新增 79 行，§0~§17 一字未改）。

### 9.1 架构与移除范围

- 仅保留 Windows（.NET 10 / WPF / C#）与 Android（Java + XML）两端；两端各自内置完整 R1~R15 规则引擎与本地存储，**完全离线独立可用**。
- 删除：`server/`、`public/`、`index.html`、`package.json`、`windows/src/PomodoroPromise.Parity/`、`windows/tools/parity/`、`tools/golden/`，以及过时的旧同步/UI 验证脚本（`windows/tools/verify/{sync-verify,conflict-verify,conflict-notice2,conflict-notice3}.ps1` 与 `android/tools/verify/` 下的旧同步/后台响铃/UI 脚本）；`windows/PomodoroPromise.sln` 移除 Parity 项目。
- 保留：`fixtures/golden/` 静态夹具（双端共同回放）、`tools/contrast-check.js`（两端色板）、`net/ApiClient`（供 `PeerSyncClient` 复用）、Android INTERNET 权限与 `network_security_config`（局域网 HTTP 必需）。
- 清理：`SyncMerger.cs` 移除角色式合并/差分/旧信封元数据方法，仅保留对等同步需要的实体抽取、合并结果写回与深度比较（DeepEqual 回退改用 `SymmetricMerge.CanonicalValue`）；源码中指向旧服务端/Web 的注释同步更新。
- 依赖白名单不变：Android 零新增；Windows 仍为 AvalonEdit + Hardcodet.NotifyIcon.Wpf。

### 9.2 两端能力

- **Windows**：对等账本 `PeerLedger`（字段级时间戳、墓碑、`peer.json` sidecar、基线 seed / 单调递增 / 合并不重戳）、`PeerHttpServer` 局域网监听（`GET /api/peer/ping`、`POST /api/peer/sync`，默认端口 3017 可改/可关，配对令牌可选）、`SymmetricMerge` 对称合并、设置页「局域网同步」与状态栏状态。
- **Android**：本地规则引擎 `engine/*`、本地存储与端点 `local/*`（`SharedPreferences` `pomodoro_promise_local`）、对等账本（`peer_ledger` 键）、对称合并与实体适配 `sync/{SymmetricMerge,SyncEntities,PeerLedger,PeerSyncClient}`、设置页填电脑端地址与配对令牌后「立即同步」；网络请求在本地状态锁外执行，合并保留本机计时与 `today.notes`，401 统一提示核对配对令牌。
- 版本：Android `versionName 1.2.0` / `versionCode 3`；Windows `Version 1.2.0`。

### 9.3 验证记录（2026-12-21 本地实跑）

| 项 | 结果 |
|---|---|
| Android JVM 单测（`cd android && ./gradlew.bat --offline :app:testDebugUnitTest --rerun-tasks`） | BUILD SUCCESSFUL；10 个测试类 52 例，skipped=0 / failures=0 / errors=0（含 GoldenCoreTest 68 个业务用例回放、SymmetricMergeTest 25 条信封向量 + 4 条快照向量、PeerLedgerTest 7、PeerSyncTest 3 等） |
| Android debug APK（`assembleDebug`） | 成功：`app/build/outputs/apk/debug/app-debug.apk` 12,163,271 B |
| Android 签名 release APK（`assembleRelease`） | 成功：`app/build/outputs/apk/release/app-release.apk` 10,154,147 B（沿用既有 keystore，不换密钥对） |
| Windows 构建与单测（`dotnet test windows/PomodoroPromise.sln -c Release`） | 52/52 通过（Domain 35 + App 17） |
| Windows 自包含发布（`dotnet publish ... -c Release`，未开 PublishTrimmed） | 成功：`windows/src/PomodoroPromise.App/bin/Release/net10.0-windows/win-x64/publish/PomodoroPromise.exe` 75,925,605 B |
| 对比度实测（`node tools/contrast-check.js`） | 对比度未达标 0 项；token 不一致 0 项 |
| 跨端联调（Windows 真实 exe 监听 + Android 客户端 Java 源码在桌面 JVM 编译运行） | `LISTENING=True PING_OK=true SYNC_OK=true SNAPSHOT_SIZE=12 WRONG_TOKEN_STATUS=401 WRONG_TOKEN_REJECTED=true STATE_HAS_ACTIVITY=True PEER_HAS_ACTIVITY=True PEER_KEEPS_TOKEN=True CLIENT_EXIT=0` |
| SPEC 追加校验 | `git diff --numstat docs/SPEC.md` = `79 0`（仅新增 §18，无删除/改写） |
| CI | `.github/workflows/ci.yml` 调整为 3 个 job（android / windows / visual），旧 server / parity job 删除 |

### 9.4 文档

- 更新：`README.md`、`windows/README.md`、`docs/USER-MANUAL.md`、`docs/DEMO.md`、`fixtures/golden/README.md` 全面切换为双端本地优先 + 对称局域网同步。
- 追加：`docs/SPEC.md` §18、`docs/LIFECYCLE/06-stage-gate-verdict-and-remediation-ledger.md` §7、本节 §9。
- 保留：本文件 §1~§8（含历史构建与产物记录）与 `docs/LIFECYCLE/01~05` 历史快照不回改；`docs/PLAN/PLAN-1~5.md` 仅作历史计划留档。
---

## 10. v1.2.0 增补（2026-12-29 ~ 12-30）：安卓端视觉还原 + 多档案隔离 + AI 复盘 + 分步引导

### 10.1 新增能力

- **设备内多档案与数据隔离（SPEC §30）**：档案含 id / 昵称 / 头像键 / 创建时间 / 最近使用 / 引导标记；业务状态按 `state_<profileId>`、同步账本与 AI 复盘结果按 `meta_<profileId>_<key>` 分区；旧数据迁移归入默认档案（幂等）；前台服务跟随当前档案分区（修复了服务写回未分区键的隔离漏洞）；账号页可新建 / 切换 / 改名；「重置本地数据」只清当前档案；对等同步只同步当前档案。
- **AI 复盘分析（SPEC §31）**：App 直连 OpenAI 兼容接口，回顾页一键生成四段式复盘（完成情况 / 主要问题 / 改进建议 / 下一步行动）；配置与 Key 存独立 `SharedPreferences`（只在本机、不参与同步、不写日志）；只发送近 7 日统计摘要，不发送记录原文；9 类失败分类均有中文提示与「打开设置」入口；结果按档案保存。
- **分步新手引导（SPEC §32）**：由一步式欢迎卡改为五屏分步（写下承诺 / 开始专注 / 回顾四步 / 档案与 AI 复盘 / 建立你的档案），每屏一个示例按钮 + 旁注说明 + 下一步 + 进度点；切屏淡入淡出与错峰进场、示例按钮扫光呼吸；跳过与完成都写引导标记，重看引导不写。

### 10.2 视觉还原（安卓端四页）

- 统一为**暖奶油 + 珊瑚粉环境光 + 鼠尾草绿坡地**的暖色语言；页面背景分层（坡地 / 太阳 / 飘叶 / 极轻颗粒），植物装饰均在背景层。
- 卡片统一为**半透明暖白玻璃**：填充白 α 104~120、顶部白色高光、1px 半透明白亮边、多层低 α 柔影；底层做**真背板模糊**（整页一次渲染背景后模糊，卡片按圆角裁切采样），背景色与植物可透过玻璃显形。
- 底部导航改为真模糊白玻璃胶囊：图标与文字紧凑成一体，选中项珊瑚色图标 + 文字 + 淡珊瑚圆角方块底；底栏后方内容被虚化而非被盖住。
- 清单页重排为插画带 + 今日任务进度卡 + 任务卡列表 + 描边新建按钮 + 汇总胶囊；回顾页日历转清爽并加花园层（番茄苗 / 纸兔 / 蝴蝶）与立体层次；计时页轻量圆环 + 磨砂盘 + 柔和珊瑚主按钮 + 动作行；设置页档案卡 + 偏好 / 数据 / 关于三段分组与粉彩图标。

### 10.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | BUILD SUCCESSFUL；19 个测试类 / **123 例**，skipped=0 / failures=0 / errors=0（新增：多档案隔离与迁移 7 例、AI 请求与错误映射 35 例、分步引导流程 13 例） |
| 对比度实测（`node tools/contrast-check.js`） | 退出码 0；对比度未达标 0 项；token 不一致 0 项 |
| 实机（Pixel_6 / 1080×2400） | 四页实拍与多轮「截图 → 对比参考 → 修正 → 再截图」闭环；截图归档 `docs/images/`（41 张） |
| 跨端同步协议 | 本轮**未改动** Windows 端与对等同步协议 |

### 10.4 已知限制（诚实记录）

- 多档案只在设备内隔离，不做账号密码登录、不跨设备；同一台电脑先后同步两个档案时，电脑端仍会合并两者数据（Windows 端协议本轮未改）。
- AI 复盘依赖第三方模型服务与自备 Key，离线不可用；真实模型的质量、token 消耗与超长输出未在本机验证（成功路径以本地假 OpenAI 兼容服务验证）。
- 任务卡的分类标签由活动期限与计划外标记推导（今日 / 计划 / 随时 / 计划外），不是「学习 / 阅读 / 开发」这类语义分类（数据模型没有分类字段）。
- 计时页「完成」动作恒为禁用：引擎与本地端点没有「提前完成本次番茄」的能力（`/api/timer/stop` 是作废语义），补齐需新增引擎端点。
- 深色模式未实拍验证（当前为单色板，深浅切换留作后续）。

### 10.5 文档

- 追加：`docs/SPEC.md` §30（多档案与数据分区）、§31（AI 复盘接口）、§32（分步引导）。
- 更新：`README.md`（功能表 / 测试数 / 色板表 / 界面预览 / 文档索引）、`docs/USER-MANUAL.md`（分步引导、多档案、AI 复盘使用与排查、已知限制）。

## 12. v1.2.2 增补（2026-12-30）：底栏真模糊修正 + 引导页裁切修正 + 选任务引导 + 项目瘦身

### 12.1 本轮修的问题

- **底栏后方内容没有被虚化（真机实拍确认）**：抓取条带的位移方向写反，条带一直抓在页面内容上方的空白区，抓到的位图全透明 → 底栏只剩毛玻璃 tint，后方内容原样透出。改正位移方向后，底栏后方内容被真正虚化（回顾页表格行在底栏下发虚、上方行保持锐利），毛玻璃 tint 由 α 120/108/96 下调到 84/74/64。
- **引导页头像色块缺左沿**：选中色块放大 1.04 倍溢出所在行左边界被裁切；取消几何放大改为描边加粗，实拍确认「番茄红」色块左侧圆角与描边完整。
- **计时页反复弹回清单页且没有选择引导**：清单页新增常驻引导条（有今日承诺 → 「点下面任意一张任务卡 → 开始专注」；无 → 「先在「未来任务」里勾选一个并提交，再到计时页开始专注」），计时页 Toast 文案同步改写。
- **切换动画卡顿**：抓图改半分辨率（开销降为四分之一）、刷新节流 90ms → 120ms；三张整屏背景动画限到约 30fps（此前按屏幕刷新率逐帧重绘整页渐变）。模拟器切页帧统计多次测量间波动（卡顿帧 1%~3%），真机掉帧的主因（逐帧整屏重绘、整页软件抓图）已从源头限掉。

### 12.2 项目瘦身

- 文档截图 PNG → JPEG（48 张，约 40MB → 5.8MB），文档内引用同步改为 .jpg。
- 删除 27 个未被引用的资源文件与 10 个死代码类；`task_deco` id 迁到 `res/values/ids.xml`。

### 12.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 19 个测试类 / **123 例**，0 失败 |
| Android 构建 | `:app:assembleDebug` BUILD SUCCESSFUL |
| 对比度实测（`node tools/contrast-check.js`） | 退出码 0；对比度未达标 0 项；token 不一致 0 项 |
| Windows 端单测 | 52/52 通过（Domain 35 + App 17）；本轮**未改动** Windows 端与对等同步协议 |
| 实机回归（模拟器 Pixel_6 / 1080×2400） | 四页实拍 + 引导页末屏实拍 + 档案切换与引导条实拍；logcat 无 FATAL |

### 12.4 文档

- 追加：`docs/SPEC.md` §34，本节 §12。
- 更新：`README.md`（玻璃材质段、瘦身说明）、`docs/USER-MANUAL.md`（选任务引导与底栏虚化说明）。


## 11. v1.2.1 增补（2026-12-30）：安卓端底栏紧凑化、真模糊带与去雾

### 11.1 视觉改动

- **底栏图标与文字成为一个整体**：选中态改由 `ui/ActiveIndicatorDrawable` 自绘一枚珊瑚色圆角方块，同时包住图标与文字（Material 自带的那枚只包图标，已关闭）；按实测把图标与文字的间距收敛到 3dp，并把四个导航项的图标基线对齐。
- **底栏模糊加强**：真模糊半径 36px→56px，模糊带顶缘 12dp 做 alpha 渐隐过渡；底栏后方内容被虚化，而不是被灰板盖住。
- **卡片与背景去雾**：玻璃填充白与顶部高光下调，页面背景色斑、颗粒与光斑 alpha 下调，背景色更纯净透出。

### 11.2 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 19 个测试类 / **123 例**，0 失败 |
| Android 构建 | `:app:assembleDebug` BUILD SUCCESSFUL |
| 对比度实测（`node tools/contrast-check.js`） | 退出码 0；对比度未达标 0 项；token 不一致 0 项 |
| Windows 端单测 | 52/52 通过（Domain 35 + App 17）；本轮**未改动** Windows 端与对等同步协议 |
| 实机回归（Pixel_6 / 1080×2400） | 四页实拍：导航切换、计时开始 / 暂停 / 继续、打断事项流程（记下事项后暂停、取消则继续专注）、回顾选日与切月、设置各入口（计时设置 / 局域网点同步 / AI 分析设置 / 本地账号）、后台响铃开关、导出入口、多档案切换与数据隔离；logcat 无 FATAL |

### 11.3 已知限制（沿用 §10.4，本轮未修复）

- 计时页「完成」动作恒为禁用：引擎与本地端点没有「提前完成本次番茄」的能力。
- 任务卡的分类标签由活动期限与计划外标记推导，不是语义分类。
- 深色模式未实拍验证。
- 回顾页「每日记录」表在滚动过程中会从悬浮底栏下方穿过（可滚到底，末行会完整露出）。

### 11.4 文档

- 追加：`docs/SPEC.md` §33（导航栏紧凑选中态、真模糊带与去雾材质），本节 §11。
- 更新：`README.md`（玻璃材质段）、`docs/USER-MANUAL.md`（§6 底栏说明）。
## 12. 本轮改动：计时页就地选任务、清单页承诺入口上移、日期条与今日回顾扩展（2026-12-30）

### 12.1 用户可见的变化

| 页面 | 变化 |
|---|---|
| 计时页 | 点「开始任务」不再把人弹回清单页，改为就地弹出「选择今日任务」面板：点一行设为当前任务，行尾 ↑ ↓ 调今日顺序，底部「开始任务」直接起钟；已完成的任务不再出现在面板与「更多」弹层里 |
| 计时页 | 环内番茄苗随剩余时间长大，运行中轻轻摇曳；动作卡加「专注控制」抬头与实时状态字，图标改用番茄色 |
| 清单页 | 主界面新增「今日承诺」卡：勾选待承诺任务 → 卡内「提交今日承诺（n）」直接提交，提交入口不再只藏在「查看全部」弹层里 |
| 清单页 | 原来只能看的一周刻度尺改成可左右滑动的 10 周日期条，今天居中并高亮，点某一天直接跳到那天的回顾 |
| 回顾页 | 日历卡右上角新增「选择日期」，可按年 / 月 / 日直接挑一天 |
| 回顾页 | 新增「今日回顾 · 五步与两问」卡：完成番茄数 / 中断次数 / 每番茄平均中断、承诺 × 活动 进度矩阵（○ 承诺、★ 完成，空圈偏多标「高估」）、承诺完成率与近 7 天日均，以及「今日收获 / 明日改进」两段可保存的笔记 |

### 12.2 口径与边界

- 今日回顾的口径出自《番茄工作法图解》：早晨画圈＝承诺，晚上画星＝完成，空圈偏多说明预估偏乐观、该拆小一点；「评估 / 应用」对应戴明循环的 Check / Act。
- 任务顺序与每日笔记只存在本机（按档案与日期分区），**不进入对等同步的实体账本**；引擎里 today.committed 的提交顺序与同步协议都没有改动。
- 「计划」阶段仍由本地承诺表推导，/api/review 依旧只接受跟踪 / 记录 / 处理 / 可视化四个阶段。
- 承诺矩阵只对当天成立（承诺表本身只记录当天），选到往期日期时改显示该日的记录摘要。

### 12.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 22 个测试类 / 137 例，0 失败（新增任务顺序 6 例、每日回顾笔记 4 例、进度矩阵 4 例） |
| Android 构建 | :app:assembleDebug BUILD SUCCESSFUL |
| 对比度实测（node tools/contrast-check.js） | 退出码 0；对比度未达标 0 项；token 不一致 0 项 |
| Windows 端单测 | 52/52 通过（Domain 35 + App 17）；本轮**未改动** Windows 端与对等同步协议 |
| 实机回归（Pixel_6 / 1080×2400） | 清单页承诺卡（勾选 → 提交 → 任务进入今日承诺）、日期条居中与滑动、计时页动作卡抬头、任务选择面板与 ↑↓ 调序、已完成任务从计时页消失、回顾页今日回顾卡与手动选日期；logcat 无 FATAL |

### 12.4 文档

- 追加：docs/SPEC.md §35，本节 §12。
- 更新：README.md（单测例数）、docs/USER-MANUAL.md（§7.2 早晨承诺、§7.3 开始专注、§7.7 每日回顾）。



## 13. 本轮改动：清单页就地切日、计时页卡片重做、回顾页自建日期选择器与五步复盘、底栏去动画（2026-12-30）

### 13.1 用户可见的变化

| 页面 | 变化 |
|---|---|
| 清单页 | 日期条点某一天不再跳回顾页，改为在本页就地展示那天的任务（历史 / 未来日期只读）；「今日任务」与「进行中的任务」合并为一块「今日承诺」；提交承诺后自动把任务设为当前活动，计时页随即显示 |
| 计时页 | 结构改为「大圆环 → 当前任务毛玻璃卡 → 毛玻璃主按钮胶囊」；主按钮由液态玻璃（运行态深蓝）改为与项目同一套的毛玻璃；下方「专注控制」动作卡整块删除 |
| 计时页 | 当前任务卡显示任务名与预估 / 已完成，右上角两枚小按钮：完成当前任务（清单页随之更新）、今日番茄统计 |
| 计时页 | 点圆环弹出「选择今日任务」面板（选任务 + ↑ ↓ 调今日顺序） |
| 计时环 | 环内番茄苗随番茄进度换形态：嫩芽 → 小苗 → 开花 + 青果 → 成熟红番茄 + 星光 |
| 回顾页 | 日期选择改用项目自绘的暖色选择器（月份导航 + 6×7 网格 + 取消 / 今天 / 确定），不再用系统蓝白弹窗 |
| 回顾页 | 新增「一天的五步」卡与「评估与应用 · 这一天的复盘」卡（完成番茄 / 中断次数 / 每番茄平均中断、承诺 × 活动进度矩阵与高估标记、承诺完成率与近 7 天日均、今日收获 / 明日改进两段笔记） |
| 回顾页 | 卡片改用真实背板模糊的玻璃材质，不再灰蒙蒙 |
| 底栏 | 取消图标待机摆动、底栏浮动、按压缩放与页面淡入淡出，切页不再闪烁；选中态仍是珊瑚色指示器 + 2dp 上浮 |

### 13.2 口径与边界

- 清单页的历史日期只读；跨天归档（dayArchive）是本机扩展字段，不进入对等同步账本，引擎 today.committed 的形状不变。
- 回顾页的「计划」阶段由承诺表推导，不新增第 5 个持久化阶段；/api/review 仍只接受跟踪 / 记录 / 处理 / 可视化。
- 计时页「完成当前任务」走引擎既有 today/finish（划掉今日待办条目、活动归档、清空当前活动）；计时进行中先作废本次番茄（timer/stop 的语义就是放弃），清单页随状态刷新自动更新，可用清单页的圆形勾选撤销。
- 未改 Windows 端、未改对等同步协议、未改引擎规则（除本机扩展的按天归档）。

### 13.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 25 个测试类 / **159 例**，0 失败 |
| Android 构建 | `:app:assembleDebug` BUILD SUCCESSFUL |
| 实机回归（Pixel_6 / 1080×2400） | 清单页今日承诺卡与就地切日、计时页当前任务卡与毛玻璃主按钮、计时环四个植物阶段（嫩芽 / 小苗 / 开花 + 青果 / 成熟红番茄）、点圆环弹出的任务选择面板与 ↑↓ 调序、计时页完成 → 清单页进度 0/5→1/5 与勾选同步、回顾页五步卡 / 承诺矩阵 / 自建日期选择器；logcat 无 FATAL |
| Windows 端单测 | 本轮**未改动** Windows 端与对等同步协议 |

### 13.4 文档

- 追加：`docs/SPEC.md` §36，本节 §13，`docs/PLAN/PLAN-23.md`。
- 更新：`docs/USER-MANUAL.md`（§6 底栏、§7.2 / §7.3 / §7.6 / §7.7），`README.md`（清单页与玻璃材质段、单测例数）。

---

## 14. 清单页自动安排、计时页放弃番茄、回顾页依书重做、自定义铃声（2026-12-30）

> 对应计划：`docs/PLAN/PLAN-24.md`｜规范：`docs/SPEC.md` §37

### 14.1 变更清单

| 页面 | 变更 |
|---|---|
| 清单页 | 删除「挑选今日任务卡」（勾选待承诺任务 + 提交今日承诺）整块，页面只留「今天」一块版面；未到期与没有期限的活动不再单列，留在「全部任务」里管理；任务卡去掉人工勾选圈，完成一律由计时页驱动、清单页自动同步 |
| 清单页 | 今天的任务由引擎自动判定：「计划外 / 期限已到（含逾期）」自动进今天；已完成的留在今天板块里，以划线 + 绿勾弱化并沉到末尾；其余活动不再在清单页单列 |
| 清单页 | 引擎新增 Rules.autoArrangeToday（端点分发入口调用，不影响共享 golden 夹具）：候选自动补进今日承诺，不再属于今天的自动移出；无当前活动且计时空闲时自动选最该做的一条为当前活动 |
| 计时页 | 当前任务卡新增 ■「放弃本次番茄」：弹票根纸面确认层，确认后作废本次番茄（作废数 +1），计时回到待开始；计时空闲时按钮自动收起 |
| 计时页 | 取消「点圆环设置任务顺序」：点圆环恢复为开始 / 暂停 / 继续；选任务与 ↑↓ 调序改由当前任务卡标题触发 |
| 回顾页 | 依《番茄工作法图解》整体重写：回顾日 → 今天的承诺 → 今天的实况 → 明天的改进 → 长期基线 → 翻到别的日子 |
| 回顾页 | 「今天的承诺」逐条显示预估格数 / 已消耗格数 / 完成态；「今天的实况」给出「预估 vs 实际」对照与结论；「明天的改进」给出完成率 / 高估条数 / 近 7 日日均与两段笔记 |
| 设置页 | 计时设置子页新增「铃声」行：拉起系统铃声选择器挑选到点提示音，选中即复制到本机私有目录，播放与显示不再依赖媒体库授权 |

### 14.2 口径与边界

- 清单页不再有「提交今日承诺」入口：今天做什么由引擎自动安排；既有手工承诺的进度与格数不被改写。
- 自动安排会补齐，也会把「已经不属于今天」的条目移出今日承诺（未完成、未消耗、计时不在进行），否则这类任务会卡在「今天」与「以后」之外。
- 当前活动：计时空闲时由引擎自动选最该做的一条，计时进行中不改；人仍可在清单页长按任务卡指定。
- 逾期的未完成活动归入「今天」（到期了就该今天做）；未到期与没有期限的活动不进今天的承诺表，清单页也不再单列它们（仍在「全部任务」里可管理、可改期限）。
- 承诺表与按天归档快照保持加入顺序；清单页的显示顺序由纯函数 Rules.sortedCommitted 给出（期限 → 预估 → 标题，已完成最后）。
- 回顾页的「计划」仍是只读推导，不新增第 5 个持久化阶段；/api/review 仍只接受跟踪 / 记录 / 处理 / 可视化。
- 自定义铃声存本机扩展元数据（按档案分区），不进引擎状态、不进对等同步账本。
- 未改 Windows 端、未改对等同步协议、未新增 Gradle 依赖。

### 14.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 27 个测试类 / **174 例**，0 失败（AutoArrangeTest 10 例：候选判定、自动进出承诺表、进度不被重置、幂等、当前活动自动选取与计时中锁定、展示排序） |
| Android 构建 | `:app:assembleDebug` BUILD SUCCESSFUL |
| 实机回归（Pixel_6 / 1080×2400） | 清单页「今天 / 以后」两块版面与自动安排结果（逾期 → 今天到期按预估 → 已完成沉底）、计时页完成活动 → 清单页进度自动同步（2 / 6）、点圆环直接起钟、放弃本次番茄确认层与作废后归位、设置页铃声行显示自定义铃声名（test-ring）、回顾页六段版面与四步按钮打勾；logcat 无 FATAL |
| Windows 端单测 | 52 / 52 通过（本轮**未改动** Windows 端与对等同步协议） |
| 对比度实测 | 退出码 0；对比度未达标 0 项；token 不一致 0 项 |

### 14.4 文档

- 追加：`docs/SPEC.md` §37，本节 §14，`docs/PLAN/PLAN-24.md`。
- 更新：`docs/USER-MANUAL.md`（§7.2 清单、§7.3 计时、§7.4 铃声、§7.7 回顾），`README.md`（清单页与回顾页描述）。

## 15. 回顾页按设计稿重构、每日反思独立成页、清单页收成一块版面（2026-12-31）

> 对应计划：§docs/PLAN/PLAN-25.md§｜规范：§docs/SPEC.md§ §38

### 15.1 变更清单

| 页面 | 变更 |
|---|---|
| 清单页 | 「以后」板块下线，页面只留「今天」一块版面；未到期的活动留在「全部任务」里管理（改期限到今天即自动进今天） |
| 回顾页 | 整体重写为六块：页头 → 月历卡 → 今日专注（完成番茄 / 专注分钟 / 完成任务）→ 任务表现分析（完成率圆环 + 计划 vs 实际 + 建议）→ 专注趋势（周 / 月柱状图）→ 每日反思入口行（当天已反思显示「已保存」） |
| 每日反思 | 新建独立页面（DailyReflectionActivity）：今日发现（自动生成）→ 问题多选 + 补充 → 改进措施 + 自定义 → 明日计划（番茄数 / 重要任务）→ AI 分析卡（从回顾页搬过来）→ 保存 |
| AI 分析 | 从回顾页移到每日反思页；点「打开设置」跳主界面设置页的 AI 分析设置 |

### 15.2 口径与边界

- 回顾页所有数字来自真实记录：当天活数据 + 按天归档快照 + 记录表，不写死。
- 往期日期的「专注分钟」按「当天番茄数 × 专注时长」折算（引擎不保留历史日的分钟桶），界面上不当作精确统计。
- 反思内容存本机扩展元数据（按档案与日期分区），不进引擎状态、不进对等同步账本。
- 反思可跳过；保存时不会自动修改任何任务。
- 未改 Windows 端、未改对等同步协议、未新增 Gradle 依赖；引擎与状态结构零改动。

### 15.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 27 个测试类 / **174 例**，0 失败 |
| Android 构建 | §:app:assembleDebug§ BUILD SUCCESSFUL |
| 实机回归（Pixel_6 / 1080×2400） | 清单页无「以后」板块、回顾页六块版面与周 / 月趋势、每日反思页五段（多选胶囊、番茄数增减、保存回填、回顾页「已保存」标记）；logcat 无 FATAL |
| Windows 端单测 | 52 / 52 通过（本轮**未改动** Windows 端与对等同步协议） |
| 对比度实测 | 退出码 0；对比度未达标 0 项；token 不一致 0 项 |

### 15.4 文档

- 追加：§docs/SPEC.md§ §38，本节 §15，§docs/PLAN/PLAN-25.md§。
- 更新：§docs/USER-MANUAL.md§（§7.2 清单、§7.7 回顾、§7.8 每日反思），§README.md§（清单页与回顾页描述）。

## 16. 反思页玻璃对齐清单页、底栏按参考图换图标与加分隔线（2026-12-31）

> 对应计划：§docs/PLAN/PLAN-26.md§｜规范：§docs/SPEC.md§ §39

### 16.1 变更清单

| 页面 | 变更 |
|---|---|
| 每日反思页 | 卡片由「只剩冷色填充」改为与清单页 / 回顾页同款的真实背板玻璃：暖色氛围背板移到活动根容器，五张玻璃卡逐张接上背板模糊源，滚动时按节流刷新 |
| 每日反思页（卡内控件） | 问题胶囊 / 单选圆点改用暖白 token，三个输入框换成新增的暖白半透明输入框底，不再是冷灰实心块 |
| 底栏 | 计时图标改为描边闹钟、回顾图标改为番茄苗、设置图标改为描边花（清单叶片保持）；四个 Tab 之间新增三道细分隔线 |
| 底栏（不动） | 选中态仍是浅珊瑚圆角块包住图标与文字；底栏真模糊毛玻璃保持原样 |

### 16.2 口径与边界

- 反思页的功能、保存逻辑与数据流一律不动，反思内容仍只存本机扩展元数据，不进引擎状态、不进对等同步账本。
- 计时页「放弃本次番茄」入口按用户要求保持原样（入口一直在，只是此前没注意到）。
- 底栏分隔线不接收触摸，不影响导航点击热区与四个 Tab 的切换行为。
- 未改 Windows 端、未改对等同步协议、未改引擎与状态结构、未新增 Gradle 依赖。
- 删除仓库根目录 `参考界面图/`（3 张 2026-12-25 旧参考截图，未被 git 跟踪），底栏改以用户手发的参考图为准。

### 16.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 27 个测试类 / **174 例**，failures 0 / errors 0 / skipped 0 |
| Android 构建 | §:app:assembleDebug§ BUILD SUCCESSFUL |
| 实机回归（Pixel_6 / 1080×2400） | 清单页、回顾页、每日反思页卡片区（暖白玻璃、与回顾页同观感）、底栏两种选中态；底栏与参考图并排比对一致；logcat 无 FATAL |
| Windows 端单测 | 52 / 52 通过（本轮**未改动** Windows 端与对等同步协议） |
| 对比度实测 | 退出码 0；对比度未达标 0 项；token 不一致 0 项 |

### 16.4 文档

- 追加：§docs/SPEC.md§ §39，本节 §16，§docs/PLAN/PLAN-26.md§。

## 17. 批次 1：回顾页历史数据链修复 + 安全收口 + 响铃去重 + 清单 chip 刷新（2027-01-01）

> 对应计划：§docs/PLAN/PLAN-27.md§｜规范：§docs/SPEC.md§ §40｜依据：§docs/ASSESSMENT-2027-01-01.md§

### 17.1 变更清单

| 项 | 变更 |
|---|---|
| 回顾页 | 历史数据链修复：启动路径与切回回顾页时都拉一次记录与统计 → 趋势图有柱、日历有绿点、往期专注分钟不再是 0、反思页预估误差与重估次数不再恒 0 |
| 备份 | 配对令牌独立成文件并被备份规则排除，AI API Key 一并排除；业务状态仍随备份 / 换机迁移 |
| 明文 | 新增应用层局域网闸门：非局域网地址不允许走明文 http，并给中文原因；系统层 NSC 保持不变（电脑端地址是用户手填 IP，静态配置无法枚举） |
| 响铃 | 去重闸门改 `AtomicReference` + CAS，消除两个线程之间的 check-then-act 竞争 |
| 清单页 | 任务卡签名补入分类与期限，改「计划外」返回后 chip 文案即时刷新 |
| 正确性 | 往期日期口径：回顾页「当日专注」、反思页「当日发现」、反思发现改用当天归档快照；修 `@fontisans` 笔误 |
| 死代码 | 删 `rawState` / `isOffline()`；`foreground` 接上真实用途（后台停 UI 侧轮询） |

### 17.2 口径与边界

- 未改引擎、状态结构、共享 golden 夹具、Windows 端与对等同步协议；未新增 Gradle 依赖；未删任何既有测试用例。
- `allowBackup` 保持 true：只排除密钥级数据，不影响业务数据迁移。
- 明文收窄走应用层而非系统层：Android NSC 不支持 CIDR，改 base-config 会直接打断局域网同步。
- 模拟器上的历史记录为验收注入的夹具数据，只写模拟器应用数据，未改仓库代码。

### 17.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 27 个测试类 / **174 例**，failures 0 / errors 0 / skipped 0 |
| Android 构建 | §:app:assembleDebug§ BUILD SUCCESSFUL |
| 实机回归（Pixel_6 / 1080×2400） | 回顾页日历绿点与趋势柱、当日专注标题、反思页「当日发现 / 当天有 5 项任务没有完成」、清单分类 chip 切换前后对照、局域网同步明文拦截提示；logcat 无 FATAL |
| Windows 端单测 | 本轮**未改动** Windows 端 |

### 17.4 文档

- 追加：§docs/SPEC.md§ §40，本节 §17，§docs/PLAN/PLAN-27.md§。

## 18. 批次 2a：Windows 端对等监听收紧（2027-01-01）

> 对应计划：§docs/PLAN/PLAN-28.md§｜规范：§docs/SPEC.md§ §41

### 18.1 变更清单

| 项 | 变更 |
|---|---|
| 鉴权 | 令牌为空不再等于「无鉴权放行」，改为 401 拒绝；令牌比较改定长比较；未设令牌时直接不开启监听 |
| 绑定 | 不再绑 0.0.0.0 全网卡，改为只绑本机私有网段地址（10/8、172.16-31/12、192.168/16），逐地址建监听器，单个地址被占用只跳过它 |
| 可见性 | 启动失败原因上抛到设置页与全局状态栏；地址摘要改用实际绑定到的局域网地址；令牌标签改为「必填」 |
| 测试 | 新增 PeerHttpServer 测试 11 例（空令牌 401、错误令牌 401、正确令牌 200、绑定集合不含通配地址等） |

### 18.2 口径与边界

- 有意行为变化：电脑没有私有网段地址时**拒绝开启监听**并给出中文提示（原来绑 0.0.0.0 对外开放）。
- 未改引擎、状态结构、对等同步协议格式、Android 端与共享 golden 夹具。
- 遗留：ping 端点仍免鉴权；令牌即全量写权限（未加来源限制）；重放防护属协议变更未做。

### 18.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Windows 端单测 | **63 例**全通过（Domain 46 = 35 + 11 新增；App 17） |
| 真实网卡验证 | 实际绑定 `192.168.5.62` 与 `127.0.0.1`，不含 0.0.0.0 / 169.254 / 公网地址 |
| 鉴权验证 | 空令牌 401、错误令牌 401、正确令牌 200、ping 200 |

### 18.4 文档

- 追加：§docs/SPEC.md§ §41，本节 §18，§docs/PLAN/PLAN-28.md§。

## 19. 批次 2b：两端领域能力对齐与共享 golden 夹具扩容（2027-01-01）

> 对应计划：§docs/PLAN/PLAN-29.md§｜规范：§docs/SPEC.md§ §42

### 19.1 变更清单

| 项 | 变更 |
|---|---|
| C# 领域能力 | 补齐自动安排、展示排序、分类、按天归档、TodayDay 端点、绳鼓统计入口共 6 项，与 Android 引擎同口径 |
| Windows 应用层 | `AppController` 读路径与写路径接入 `ApplyAutoArrange()`，新建 / 改期限的活动当次归位（对齐 Android `LocalEndpoints.handle`） |
| ISO 解析 | `Rules.ParseIso` 解析失败返回 0（原来抛 `FormatException`），与 Java 同口径 |
| 导入保形 | `AppState` 增 `dayArchive` 与未识别顶层字段（`[JsonExtensionData]`），导入不再丢字段 |
| 夹具 | 新增 `core-cases-autoarrange.json`（36 例 / 12 状态）与 `core-expected-autoarrange.json`；既有 5 个夹具文件零字节改动 |
| 测试 | 两端回放器 op 表各扩到 64 个（两侧一致）；Windows 端新增 3 例应用层接线用例 |

### 19.2 口径与边界

- 期望值由 Java 侧产出并作为权威语义，C# 必须逐字节一致；夹具只允许追加新文件，不动既有向量。
- `dayArchive` 是本机扩展字段，**绝不进同步白名单**；两端同步载荷仍按路径白名单抽取。
- 未改引擎状态结构（除新增本机扩展字段）、对等同步协议格式、Android 端业务逻辑与 UI。
- 遗留：Windows 端「今天板块」完整 UI 仍只在 Android 端；C# 导入只保留顶层未识别字段；`parseIso` 宽容度两端仍有细微差别。

### 19.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | **175 例**全通过（27 类，+1 新增 golden 用例） |
| Windows 端单测 | **67 例**全通过（Domain 47 = 46 + 1；App 20 = 17 + 3） |
| 反向验证 | 摘掉 Windows 自动安排接线后 3 个新用例全部失败，恢复后全绿 |
| 对比度脚本 | 退出码 0，未达标 0 项，token 不一致 0 项 |

### 19.4 文档

- 追加：§docs/SPEC.md§ §42，本节 §19，§docs/PLAN/PLAN-29.md§。

## 20. 批次 3：Android 端单例化、主线程 IO 收口与轮询路径减负（2027-01-01）

> 对应计划：§docs/PLAN/PLAN-30.md§｜规范：§docs/SPEC.md§ §43

### 20.1 变更清单

| 项 | 变更 |
|---|---|
| 生命周期 | `AppController` 改为进程内单例（构造函数 private + `get(Context)` 唯一入口），旋转 / 分屏不再各带一条后台线程与一套 1 Hz 轮询 |
| 主线程 IO | `LocalStore` 的 SharedPreferences 写盘由 `commit()` 改为 `apply()`（内存态同步、落盘异步） |
| 反思页 | 往期日未完成数改为整页读一次状态快照复用，不再逐卡片读盘 + 全量解析 |
| 轮询路径 | `LocalEngine` 持有进程内状态缓存与落盘基准：每请求从「读盘 + 解析 + 序列化 + 深拷贝 + 再序列化 + 比较」降为「一次序列化 + 比较」；状态没变不落盘、不重打时间戳 |
| 异常安全 | dispatch 抛 `RuntimeException` 时丢弃内存态缓存（磁盘不被半途改动污染），下次请求从磁盘重载 |
| 测试 | 新增 `LocalEngineCacheTest` 3 例（不重复写盘 / 异常不污染磁盘 / 切档案缓存失效） |

### 20.2 口径与边界

- 未改引擎语义、状态结构、对等同步协议、共享 golden 夹具、Windows 端与任何资源文件。
- `dayArchive` **不挪出 state**：它是引擎语义的一部分（夹具里 11/12 个状态带这个键），挪走会改引擎结构并让冻结夹具失真；本轮从根上消掉它的热路径成本，挪动作为独立议题留待后续。
- 已知代价：`apply()` 在进程被强杀时可能丢最后一次写；响应里的 `state` 与引擎缓存是同一个 Map 对象（调用方只读）。

### 20.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | **178 例**全通过（28 类，+3） |
| Windows 端单测 | **67 例**全通过（本轮未动 Windows 端） |
| 模拟器实拍 | 新建任务 → 杀进程重启 → 任务仍在；横竖屏 5 次无 FATAL；logcat FATAL = 0 |
| 线程泄漏反证 | 旧代码旋转 5 次 23 → 32 线程；修复后 22 → 23（不增长） |
| 对比度脚本 | 退出码 0，未达标 0 项，token 不一致 0 项 |

### 20.4 文档

- 追加：§docs/SPEC.md§ §43，本节 §20，§docs/PLAN/PLAN-30.md§。

## 21. 批次 4：构建瘦身、对比度门禁升级、删死代码与交付链路（2027-01-01）

> 对应计划：§docs/PLAN/PLAN-31.md§｜规范：§docs/SPEC.md§ §44

### 21.1 变更清单

| 项 | 变更 |
|---|---|
| release 体积 | 开启 R8 + 资源压缩：**15,625,897 → 7,257,853 字节（−53.4%）** |
| 依赖 | 排除 material 传递依赖里的 recyclerview / viewpager2；cardview / constraintlayout 保留（AAPT2 链接期需要其 attr） |
| 死代码 | 删除 6 个 0 引用类与 1 个孤儿测试，共 **−3,941 行**；NoticeHolder 按 SPEC 保留待接线 |
| 字体 | 7 个字重全部有活引用，**0 删除**；MiSans 仍占 APK 65%，子集化列为下一轮 |
| 签名 | 环境变量优先 → local.properties 兜底；缺凭证时 `assembleRelease` 明确失败并报中文原因 |
| 对比度 | alpha 合成到真实背板后再算；覆盖从 36 行扩到 55 行（含 19 行玻璃系列）；深色口径如实标注 |
| CI | 新增 release job（Secrets 签名 + 8,000,000 字节体积门槛 + 上传 APK）；修正注释里的过时测试数 |

### 21.2 口径与边界

- 未改引擎语义、状态结构、对等同步协议、共享 golden 夹具与 Windows 端。
- 死代码删除严格以「全仓 0 引用」为前提（类名 / 构造 / 继承 / res 里的自定义视图全名 / 字符串 / 反射 / 测试逐项取证）。
- 字体没有可删的字重，因此字体瘦身本轮收益为 0，如实记录。

### 21.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | **174 例**全通过（27 类；基线 178 例 − 4 个孤儿测试） |
| Windows 端单测 | **67 例**全通过 |
| 对比度脚本 | 55 行配对 / 31 token，未达标 0 项、token 不一致 0 项、退出码 0；玻璃填充上文字最小比值 4.93 |
| release APK | 7,257,853 字节（6.92 MiB），字体占 67.7% |
| 缺凭证路径 | `assembleRelease` BUILD FAILED + 中文原因（列出缺失的 4 项），local.properties 已原样还原 |
| R8 实机 | 7 页实拍（清单 / 计时 / 回顾 / 回顾底部 / 反思 / 设置 / 计时设置），渲染正常、**FATAL 全 0** |

### 21.4 文档

- 追加：§docs/SPEC.md§ §44，本节 §21，§docs/PLAN/PLAN-31.md§。
## 22. 批次 5：不做深色模式 + 两端代码审查精简 + v1.2.0 发布（2027-01-02）

> 对应计划：§docs/PLAN/PLAN-32.md§｜规范：§docs/SPEC.md§ §45

### 22.1 变更清单

| 项 | 变更 |
|---|---|
| 深色模式 | **整体下线**（用户决定）：Android 删 `res/values-night/`、主题改 `Material3.Light`、系统栏图标恒深色；Windows 删 `ThemeManager.cs` / `Colors.Dark.xaml` / 设置页「外观」卡片 |
| 对比度门禁 | 只校验浅色板（Android values + Windows Colors），去掉「夜(同浅)」假门禁列；覆盖仍为 55 行配对 / 31 token |
| Android 精简 | 3 份 `parseIso` 合并为 `Rules.parseIso`；前台服务跟随抽 `syncForegroundServiceWithTimer()`；删 12 处 0 引用成员。**15 个 Java 文件，+30 / −197 行** |
| Windows 精简 | 新增 `UiBrush` / `UiText` / `JsonArgs` 三个共享助手，合并 6 份重复实现；删 3 处 0 引用成员。**25 个文件，+222 / −515 行** |
| Windows 缺陷修复 | BUG-1 导入载荷枚举写成数字导致**导入必然失败** → `AppService.ToImportPayload`；BUG-2 `JsonArgs` JSON 转义错误 → 交给 `System.Text.Json` |
| 新增测试 | `ImportRoundTripTests.cs` 2 例（Windows 67 → **69**） |
| 文档 | SPEC 删 §15.3 深色整节 + 7 张表「深色」列；DEMO / 评估报告 P0-4 / 用户手册 §7.1.1（AI 复盘位置）/ README 同步 |
| 发布 | v1.2.0（versionCode 3）；release APK **7,228,806 字节**；Windows 单文件 exe **75,929,784 字节**；GitHub Release 两个资产 |

### 22.2 口径与边界

- **不做深色模式**是产品决定，不是技术降级：此前两份深色色板逐项与浅色同值，深色模式从未真正实现。
- 设计语言里的「深色卡 / 深色水光玻璃 / 夜色猫」是卡片配色，全部保留。
- 不新增任何 Gradle / NuGet 依赖；不改引擎语义、状态结构、对等同步协议、共享 golden 夹具。
- 删 0 引用成员逐个取证（定义处之外无调用点），并以「全量构建 + 单测 + 实机实拍」三重验证兜底。
- 老设置键 `pp_theme=system|dark` 不做迁移代码：读到也不再切换主题，实机验证启动落浅色且无错误日志。

### 22.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | **174 例**全通过（27 类） |
| Windows 端单测 | **69 例**全通过（Domain 49 + App 20） |
| 对比度脚本 | 55 行配对 / 31 token，未达标 0 项、token 不一致 0 项、退出码 0 |
| Android 实拍 | 5 页（清单 / 计时 / 回顾 / 设置 / 每日反思）渲染正常，FATAL = 0、ANR = 0 |
| R8 release 实拍 | 5 页渲染正常（字体 / 玻璃卡 / 环形进度 / 引导页均正常），FATAL = 0 |
| Windows GUI | `ui-verify.ps1` → **VERIFY_RESULT ALL_PASS**（4 页截图 + 贴靠窗四态 + 托盘图标） |
| APK 签名 | `apksigner verify` 通过（v2 方案，签发者 CN=Pomodoro Promise） |
| 反向验证 | 导入载荷改回默认选项 → `ImportRoundTripTests` 1 例失败；恢复后全绿 |
| 插曲取证 | 启动 ANR 经 A/B 对照证明是模拟器 GPU 管道卡死（批次 4 代码同样复现），非本轮引入 |

### 22.4 文档

- 追加：§docs/SPEC.md§ §45，本节 §22，§docs/PLAN/PLAN-32.md§。
## 23. 批次 6：字体子集化 + 状态文件损坏提示 + v1.2.1 发布（2027-01-02）

> 对应计划：§docs/PLAN/PLAN-33.md§｜规范：§docs/SPEC.md§ §46

### 23.1 变更清单

| 项 | 变更 |
|---|---|
| 字体子集化 | 4 个 MiSans + 3 个 Nunito 字重按「实际用字」裁剪：7,188,932 → **776,932 字节（−89.2%）**；release APK **7,228,806 → 2,834,586 字节（−60.8%）**，较最初 15,625,897 累计 **−81.9%** |
| 字符集 | 844 个字符 / 670 个汉字 = 应用自身文案 + ASCII/标点 + 常用输入补充词 |
| 字体工具 | 新增 `android/tools/font/subset-fonts.py`（`--out` / `--check`），与仓库产物 **sha256 逐个一致** |
| Windows 缺陷修复 | 状态文件损坏后界面**从不提示** → 常驻琥珀色提示条「状态文件损坏，已备份为 <路径>，并以初始状态启动」（补 SPEC §13.3 最后一环） |
| Windows 验证 | 新增 `windows/tools/verify/corrupt-notice.ps1` 破坏性 GUI 验证脚本 + 3 例单测 |
| 版本号 | `versionName` **1.2.1** / `versionCode` **4**，Windows `<Version>` 同步 |
| CI 门槛 | release APK 体积门槛 **8,000,000 → 3,200,000 字节**（实测 ×1.13） |

### 23.2 口径与边界

- 字体只裁**字形集合**，不改字形轮廓与排版特征：应用自身文案的渲染与裁剪前一致。
- 超出子集的**用户自输**汉字回落系统 CJK 字体（可读，非豆腐块）——这是体积换来的代价，已实拍取证。
- 不做 GB2312 全集口径：实测加进去几乎省不下体积（单字重 161 KB → 1,689 KB）。
- 损坏提示**驻留整个会话**，不放进瞬时状态条（状态条会被下一次写操作清掉）；不塞进悬浮便签（紧凑计时卡放不下长路径）。
- 不新增任何 Gradle / NuGet 依赖（字体工具只依赖命令行已有的 `fonttools`）。

### 23.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | **174 例**全通过（27 类） |
| Windows 端单测 | **72 例**全通过（Domain 49 + App 23，+3 新增） |
| 对比度脚本 | 55 行配对 / 31 token，未达标 0 项、退出码 0 |
| release APK | **2,834,586 字节**，`apksigner verify` 通过，SHA256 `4dc3bc5eef524a7fd929c57ff6f4fe27dcd8f8b593011f745f9deb559a6b0ccc` |
| 字体可复现 | 脚本重裁一遍与仓库 7 个 ttf **sha256 逐个一致** |
| 子集外字符 | 4 条含子集外字的任务标题实拍：**全部正常渲染**（回落系统字体，无豆腐块） |
| Android 实拍 | 5 页渲染正常，FATAL = 0、ANR = 0（含 R8 release 包复验） |
| Windows GUI | `ui-verify.ps1` 与 `corrupt-notice.ps1` 均 **VERIFY_RESULT ALL_PASS** |
| 反向验证 | 撤回损坏提示改动 → `corrupt-notice.ps1` **FAILED 1**（唯一失败项＝UI 元素缺失），恢复后全绿 |

### 23.4 文档

- 追加：§docs/SPEC.md§ §46，本节 §23，§docs/PLAN/PLAN-33.md§。

## 24. 批次 7：月 / 年总结 + 成就徽章系统 + v1.3.0 发布（2027-01-02）

### 24.1 变更清单

| 端 | 内容 |
|---|---|
| Android 领域层 | 新增 `engine/Summary.java`（月 / 年聚合）、`engine/Achievements.java`（27 枚徽章规则引擎）、`local/AchievementStore.java`（事件型成就的本机 sidecar）、`model/SummaryData.java`、`model/Achievement.java`。**纯读派生：不落引擎状态、不进同步白名单**，解锁进度零存储零同步 |
| Android 展示层 | 新增 `ui/SummaryActivity.java`、`ui/SummaryAiCard.java`、`ui/AchievementBadgeView.java`、`res/layout/activity_summary.xml`；回顾页加入口卡（`ui/ReviewFragment.java` + `res/layout/fragment_review.xml`）；`ui/AppController.java` 加 `rules()` 只读 getter 并记「首次导入」事件；`local/LocalEngine.java` 加 `rules()` 只读 getter；`ui/AiReviewCard.java` 记「首次 AI 复盘」事件；`AndroidManifest.xml` 注册新页；`res/values/strings.xml` +75 行文案 |
| 版本 | `versionName` 1.2.1 → **1.3.0**、`versionCode` 4 → **5**，Windows `<Version>` 同步 1.3.0 |
| Windows | 本轮未改代码（总结页与成就墙只在 Android 端落地，下一轮补齐） |

### 24.2 口径与边界

- **日均番茄 = 番茄总数 ÷ 有记录天数**（`avgPerRecordDay`），与既有 `engine/Stats.avgDailyPomodoros` 同公式；自然日日均另设 `avgPerCalendarDay`，界面默认显示前者并标注「有记录日」。
- **任务口径**：今天的承诺取活数据（`today.committed`），往期取 `dayArchive` 快照 —— 与回顾页 `promisesOf` / `renderPerformance` 同口径；归档里已有今天时以归档为准，不重复计数。
- **今天恒算一条记录行**（对齐 `/api/records` 的 today 行恒存在）：番茄数取活数据、预估偏差与重估取活承诺、回顾状态取记录行。
- **两种连做**：「最长连做」是所选范围内最长，「当前连做」是全量历史里以今天结尾的那一段（不随所看范围变化）。徽章里 `streak*` 记「连续有产出」，`week_full` 记「连续有记录」，两者刻意不同。
- **解锁日期回溯**：每枚徽章取「最早满足条件的那天」，老用户能看到带历史日期的已解锁徽章；只有「首次 AI 复盘 / 首次导入」这类一次性事件由本机 sidecar 记首次时间（只记一次）。
- **不动的东西**：引擎状态结构、共享 golden 夹具、同步白名单（`sync/SyncEntities.java`）、底栏 4 个 Tab、Gradle 依赖、既有文件既有逻辑（对既有文件只做增量：+181 行 / −0 行）。
- **已知限制**：`dayArchive` 不在同步白名单 → 任务类指标与任务类徽章只反映本机归档历史，两台设备可能不一致；Windows 端本轮未做。

### 24.3 本轮验证记录

| 项 | 结果 |
|---|---|
| Android JVM 单测 | 30 个测试类 / **239 例**全通过（基线 27 类 174 例 → 新增 SummaryTest / AchievementsTest / AchievementStoreTest 三类共 65 例） |
| 反向验证（主控独立执行） | 打断「今天的活承诺计入任务口径」→ `SummaryTest > 今天的活承诺计入任务口径`、`AchievementsTest > 今天完成的任务立刻解锁第一个任务` 转红；打断「日均分母」→ `SummaryTest > 单日汇总`、`SummaryTest > 日均番茄数有两个分母` 转红；还原后全绿 |
| release APK | **2,892,214 字节**（v1.2.1 的 2,834,586 → +2.0%），仍在 CI 门槛 3,200,000 之内 |
| 对比度 | `node tools/contrast-check.js` 退出码 0，55 行配对 / 31 token，未达标 0 项 |
| 模拟器实拍 | 9 张：回顾页入口卡、年视图 ×2、月视图、成就墙 ×3、空态、AI 未配置；种子数据 364 天记录 + 364 天归档；logcat **FATAL = 0** |
| 实拍数字核对 | 2026 年视图：1749 番茄 / 43725 分钟 / 363 活跃天 / 80% 完成率 / 日均 4.8 / 最长连做 134 / 当前连做 107 / 单日最多 12（2026-01-09），与种子数据逐项吻合 |
| 未实测项 | AI 总结的**真实联网生成**路径（设备上未配置模型接口，只验到「未配置 → 提示 + 打开设置」这一档） |

### 24.4 文档

- 追加：§docs/SPEC.md§ §47，本节 §24，§docs/PLAN/PLAN-35.md§；同步 §README.md§ 版本与功能、§docs/USER-MANUAL.md§ §7.9 与 §8 / §11、§.github/workflows/ci.yml§ 的用例数与体积基线注释。
