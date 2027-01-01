# PLAN-30 批次 3：Android 端单例化 + 主线程 IO 收口 + 轮询路径减负（2027-01-01）

> 轮次：2027-01-01（承接 PLAN-29；依据 docs/ASSESSMENT-2027-01-01.md 的 P0-2 / P1-2 / P1-3 / P1-4）
> 本轮只动 Android 端；不改引擎语义、状态结构、对等同步协议、共享 golden 夹具与 Windows 端。

## 1. 问题

1. **P0-2 旋转 / 分屏一次泄漏一个 AppController**：`MainActivity.onCreate` 每次 `new AppController(this)`，每个实例各带一条非守护 executor 与一套 1 Hz `pollTick`；旋转 N 次 = N 条泄漏线程 + N 套并发轮询器，各自仍在做全量状态序列化。
2. **P1-4 主线程同步写盘**：`LocalStore` 全部用 `commit()`（同步落盘）；反思页每次渲染都 `loadState()`（读盘 + 全量解析）在主线程。
3. **P1-2 轮询路径重**：`LocalEngine.request()` 每次都「读盘 + 全量解析 + 全量序列化 + 深拷贝 + 再全量序列化 + 字符串比较」，计时进行中每秒跑一遍。

## 2. 改法

- **单例化**：`AppController` 构造函数改 private，新增 `get(Context)` 作为唯一入口；`MainActivity` / `TaskDetailActivity` / `DailyReflectionActivity` 统一走它。单例不随 Activity 销毁，因此不加 shutdown / dispose。
- **主线程 IO**：SharedPreferences 的 4 处 `commit()` → `apply()`（内存态同步更新，落盘异步；同进程后续读取立即可见）。反思页改为整页读一次状态快照。
- **轮询减负**：`LocalEngine` 增加 `cached`（进程内唯一状态真源）与 `cachedJson`（落盘基准）：请求之间复用缓存（不再读盘 + 解析），dispatch 直接改缓存态（不再深拷贝），dispatch 后只算一次 JSON 与基准比较（不同才落盘 + 重打账本时间戳）。**dispatch 抛 `RuntimeException` 时把缓存置 null 再抛出** —— 原来靠深拷贝保证「磁盘不被半途改动污染」，现在靠异常时丢缓存保证。所有改状态文件 / 作用域的路径（`switchProfile` / `importState` / `resetLocalData` / `applyPeerSnapshot` / 首次建初始状态）同步更新或清空缓存。

## 3. 边界与不变量

- 引擎语义、状态结构、同步协议、golden 夹具、Windows 端、资源文件一律不动。
- 不新增 Gradle 依赖；各文件保持原行尾（Java 部分 LF / CRLF 混用，按文件保持）。
- `dayArchive` 不挪出 state（引擎语义 + 冻结夹具），只从热路径成本上解决。

## 4. 验收

- `cd android && ./gradlew --offline :app:assembleDebug :app:testDebugUnitTest --rerun-tasks` → 28 类 **178 例** 0 失败。
- `cd windows && dotnet test PomodoroPromise.sln -c Release` → **67 例**全通过。
- `node tools/contrast-check.js` → 退出码 0。
- 模拟器实拍：新建任务 → 杀进程重启 → 任务仍在；横竖屏来回 5 次无 FATAL；logcat FATAL = 0。
- **反向验证**：临时回退到批次 2b 的旧代码重新构建安装，旋转 5 次后进程线程数 23 → 32；修复后同样操作 22 → 23（不增长）。

## 5. 遗留（本轮未做）

- `dayArchive` 挪出 state：需同时改引擎、两端夹具与清单页历史日期渲染，另立一轮。
- `ListFragment` / `ReviewFragment` 仍直读 `localStore().loadState()`（绕过引擎缓存；磁盘与缓存始终一致，无影响）。
- 响应里的 `state` 与引擎缓存是同一个 Map 对象（调用方只读，已在代码注释里注明）。
- `apply()` 的已知代价：进程被强杀时可能丢最后一次写。
