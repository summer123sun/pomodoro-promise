package com.xy.promisepromise.engine;

import com.xy.promisepromise.model.SummaryData;

import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 月 / 年总结的聚合器（纯读）。
 *
 * 只读引擎状态，不写任何字段，也不碰同步白名单：
 * 两端拿同一份 records / dayArchive 各自算，数字自然一致。
 *
 * 口径全部对齐既有实现：
 *   - 专注分钟 = 番茄数 × settings.pomodoroMinutes（回顾页 focusMinutes 的往期口径）；
 *   - 计划 / 实际 / 完成率来自今天的活承诺 + 往期按天归档的快照（回顾页 promisesOf + renderPerformance）；
 *   - 连做按记录日期相邻两日差 1 天计（Stats.shiftDate 判相邻）；
 *   - 日均番茄数 = 番茄总数 ÷ 有记录天数（与 engine/Stats.avgDailyPomodoros 同公式）。
 */
public final class Summary {

    /** 每日回顾四阶段（与回顾页、AI 摘要一致）。 */
    public static final String[] STAGES = { "tracked", "recorded", "processed", "visualized" };

    private final Clock clock;
    private final Rules rules;

    public Summary(Clock clock, Rules rules) {
        this.clock = clock;
        this.rules = rules;
    }

    /** 今天（本地自然日 yyyy-MM-dd）。 */
    public String today() {
        return rules.localDate();
    }

    /**
     * 某个月的汇总。
     *
     * @param yyyyMM 形如 "2026-01"（也接受 "202601"）；格式不对时返回空结果
     */
    public SummaryData month(Map<String, Object> state, String yyyyMM) {
        return build(state, normalizeMonth(yyyyMM), false);
    }

    /**
     * 某一年的汇总。
     *
     * @param yyyy 形如 "2026"；格式不对时返回空结果
     */
    public SummaryData year(Map<String, Object> state, String yyyy) {
        return build(state, normalizeYear(yyyy), true);
    }

    /** 月份范围规范化：返回 "yyyy-MM"，认不出来时返回空串。 */
    static String normalizeMonth(String raw) {
        String s = (raw == null) ? "" : raw.trim();
        if (s.matches("\\d{4}-\\d{2}")) return s;
        if (s.matches("\\d{6}")) return s.substring(0, 4) + "-" + s.substring(4, 6);
        return "";
    }

    /** 年份范围规范化：返回 "yyyy"，认不出来时返回空串。 */
    static String normalizeYear(String raw) {
        String s = (raw == null) ? "" : raw.trim();
        return s.matches("\\d{4}") ? s : "";
    }

    /** 当前番茄钟长度（分钟）；没设置时按 25 分钟算。 */
    static int pomodoroMinutes(Map<String, Object> state) {
        Map<String, Object> settings = Values.asMap(state == null ? null : state.get("settings"));
        long v = Values.lng(settings, "pomodoroMinutes", 25);
        return (int) Math.max(0, v);
    }

    /* ---------------- 聚合 ---------------- */

