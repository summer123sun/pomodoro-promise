package com.xy.promisepromise.sync;

import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.JsonWriter;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * 对称字段级 LWW 合并（双端对等同步的核心算法，无权威端）。
 * 与 fixtures/golden/README.md 的契约以及 merge-vectors.json / snapshot-vectors.json 逐条一致，
 * 与 Windows PomodoroPromise.Domain.SymmetricMerge 保持同一实现口径。
 */
public final class SymmetricMerge {

    private SymmetricMerge() {
    }

    // ---------------- 信封 ----------------

    public static Map<String, Object> emptyEnvelope() {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("value", null);
        out.put("updatedAt", null);
        out.put("fieldUpdatedAt", new LinkedHashMap<String, Object>());
        return out;
    }

    public static Map<String, Object> makeEnvelope(Object value, String updatedAt, Map<String, Object> fieldUpdatedAt) {
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("value", Values.deepCopy(value));
        out.put("updatedAt", updatedAt);
        out.put("fieldUpdatedAt", fieldUpdatedAt == null ? new LinkedHashMap<String, Object>() : Values.deepCopyMap(fieldUpdatedAt));
        return out;
    }

    /** 规范化信封；非对象输入返回 null（视为「该实体不存在」）。 */
    public static Map<String, Object> normalizeEnvelope(Object raw) {
        Map<String, Object> obj = Values.asMap(raw);
        if (obj == null) return null;
        Object rawValue = obj.get("value");
        Object value = (rawValue instanceof Map || rawValue instanceof List) ? Values.deepCopy(rawValue) : null;
        String updatedAt = Values.strOrNull(obj, "updatedAt");
        Map<String, Object> fieldTs = sortedFieldTs(obj.get("fieldUpdatedAt"));
        return makeEnvelope(value, updatedAt, fieldTs);
    }

    /** 把路径映射规范化并按路径字典序重排。 */
    public static Map<String, Object> normalizeSnapshot(Object rawMap) {
        Map<String, Object> output = new LinkedHashMap<String, Object>();
        Map<String, Object> map = Values.asMap(rawMap);
        if (map == null) return output;
        for (String key : sortedKeys(map)) {
            Map<String, Object> env = normalizeEnvelope(map.get(key));
            if (env != null) output.put(key, env);
        }
        return output;
    }

    // ---------------- 对称合并 ----------------

