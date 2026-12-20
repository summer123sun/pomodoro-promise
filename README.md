# 番茄承诺 · Pomodoro Promise

把 Staffan Nöteberg《番茄工作法图解》的番茄工作法做成一个**真正能跑起来**的应用。

> 核心机制：25 分钟不可分割的时间盒（原子性）+ 三张纸 + 一个计时器 + 每日回顾（PDCA）。

[![CI](https://github.com/summer123sun/pomodoro-promise/actions/workflows/ci.yml/badge.svg)](https://github.com/summer123sun/pomodoro-promise/actions/workflows/ci.yml) [![Release](https://img.shields.io/github/v/release/summer123sun/pomodoro-promise)](https://github.com/summer123sun/pomodoro-promise/releases/tag/v1.1.0)

---

## 快速开始

```bash
node server/index.js
```

启动后终端会打印访问地址（默认 <http://localhost:3017/>），浏览器打开即可使用。

```bash
npm start     # 等价于 node server/index.js
npm test      # node --test "server/__tests__/*.test.js"，运行全部单元测试
```

**零第三方运行时依赖**：`package.json` 没有 `dependencies`，后端只用 Node 标准库（`node:http` / `node:fs`），前端是原生 HTML/CSS/JS。

---

## 配置项

监听地址与端口都是环境变量，**没有硬编码**（为后续 Android 客户端远程访问预留）：

| 变量 | 默认值 | 说明 |
|---|---|---|
| `PP_HOST` | `localhost` | 监听地址。局域网访问用 `PP_HOST=0.0.0.0` |
| `PP_PORT` | `3017` | 监听端口 |
| `PP_DATA_FILE` | `data/state.json` | 数据文件路径 |
| `PP_TOKEN` | （空） | 访问令牌。非空时 `/api/*` 必须带 `Authorization: Bearer <token>`，否则 `401`；静态资源不鉴权。为空时行为完全不变 |

---

## 局域网 + 手机访问（安卓客户端）

安卓端内置完整规则引擎与本地存储，**单机离线即可完整使用**；需要与 Windows 端互通时走对称局域网同步。

### 1. 电脑端（Windows）

启动 Windows 客户端，保持「设置 → 局域网同步」开启监听（默认端口 `3017`，可改端口或设置配对令牌），设置页会显示本机同步地址。

### 2. 安卓端填什么

打开安卓端「设置」页：

| 字段 | 填什么 |
|---|---|
| 电脑端地址 | 电脑在局域网里的地址，例如 `http://192.168.1.100:3017`（与电脑端设置页显示一致）。**不能用 localhost**（手机的 localhost 指的是手机自己） |
| 配对令牌 | 与电脑端「设置 → 局域网同步」里的配对令牌一致；电脑端未设置时可留空 |

点「保存同步设置」，再点「立即同步」即可双向合并。合并按对称字段级 LWW 裁决，删除通过墓碑同步到对端；两端各自保存完整数据，任一端离线都不影响本机使用。

> 旧 Node 服务端（`server/` + Web 端）在阶段4移除；当前阶段仅保留用于 golden 夹具生成与历史验证。

---

## 安卓客户端

源码在 `android/`，**Java + XML 视图**（不用 Kotlin / Compose）。

| 项 | 值 |
|---|---|
| 包名 | `com.xy.promisepromise` |
| Gradle / AGP | 9.8.0 / 9.3.0 |
| compileSdk / minSdk / targetSdk | 37 / 30 / 37 |
| 第三方依赖 | **零新增**（只用 appcompat / material / constraintlayout / recyclerview / cardview / fragment + junit 测试） |
| HTTP / JSON | `java.net.HttpURLConnection` / 自研纯 Java JSON 解析器（零依赖，生产与单测共用） |
| 数据与同步 | 本地规则引擎 + `SharedPreferences` 本地状态 + 对等同步账本（字段级时间戳/墓碑），离线独立可用 |

### 构建

```powershell
cd android
.\gradlew.bat assembleDebug      # 产出 app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat test                # JVM 单元测试（JSON / slots / 本地引擎 + golden 夹具 / 对称合并 / 账本 / 对等同步）
```

APK 是构建产物，不入库（根 `.gitignore` 已忽略 `*.apk`）；
`android/local.properties` 记录本机 SDK 路径，同样不入库。

---

## 目录结构

```
index.html                前端入口（单页，四视图切换）
server/
  index.js                HTTP 服务入口 + 路由分发
  config.js               端口、监听地址、数据文件路径（配置项）
  store.js                状态读写 + 原子写（临时文件 + rename）
  domain/
    rules.js              领域规则（原子性 / 预估 / 计数口径）
    stats.js              统计计算（鼓-缓冲区-绳子等）
    timer.js              番茄钟计时状态机（含惰性结算）
  api/                    各业务路由
  __tests__/              node:test 单元测试
public/
  styles.css              番茄红 + 米白纸感主题
  js/                     前端脚本（传统 <script> 顺序加载，全挂 PP 命名空间）
    util.js api.js state.js symbols.js sound.js timer.js app.js
    views/today.js list.js review.js settings.js
data/state.json           运行时生成，不入版本库
docs/SPEC.md              硬规范（用户拥有）
docs/PLAN/                执行计划
android/                   安卓客户端工程（Java + XML 视图，零新增第三方依赖）
```

---

## 架构要点

### 规则在服务端

原子性、预估规则、计数口径、统计计算全部在后端实现并保证，前端只做渲染与交互。
每次写操作返回**完整新状态**，前端整体重渲染。后续原生 Android 客户端复用同一套 REST API 即可得到完全一致的行为。

### 番茄钟由后端计时

服务端记录 `startedAt` / `endsAt`，前端轮询 `/api/timer/state` 对齐。
**关闭浏览器再打开、换设备访问，计时状态依然正确。**

### 惰性结算

若前端未调用 `/api/timer/ack`（例如直接关掉页面），服务端会在**任何读请求**时按 `endsAt` 自动判定该钟已走完并完成结算（含分桶计数与画 X），保证番茄钟永不漏计。

### 原子写

先写 `state.json.tmp`，再 `rename` 覆盖，避免断电或崩溃写坏文件。

---

## 规则与原书出处对照

| 规则 | 含义 | 原书出处 |
|---|---|---|
| R1 | **原子性**：番茄钟被打断即作废，不计入任何统计 | 第 4 章 |
| R2 | **单活动专注**：一个番茄钟内不切换活动 | 第 3 章 |
| R3 | **不中途休息**：半截钟不计入统计 | 第 3、4 章 |
| R4 | **计数口径**：不同长度的钟分桶统计，不合并比较 | 第 5、6 章 |
| R5 | **预估单位**：只能是整数个番茄钟，`<1` 记 0，`>7` 提示拆分 | 第 5 章 |
| R6 | **重估序列**：方格 → 圆圈 → 三角形 → 提示拆分 | 第 5 章 |
| R7 | **内部中断标记**：撇号 `'` + 事项落「计划外紧急」 | 第 4 章 |
| R8 | **外部中断标记**：减号 `-` + 同样落库 | 第 4 章 |
| R9 | **中断不打断计时**：只做标记，当前钟继续跑 | 第 4 章 |
| R10 | **承诺制**：今日待办由用户从活动清单挑选，超产能给软提示 | 第 3、5 章 |
| R11 | **每日回顾四步**：跟踪 → 记录 → 处理 → 可视化 | 第 2、3 章 |
| R12 | **记录表字段**：日期 / 番茄钟数 / 预估误差 / 重估次数 | 第 5 章 |
| R13 | **鼓-缓冲区-绳子**：日均产能、清单预估蓄水池、过剩/萧条告警 | 第 5 章 |
| R14 | **当下清单是二进制的**：任一时刻只有一个当前活动 | 第 3 章 |
| R15 | **响应式可用**：移动端视口下可完成全部核心操作 | — |

### 符号系统

| 符号 | 含义 | 位置 |
|---|---|---|
| `□` | 预估格 | 今日待办每条活动标题右侧 |
| `□` 内红 `Ｘ` | 完成一个番茄钟 | 同上 |
| `○` 内 `Ｘ` | 二次预估 | 方格右侧 |
| `△` 内 `Ｘ` | 三次预估 | 圆圈右侧 |
| `'` | 内部中断 | 当前活动标题右侧 |
| `-` | 外部中断 | 当前活动标题右侧 |
| `U` | 计划外（Unplanned） | 活动清单条目前 |
| 整行划掉 | 活动已完成 | 今日待办 |

### 预估误差的符号

> **预估误差 = 预留方格总数 − 实际消耗番茄钟数**

- 正数 = 高估（少用了几格）
- 负数 = 低估（多用了几格）
- 例：预估 3 格，实际用了 5 格 → 误差 = 3 − 5 = **−2**

口径依原书：误差只按**原始方格**与**实际消耗**计算，重估（圆圈/三角形）单独计入「重估次数」列。

### 鼓-缓冲区-绳子

- **鼓** = 最近 **6 个已完成自然日（不含当日）**的标准长度番茄钟**日均值**（历史不足 6 天用现有天数平均，无历史时退回当日值）
- **缓冲区** = 活动清单中**未完成活动**的预估番茄数总和
- **目标缓冲区** = 鼓 × `bufferDays`
- 实际 > 目标 → **过剩**告警；实际 < 目标 → **萧条**告警

---

## 使用建议

1. **早晨**：到「清单」写下今天可能要做的事（只写完成后的状态），右侧填预估番茄钟数；勾选几项提交为今日承诺。
2. **开始**：在「今日」点一条设为当前活动，点「开始番茄钟」。**一个钟内只做这一件事。**
3. **中断**：内部念头来了 → 记下来画撇号；别人打断 → 记下来画减号。**钟继续跑。**
4. **响铃**：画 X，休息 3~5 分钟。每 4 个钟安排一次长休息。
5. **傍晚**：「回顾」页走完四步，记录表与鼓-缓冲区-绳子仪表自动更新。

快捷键：`空格` 开始/暂停计时，`Esc` 放弃当前钟（需二次确认）。

---

## 关于时长

原书明说「25 分钟」**没有科学依据**，不存在四海皆准的最佳长度。因此时长做成可配置项。

**不同长度的番茄钟分桶统计、不合并比较**（R4）：40 分钟的事务钟进 `pomodorosByMinutes["40"]`，不混进标准长度桶。
换档后请重新积累基线 —— 原书建议同一长度至少保持两周。

---

## 测试

```bash
npm test
```

覆盖 R1（原子性）、R6（重估序列）、R12（预估误差符号）、R13（鼓-缓冲区-绳子）等核心规则，
以及完整 HTTP 契约与持久化（原子写、重启后数据保留）。
---

## 三端架构图

```mermaid
flowchart LR
    subgraph Clients["客户端（各自可离线）"]
        A["安卓端 · Java + XML<br/>UI / 本地缓存 / 待推送队列<br/>前台服务后台响铃"]
        W["Windows 端 · .NET 10 + WPF<br/>自带 R1~R15 规则实现<br/>悬浮便签 + 托盘 + 同步客户端"]
        P["Web 端 · 原生 HTML/CSS/JS<br/>零依赖"]
    end

    S["Node 服务端（同步中枢 · 唯一真源）<br/>domain/rules.js R1~R15<br/>sync/ 字段级 LWW<br/>26 个 REST 端点"]
    D[("server/data/state.json<br/>原子写 + 损坏备份")]

    A -- "REST /api/**" --> S
    W -- "REST /api/** + /api/sync/*" --> S
    P -- "REST /api/**" --> S
    S <--> D
    S -- "GET /api/sync/changes?since=rev（≤10s 主动拉取）" --> A
    S -- "GET /api/sync/changes?since=rev（≤10s 主动拉取）" --> W
```

> 上文的「目录结构」小节写于只有 Web + 安卓的阶段；**Windows 端**在 `windows/`，
> 同步中枢在 `server/sync/`，完整结构见 [docs/PLAN/PLAN-5.md](docs/PLAN/PLAN-5.md) 的文件清单。

---

## Windows 客户端

源码在 `windows/`，**.NET 10 + WPF + C#**，**离线自包含**（自带完整 R1~R15 规则实现）。

| 项 | 值 |
|---|---|
| 运行时 | .NET 10（`net10.0-windows`） |
| 依赖白名单 | `AvalonEdit` + `Hardcodet.NotifyIcon.Wpf`（SPEC §13.2），**零新增** |
| 形态 | 主面板（左侧导航 + 内容区 + 顶栏 + 状态栏）+ 悬浮便签 + 托盘常驻 |
| 悬浮便签 | 可拖动、贴边折叠为胶囊、悬停预览、**背景不透明**（半透明会透出桌面图标，隐私问题） |
| 同步 | 对等局域网同步监听（默认 3017 端口，可关闭）；两端各自独立离线使用，手机端发起同步 |
| 状态文件 | `%APPDATA%\PomodoroPromise\state.json`（原子写 + 损坏备份），唯一扩展 `today.notes` |
| 同步账本 | 独立 sidecar `%APPDATA%\PomodoroPromise\peer.json`（字段级时间戳 + 墓碑，不写进 `state.json`） |

### 构建

```powershell
cd windows
dotnet build PomodoroPromise.sln -c Release
dotnet test PomodoroPromise.sln -c Release          # 42 个 xunit
dotnet publish src/PomodoroPromise.App -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true
```

---

## 同步机制（双端本地优先 + 对称局域网同步）

> 阶段2 起 Windows 端已切换为对等局域网同步：本机监听 + 字段级时间戳/墓碑 + 对称合并；
> 阶段3 起安卓端也已切换为对等同步客户端（设置页填电脑端地址与配对令牌，点「立即同步」发起合并，
> 本机账本存 `SharedPreferences` 的 `peer_ledger` 键）；旧 Node 服务端与 Web 端在阶段4移除。

对等同步协议（最小 HTTP/1.1，`TcpListener` 实现，无新增依赖）：

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/peer/ping` | 连通性/协议探测：`{ ok:true, app:"pomodoro-promise", protocol:1 }` |
| POST | `/api/peer/sync` | 请求 `{ snapshot: { path: envelope } }`，返回 `{ ok:true, protocol:1, snapshot: { path: 合并后 envelope } }` |

- **无权威端**：两端各自保存完整数据与账本；同步时双方快照按路径并集执行同一套**对称字段级 LWW**
  （`fieldUpdatedAt` 更晚者胜；相等时按 canonical JSON 字典序决胜），交换律与幂等性由
  `fixtures/golden/{merge-vectors,snapshot-vectors}.json` 冻结并由 Windows 单测回放。
- **墓碑**：删除实体不会直接消失，而是在账本写墓碑 `{ value:null, updatedAt, fieldUpdatedAt:{} }`，
  保证删除能传播到对端；删除活动还会确定性清理 `today/committed/<id>` 与 `today/currentActivityId`。
- **本地独立**：未连接/未监听时两端照常离线使用；Windows 默认监听 3017 端口，可在「设置 → 局域网同步」
  修改端口、配对令牌（可选，Bearer 校验）或关闭监听。
- **安卓端账本**：与 Windows 同口径的实现（`SymmetricMerge` / `SyncEntities` / `PeerLedger`）；本地写入经
  `LocalEngine` 自动打戳与写墓碑，同步合并后整体替换账本且不重戳，并保留本机计时器状态与 `today.notes`。
- **手机发起**：安卓 `PeerSyncClient` 调 `POST /api/peer/sync`，合并网络请求在本地状态锁外执行；
  401 等配对错误直接提示，收发的快照信封与 Windows 端一致。
- **时钟提示**：LWW 以本机时钟为准，两端系统时间应保持大致准确；同一毫秒连续写入由本地时间戳单调递增兜底。

---

## 视觉与无障碍（SPEC §15）

三端共用一套色板（以 Web `public/styles.css` 为基准），深浅两套：

| token | 浅色 | 深色 | 用途 |
|---|---|---|---|
| tomato | `#E4572E` | `#FF6B45` | 非文字标记（进度环 / 图标 / 圆点） |
| tomato-dark | `#C4431F` | `#E25630` | 浅色主题主按钮底色 |
| on-primary | `#FFFFFF` | `#1C1A17` | 主按钮文字 |
| paper / card | `#F7F3EC` / `#FFFDF9` | `#1C1A17` / `#232120` | 页面底 / 卡片底 |
| ink / muted | `#33302C` / `#736A60` | `#F2EEE7` / `#A39B90` | 正文 / 次要文字 |
| line / line-strong | `#E3DCD1` / `#8A7F71` | `#3A3733` / `#7A7368` | 装饰分隔 / 交互控件边框 |
| ok / warn / danger | `#3F7D58` / `#B26A1F` / `#C0392B` | `#5DA97A` / `#E0A24A` / `#FF6B5E` | 状态标记（danger 可作文字） |

- 深色主题：安卓 `DayNight`（`values-night/colors.xml`，`forceDarkAllowed=false`）；
  Windows 浅 / 深两套 ResourceDictionary + 设置页三选一（浅色 / 深色 / 跟随系统，默认跟随系统，
  **运行时用 `DynamicResource` 切换，StaticResource 会切不动**）。
- 对比度是**实测**的，不是目测：`node tools/contrast-check.js` 直接读色板算 WCAG 比值，
  正文 / 次要文字 / 按钮文字 ≥ 4.5:1，非文字标记 ≥ 3:1（明细见 SPEC §15.7）。
- 空状态：四个页面都有**自绘矢量图标 + 引导语 + 可用的主行动按钮**（不引图片资源、不加依赖）。
- 动效：环形进度 `ValueAnimator` 平滑插值、列表项 stagger 进场、切页 120ms 淡入、
  便签展开/折叠 180ms `CubicEase`；**尊重系统「移除动画」开关**。
- 无障碍：图标 / 自绘控件补 `contentDescription`，自绘控件朗读语义
  （「剩余 12 分 30 秒」「已完成 3 个番茄钟，还剩 2 格」）；Windows 端 AutomationProperties +
  键盘可达 + 焦点可见。

---

## 构建与验证命令（全量）

| 目标 | 命令 | 现状 |
|---|---|---|
| 服务端单测 | `cd server && node --test "__tests__/*.test.js"` | 74 个 |
| 安卓 JVM 单测 | `cd android && .\gradlew.bat --offline :app:testDebugUnitTest` | 10 个测试类（52 例，含 68 个 golden 业务用例回放、25 条对称信封合并向量、4 条快照合并向量、账本与对等协议回环） |
| 安卓 debug APK | `cd android && .\gradlew.bat --offline :app:assembleDebug` | — |
| 安卓签名 release APK | `cd android && .\gradlew.bat --offline :app:assembleRelease` | 凭证在 `local.properties`（不入库） |
| Windows 构建 | `dotnet build windows/PomodoroPromise.sln -c Release` | — |
| Windows 单测 | `dotnet test windows/PomodoroPromise.sln -c Release` | 52 个（Domain 35 + App 17） |
| 双实现 parity | `powershell -ExecutionPolicy Bypass -File windows/tools/parity/parity.ps1` | 64 个用例 |
| WCAG 对比度实测 | `node tools/contrast-check.js` | 18 行对照表 + 三端 token 对齐检查 |
| 安卓 UI 自动化 | `powershell -ExecutionPolicy Bypass -File android/tools/verify/ui-test.ps1` | 报告见 `android/tools/verify/reports/` |

CI：`.github/workflows/ci.yml`（server / parity / android / windows / visual 五个 job）。**2026-12-11 已在 GitHub Actions 真实 runner 上实跑全绿**（[run 48772786008](https://github.com/summer123sun/pomodoro-promise/actions/runs/48772786008)）。

> **最新全绿 run**：当前 HEAD `8b479f8` 对应 [run 48773832962](https://github.com/summer123sun/pomodoro-promise/actions/runs/48773832962)（**5 个 job 全部 success**；产物 `pomodoro-promise-debug-apk` 4,639,342 B、`pomodoro-promise-windows-release` 70,321,521 B）。上文的 run 48772786008 保留为历史证据。

CI 产物可在 Actions 页直接下载：`pomodoro-promise-debug-apk`（debug APK）与 `pomodoro-promise-windows-release`（自包含单文件 exe）。

---

## 界面预览

| Android 今日 | Android 清单 | Android 回顾 | Android 设置 |
|---|---|---|---|
| ![](docs/images/android-today-light.png) | ![](docs/images/android-list-light.png) | ![](docs/images/android-review-light.png) | ![](docs/images/android-settings-light.png) |

| Windows 主界面 | Windows 深色 | 贴边药丸胶囊 | 悬停预览卡 |
|---|---|---|---|
| ![](docs/images/windows-light.png) | ![](docs/images/windows-dark.png) | ![](docs/images/windows-capsule.png) | ![](docs/images/windows-preview-card.png) |

## 可安装包

GitHub Release [`v1.1.0`](https://github.com/summer123sun/pomodoro-promise/releases/tag/v1.1.0) 提供两个附件，组员可直接下载安装：

| 附件 | 平台 | 说明 |
|---|---|---|
| `PomodoroPromise-1.1.0-release.apk` | Android（minSdk 30 / targetSdk 37） | 已签名（v1+v2+v3），证书不变，可覆盖安装 |
| `PomodoroPromise-1.1.0.exe` | Windows x64 | 自包含单文件，双击即用，无需安装 .NET 运行时 |

---
## 文档索引

| 文档 | 内容 |
|---|---|
| [docs/SPEC.md](docs/SPEC.md) | 硬规范：§0~§14 历史阶段 + §15 视觉与无障碍规范 + §16 契约补记 + §17 桌面端形态升级 |
| [docs/PLAN/PLAN-5.md](docs/PLAN/PLAN-5.md) | 本批执行计划（WS-0 / 4A / 4B / 4C / 5）与验收清单 |
| [docs/USER-MANUAL.md](docs/USER-MANUAL.md) | 使用手册：三端安装、局域网同步配置、日常流程、常见问题与已知限制 |
| [docs/DEMO.md](docs/DEMO.md) | 5 分钟答辩演示脚本（操作路径 + 预期现象 + 规则编号） |
| [docs/RELEASE-NOTES.md](docs/RELEASE-NOTES.md) | 版本与产物记录 |
| [android/tools/verify/reports/ui-test-report.md](android/tools/verify/reports/ui-test-report.md) | 安卓 UI 自动化测试报告（PASS/FAIL 逐条） |

