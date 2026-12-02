package com.xy.promisepromise.model;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * JSON 树的类型安全读取包装（纯 Java，不依赖 Android，可在 JVM 单测里跑）。
 * 所有取值都有默认值，字段缺失时不会抛异常。
 */
public final class J {

    private final Map<String, Object> map;

    private J(Map<String, Object> map) {
        this.map = (map == null) ? Collections.<String, Object>emptyMap() : map;
    }

    public static J of(Map<String, Object> map) {
        return new J(map);
    }

    public static J empty() {
        return new J(null);
    }

    public boolean has(String key) {
        return map.get(key) != null;
    }

    public String str(String key, String def) {
        Object v = map.get(key);
        return (v instanceof String) ? (String) v : def;
    }

    /** 可能为 null 的字符串字段 */
    public String strOrNull(String key) {
        Object v = map.get(key);
        return (v instanceof String) ? (String) v : null;
    }

    public int i(String key, int def) {
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).intValue();
        if (v instanceof String) {
            try {
                return Integer.parseInt(((String) v).trim());
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return def;
    }

    public double d(String key, double def) {
        Object v = map.get(key);
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof String) {
            try {
                return Double.parseDouble(((String) v).trim());
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return def;
    }

    public boolean b(String key, boolean def) {
        Object v = map.get(key);
        if (v instanceof Boolean) return ((Boolean) v).booleanValue();
        if (v instanceof String) {
            String s = ((String) v).trim();
            if ("true".equalsIgnoreCase(s)) return true;
            if ("false".equalsIgnoreCase(s)) return false;
        }
        return def;
    }

    @SuppressWarnings("unchecked")
    public J obj(String key) {
        Object v = map.get(key);
        return (v instanceof Map) ? new J((Map<String, Object>) v) : empty();
    }

    /** 数组字段：只保留对象元素（跳过 null 等非对象项） */
    @SuppressWarnings("unchecked")
    public List<J> list(String key) {
        Object v = map.get(key);
        List<J> out = new ArrayList<J>();
        if (v instanceof List) {
            for (Object o : (List<?>) v) {
                if (o instanceof Map) out.add(new J((Map<String, Object>) o));
            }
        }
        return out;
    }

    public Map<String, Object> raw() {
        return map;
    }
}