    /** 对称合并两个信封（a、b 任意先后结果一致；幂等）。 */
    public static Map<String, Object> mergeEnvelope(Object aRaw, Object bRaw) {
        Map<String, Object> a = normalizeEnvelope(aRaw);
        Map<String, Object> b = normalizeEnvelope(bRaw);

        if (a == null && b == null) return emptyEnvelope();
        if (a == null) return Values.deepCopyMap(b);
        if (b == null) return Values.deepCopyMap(a);

        boolean aDeleted = a.get("value") == null;
        boolean bDeleted = b.get("value") == null;

        if (aDeleted && bDeleted) {
            return makeEnvelope(null, maxTs(Values.strOrNull(a, "updatedAt"), Values.strOrNull(b, "updatedAt")),
                    new LinkedHashMap<String, Object>());
        }

        if (aDeleted != bDeleted) {
            Map<String, Object> d = aDeleted ? a : b;
            Map<String, Object> v = aDeleted ? b : a;
            String vUpdated = Values.strOrNull(v, "updatedAt");
            String dUpdated = Values.strOrNull(d, "updatedAt");
            if (vUpdated != null && (dUpdated == null || vUpdated.compareTo(dUpdated) > 0)) {
                Map<String, Object> ft = fillFromEntityTs(v);
                return makeEnvelope(Values.deepCopy(v.get("value")), maxTs(vUpdated, maxOfFieldTs(ft)), ft);
            }
            return makeEnvelope(null, dUpdated, new LinkedHashMap<String, Object>());
        }

        Map<String, Object> aObj = Values.asMap(a.get("value"));
        if (aObj == null) aObj = new LinkedHashMap<String, Object>();
        Map<String, Object> bObj = Values.asMap(b.get("value"));
        if (bObj == null) bObj = new LinkedHashMap<String, Object>();
        Map<String, Object> aFieldTs = Values.asMap(a.get("fieldUpdatedAt"));
        if (aFieldTs == null) aFieldTs = new LinkedHashMap<String, Object>();
        Map<String, Object> bFieldTs = Values.asMap(b.get("fieldUpdatedAt"));
        if (bFieldTs == null) bFieldTs = new LinkedHashMap<String, Object>();
        String aUpdated = Values.strOrNull(a, "updatedAt");
        String bUpdated = Values.strOrNull(b, "updatedAt");

        Map<String, Object> outValue = new LinkedHashMap<String, Object>();
        Map<String, Object> outTs = new LinkedHashMap<String, Object>();

        for (String field : sortedUnionKeys(aObj, bObj)) {
            boolean inA = aObj.containsKey(field);
            boolean inB = bObj.containsKey(field);
            String tsA = Values.strOrNull(aFieldTs, field);
            String tsB = Values.strOrNull(bFieldTs, field);

            if (inA && !inB) {
                outValue.put(field, Values.deepCopy(aObj.get(field)));
                String ts = tsA != null ? tsA : aUpdated;
                if (ts != null) outTs.put(field, ts);
            } else if (!inA && inB) {
                outValue.put(field, Values.deepCopy(bObj.get(field)));
                String ts = tsB != null ? tsB : bUpdated;
                if (ts != null) outTs.put(field, ts);
            } else {
                boolean pickA;
                if (tsA != null && tsB == null) {
                    pickA = true;
                } else if (tsA == null && tsB != null) {
                    pickA = false;
                } else if (tsA != null && tsB != null && !tsA.equals(tsB)) {
                    pickA = tsA.compareTo(tsB) > 0;
                } else {
                    String ca = canonicalValue(aObj.get(field));
                    String cb = canonicalValue(bObj.get(field));
                    pickA = ca.compareTo(cb) >= 0;
                }

                outValue.put(field, Values.deepCopy(pickA ? aObj.get(field) : bObj.get(field)));
                String chosenTs = pickA ? tsA : tsB;
                if (chosenTs != null) outTs.put(field, chosenTs);
            }
        }

        Map<String, Object> ftOut = sortedFieldTs(outTs);
        String updatedAt = maxTs(maxTs(aUpdated, bUpdated), maxOfFieldTs(ftOut));
        return makeEnvelope(outValue, updatedAt, ftOut);
    }

    /**
     * 快照级对称合并：按路径并集逐路径对称合并，并做确定性删除级联清理
     * （活动墓碑同时清理今日待办与「当前活动」引用；见 fixtures/golden/README.md）。
     */
    public static Map<String, Object> mergeSnapshots(Object localRaw, Object remoteRaw) {
        Map<String, Object> localMap = Values.asMap(localRaw);
        if (localMap == null) localMap = new LinkedHashMap<String, Object>();
        Map<String, Object> remoteMap = Values.asMap(remoteRaw);
        if (remoteMap == null) remoteMap = new LinkedHashMap<String, Object>();

        Map<String, Object> output = new LinkedHashMap<String, Object>();
        List<String> keys = sortedUnionKeys(localMap, remoteMap);
        for (String key : keys) {
            output.put(key, mergeEnvelope(localMap.get(key), remoteMap.get(key)));
        }

        final String activityPrefix = "activityList/";
        final String currentKey = "today/currentActivityId";
        for (String key : keys) {
            if (!key.startsWith(activityPrefix)) continue;
            Map<String, Object> env = Values.asMap(output.get(key));
            if (env == null || env.get("value") != null) continue;
            String id = key.substring(activityPrefix.length());
            String delTs = Values.strOrNull(env, "updatedAt");

            String committedKey = "today/committed/" + id;
            Map<String, Object> committed = Values.asMap(output.get(committedKey));
            if (committed != null && committed.get("value") != null) {
                String committedUpdated = maxTs(Values.strOrNull(committed, "updatedAt"), delTs);
                output.put(committedKey, makeEnvelope(null, committedUpdated, new LinkedHashMap<String, Object>()));
            }

            Map<String, Object> current = Values.asMap(output.get(currentKey));
            if (current != null) {
                Map<String, Object> currentValue = Values.asMap(current.get("value"));
                String currentId = currentValue == null ? null : Values.strOrNull(currentValue, "currentActivityId");
                if (currentId != null && currentId.equals(id)) {
                    Map<String, Object> currentFt = Values.asMap(current.get("fieldUpdatedAt"));
                    if (currentFt == null) currentFt = new LinkedHashMap<String, Object>();
                    String newFieldTs = maxTs(Values.strOrNull(currentFt, "currentActivityId"), delTs);
                    Map<String, Object> newFt = new LinkedHashMap<String, Object>();
                    if (newFieldTs != null) newFt.put("currentActivityId", newFieldTs);
                    Map<String, Object> newValue = new LinkedHashMap<String, Object>();
                    newValue.put("currentActivityId", null);
                    output.put(currentKey, makeEnvelope(newValue,
                            maxTs(Values.strOrNull(current, "updatedAt"), newFieldTs),
                            sortedFieldTs(newFt)));
                }
            }
        }

        return output;
    }

