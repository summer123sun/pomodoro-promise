package com.xy.promisepromise.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import com.xy.promisepromise.local.LocalStore;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * 每日回顾笔记（今日收获 / 明日改进）的单测。
 *
 * 笔记写在 LocalStore 的扩展元数据键里（meta_&lt;profileId&gt;_daily_note_&lt;yyyy-MM-dd&gt;）：
 * 按档案分区、按日期分键，不进对等同步的实体账本。
 */
public class DailyNoteStoreTest {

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
    public void 笔记按档案分区互不可见() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        DailyNoteStore notes = new DailyNoteStore(store);

        store.setScope("p_a");
        notes.save("2026-12-30", "学会了 PDCA", "先拆活动再承诺");
        Map<String, Object> a = notes.load("2026-12-30");
        assertEquals("学会了 PDCA", a.get("gain"));
        assertEquals("先拆活动再承诺", a.get("improve"));

        store.setScope("p_b");
        assertEquals("", notes.load("2026-12-30").get("gain"));

        store.setScope("p_a");
        assertEquals("先拆活动再承诺", notes.load("2026-12-30").get("improve"));
    }

    @Test
    public void 笔记按日期分键() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        DailyNoteStore notes = new DailyNoteStore(store);
        store.setScope("p_a");

        notes.save("2026-12-30", "今天的收获", "明天的改进");
        notes.save("2026-12-29", "昨天的收获", "后天的改进");
        assertEquals("今天的收获", notes.load("2026-12-30").get("gain"));
        assertEquals("昨天的收获", notes.load("2026-12-29").get("gain"));
    }

    @Test
    public void 笔记写在分区元数据键里不进状态键() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        DailyNoteStore notes = new DailyNoteStore(store);
        store.setScope("p_a");
        notes.save("2026-12-30", "收获", "改进");
        assertNull(local.values.get(LocalStore.LEGACY_STATE_KEY));
        assertEquals(true, local.values.containsKey("meta_p_a_daily_note_2026-12-30"));
    }

    @Test
    public void 没写过笔记时两段都为空() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        DailyNoteStore notes = new DailyNoteStore(store);
        store.setScope("p_a");
        assertEquals("", notes.load("2026-12-30").get("gain"));
        assertEquals("", notes.load("2026-12-30").get("improve"));
    }
}
