# PLAN-27 批次 1：回顾页历史数据链修复 + 安全收口 + 响铃去重 + 清单 chip 刷新

> 轮次：2027-01-01（承接 PLAN-26；依据 docs/ASSESSMENT-2027-01-01.md 的 P0/P1 清单）
> 本轮 = 分批开工的**批次 1**，全部只动 Android 端，不碰引擎状态结构、共享 golden 夹具、Windows 端与对等同步协议。

## 1. 本轮落点

| # | 诉求 | 落点 |
|---|---|---|
| 1 | 回顾页历史数据链断了 | `AppController.refresh()` 与 `ReviewFragment.onStart()` 补 `refreshReview()` |
| 2 | 备份带走 API Key / 配对令牌 + 明文流量全局放开 | 令牌独立成 `pomodoro_promise_peer` 文件 + 备份规则排除；新增 `net/LanHostGuard` 应用层收窄明文范围 |
| 3 | 响铃去重闸门跨线程竞争 | 两处 `lastRungAt` 改 `AtomicReference` + `compareAndSet` |
| 4 | 清单页任务卡分类 chip 不刷新 | 任务卡签名补 `category` / `deadline` |
| 5 | 死字段清理 + `foreground` 接真实用途 | 删 `rawState` / `isOffline()`；`foreground` 真正控制 UI 侧轮询 |
| 6 | 复核追加（主控发现） | 往期日期口径：回顾页「今日专注」→「当日专注」、反思页「今日发现」→「当日发现」、反思发现用当天归档而非今天数据；修 `@fontisans` 笔误 |

## 2. 关键实现

- **回顾数据**：`refreshReview()` 拉 `/api/records` + `/api/stats` 回填 `records` / `todayRecord` / `stats`。此前全仓只有切档 / 建档两个调用点，正常启动路径的 `GET /api/state` 不含 records/stats，导致趋势图恒空、日历绿点不出现、往期专注分钟恒 0、反思页预估误差恒 0。`refreshReview()` 内部自己往 executor 排队，启动路径调用时不持锁。
- **备份与密钥**：`ui/Prefs.java` 把配对令牌从 `pomodoro_promise` 拆到 `pomodoro_promise_peer`（只存令牌），老键一次性读取后**删除**（老文件在备份范围内，不删等于令牌照旧仍能被备份带走）；新增 `res/xml/data_extraction_rules.xml`（API 31+）与 `res/xml/backup_rules.xml`（≤30），排除 `pomodoro_promise_ai.xml` 与 `pomodoro_promise_peer.xml`；`allowBackup` 保持 true，业务状态照常随备份迁移。
- **明文收口**：Android 的 network security config 不支持 CIDR，而电脑端地址是用户运行时手填的 IP，静态配置无法枚举 —— 把 `base-config` 改成 false 会直接打断局域网同步这个核心功能。因此**不动系统层配置**，改由应用层强制：新增 `net/LanHostGuard.java`，https 全放行，http 只放行回环 / 10.0.0.0/8 / 172.16.0.0/12 / 192.168.0.0/16 / 169.254.0.0/16 与 `.local` 主机名，其余拒绝并给中文原因；`sync/PeerSyncClient` 的 `ping()` / `sync()` 发起前调用。AI 客户端有自己的明文开关，不受影响。
- **响铃去重**：`AppController` 与 `PomodoroService` 各一份的 `lastRungAt` 改 `AtomicReference<String>`，判定用 CAS 原子完成读-改-写，同一 `settled.at` 只放行一次，避免重复 ack / 重复播铃 / 重复排休息。
- **清单 chip**：任务卡签名原本只有 `activityId|title|completed|used/reserved`，不含 `unplanned/category/deadline`，在详情页改「计划外」返回后签名不变 → 短路重建 → chip 文案仍是旧的。签名补 `category` 与 `deadline` 后即时刷新。
- **`foreground` 接真实用途**：`pause()` / `resume()` 原本只写一个只写不读的字段；现在 `foreground == false` 时 UI 侧 1 Hz 状态轮询停止（前台服务 `PomodoroService` 独立轮询，后台响铃链路不受影响），回前台恢复。顺带删掉只写不读的 `rawState` 与恒 false 且无调用方的 `isOffline()`。
- **往期日期口径**（主控复核时追加）：回顾页专注卡标题、每日反思入口副标题、反思页两个卡片小标题按「今天 / 往期日」切换；反思页「今日发现」的未完成数改用当天归档快照（`Rules.archivedCommitted`），不再把今天的未完成数串到往期日。

## 3. 边界

- 未改引擎（`engine/`）、`model/`、`local/LocalEndpoints.java`、共享 golden 夹具、Windows 端、对等同步协议；未新增 Gradle 依赖；未删任何既有测试用例。
- `engine/Stats.unused()` 按批次约定未动（属 engine 层）。
- 模拟器上的历史记录是 Worker 为验收注入的夹具数据（2026-12-26~31 的记录行），只写模拟器应用数据，未改仓库代码或 `fixtures/`。

## 4. 验收

- `cd android && ./gradlew --offline :app:assembleDebug :app:testDebugUnitTest --rerun-tasks` → BUILD SUCCESSFUL；27 个测试类 / 174 例，failures 0 / errors 0 / skipped 0。
- 模拟器实拍（Pixel_6 / 1080×2400）：回顾页日历绿点与趋势柱、当日专注标题、反思页「当日发现 / 当天有 5 项任务没有完成」、清单页分类 chip 切换前后对照、局域网同步页明文拦截提示；logcat 无 FATAL。
- 主控复核：Worker 报的「清单任务卡点不开详情」经核实不成立（`ListFragment:997` 已给卡面挂点击监听），未做改动。