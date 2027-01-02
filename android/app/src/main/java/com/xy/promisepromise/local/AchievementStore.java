package com.xy.promisepromise.local;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 事件型成就的本机 sidecar。
 *
 * 存的只是「成就 id → 首次发生时间」：首次 AI 复盘、首次导入数据这类一次性事件
 * 没法从 records 里反推，需要本机单独记一笔。
 *
 * 形态照抄 AiAnalysisStore：LocalStore + META_KEY 常量 + load / save / clear。
 * 只写本机扩展元数据键（按档案分区），不进引擎状态、不进同步白名单。
 */
public final class AchievementStore {

    /** LocalStore 扩展元数据键名（分区后形如 meta_p_xxx_achievement_events）。 */
    public static final String META_KEY = "achievement_events";

    /** 一条事件：成就 id + 首次发生时间（ISO）。 */
    public static final class Event {
        /** 成就 id。 */
        public final String id;
        /** 首次发生时间（ISO 字符串）。 */
        public final String at;

        public Event(String id, String at) {
            this.id = (id == null) ? "" : id;
            this.at = (at == null) ? "" : at;
        }
    }

    private final LocalStore store;

    public AchievementStore(LocalStore store) {
        this.store = store;
    }

    /** 读取事件表（成就 id → 首次发生时间）。 */
    public Map<String, String> load() {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (store == null) return out;
        String raw;
        synchronized (LocalStore.LOCK) {
            raw = store.loadMeta(META_KEY);
        }
        if (raw == null || raw.trim().isEmpty()) return out;
        Map<String, Object> parsed;
        try {
            parsed = Json.parseObject(raw);
        } catch (RuntimeException e) {
            // 存坏了就当没有事件，不让展示层崩
            return out;
        }
        for (Map.Entry<String, Object> e : parsed.entrySet()) {
            if (e.getKey() == null || e.getKey().isEmpty()) continue;
            Object v = e.getValue();
            if (v == null) continue;
            out.put(e.getKey(), (v instanceof String) ? (String) v : String.valueOf(v));
        }
        return out;
    }

    /** 事件列表（按写入顺序）。 */
    public List<Event> loadEvents() {
        List<Event> out = new ArrayList<Event>();
        for (Map.Entry<String, String> e : load().entrySet()) {
            out.add(new Event(e.getKey(), e.getValue()));
        }
        return out;
    }

    /** 写入事件表（整表覆盖）。 */
    public void save(Map<String, String> events) {
        if (store == null) return;
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        if (events != null) {
            for (Map.Entry<String, String> e : events.entrySet()) {
                if (e.getKey() == null || e.getKey().isEmpty()) continue;
                out.put(e.getKey(), (e.getValue() == null) ? "" : e.getValue());
            }
        }
        String text = JsonWriter.write(out);
        synchronized (LocalStore.LOCK) {
            store.saveMeta(META_KEY, text);
        }
    }

    /** 记一次事件：已经记过就不覆盖（只留首次发生时间）。 */
    public void record(String id, String iso) {
        if (id == null || id.isEmpty()) return;
        Map<String, String> events = load();
        if (events.containsKey(id)) return;
        events.put(id, (iso == null) ? "" : iso);
        save(events);
    }

    /** 清除事件表。 */
    public void clear() {
        if (store == null) return;
        synchronized (LocalStore.LOCK) {
            store.saveMeta(META_KEY, "");
        }
    }
}
