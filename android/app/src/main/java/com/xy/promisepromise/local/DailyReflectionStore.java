package com.xy.promisepromise.local;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 每日反思的记录（按档案分区、按日期分键）。
 *
 * 存在本机扩展元数据里（meta_<profileId>_daily_reflection_<yyyy-MM-dd>）：
 * 切换档案读到的是本档案自己的反思，重置本机数据时一起清除；
 * 不进入对等同步的实体账本——反思是个人笔记，不参与设备间合并，
 * 也不进引擎 state（引擎状态形状不能因此变化）。
 */
public final class DailyReflectionStore {

    /** LocalStore 扩展元数据键前缀（分区后形如 meta_p_xxx_daily_reflection_2026-12-30）。 */
    public static final String KEY_PREFIX = "daily_reflection_";

    private static final String FIELD_FINDINGS = "findings";
    private static final String FIELD_PROBLEM_TYPES = "problemTypes";
    private static final String FIELD_PROBLEM_NOTE = "problemNote";
    private static final String FIELD_IMPROVEMENTS = "improvements";
    private static final String FIELD_CUSTOM_PLAN = "customPlan";
    private static final String FIELD_TOMORROW_POMODOROS = "tomorrowPomodoros";
    private static final String FIELD_TOMORROW_FOCUS = "tomorrowFocus";

    private final LocalStore store;

    public DailyReflectionStore(LocalStore store) {
        this.store = store;
    }

    /** 一天的反思（没有记录过时是空值）。 */
    public static final class Reflection {
        public String findings = "";
        public final List<String> problemTypes = new ArrayList<String>();
        public String problemNote = "";
        public final List<String> improvements = new ArrayList<String>();
        public String customPlan = "";
        public int tomorrowPomodoros = 6;
        public String tomorrowFocus = "";

        public boolean isEmpty() {
            return findings.isEmpty() && problemTypes.isEmpty() && problemNote.isEmpty()
                    && improvements.isEmpty() && customPlan.isEmpty() && tomorrowFocus.isEmpty();
        }
    }

    /** 读取某天的反思（没有记录过则返回空记录）。 */
    public Reflection load(String date) {
        Reflection out = new Reflection();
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
        out.findings = stringOf(parsed.get(FIELD_FINDINGS));
        out.problemTypes.addAll(stringList(parsed.get(FIELD_PROBLEM_TYPES)));
        out.problemNote = stringOf(parsed.get(FIELD_PROBLEM_NOTE));
        out.improvements.addAll(stringList(parsed.get(FIELD_IMPROVEMENTS)));
        out.customPlan = stringOf(parsed.get(FIELD_CUSTOM_PLAN));
        Object pomodoros = parsed.get(FIELD_TOMORROW_POMODOROS);
        if (pomodoros != null) {
            try {
                out.tomorrowPomodoros = (int) Double.parseDouble(String.valueOf(pomodoros));
            } catch (NumberFormatException e) {
                out.tomorrowPomodoros = 6;
            }
        }
        out.tomorrowFocus = stringOf(parsed.get(FIELD_TOMORROW_FOCUS));
        return out;
    }

    /** 写入某天的反思。 */
    public void save(String date, Reflection reflection) {
        if (store == null || date == null || date.isEmpty() || reflection == null) return;
        Map<String, Object> payload = new LinkedHashMap<String, Object>();
        payload.put(FIELD_FINDINGS, reflection.findings);
        payload.put(FIELD_PROBLEM_TYPES, new ArrayList<String>(reflection.problemTypes));
        payload.put(FIELD_PROBLEM_NOTE, reflection.problemNote);
        payload.put(FIELD_IMPROVEMENTS, new ArrayList<String>(reflection.improvements));
        payload.put(FIELD_CUSTOM_PLAN, reflection.customPlan);
        payload.put(FIELD_TOMORROW_POMODOROS, Integer.valueOf(reflection.tomorrowPomodoros));
        payload.put(FIELD_TOMORROW_FOCUS, reflection.tomorrowFocus);
        String text = JsonWriter.write(payload);
        synchronized (LocalStore.LOCK) {
            store.saveMeta(KEY_PREFIX + date, text);
        }
    }

    private static String stringOf(Object raw) {
        if (raw == null) return "";
        return String.valueOf(raw);
    }

    private static List<String> stringList(Object raw) {
        List<String> out = new ArrayList<String>();
        if (!(raw instanceof List)) return out;
        for (Object o : (List<?>) raw) {
            if (o == null) continue;
            String s = String.valueOf(o);
            if (!s.isEmpty()) out.add(s);
        }
        return out;
    }
}
