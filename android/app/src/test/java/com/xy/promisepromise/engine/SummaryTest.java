package com.xy.promisepromise.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.model.SummaryData;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 月 / 年总结聚合的单测。
 *
 * 覆盖：空状态、单日、跨月跨年不算连做、连做中断与重连、最长 / 当前连做、
 * 分钟换算（改番茄钟长度后按新设置算）、回顾四阶段判定、完成率与计划 / 实际口径。
 */
public class SummaryTest {

    private static final String TODAY = "2026-03-15";

    /** 某个自然日的本地正午（避免跨时区落日前后边界）。 */
    private static long msOf(String isoDate) {
        return LocalDate.parse(isoDate).atStartOfDay(ZoneId.systemDefault())
                .plusHours(12).toInstant().toEpochMilli();
    }

    private static Summary summaryAt(String isoDate) {
        Clock clock = new FixedClock(msOf(isoDate));
        return new Summary(clock, new Rules(clock));
    }

    /* ---------------- 数据构造 ---------------- */

    private static Map<String, Object> rec(String date, int pomodoros) {
        return rec(date, pomodoros, 0, false);
    }

    private static Map<String, Object> rec(String date, int pomodoros, int error, boolean fullReview) {
        Map<String, Object> r = new LinkedHashMap<String, Object>();
        r.put("date", date);
        r.put("pomodoros", Values.L(pomodoros));
        r.put("estimateError", Values.L(error));
        r.put("reestimates", Values.L(0));
        r.put("reviewed", Boolean.valueOf(fullReview));
        Map<String, Object> stages = new LinkedHashMap<String, Object>();
        stages.put("tracked", Boolean.TRUE);
        stages.put("recorded", Boolean.TRUE);
        stages.put("processed", Boolean.TRUE);
        stages.put("visualized", Boolean.valueOf(fullReview));
        r.put("stages", stages);
        return r;
    }

    private static Map<String, Object> state(int minutes, List<Object> records,
                                             Map<String, Object> archive) {
        Map<String, Object> s = new LinkedHashMap<String, Object>();
        Map<String, Object> settings = new LinkedHashMap<String, Object>();
        settings.put("pomodoroMinutes", Values.L(minutes));
        s.put("settings", settings);
        s.put("records", records);
        if (archive != null) s.put(Rules.KEY_DAY_ARCHIVE, archive);
        return s;
    }

    private static Map<String, Object> state(int minutes, List<Object> records) {
        return state(minutes, records, null);
    }

    /** 今天的活承诺条目（slots 形态，used / reserved 由 Rules 从 slots 推）。 */
    private static Map<String, Object> liveEntry(String title, boolean completed,
                                                  int filled, int boxes) {
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        e.put("activityId", "a_" + title);
        e.put("title", title);
        e.put("completed", Boolean.valueOf(completed));
        List<Object> slots = new ArrayList<Object>();
        for (int i = 0; i < boxes; i++) {
            Map<String, Object> s = new LinkedHashMap<String, Object>();
            s.put("kind", Rules.KIND_BOX);
            s.put("filled", Boolean.valueOf(i < filled));
            slots.add(s);
        }
        e.put("slots", slots);
        e.put("reestimateLevel", Values.L(0));
        return e;
    }

    /** 给状态装上今天的活数据。 */
    private static Map<String, Object> withToday(Map<String, Object> state, String date,
                                                  int pomodoros, Object... committed) {
        Map<String, Object> today = new LinkedHashMap<String, Object>();
        today.put("date", date);
        today.put("pomodorosCompleted", Values.L(pomodoros));
        List<Object> list = new ArrayList<Object>();
        for (Object c : committed) list.add(c);
        today.put("committed", list);
        state.put("today", today);
        return state;
    }

    private static List<Object> records(Object... recs) {
        List<Object> out = new ArrayList<Object>();
        for (Object r : recs) out.add(r);
        return out;
    }

    private static Map<String, Object> archive() {
        return new LinkedHashMap<String, Object>();
    }

