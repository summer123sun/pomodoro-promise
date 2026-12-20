# 番茄承诺 · Windows 原生客户端（WPF / .NET 10）

完全离线自包含的 Windows 桌面客户端：**领域规则 R1~R15 在 C# 里实现一份**，单 exe 就能用，
**不依赖 Node 服务端、不依赖网络**。

- 主面板：今日 / 清单 / 回顾 / 设置 四页面板
- 悬浮便签：置顶、可拖动、贴边折叠成胶囊、悬停预览、单击展开
- 托盘常驻：Explorer 重启后图标自动恢复
- 数据：本机 JSON（原子写 + 损坏备份），与服务端状态文件**同构**

规范见仓库 `docs/SPEC.md` §13；执行计划见 `docs/PLAN/PLAN-3.md`。

---

## 1. 环境要求

| 项 | 版本 |
|---|---|
| .NET SDK | 10.0.404（仅构建需要；**运行不需要 .NET 环境**） |
| 运行时 | 目标系统 Windows x64（自包含产物自带运行时） |

## 2. 目录结构

```
windows/
├─ src/
│  ├─ PomodoroPromise.Domain/        net10.0        纯领域层（规则/统计/计时/原子写存储），零 WPF 依赖
│  ├─ PomodoroPromise.App/           net10.0-windows WPF 主程序 + 托盘 + 悬浮便签
│  └─ PomodoroPromise.Parity/        net10.0        双实现比对的 C# 侧 runner
├─ tests/
│  ├─ PomodoroPromise.Domain.Tests/  net10.0 + xunit 35 个用例（规则/golden/对称合并/账本）
│  └─ PomodoroPromise.App.Tests/     net10.0-windows + xunit 17 个用例（对等同步/回环 HTTP）
├─ tools/
│  ├─ parity/    cases.json + parity.js + parity.ps1
│  ├─ verify/    ui-verify.ps1 + capture.ps1 + capture-tray.ps1 + win32.ps1
│  └─ IconGen/   程序化生成 app.ico
└─ README.md
```

领域层与 UI 层**故意分开**：规则层不引用 WPF，因此 xunit 与 parity runner 都能直接引用同一份代码。

## 3. 构建与测试

```powershell
# 构建
dotnet build windows\PomodoroPromise.sln -c Release

# 单元测试（52 个用例：Domain 35 + App 17）
dotnet test windows\tests\PomodoroPromise.Domain.Tests\PomodoroPromise.Domain.Tests.csproj -c Release
dotnet test windows\tests\PomodoroPromise.App.Tests\PomodoroPromise.App.Tests.csproj -c Release

# 发布自包含单文件 exe（**不要开 PublishTrimmed**：WPF 不支持裁剪，会出坏包）
dotnet publish windows\src\PomodoroPromise.App\PomodoroPromise.App.csproj -c Release -r win-x64 --self-contained true -p:PublishSingleFile=true
# 产物：windows\src\PomodoroPromise.App\bin\Release\net10.0-windows\win-x64\publish\PomodoroPromise.exe
```

## 4. 运行

双击 `PomodoroPromise.exe` 即可，**无需安装 .NET 运行时**。

| 项 | 值 |
|---|---|
| 数据文件 | `%APPDATA%\PomodoroPromise\state.json` |
| 同步账本 | 与数据文件同目录的 `peer.json`（字段级时间戳 + 墓碑 + 监听端口/令牌） |
| 数据目录覆盖 | 环境变量 `PP_DATA_FILE`（与服务端 `server/config.js` 同名约定），便于自动化验证用隔离数据文件；`PP_PEER_FILE` 可单独覆盖账本路径 |
| 启动崩溃日志 | 与数据文件同目录的 `startup-error.log` |

### 4.1 对等局域网同步

桌面端与安卓端各自保存完整数据、都能独立离线使用；桌面端启动时在局域网监听同步端口（默认 `3017`），
手机端填写桌面端「设置 → 局域网同步」里显示的地址与配对令牌后发起同步即可双向合并。

| 项 | 值 |
|---|---|
| 监听端口 | 默认 `3017`，可在「设置 → 局域网同步」修改并重启监听 |
| 配对令牌 | 可留空（不校验）；填写后同步请求需带 `Authorization: Bearer <令牌>` |
| 合并规则 | 对称字段级 LWW：逐字段比较时间戳，更晚者胜；相等按 canonical JSON 字典序决胜 |
| 删除 | 账本保留墓碑 `{ value:null, updatedAt, fieldUpdatedAt:{} }`，删除同步到对端 |
| 协议 | `GET /api/peer/ping` 探测；`POST /api/peer/sync` 交换 `{ snapshot: { path: envelope } }` 并返回合并后快照 |
| 冲突提示 | 对称合并不存在「覆盖/拒绝」，同步状态在设置页与状态栏显示 |