    // ---------------- 内部助手 ----------------

    private static Map<String, Object> fillFromEntityTs(Map<String, Object> v) {
        Map<String, Object> output = new LinkedHashMap<String, Object>();
        Map<String, Object> value = Values.asMap(v.get("value"));
        if (value == null) value = new LinkedHashMap<String, Object>();
        String updatedAt = Values.strOrNull(v, "updatedAt");
        Map<String, Object> fieldTs = Values.asMap(v.get("fieldUpdatedAt"));
        if (fieldTs == null) fieldTs = new LinkedHashMap<String, Object>();
        for (String key : sortedKeys(value)) {
            String ts = Values.strOrNull(fieldTs, key);
            if (ts != null) output.put(key, ts);
            else if (updatedAt != null) output.put(key, updatedAt);
        }
        return output;
    }

    private static String maxTs(String a, String b) {
        if (a == null) return b;
        if (b == null) return a;
        return a.compareTo(b) >= 0 ? a : b;
    }

    private static String maxOfFieldTs(Map<String, Object> fieldTs) {
        String best = null;
        if (fieldTs == null) return null;
        for (Object v : fieldTs.values()) {
            if (!(v instanceof String)) continue;
            String s = (String) v;
            if (best == null || s.compareTo(best) > 0) best = s;
        }
        return best;
    }

    public static Map<String, Object> sortedFieldTs(Object raw) {
        Map<String, Object> output = new LinkedHashMap<String, Object>();
        Map<String, Object> obj = Values.asMap(raw);
        if (obj == null) return output;
        for (String key : sortedKeys(obj)) {
            Object v = obj.get(key);
            if (v instanceof String) output.put(key, v);
        }
        return output;
    }

    public static List<String> sortedKeys(Map<String, Object> obj) {
        List<String> keys = new ArrayList<String>();
        if (obj != null) keys.addAll(obj.keySet());
        Collections.sort(keys);
        return keys;
    }

    private static List<String> sortedUnionKeys(Map<String, Object> a, Map<String, Object> b) {
        TreeSet<String> set = new TreeSet<String>();
        if (a != null) set.addAll(a.keySet());
        if (b != null) set.addAll(b.keySet());
        return new ArrayList<String>(set);
    }

    /** 规范化 JSON 文本：与 JS entities.canonical / C# CanonicalValue 一致（键排序、数字按 JSON 最短表示）。 */
    public static String canonicalValue(Object node) {
        if (node == null) return "null";
        if (node instanceof List) {
            StringBuilder sb = new StringBuilder();
            sb.append('[');
            List<?> list = (List<?>) node;
            for (int i = 0; i < list.size(); i++) {
                if (i > 0) sb.append(',');
                sb.append(canonicalValue(list.get(i)));
            }
            sb.append(']');
            return sb.toString();
        }
        if (node instanceof Map) {
            Map<String, Object> obj = Values.asMap(node);
            StringBuilder sb = new StringBuilder();
            sb.append('{');
            boolean first = true;
            for (String key : sortedKeys(obj)) {
                if (!first) sb.append(',');
                first = false;
                sb.append(JsonWriter.write(key)).append(':').append(canonicalValue(obj.get(key)));
            }
            sb.append('}');
            return sb.toString();
        }
        if (node instanceof String) return JsonWriter.write((String) node);
        if (node instanceof Boolean) return ((Boolean) node).booleanValue() ? "true" : "false";
        if (node instanceof Number) return numberCanonical((Number) node);
        return "null";
    }

    private static String numberCanonical(Number n) {
        if (n instanceof Integer || n instanceof Long || n instanceof Short || n instanceof Byte) {
            return Long.toString(n.longValue());
        }
        double d = n.doubleValue();
        if (Double.isNaN(d) || Double.isInfinite(d)) return "null";
        if (d == Math.floor(d) && Math.abs(d) < 1e15) {
            return Long.toString((long) d);
        }
        return Double.toString(d);
    }
}
