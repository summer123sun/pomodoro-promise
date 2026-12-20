package com.xy.promisepromise.sync;

import com.xy.promisepromise.engine.Values;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 同步实体抽取 / 写回（与 Windows PomodoroPromise.Domain.SyncMerger 的
 * ExtractEntities / ApplyEntity / DeepEqual 同一口径）。
 * 路径口径：settings/<key>、activityList/<id>、today/committed/<id>、
 * today/unplannedUrgent/<id>、records/<date>、today/<field>（仅 4 个 LWW 顶层字段）。
 */
public final class SyncEntities {

    private static final String[] META_KEYS = { "updatedAt", "fieldUpdatedAt", "rev" };
    private static final String[] TODAY_FIELDS = {
            "currentActivityId", "date", "pomodorosByMinutes", "pomodorosCompleted"
    };

    private SyncEntities() {
    }

    /** 抽取全部 LWW 实体 -> { path: 业务字段对象 }。 */
    public static Map<String, Map<String, Object>> extractEntities(Map<String, Object> state) {
        Map<String, Map<String, Object>> output = new LinkedHashMap<String, Map<String, Object>>();
        if (state == null) return output;

        Map<String, Object> settings = Values.asMap(state.get("settings"));
        if (settings != null) {
            for (String key : SymmetricMerge.sortedKeys(settings)) {
                output.put("settings/" + key, wrapField(key, settings.get(key)));
            }
        }

        List<Object> activities = Values.asList(state.get("activityList"));
        if (activities != null) {
            for (Object o : activities) {
                Map<String, Object> entity = Values.asMap(o);
                if (entity == null) continue;
                String id = Values.strOrNull(entity, "id");
                if (id == null) continue;
                output.put("activityList/" + id, businessValue(entity));
            }
        }

        Map<String, Object> today = Values.asMap(state.get("today"));
        if (today != null) {
            List<Object> committed = Values.asList(today.get("committed"));
            if (committed != null) {
                for (Object o : committed) {
                    Map<String, Object> entity = Values.asMap(o);
                    if (entity == null) continue;
                    String id = Values.strOrNull(entity, "activityId");
                    if (id == null) continue;
                    output.put("today/committed/" + id, businessValue(entity));
                }
            }
            List<Object> urgent = Values.asList(today.get("unplannedUrgent"));
            if (urgent != null) {
                for (Object o : urgent) {
                    Map<String, Object> entity = Values.asMap(o);
                    if (entity == null) continue;
                    String id = Values.strOrNull(entity, "id");
                    if (id == null) continue;
                    output.put("today/unplannedUrgent/" + id, businessValue(entity));
                }
            }
        }

        List<Object> records = Values.asList(state.get("records"));
        if (records != null) {
            for (Object o : records) {
                Map<String, Object> entity = Values.asMap(o);
                if (entity == null) continue;
                String date = Values.strOrNull(entity, "date");
                if (date == null) continue;
                output.put("records/" + date, businessValue(entity));
            }
        }

        if (today != null) {
            for (String field : TODAY_FIELDS) {
                if (!today.containsKey(field)) continue;
                output.put("today/" + field, wrapField(field, today.get(field)));
            }
        }

        return output;
    }

    private static Map<String, Object> wrapField(String field, Object value) {
        Map<String, Object> wrapped = new LinkedHashMap<String, Object>();
        wrapped.put(field, Values.deepCopy(value));
        return wrapped;
    }

    private static Map<String, Object> businessValue(Map<String, Object> entity) {
        Map<String, Object> output = new LinkedHashMap<String, Object>();
        for (Map.Entry<String, Object> e : entity.entrySet()) {
            if (isMetaKey(e.getKey())) continue;
            output.put(e.getKey(), Values.deepCopy(e.getValue()));
        }
        return output;
    }

    private static boolean isMetaKey(String key) {
        for (String meta : META_KEYS) {
            if (meta.equals(key)) return true;
        }
        return false;
    }

