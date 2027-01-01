package com.xy.promisepromise.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.xy.promisepromise.engine.Clock;
import com.xy.promisepromise.engine.RuleException;
import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.JsonWriter;

import org.junit.Test;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 本地引擎的进程内状态缓存（批次 3）：
 *   - 连续两次 GET /api/state 返回一致的状态，且第二次没有重复写盘
 *   - dispatch 抛异常时磁盘上的状态不被半途改动污染
 *   - switchProfile 之后缓存正确失效，请求到的是新档案的状态
 */
public class LocalEngineCacheTest {

    private static final long T0 = 1796263200000L; // 2026-12-03T02:00:00.000Z

    /** 本机状态存储的内存实现（记录状态写入次数，用来断言「没有重复写盘」）。 */
    private static final class Mem implements LocalStore.Persistence {
        String state = "";
        /** 状态文件写入次数（元数据写入不计入）。 */
        int saveCount;
        final Map<String, String> meta = new HashMap<String, String>();

        @Override
        public String load() {
            return state;
        }

        @Override
        public void save(String value) {
            state = value == null ? "" : value;
            saveCount++;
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

    /** 本机状态存储的内存实现（支持键空间枚举，档案分区切换需要）。 */
    private static final class MemStore implements LocalStore.Persistence, LocalStore.KeySpace {
        final Map<String, String> values = new LinkedHashMap<String, String>();

        @Override
        public String load() {
            return get(LocalStore.LEGACY_STATE_KEY);
        }

        @Override
        public void save(String value) {
            put(LocalStore.LEGACY_STATE_KEY, value);
        }

        @Override
        public String loadMeta(String key) {
            return get(key);
        }

        @Override
        public void saveMeta(String key, String value) {
            put(key, value);
        }

        @Override
        public void clear() {
            values.clear();
        }

        @Override
        public Set<String> keys() {
            return new LinkedHashSet<String>(values.keySet());
        }

        @Override
        public void remove(String key) {
            values.remove(key);
        }

        private String get(String key) {
            String v = values.get(key);
            return v == null ? "" : v;
        }

        private void put(String key, String value) {
            values.put(key, value == null ? "" : value);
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

    private static Map<String, Object> activityBody(String title) {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", title);
        body.put("estimate", Values.L(1));
        return body;
    }

    @Test
    public void 连续两次读取状态一致且第二次不重复写盘() {
        Mem mem = new Mem();
        LocalEngine engine = new LocalEngine(new MutableClock(T0), new LocalStore(mem));

        Map<String, Object> first = stateOf(engine.request("GET", "/api/state", null));
        int savesAfterFirst = mem.saveCount;
        assertTrue("首次读取应当落盘初始状态", savesAfterFirst > 0);
        String diskAfterFirst = mem.state;

        Map<String, Object> second = stateOf(engine.request("GET", "/api/state", null));

        // 第二次请求没有再写盘：状态没变就不落盘
        assertEquals("第二次读取不应重复写盘", savesAfterFirst, mem.saveCount);
        // 磁盘内容保持稳定
        assertEquals("磁盘内容不应被第二次读取改写", diskAfterFirst, mem.state);
        // 返回的状态与磁盘内容一致
        assertEquals(diskAfterFirst, JsonWriter.write(second));
        assertEquals(diskAfterFirst, JsonWriter.write(first));
    }

    @Test
    public void 请求抛异常后磁盘状态不被半途改动污染() {
        Mem mem = new Mem();
        MutableClock clock = new MutableClock(T0);
        LocalEngine engine = new LocalEngine(clock, new LocalStore(mem));

        // 建任务 → 承诺 → 开始计时 → 到点结算（承诺里留下一个已填满的番茄格）
        Map<String, Object> created = engine.request("POST", "/api/activities", activityBody("客厅整洁"));
        String id = Values.str(Values.asMap(created.get("activity")), "id", "");
        assertTrue(id.length() > 0);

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

        String diskBefore = mem.state;

        // 必然抛错的请求：标题先被改掉，随后预估校验失败（半途改动已经发生）
        Map<String, Object> patch = new LinkedHashMap<String, Object>();
        patch.put("title", "新标题");
        patch.put("estimate", Values.L(0));
        try {
            engine.request("PATCH", "/api/activities/" + id, patch);
            fail("应当因预估小于已完成的番茄钟数而失败");
        } catch (RuleException expected) {
            assertTrue(expected.getMessage().contains("预估不能小于已完成的番茄钟数"));
        }

        // 失败请求不得把半途改动的状态写进磁盘
        assertEquals("失败请求不得污染磁盘状态", diskBefore, mem.state);

        // 下一次请求从磁盘重新载入：拿到的仍是请求前的状态
        Map<String, Object> state = stateOf(engine.request("GET", "/api/state", null));
        List<Object> activities = Values.asList(state.get("activityList"));
        assertEquals(1, activities.size());
        Map<String, Object> activity = Values.asMap(activities.get(0));
        assertEquals("客厅整洁", Values.str(activity, "title", ""));
        assertEquals(1L, Values.lng(activity, "estimate", 0));
    }

    @Test
    public void 切换档案后缓存失效并读到新档案的状态() {
        MemStore mem = new MemStore();
        LocalStore store = new LocalStore(mem);
        LocalEngine engine = new LocalEngine(new MutableClock(T0), store);

        // 档案 A：建一条任务
        engine.switchProfile("p_a");
        engine.request("GET", "/api/state", null);
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("title", "档案 A 的任务");
        body.put("estimate", Values.L(2));
        engine.request("POST", "/api/activities", body);
        assertTrue(mem.get(LocalStore.scopedStateKey("p_a")).contains("档案 A 的任务"));

        // 切到档案 B：缓存必须失效，不能再返回档案 A 的状态
        engine.switchProfile("p_b");
        Map<String, Object> stateB = stateOf(engine.request("GET", "/api/state", null));
        assertEquals("切换档案后不得看到旧档案的数据",
                0, Values.asList(stateB.get("activityList")).size());

        // 切回档案 A：数据仍在（缓存失效不等于丢数据）
        engine.switchProfile("p_a");
        Map<String, Object> stateA = stateOf(engine.request("GET", "/api/state", null));
        assertEquals(1, Values.asList(stateA.get("activityList")).size());
        Map<String, Object> activity = Values.asMap(Values.asList(stateA.get("activityList")).get(0));
        assertEquals("档案 A 的任务", Values.str(activity, "title", ""));
    }
}
