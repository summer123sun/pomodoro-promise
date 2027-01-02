package com.xy.promisepromise.engine;

import com.xy.promisepromise.model.Achievement;
import com.xy.promisepromise.model.SummaryData;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 成就徽章的规则引擎（纯读）。
 *
 * 徽章进度与解锁日期都由历史数据现算：
 *   - 可派生的徽章扫全量 records / dayArchive，找到最早满足条件的那天作为解锁日期；
 *   - 一次性事件型徽章（首次 AI 复盘 / 首次导入）读本机 sidecar 给的事件表。
 *
 * 全程不写引擎状态：解锁进度零存储、零同步，两端各自算各自的。
 */
public final class Achievements {

    private final Clock clock;
    private final Rules rules;

    public Achievements(Clock clock, Rules rules) {
        this.clock = clock;
        this.rules = rules;
    }

    /**
     * 算出全部徽章。
     *
     * @param state      引擎状态（只读）
     * @param scope      当前查看的年 / 月汇总（可为 null）；年度范围用于对齐年份维度的进度
     * @param eventTimes 事件型成就的事件表：成就 id → 首次发生的 ISO 时间（可为 null）
     */
    public List<Achievement> evaluate(Map<String, Object> state, SummaryData scope,
                                      Map<String, String> eventTimes) {
        String today = rules.localDate();
        int minutes = Summary.pomodoroMinutes(state);
        Summary.Index index = Summary.Index.build(state, rules, today, minutes);
        List<Summary.DayRow> days = index.days;
        List<Summary.ArchiveRow> archive = index.archive;
        Map<String, String> events = (eventTimes == null)
                ? Collections.<String, String>emptyMap() : eventTimes;

        int totalPomodoros = 0;
        int maxDaily = 0;
        int fullReviewDays = 0;
        for (Summary.DayRow row : days) {
            totalPomodoros += row.pomodoros;
            if (row.pomodoros > maxDaily) maxDaily = row.pomodoros;
            if (row.fullReview) fullReviewDays++;
        }
        int totalMinutes = totalPomodoros * minutes;

        int completedTasks = 0;
        for (Summary.ArchiveRow row : archive) {
            if (row.completed) completedTasks++;
        }

        Map<String, Integer> yearTotals = yearTotals(days);
        Map<String, Integer> yearActiveDays = yearActiveDays(days);
        // 当前查看的年份如果带进了当天的活数据，也算进年度口径
        if (scope != null && scope.isYear && scope.scope.length() == 4) {
            mergeMax(yearTotals, scope.scope, scope.totalPomodoros);
            mergeMax(yearActiveDays, scope.scope, scope.activeDays);
        }
        int bestYearPomodoros = maxValue(yearTotals);
        int bestYearActiveDays = maxValue(yearActiveDays);

        List<Achievement> out = new ArrayList<Achievement>();
        for (Achievement.Definition def : Achievement.DEFINITIONS) {
            boolean unlocked = false;
            String unlockDate = "";
            double progress = 0;

            if (Achievement.METRIC_TOTAL_POMODOROS.equals(def.metric)) {
                progress = totalPomodoros;
                unlocked = totalPomodoros >= def.target;
                if (unlocked) unlockDate = firstDateCumulative(days, (int) def.target, 1);
            } else if (Achievement.METRIC_DAILY_MAX.equals(def.metric)) {
                progress = maxDaily;
                unlocked = maxDaily >= def.target;
                if (unlocked) unlockDate = firstDateDaily(days, (int) def.target);
            } else if (Achievement.METRIC_MINUTES.equals(def.metric)) {
                progress = totalMinutes;
                unlocked = totalMinutes >= def.target;
                if (unlocked) unlockDate = firstDateCumulative(days, (int) def.target, minutes);
            } else if (Achievement.METRIC_STREAK.equals(def.metric)) {
                Streak streak = streak(days, true, (int) def.target);
                progress = streak.longest;
                unlocked = streak.longest >= def.target;
                if (unlocked) unlockDate = streak.firstDate;
            } else if (Achievement.METRIC_RECORD_STREAK.equals(def.metric)) {
                Streak streak = streak(days, false, (int) def.target);
                progress = streak.longest;
                unlocked = streak.longest >= def.target;
                if (unlocked) unlockDate = streak.firstDate;
            } else if (Achievement.METRIC_TASKS_DONE.equals(def.metric)) {
                progress = completedTasks;
                unlocked = completedTasks >= def.target;
                if (unlocked) unlockDate = firstDateTasks(archive, (int) def.target);
            } else if (Achievement.METRIC_FULL_REVIEW.equals(def.metric)) {
                progress = fullReviewDays;
                unlocked = fullReviewDays >= def.target;
                if (unlocked) unlockDate = firstDateFullReview(days);
            } else if (Achievement.METRIC_CONVERGE.equals(def.metric)) {
                String converged = convergeDate(days);
                progress = converged.isEmpty() ? 0 : 1;
                unlocked = !converged.isEmpty();
                unlockDate = converged;
            } else if (Achievement.METRIC_YEAR_POMODOROS.equals(def.metric)) {
                progress = bestYearPomodoros;
                unlocked = bestYearPomodoros >= def.target;
                if (unlocked) unlockDate = firstDateYearPomodoros(days, (int) def.target);
            } else if (Achievement.METRIC_YEAR_ACTIVE_DAYS.equals(def.metric)) {
                progress = bestYearActiveDays;
                unlocked = bestYearActiveDays >= def.target;
                if (unlocked) unlockDate = firstDateYearActiveDays(days, (int) def.target);
            } else if (Achievement.METRIC_EVENT.equals(def.metric)) {
                String at = events.get(def.id);
                unlocked = (at != null) && !at.trim().isEmpty();
                progress = unlocked ? 1 : 0;
                if (unlocked) unlockDate = eventDate(at);
            }

            out.add(new Achievement(def.id, def.tier, def.title, def.description,
                    unlocked, unlockDate, progress, def.target));
        }
        return out;
    }