    /** 深度相等（键序无关；数字按数值比较，2 与 2.0 等价）。 */
    public static boolean deepEqual(Object a, Object b) {
        if (a == b) return true;
        if (a == null || b == null) return false;
        if (a instanceof Map && b instanceof Map) {
            Map<String, Object> am = Values.asMap(a);
            Map<String, Object> bm = Values.asMap(b);
            if (am.size() != bm.size()) return false;
            for (Map.Entry<String, Object> e : am.entrySet()) {
                if (!bm.containsKey(e.getKey())) return false;
                if (!deepEqual(e.getValue(), bm.get(e.getKey()))) return false;
            }
            return true;
        }
        if (a instanceof List && b instanceof List) {
            List<?> al = (List<?>) a;
            List<?> bl = (List<?>) b;
            if (al.size() != bl.size()) return false;
            for (int i = 0; i < al.size(); i++) {
                if (!deepEqual(al.get(i), bl.get(i))) return false;
            }
            return true;
        }
        if (a instanceof String && b instanceof String) return a.equals(b);
        if (a instanceof Boolean && b instanceof Boolean) return a.equals(b);
        if (a instanceof Number && b instanceof Number) {
            double da = ((Number) a).doubleValue();
            double db = ((Number) b).doubleValue();
            if (Double.isNaN(da) || Double.isInfinite(da) || Double.isNaN(db) || Double.isInfinite(db)) {
                return SymmetricMerge.canonicalValue(a).equals(SymmetricMerge.canonicalValue(b));
            }
            return da == db;
        }
        return SymmetricMerge.canonicalValue(a).equals(SymmetricMerge.canonicalValue(b));
    }

    // ---------------- 路径解析与写回 ----------------

    /** 解析 path -> [kind, key]；非法返回 null。 */
    private static String[] parsePath(String path) {
        if (path == null || path.isEmpty()) return null;
        int slash = path.indexOf('/');
        if (slash < 0) return null;
        String head = path.substring(0, slash);
        String rest = path.substring(slash + 1);
        if ("settings".equals(head)) return new String[] { "settings", rest };
        if ("today".equals(head)) {
            if (rest.startsWith("committed/")) {
                return new String[] { "committed", rest.substring("committed/".length()) };
            }
            if (rest.startsWith("unplannedUrgent/")) {
                return new String[] { "unplannedUrgent", rest.substring("unplannedUrgent/".length()) };
            }
            return new String[] { "todayField", rest };
        }
        if ("activityList".equals(head)) return new String[] { "activity", rest };
        if ("records".equals(head)) return new String[] { "record", rest };
        return null;
    }

