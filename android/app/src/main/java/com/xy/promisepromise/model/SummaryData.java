package com.xy.promisepromise.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * 月 / 年总结的聚合结果（纯派生数据）。
 *
 * 领域层只读引擎状态算出这份结果，本身不落盘、不进同步白名单：
 * 两端各自用同一份 records / dayArchive 算出同样的数字。
 *
 * 口径与既有实现一致：
 *   - 专注分钟 = 番茄数 × settings.pomodoroMinutes（回顾页 focusMinutes 的往期口径）；
 *   - 计划 / 实际 / 完成率来自 dayArchive 的承诺明细快照（回顾页 promisesOf + renderPerformance）；
 *   - 连做按记录日期相邻两日差 1 天计；
 *   - 日均番茄数有两个分母：avgPerRecordDay（有记录天数，同 Stats 公式）与
 *     avgPerCalendarDay（自然日天数，含没记录的日子），不要混用。
 */
public final class SummaryData {

    /** Top 活动标题最多列出的条数。 */
    public static final int TOP_ACTIVITY_LIMIT = 5;

    /** 逐日一行（按日期升序）。 */
    public static final class DayPoint {
        /** 日期（yyyy-MM-dd）。 */
        public final String date;
        /** 当天完成的番茄数。 */
        public final int pomodoros;
        /** 当天预估偏差（正为高估，负为低估）。 */
        public final int estimateError;
        /** 当天追加预估次数。 */
        public final int reestimates;
        /** 当天是否做过回顾。 */
        public final boolean reviewed;
        /** 当天回顾四阶段是否全部完成。 */
        public final boolean fullReview;

        public DayPoint(String date, int pomodoros, int estimateError, int reestimates,
                        boolean reviewed, boolean fullReview) {
            this.date = (date == null) ? "" : date;
            this.pomodoros = pomodoros;
            this.estimateError = estimateError;
            this.reestimates = reestimates;
            this.reviewed = reviewed;
            this.fullReview = fullReview;
        }
    }

    /** 统计范围：年份是 "2026"，月份是 "2026-01"。 */
    public final String scope;
    /** 范围是否是一整年。 */
    public final boolean isYear;

    /** 范围内的番茄总数。 */
    public final int totalPomodoros;
    /** 范围内的专注总分钟（番茄数 × 当前番茄钟长度）。 */
    public final int totalMinutes;
    /** 至少完成 1 个番茄的天数。 */
    public final int activeDays;
    /** 范围覆盖的自然日天数（月份 28~31，年份 365~366）。 */
    public final int calendarDays;
    /**
     * 日均番茄数 = 番茄总数 ÷ 有记录天数。
     *
     * 与 engine/Stats.avgDailyPomodoros 同公式（sum ÷ count，count = 有记录天数），
     * 区别只在窗口：Stats 是近 N 日且不含当日，本字段是所选范围且含当日。
     */
    public final double avgPerRecordDay;
    /** 日均番茄数（另一种分母）= 番茄总数 ÷ 自然日天数（含没记录的日子）。 */
    public final double avgPerCalendarDay;

    /** 单日番茄数最高的那天的番茄数。 */
    public final int bestDayPomodoros;
    /** 单日番茄数最高的那天（没有记录时为空串）。 */
    public final String bestDay;

    /** 范围内最长的连续专注天数。 */
    public final int longestStreak;
    /** 以今天结尾的那一段连续专注天数（在范围内算）。 */
    public final int currentStreak;

    /** 预估偏差合计（正为高估，负为低估）。 */
    public final int totalEstimateError;
    /** 预估偏差绝对值的平均值（衡量偏得有多远）。 */
    public final double avgEstimateError;
    /** 追加预估次数合计。 */
    public final int reestimates;

    /** 承诺明细里的预留格合计（计划）。 */
    public final int tasksPlanned;
    /** 承诺明细里实际消耗格合计（实际）。 */
    public final int tasksUsed;
    /** 承诺明细里标记完成的条目数。 */
    public final int tasksDone;
    /** 承诺明细条目总数。 */
    public final int tasksTotal;
    /** 完成率（百分比，四舍五入；没有承诺时为 0）。 */
    public final int completionRate;

    /** 范围内有记录行的天数。 */
    public final int daysWithRecord;
    /** 范围内回顾四阶段全部完成的天数。 */
    public final int daysFullReview;

    /** 逐日明细（按日期升序）。 */
    public final List<DayPoint> daily;
    /** 用时最多的活动标题（按消耗格数排序，最多 TOP_ACTIVITY_LIMIT 条）。 */
    public final List<String> topActivityTitles;

