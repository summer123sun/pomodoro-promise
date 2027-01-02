# 番茄承诺 · Pomodoro Promise

把 Staffan Nöteberg《番茄工作法图解》的番茄工作法做成一个**真正能跑起来**的应用。

> 核心机制：25 分钟不可分割的时间盒（原子性）+ 三张纸 + 一个计时器 + 每日回顾（PDCA）。

[![CI](https://github.com/summer123sun/pomodoro-promise/actions/workflows/ci.yml/badge.svg)](https://github.com/summer123sun/pomodoro-promise/actions/workflows/ci.yml) [![Release](https://img.shields.io/github/v/release/summer123sun/pomodoro-promise)](https://github.com/summer123sun/pomodoro-promise/releases)

---

## 架构：双端本地优先 + 对称局域网同步

**两端各自内置完整 R1~R15 规则引擎与本地存储，都能完全离线独立使用**；需要互通时通过局域网做**对称字段级同步**（字段级 LWW + 删除墓碑，无权威端）。

```mermaid
flowchart LR
    subgraph W["Windows 端 · .NET 10 / WPF / C#"]
        W1["本地规则引擎 R1~R15"]
        W2["本地状态 state.json + 账本 peer.json"]
        W3["主面板 + 悬浮便签 + 托盘"]
        W4["局域网监听 :3017（可改/可关）"]
    end

    subgraph A["Android 端 · Java + XML"]
        A1["本地规则引擎 R1~R15"]
        A2["SharedPreferences 本地状态 + 账本"]
        A3["底部四页 + 后台响铃"]
        A4["同步客户端（发起方）"]
    end

    A4 -- "POST /api/peer/sync\n{ snapshot: { path: envelope } }" --> W4
    W4 -- "返回合并后快照" --> A4
    W1 --- W2
    A1 --- A2
```

- 阶段4 已移除旧 Node 服务端（`server/`）、Web 端（`public/`、`index.html`、`package.json`）、双实现 parity 与夹具生成脚本（`tools/golden/`）。
- `fixtures/golden/` 作为双端共享的静态契约保留，由两端单测共同回放，不再依赖 Node/服务端运行。
- 不新增运行时依赖：Android 零新增（自研纯 Java JSON + `HttpURLConnection`）；Windows 依赖白名单仍为 `AvalonEdit` + `Hardcodet.NotifyIcon.Wpf`。

---

## 快速开始

**Windows**：双击 `PomodoroPromise.exe` 即可（自包含单文件，无需安装 .NET 运行时）；默认完全离线可用。

**Android**：安装 APK 即可单机离线使用（Android 11 / API 30 及以上）。

两端都内置完整规则与数据，不安装或不开同步都不影响使用。

### 从源码构建

```powershell
# Windows（需要 .NET 10 SDK；发布产物运行不需要 .NET）
cd windows
dotnet build PomodoroPromise.sln -c Release
dotnet publish src\PomodoroPromise.App\PomodoroPromise.App.csproj -c Release
# 产物：windows\src\PomodoroPromise.App\bin\Release\net10.0-windows\win-x64\publish\PomodoroPromise.exe

# Android（需要 JDK 25 + Android SDK；本机 SDK 路径写在 android/local.properties，不入库）
cd android
.\gradlew.bat --offline :app:testDebugUnitTest   # JVM 单测（19 个测试类 / 123 例）
.\gradlew.bat --offline :app:assembleDebug       # 产出 app\build\outputs\apk\debug\app-debug.apk
.\gradlew.bat --offline :app:assembleRelease     # 签名发布包（凭证在 local.properties，不入库）
```

> 仓库不再需要 Node 运行时；仅 `node tools/contrast-check.js`（对比度实测）用 Node 执行。

---

## 局域网同步配置（手机 ↔ 电脑，对等双向）

### 1. 电脑端（Windows）

启动 Windows 客户端，打开「设置 → 局域网同步」：

| 项 | 说明 |
|---|---|
| 开启监听 | 默认开启，监听默认端口 `3017`，可改端口或关闭；**未设配对令牌时不会开启监听** |
| 配对令牌 | **必填**；留空则拒绝开启监听（不开启任何写入口），填写后手机需带同一令牌 |
| 本机同步地址 | 设置页会显示实际绑定的局域网地址（如 `http://192.168.1.100:3017`） |
| 监听范围 | 只绑定本机私有网段地址（10/8、172.16-31/12、192.168/16），不绑 0.0.0.0 全网卡；没有私有网段时拒绝开启并提示 |

端口被占用或改了端口后点保存即可重启监听；Windows 防火墙需放行该端口（首次监听时系统可能弹出提示，选择允许）。

### 2. 安卓端填什么

打开安卓端「设置 → 局域网同步」子页：

| 字段 | 填什么 |
|---|---|
| 电脑端地址 | 电脑在局域网里的地址，例如 `http://192.168.1.100:3017`（与电脑端设置页显示一致）。**不能用 localhost**（手机的 localhost 指的是手机自己） |
| 配对令牌 | **必填**，与电脑端「设置 → 局域网同步」里的配对令牌一致；电脑端没设令牌时不会开启监听，也就无从同步 |

点「保存同步设置」，再点「立即同步」即可双向合并。状态条显示电脑端地址与上次同步时间；未配置地址时应用处于本地模式，全部功能照常离线可用。

### 3. 对等同步协议

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/peer/ping` | 连通性/协议探测：`{ ok:true, app:"pomodoro-promise", protocol:1 }` |
| POST | `/api/peer/sync` | 请求 `{ snapshot: { path: envelope } }`；响应 `{ ok:true, protocol:1, snapshot: { path: 合并后 envelope } }` |

- **无权威端**：两端各自保存完整数据与账本；同步时双方快照按路径并集执行同一套**对称字段级 LWW**
  （`fieldUpdatedAt` 更晚者胜；相等时按 canonical JSON 字典序决胜），交换律与幂等性由
  `fixtures/golden/{merge-vectors,snapshot-vectors}.json` 冻结并由两端单测回放。
- **墓碑**：删除实体不会直接消失，而是在账本写墓碑 `{ value:null, updatedAt, fieldUpdatedAt:{} }`，
  保证删除能传播到对端；删除活动还会确定性清理 `today/committed/<id>` 与 `today/currentActivityId`。
- **本地独立**：未连接/未监听时两端照常离线使用；配对令牌**必填**且失败关闭（令牌为空或错误一律 401，绝不因为「没配令牌」就放行写路径），401 时安卓端提示核对配对令牌。`/api/peer/ping` 仍免鉴权（同网段主机可探测到实例存在，写路径已受保护）。
- **两端账本**：Windows 账本为独立 sidecar `%APPDATA%\PomodoroPromise\peer.json`；Android 账本存
  `SharedPreferences` 的 `peer_ledger` 键。本地写入只给变化字段打时间戳，同一毫秒连续写入/时钟回拨单调递增；
  合并写回整体替换账本且不重新打戳，并保留本机计时器状态与 `today.notes`。
- **手机发起**：安卓 `PeerSyncClient` 调 `POST /api/peer/sync`，网络请求在本地状态锁外执行；
  合并后统一在主线程刷新界面并提示「已与电脑端同步」。
- **时钟提示**：LWW 以本机时钟为准，两端系统时间应保持大致准确。

---

## 安卓客户端

源码在 `android/`，**Java + XML 视图**（不用 Kotlin / Compose）。

| 项 | 值 |
|---|---|
| 包名 | `com.xy.promisepromise` |
| 版本 | `1.3.0`（versionCode 5） |
| Gradle / AGP | 9.8.0 / 9.3.0 |
| compileSdk / minSdk / targetSdk | 37 / 30 / 37 |
| 第三方依赖 | **零新增**（只用 appcompat / material / constraintlayout / recyclerview / cardview / fragment + junit 测试） |
| HTTP / JSON | `java.net.HttpURLConnection` / 自研纯 Java JSON 解析器（零依赖，生产与单测共用） |
| 规则与数据 | 本地规则引擎（R1~R15）+ `SharedPreferences` 本地状态 + 对等同步账本（字段级时间戳/墓碑），离线独立可用 |
| 本地多档案 | 一台设备可建多个档案，各自独立保存清单 / 计时 / 回顾与同步账本（按档案分区）；档案索引在独立 `SharedPreferences` `pomodoro_promise_account`，不上传、不进状态文件与同步账本；账号页可新建 / 切换 / 改名 |
| 首次启动引导 | 五屏分步引导：每屏一个示例按钮 + 旁注说明 + 「下一步」+ 进度点（写下承诺 / 开始专注 / 回顾四步 / 档案与 AI 复盘 / 建立你的档案），可跳过；账号页可「重看新手引导」 |
| 清单 | 卡片式清单页：**系统自动安排**今天做什么——只留「今天」一块（计划外 / 期限已到，含逾期），显示顺序按期限先后、预估由小到大，已完成的留在今天板块里划线弱化并沉到末尾；未到期的活动去「全部任务」里安排（改期限到今天即自动进今天）；没有「提交今日承诺」与人工勾选，完成由计时页驱动、清单页自动更新；计时空闲时系统自动把最该做的一条设为当前任务；顶部可左右滑动的日期条点某一天就地看那天的任务；任务卡为分类 chip / 期限 / 番茄胶囊，点行编辑，长按设为当前任务，⋮ 删除（二次确认） |
| 数据 | 设置 → 数据：导出本机数据（`pomodoro-promise-android-<日期>.json`，与 Windows `state.json` 同构）/ 导入覆盖（二次确认）；账号页可「重置本地数据」（**只清当前档案**，保留账号与同步设置） |
| 回顾 | 依《番茄工作法图解》的每日回顾流程排成六段：回顾日 → 今天的承诺（只读推导的计划）→ 今天的实况（跟踪 / 记录 / 处理 / 可视化四步 + 预估 vs 实际）→ 明天的改进（评估 + 今日收获 / 明日改进笔记）→ 长期基线 → 翻到别的日子（月历 + 每日记录） |
| 总结 · 成就 | 回顾页底部入口卡「年度总结 · 成就」→ 独立页面两段：**总结**（年 / 月切换、概览数字、趋势柱状图、一句话小结、AI 文字总结）与**成就**（27 枚徽章按起步 / 稳进 / 里程碑三层分组，已解锁显示回溯出的历史解锁日期，未解锁显示进度）。徽章进度从历史记录现算，零存储零同步 |
| 铃声 | 设置 → 计时设置 → 铃声：拉起系统铃声选择器挑到点提示音（可从「添加声音文件」导入本地音频）；选中即复制到本机私有目录，播放与显示不依赖媒体库授权；存本机扩展元数据，不参与同步 |
| AI 复盘 | 设置 → AI 分析设置：填接口地址 / 模型 / API Key（只存本机、不参与同步）→ 回顾页「生成复盘」，按四段式输出并**按档案保存**；仅发送近 7 日统计摘要，不发送记录原文 | 
| 同步 | 设置 → 局域网同步填电脑端地址与配对令牌后点「立即同步」；**只同步当前档案**的数据与账本；对端地址为 `http://<电脑局域网IP>:3017` |

APK 是构建产物，不入库（根 `.gitignore` 已忽略 `*.apk`）。

---

## Windows 客户端

源码在 `windows/`，**.NET 10 + WPF + C#**，**离线自包含**（自带完整 R1~R15 规则实现）。

| 项 | 值 |
|---|---|
| 版本 | `1.3.0` |
| 运行时 | .NET 10（`net10.0-windows`） |
| 依赖白名单 | `AvalonEdit` + `Hardcodet.NotifyIcon.Wpf`（SPEC §13.2），**零新增** |
| 形态 | 主面板（左侧导航 + 内容区 + 顶栏 + 状态栏）+ 悬浮便签 + 托盘常驻 |
| 悬浮便签 | 可拖动、贴边折叠为胶囊、悬停预览、**背景不透明**（半透明会透出桌面图标，隐私问题） |
| 同步 | 对等局域网同步监听（默认 3017 端口，可改可关）；**令牌必填**、**只绑私有网段**；两端各自独立离线使用，手机端发起同步 |
| 状态文件 | `%APPDATA%\PomodoroPromise\state.json`（原子写 + 损坏备份），唯一扩展 `today.notes` |
| 同步账本 | 独立 sidecar `%APPDATA%\PomodoroPromise\peer.json`（字段级时间戳 + 墓碑 + 监听配置，不写进 `state.json`） |

数据目录可用环境变量 `PP_DATA_FILE` 覆盖，账本路径可用 `PP_PEER_FILE` 覆盖，便于自动化验证用隔离数据文件。

**换机与备份**：安卓端保留系统备份（`allowBackup=true`），但用备份规则排除两样密钥级文件——AI 接口 Key（`pomodoro_promise_ai`）与对等同步配对令牌（`pomodoro_promise_peer`）；清单、记录、每日反思等业务状态照常随备份迁移，换机后需要重新填一次 API Key 与配对令牌。电脑端状态在 `%APPDATA%\PomodoroPromise\`，其中 `state.json` 是唯一业务真源、`peer.json` 是同步账本（两者都应随换机一起带走）。

---

## 目录结构

```
android/                   安卓客户端工程（Java + XML 视图，零新增第三方依赖）
  app/src/main/java/com/xy/promisepromise/
    engine/                本地 R1~R15 规则引擎（Rules / Stats / TimerEngine）
    local/                 本地存储、账本与业务端点（LocalStore / LocalEngine / LocalEndpoints）
    sync/                  对称合并、实体适配、账本与对等同步客户端（SymmetricMerge / SyncEntities / PeerLedger / PeerSyncClient）
    ui/                    今日 / 清单 / 回顾 / 设置四页与控制器
  app/src/test/            JVM 单测（golden 夹具回放 / 对称合并 / 账本 / 对等协议 / 本地引擎）
windows/
  src/PomodoroPromise.Domain/   纯领域层（规则/统计/计时/原子写存储/对等账本/对称合并/局域网监听端点）
  src/PomodoroPromise.App/      WPF 主程序 + 托盘 + 悬浮便签
  tests/                        xunit 单测（Domain 35 + App 17）
  tools/verify/                 真实窗口 UI 自动化与截图脚本
  tools/IconGen/                程序化生成 app.ico
fixtures/golden/           双端共享 golden 夹具（静态契约）
docs/                      硬规范 SPEC / PLAN / LIFECYCLE / 使用手册 / 演示脚本 / 版本记录
tools/contrast-check.js    WCAG 对比度实测（读取两端色板）
```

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

1. **早晨**：到「清单」写下今天可能要做的事（只写完成后的状态），右侧填预估番茄钟数；哪几件算今天，由系统按期限与「计划外」自动安排，不必手动提交。
2. **开始**：在「今日」点一条设为当前活动，点「开始番茄钟」。**一个钟内只做这一件事。**
3. **中断**：内部念头来了 → 记下来画撇号；别人打断 → 记下来画减号。**钟继续跑。**
4. **响铃**：画 X，休息 3~5 分钟。每 4 个钟安排一次长休息。
5. **傍晚**：「回顾」页走完四步，记录表与鼓-缓冲区-绳子仪表自动更新。

Windows 快捷键：`空格` 开始/暂停计时，`Esc` 放弃当前钟（需二次确认）。

---

## 关于时长

原书明说「25 分钟」**没有科学依据**，不存在四海皆准的最佳长度。因此时长做成可配置项。

**不同长度的番茄钟分桶统计、不合并比较**（R4）：40 分钟的事务钟进 `pomodorosByMinutes["40"]`，不混进标准长度桶。
换档后请重新积累基线 —— 原书建议同一长度至少保持两周。

---

## 视觉与无障碍（SPEC §15）

**两端同一套色板（见 SPEC §19）**（Android `values/colors.xml` 与 Windows `Theme/Colors.xaml`），**只有浅色一套**（本项目不做深色模式）：

| token | 取值（浅色一套） | 用途 |
|---|---|---|
| tomato | `#E76F51` | 非文字标记（进度弧 / 图标 / 圆点 / 选中态） |
| tomato-dark | `#C95D48` | 主按钮底色 |
| on-primary | `#FFFFFF` | 主按钮文字 |
| paper / card | `#F7F3ED` / `#FFFFFF` | 页面底 / 卡片底 |
| ink / muted-ink | `#292724` / `#726D66` | 正文 / 次要文字 |
| line / line-strong | `#ECE5DB` / `#938A7E` | 装饰分隔 / 交互控件边框 |
| ok / warn / danger | `#6D9B78` / `#E6A15D` / `#B8432E` | 状态标记（danger 可作文字） |
| indigo / stat-text | `#7887C8` / `#5E5A8F` | 统计数字与冷调强调 |

- **只有浅色一套**：本项目明确不做深色模式 —— 安卓 `res/values-night/` 与 Windows `Theme/Colors.Dark.xaml` 已整体移除，主题固定浅色，系统切深色时应用仍用浅色板、系统栏图标恒为深色色（近白背景上才看得见）；
- 玻璃材质（2026-12-30 起）：卡片为**半透明暖白玻璃**（填充白 α 92~80、顶部白色高光、1px 半透明白亮边、多层低 α 柔影），底层做**真背板模糊**（整页一次渲染背景后模糊，卡片按圆角裁切采样），背景色与植物装饰可透过玻璃显形；导航栏为**真模糊白玻璃**（半分辨率抓取底栏正后方的一条内容 + GPU 模糊半径 56px + 顶缘 alpha 渐隐，底栏后方的页面内容被**真正虚化**而不是被灰板盖住），**图标与文字紧凑成一个整体**，选中项为珊瑚色图标 + 文字 + 一枚同时包住二者的珊瑚色圆角方块；底栏**取消全部动画**（图标待机摆动 / 整体浮动 / 按压缩放 / 页面淡入淡出），切页不再闪烁。
- 不做深色模式：安卓父主题固定 `Theme.Material3.Light`（`forceDarkAllowed=false`，不让系统强制反色）；Windows 无主题切换入口（旧的 `pp_theme` 设置键读到也不再换肤）。
- 对比度是**实测**的，不是目测：`node tools/contrast-check.js` 直接读两端色板算 WCAG 比值，
  正文 / 次要文字 / 按钮文字 ≥ 4.5:1，非文字标记 ≥ 3:1（明细见 SPEC §15.7 / §19；当前实测 0 未达标 / 0 token 不一致）。
- 空状态：四个页面都有**自绘矢量图标 + 引导语 + 可用的主行动按钮**（不引图片资源、不加依赖）。
- 动效：环形进度 `ValueAnimator` 平滑插值、列表项 stagger 进场、切页 120ms 淡入、
  便签展开/折叠 180ms `CubicEase`；**尊重系统「移除动画」开关**。
- 无障碍：图标 / 自绘控件补 `contentDescription`，自绘控件朗读语义；Windows 端 AutomationProperties +
  键盘可达 + 焦点可见。

---

## 测试与 CI

| 目标 | 命令 | 现状 |
|---|---|---|
| Android JVM 单测 | `cd android && .\gradlew.bat --offline :app:testDebugUnitTest --rerun-tasks` | 27 个测试类（174 例）：golden 业务用例回放、25 条信封合并向量、4 条快照合并向量、账本与对等协议回环、多档案隔离与迁移、清单筛选、AI 请求与错误映射、分步引导流程、任务顺序与每日回顾笔记、按天归档、回顾日期选择器与五步循环、今日任务自动安排（候选进出承诺表 / 当前活动自动选取 / 展示排序）、回顾承诺口径、导入/重置 |
| Android debug APK | `cd android && .\gradlew.bat --offline :app:assembleDebug` | — |
| Android 签名 release APK | `cd android && .\gradlew.bat --offline :app:assembleRelease` | 凭证在 `local.properties`（不入库） |
| Windows 构建 | `dotnet build windows/PomodoroPromise.sln -c Release` | — |
| Windows 单测 | `dotnet test windows/PomodoroPromise.sln -c Release` | 72 例（Domain 49 + App 23） |
| Windows 发布 | `dotnet publish windows/src/PomodoroPromise.App/PomodoroPromise.App.csproj -c Release` | 自包含单文件 exe（不要开 `PublishTrimmed`） |
| WCAG 对比度实测 | `node tools/contrast-check.js` | 两端 token 对齐检查 + 对比度对照表（不达标即失败） |

CI（`.github/workflows/ci.yml`）为 **4 个 job**：

| job | 内容 |
|---|---|
| `android` | JDK 25 + Android SDK 组件 → JVM 单测（174 例）→ debug APK → 上传 `pomodoro-promise-debug-apk` |
| `windows` | .NET 10 → Release 构建 → xunit 单测（72 例）→ 发布自包含单文件 exe → 上传 `pomodoro-promise-windows-release` |
| `visual` | `node tools/contrast-check.js` 对比度实测（不达标即失败） |
| `release` | 安卓 release 包：仓库 Secrets 签名 + 体积门槛（8,000,000 字节）+ 上传 APK 产物 |

共享 golden 夹具（`fixtures/golden/`）由两端单测共同回放，替代旧「服务端 JS ↔ Windows C# parity」。

---

## 界面预览

| Android 计时 | Android 清单 | Android 回顾 | Android 设置 |
|---|---|---|---|
| ![](docs/images/android-timer-v4.jpg) | ![](docs/images/android-list-v4-glass.jpg) | ![](docs/images/android-review-v4-warm.jpg) | ![](docs/images/android-settings-v4-warm.jpg) |

> 说明：上述安卓截图为 2026-12-29 视觉还原后的实拍（Pixel_6 模拟器，1080×2400，浅色模式）；历史版本截图见 `docs/images/android-*-light.jpg`，引导页与设置子页可用 `node android/tools/verify/theme-shots.js` 复拍。

| Windows 主界面 | 贴边药丸胶囊 | 悬停预览卡 |
|---|---|---|
| ![](docs/images/windows-light.jpg) | ![](docs/images/windows-capsule.jpg) | ![](docs/images/windows-preview-card.jpg) |

---

## 构建产物与发布

- CI Actions 页可直接下载：`pomodoro-promise-debug-apk`（debug APK）与 `pomodoro-promise-windows-release`（自包含单文件 exe）。
- GitHub Release `v1.3.0` 为当前版本（资产：安卓签名 APK + Windows 单文件 exe；v1.3.0 的新功能只在 Android 端）；`v1.2.1` / `v1.2.0` / `v1.1.0` 为历史发布包（发布说明见 [docs/RELEASE-NOTES.md](docs/RELEASE-NOTES.md) §22 / §23 / §24）。
- Android 签名沿用既有 keystore（证书不变，可覆盖安装 v1.1.0）；release 构建凭证只存本机 `android/local.properties`，不入库。

---

## 文档索引

| 文档 | 内容 |
|---|---|
| [docs/SPEC.md](docs/SPEC.md) | 硬规范：§0~§20 历史阶段 + §15 视觉与无障碍规范 + §16 契约补记 + §17 桌面端形态升级 + §18 双端本地优先与对称局域网同步 + §30 多档案数据分区 + §31 AI 复盘接口 + §32 分步引导 |
| [docs/PLAN/PLAN-6.md](docs/PLAN/PLAN-6.md) | 安卓端 UI 精简、本地账号与易上手改造规划与实施记录（仅 Android，已完成） |
| [docs/PLAN/PLAN-21.md](docs/PLAN/PLAN-21.md) | 设备内多档案与数据分区（键规则 / 迁移策略 / 验收结果） |
| [docs/USER-MANUAL.md](docs/USER-MANUAL.md) | 使用手册：两端安装、局域网同步配置、日常流程、常见问题与已知限制 |
| [docs/DEMO.md](docs/DEMO.md) | 5 分钟演示脚本（双端对等同步 + 离线独立 + 回顾与规则） |
| [docs/RELEASE-NOTES.md](docs/RELEASE-NOTES.md) | 版本与产物记录（§1~§23 历史，§24 v1.3.0） |
| [docs/LIFECYCLE/06-stage-gate-verdict-and-remediation-ledger.md](docs/LIFECYCLE/06-stage-gate-verdict-and-remediation-ledger.md) | 生命周期台账与架构迁移记录（§7） |
| [fixtures/golden/README.md](fixtures/golden/README.md) | 双端共享 golden 夹具与对称合并契约 |
| [windows/README.md](windows/README.md) | Windows 端构建、目录、对等监听与验证 |