    private SummaryData build(Map<String, Object> state, String scope, boolean isYear) {
        SummaryData.Builder b = new SummaryData.Builder(scope, isYear);
        if (scope.isEmpty()) return b.build();

        Index index = Index.build(state, rules, today(), pomodoroMinutes(state));
        List<DayRow> rows = index.rowsIn(scope);

        int total = 0;
        int activeDays = 0;
        int best = 0;
        String bestDay = "";
        int totalError = 0;
        int absError = 0;
        int errorDays = 0;
        int reestimates = 0;
        int daysWithRecord = 0;
        int daysFullReview = 0;
        List<SummaryData.DayPoint> daily = new ArrayList<SummaryData.DayPoint>();

        for (DayRow row : rows) {
            total += row.pomodoros;
            if (row.pomodoros > 0) activeDays++;
            if (row.pomodoros > best) {
                best = row.pomodoros;
                bestDay = row.date;
            }
            totalError += row.estimateError;
            absError += Math.abs(row.estimateError);
            errorDays++;
            reestimates += row.reestimates;
            if (row.hasRecord) daysWithRecord++;
            if (row.fullReview) daysFullReview++;
            daily.add(new SummaryData.DayPoint(row.date, row.pomodoros, row.estimateError,
                    row.reestimates, row.reviewed, row.fullReview));
        }

        int minutes = index.pomodoroMinutes;
        int calendarDays = isYear ? daysInYear(scope) : daysInMonth(scope);

        // 任务口径：今天的活承诺 + 往期按天归档的快照（回顾页 promisesOf + renderPerformance）
        int tasksTotal = 0;
        int tasksDone = 0;
        int tasksPlanned = 0;
        int tasksUsed = 0;
        Map<String, int[]> byTitle = new LinkedHashMap<String, int[]>();
        for (ArchiveRow row : index.archiveIn(scope)) {
            tasksTotal++;
            if (row.completed) tasksDone++;
            tasksPlanned += row.reserved;
            tasksUsed += row.used;
            if (row.title.isEmpty()) continue;
            int[] agg = byTitle.get(row.title);
            if (agg == null) {
                agg = new int[]{ 0, 0 };
                byTitle.put(row.title, agg);
            }
            agg[0] += row.used;
            if (row.completed) agg[1]++;
        }

        return b
                .totalPomodoros(total)
                .totalMinutes(total * minutes)
                .activeDays(activeDays)
                .calendarDays(calendarDays)
                .avgPerRecordDay(daysWithRecord > 0 ? ((double) total / daysWithRecord) : 0)
                .avgPerCalendarDay(calendarDays > 0 ? ((double) total / calendarDays) : 0)
                .bestDayPomodoros(best)
                .bestDay(bestDay)
                .longestStreak(longestStreak(rows, true))
                .currentStreak(currentStreak(index.days, today()))
                .totalEstimateError(totalError)
                .avgEstimateError(errorDays > 0 ? ((double) absError / errorDays) : 0)
                .reestimates(reestimates)
                .tasksPlanned(tasksPlanned)
                .tasksUsed(tasksUsed)
                .tasksDone(tasksDone)
                .tasksTotal(tasksTotal)
                .completionRate(tasksTotal > 0 ? (int) Math.round(tasksDone * 100.0 / tasksTotal) : 0)
                .daysWithRecord(daysWithRecord)
                .daysFullReview(daysFullReview)
                .daily(daily)
                .topActivityTitles(topTitles(byTitle))
                .build();
    }

