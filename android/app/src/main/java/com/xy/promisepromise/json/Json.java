package com.xy.promisepromise.json;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 极简 JSON 解析器（零第三方依赖）。
 *
 * 为什么不用 org.json：android.jar 里的 org.json 只是抛 RuntimeException("Stub!") 的桩类，
 * JVM 单元测试完全无法使用，而 DoD 要求单测真实覆盖 JSON 解析。
 * 本实现被生产代码与单元测试共用，保证设备端与测试端行为完全一致。
 *
 * 类型映射：
 *   对象 -> LinkedHashMap<String,Object>（保持键序）
 *   数组 -> ArrayList<Object>
 *   字符串 -> String
 *   整数 -> Long（超出 Long 范围时退回 Double）
 *   小数 / 科学计数 -> Double
 *   布尔 -> Boolean
 *   null -> null
 */
public final class Json {

    /** JSON 格式错误 */
    public static class JsonException extends RuntimeException {
        public JsonException(String message) {
            super(message);
        }
    }

    private final String src;
    private int pos;

    private Json(String src) {
        this.src = src;
        this.pos = 0;
    }

    /** 解析任意 JSON 文本 */
    public static Object parse(String text) {
        if (text == null) throw new JsonException("JSON 文本为 null");
        Json p = new Json(text);
        p.skipWhitespace();
        Object value = p.readValue();
        p.skipWhitespace();
        if (p.pos < p.src.length()) {
            throw new JsonException("JSON 结尾有多余内容，位置 " + p.pos);
        }
        return value;
    }

    /** 解析并要求顶层是对象 */
    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseObject(String text) {
        Object value = parse(text);
        if (!(value instanceof Map)) throw new JsonException("JSON 顶层不是对象");
        return (Map<String, Object>) value;
    }

    // ---------------- 内部实现 ----------------

    private Object readValue() {
        if (pos >= src.length()) throw new JsonException("JSON 内容意外结束");
        char c = src.charAt(pos);
        switch (c) {
            case '{':
                return readObject();
            case '[':
                return readArray();
            case '"':
                return readString();
            case 't':
                expect("true");
                return Boolean.TRUE;
            case 'f':
                expect("false");
                return Boolean.FALSE;
            case 'n':
                expect("null");
                return null;
            default:
                return readNumber();
        }
    }

    private Map<String, Object> readObject() {
        expect('{');
        Map<String, Object> map = new LinkedHashMap<String, Object>();
        skipWhitespace();
        if (pos < src.length() && src.charAt(pos) == '}') {
            pos++;
            return map;
        }
        while (true) {
            skipWhitespace();
            String key = readString();
            skipWhitespace();
            expect(':');
            skipWhitespace();
            map.put(key, readValue());
            skipWhitespace();
            if (pos >= src.length()) throw new JsonException("JSON 对象未闭合");
            char c = src.charAt(pos);
            if (c == ',') {
                pos++;
                continue;
            }
            if (c == '}') {
                pos++;
                return map;
            }
            throw new JsonException("JSON 对象里有非法字符：" + c);
        }
    }

    private List<Object> readArray() {
        expect('[');
        List<Object> list = new ArrayList<Object>();
        skipWhitespace();
        if (pos < src.length() && src.charAt(pos) == ']') {
            pos++;
            return list;
        }
        while (true) {
            skipWhitespace();
            list.add(readValue());
            skipWhitespace();
            if (pos >= src.length()) throw new JsonException("JSON 数组未闭合");
            char c = src.charAt(pos);
            if (c == ',') {
                pos++;
                continue;
            }
            if (c == ']') {
                pos++;
                return list;
            }
            throw new JsonException("JSON 数组里有非法字符：" + c);
        }
    }

    private String readString() {
        expect('"');
        StringBuilder sb = new StringBuilder();
        while (true) {
            if (pos >= src.length()) throw new JsonException("JSON 字符串未闭合");
            char c = src.charAt(pos++);
            if (c == '"') return sb.toString();
            if (c == '\\') {
                if (pos >= src.length()) throw new JsonException("JSON 转义符后内容意外结束");
                char e = src.charAt(pos++);
                switch (e) {
                    case '"': sb.append('"'); break;
                    case '\\': sb.append('\\'); break;
                    case '/': sb.append('/'); break;
                    case 'b': sb.append('\b'); break;
                    case 'f': sb.append('\f'); break;
                    case 'n': sb.append('\n'); break;
                    case 'r': sb.append('\r'); break;
                    case 't': sb.append('\t'); break;
                    case 'u':
                        if (pos + 4 > src.length()) throw new JsonException("\\u 转义不完整");
                        String hex = src.substring(pos, pos + 4);
                        int code;
                        try {
                            code = Integer.parseInt(hex, 16);
                        } catch (NumberFormatException ex) {
                            throw new JsonException("非法的 \\u 转义：" + hex);
                        }
                        sb.append((char) code);
                        pos += 4;
                        break;
                    default:
                        throw new JsonException("未知的转义字符：\\" + e);
                }
            } else if (c < 0x20) {
                throw new JsonException("JSON 字符串里有未转义的控制字符");
            } else {
                sb.append(c);
            }
        }
    }

    private Object readNumber() {
        int start = pos;
        if (pos < src.length() && src.charAt(pos) == '-') pos++;
        int intStart = pos;
        while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
        if (pos == intStart) throw new JsonException("JSON 数字格式错误，位置 " + start);
        boolean floating = false;
        if (pos < src.length() && src.charAt(pos) == '.') {
            floating = true;
            pos++;
            int fracStart = pos;
            while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
            if (pos == fracStart) throw new JsonException("JSON 小数部分缺失");
        }
        if (pos < src.length() && (src.charAt(pos) == 'e' || src.charAt(pos) == 'E')) {
            floating = true;
            pos++;
            if (pos < src.length() && (src.charAt(pos) == '+' || src.charAt(pos) == '-')) pos++;
            int expStart = pos;
            while (pos < src.length() && isDigit(src.charAt(pos))) pos++;
            if (pos == expStart) throw new JsonException("JSON 指数部分缺失");
        }
        String text = src.substring(start, pos);
        if (!floating) {
            try {
                return Long.valueOf(text);
            } catch (NumberFormatException ex) {
                return Double.valueOf(text);
            }
        }
        return Double.valueOf(text);
    }

    private void skipWhitespace() {
        while (pos < src.length()) {
            char c = src.charAt(pos);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') pos++;
            else break;
        }
    }

    private void expect(char c) {
        if (pos >= src.length() || src.charAt(pos) != c) {
            throw new JsonException("位置 " + pos + " 期望字符 '" + c + "'");
        }
        pos++;
    }

    private void expect(String literal) {
        if (!src.startsWith(literal, pos)) {
            throw new JsonException("位置 " + pos + " 期望字面量 " + literal);
        }
        pos += literal.length();
    }

    private static boolean isDigit(char c) {
        return c >= '0' && c <= '9';
    }
}
