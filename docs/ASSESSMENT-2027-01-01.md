# 项目评估报告（2027-01-01）

> 方法：两路 Explore Agent 并行审计（Android 端 / 引擎·同步·Windows·仓库治理）+ 主控抽样复核
> 复核口径：所有 P0 与关键 P1 均由主控在代码或实机上二次确认；性能类结论为代码路径推算，未做帧率/ANR 实测
> 范围：Android（108 主源文件 / 31,894 行）、Windows（228 文件 / 14,738 行）、共享 golden 夹具、对等同步、CI、文档

---

## 一、项目画像

| 维度 | 现状 |
|---|---|
| 规模 | 470 个入库文件；Android 31,894 行主源 + 4,645 行测试；Windows 14,738 行；文档 84 个文件 |
| 结构 | Android：engine / model / local / sync / ui 五层，ui 占 91%（自绘玻璃 UI 是本项目的核心竞争力） |
| 测试 | Android 27 类 / 174 例；Windows 52 例（Domain 35 + App 17）；共享 golden 夹具 68 例 + 25 条合并向量 + 4 条快照向量，两端各自回放 |
| 依赖 | Android 仅 androidx 5 个 + 零第三方；Windows 仅 2 个 NuGet。无序列化/网络库，自己实现 JSON 与对等协议 |
| 门禁 | CI 三个 job：安卓单测+debug APK、Windows 构建+单测+publish、对比度实测（不达标即失败） |
| 交付 | versionName 1.2.0；磁盘上唯一 release 包是 2026-12-24 的产物；git tag 0 个；本地领先 origin/main 6 个提交（CI 从未验证过最近 4 轮） |
| 短板 | ①回顾页历史数据链断了 ②轮询/渲染路径每秒做全量序列化 ③安全基线薄（明文流量、备份、监听鉴权）④两端领域逻辑已漂移 5 个能力 ⑤无 UI 回归门禁 |

---

## 二、P0 —— 必须修

### P0-1 回顾页永远看不到历史数据（功能形同虚设）★已复核
- 位置：`ui/AppController.java:362`（`refreshReview` 定义）、`:242`（切档）、`:271`（建档）；`ui/ReviewFragment.java:153`（`onStart` 不调）、`:354`（趋势）、`:270`（日历绿点）、`:305`（往期分钟）；`ui/DailyReflectionActivity.java:434`
- 证据：`refreshReview()` 全仓只有两个调用点，都在切档/建档；正常启动路径 `refresh()`（`:341`）只 `GET /api/state`，响应里没有 records/stats。`controller.records()` 恒为空列表、`controller.stats()` 恒 null。而 `/api/records`、`/api/stats` 端点本身是好的（`local/LocalEndpoints.java:76`），只是没人调。
- 后果：专注趋势图恒空、日历「有记录」绿点永不出现、往期专注分钟恒 0、反思页「预估误差 / 重估次数」恒 0、AI 复盘历史全 0。
- 实拍印证：本轮回顾页实拍中「专注趋势」卡就是空的。
- 改法：`ReviewFragment.onStart/onResume` 调 `controller.refreshReview()`；`AppController.refresh()` 成功后补一次（后台线程，不阻塞 UI）。
- 工作量：0.5 小时，不碰引擎状态与 golden 夹具。**这是全项目性价比最高的一处修复。**

### P0-2 旋转/分屏一次泄漏一个 AppController + 一条非守护线程 + 一条 1 Hz 轮询
- 位置：`MainActivity.java:138`（每次 onCreate 都 `new AppController(this)`）、`:698`（onDestroy 无任何清理）；`ui/AppController.java:91`（`Executors.newSingleThreadExecutor()`，默认非守护且永不关闭）、`:100`（polling）、`:107`（pollTick 自调度）、`:141`（`pause()` 只写 `foreground`，而该字段全仓只写不读）
- 证据：`AppController` 全文无 shutdown/dispose；`foreground` 字段是死字段，暂停不了轮询。旋转 N 次 = N 个并发 1 Hz 轮询器 + N 个泄漏线程，全部继续做全量状态序列化。
- 改法：推荐把 AppController 提为 Application 级单例；最小方案是加 `shutdown()`（`main.removeCallbacks(pollTick)` + `executor.shutdownNow()`）并在 `onDestroy` 调用、且只在 `savedInstanceState == null` 时创建。
- 工作量：最小方案 2 小时，单例化半天。

