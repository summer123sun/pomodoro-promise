# PLAN-34 批次 7：月/年总结 + 成就徽章系统（2027-01-02）

> 轮次：2027-01-02（承接 PLAN-33）
> 用户拍板：**两个功能一起做**；徽章风格与历史补算口径由我按项目情况决定。
> 本轮只动 Android 端（Windows 端补齐列入下一轮，已知差异写进 SPEC）。

## 1. 设计定稿（三处由我决定的点）

1. **成就解锁 = `records` 的纯函数**：累计番茄、最长连做、单日峰值、预估收敛、完成数……全部能从逐日记录重算，**解锁进度零存储、零同步**——输入 `records` 本身就在同步白名单里，两端自动一致。只有「一次性事件型」成就（首次 AI 复盘 / 首次导入数据）需要一个本机 sidecar 记首次发生时间。
2. **历史回溯补算：允许**。且解锁日期用回溯求出：对每个成就找**最早满足条件的日期**作为解锁日期。老用户装上就能看到已解锁的老徽章。
3. **徽章风格：分层递进三层**（起步 → 稳进 → 里程碑），共 27 枚。数量可控，既有收集欲又不至于变成噪音。

## 2. 数据底座（全部已有，零新增采集）

| 来源 | 内容 |
|---|---|
| `records` | 逐日一行：番茄数 / 预估误差 / 重估次数 / 是否复盘 / 复盘四阶段 |
| `dayArchive` | 每天的承诺明细快照（activityId / title / completed / used / reserved / category / deadline） |
| `activityList` | 任务与完成情况 |
| `settings.pomodoroMinutes` | 专注分钟换算（与回顾页 `focusMinutes` 同口径） |
| 回顾页 | 已有日历翻月 + 专注趋势周/月切换 —— 总结页复用这套视觉母版 |

## 3. 架构（三层）

```
数据底座(已有)  →  聚合层(新增·纯读)  →  展示层(新增)
 records/dayArchive      Summary.java        SummaryActivity
                          Achievements.java   ├ 总结段：年/月切换 + 概览数字 + 趋势 + AI 文字
                                              └ 成就段：分层徽章墙 + 进度
```

- **聚合层**：`engine/Summary.java`（月/年聚合）、`engine/Achievements.java`（规则引擎），输出 typed model（`model/SummaryData.java`、`model/Achievement.java`）。
- **展示层**：`ui/SummaryActivity.java` + `res/layout/activity_summary.xml`（两段：总结 / 成就）；回顾页顶部加一张入口卡「年度总结 · 成就」→ 打开 SummaryActivity。**不动底栏**（4 个 Tab 不变）。
- **AI 文字总结**：复用现成的 `AiPrompt` / `AiClient` / `AiReviewCard` / `AiAnalysisStore`（新加一份月/年总结的 prompt 与独立落盘键），AI Key 仍只在本机、不进同步。

## 4. 口径（与既有页面一致）

- 分钟：`记录番茄数 × settings.pomodoroMinutes`（同 `ReviewFragment.focusMinutes`）。
- 完成率 / 计划 / 实际：来自 `dayArchive` 承诺快照的 completed / reserved / used（同 `ReviewFragment.renderPerformance` 的 `promisesOf` 口径）。
- 连做：按记录日期相邻两日差 1 天计；最长连做 = 历史最大值，当前连做 = 以今天结尾的那一段。
- `daysFullReview`：`records.stages` 四阶段（tracked / recorded / processed / visualized）全为 true 的天数。

## 5. 徽章清单（27 枚，三层）

**第一层 · 起步（8）**：first_pomodoro 第一次专注｜first_task 第一个完成的任务｜day4 一天的四个番茄｜pom10 累计十个番茄｜streak2 连续两天｜first_review 第一次完成回顾｜first_ai 首次生成 AI 复盘（事件型）｜first_import 首次导入数据（事件型）

**第二层 · 稳进（10）**：pom100｜pom300｜minutes600 专注 10 小时｜streak7｜streak14｜streak30｜day8 单日 8 个番茄｜task10 完成 10 个任务｜error_converge 预估收敛（前 7 天平均 |误差| ≥ 4 且后 7 天 ≤ 2）｜week_full 连续 7 天都有记录

**第三层 · 里程碑（9）**：pom500｜pom1000｜hours50 专注 50 小时｜hours100 专注 100 小时｜streak100｜year300 某年 300 个番茄｜day12 单日 12 个番茄｜task100 完成 100 个任务｜year_full 某年活跃 ≥ 300 天

## 6. 硬约束

- **不动引擎状态结构、不动共享 golden 夹具、不同步白名单**（成就与总结都是派生，不落 state）。
- 不新增 Gradle 依赖；不新增第三套 UI 框架。
- 事件型成就的 sidecar 仿 `AiAnalysisStore`（LocalStore + META_KEY + load/save/clear），只存「成就 id → 首次发生 ISO 时间」。
- 领域层必须有单测：每条规则都要有「刚好达标 / 差一个」的边界用例，以及空状态、跨月跨年、连做中断、连做中断后重连、四阶段判定、解锁日期回溯。

## 7. 验收

- Android JVM 单测全绿（现有 27 类 174 例 + 新增）。
- 模拟器实拍：回顾页入口卡、SummaryActivity 总结段、成就段、年/月切换、AI 生成按钮点击；logcat FATAL = 0。
- 对比度脚本退出码 0、未达标 0。
- 反向验证：临时改坏一处聚合口径（如连做判定漏掉跨月），对应单测必须变红。
