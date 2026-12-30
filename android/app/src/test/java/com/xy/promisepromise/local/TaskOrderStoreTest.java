package com.xy.promisepromise.local;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.Mark;
import com.xy.promisepromise.model.Slot;
import com.xy.promisepromise.model.SlotKind;

import org.junit.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 今日承诺显示顺序的单测。
 *
 * 顺序只影响界面呈现：引擎 today.committed 的提交顺序不动，顺序存在本机扩展元数据里
 * （meta_&lt;profileId&gt;_task_order_&lt;yyyy-MM-dd&gt;），按档案分区、按日期分键。
 */
public class TaskOrderStoreTest {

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

    private static CommittedEntry entry(String id, String title) {
        List<Slot> slots = new ArrayList<Slot>();
        slots.add(new Slot(SlotKind.BOX, false));
        return new CommittedEntry(id, title, slots, false,
                new ArrayList<Mark>(), new ArrayList<Mark>(), 0, false, false, null, 0);
    }

    private static List<CommittedEntry> three() {
        List<CommittedEntry> list = new ArrayList<CommittedEntry>();
        list.add(entry("a", "写方案"));
        list.add(entry("b", "改代码"));
        list.add(entry("c", "开会"));
        return list;
    }

    private static String titleOf(List<CommittedEntry> list) {
        StringBuilder sb = new StringBuilder();
        for (CommittedEntry e : list) sb.append(e.activityId);
        return sb.toString();
    }

    @Test
    public void 顺序按档案分区互不可见() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        TaskOrderStore orders = new TaskOrderStore(store);

        store.setScope("p_a");
        orders.save("2026-12-30", Arrays.asList("c", "b", "a"));
        assertEquals("cba", titleOf(TaskOrderStore.apply(three(), orders.load("2026-12-30"))));

        store.setScope("p_b");
        assertTrue("另一个档案看不到本档案的顺序", orders.load("2026-12-30").isEmpty());

        store.setScope("p_a");
        assertEquals("cba", titleOf(TaskOrderStore.apply(three(), orders.load("2026-12-30"))));
    }

    @Test
    public void 顺序按日期分键() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        TaskOrderStore orders = new TaskOrderStore(store);
        store.setScope("p_a");

        orders.save("2026-12-30", Arrays.asList("c", "b", "a"));
        assertEquals("cba", titleOf(TaskOrderStore.apply(three(), orders.load("2026-12-30"))));
        assertTrue("另一天没有记录过顺序", orders.load("2026-12-29").isEmpty());
    }

    @Test
    public void 顺序写在分区元数据键里不进状态键() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        TaskOrderStore orders = new TaskOrderStore(store);
        store.setScope("p_a");
        orders.save("2026-12-30", Arrays.asList("c", "b", "a"));
        assertEquals("[\"c\",\"b\",\"a\"]", local.values.get("meta_p_a_task_order_2026-12-30"));
        assertNull(local.values.get(LocalStore.LEGACY_STATE_KEY));
    }

    @Test
    public void 清除本档案数据时顺序一起清除() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        TaskOrderStore orders = new TaskOrderStore(store);
        store.setScope("p_a");
        orders.save("2026-12-30", Arrays.asList("c", "b", "a"));
        store.clear();
        assertTrue(orders.load("2026-12-30").isEmpty());
    }

    @Test
    public void 顺序表里失效的条目被忽略其余按原顺序追加() {
        List<CommittedEntry> list = three();
        List<CommittedEntry> out = TaskOrderStore.apply(list, Arrays.asList("c", "zz"));
        assertEquals("cab", titleOf(out));
    }

    @Test
    public void 顺序表为空时保持原顺序() {
        List<CommittedEntry> out = TaskOrderStore.apply(three(), new ArrayList<String>());
        assertEquals("abc", titleOf(out));
    }
}