    private SummaryData(Builder b) {
        this.scope = b.scope;
        this.isYear = b.isYear;
        this.totalPomodoros = b.totalPomodoros;
        this.totalMinutes = b.totalMinutes;
        this.activeDays = b.activeDays;
        this.calendarDays = b.calendarDays;
        this.avgPerRecordDay = b.avgPerRecordDay;
        this.avgPerCalendarDay = b.avgPerCalendarDay;
        this.bestDayPomodoros = b.bestDayPomodoros;
        this.bestDay = b.bestDay;
        this.longestStreak = b.longestStreak;
        this.currentStreak = b.currentStreak;
        this.totalEstimateError = b.totalEstimateError;
        this.avgEstimateError = b.avgEstimateError;
        this.reestimates = b.reestimates;
        this.tasksPlanned = b.tasksPlanned;
        this.tasksUsed = b.tasksUsed;
        this.tasksDone = b.tasksDone;
        this.tasksTotal = b.tasksTotal;
        this.completionRate = b.completionRate;
        this.daysWithRecord = b.daysWithRecord;
        this.daysFullReview = b.daysFullReview;
        this.daily = Collections.unmodifiableList(new ArrayList<DayPoint>(b.daily));
        this.topActivityTitles = Collections.unmodifiableList(new ArrayList<String>(b.topActivityTitles));
    }

    /** 逐日番茄数（按日期升序，给趋势图用）。 */
    public int[] dailyPomodoros() {
        int[] out = new int[daily.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = daily.get(i).pomodoros;
        }
        return out;
    }

    /** 范围内是否完全没有数据。 */
    public boolean isEmpty() {
        return totalPomodoros == 0 && tasksTotal == 0 && daysWithRecord == 0;
    }

    /** 聚合结果的装配器（字段多，用 builder 免去一长串位置参数）。 */
    public static final class Builder {
        private final String scope;
        private final boolean isYear;
        private int totalPomodoros;
        private int totalMinutes;
        private int activeDays;
        private int calendarDays;
        private double avgPerRecordDay;
        private double avgPerCalendarDay;
        private int bestDayPomodoros;
        private String bestDay = "";
        private int longestStreak;
        private int currentStreak;
        private int totalEstimateError;
        private double avgEstimateError;
        private int reestimates;
        private int tasksPlanned;
        private int tasksUsed;
        private int tasksDone;
        private int tasksTotal;
        private int completionRate;
        private int daysWithRecord;
        private int daysFullReview;
        private final List<DayPoint> daily = new ArrayList<DayPoint>();
        private final List<String> topActivityTitles = new ArrayList<String>();

        public Builder(String scope, boolean isYear) {
            this.scope = (scope == null) ? "" : scope;
            this.isYear = isYear;
        }

        public Builder totalPomodoros(int v) { totalPomodoros = v; return this; }
        public Builder totalMinutes(int v) { totalMinutes = v; return this; }
        public Builder activeDays(int v) { activeDays = v; return this; }
        public Builder calendarDays(int v) { calendarDays = v; return this; }
        public Builder avgPerRecordDay(double v) { avgPerRecordDay = v; return this; }
        public Builder avgPerCalendarDay(double v) { avgPerCalendarDay = v; return this; }
        public Builder bestDayPomodoros(int v) { bestDayPomodoros = v; return this; }
        public Builder bestDay(String v) { bestDay = (v == null) ? "" : v; return this; }
        public Builder longestStreak(int v) { longestStreak = v; return this; }
        public Builder currentStreak(int v) { currentStreak = v; return this; }
        public Builder totalEstimateError(int v) { totalEstimateError = v; return this; }
        public Builder avgEstimateError(double v) { avgEstimateError = v; return this; }
        public Builder reestimates(int v) { reestimates = v; return this; }
        public Builder tasksPlanned(int v) { tasksPlanned = v; return this; }
        public Builder tasksUsed(int v) { tasksUsed = v; return this; }
        public Builder tasksDone(int v) { tasksDone = v; return this; }
        public Builder tasksTotal(int v) { tasksTotal = v; return this; }
        public Builder completionRate(int v) { completionRate = v; return this; }
        public Builder daysWithRecord(int v) { daysWithRecord = v; return this; }
        public Builder daysFullReview(int v) { daysFullReview = v; return this; }
        public Builder daily(List<DayPoint> v) {
            daily.clear();
            if (v != null) daily.addAll(v);
            return this;
        }
        public Builder topActivityTitles(List<String> v) {
            topActivityTitles.clear();
            if (v != null) topActivityTitles.addAll(v);
            return this;
        }

        public SummaryData build() {
            return new SummaryData(this);
        }
    }
}
