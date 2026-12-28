package com.xy.promisepromise.ai;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import com.xy.promisepromise.local.LocalStore;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * AI 复盘结果按档案隔离存取的单测。
 *
 * 结果写在 LocalStore 的扩展元数据键里（meta_&lt;profileId&gt;_ai_analysis），
 * 因此档案之间互不可见，且随该档案的本机数据一起清除。
 */
public class AiAnalysisStoreTest {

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

    private static AiAnalysis analysis(String text) {
        return AiAnalysis.parse(text, "2026-12-29T00:00:00.000Z");
    }

    @Test
    public void 结果按档案分区互不可见() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        AiAnalysisStore analysisStore = new AiAnalysisStore(store);

        store.setScope("p_a");
        analysisStore.save(analysis("完成情况：甲\n主要问题：乙\n改进建议：丙\n下一步行动：丁"));
        assertNotNull(analysisStore.load());

        store.setScope("p_b");
        assertNull("另一个档案看不到本档案的复盘结果", analysisStore.load());

        store.setScope("p_a");
        assertNotNull(analysisStore.load());
        assertEquals("甲", analysisStore.load().section(0));
    }

    @Test
    public void 结果写在分区元数据键里不进状态键() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        AiAnalysisStore analysisStore = new AiAnalysisStore(store);
        store.setScope("p_a");
        analysisStore.save(analysis("完成情况：甲\n主要问题：乙\n改进建议：丙\n下一步行动：丁"));
        assertNotNull(local.values.get("meta_p_a_ai_analysis"));
        assertNull(local.values.get(LocalStore.LEGACY_STATE_KEY));
    }

    @Test
    public void 清除本档案数据时复盘结果一起清除() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        AiAnalysisStore analysisStore = new AiAnalysisStore(store);
        store.setScope("p_a");
        analysisStore.save(analysis("完成情况：甲\n主要问题：乙\n改进建议：丙\n下一步行动：丁"));
        store.clear();
        assertNull(analysisStore.load());
    }

    @Test
    public void 纯文本结果也能存取() {
        MemLocal local = new MemLocal();
        LocalStore store = new LocalStore(local);
        AiAnalysisStore analysisStore = new AiAnalysisStore(store);
        store.setScope("p_a");
        analysisStore.save(analysis("模型只回了一句"));
        AiAnalysis back = analysisStore.load();
        assertNotNull(back);
        assertEquals(false, back.structured);
        assertEquals("模型只回了一句", back.rawText);
    }
}
