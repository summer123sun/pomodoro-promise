# [LOCKED] PLAN-22 — Android 端参考图风格 UI 优化

> 状态：LOCKED（用户确认后执行）
> 范围：只改 Android UI 与项目文档，不改业务规则、数据模型、同步协议或第三方依赖。

## 目标

以用户提供的暖色番茄主题参考图为视觉目标，统一清单、今日任务、计时、回顾和设置页面的背景、玻璃卡片、圆角、层级、间距、图标和导航选中态。

## 文件范围

- 文档：`docs/SPEC.md`、`docs/PLAN/PLAN-22.md`
- 页面：`ListFragment.java`、`TodayFragment.java`、`ReviewFragment.java`、`SettingsFragment.java`、`TimerRingView.java`、`AppController.java`
- 布局：四个主页面布局、任务/记录条目布局、`activity_main.xml`
- 资源：`colors.xml`、`dimens.xml`、`styles.xml`、`themes.xml`，必要时新增 drawable

## 顺序与阻塞

1. 基线测试与构建，阻塞后续视觉修改。
2. 统一颜色、间距、圆角、阴影和导航，阻塞页面重排。
3. 清单与今日任务页面。
4. 计时页面。
5. 回顾与设置页面。
6. 测试、构建、视觉检查与文档核对。
7. git commit 与 push。

## 验收标准

- 四个主页面视觉语言统一，符合暖色玻璃卡片方向。
- 现有功能入口、view id、计时状态机和数据契约保持不变。
- `:app:testDebugUnitTest` 与 `:app:assembleDebug` 通过。
- 视觉/对比度检查通过，或在交付中记录设备限制。
- SPEC 记录 Android 当前范围与 UI 约束。