    private static void addEntry(Map<String, Object> archive, String date, String title,
                                 boolean completed, int used, int reserved) {
        Map<String, Object> e = new LinkedHashMap<String, Object>();
        e.put("activityId", "a_" + title);
        e.put("title", title);
        e.put("completed", Boolean.valueOf(completed));
        e.put("used", Values.L(used));
        e.put("reserved", Values.L(reserved));
        e.put("category", Rules.CAT_PLANNED);
        e.put("deadline", null);
        List<Object> list = Values.asList(archive.get(date));
        if (list == null) {
            list = new ArrayList<Object>();
            archive.put(date, list);
        }
        list.add(e);
    }

    /* ---------------- 用例 ---------------- */

    @Test
    public void 空状态汇总全为零() {
        Summary summary = summaryAt(TODAY);
        SummaryData data = summary.month(state(25, records()), "2026-03");

        assertEquals("2026-03", data.scope);
        assertFalse(data.isYear);
        assertEquals(0, data.totalPomodoros);
        assertEquals(0, data.totalMinutes);
        assertEquals(0, data.activeDays);
        assertEquals(0, data.daysWithRecord);
        assertEquals(0, data.daysFullReview);
        assertEquals(0, data.tasksTotal);
        assertEquals(0, data.completionRate);
        assertEquals("3 月有 31 天", 31, data.calendarDays);
        assertEquals(0, data.avgPerRecordDay, 1e-9);
        assertEquals(0, data.avgPerCalendarDay, 1e-9);
        assertTrue("空数据", data.isEmpty());
        assertTrue("逐日明细为空", data.daily.isEmpty());
    }

    @Test
    public void 范围格式不对时返回空结果() {
        Summary summary = summaryAt(TODAY);
        SummaryData month = summary.month(state(25, records(rec("2026-03-02", 3))), "三月");
        SummaryData year = summary.year(state(25, records(rec("2026-03-02", 3))), "26");

        assertEquals("", month.scope);
        assertEquals(0, month.totalPomodoros);
        assertEquals("", year.scope);
        assertEquals(0, year.totalPomodoros);
    }

    @Test
    public void 单日汇总() {
        Summary summary = summaryAt(TODAY);
        SummaryData data = summary.month(state(25, records(rec("2026-03-02", 3))), "2026-03");

        assertEquals(3, data.totalPomodoros);
        assertEquals("3 个番茄 × 25 分钟", 75, data.totalMinutes);
        assertEquals(1, data.activeDays);
        assertEquals(1, data.daysWithRecord);
        assertEquals(3, data.bestDayPomodoros);
        assertEquals("2026-03-02", data.bestDay);
        assertEquals("日均按有记录天数（同 Stats 公式）", 3.0, data.avgPerRecordDay, 1e-9);
        assertEquals("日均按自然日摊薄", 3.0 / 31, data.avgPerCalendarDay, 1e-9);
        assertEquals(1, data.daily.size());
        assertEquals(3, data.daily.get(0).pomodoros);
    }

    @Test
    public void 月份范围只算本月的记录() {
        Summary summary = summaryAt(TODAY);
        SummaryData jan = summary.month(state(25, records(
                rec("2026-01-05", 2), rec("2026-02-05", 5), rec("2026-03-05", 1))), "2026-01");

        assertEquals(2, jan.totalPomodoros);
        assertEquals(1, jan.activeDays);
        assertEquals(1, jan.daily.size());
        assertEquals("2026-01-05", jan.daily.get(0).date);
    }

    @Test
    public void 跨月不算连做() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> s = state(25, records(rec("2026-01-31", 2), rec("2026-02-01", 2)));

