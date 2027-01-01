# PLAN-29 批次 2b：两端领域能力对齐 + 共享 golden 夹具扩容（2027-01-01）

> 轮次：2027-01-01（承接 PLAN-28；依据 docs/ASSESSMENT-2027-01-01.md 的 P1 领域能力不对齐项）
> 本轮动 C# 领域层、Windows 应用层与共享夹具（只追加）；不改引擎状态结构（除本机扩展字段）、对等同步协议格式、Android 端业务逻辑与 UI。

## 1. 问题

Android 端 `engine/Rules.java` 里有一批领域能力（C# 侧没有对应实现），两端因此在同样的状态上会给出不同结果：

1. `autoArrangeToday`（系统自动安排今天）——Android 端每次本地请求处理完都会重排今天的承诺表，C# 端完全没有，等于 Windows 端不会自动归位。
2. `sortedCommitted`（清单页「今天」板块展示顺序）——只有 Java 有。
3. `categoryOf`（分类标记推导）——只有 Java 有。
4. `archiveDay` / `snapshotCommitted` / `archivedCommitted`（按天归档）——只有 Java 有；C# 端跨天时承诺明细随 `today` 一起被丢掉，往期日期没有内容可展示。
5. `todayDay`（某一天的承诺明细与聚合量）——只有 Java 有。
6. `buildRope(state, drum)` / `dailyFlow`——C# 端 `BuildRope` 只有无参版本，鼓值无法显式传入。

另有两处口径差：

- `parseIso`：Java 失败返回 0，Windows 原来抛 `FormatException`。
- 导入（`settingsImport`）：Java 是 `fresh.putAll(incoming)`，schemaless 全量保留；C# 侧是强类型模型，只保留声明过的字段，`dayArchive` 与未知顶层字段会被丢掉。

## 2. 改法

- **C# 领域层补 6 项能力**：`Rules.AutoArrangeToday`、`Rules.SortedCommitted`、`Rules.CategoryOf`、`Rules.ArchiveDay/SnapshotCommitted/ArchivedCommitted`、`AppService.TodayDay`、`Stats.BuildRope(state, drum)` 与 `Stats.DailyFlow`。每条逐行对照 Java 实现，排序稳定性（Java `Collections.sort` 稳定 ↔ C# `OrderBy` 稳定）、分类优先级、快照字段集合都对齐。
- **Windows 应用层接入自动安排**：`AppController` 增加 `ApplyAutoArrange()`，在 `Prepare()`（读路径）与 `Mutate()`（动作之后）各调一次，对齐 Android `LocalEndpoints.handle = dispatch + autoArrangeToday` 的顺序。改动检测用「今天承诺表 + 当前活动 + 活动归属日期」的指纹前后比对，避免每次为整份状态算 JSON。
- **`parseIso` 对齐**：新增 `Rules.ParseIso`（失败返回 0），`Stats.ParseIsoMs` 委托它。
- **导入保形**：`AppState` 增 `dayArchive`（`[JsonIgnore(WhenWritingNull)]`）与 `[JsonExtensionData]` 未识别顶层字段；`SettingsImport` 把两者一起带过来。`AppController` 加载老状态时补空的归档容器（对齐 Java 的 `ensureDayArchive`）。
- **共享夹具扩容**：新增 `core-cases-autoarrange.json`（36 例 / 12 状态 / 时钟 `2026-12-30T04:00:00.000Z`）与 `core-expected-autoarrange.json`（**期望值由 Java 侧产出**，作为权威语义）。既有 5 个夹具文件零字节改动。两端回放器各扩 14 个新 op，op 表两侧完全一致（各 64 个）。

## 3. 边界与不变量

- `dayArchive` 是本机扩展字段，**绝不进同步白名单**：两端同步载荷都按路径白名单抽取（`settings/*`、`activityList/*`、`today/committed/*`、`today/unplannedUrgent/*`、`records/*`、`today/<4 个 LWW 顶层字段>`）。
- 夹具只允许追加新文件，不改既有 `core-cases.json` / `core-expected.json` / `merge-vectors.json` / `snapshot-vectors.json`。
- 不新增 Gradle / NuGet 依赖。

## 4. 验收

- `cd android && ./gradlew --offline :app:assembleDebug :app:testDebugUnitTest --rerun-tasks` → 27 类 **175 例** 0 失败（+1 新增 golden 用例）。
- `cd windows && dotnet test PomodoroPromise.sln -c Release` → **67 例**全通过（Domain 47 = 46 + 1；App 20 = 17 + 3）。
- 跨端一致：两端各自跑同一份 Java 产出的期望文件，逐字节相同。
- 反向验证：临时摘掉 Windows 端的 `ApplyAutoArrange()` 调用 → 3 个新用例全部失败；恢复后全绿。
- `node tools/contrast-check.js` → 退出码 0。

## 5. 遗留（本轮未做）

- Windows 端的「今天板块」完整 UI（周刻度尺、历史日期浏览）仍只在 Android 端；Windows 端只到「今日待办」层，`TodayDay` 目前没有 UI 消费方。
- C# 侧导入只保留**顶层**未识别字段，嵌套的未知字段（`today` / `settings` / 条目内部）会被类型模型丢弃（Java 侧是 schemaless Map）。
- `parseIso` 宽容度仍有细微差别：Java 的 `SimpleDateFormat` 接受 1~2 位小数与尾随字符，C# 要求严格 3 位小数。只影响手工改坏的存档。
- `/api/peer/ping` 仍免鉴权（承批次 2a 遗留）。