### P0-3 Windows 对等监听：绑全网卡 + 空令牌放行 = 开放写权限
- 位置：`windows/src/PomodoroPromise.Domain/PeerHttpServer.cs:60`（`new TcpListener(IPAddress.Any, port)`）、`:216`（`if (token.Length == 0) return;`）；`PeerLedger.cs:26`（`Token` 默认空串）；`windows/src/PomodoroPromise.App/AppController.cs:207`（来稿直接合并写状态）
- 证据：监听 0.0.0.0 覆盖所有网卡；令牌为空时 `EnsureAuthorized` 直接返回，`/api/peer/sync` 无鉴权放行，任何能连到该端口的主机都能 POST 快照并写入桌面端状态（删除走墓碑路径，会级联删 `today/committed/<id>`）。
- 改法：令牌为空时拒绝启动监听并提示；只绑局域网地址（复用已有 `LocalAddresses` 枚举，排除非 RFC1918）；令牌比较用 `CryptographicOperations.FixedTimeEquals`；加握手 nonce + 请求时间窗挡重放。
- 工作量：2 个文件，小。

### P0-4 深色模式：系统栏图标与背景同色，实际不可见；且深色根本没做

> **已关闭（2027-01-01）**：用户明确决定**本项目不做深色模式** —— 深色资产（Android `values-night/`、Windows `Colors.Dark.xaml`）整体移除，系统栏图标恒为深色色。原始审计结论保留如下，作为「不再做深色」这一决策的背景。
- 位置：`MainActivity.java:359`（`applySystemBarAppearance` 按 `UI_MODE_NIGHT_MASK` 切白色图标）；`res/values-night/colors.xml` 与 `res/values/colors.xml` **逐项同值**（主控 diff 复核：唯一差异是注释 + `ic_launcher_background`）；`res/values-night/bools.xml` 的 `light_system_bars=false` 与 `res/values/bools.xml` 的 `true` 冲突，且代码每次 onResume 硬覆盖它。
- 证据：深色时状态栏/导航图标变白，而窗口背景仍是 `paper=#F7F3ED`（近白）→ 对比度约 1.05:1，时间电量全部隐形。
- 改法：短期（1 小时）把系统栏恒设为深色图标并把 `light_system_bars` 改回 true；长期给出真正的深色色板并同步 `tools/contrast-check.js`。
- 工作量：短期 1 小时，长期 2-3 天。

### P0-5 手机多档案 ↔ 电脑单状态：跨档案数据经同步泄漏（协议级）
- 位置：Android `local/LocalStore.java:88`（meta/state 按 profileId 分区）、`local/LocalEngine.java:181`（切档重置 scope）、`:202`（`applyPeerSnapshot` 整份写回）；Windows `PeerLedger.cs:209`（**只有一份** `peer.json`）+ 单一 `state.json`，Windows 端无档案概念。
- 后果：档案 A 同步到电脑后，电脑返回 A∪B 并集快照，档案 B 同步时把 A 的数据一起并进来 —— 本机的档案隔离在同步通道上被打破。`ProfileIsolationTest` 只覆盖本机分区，不覆盖跨端链路。
- 改法：协议层加 peer 命名空间（手机把 profileId 作为快照顶层命名空间，电脑按命名空间分桶），或在 `ping` 握手里带 profileId。
- 工作量：大，属协议变更窗口，需同步夹具向量。

### P0-6 明文流量全局放开 + 系统备份带走 API Key 与配对令牌
- 位置：`res/xml/network_security_config.xml:4`（`base-config cleartextTrafficPermitted="true"`，全局放开，非仅局域网）；`AndroidManifest.xml:13`（`allowBackup="true"`，且 `res/xml/` 下无 `data_extraction_rules.xml` / `backup_rules.xml`）；`ai/AiConfigStore.java:21`（API Key 明文存 `pomodoro_promise_ai`）、`ui/Prefs.java:17`（配对令牌明文存 `pomodoro_promise`）
- 改法：`base-config` 改 false，同步用的明文收进受控白名单（Android NSC 不支持 CIDR，改成「仅允许用户手填的 IP + 强制 http:// 前缀校验」）；`allowBackup="false"` 或补排除规则。
- 工作量：小（但需同步改用户手册的换机说明）。

---

## 三、P1 —— 应该修

