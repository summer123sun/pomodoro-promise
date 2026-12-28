package com.xy.promisepromise.ai;

import com.xy.promisepromise.json.JsonWriter;
import com.xy.promisepromise.local.LocalStore;

import java.util.Map;

/**
 * AI 复盘结果持久化（按档案分区）。
 *
 * 依据需求 §1.3「结果按档案分区存储，与该档案的数据同生命周期」：
 * 结果写进 LocalStore 的扩展元数据键 meta_&lt;profileId&gt;_ai_analysis，
 * 因此天然跟随当前档案分区——切换档案后读到的是本档案自己的结果，
 * 重置本机数据时随档案数据一起清除，也不进入对等同步的实体账本。
 */
public final class AiAnalysisStore {

    /** LocalStore 扩展元数据键名（分区后形如 meta_p_xxx_ai_analysis）。 */
    public static final String META_KEY = "ai_analysis";

    private final LocalStore store;

    public AiAnalysisStore(LocalStore store) {
        this.store = store;
    }

    /** 读取当前档案的复盘结果（没有结果时返回 null）。 */
    public AiAnalysis load() {
        if (store == null) return null;
        String raw;
        synchronized (LocalStore.LOCK) {
            raw = store.loadMeta(META_KEY);
        }
        if (raw == null || raw.trim().isEmpty()) return null;
        return AiAnalysis.fromJsonText(raw);
    }

    /** 写入当前档案的复盘结果。 */
    public void save(AiAnalysis analysis) {
        if (store == null || analysis == null) return;
        String text = JsonWriter.write(analysis.toJson());
        synchronized (LocalStore.LOCK) {
            store.saveMeta(META_KEY, text);
        }
    }

    /** 清除当前档案的复盘结果。 */
    public void clear() {
        if (store == null) return;
        synchronized (LocalStore.LOCK) {
            store.saveMeta(META_KEY, "");
        }
    }
}