> 同步是**可选能力**：关闭监听或对端不在线时，两端各自照常离线使用；LWW 以本机时钟为准，两端系统时间应大致准确。

## 5. 双实现一致性比对（parity）

同一批输入分别喂给 **JS 规则**（`server/domain/*` + `server/api/*`）与 **C# 规则**，
输出 JSON **逐字节**比对（canonical JSON + 原始键序序列两重比对）。

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File windows\tools\parity\parity.ps1
# 需要 node 与 dotnet 同时可用
```

- 固定时钟：`parity.js` 内 monkey-patch `global.Date`（**仅脚本内生效，server/ 一行不动**），
  使两侧的 `nowIso` / `localDate` / `endsAt` / `remainingSeconds` 逐字节一致。
- id 归一化：`uid()` 含随机段，比对前按首次出现顺序映射为 `<ID#n>`。
- `today.notes` 是桌面端唯一扩展（§13.3），比对前从两侧一并剥离。
- 用例集：`windows/tools/parity/cases.json`，覆盖 R1/R2/R3/R4/R5/R6/R7/R8/R9/R10/R11/R12/R13/R14
  + 惰性日切 + 惰性结算 + API 层用例 + 同步合并规则 + R2 计时守卫，共 64 条。

## 6. 真实运行验证与截图

```powershell
powershell -NoProfile -ExecutionPolicy Bypass -File windows\tools\verify\ui-verify.ps1
```

用 **UI Automation** 驱动真实窗口走完「新建活动 → 勾选提交今日承诺 → 设为当前活动 →
启动番茄钟 → 放弃作废（验证 R1）→ 清单编辑/删除 → 回顾四阶段 → 设置保存」，
每一步都从**状态文件回读断言**，并产出 7 张截图。

> **PowerShell 5.1 编码坑**：含中文的 `.ps1` 必须存成 **UTF-8 with BOM**，
> 否则中文会被按 ANSI 解码而乱码。改完脚本后执行一次：
> ```powershell
> $p = 'windows\tools\verify\ui-verify.ps1'
> [System.IO.File]::WriteAllText($p, [System.IO.File]::ReadAllText($p, [System.Text.Encoding]::UTF8), (New-Object System.Text.UTF8Encoding $true))
> ```
> `win32.ps1` / `parity.ps1` / `capture.ps1` / `capture-tray.ps1` 为纯 ASCII，无需 BOM。

### 截图规则（隐私硬约束）

- **禁止整屏抓屏**。主面板用 `PrintWindow`（目标窗口自绘，与遮挡无关）。
- 便签若因 `WS_EX_LAYERED` 导致 `PrintWindow` 空白，**才允许**回退到对便签矩形的
  `CopyFromScreen`（便签 Topmost，不会有他窗盖住它）。
- 托盘图标用 UIA 取 `BoundingRectangle` 后**只裁那一个小方块**，不抓整个通知区。

## 7. 已知限制

| 项 | 说明 |
|---|---|
| 托盘图标默认在「隐藏图标」溢出区 | Windows 11 对新增托盘图标的默认行为；点任务栏右侧 `^` 展开即可看到，或把它拖到常显区 |
| 贴边折叠按**主显示器工作区**判定 | 多屏时第二个显示器的边缘不触发折叠 |
| 胶囊为 44 **逻辑**像素 | 物理像素随系统 DPI 缩放（本机 150% → 66 物理像素） |
| 对等局域网同步 | 阶段2 已实现桌面端监听 + 对称合并；阶段3 安卓对等同步客户端与配对已接入（设置页填电脑端地址与配对令牌后点「立即同步」）；旧 Node 服务端与旧同步路径在阶段4 移除 |
| `settings.pomodoroMinutes` 键名 | **不存在该缺陷**：服务端 `createInitialState()` 写的就是 `pomodoroMinutes`，拼写正确（经程序化复核，见 SPEC §13.9） |

## 8. 依赖白名单

| 包 | 版本 | 用途 | 传递依赖 |
|---|---|---|---|
| `AvalonEdit` | 6.3.1.120 | 回顾页「今日笔记（Markdown）」编辑区（命名空间 `ICSharpCode.AvalonEdit`） | 0 |
| `Hardcodet.NotifyIcon.Wpf` | 2.0.1 | 托盘常驻 | 0 |
| xunit + `Microsoft.NET.Test.Sdk` | 官方测试模板 | 单元测试 | 仅测试宿主 |

图标 `app.ico` 是自产资产（由 `windows/tools/IconGen` 程序化生成），不是第三方包。