| # | 问题 | 位置 | 改动量 |
|---|---|---|---|
| P1-1 | **重要提醒「驻留 ≥15 秒」从未接线**：`NoticeHolder`（HOLD_MS=15000、gradeOf、shouldClear 都有，且有 8 个单测）生产代码 0 引用，实际只有 Toast（≈3.5s）/Snackbar（≈2.75s，新提示会顶掉旧提示）。SPEC §16.8 SY-15-AC3/AC4 未兑现 | `ui/NoticeHolder.java` 整类；`ui/AppController.java:665`（拼「提醒：」前缀）；各页 `onNotice` | 1 天（加常驻提示条 + 各页转发） |
| P1-2 | **计时中每秒全量状态序列化 4 次 + 深拷贝 2 次**：LocalEngine 每个请求都要 parse → 序列化 → 深拷贝 → 再序列化 → 字符串比较；两个 1 Hz 轮询器（AppController + PomodoroService）各跑一遍 | `local/LocalEngine.java:110-119`；`ui/AppController.java:107`；`service/PomodoroService.java:53` | 2-3 天 |
| P1-3 | **`dayArchive` 只增不减且塞在 state 顶层**：每跨一天增长一个键，每次轮询都被完整序列化与深拷贝，还进 SharedPreferences 与导出文件 | `engine/Rules.java:29/602/658`；`local/LocalEndpoints.java:375` | 1 天（挪到 meta 键空间，与既有「本机扩展不进 state」约定一致） |
| P1-4 | **主线程同步磁盘写并持全局锁**：`LocalStore` 全部用 `commit()`；反思页保存、清单页排序保存都在主线程，轮询线程抢同一把 `LocalStore.LOCK` | `ui/DailyReflectionActivity.java:427`；`ui/TodayFragment.java:719`；`local/LocalStore.java:243-269` | 半天（改 `apply()` + 丢后台执行器） |
| P1-5 | **响铃去重跨线程竞争**：`lastRungAt` 非 volatile、check-then-act，AppController 与 PomodoroService 两线程并发时可重复 ack / 重复播铃 / 重复排休息 | `ui/AppController.java:103/793`；`service/PomodoroService.java:57/203` | 2 小时（改 AtomicReference + CAS） |
| P1-6 | **清单页任务卡签名缺字段**：签名不含 `unplanned/category/deadline`，在详情页改「计划外」开关返回后 chip 文案不刷新 | `ui/ListFragment.java:898`（签名）、`:855`（短路）、`:888`（category 计算） | 1 小时 |
| P1-7 | **约 4000 行死代码**：`GlassCalendarView` 2261 行、`CardStackView` 766、`JellyButtonDrawable` 521、`RollingNumberView`/`OdometerTextView`/`NoticeHolder`/`DailyNoteStore` —— 全仓 0 引用（只出现在注释与单测里）。注意：`NoticeHolder` 要接线而不是删；`DailyNoteStore` 要么接功能要么连单测一起删 | `ui/GlassCalendarView.java` 等 | 删代码 2 小时 |
| P1-8 | **构建瘦身**：3 个依赖完全未使用（recyclerview / cardview / constraintlayout 各 0 引用）；release 关掉 R8 与资源压缩；4 个 MiSans 字重 6.8 MB + 3 个 Nunito 0.4 MB 常驻；fragment 1.3.6 落后 4 年，正是它逼出了 core-ktx 版本钉死 hack | `android/app/build.gradle:39-67`；`gradle/libs.versions.toml` | 1 天 |
| P1-9 | **对比度门禁实质失效**：脚本 `normalizeHex` 直接砍掉 alpha（`#CCFFFFFF` 当纯白算），只覆盖 72 个 token 的一半，`glass_*` 全系列在门禁视野外；且强制要求「浅色值 == 夜色值」，深色检查恒等于浅色检查。近 4 轮玻璃改版没有任何一条对比度断言 | `tools/contrast-check.js:52/207` | 中（alpha 合成后再算，需一并调色） |
| P1-10 | **交付链路脱节**：CI 无 release job / 无签名 / 无体积门槛；`assembleRelease` 缺 `PP_STORE_FILE` 时静默产出未签名包；磁盘上唯一 release 包是 2026-12-24 的旧产物（**不含字体、不含 DailyReflectionActivity**，主控 unzip 复核为 0 个 ttf）；本地 6 个提交未推送 → CI 从未验证最近 4 轮；git tag 0 个；5 个已合并分支未删 | `.github/workflows/ci.yml`；`android/app/build.gradle:31`；`docs/RELEASE-NOTES.md:14` | 中 |
| P1-11 | **C# 侧领域逻辑落后 5 个能力**：`archiveDay` / `snapshotCommitted` / `categoryOf` / `archivedCommitted` / `autoArrangeToday` / `sortedCommitted` 与 `GET /api/today/day?date=` 在 C# 全无（Rules 978 行 vs 696 行）——「两端镜像」前提已单方破裂 | `windows/src/PomodoroPromise.Domain/Rules.cs` | 大（需先补 golden 用例） |
| P1-12 | **共享 golden 契约只覆盖约 47~60% 的领域入口**：18 项完全不在契约内（上述 6 个新能力 + `nowMs/isoFromMs/parseIso/localDate(long)/defaultSettings/newToday/newTimer/createInitialState` + `totalPomodoros/buildRope/dailyFlow/shiftDate`）——C# 侧怎么实现都不会被夹具发现不一致 | `fixtures/golden/core-cases.json`；两端回放器 | 中（只追加新用例文件） |

