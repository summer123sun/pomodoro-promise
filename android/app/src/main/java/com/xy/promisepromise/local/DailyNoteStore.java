package com.xy.promisepromise.local;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 每日回顾的「今日收获 / 明日改进」两段文字（按档案分区、按日期分键）。
 *
 * 存在本机扩展元数据里（meta_<profileId>_daily_note_<yyyy-MM-dd>）：
 * 切换档案读到的是本档案自己的笔记，重置本机数据时一起清除；
 * 不进入对等同步的实体账本（回顾文字属个人笔记，不参与设备间合并）。
 */
public final class DailyNoteStore {

    /** LocalStore 扩展元数据键前缀（分区后形如 meta_p_xxx_daily_note_2026-12-30）。 */
    public static final String KEY_PREFIX = "daily_note_";

    private static final String FIELD_GAIN = "gain";
    private static final String FIELD_IMPROVE = "improve";

    private final LocalStore store;

    public DailyNoteStore(LocalStore store) {
        this.store = store;
    }

    /** 读取某天的两段文字（没有记录过则两段都为空串）。 */
    public Map<String, Object> load(String date) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put(FIELD_GAIN, "");
        out.put(FIELD_IMPROVE, "");
        if (store == null || date == null || date.isEmpty()) return out;
        String raw;
        synchronized (LocalStore.LOCK) {
            raw = store.loadMeta(KEY_PREFIX + date);
        }
        if (raw == null || raw.trim().isEmpty()) return out;
        Map<String, Object> parsed;
        try {
            parsed = Json.parseObject(raw);
        } catch (RuntimeException e) {
            return out;
        }
        out.put(FIELD_GAIN, stringOf(parsed.get(FIELD_GAIN)));
        out.put(FIELD_IMPROVE, stringOf(parsed.get(FIELD_IMPROVE)));
        return out;
    }

    /** 写入某天的两段文字。 */
    public void save(String date, String gain, String improve) {
        if (store == null || date == null || date.isEmpty()) return;
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put(FIELD_GAIN, gain == null ? "" : gain);
        payload.put(FIELD_IMPROVE, improve == null ? "" : improve);
        String text = JsonWriter.write(payload);
        synchronized (LocalStore.LOCK) {
            store.saveMeta(KEY_PREFIX + date, text);
        }
    }

    private static String stringOf(Object raw) {
        if (raw == null) return "";
        String s = String.valueOf(raw);
        return s;
    }
}