        // 连做按所看的范围算：2/1 不在 1 月里，1 月只有 1/31 一天
        assertEquals("1 月只算得到 1/31", 1, summary.month(s, "2026-01").longestStreak);
        assertEquals("2 月只算得到 2/1", 1, summary.month(s, "2026-02").longestStreak);
        // 年视图里这两天是相邻的自然日（差 1 天），按 PLAN §4 算连着
        SummaryData year = summary.year(s, "2026");
        assertEquals("相邻两天算连着", 2, year.longestStreak);
        assertEquals(4, year.totalPomodoros);
        assertEquals(365, year.calendarDays);
    }

    @Test
    public void 跨年不算连做() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> s = state(25, records(rec("2025-12-31", 2), rec("2026-01-01", 2)));

        assertEquals("2025 与 2026 之间断开", 1, summary.year(s, "2025").longestStreak);
        assertEquals("2025 与 2026 之间断开", 1, summary.year(s, "2026").longestStreak);
        assertEquals(2, summary.year(s, "2025").totalPomodoros);
        assertEquals(2, summary.year(s, "2026").totalPomodoros);
    }

    @Test
    public void 连做中断之后可以重连() {
        Summary summary = summaryAt("2026-01-07");
        SummaryData data = summary.month(state(25, records(
                rec("2026-01-01", 1), rec("2026-01-02", 1),
                rec("2026-01-05", 1), rec("2026-01-06", 1), rec("2026-01-07", 1))), "2026-01");

        assertEquals("最长一段是 1/5~1/7", 3, data.longestStreak);
        assertEquals("今天有产出，当前连做 3 天", 3, data.currentStreak);
    }

    @Test
    public void 当前连做以今天结尾() {
        Summary summary = summaryAt("2026-01-10");
        SummaryData data = summary.month(state(25, records(
                rec("2026-01-08", 1), rec("2026-01-09", 1))), "2026-01");

        assertEquals(2, data.longestStreak);
        assertEquals("今天还没专注，当前连做归零", 0, data.currentStreak);
    }

    @Test
    public void 有番茄才算连做() {
        Summary summary = summaryAt("2026-01-10");
        SummaryData data = summary.month(state(25, records(
                rec("2026-01-08", 1), rec("2026-01-09", 0), rec("2026-01-10", 1))), "2026-01");

        assertEquals("中间那天没有番茄，连做断开", 1, data.longestStreak);
        assertEquals(1, data.currentStreak);
        assertEquals("有记录的天数照算", 3, data.daysWithRecord);
        assertEquals("有番茄的天数", 2, data.activeDays);
    }

    @Test
    public void 分钟按当前番茄钟长度换算() {
        Summary summary = summaryAt(TODAY);
        List<Object> recs = records(rec("2026-03-02", 3));

        assertEquals(75, summary.month(state(25, recs), "2026-03").totalMinutes);
        assertEquals("改成 50 分钟按新设置算", 150,
                summary.month(state(50, recs), "2026-03").totalMinutes);
        assertEquals("改成 30 分钟按新设置算", 90,
                summary.month(state(30, recs), "2026-03").totalMinutes);
    }

    @Test
    public void 回顾四阶段全完成才算完整回顾() {
        Summary summary = summaryAt(TODAY);
        SummaryData data = summary.month(state(25, records(
                rec("2026-03-02", 2, 0, true),
                rec("2026-03-03", 2, 0, false))), "2026-03");

        assertEquals("只有四阶段全 true 的那天算", 1, data.daysFullReview);
        assertEquals(2, data.daysWithRecord);
    }

    @Test
    public void 完成率与计划实际口径和回顾页一致() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> arch = archive();
        addEntry(arch, "2026-03-02", "写周报", true, 1, 2);
        addEntry(arch, "2026-03-02", "整理桌面", false, 2, 3);
        SummaryData data = summary.month(state(25, records(rec("2026-03-02", 2)), arch), "2026-03");

        assertEquals(2, data.tasksTotal);
        assertEquals(1, data.tasksDone);
        assertEquals("计划 = 预留格合计", 5, data.tasksPlanned);
        assertEquals("实际 = 消耗格合计", 3, data.tasksUsed);
        assertEquals("完成率按条目数算", 50, data.completionRate);
    }

    @Test
    public void 预估偏差与追加预估次数汇总() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> r1 = rec("2026-03-02", 2, 3, false);
        r1.put("reestimates", Values.L(2));
        Map<String, Object> r2 = rec("2026-03-03", 1, -1, false);
        r2.put("reestimates", Values.L(1));

        SummaryData data = summary.month(state(25, records(r1, r2)), "2026-03");

        assertEquals("偏差合计按符号", 2, data.totalEstimateError);
        assertEquals("平均绝对偏差", 2.0, data.avgEstimateError, 1e-9);
        assertEquals(3, data.reestimates);
    }

    @Test
    public void 用时最多的活动排在前面() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> arch = archive();
        addEntry(arch, "2026-03-02", "整理桌面", true, 1, 2);
        addEntry(arch, "2026-03-03", "写周报", true, 5, 6);

        SummaryData data = summary.month(state(25, records(), arch), "2026-03");

        assertEquals(2, data.topActivityTitles.size());
        assertEquals("写周报", data.topActivityTitles.get(0));
        assertEquals("整理桌面", data.topActivityTitles.get(1));
    }

    @Test
    public void 日均番茄数有两个分母() {
        Summary summary = summaryAt(TODAY);
        SummaryData data = summary.month(state(25, records(
                rec("2026-03-02", 3), rec("2026-03-05", 2))), "2026-03");

        assertEquals("有记录天数作分母（同 Stats 公式）", 2.5, data.avgPerRecordDay, 1e-9);
        assertEquals("自然日天数作分母（含没记录的日子）", 5.0 / 31, data.avgPerCalendarDay, 1e-9);
    }

    @Test
    public void 今天的活承诺计入任务口径() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> s = state(25, records());
        withToday(s, TODAY, 2,
                liveEntry("写周报", true, 1, 2), liveEntry("整理桌面", false, 0, 3));

        SummaryData data = summary.month(s, "2026-03");

        assertEquals("今天的承诺也要算", 2, data.tasksTotal);
        assertEquals(1, data.tasksDone);
        assertEquals("预留格合计", 5, data.tasksPlanned);
        assertEquals("消耗格合计", 1, data.tasksUsed);
        assertEquals(50, data.completionRate);
    }

    @Test
    public void 归档里已经有今天时不重复计数() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> arch = archive();
        addEntry(arch, TODAY, "写周报", true, 1, 2);
        Map<String, Object> s = state(25, records(), arch);
        withToday(s, TODAY, 2, liveEntry("写周报", true, 1, 2));

        SummaryData data = summary.month(s, "2026-03");

        assertEquals("归档优先，不重复计数", 1, data.tasksTotal);
        assertEquals(1, data.tasksDone);
        assertEquals(2, data.tasksPlanned);
    }

    @Test
    public void 今天零番茄也算有记录日() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> s = state(25, records());
        withToday(s, TODAY, 0);

        SummaryData data = summary.month(s, "2026-03");

        assertEquals("今天的行恒存在", 1, data.daysWithRecord);
        assertEquals("但今天没有产出", 0, data.activeDays);
        assertEquals(0, data.totalPomodoros);
        assertEquals(1, data.daily.size());
    }

    @Test
    public void 今天的预估偏差取活承诺() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> s = state(25, records());
        // 预留 3 格、消耗 1 格 → 高估 2
        withToday(s, TODAY, 1, liveEntry("写周报", true, 1, 3));

        SummaryData data = summary.month(s, "2026-03");

        assertEquals(2, data.totalEstimateError);
        assertEquals(1, data.totalPomodoros);
    }

    @Test
    public void 当前连做跨范围一致() {
        Summary summary = summaryAt("2026-02-02");
        Map<String, Object> s = state(25, records(
                rec("2026-01-30", 1), rec("2026-01-31", 1),
                rec("2026-02-01", 1), rec("2026-02-02", 1)));

        assertEquals("看 2 月也是全局当前连做", 4, summary.month(s, "2026-02").currentStreak);
        assertEquals("看全年同一个数", 4, summary.year(s, "2026").currentStreak);
    }

    @Test
    public void 汇总只读不改状态() {
        Summary summary = summaryAt(TODAY);
        Map<String, Object> s = state(25, records(rec("2026-03-02", 3)), archive());
        String before = JsonWriter.write(s);

        summary.month(s, "2026-03");
        summary.year(s, "2026");

        assertEquals("聚合过程不能往状态里写任何东西", before, JsonWriter.write(s));
    }
}