---

## 四、P2 —— 可以改

| # | 问题 | 位置 |
|---|---|---|
| P2-1 | 5 处触控目标 < 48dp（反思页 ±号 40dp、返回 42dp、回顾页翻月 36dp），项目自己定义了 `touch_target` 却没用 | `activity_daily_reflection.xml:416/441/28`；`fragment_review.xml:88` |
| P2-2 | 4 个自绘数据视图无无障碍语义（完成率环、今日进度环、趋势图、勾选控件），TalkBack 读不到 | `ui/ReviewRingView` / `TodayProgressView` / `TrendChartView` / `TodoCheckView` |
| P2-3 | 切 Tab 重建 Fragment，搜索词/筛选/滚动位置全丢（无 onSaveInstanceState），整段列表重新 inflate | `MainActivity.java:702` |
| P2-4 | 导出/导出不完整：只导 state，缺每日笔记、每日反思、任务顺序、铃声、AI 分析 5 类；导入是覆盖且不备份原状态；导入后账本按「现在」重建，会覆盖对端较新数据 | `ui/AppController.java:446`；`util/BackupFiles.java:31`；`local/LocalEngine.java:128` |
| P2-5 | 无法删除档案（只能新建/切换/改名/重置数据） | `ui/AccountFragment.java`；`account/ProfileStore.java` |
| P2-6 | 日期键本机元数据无保留策略，每天新增 3 个键且永不清理 | `local/DailyNoteStore` / `DailyReflectionStore` / `TaskOrderStore` |
| P2-7 | JSON 解析无深度上限（深嵌套抛 StackOverflowError，`catch (RuntimeException)` 抓不住 → 轮询线程静默死掉）；文件读取无大小上限 | `json/Json.java:39`；`util/BackupFiles.java:61`；`net/ApiClient.java:127` |
| P2-8 | 弃用 API 与裸线程（`startActivityForResult`、两处 `new Thread` 持有 Fragment） | `ui/SettingsFragment.java:905/919/966` |
| P2-9 | 仓库里写死本机绝对路径（验证脚本、报告、文档） | `android/tools/verify/theme-shots.js:13`；`docs/LIFECYCLE/*` |
| P2-10 | 文档编号断层与结构错乱：RELEASE-NOTES 出现两个 §12 且乱序；PLAN-20 文件不存在且无人引用；SPEC §21–§29 挂在 §20 之下、§34 排在 §33 前 | `docs/RELEASE-NOTES.md:322/352/381`；`docs/SPEC.md:1641/2358` |
| P2-11 | RELEASE-NOTES 前半段仍在以现状口吻描述已删除的 Node 服务端架构 | `docs/RELEASE-NOTES.md:73-84` |
| P2-12 | CI/README 的测试数量写「137 例」，实际 174 例（同一文件内自相矛盾） | `README.md:305`；`.github/workflows/ci.yml:10` |
| P2-13 | 无 Android 仪器化测试与截图回归；`theme-shots.js` 未进 CI，玻璃/底栏这类改动零自动覆盖 | `android/app/src`（无 androidTest）；CI |
| P2-14 | 两端若干低频语义不一致（parseIso 失败 Java 返 0 / C# 抛异常；ensureCurrentDay 的 timer null 安全；deadline 落库类型；upsertRecord 是否保留未知字段） | `engine/Rules.java` vs `windows/.../Rules.cs` |
| P2-15 | 签名口令明文入库（历史可检出，文档自称「仅教学用」但字面值仍在） | `docs/RELEASE-NOTES.md:42` |
| P2-16 | 死字段与死 API（`rawState` 只写不读、`foreground` 只写不读、`isOffline()` 恒 false 且无调用、`Stats.unused()`） | `ui/AppController.java:96/102/743`；`engine/Stats.java:189` |

