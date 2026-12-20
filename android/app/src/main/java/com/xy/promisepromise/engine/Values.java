package com.xy.promisepromise.engine;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** JS 风格取值/数值工具（纯 Java，JVM 单测可用）。 */
public final class Values {

    private Values() {
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> asMap(Object o) {
        return (o instanceof Map) ? (Map<String, Object>) o : null;
    }

    @SuppressWarnings("unchecked")
    public static List<Object> asList(Object o) {
        return (o instanceof List) ? (List<Object>) o : null;
    }

    public static Map<String, Object> map(Object... kv) {
        LinkedHashMap<String, Object> m = new LinkedHashMap<String, Object>();
        for (int i = 0; i + 1 < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    public static List<Object> list(Object... items) {
        return new ArrayList<Object>(Arrays.asList(items));
    }

    public static boolean has(Map<String, Object> m, String k) {
        return m != null && m.containsKey(k);
    }

    public static String str(Map<String, Object> m, String k, String def) {
        Object v = (m == null) ? null : m.get(k);
        return (v instanceof String) ? (String) v : def;
    }

    public static String strOrNull(Map<String, Object> m, String k) {
        Object v = (m == null) ? null : m.get(k);
        return (v instanceof String) ? (String) v : null;
    }

    public static boolean bool(Map<String, Object> m, String k, boolean def) {
        Object v = (m == null) ? null : m.get(k);
        return (v instanceof Boolean) ? ((Boolean) v).booleanValue() : def;
    }

    public static long lng(Map<String, Object> m, String k, long def) {
        Object v = (m == null) ? null : m.get(k);
        if (v instanceof Number) return ((Number) v).longValue();
        if (v instanceof String) {
            try {
                return (long) Double.parseDouble(((String) v).trim());
            } catch (NumberFormatException e) {
                return def;
            }
        }
        return def;
    }

    public static double dbl(Map<String, Object> m, String k, double def) {
        Object v = (m == null) ? null : m.get(k);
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

    /** JS String(value) */
    public static String jsString(Object v) {
        if (v == null) return "null";
        if (v instanceof String) return (String) v;
        if (v instanceof Boolean) return v.toString();
        if (v instanceof Number) return numberString((Number) v);
        return String.valueOf(v);
    }

    /** JS 数字转字符串（整数不带 .0，用于分桶键与提示文案）。 */
    public static String numberString(Number n) {
        double d = n.doubleValue();
        if (Double.isNaN(d)) return "NaN";
        if (Double.isInfinite(d)) return d > 0 ? "Infinity" : "-Infinity";
        if (n instanceof Integer || n instanceof Long || n instanceof Short || n instanceof Byte) {
            return Long.toString(n.longValue());
        }
        if (d == Math.rint(d) && Math.abs(d) < 1e21) {
            return Long.toString((long) d);
        }
        return Double.toString(d);
    }

    /** JS 真值判断 */
    public static boolean truthy(Object v) {
        if (v == null) return false;
        if (v instanceof Boolean) return ((Boolean) v).booleanValue();
        if (v instanceof Number) {
            double d = ((Number) v).doubleValue();
            return d != 0 && !Double.isNaN(d);
        }
        if (v instanceof String) return !((String) v).isEmpty();
        return true;
    }

    /** JS Number(value) */
    public static double num(Object v) {
        if (v == null) return 0;
        if (v instanceof Number) return ((Number) v).doubleValue();
        if (v instanceof Boolean) return ((Boolean) v).booleanValue() ? 1 : 0;
        if (v instanceof String) return numFromString((String) v);
        return Double.NaN;
    }

    public static double numFromString(String s) {
        if (s == null) return 0;
        String t = s.trim();
        if (t.isEmpty()) return 0;
        try {
            return Double.parseDouble(t);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    /** JS (v || '') 后 String(...).trim() 的标题口径 */
    public static String orEmptyString(Object v) {
        return truthy(v) ? jsString(v).trim() : "";
    }

    /** JS Math.round（非负数口径） */
    public static long jsRound(double d) {
        return (long) Math.floor(d + 0.5);
    }

    public static Long L(long v) {
        return Long.valueOf(v);
    }

    public static Double D(double v) {
        return Double.valueOf(v);
    }

    /** JSON 语义深拷贝（Map/List 递归；标量不可变） */
    public static Object deepCopy(Object v) {
        if (v instanceof Map) {
            LinkedHashMap<String, Object> out = new LinkedHashMap<String, Object>();
            for (Map.Entry<?, ?> e : ((Map<?, ?>) v).entrySet()) {
                out.put(String.valueOf(e.getKey()), deepCopy(e.getValue()));
            }
            return out;
        }
        if (v instanceof List) {
            ArrayList<Object> out = new ArrayList<Object>();
            for (Object o : (List<?>) v) {
                out.add(deepCopy(o));
            }
            return out;
        }
        return v;
    }

    public static Map<String, Object> deepCopyMap(Map<String, Object> m) {
        Map<String, Object> out = asMap(deepCopy(m));
        return (out == null) ? new LinkedHashMap<String, Object>() : out;
    }
}