    /**
     * 把合并后的值写回状态（不写元数据：元数据由对等账本管理）。
     * value 为 null 表示墓碑/删除。
     */
    public static boolean applyEntity(Map<String, Object> state, String path, Map<String, Object> value) {
        String[] parsed = parsePath(path);
        if (parsed == null) return false;
        String kind = parsed[0];
        String key = parsed[1];
        boolean removed = value == null;

        if ("settings".equals(kind)) {
            if (removed) return false;
            ensureObject(state, "settings").put(key, Values.deepCopy(value.get(key)));
            return true;
        }

        if ("todayField".equals(kind)) {
            if (removed) return false;
            ensureObject(state, "today").put(key, Values.deepCopy(value.get(key)));
            return true;
        }

        if ("activity".equals(kind)) {
            List<Object> list = ensureArray(state, "activityList");
            int index = findIndexBy(list, "id", key);
            if (removed) {
                if (index >= 0) list.remove(index);
                Map<String, Object> today = Values.asMap(state.get("today"));
                if (today != null) {
                    List<Object> committed = Values.asList(today.get("committed"));
                    if (committed != null) {
                        for (int i = committed.size() - 1; i >= 0; i--) {
                            Map<String, Object> entry = Values.asMap(committed.get(i));
                            if (entry != null && key.equals(Values.strOrNull(entry, "activityId"))) {
                                committed.remove(i);
                            }
                        }
                    }
                    if (key.equals(Values.strOrNull(today, "currentActivityId"))) {
                        today.put("currentActivityId", null);
                    }
                }
                return index >= 0;
            }
            Map<String, Object> newItem = cloneWithKey(value, "id", key);
            if (index >= 0) list.set(index, newItem);
            else list.add(newItem);
            String titleText = Values.strOrNull(newItem, "title");
            Map<String, Object> todayForTitle = Values.asMap(state.get("today"));
            if (titleText != null && todayForTitle != null) {
                List<Object> committedForTitle = Values.asList(todayForTitle.get("committed"));
                if (committedForTitle != null) {
                    for (Object entryNode : committedForTitle) {
                        Map<String, Object> entryForTitle = Values.asMap(entryNode);
                        if (entryForTitle != null && key.equals(Values.strOrNull(entryForTitle, "activityId"))) {
                            entryForTitle.put("title", titleText);
                        }
                    }
                }
            }
            return true;
        }

        if ("committed".equals(kind)) {
            Map<String, Object> today = ensureObject(state, "today");
            List<Object> committed = ensureArray(today, "committed");
            int index = findIndexBy(committed, "activityId", key);
            if (removed) {
                if (index >= 0) committed.remove(index);
                return index >= 0;
            }
            Map<String, Object> entry = cloneWithKey(value, "activityId", key);
            if (index >= 0) committed.set(index, entry);
            else committed.add(entry);
            return true;
        }

        if ("unplannedUrgent".equals(kind)) {
            Map<String, Object> today = ensureObject(state, "today");
            List<Object> urgent = ensureArray(today, "unplannedUrgent");
            int index = findIndexBy(urgent, "id", key);
            if (removed) {
                if (index >= 0) urgent.remove(index);
                return index >= 0;
            }
            Map<String, Object> entry = cloneWithKey(value, "id", key);
            if (index >= 0) urgent.set(index, entry);
            else urgent.add(entry);
            return true;
        }

        if ("record".equals(kind)) {
            List<Object> records = ensureArray(state, "records");
            int index = findIndexBy(records, "date", key);
            if (removed) {
                if (index >= 0) records.remove(index);
                return index >= 0;
            }
            Map<String, Object> row = cloneWithKey(value, "date", key);
            if (index >= 0) records.set(index, row);
            else records.add(row);
            return true;
        }

        return false;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> ensureObject(Map<String, Object> parent, String key) {
        Object existing = parent.get(key);
        if (existing instanceof Map) return (Map<String, Object>) existing;
        Map<String, Object> obj = new LinkedHashMap<String, Object>();
        parent.put(key, obj);
        return obj;
    }

    @SuppressWarnings("unchecked")
    private static List<Object> ensureArray(Map<String, Object> parent, String key) {
        Object existing = parent.get(key);
        if (existing instanceof List) return (List<Object>) existing;
        List<Object> arr = new ArrayList<Object>();
        parent.put(key, arr);
        return arr;
    }

    private static int findIndexBy(List<Object> list, String field, String key) {
        for (int i = 0; i < list.size(); i++) {
            Map<String, Object> item = Values.asMap(list.get(i));
            if (item == null) continue;
            String text = Values.strOrNull(item, field);
            if (key != null && key.equals(text)) return i;
        }
        return -1;
    }

    private static Map<String, Object> cloneWithKey(Map<String, Object> source, String keyField, String key) {
        Map<String, Object> output = new LinkedHashMap<String, Object>();
        if (source != null) {
            for (Map.Entry<String, Object> e : source.entrySet()) {
                output.put(e.getKey(), Values.deepCopy(e.getValue()));
            }
        }
        output.put(keyField, key);
        return output;
    }
}