    /** 用时最多的活动标题：先按消耗格数，再按完成条数，最后按标题。 */
    private static List<String> topTitles(Map<String, int[]> byTitle) {
        List<String> names = new ArrayList<String>(byTitle.keySet());
        Collections.sort(names, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int[] x = byTitle.get(a);
                int[] y = byTitle.get(b);
                if (x[0] != y[0]) return (x[0] < y[0]) ? 1 : -1;
                if (x[1] != y[1]) return (x[1] < y[1]) ? 1 : -1;
                return a.compareTo(b);
            }
        });
        List<String> out = new ArrayList<String>();
        for (String name : names) {
            if (out.size() >= SummaryData.TOP_ACTIVITY_LIMIT) break;
            out.add(name);
        }
        return out;
    }

    /**
     * 最长连做（所看范围内）。
     *
     * @param activeOnly true = 只算当天至少完成 1 个番茄的日子；false = 只算当天有记录的日子
     */
    static int longestStreak(List<DayRow> rows, boolean activeOnly) {
        int longest = 0;
        int run = 0;
        String prev = null;
        for (DayRow row : rows) {
            if (!hit(row, activeOnly)) {
                prev = null;
                run = 0;
                continue;
            }
            run = (prev != null && row.date.equals(Stats.shiftDate(prev, 1))) ? run + 1 : 1;
            prev = row.date;
            if (run > longest) longest = run;
        }
        return longest;
    }

    /**
     * 当前连做：以今天结尾的那一段。
     *
     * 走全量历史（不受所看范围限制），与徽章 streak2 / streak7 的口径一致：
     * 看 1 月和看全年的当前连做数相同。
     */
    static int currentStreak(List<DayRow> rows, String today) {
        if (today == null || today.isEmpty()) return 0;
        int run = 0;
        String prev = null;
        String lastDate = null;
        for (DayRow row : rows) {
            if (row.date.compareTo(today) > 0) continue;
            if (!hit(row, true)) {
                prev = null;
                run = 0;
                continue;
            }
            run = (prev != null && row.date.equals(Stats.shiftDate(prev, 1))) ? run + 1 : 1;
            prev = row.date;
            lastDate = row.date;
        }
        if (!today.equals(lastDate)) return 0;
        return run;
    }

    private static boolean hit(DayRow row, boolean activeOnly) {
        return activeOnly ? (row.pomodoros > 0) : row.hasRecord;
    }

    /** 某月天数（scope 形如 "2026-01"）。 */
    static int daysInMonth(String scope) {
        try {
            Calendar cal = Calendar.getInstance();
            cal.clear();
            cal.set(Calendar.YEAR, Integer.parseInt(scope.substring(0, 4)));
            cal.set(Calendar.MONTH, Integer.parseInt(scope.substring(5, 7)) - 1);
            cal.set(Calendar.DAY_OF_MONTH, 1);
            return cal.getActualMaximum(Calendar.DAY_OF_MONTH);
        } catch (RuntimeException e) {
            return 30;
        }
    }

    /** 某年天数（scope 形如 "2026"，闰年 366 天）。 */
    static int daysInYear(String scope) {
        try {
            Calendar cal = Calendar.getInstance();
            cal.clear();
            cal.set(Calendar.YEAR, Integer.parseInt(scope));
            cal.set(Calendar.MONTH, Calendar.JANUARY);
            cal.set(Calendar.DAY_OF_MONTH, 1);
            return cal.getActualMaximum(Calendar.DAY_OF_YEAR);
        } catch (RuntimeException e) {
            return 365;
        }
    }

    /* ---------------- 数据底座（引擎与成就规则共用） ---------------- */

    /** 一天一行（记录表的一行 + 当天的活数据）。 */
    static final class DayRow {
        final String date;
        final int pomodoros;
        final int estimateError;
        final int reestimates;
        final boolean reviewed;
        final boolean fullReview;
        /** 当天是否有记录行（今天恒算有：/api/records 的 today 行总是存在）。 */
        final boolean hasRecord;

        DayRow(String date, int pomodoros, int estimateError, int reestimates,
               boolean reviewed, boolean fullReview, boolean hasRecord) {
            this.date = (date == null) ? "" : date;
            this.pomodoros = pomodoros;
            this.estimateError = estimateError;
            this.reestimates = reestimates;
            this.reviewed = reviewed;
            this.fullReview = fullReview;
            this.hasRecord = hasRecord;
        }
    }

    /** 承诺明细快照的一行。 */
    static final class ArchiveRow {
        final String date;
        final String title;
        final boolean completed;
        final int used;
        final int reserved;

        ArchiveRow(String date, String title, boolean completed, int used, int reserved) {
            this.date = (date == null) ? "" : date;
            this.title = (title == null) ? "" : title;
            this.completed = completed;
            this.used = used;
            this.reserved = reserved;
        }
    }

    /** 全量历史索引（记录 + 归档 + 今天的活数据），按日期升序。 */
    static final class Index {
        final List<DayRow> days;
        final List<ArchiveRow> archive;
        final int pomodoroMinutes;

        private Index(List<DayRow> days, List<ArchiveRow> archive, int pomodoroMinutes) {
            this.days = days;
            this.archive = archive;
            this.pomodoroMinutes = pomodoroMinutes;
        }

        static Index build(Map<String, Object> state, Rules rules, String today, int pomodoroMinutes) {
            Map<String, DayRow> byDate = new LinkedHashMap<String, DayRow>();
            Map<String, Object> todayMap = null;
            List<Object> todayCommitted = null;
            String todayDate = "";

            if (state != null) {
                List<Object> records = Values.asList(state.get("records"));
                if (records != null) {
                    for (Object o : records) {
                        Map<String, Object> rec = Values.asMap(o);
                        if (rec == null) continue;
                        String date = Values.str(rec, "date", "");
                        if (date.isEmpty()) continue;
                        byDate.put(date, new DayRow(date,
                                (int) Values.lng(rec, "pomodoros", 0),
                                (int) Values.lng(rec, "estimateError", 0),
                                (int) Values.lng(rec, "reestimates", 0),
                                Values.truthy(rec.get("reviewed")),
                                fullReview(rec),
                                true));
                    }
                }

                // 今天恒有一行（与 /api/records 的 today 行同口径）：
                // 番茄数取活数据，偏差与追加预估取今天的活承诺，回顾状态取记录行。
                todayMap = Values.asMap(state.get("today"));
                if (todayMap != null) {
                    todayDate = Values.str(todayMap, "date", "");
                    boolean sameDay = today == null || today.isEmpty() || today.equals(todayDate);
                    if (!todayDate.isEmpty() && sameDay) {
                        todayCommitted = Values.asList(todayMap.get("committed"));
                        int live = (int) Values.lng(todayMap, "pomodorosCompleted", 0);
                        DayRow old = byDate.get(todayDate);
                        Map<String, Object> rec = (rules == null) ? null
                                : rules.recordFor(state, todayDate);
                        int error = (todayCommitted == null || todayCommitted.isEmpty())
                                ? ((old == null) ? 0 : old.estimateError)
                                : (int) Rules.computeEstimateError(todayCommitted);
                        int reestimates = (todayCommitted == null || todayCommitted.isEmpty())
                                ? ((old == null) ? 0 : old.reestimates)
                                : (int) Rules.countReestimates(todayCommitted);
                        byDate.put(todayDate, new DayRow(todayDate,
                                (old == null) ? live : Math.max(old.pomodoros, live),
                                error,
                                reestimates,
                                (rec != null) && Values.truthy(rec.get("reviewed")),
                                fullReview(rec),
                                true));
                    } else {
                        todayDate = "";
                    }
                }
            }

            List<DayRow> days = new ArrayList<DayRow>(byDate.values());
            Collections.sort(days, new Comparator<DayRow>() {
                @Override
                public int compare(DayRow a, DayRow b) {
                    return a.date.compareTo(b.date);
                }
            });

            List<ArchiveRow> archive = new ArrayList<ArchiveRow>();
            boolean todayArchived = false;
            Map<String, Object> arch = Values.asMap(state == null ? null : state.get(Rules.KEY_DAY_ARCHIVE));
            if (arch != null) {
                List<String> dates = new ArrayList<String>(arch.keySet());
                Collections.sort(dates);
                for (String date : dates) {
                    List<Object> list = Values.asList(arch.get(date));
                    if (list == null) continue;
                    if (!list.isEmpty() && date.equals(todayDate)) todayArchived = true;
                    for (Object o : list) {
                        Map<String, Object> e = Values.asMap(o);
                        if (e == null) continue;
                        archive.add(new ArchiveRow(date,
                                Values.str(e, "title", ""),
                                Values.truthy(e.get("completed")),
                                (int) Values.lng(e, "used", 0),
                                (int) Values.lng(e, "reserved", 0)));
                    }
                }
            }

            // 今天的活承诺（回顾页 promisesOf 的口径：今天用活数据、往期用归档快照）。
            // 归档里已经有今天时以归档为准，不重复计数。
            if (!todayArchived && !todayDate.isEmpty() && todayCommitted != null) {
                for (Object o : todayCommitted) {
                    Map<String, Object> entry = Values.asMap(o);
                    if (entry == null) continue;
                    archive.add(new ArchiveRow(todayDate,
                            Values.str(entry, "title", ""),
                            Values.truthy(entry.get("completed")),
                            (int) Rules.consumedSlots(entry),
                            (int) Rules.reservedSlots(entry)));
                }
                // 活承诺补在末尾，今天本来就是最新的一天，排一次序更稳
                Collections.sort(archive, new Comparator<ArchiveRow>() {
                    @Override
                    public int compare(ArchiveRow a, ArchiveRow b) {
                        return a.date.compareTo(b.date);
                    }
                });
            }

            return new Index(days, archive, pomodoroMinutes);
        }

        /** 范围内的逐日行（按日期升序）。 */
        List<DayRow> rowsIn(String scope) {
            List<DayRow> out = new ArrayList<DayRow>();
            for (DayRow row : days) {
                if (row.date.startsWith(scope)) out.add(row);
            }
            return out;
        }

        /** 范围内的承诺明细快照行（按日期升序）。 */
        List<ArchiveRow> archiveIn(String scope) {
            List<ArchiveRow> out = new ArrayList<ArchiveRow>();
            for (ArchiveRow row : archive) {
                if (row.date.startsWith(scope)) out.add(row);
            }
            return out;
        }

        /** 回顾四阶段是否全部完成。 */
        static boolean fullReview(Map<String, Object> rec) {
            if (rec == null) return false;
            Map<String, Object> stages = Values.asMap(rec.get("stages"));
            if (stages == null) return false;
            for (String stage : STAGES) {
                if (!Values.truthy(stages.get(stage))) return false;
            }
            return true;
        }
    }
}
