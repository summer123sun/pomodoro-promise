# PLAN-26 反思页玻璃质感对齐清单页 / 底栏按参考图换图标与分隔线

> 轮次：2026-12-31（承接 PLAN-25）
> 本轮两件事：① 每日反思页卡片「灰蒙蒙」，改成和清单页 / 回顾页一样的真实背板玻璃；② 底栏按用户手发的参考图换三枚描边图标并加细分隔线。
> 依据：用户 2026-12-31 提供的参考图（底栏）与「卡片要跟清单页一样的玻璃」的口径。
> 用户明确：**计时页「放弃本次番茄」不改**（入口本来就存在，只是此前没注意到）。

## 1. 本轮落点

| # | 诉求 | 落点 |
|---|---|---|
| 1 | 反思页卡片发灰发雾、与其它页不一致 | DailyReflectionActivity 接上 GlassBackdropProvider，暖色背板移到活动根 FrameLayout，5 张 GlassCardView 逐张绑 provider |
| 2 | 底栏按参考图优化 | 计时→描边闹钟、回顾→番茄苗、设置→描边花（清单叶片保持）；四项之间加三道细分隔线；选中态与真模糊底色保持现状 |

## 2. 根因

- **反思页发雾**：全项目只有清单页 / 回顾页 / 计时页创建 `GlassBackdropProvider` 并把 provider 绑给卡片。反思页没有，卡片只剩 `GlassCardDrawable` 的冷色半透明填充，透出页面背景后整块发灰。修复方式与回顾页完全同构。
- **参考图对齐**：现有三枚图标是实心块（番茄块 / 蝴蝶状植物 / 实心花瓣），参考图是细线稿（描边闹钟 / 番茄苗 / 描边花），且四个 Tab 之间有细分隔线。

## 3. 实现要点

- `DailyReflectionActivity`：暖色氛围背板 `ReviewBackdropDrawable` 由滚动容器移到活动根 FrameLayout（滚动容器背景置透明），`provider.setSource(rootFrame, null)`，5 张卡逐张 `setBackdropProvider(provider)`；滚动与首帧布局各接一次 `requestRefresh()`（provider 内部 ≥90ms 节流）；`onDestroy` 移除监听并 `release()`。
- 卡内控件：`bg_reflect_chip_off/on`、`bg_reflect_radio_on/off` 的硬编码色换成既有 token（`glass_warm_fill` / `tomato_soft` / `glass_g2` / `line_strong`）；三个输入框由共享的 `bg_glass_input`（实心 paper，冷灰块来源）换成新增的 `bg_reflect_input`（暖白半透明 + `line` 描边 + 顶部高光），**不改** `bg_glass_input`（清单页搜索框与昵称弹窗在用）。
- 底栏分隔线：新增 `ui/NavDividerView.java` 自绘三道细线（1dp，`@color/ink` 低 alpha，明暗自适应），挂在 `nav_shell` 内、与 `nav` 同左右边距，不接收触摸（clickable/focusable false + 无障碍隐藏），画在玻璃层之上、导航项之下。
- 底栏图标：三枚矢量重画（24dp / viewport 24），描边用 `strokeColor="@color/ink"`，颜色仍由 `app:itemIconTint` 统一着色；回顾番茄苗的两片大叶用二次贝塞尔，控制点偏移取半宽的两倍（二次曲线实际隆起才等于设定半宽）。

## 4. 边界

- 未改计时页（含「放弃本次番茄」）、清单页、设置页、引擎与状态结构、对等同步协议、共享 golden 夹具、Windows 端；未新增 Gradle 依赖。
- 底栏选中态自绘（`ActiveIndicatorDrawable`）与真模糊（`NavBlurBackdropView` / `NavFrostDrawable`）一行未改。
- 删除仓库根目录 `参考界面图/`（3 张 2026-12-25 旧参考截图，未被 git 跟踪），改用用户手发的参考图。

## 5. 验收

- `cd android && ./gradlew --offline :app:assembleDebug :app:testDebugUnitTest --rerun-tasks` → BUILD SUCCESSFUL；27 个测试类 / 174 例，failures 0 / errors 0 / skipped 0。
- Windows 端 `dotnet test windows/PomodoroPromise.sln -c Release` → 52 / 52 通过（Domain 35 + App 17），本轮未改 Windows 端。
- `node tools/contrast-check.js` → 退出码 0；对比度未达标 0 项；token 不一致 0 项。
- 模拟器实拍（Pixel_6 / 1080×2400）：清单页、回顾页底栏、每日反思页卡片区、底栏与参考图并排对比；logcat 无 FATAL。