    /** 算徽章（不带范围汇总）。 */
    public List<Achievement> evaluate(Map<String, Object> state, Map<String, String> eventTimes) {
        return evaluate(state, null, eventTimes);
    }

    /** 每年累计番茄数（展示层用；key 是 "2026"）。 */
    public Map<String, Integer> yearPomodoros(Map<String, Object> state) {
        Summary.Index index = Summary.Index.build(state, rules, rules.localDate(),
                Summary.pomodoroMinutes(state));
        return yearTotals(index.days);
    }

    /** 每年有产出的天数（当天至少完成 1 个番茄；展示层用；key 是 "2026"）。 */
    public Map<String, Integer> yearActiveDays(Map<String, Object> state) {
        Summary.Index index = Summary.Index.build(state, rules, rules.localDate(),
                Summary.pomodoroMinutes(state));
        return yearActiveDays(index.days);
    }

    /* ---------------- 判定工具 ---------------- */

    /** 连做结果：最长长度 + 最早达到目标的那天。 */
    private static final class Streak {
        final int longest;
        final String firstDate;

        Streak(int longest, String firstDate) {
            this.longest = longest;
            this.firstDate = firstDate;
        }
    }

    /**
     * 连做：记录日期相邻两日差 1 天算连着。
     *
     * @param activeOnly true = 只算当天至少完成 1 个番茄的日子；false = 只算当天有记录的日子
     */
    private static Streak streak(List<Summary.DayRow> days, boolean activeOnly, int target) {
        int longest = 0;
        int run = 0;
        String prev = null;
        String first = "";
        for (Summary.DayRow row : days) {
            boolean hit = activeOnly ? (row.pomodoros > 0) : row.hasRecord;
            if (!hit) {
                prev = null;
                run = 0;
                continue;
            }
            run = (prev != null && row.date.equals(Stats.shiftDate(prev, 1))) ? run + 1 : 1;
            prev = row.date;
            if (run > longest) longest = run;
            if (first.isEmpty() && run >= target) first = row.date;
        }
        return new Streak(longest, first);
    }

    /** 累计口径最早达标的日期（每行贡献 pomodoros × perRow）。 */
    private static String firstDateCumulative(List<Summary.DayRow> days, int target, int perRow) {
        int cum = 0;
        for (Summary.DayRow row : days) {
            cum += row.pomodoros * perRow;
            if (cum >= target) return row.date;
        }
        return "";
    }

    /** 单日峰值口径最早达标的日期。 */
    private static String firstDateDaily(List<Summary.DayRow> days, int target) {
        for (Summary.DayRow row : days) {
            if (row.pomodoros >= target) return row.date;
        }
        return "";
    }

    /** 完成条目累计口径最早达标的日期。 */
    private static String firstDateTasks(List<Summary.ArchiveRow> archive, int target) {
        int cum = 0;
        for (Summary.ArchiveRow row : archive) {
            if (row.completed) cum++;
            if (cum >= target) return row.date;
        }
        return "";
    }

