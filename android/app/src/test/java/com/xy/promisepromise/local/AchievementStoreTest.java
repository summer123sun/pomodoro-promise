package com.xy.promisepromise.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 事件型成就 sidecar 的存取单测。
 *
 * 事件表只写本机扩展元数据键（按档案分区），不进引擎状态、不进同步白名单。
 */
public class AchievementStoreTest {

    /** 内存版本机状态存储（支持键空间枚举）。 */
    private static final class MemLocal implements LocalStore.Persistence, LocalStore.KeySpace {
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
            return (v == null) ? "" : v;
        }

        private void put(String key, String value) {
            values.put(key, value == null ? "" : value);
        }
    }

    @Test
    public void 事件表能存取() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        AchievementStore achievementStore = new AchievementStore(store);

        Map<String, String> events = new LinkedHashMap<String, String>();
        events.put("first_ai", "2026-01-05T09:30:00.000Z");
        events.put("first_import", "2026-01-06T10:00:00.000Z");
        achievementStore.save(events);

        assertEquals("2026-01-05T09:30:00.000Z", achievementStore.load().get("first_ai"));
        assertEquals("2026-01-06T10:00:00.000Z", achievementStore.load().get("first_import"));
        assertEquals(2, achievementStore.loadEvents().size());
    }

    @Test
    public void 只记首次发生时间() {
        MemLocal local = new MemLocal();
        AchievementStore achievementStore = new AchievementStore(new LocalStore(local));

        achievementStore.record("first_ai", "2026-01-05T09:30:00.000Z");
        achievementStore.record("first_ai", "2026-02-05T09:30:00.000Z");

        assertEquals("首次发生时间不能被覆盖", "2026-01-05T09:30:00.000Z",
                achievementStore.load().get("first_ai"));
    }

    @Test
    public void 事件表按档案分区互不可见() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        AchievementStore achievementStore = new AchievementStore(store);

        store.setScope("p_a");
        achievementStore.record("first_ai", "2026-01-05T09:30:00.000Z");

        store.setScope("p_b");
        assertTrue("另一个档案看不到本档案的事件", achievementStore.load().isEmpty());

        store.setScope("p_a");
        assertEquals(1, achievementStore.load().size());
    }

    @Test
    public void 事件表写在元数据键里不进状态键() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        AchievementStore achievementStore = new AchievementStore(store);
        store.setScope("p_a");
        achievementStore.record("first_ai", "2026-01-05T09:30:00.000Z");

        assertTrue(local.values.containsKey("meta_p_a_achievement_events"));
        assertNull(local.values.get(LocalStore.LEGACY_STATE_KEY));
    }

    @Test
    public void 清除本档案数据时事件表一起清除() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        AchievementStore achievementStore = new AchievementStore(store);
        store.setScope("p_a");
        achievementStore.record("first_ai", "2026-01-05T09:30:00.000Z");

        store.clear();
        assertTrue(achievementStore.load().isEmpty());
    }
}