---

## 五、做得好的地方（别改坏）

1. **引擎与共享夹具的隔离干净**：`autoArrangeToday` 只在分发入口调用、`archiveDay` 只在 state 已含该键时才写 —— 都是为了保住 golden 的逐字节比对，这是本项目最值得保护的资产。
2. **本机扩展元数据真的不进同步**：AI 分析、每日反思、铃声、任务顺序、AI 配置全在 meta 键空间或独立文件里，全仓无写进 state 的路径；同步只有 5 类路径白名单。
3. **档案隔离与幂等迁移扎实**：`ProfileIsolationTest`（7）+ `ProfileStoreTest`（6）真实覆盖。
4. **零第三方依赖的自写 JSON，且生产与测试共用同一份解析器**（避开 android.jar 里 org.json 是桩类这个坑）。
5. **写入的事务语义**：写操作在全局锁内串行、只在状态真变化时落盘、导入先校验五键再覆盖、失败不动现有数据。
6. **网络层不吞异常且不泄密**：401/非 2xx/解析失败/空响应四类分开；API Key 只出现在鉴权头，不进请求体、错误消息与日志。
7. **UI 侧生命周期清理普遍到位**（onStop/onDestroyView 移除监听、dismiss 弹层、停动画器、关线程）。
8. **本地存储全用内存替身测试，不需要 Robolectric**。
9. **无障碍若干细节做对**：计时环主动拼 contentDescription、装饰图标标 importantForAccessibility=no、全站无 px、字号全用 sp。
10. **主线程/后台边界总体清晰**：磁盘与引擎操作都在 executor，结果回主线程；剩余秒数用 endsAt 插值而非每帧查引擎。

---

## 六、建议执行顺序

### 阶段 A：本轮就能闭环（不改协议、不改引擎状态结构）
1. **P0-1** 回顾页历史数据（0.5h，收益最大）
2. **P0-6** allowBackup + 明文流量收口（半天）
3. **P0-3** Windows 监听鉴权与绑定（半天，安全）
4. **P1-5** 响铃去重原子化 + **P1-6** 清单签名补字段 + **P2-16** 删死字段（半天）
5. **P1-10** 推送 main + 打 tag + 删已合并分支 + 重出 release 包（半天）
6. **P2-10/11/12** 文档编号与架构描述治理（纯文档，1 天）

### 阶段 B：一轮之内可做
7. **P0-2** AppController 单例化 + 轮询泄漏（半天）
8. **P1-4** 主线程 IO 改后台 + apply()；**P1-3** dayArchive 挪出 state；**P1-2** 轮询路径减负（2-3 天）
9. **P1-1** NoticeHolder 接线（1 天）
10. **P1-8** 构建瘦身 + **P1-9** 对比度脚本升级 + **P1-7** 删死代码（1-2 天）
11. **P1-12** golden 追加用例 → **P1-11** C# 补齐 5 个能力（2-3 天）

### 阶段 C：需要单独排期
12. **P0-5** 跨档案同步命名空间（协议变更窗口）
13. ~~**P0-4** 真正的深色模式（色板 + 脚本 + 实拍）~~ → **已取消**：项目不做深色模式（见 §45）
14. **P2-13** 截图回归进 CI
15. **P2-4/5/7** 导出导入补全、档案删除、IO 与解析边界

---

## 七、未能验证的部分

- 所有性能结论为代码路径推算，未实测帧率、ANR、内存与耗电；未跑 lint；未构建 release 包（缺本机 keystore 凭证）。
- P0-5 的跨档案泄漏为静态代码串联推导，未做端到端复现；P0-3 的网络暴露面未在局域网实机验证。
- 未逐条核对 SPEC 全部 2,442 行与代码一致性；未核对 docs/images/ 49 张截图与当前 UI 的差异。
- C# 手写 HTTP 解析器未做渗透视角检查（只看了绑定、鉴权、长度上限）。
- `tmp/` 9.5 GB 与 `images/` 388 MB 均未入库（.gitignore 正确），但内容未审计。