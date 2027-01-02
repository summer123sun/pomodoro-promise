# PLAN-35 批次 7：月/年总结 + 成就徽章系统的实现（承接 PLAN-34）

> 轮次：2027-01-02（承接 PLAN-34 设计定稿）
> 用户拍板：两个功能一起做；徽章风格与历史补算口径由我按项目情况决定。
> 本轮只做 Android 端，Windows 端补齐列入下一轮（已知差异写进 SPEC §47.7）。

## 1. 实现分层

| 层 | 文件 | 性质 |
|---|---|---|
| 领域层 | `engine/Summary.java` | 月 / 年聚合，纯读 |
| 领域层 | `engine/Achievements.java` | 27 枚徽章规则引擎，纯读 |
| 领域层 | `local/AchievementStore.java` | 事件型成就的本机 sidecar |
| 模型层 | `model/SummaryData.java` / `model/Achievement.java` | 派生结果载体 |
| 展示层 | `ui/SummaryActivity.java` / `ui/SummaryAiCard.java` / `ui/AchievementBadgeView.java` / `res/layout/activity_summary.xml` | 新页面 |
| 接线 | `ui/AppController.java` / `ui/ReviewFragment.java` / `res/layout/fragment_review.xml` / `res/values/strings.xml` | 只做增量 |

## 2. 三处由我拍板的口径（PLAN-34 设计阶段定的，实现时按既有实现校正）

1. **成就解锁 = `records` 的纯函数**，进度零存储零同步；只有 2 条事件型成就用本机 sidecar。
2. **允许历史回溯补算**：解锁日期 = 回溯求出的「最早满足条件的那天」。
3. **徽章三层递进共 27 枚**（起步 8 / 稳进 10 / 里程碑 9）。

## 3. 实现阶段发现并纠正的口径偏差（Worker 初版 → 我复核后返工）

初版领域层有 5 处与项目既有实现不一致，全部返工并补了用例：

| 编号 | 问题 | 纠正 |
|---|---|---|
| F1 | `avgDailyPomodoros` = 总数 ÷ 自然日天数，与既有 `engine/Stats.avgDailyPomodoros`（总数 ÷ 有记录天数）同名不同义 | 改名 `avgPerRecordDay`（÷ 有记录天数，与 Stats 同公式），另加 `avgPerCalendarDay`（÷ 自然日天数），两者名字必须区分 |
| F2 | 任务口径只来自 `dayArchive`，**今天的承诺漏算**；而回顾页 `promisesOf` 是「今天用活数据、往期用归档」 | `Summary.Index.build` 补今天的活承诺（`Rules.consumedSlots / reservedSlots`）；归档里已有今天时以归档为准，不重复计数 |
| F3 | 今天只有在有番茄时才建行，导致今天不算「有记录日」 | 今天恒建行（对齐 `/api/records` 的 today 行恒存在）：番茄取活数据、偏差与重估取活承诺、回顾状态取 `rules.recordFor` |
| F4 | `currentStreak` 在 scope 内算，看 1 月与看全年的当前连做不一样 | 改成全量历史（与徽章 streak 同口径）；`longestStreak` 仍为范围内 |
| F5 | `year_active_days` 按「有记录行」统计，与徽章「一年活跃三百天」不符 | 改成「当天至少完成 1 个番茄」（=`activeDays`） |

另外明确了两处**刻意不同**的口径，写进 SPEC §47.4：
- `streak*` = 连续有产出；`week_full` = 连续有记录（做没做番茄都算）。

## 4. 验收

- Android JVM 单测：27 类 174 例 → **30 类 239 例**，全绿（既有 174 例零改动、零回退）。
- 反向验证（我自己独立跑）：打断 F2 → 2 例转红；打断 F1 → 2 例转红；还原后全绿。
- `node tools/contrast-check.js` 退出码 0、未达标 0 项。
- 模拟器实拍：回顾页入口卡、总结段（年 / 月）、成就段共 4 张以上，logcat FATAL = 0。
- 反向验证脚本：`android/tools/font/subset-fonts.py --check` 与既有 golden 夹具零改动（本轮未碰夹具）。

## 5. 已知限制（写进 SPEC §47.7）

1. `dayArchive` 不进同步白名单 → 任务类指标与任务类徽章（first_task / task10 / task100）只反映本机归档历史，两端可能不一致。
2. Windows 端本轮未做，下一轮补齐。
3. 专注分钟按当前番茄钟长度折算历史日，不回溯历史设置（与回顾页往期口径一致）。
