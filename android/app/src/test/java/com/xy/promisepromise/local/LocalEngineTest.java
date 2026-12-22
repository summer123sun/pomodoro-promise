package com.xy.promisepromise.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.RuleException;
import com.xy.promisepromise.engine.Rules;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 本地引擎门面：持久化、惰性结算与写失败事务语义（JVM 单测，不依赖 Android）。 */
public class LocalEngineTest {

    private static final long T0 = 1796263200000L; // 2026-12-03T02:00:00.000Z

    private static final class Mem implements LocalStore.Persistence {
        String state = "";
        final Map<String, String> meta = new HashMap<String, String>();

        @Override
        public String load() {
            return state;
        }

        @Override
        public void save(String value) {
            state = value == null ? "" : value;
        }

        @Override
        public String loadMeta(String key) {
            String v = meta.get(key);
            return v == null ? "" : v;
        }

        @Override
        public void saveMeta(String key, String value) {
            meta.put(key, value == null ? "" : value);
        }

        @Override
        public void clear() {
            state = "";
            meta.clear();
        }
    }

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

    private static Map<String, Object> stateOf(Map<String, Object> res) {
        return Values.asMap(res.get("state"));
    }

    @Test
    public void 首次读取创建初始状态并落盘() {
        Mem mem = new Mem();
        LocalEngine engine = new LocalEngine(new MutableClock(T0), new LocalStore(mem));
        Map<String, Object> res = engine.request("GET", "/api/state", null);
        assertEquals(Boolean.TRUE, res.get("ok"));
        Map<String, Object> state = stateOf(res);
        assertNotNull(state);
        Map<String, Object> settings = Values.asMap(state.get("settings"));
        assertEquals(25L, Values.lng(settings, "pomodoroMinutes", 0));
        assertFalse(mem.state.isEmpty());

        LocalEngine again = new LocalEngine(new MutableClock(T0), new LocalStore(mem));
        Map<String, Object> state2 = stateOf(again.request("GET", "/api/state", null));
        assertEquals("2026-12-03", Values.str(Values.asMap(state2.get("today")), "date", ""));
    }

    @Test
    public void 写操作落盘并重开仍存在() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", "写季度报告");
        body.put("estimate", Values.L(2));
        Map<String, Object> created = engine.request("POST", "/api/activities", body);
        assertEquals(Boolean.TRUE, created.get("ok"));
        Map<String, Object> activity = Values.asMap(created.get("activity"));
        String id = Values.str(activity, "id", "");
        assertFalse(id.isEmpty());

