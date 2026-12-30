package com.xy.promisepromise.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.model.AppState;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.local.LocalEndpoints;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 自动安排今天要做的事（清单页「今天 / 以后」两块版面的数据来源）。
 * 覆盖：候选判定、期限改到今天之后后的移出、承诺表排序、自动选当前活动、
 * 计时进行中不改当前活动、重复调用幂等。
 */
public class AutoArrangeTest {

    private static final String TODAY = "2026-12-30";
    private static final String YESTERDAY = "2026-12-29";
    private static final String TOMORROW = "2026-12-31";

    private static final class FixedClock implements Clock {
        private final long ms;

        FixedClock(long ms) {
            this.ms = ms;
        }

        @Override
        public long nowMs() {
            return ms;
        }
    }

    /** 某个自然日的本地正午（避免跨时区时落日前后边界）。 */
    private static long msOf(String isoDate) {
        return LocalDate.parse(isoDate).atStartOfDay(ZoneId.systemDefault())
                .plusHours(12).toInstant().toEpochMilli();
    }

    private final FixedClock clock = new FixedClock(msOf(TODAY));
    private final Rules rules = new Rules(clock);
    private final LocalEndpoints endpoints = new LocalEndpoints(clock);

    // ---------------- 夹具 ----------------

    /** 新建一个活动，返回它的 id。 */
    private String addActivity(Map<String, Object> state, String title, long estimate,
                               String deadline, boolean unplanned) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", title);
        body.put("estimate", Values.L(estimate));
        body.put("deadline", deadline);
        body.put("unplanned", Boolean.valueOf(unplanned));
        endpoints.activitiesCreate(state, body);
        List<Object> list = Values.asList(state.get("activityList"));
        Map<String, Object> activity = Values.asMap(list.get(list.size() - 1));
        return Values.str(activity, "id", "");
    }

    /** 改活动的期限。 */
    private void setDeadline(Map<String, Object> state, String activityId, String deadline) {
        Map<String, Object> patch = new LinkedHashMap<String, Object>();
        patch.put("deadline", deadline);
        endpoints.activitiesUpdate(state, activityId, patch);
    }

    /** 承诺表里的标题（按当前顺序）。 */
    private List<String> committedTitles(Map<String, Object> state) {
        List<String> out = new ArrayList<String>();
        List<Object> committed = Values.asList(Values.asMap(state.get("today")).get("committed"));
        if (committed == null) return out;
        for (Object o : committed) {
            Map<String, Object> e = Values.asMap(o);
            out.add(Values.str(e, "title", ""));
        }
        return out;
    }

    /** 承诺表里某个活动的条目。 */
    private Map<String, Object> committedEntry(Map<String, Object> state, String activityId) {
        List<Object> committed = Values.asList(Values.asMap(state.get("today")).get("committed"));
        if (committed == null) return null;
        for (Object o : committed) {
            Map<String, Object> e = Values.asMap(o);
            if (e != null && activityId.equals(Values.str(e, "activityId", ""))) return e;
        }
        return null;
    }

    /** 当前活动 id。 */
    private String currentActivityId(Map<String, Object> state) {
        return Values.str(Values.asMap(state.get("today")), "currentActivityId", "");
    }

    /** 计时器状态（running / paused / idle）。 */
    private void setTimerStatus(Map<String, Object> state, String status) {
        Map<String, Object> timer = Values.asMap(state.get("timer"));
        if (timer != null) timer.put("status", status);
    }

    // ---------------- 用例 ----------------

    @Test
    public void 候选只收未完成且计划外或期限已到的活动() {
        Map<String, Object> state = rules.createInitialState();
        addActivity(state, "今天到期", 2, TODAY, false);
        addActivity(state, "计划外", 1, null, true);
        addActivity(state, "明天到期", 3, TOMORROW, false);
        addActivity(state, "没有期限", 1, null, false);

        rules.autoArrangeToday(state);

        List<String> titles = committedTitles(state);
        assertEquals(2, titles.size());
        assertTrue(titles.contains("今天到期"));
        assertTrue(titles.contains("计划外"));
        assertFalse(titles.contains("明天到期"));
        assertFalse(titles.contains("没有期限"));
    }

    @Test
    public void 候选自动进入承诺表并记上今天的承诺日() {
        Map<String, Object> state = rules.createInitialState();
        String id = addActivity(state, "今天到期", 3, TODAY, false);

        rules.autoArrangeToday(state);

        Map<String, Object> entry = committedEntry(state, id);
        assertNotNull("候选应自动进入承诺表", entry);
        assertEquals("今天到期", Values.str(entry, "title", ""));
        assertFalse(Values.truthy(entry.get("completed")));
        assertEquals(0L, Values.lng(entry, "used", -1));
        assertEquals(3L, Rules.reservedSlots(entry));
        Map<String, Object> activity = Values.asMap(Values.asList(state.get("activityList")).get(0));
        assertEquals(TODAY, Values.str(activity, "committedOn", ""));
    }

    @Test
    public void 期限改到今天之后且没用过的条目移出承诺表() {
        Map<String, Object> state = rules.createInitialState();
        String id = addActivity(state, "今天到期", 2, TODAY, false);
        rules.autoArrangeToday(state);
        assertEquals(1, committedTitles(state).size());

        setDeadline(state, id, TOMORROW);
        rules.autoArrangeToday(state);

        assertEquals(0, committedTitles(state).size());
    }

    @Test
    public void 已消耗格或已完成的条目不移出承诺表() {
        Map<String, Object> state = rules.createInitialState();
        String used = addActivity(state, "任务A", 2, TODAY, false);
        String done = addActivity(state, "任务B", 2, TODAY, false);
        rules.autoArrangeToday(state);
        rules.drawX(state, used);
        rules.finishActivity(state, done);

        setDeadline(state, used, TOMORROW);
        setDeadline(state, done, TOMORROW);
        rules.autoArrangeToday(state);

        List<String> titles = committedTitles(state);
        assertEquals(2, titles.size());
        assertTrue("已消耗格的条目要保留", titles.contains("任务A"));
        assertTrue("已完成的条目要保留", titles.contains("任务B"));
    }

    @Test
    public void 承诺表保持加入顺序且展示排序按期限预估标题() {
        Map<String, Object> state = rules.createInitialState();
        addActivity(state, "任务C", 2, TODAY, false);
        addActivity(state, "任务D", 1, null, true);
        addActivity(state, "任务A", 2, TODAY, false);
        addActivity(state, "任务0", 1, YESTERDAY, false);
        String doneId = addActivity(state, "任务E", 1, TODAY, false);
        addActivity(state, "任务B", 1, TODAY, false);

        rules.autoArrangeToday(state);
        rules.finishActivity(state, doneId);
        rules.autoArrangeToday(state);

        // 引擎只管「谁属于今天」，不改承诺表顺序（按天归档的明细沿用加入顺序）
        List<String> titles = committedTitles(state);
        assertEquals(6, titles.size());
        assertEquals("任务C", titles.get(0));
        assertEquals("任务D", titles.get(1));

        // 展示顺序：未完成按期限 → 预估 → 标题，已完成排最后
        AppState ms = AppState.fromJson(state);
        List<CommittedEntry> sorted = Rules.sortedCommitted(ms.today.committed, ms.activityList);
        List<String> shown = new ArrayList<String>();
        for (CommittedEntry e : sorted) shown.add(e.title);
        assertEquals(6, shown.size());
        assertEquals("任务0", shown.get(0));
        assertEquals("任务B", shown.get(1));
        assertEquals("任务A", shown.get(2));
        assertEquals("任务C", shown.get(3));
        assertEquals("任务D", shown.get(4));
        assertEquals("任务E", shown.get(5));
    }

    @Test
    public void 没有当前活动且计时空闲时自动选第一条未完成() {
        Map<String, Object> state = rules.createInitialState();
        addActivity(state, "任务A", 2, TODAY, false);
        addActivity(state, "任务B", 1, TODAY, false);

        rules.autoArrangeToday(state);

        String current = currentActivityId(state);
        assertFalse("应自动选出当前活动", current.isEmpty());
        assertEquals("任务B", Values.str(committedEntry(state, current), "title", ""));
    }

    @Test
    public void 计时进行中不改当前活动() {
        Map<String, Object> state = rules.createInitialState();
        addActivity(state, "任务A", 2, TODAY, false);
        setTimerStatus(state, "running");

        rules.autoArrangeToday(state);

        assertEquals("计时进行中不改当前活动", "", currentActivityId(state));
    }

    @Test
    public void 已有当前活动时不再改选() {
        Map<String, Object> state = rules.createInitialState();
        addActivity(state, "任务A", 2, TODAY, false);
        addActivity(state, "任务B", 1, TODAY, false);
        rules.autoArrangeToday(state);
        String picked = currentActivityId(state);
        assertFalse(picked.isEmpty());

        setTimerStatus(state, "running");
        rules.autoArrangeToday(state);

        assertEquals(picked, currentActivityId(state));
    }

    @Test
    public void 既有承诺的进度不被重置() {
        Map<String, Object> state = rules.createInitialState();
        String id = addActivity(state, "任务A", 2, TODAY, false);
        rules.autoArrangeToday(state);
        rules.drawX(state, id);

        rules.autoArrangeToday(state);

        Map<String, Object> entry = committedEntry(state, id);
        assertNotNull(entry);
        assertEquals(1L, Rules.consumedSlots(entry));
        assertEquals(2L, Rules.reservedSlots(entry));
    }

    @Test
    public void 重复调用不改变承诺表() {
        Map<String, Object> state = rules.createInitialState();
        addActivity(state, "任务A", 2, TODAY, false);
        addActivity(state, "计划外", 1, null, true);
        rules.autoArrangeToday(state);
        String first = JsonWriter.write(Values.asMap(state.get("today")));

        rules.autoArrangeToday(state);
        String second = JsonWriter.write(Values.asMap(state.get("today")));

        assertEquals(first, second);
    }

    @Test
    public void 分发入口处理完之后自动安排生效() {
        Map<String, Object> state = rules.createInitialState();
        addActivity(state, "任务A", 2, TODAY, false);
        assertEquals(0, committedTitles(state).size());

        endpoints.handle("GET", "/api/state", null, state);

        assertEquals(1, committedTitles(state).size());
    }
}
