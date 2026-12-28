package com.xy.promisepromise.ai;

import com.xy.promisepromise.model.ActivityItem;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.RecordRow;
import com.xy.promisepromise.model.Stats;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 发送给模型的统计摘要（需求 §1.3「只发名称与统计，不发原始逐条记录文本」）。
 *
 * 摘要里只有聚合数字与活动名称，不含任何逐条记录原文、打断事项文本或备注。
 * 本类是纯 Java 数据载体，JVM 单元测试可直接构造并断言提示词内容边界。
 */
public final class AiSummary {

    /** 统计窗口：近 7 个自然日（含今天）。 */
    public static final int WINDOW_DAYS = 7;

    /** 活动名称清单最多列出的条数（超出部分只计入总数，避免请求体过大）。 */
    public static final int MAX_ACTIVITY_LINES = 30;

    /** 每日回顾四步（与回顾页一致）。 */
    public static final String[] STAGES = { "tracked", "recorded", "processed", "visualized" };

    /** 近 7 日逐日摘要行（形如「2026-12-28：番茄 5 个 · 预估偏差 +2 · 追加预估 1 次 · 回顾 4/4 步」）。 */
    public final List<String> dailyLines;

    /** 日均番茄数。 */
    public final double avgDailyPomodoros;

    /** 平均每活动番茄数。 */
    public final double avgPomodorosPerActivity;

    /** 平均滞留天数。 */
    public final double avgLeadTimeDays;

    /** 窗口内预估偏差合计（正为高估，负为低估）。 */
    public final int totalEstimateError;

    /** 窗口内追加预估次数合计。 */
    public final int totalReestimates;

    /** 窗口内有记录的天数。 */
    public final int daysWithRecord;

    /** 窗口内四步回顾全部完成的天数。 */
    public final int daysWithFullReview;

    /** 活动总数（未截断前的真实条数）。 */
    public final int activityCount;

    /** 活动清单行（形如「客厅整洁（预估 3 个番茄）」，最多 {@value #MAX_ACTIVITY_LINES} 行）。 */
    public final List<String> activityLines;

    public AiSummary(List<String> dailyLines, double avgDailyPomodoros, double avgPomodorosPerActivity,
                     double avgLeadTimeDays, int totalEstimateError, int totalReestimates,
                     int daysWithRecord, int daysWithFullReview, int activityCount,
                     List<String> activityLines) {
        this.dailyLines = (dailyLines == null) ? new ArrayList<String>() : dailyLines;
        this.avgDailyPomodoros = avgDailyPomodoros;
        this.avgPomodorosPerActivity = avgPomodorosPerActivity;
        this.avgLeadTimeDays = avgLeadTimeDays;
        this.totalEstimateError = totalEstimateError;
        this.totalReestimates = totalReestimates;
        this.daysWithRecord = daysWithRecord;
        this.daysWithFullReview = daysWithFullReview;
        this.activityCount = activityCount;
        this.activityLines = (activityLines == null) ? new ArrayList<String>() : activityLines;
    }

    /** 空摘要（没有任何数据时）。 */
    public static AiSummary empty() {
        return new AiSummary(new ArrayList<String>(), 0, 0, 0, 0, 0, 0, 0, 0, new ArrayList<String>());
    }

    /**
     * 从应用状态构造摘要。
     *
     * @param todayIso  今天日期（yyyy-MM-dd）
     * @param records   历史每日记录行（不含今天）
     * @param todayRow  今天的记录行（可为 null）
     * @param stats     引擎统计（可为 null）
     * @param state     当前完整状态（可为 null；提供活动清单与今日番茄数）
     */
    public static AiSummary build(String todayIso, List<RecordRow> records, RecordRow todayRow,
                                  Stats stats, AppState state) {
        String today = (todayIso == null || todayIso.trim().isEmpty())
                ? LocalDate.now().toString() : todayIso.trim();

        Map<String, RecordRow> byDate = new LinkedHashMap<String, RecordRow>();
        if (records != null) {
            for (RecordRow row : records) {
                if (row == null || row.date == null || row.date.isEmpty()) continue;
                byDate.put(row.date, row);
            }
        }
        if (todayRow != null && todayRow.date != null && !todayRow.date.isEmpty()) {
            byDate.put(todayRow.date, todayRow);
        }

        int todayPomodoros = 0;
        List<ActivityItem> activities = new ArrayList<ActivityItem>();
        if (state != null) {
            if (state.today != null) todayPomodoros = state.today.pomodorosCompleted;
            if (state.activityList != null) activities = state.activityList;
        }

        List<String> dailyLines = new ArrayList<String>();
        int errorSum = 0;
        int reestimateSum = 0;
        int daysWithRecord = 0;
        int daysWithFullReview = 0;

        LocalDate end = parseDate(today);
        for (int i = WINDOW_DAYS - 1; i >= 0; i--) {
            LocalDate day = (end == null) ? null : end.minusDays(i);
            String iso = (day == null) ? today : day.toString();
            RecordRow row = byDate.get(iso);
            int pomodoros = 0;
            int error = 0;
            int reestimates = 0;
            int stages = 0;
            if (row != null) {
                pomodoros = row.pomodoros;
                error = row.estimateError;
                reestimates = row.reestimates;
                for (String stage : STAGES) {
                    if (row.stageDone(stage)) stages++;
                }
                daysWithRecord++;
                if (stages == STAGES.length) daysWithFullReview++;
            } else if (iso.equals(today)) {
                pomodoros = todayPomodoros;
            }
            errorSum += error;
            reestimateSum += reestimates;
            dailyLines.add(iso + "：番茄 " + pomodoros + " 个 · 预估偏差 " + signed(error)
                    + " · 追加预估 " + reestimates + " 次 · 回顾 " + stages + "/" + STAGES.length + " 步");
        }

        List<String> activityLines = new ArrayList<String>();
        for (ActivityItem a : activities) {
            if (a == null) continue;
            String title = (a.title == null) ? "" : a.title.trim();
            if (title.isEmpty()) continue;
            activityLines.add(title + "（预估 " + a.estimate + " 个番茄）");
        }
        int activityCount = activityLines.size();
        if (activityLines.size() > MAX_ACTIVITY_LINES) {
            activityLines = new ArrayList<String>(activityLines.subList(0, MAX_ACTIVITY_LINES));
        }

        double avgDaily = (stats == null) ? 0 : stats.avgDailyPomodoros;
        double avgPerActivity = (stats == null) ? 0 : stats.avgPomodorosPerActivity;
        double avgLead = (stats == null) ? 0 : stats.avgLeadTimeDays;

        return new AiSummary(dailyLines, avgDaily, avgPerActivity, avgLead,
                errorSum, reestimateSum, daysWithRecord, daysWithFullReview,
                activityCount, activityLines);
    }

    /** 正数带加号，便于阅读预估偏差方向。 */
    public static String signed(int value) {
        return (value > 0) ? ("+" + value) : String.valueOf(value);
    }

    /** 小数保留两位（去掉多余的 0）。 */
    public static String num(double value) {
        double d = Math.round(value * 100d) / 100d;
        if (d == Math.rint(d)) return String.valueOf((long) d);
        return String.valueOf(d);
    }

    private static LocalDate parseDate(String iso) {
        if (iso == null || iso.length() < 10) return null;
        try {
            return LocalDate.parse(iso.substring(0, 10));
        } catch (RuntimeException e) {
            return null;
        }
    }
}