    /** 回顾四阶段全完成的最早一天。 */
    private static String firstDateFullReview(List<Summary.DayRow> days) {
        for (Summary.DayRow row : days) {
            if (row.fullReview) return row.date;
        }
        return "";
    }

    /**
     * 预估收敛：最早 7 天平均 |偏差| ≥ 4，且最近 7 天平均 |偏差| ≤ 2。
     *
     * 「最近 7 天」按历史往前扫：找出最早满足条件的那一天作为解锁日期。
     */
    private static String convergeDate(List<Summary.DayRow> days) {
        int n = days.size();
        if (n < 7) return "";
        double early = 0;
        for (int i = 0; i < 7; i++) early += Math.abs(days.get(i).estimateError);
        early /= 7.0;
        if (early < 4.0) return "";
        for (int i = 6; i < n; i++) {
            double sum = 0;
            for (int j = i - 6; j <= i; j++) sum += Math.abs(days.get(j).estimateError);
            if (sum / 7.0 <= 2.0) return days.get(i).date;
        }
        return "";
    }

    /** 每年累计番茄数。 */
    private static Map<String, Integer> yearTotals(List<Summary.DayRow> days) {
        Map<String, Integer> map = new LinkedHashMap<String, Integer>();
        for (Summary.DayRow row : days) {
            String year = yearOf(row.date);
            Integer cur = map.get(year);
            map.put(year, (cur == null) ? Integer.valueOf(row.pomodoros)
                    : Integer.valueOf(cur.intValue() + row.pomodoros));
        }
        return map;
    }

    /**
     * 每年有产出的天数（当天至少完成 1 个番茄）。
     *
     * 与 METRIC_RECORD_STREAK（week_full「连续七天都有记录」）不同：
     * 那个口径是「有记录行就算」，这里是「真的有产出才算」。
     */
    private static Map<String, Integer> yearActiveDays(List<Summary.DayRow> days) {
        Map<String, Integer> map = new LinkedHashMap<String, Integer>();
        for (Summary.DayRow row : days) {
            if (row.pomodoros <= 0) continue;
            String year = yearOf(row.date);
            Integer cur = map.get(year);
            map.put(year, Integer.valueOf((cur == null) ? 1 : cur.intValue() + 1));
        }
        return map;
    }

    /** 单年番茄数最早达标的日期（逐日升序扫，第一个达标的就是最早的）。 */
    private static String firstDateYearPomodoros(List<Summary.DayRow> days, int target) {
        Map<String, Integer> cum = new LinkedHashMap<String, Integer>();
        for (Summary.DayRow row : days) {
            String year = yearOf(row.date);
            Integer cur = cum.get(year);
            int next = (cur == null) ? row.pomodoros : cur.intValue() + row.pomodoros;
            cum.put(year, Integer.valueOf(next));
            if (next >= target) return row.date;
        }
        return "";
    }

    /** 单年有产出天数最早达标的日期。 */
    private static String firstDateYearActiveDays(List<Summary.DayRow> days, int target) {
        Map<String, Integer> cnt = new LinkedHashMap<String, Integer>();
        for (Summary.DayRow row : days) {
            if (row.pomodoros <= 0) continue;
            String year = yearOf(row.date);
            Integer cur = cnt.get(year);
            int next = (cur == null) ? 1 : cur.intValue() + 1;
            cnt.put(year, Integer.valueOf(next));
            if (next >= target) return row.date;
        }
        return "";
    }

    /** 事件时间取日期部分（ISO 时间或纯日期都行）。 */
    private static String eventDate(String iso) {
        String s = (iso == null) ? "" : iso.trim();
        if (s.length() >= 10 && s.charAt(4) == '-' && s.charAt(7) == '-') return s.substring(0, 10);
        return s;
    }

    private static String yearOf(String date) {
        return (date != null && date.length() >= 4) ? date.substring(0, 4) : "";
    }

    private static void mergeMax(Map<String, Integer> map, String key, int value) {
        Integer cur = map.get(key);
        if (cur == null || cur.intValue() < value) map.put(key, Integer.valueOf(value));
    }

    private static int maxValue(Map<String, Integer> map) {
        int max = 0;
        for (Integer v : map.values()) {
            if (v != null && v.intValue() > max) max = v.intValue();
        }
        return max;
    }
}
