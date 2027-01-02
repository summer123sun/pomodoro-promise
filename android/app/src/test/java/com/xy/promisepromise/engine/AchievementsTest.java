package com.xy.promisepromise.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.model.Achievement;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 成就徽章规则的单测。
 *
 * 每条徽章都有「刚好达标」与「差一个」两个边界用例；
 * 另外覆盖分层、事件型成就、解锁日期回溯与状态只读。
 */
public class AchievementsTest {

    private static final String CLOCK_DATE = "2026-12-31";

    private final Clock clock = new FixedClock(msOf(CLOCK_DATE));
    private final Rules rules = new Rules(clock);
    private final Achievements achievements = new Achievements(clock, rules);

    private static long msOf(String isoDate) {
        return LocalDate.parse(isoDate).atStartOfDay(ZoneId.systemDefault())
                .plusHours(12).toInstant().toEpochMilli();
    }

    /* ---------------- 数据构造 ---------------- */

    private static Map<String, Object> rec(String date, int pomodoros) {
        return rec(date, pomodoros, 0, false);
    }

    private static Map<String, Object> rec(String date, int pomodoros, int error) {
        return rec(date, pomodoros, error, false);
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

    private static List<Object> records(Object... recs) {
        List<Object> out = new ArrayList<Object>();
        for (Object r : recs) out.add(r);
        return out;
    }

    /** 连续若干天，每天固定几个番茄。 */
    private static List<Object> daily(String start, int count, int pomodorosEach) {
        List<Object> out = new ArrayList<Object>();
        for (String d : daysFrom(start, count)) out.add(rec(d, pomodorosEach));
        return out;
    }

    /** 连续若干天的日期。 */
    private static List<String> daysFrom(String start, int count) {
        LocalDate d = LocalDate.parse(start);
        List<String> out = new ArrayList<String>();
        for (int i = 0; i < count; i++) out.add(d.plusDays(i).toString());
        return out;
    }

    /** 今天的活承诺条目（used / reserved 由 Rules 从 slots 推）。 */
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

    /** 今天的活数据。 */
    private static Map<String, Object> todayMap(String date, int pomodoros, Object... committed) {
        Map<String, Object> today = new LinkedHashMap<String, Object>();
        today.put("date", date);
        today.put("pomodorosCompleted", Values.L(pomodoros));
        List<Object> list = new ArrayList<Object>();
        for (Object c : committed) list.add(c);
        today.put("committed", list);
        return today;
    }

    private static Map<String, Object> state(int minutes, List<Object> records) {
        return state(minutes, records, null);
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

    private Map<String, String> events(String id, String at) {
        Map<String, String> map = new LinkedHashMap<String, String>();
        map.put(id, at);
        return map;
    }

    private Achievement eval(Map<String, Object> state, String id) {
        return eval(state, id, new LinkedHashMap<String, String>());
    }

    private Achievement eval(Map<String, Object> state, String id, Map<String, String> eventTimes) {
        List<Achievement> list = achievements.evaluate(state, null, eventTimes);
        for (Achievement a : list) {
            if (a.id.equals(id)) return a;
        }
        throw new IllegalStateException("没有这条徽章：" + id);
    }

    /* ---------------- 第一层 · 起步 ---------------- */

    @Test
    public void 第一次专注() {
        Achievement hit = eval(state(25, records(rec("2026-01-05", 1))), "first_pomodoro");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-05", hit.unlockDate);
        assertEquals(1, hit.progress, 1e-9);

        Achievement miss = eval(state(25, records(rec("2026-01-05", 0))), "first_pomodoro");
        assertFalse(miss.unlocked);
        assertEquals("", miss.unlockDate);
        assertEquals(0, miss.progress, 1e-9);
    }

    @Test
    public void 第一个完成的任务() {
        Map<String, Object> arch = archive();
        addEntry(arch, "2026-01-05", "写周报", true, 1, 2);
        Achievement hit = eval(state(25, records(), arch), "first_task");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-05", hit.unlockDate);

        Map<String, Object> empty = archive();
        addEntry(empty, "2026-01-05", "写周报", false, 0, 2);
        Achievement miss = eval(state(25, records(), empty), "first_task");
        assertFalse(miss.unlocked);
        assertEquals("", miss.unlockDate);
    }

    @Test
    public void 一天的四个番茄() {
        Achievement hit = eval(state(25, records(rec("2026-01-05", 4))), "day4");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-05", hit.unlockDate);
        assertEquals(4, hit.progress, 1e-9);

        Achievement miss = eval(state(25, records(rec("2026-01-05", 3))), "day4");
        assertFalse(miss.unlocked);
        assertEquals(3, miss.progress, 1e-9);
    }

    @Test
    public void 累计十个番茄() {
        Achievement hit = eval(state(25, daily("2026-01-01", 2, 5)), "pom10");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-02", hit.unlockDate);

        List<Object> recs = daily("2026-01-01", 1, 5);
        recs.add(rec("2026-01-02", 4));
        Achievement miss = eval(state(25, recs), "pom10");
        assertFalse(miss.unlocked);
        assertEquals(9, miss.progress, 1e-9);
    }

    @Test
    public void 连续两天() {
        Achievement hit = eval(state(25, daily("2026-01-01", 2, 1)), "streak2");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-02", hit.unlockDate);

        List<Object> recs = records(rec("2026-01-01", 1), rec("2026-01-03", 1));
        Achievement miss = eval(state(25, recs), "streak2");
        assertFalse(miss.unlocked);
        assertEquals(1, miss.progress, 1e-9);
    }

    @Test
    public void 第一次完成回顾() {
        Achievement hit = eval(state(25, records(rec("2026-01-05", 1, 0, true))), "first_review");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-05", hit.unlockDate);

        Achievement miss = eval(state(25, records(rec("2026-01-05", 1, 0, false))), "first_review");
        assertFalse(miss.unlocked);
    }

    @Test
    public void 首次AI复盘是事件型() {
        Achievement hit = eval(state(25, records()), "first_ai",
                events("first_ai", "2026-01-05T09:30:00.000Z"));
        assertTrue(hit.unlocked);
        assertEquals("2026-01-05", hit.unlockDate);

        Achievement miss = eval(state(25, records()), "first_ai");
        assertFalse(miss.unlocked);
        assertEquals("", miss.unlockDate);
    }

    @Test
    public void 首次导入数据是事件型() {
        Achievement hit = eval(state(25, records()), "first_import",
                events("first_import", "2026-01-06T09:30:00.000Z"));
        assertTrue(hit.unlocked);
        assertEquals("2026-01-06", hit.unlockDate);

        Achievement miss = eval(state(25, records()), "first_import");
        assertFalse(miss.unlocked);
    }

    /* ---------------- 第二层 · 稳进 ---------------- */

    @Test
    public void 累计一百个番茄() {
        Achievement hit = eval(state(25, daily("2026-01-01", 10, 10)), "pom100");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-10", hit.unlockDate);

        List<Object> recs = daily("2026-01-01", 9, 10);
        recs.add(rec("2026-01-10", 9));
        Achievement miss = eval(state(25, recs), "pom100");
        assertFalse(miss.unlocked);
        assertEquals(99, miss.progress, 1e-9);
    }

    @Test
    public void 累计三百个番茄() {
        Achievement hit = eval(state(25, daily("2026-01-01", 30, 10)), "pom300");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-30", hit.unlockDate);

        List<Object> recs = daily("2026-01-01", 29, 10);
        recs.add(rec("2026-01-30", 9));
        Achievement miss = eval(state(25, recs), "pom300");
        assertFalse(miss.unlocked);
        assertEquals(299, miss.progress, 1e-9);
    }

    @Test
    public void 专注十小时() {
        Achievement hit = eval(state(25, daily("2026-01-01", 24, 1)), "minutes600");
        assertTrue(hit.unlocked);
        assertEquals("600 分钟 = 24 个番茄 × 25 分钟", "2026-01-24", hit.unlockDate);

        Achievement miss = eval(state(25, daily("2026-01-01", 23, 1)), "minutes600");
        assertFalse(miss.unlocked);
        assertEquals(575, miss.progress, 1e-9);
    }

    @Test
    public void 连续七天() {
        Achievement hit = eval(state(25, daily("2026-01-01", 7, 1)), "streak7");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-07", hit.unlockDate);

        Achievement miss = eval(state(25, daily("2026-01-01", 6, 1)), "streak7");
        assertFalse(miss.unlocked);
        assertEquals(6, miss.progress, 1e-9);
    }

    @Test
    public void 连续十四天() {
        Achievement hit = eval(state(25, daily("2026-01-01", 14, 1)), "streak14");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-14", hit.unlockDate);

        Achievement miss = eval(state(25, daily("2026-01-01", 13, 1)), "streak14");
        assertFalse(miss.unlocked);
    }

    @Test
    public void 连续三十天() {
        Achievement hit = eval(state(25, daily("2026-01-01", 30, 1)), "streak30");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-30", hit.unlockDate);

        Achievement miss = eval(state(25, daily("2026-01-01", 29, 1)), "streak30");
        assertFalse(miss.unlocked);
    }

    @Test
    public void 一天的八个番茄() {
        Achievement hit = eval(state(25, records(rec("2026-01-05", 8))), "day8");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-05", hit.unlockDate);

        Achievement miss = eval(state(25, records(rec("2026-01-05", 7))), "day8");
        assertFalse(miss.unlocked);
        assertEquals(7, miss.progress, 1e-9);
    }

    @Test
    public void 完成十个任务() {
        Map<String, Object> arch = archive();
        for (int i = 0; i < 5; i++) addEntry(arch, "2026-01-05", "任务" + i, true, 1, 1);
        for (int i = 0; i < 5; i++) addEntry(arch, "2026-01-06", "任务" + (i + 5), true, 1, 1);
        Achievement hit = eval(state(25, records(), arch), "task10");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-06", hit.unlockDate);

        Map<String, Object> fewer = archive();
        for (int i = 0; i < 5; i++) addEntry(fewer, "2026-01-05", "任务" + i, true, 1, 1);
        for (int i = 0; i < 4; i++) addEntry(fewer, "2026-01-06", "任务" + (i + 5), true, 1, 1);
        Achievement miss = eval(state(25, records(), fewer), "task10");
        assertFalse(miss.unlocked);
        assertEquals(9, miss.progress, 1e-9);
    }

    @Test
    public void 预估收敛() {
        List<Object> recs = new ArrayList<Object>();
        for (String d : daysFrom("2026-01-01", 7)) recs.add(rec(d, 1, 4));
        for (String d : daysFrom("2026-01-08", 7)) recs.add(rec(d, 1, 2));
        Achievement hit = eval(state(25, recs), "error_converge");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-14", hit.unlockDate);

        // 最近 7 天平均 |偏差| = 15/7 ≈ 2.14 > 2：还差一点
        List<Object> almost = new ArrayList<Object>();
        for (String d : daysFrom("2026-01-01", 7)) almost.add(rec(d, 1, 4));
        List<String> last = daysFrom("2026-01-08", 7);
        for (int i = 0; i < 6; i++) almost.add(rec(last.get(i), 1, 2));
        almost.add(rec(last.get(6), 1, 3));
        Achievement miss = eval(state(25, almost), "error_converge");
        assertFalse(miss.unlocked);
        assertEquals(0, miss.progress, 1e-9);
    }

    @Test
    public void 连续七天都有记录() {
        // 记录存在就算，但没有番茄：与「连续七天」是两条不同的徽章
        Achievement hit = eval(state(25, daily("2026-01-01", 7, 0)), "week_full");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-07", hit.unlockDate);
        assertFalse("没有番茄就不算连做", eval(state(25, daily("2026-01-01", 7, 0)), "streak7").unlocked);

        Achievement miss = eval(state(25, daily("2026-01-01", 6, 0)), "week_full");
        assertFalse(miss.unlocked);
        assertEquals(6, miss.progress, 1e-9);
    }

    /* ---------------- 第三层 · 里程碑 ---------------- */

    @Test
    public void 累计五百个番茄() {
        Achievement hit = eval(state(25, daily("2026-01-01", 50, 10)), "pom500");
        assertTrue(hit.unlocked);
        assertEquals("2026-02-19", hit.unlockDate);

        List<Object> recs = daily("2026-01-01", 49, 10);
        recs.add(rec("2026-02-19", 9));
        Achievement miss = eval(state(25, recs), "pom500");
        assertFalse(miss.unlocked);
        assertEquals(499, miss.progress, 1e-9);
    }

    @Test
    public void 累计一千个番茄() {
        Achievement hit = eval(state(25, daily("2026-01-01", 100, 10)), "pom1000");
        assertTrue(hit.unlocked);
        assertEquals(daysFrom("2026-01-01", 100).get(99), hit.unlockDate);

        List<Object> recs = daily("2026-01-01", 99, 10);
        recs.add(rec(daysFrom("2026-01-01", 100).get(99), 9));
        Achievement miss = eval(state(25, recs), "pom1000");
        assertFalse(miss.unlocked);
        assertEquals(999, miss.progress, 1e-9);
    }

    @Test
    public void 专注五十小时() {
        Achievement hit = eval(state(25, daily("2026-01-01", 12, 10)), "hours50");
        assertTrue(hit.unlocked);
        assertEquals("3000 分钟", "2026-01-12", hit.unlockDate);

        List<Object> recs = daily("2026-01-01", 11, 10);
        recs.add(rec("2026-01-12", 9));
        Achievement miss = eval(state(25, recs), "hours50");
        assertFalse(miss.unlocked);
        assertEquals(2975, miss.progress, 1e-9);
    }

    @Test
    public void 专注一百小时() {
        Achievement hit = eval(state(25, daily("2026-01-01", 24, 10)), "hours100");
        assertTrue(hit.unlocked);
        assertEquals("6000 分钟", "2026-01-24", hit.unlockDate);

        List<Object> recs = daily("2026-01-01", 23, 10);
        recs.add(rec("2026-01-24", 9));
        Achievement miss = eval(state(25, recs), "hours100");
        assertFalse(miss.unlocked);
        assertEquals(5975, miss.progress, 1e-9);
    }

    @Test
    public void 连续一百天() {
        Achievement hit = eval(state(25, daily("2026-01-01", 100, 1)), "streak100");
        assertTrue(hit.unlocked);
        assertEquals(daysFrom("2026-01-01", 100).get(99), hit.unlockDate);

        Achievement miss = eval(state(25, daily("2026-01-01", 99, 1)), "streak100");
        assertFalse(miss.unlocked);
        assertEquals(99, miss.progress, 1e-9);
    }

    @Test
    public void 某年三百个番茄() {
        Achievement hit = eval(state(25, daily("2026-01-01", 30, 10)), "year300");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-30", hit.unlockDate);

        List<Object> recs = daily("2026-01-01", 29, 10);
        recs.add(rec("2026-01-30", 9));
        Achievement miss = eval(state(25, recs), "year300");
        assertFalse(miss.unlocked);
        assertEquals(299, miss.progress, 1e-9);
    }

    @Test
    public void 某年三百个番茄不跨年累计() {
        // 2025 年 200 个 + 2026 年 100 个：没有一个自然年达到 300
        List<Object> recs = daily("2025-11-01", 20, 10);
        recs.addAll(daily("2026-01-01", 10, 10));
        Achievement miss = eval(state(25, recs), "year300");
        assertFalse(miss.unlocked);
        assertEquals("跨年不能凑成一年", 200, miss.progress, 1e-9);
    }

    @Test
    public void 一天的十二个番茄() {
        Achievement hit = eval(state(25, records(rec("2026-01-05", 12))), "day12");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-05", hit.unlockDate);

        Achievement miss = eval(state(25, records(rec("2026-01-05", 11))), "day12");
        assertFalse(miss.unlocked);
        assertEquals(11, miss.progress, 1e-9);
    }

    @Test
    public void 完成一百个任务() {
        Map<String, Object> arch = archive();
        for (int d = 0; d < 10; d++) {
            String date = daysFrom("2026-01-01", 10).get(d);
            for (int i = 0; i < 10; i++) addEntry(arch, date, "任务" + d + "-" + i, true, 1, 1);
        }
        Achievement hit = eval(state(25, records(), arch), "task100");
        assertTrue(hit.unlocked);
        assertEquals("2026-01-10", hit.unlockDate);

        Map<String, Object> fewer = archive();
        for (int d = 0; d < 10; d++) {
            String date = daysFrom("2026-01-01", 10).get(d);
            for (int i = 0; i < 10; i++) {
                if (d == 9 && i == 9) continue;
                addEntry(fewer, date, "任务" + d + "-" + i, true, 1, 1);
            }
        }
        Achievement miss = eval(state(25, records(), fewer), "task100");
        assertFalse(miss.unlocked);
        assertEquals(99, miss.progress, 1e-9);
    }

    @Test
    public void 某年活跃三百天() {
        Achievement hit = eval(state(25, daily("2026-01-01", 300, 1)), "year_full");
        assertTrue(hit.unlocked);
        assertEquals(daysFrom("2026-01-01", 300).get(299), hit.unlockDate);

        Achievement miss = eval(state(25, daily("2026-01-01", 299, 1)), "year_full");
        assertFalse(miss.unlocked);
        assertEquals(299, miss.progress, 1e-9);
    }

    @Test
    public void 某年活跃三百天不跨年累计() {
        List<Object> recs = daily("2025-01-01", 150, 1);
        recs.addAll(daily("2026-01-01", 150, 1));
        Achievement miss = eval(state(25, recs), "year_full");
        assertFalse(miss.unlocked);
        assertEquals(150, miss.progress, 1e-9);
    }

    @Test
    public void 今天完成的任务立刻解锁第一个任务() {
        Map<String, Object> s = state(25, records());
        s.put("today", todayMap(CLOCK_DATE, 1, liveEntry("写周报", true, 1, 2)));

        Achievement hit = eval(s, "first_task");
        assertTrue(hit.unlocked);
        assertEquals(CLOCK_DATE, hit.unlockDate);
        assertEquals(1, hit.progress, 1e-9);
    }

    @Test
    public void 今天归档已有时不重复计数() {
        Map<String, Object> arch = archive();
        addEntry(arch, CLOCK_DATE, "写周报", true, 1, 2);
        Map<String, Object> s = state(25, records(), arch);
        s.put("today", todayMap(CLOCK_DATE, 1, liveEntry("写周报", true, 1, 2)));

        Achievement hit = eval(s, "first_task");
        assertTrue(hit.unlocked);
        assertEquals("归档优先，只算一条", 1, hit.progress, 1e-9);
    }

    @Test
    public void 年度活跃天数只算有产出的天() {
        Map<String, Object> s = state(25, records(rec("2026-01-01", 1), rec("2026-01-02", 0)));

        Map<String, Integer> years = achievements.yearActiveDays(s);

        assertEquals("只有有番茄的那天算活跃", 1, years.get("2026").intValue());
    }

    @Test
    public void 一年活跃三百天只算有产出的天() {
        List<Object> recs = daily("2026-01-01", 299, 1);
        recs.add(rec(daysFrom("2026-01-01", 300).get(299), 0));

        Achievement miss = eval(state(25, recs), "year_full");
        assertFalse(miss.unlocked);
        assertEquals(299, miss.progress, 1e-9);
    }

    /* ---------------- 分层 / 解锁日期 / 只读 ---------------- */

    @Test
    public void 徽章表分三层共二十七条() {
        int tier1 = 0;
        int tier2 = 0;
        int tier3 = 0;
        for (Achievement.Definition d : Achievement.DEFINITIONS) {
            if (d.tier == Achievement.TIER_STARTER) tier1++;
            else if (d.tier == Achievement.TIER_STEADY) tier2++;
            else if (d.tier == Achievement.TIER_MILESTONE) tier3++;
            else throw new IllegalStateException("未知层级：" + d.id);
        }
        assertEquals(27, Achievement.DEFINITIONS.size());
        assertEquals(8, tier1);
        assertEquals(10, tier2);
        assertEquals(9, tier3);
    }

    @Test
    public void 算出来的徽章与定义表一一对应() {
        List<Achievement> list = achievements.evaluate(state(25, records()), null,
                new LinkedHashMap<String, String>());
        assertEquals(27, list.size());
        for (int i = 0; i < list.size(); i++) {
            Achievement.Definition def = Achievement.DEFINITIONS.get(i);
            assertEquals(def.id, list.get(i).id);
            assertEquals(def.tier, list.get(i).tier);
            assertEquals(def.title, list.get(i).title);
            assertEquals(def.target, list.get(i).target, 1e-9);
        }
    }

    @Test
    public void 空状态下所有徽章都锁着() {
        List<Achievement> list = achievements.evaluate(state(25, records()), null,
                new LinkedHashMap<String, String>());
        for (Achievement a : list) {
            assertFalse(a.id + " 不该解锁", a.unlocked);
            assertEquals(a.id + " 不该有解锁日期", "", a.unlockDate);
            assertEquals(a.id + " 进度应为 0", 0, a.progress, 1e-9);
        }
    }

    @Test
    public void 解锁日期回溯到最早达标的那天() {
        // 90 个番茄在 1/1~1/9，第 10 天补满 10 个 → 第 100 个番茄落在 1/10
        List<Object> recs = daily("2026-01-01", 9, 10);
        recs.add(rec("2026-01-10", 10));
        Achievement pom100 = eval(state(25, recs), "pom100");
        assertTrue(pom100.unlocked);
        assertEquals("2026-01-10", pom100.unlockDate);

        // 连做 7 天的第 7 天
        Achievement streak7 = eval(state(25, daily("2026-01-01", 7, 1)), "streak7");
        assertEquals("2026-01-07", streak7.unlockDate);

        // 预估收敛在最近 7 天平均偏差降到 2 的那一天
        List<Object> converge = new ArrayList<Object>();
        for (String d : daysFrom("2026-01-01", 7)) converge.add(rec(d, 1, 4));
        for (String d : daysFrom("2026-01-08", 7)) converge.add(rec(d, 1, 2));
        assertEquals("2026-01-14", eval(state(25, converge), "error_converge").unlockDate);
    }

    @Test
    public void 事件表里的其它成就不会误解锁() {
        Achievement ai = eval(state(25, records()), "first_ai",
                events("first_ai", "2026-01-05T09:30:00.000Z"));
        assertTrue(ai.unlocked);
        assertFalse("导入徽章不该被 AI 事件解锁", eval(state(25, records()), "first_import",
                events("first_ai", "2026-01-05T09:30:00.000Z")).unlocked);
    }

    @Test
    public void 算徽章只读不改状态() {
        Map<String, Object> s = state(25, daily("2026-01-01", 3, 2), archive());
        String before = JsonWriter.write(s);

        achievements.evaluate(s, null, new LinkedHashMap<String, String>());

        assertEquals("成就计算不能往状态里写任何东西", before, JsonWriter.write(s));
    }
}
