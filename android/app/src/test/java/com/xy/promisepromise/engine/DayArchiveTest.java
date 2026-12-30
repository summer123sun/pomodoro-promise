package com.xy.promisepromise.engine;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.local.LocalEndpoints;

import org.junit.Test;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 按天归档承诺明细（清单页切到历史日期时展示那天的任务）。
 * 覆盖：跨天归档后可按日期取回明细、/api/today/day 返回结构、归档键不破坏既有状态序列化。
 */
public class DayArchiveTest {

    private static final String DAY1 = "2026-12-03";
    private static final String DAY2 = "2026-12-04";
    private static final String DAY3 = "2026-12-05";

    private static final class MutableClock implements Clock {
        long ms;

        MutableClock(long ms) {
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

    private static Map<String, Object> activity(String id, String title, long estimate, String deadline) {
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("id", id);
        a.put("title", title);
        a.put("estimate", Values.L(estimate));
        a.put("deadline", deadline);
        a.put("unplanned", Boolean.FALSE);
        a.put("done", Boolean.FALSE);
        a.put("doneAt", null);
        a.put("createdAt", "2026-12-03T02:00:00.000Z");
        a.put("committedOn", null);
        return a;
    }

    /** 应用运行期的状态：首次请求后带上按天归档容器（由 LocalEndpoints.handle 补齐）。 */
    private static Map<String, Object> appState(LocalEndpoints endpoints, MutableClock clock) {
        Rules rules = endpoints.rules();
        Map<String, Object> state = rules.createInitialState();
        Values.asList(state.get("activityList")).add(activity("a_1", "写周报", 2, DAY1));
        Values.asList(state.get("activityList")).add(activity("a_2", "整理桌面", 1, null));
        rules.commitActivities(state, Arrays.asList("a_1", "a_2"));
        rules.drawX(state, "a_1");
        rules.finishActivity(state, "a_1");
        endpoints.handle("GET", "/api/state", null, state);
        return state;
    }

    @Test
    public void 跨天归档后能按日期取回当日承诺明细() {
        MutableClock clock = new MutableClock(msOf(DAY1));
        LocalEndpoints endpoints = new LocalEndpoints(clock);
        Rules rules = endpoints.rules();
        Map<String, Object> state = appState(endpoints, clock);

        clock.ms = msOf(DAY2);
        assertTrue("跨天应触发日切", rules.ensureCurrentDay(state));

        List<Object> archived = Rules.archivedCommitted(state, DAY1);
        assertEquals("当天两条承诺都应归档", 2, archived.size());

        Map<String, Object> first = Values.asMap(archived.get(0));
        assertNotNull(first);
        assertEquals("a_1", Values.str(first, "activityId", ""));
        assertEquals("写周报", Values.str(first, "title", ""));
        assertTrue("已完成状态应进快照", Values.truthy(first.get("completed")));
        assertEquals("已消耗 1 格", 1L, Values.lng(first, "used", -1));
        assertEquals("预留 2 格", 2L, Values.lng(first, "reserved", -1));
        assertEquals("期限等于当天 → 当日", Rules.CAT_TODAY, Values.str(first, "category", ""));

        Map<String, Object> second = Values.asMap(archived.get(1));
        assertNotNull(second);
        assertFalse("未完成状态应进快照", Values.truthy(second.get("completed")));
        assertEquals("无期限 → 随时", Rules.CAT_ANYTIME, Values.str(second, "category", ""));

        // 当天的活数据已随日切清空，明细只留在归档里
        assertEquals(0, Values.asList(Values.asMap(state.get("today")).get("committed")).size());
        // 聚合量仍按天记录
        Map<String, Object> record = rules.recordFor(state, DAY1);
        assertNotNull(record);
        assertEquals(DAY1, Values.str(record, "date", ""));
    }

    @Test
    public void 今日与历史日期端点返回结构正确() {
        MutableClock clock = new MutableClock(msOf(DAY1));
        LocalEndpoints endpoints = new LocalEndpoints(clock);
        Rules rules = endpoints.rules();
        Map<String, Object> state = appState(endpoints, clock);

        Map<String, Object> today = endpoints.handle("GET", "/api/today/day?date=" + DAY1, null, state);
        assertEquals(Boolean.TRUE, today.get("ok"));
        assertEquals(DAY1, today.get("date"));
        assertEquals(Boolean.TRUE, today.get("isToday"));
        List<Object> todayCommitted = Values.asList(today.get("committed"));
        assertEquals(2, todayCommitted.size());
        assertEquals("写周报", Values.str(Values.asMap(todayCommitted.get(0)), "title", ""));
        assertEquals(0L, Values.lng(today, "pomodoros", -1));
        // 写周报预估 2 个番茄、实际用 1 个 → 高估 1；没有发生过重估
        assertEquals(1L, Values.lng(today, "estimateError", -1));
        assertEquals(0L, Values.lng(today, "reestimates", -1));

        // 跨天之后再看那一天：走归档快照
        clock.ms = msOf(DAY2);
        rules.ensureCurrentDay(state);
        Map<String, Object> past = endpoints.handle("GET", "/api/today/day?date=" + DAY1, null, state);
        assertEquals(DAY1, past.get("date"));
        assertEquals(Boolean.FALSE, past.get("isToday"));
        assertEquals(2, Values.asList(past.get("committed")).size());
        assertEquals("写周报", Values.str(Values.asMap(Values.asList(past.get("committed")).get(0)), "title", ""));

        // 未来日期没有归档：空列表而不是报错
        Map<String, Object> future = endpoints.handle("GET", "/api/today/day?date=" + DAY3, null, state);
        assertEquals(DAY3, future.get("date"));
        assertEquals(Boolean.FALSE, future.get("isToday"));
        assertEquals(0, Values.asList(future.get("committed")).size());
    }

    @Test
    public void 归档键不影响既有状态序列化() {
        MutableClock clock = new MutableClock(msOf(DAY1));
        LocalEndpoints endpoints = new LocalEndpoints(clock);
        Rules rules = endpoints.rules();
        Map<String, Object> state = appState(endpoints, clock);
        clock.ms = msOf(DAY2);
        rules.ensureCurrentDay(state);

        String json = JsonWriter.write(state);
        Map<String, Object> back = Json.parseObject(json);
        assertNotNull(back);
        // 既有字段不受影响
        assertNotNull(back.get("settings"));
        assertNotNull(back.get("activityList"));
        assertNotNull(back.get("today"));
        assertNotNull(back.get("records"));
        assertNotNull(back.get("timer"));
        assertTrue(back.containsKey("version"));
        // 归档键序列化后仍是普通 Map / List（可被 JSON 还原）
        Map<String, Object> archive = Values.asMap(back.get(Rules.KEY_DAY_ARCHIVE));
        assertNotNull(archive);
        List<Object> day1 = Values.asList(archive.get(DAY1));
        assertNotNull(day1);
        assertEquals(2, day1.size());
        Map<String, Object> entry = Values.asMap(day1.get(0));
        assertTrue("归档条目必须是普通 Map", entry instanceof LinkedHashMap);
        assertTrue(entry.get("title") instanceof String);
        assertTrue(entry.get("completed") instanceof Boolean);
        assertTrue(entry.get("used") instanceof Number);
    }

    @Test
    public void 状态里没有归档键时不写入归档字段() {
        MutableClock clock = new MutableClock(msOf(DAY1));
        LocalEndpoints endpoints = new LocalEndpoints(clock);
        Rules rules = endpoints.rules();
        Map<String, Object> state = appState(endpoints, clock);
        // 其它来源的状态（共享 golden 夹具等）没有归档键：日切不改变状态形状
        state.remove(Rules.KEY_DAY_ARCHIVE);
        clock.ms = msOf(DAY2);
        rules.ensureCurrentDay(state);
        assertFalse(state.containsKey(Rules.KEY_DAY_ARCHIVE));
        assertEquals(0, Rules.archivedCommitted(state, DAY1).size());
    }

    @Test
    public void 端点会为老状态补上空归档容器() {
        MutableClock clock = new MutableClock(msOf(DAY1));
        LocalEndpoints endpoints = new LocalEndpoints(clock);
        Map<String, Object> state = endpoints.rules().createInitialState();
        assertFalse(state.containsKey(Rules.KEY_DAY_ARCHIVE));
        endpoints.handle("GET", "/api/state", null, state);
        assertTrue(state.containsKey(Rules.KEY_DAY_ARCHIVE));
        assertTrue(Values.asMap(state.get(Rules.KEY_DAY_ARCHIVE)) instanceof Map);
    }

    @Test
    public void 归档快照不持有当天活数据的引用() {
        MutableClock clock = new MutableClock(msOf(DAY1));
        LocalEndpoints endpoints = new LocalEndpoints(clock);
        Rules rules = endpoints.rules();
        Map<String, Object> state = appState(endpoints, clock);
        Map<String, Object> live = Values.asMap(
                Values.asList(Values.asMap(state.get("today")).get("committed")).get(0));

        clock.ms = msOf(DAY2);
        rules.ensureCurrentDay(state);

        Map<String, Object> archivedEntry = Values.asMap(Rules.archivedCommitted(state, DAY1).get(0));
        assertNotSame("归档条目不能复用当天活数据的对象", live, archivedEntry);
        // 之后改动活数据也不会影响已经归档的快照
        live.put("title", "改过的标题");
        assertEquals("写周报", Values.str(archivedEntry, "title", ""));
    }
}
