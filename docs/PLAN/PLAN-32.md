# PLAN-32 批次 5：不做深色模式 + 两端代码审查精简 + v1.2.0 发布（2027-01-02）

> 轮次：2027-01-02（承接 PLAN-31）
> 本轮由用户指令驱动：①推送与打 tag 由主控自行决定；②删掉深色模式相关文档；③审查并精简代码、不重复造轮子；④文档同步检查更新。
> 本轮两端都动（Android + Windows），不改引擎语义、状态结构、对等同步协议、共享 golden 夹具；不新增任何 Gradle / NuGet 依赖。

## 1. 问题

1. **深色模式是条假接缝**：Android 的 `res/values-night/` 与 Windows 的 `Theme/Colors.Dark.xaml` 里的色板**逐项与浅色同值**，深色模式从未真正实现，却占着「两套色板要人工同步」的维护成本，还让对比度脚本多出一列名为深色门禁、实为浅色复算的假门禁。Windows 端更有 `ThemeManager` + 设置页三选一 RadioButton 一整套切换机制。
2. **重复实现**：Android 端 `parseIso` 写了三份（`Rules` / `AppController` / `PomodoroService`）；Windows 端画刷解析、文案映射、JSON 包装读写各写了 2~4 份。
3. **0 引用成员**：两端各有一批只有定义、没有调用点的成员（Android 12 处、Windows 3 处）。
4. **两个真缺陷（本轮审查中才暴露）**：Windows 导入载荷用默认序列化选项，`SlotKind` 枚举写成数字，导致**导入功能 100% 失败**；`JsonArgs` 手写 JSON 转义把反斜杠与控制字符处理错了。
5. **文档过时**：深色相关章节与表格列还在；用户手册把 AI 复盘写在回顾页顶部，实际在每日反思页最后一段。

## 2. 改法

- **深色下线**：Android 删 `res/values-night/`、父主题改 `Material3.Light`、三处 `applySystemBarAppearance()` 恒定深色图标；Windows 删 `ThemeManager.cs` / `Colors.Dark.xaml` / `theme-shots.ps1` / 设置页「外观」卡片与订阅点。设计语言里的「深色卡 / 深色水光玻璃 / 夜色猫」属卡片配色，保留。
- **对比度门禁**：脚本只读两份浅色板，去掉「夜(同浅)」列；覆盖仍为 55 行配对 / 31 token。
- **精简**：Android 合并 3 份 `parseIso` → `Rules.parseIso`，抽 `syncForegroundServiceWithTimer()`，删 12 处 0 引用成员；Windows 新增 `UiBrush` / `UiText` / `JsonArgs` 三个共享助手，JSON 往返交给 `System.Text.Json`，删 3 处 0 引用成员。
- **修缺陷**：`AppService.ToImportPayload(AppState)` 统一生成导入载荷（走 `StateJson.Options`）；`JsonArgs` 改用 `SerializeToElement` + `UnsafeRelaxedJsonEscaping`；新增 `ImportRoundTripTests` 2 例。
- **文档**：SPEC 删 §15.3 深色整节 + 7 张表「深色」列并改写相关表述；DEMO / 评估报告 P0-4 / 用户手册 §7.1.1 / README 同步。
- **发布**：v1.2.0（versionCode 3），GitHub Release 挂 APK + 单文件 exe 两个资产。

## 3. 边界与不变量

- 删 0 引用成员逐个取证：**全仓只有定义处、没有调用点**（含测试与反射路径）。
- 合并重复实现必须**逐字核对行为等价**（同样的格式表、同样的时区、同样的失败返回值），不能只看「长得像」。
- 老设置键 `pp_theme` 不做迁移代码：读到也不再切换主题，实机验证启动落浅色且无错误日志即可。
- 验收口径不打折：构建通过 ≠ 页面正常 —— 两端都要**实拍**，Android 还要 logcat FATAL = 0。

## 4. 验收

- Android：27 类 / **174 例** 0 失败；release APK **7,228,806 字节**，`apksigner verify` 通过。
- Windows：**69 例**通过（Domain 49 + App 20）；`ui-verify.ps1` → **VERIFY_RESULT ALL_PASS**。
- `node tools/contrast-check.js`：55 行配对 / 31 token，未达标 0、token 不一致 0、退出码 0。
- Android 实拍：debug 与 **R8 release** 两轮各 5 页（清单 / 计时 / 回顾 / 设置 / 每日反思）渲染正常，FATAL = 0。
- 反向验证：导入载荷改回默认选项 → `ImportRoundTripTests` 1 例失败；恢复后全绿。
- 插曲取证：启动 ANR 经 A/B 对照（回退到批次 4 代码同样复现）证明是模拟器 GPU 管道卡死，非本轮引入。

## 5. 遗留

- **BUG-3 状态文件损坏后界面不提示**（`CorruptBackupPath` 0 引用，但 SPEC §13.3 要求提示）—— 特性缺口而非垃圾代码，本轮不补。
- 字体子集化（MiSans 6.8 MB 仍占 APK 约 65%）。
- `dayArchive` 挪出引擎状态结构（需同改引擎、两端夹具与清单页历史日期渲染）。
- `/api/peer/ping` 仍免鉴权（承批次 2a）；Windows 端「今天板块」完整 UI 仍只在 Android 端。
- 截图回归进 CI 尚未做。