        LocalEngine reopened = new LocalEngine(clock, new LocalStore(mem));
        Map<String, Object> state = stateOf(reopened.request("GET", "/api/state", null));
        List<Object> activities = Values.asList(state.get("activityList"));
        assertEquals(1, activities.size());
        assertEquals("写季度报告", Values.str(Values.asMap(activities.get(0)), "title", ""));
    }

    @Test
    public void 计时到点惰性结算并持久化() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", "客厅整洁");
        body.put("estimate", Values.L(1));
        Map<String, Object> created = engine.request("POST", "/api/activities", body);
        String id = Values.str(Values.asMap(created.get("activity")), "id", "");

        List<Object> ids = new ArrayList<Object>();
        ids.add(id);
        Map<String, Object> commitBody = new LinkedHashMap<String, Object>();
        commitBody.put("activityIds", ids);
        engine.request("POST", "/api/today/commit", commitBody);

        Map<String, Object> startBody = new LinkedHashMap<String, Object>();
        startBody.put("kind", "focus");
        startBody.put("minutes", Values.L(25));
        startBody.put("activityId", id);
        Map<String, Object> started = engine.request("POST", "/api/timer/start", startBody);
        Map<String, Object> timer = Values.asMap(started.get("timer"));
        assertEquals("running", Values.str(timer, "status", ""));
        assertEquals(1500L, Values.lng(timer, "remainingSeconds", 0));

        clock.ms = T0 + 25L * 60L * 1000L + 1000L;
        Map<String, Object> polled = engine.request("GET", "/api/timer/state", null);
        Map<String, Object> after = Values.asMap(polled.get("timer"));
        assertEquals("idle", Values.str(after, "status", ""));
        assertTrue(Values.bool(after, "ringing", false));
        assertNotNull(after.get("settled"));

        Map<String, Object> state = stateOf(polled);
        Map<String, Object> today = Values.asMap(state.get("today"));
        assertEquals(1L, Values.lng(today, "pomodorosCompleted", 0));
        Map<String, Object> entry = Values.asMap(Values.asList(today.get("committed")).get(0));
        Map<String, Object> slot = Values.asMap(Values.asList(entry.get("slots")).get(0));
        assertTrue(Values.truthy(slot.get("filled")));

        Map<String, Object> acked = engine.request("POST", "/api/timer/ack", null);
        assertFalse(Values.bool(Values.asMap(acked.get("timer")), "ringing", true));

        LocalEngine reopened = new LocalEngine(clock, new LocalStore(mem));
        Map<String, Object> saved = stateOf(reopened.request("GET", "/api/state", null));
        assertEquals(1L, Values.lng(Values.asMap(saved.get("today")), "pomodorosCompleted", 0));
    }

    @Test
    public void 写失败不落盘也不留下半截修改() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", "客厅整洁");
        body.put("estimate", Values.L(1));
        Map<String, Object> created = engine.request("POST", "/api/activities", body);
        String id = Values.str(Values.asMap(created.get("activity")), "id", "");

        List<Object> ids = new ArrayList<Object>();
        ids.add(id);
        Map<String, Object> commitBody = new LinkedHashMap<String, Object>();
        commitBody.put("activityIds", ids);
        engine.request("POST", "/api/today/commit", commitBody);

        Map<String, Object> startBody = new LinkedHashMap<String, Object>();
        startBody.put("kind", "focus");
        startBody.put("minutes", Values.L(25));
        startBody.put("activityId", id);
        engine.request("POST", "/api/timer/start", startBody);
        clock.ms = T0 + 25L * 60L * 1000L + 1000L;
        engine.request("GET", "/api/timer/state", null);

        Map<String, Object> patch = new LinkedHashMap<String, Object>();
        patch.put("title", "新标题");
        patch.put("estimate", Values.L(0));
        try {
            engine.request("PATCH", "/api/activities/" + id, patch);
            fail("应当因预估小于已完成番茄钟数而失败");
        } catch (RuleException expected) {
            assertTrue(expected.getMessage().contains("预估不能小于已完成的番茄钟数"));
        }

        Map<String, Object> state = stateOf(engine.request("GET", "/api/state", null));
        List<Object> activities = Values.asList(state.get("activityList"));
        Map<String, Object> activity = Values.asMap(activities.get(0));
        assertEquals("客厅整洁", Values.str(activity, "title", ""));
        assertEquals(1L, Values.lng(activity, "estimate", 0));

        Map<String, Object> badSettings = new LinkedHashMap<String, Object>();
        badSettings.put("pomodoroMinutes", Values.L(999));
        try {
            engine.request("PUT", "/api/settings", badSettings);
            fail("应当因超范围而失败");
        } catch (RuleException expected) {
            assertTrue(expected.getMessage().contains("1~180"));
        }
        Map<String, Object> saved = Json.parseObject(mem.state);
        assertEquals(25L, Values.lng(Values.asMap(saved.get("settings")), "pomodoroMinutes", 0));
        assertNull(null);
    }

    @Test
    public void 导入状态覆盖当前并重建账本基线() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        engine.request("GET", "/api/state", null);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", "旧活动");
        body.put("estimate", Values.L(1));
        engine.request("POST", "/api/activities", body);

        Map<String, Object> state = stateOf(engine.request("GET", "/api/state", null));
        Map<String, Object> settings = Values.deepCopyMap(Values.asMap(state.get("settings")));
        settings.put("pomodoroMinutes", Values.L(50));
        List<Object> acts = new ArrayList<Object>();
        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("id", "a_imported");
        a.put("title", "导入的活动");
        a.put("estimate", Values.L(3));
        a.put("deadline", null);
        a.put("unplanned", Boolean.FALSE);
        a.put("done", Boolean.FALSE);
        a.put("createdAt", "2026-12-01T00:00:00.000Z");
        a.put("committedOn", null);
        acts.add(a);
        Map<String, Object> imported = new LinkedHashMap<String, Object>();
        imported.put("version", Values.L(1));
        imported.put("settings", settings);
        imported.put("activityList", acts);
        imported.put("today", state.get("today"));
        imported.put("records", new ArrayList<Object>());
        imported.put("timer", state.get("timer"));

        Map<String, Object> res = engine.importState(imported);
        Map<String, Object> after = stateOf(res);
        assertEquals(50L, Values.lng(Values.asMap(after.get("settings")), "pomodoroMinutes", 0));
        List<Object> afterActs = Values.asList(after.get("activityList"));
        assertEquals(1, afterActs.size());
        assertEquals("导入的活动", Values.str(Values.asMap(afterActs.get(0)), "title", ""));

        // 重开仍保留导入内容，上次同步时间已清空且账本可解析
        LocalEngine reopened = new LocalEngine(clock, new LocalStore(mem));
        Map<String, Object> state2 = stateOf(reopened.request("GET", "/api/state", null));
        assertEquals(50L, Values.lng(Values.asMap(state2.get("settings")), "pomodoroMinutes", 0));
        assertEquals("", mem.loadMeta("last_sync_at"));
        assertNotNull(Json.parseObject(mem.loadMeta("peer_ledger")));
    }

    @Test
    public void 导入缺字段抛出规则错误且不改动现有数据() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        engine.request("GET", "/api/state", null);
        String before = mem.state;
        try {
            engine.importState(new LinkedHashMap<String, Object>());
            fail("应拒绝无效导入");
        } catch (RuleException e) {
            assertEquals("导入的数据格式不正确", e.getMessage());
        }
        assertEquals(before, mem.state);
    }

    @Test
    public void 重置本地数据清空活动并恢复默认设置() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));
        engine.request("GET", "/api/state", null);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", "要被重置");
        body.put("estimate", Values.L(2));
        engine.request("POST", "/api/activities", body);
        Map<String, Object> settingsBody = new LinkedHashMap<String, Object>();
        settingsBody.put("pomodoroMinutes", Values.L(45));
        engine.request("PUT", "/api/settings", settingsBody);

        Map<String, Object> res = engine.resetLocalData();
        Map<String, Object> after = stateOf(res);
        assertEquals(25L, Values.lng(Values.asMap(after.get("settings")), "pomodoroMinutes", 0));
        assertEquals(0, Values.asList(after.get("activityList")).size());

        LocalEngine reopened = new LocalEngine(clock, new LocalStore(mem));
        Map<String, Object> again = stateOf(reopened.request("GET", "/api/state", null));
        assertEquals(0, Values.asList(again.get("activityList")).size());
        assertEquals(25L, Values.lng(Values.asMap(again.get("settings")), "pomodoroMinutes", 0));
        assertEquals("", mem.loadMeta("last_sync_at"));
    }
}
