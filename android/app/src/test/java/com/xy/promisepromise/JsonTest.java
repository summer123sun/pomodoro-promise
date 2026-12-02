package com.xy.promisepromise;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.json.JsonWriter;

import org.junit.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 自研 JSON 解析器的单测（生产代码与单测共用同一实现）。 */
public class JsonTest {

    @Test
    public void 解析转义字符() {
        Map<String, Object> m = Json.parseObject(
                "{\"a\":\"q\\\" b\\\\ n\\n t\\t s\\/ r\\r bs\\b ff\\f\"}");
        assertEquals("q\" b\\ n\n t\t s/ r\r bs\b ff\f", m.get("a"));
    }

    @Test
    public void 解析Unicode转义() {
        Map<String, Object> m = Json.parseObject("{\"a\":\"\\u4e2d\\u6587\"}");
        assertEquals("中文", m.get("a"));
    }

    @Test
    public void 区分整数与小数() {
        Map<String, Object> m = Json.parseObject(
                "{\"int\":25,\"neg\":-7,\"zero\":0,\"dec\":1.5,\"exp\":1.2e3,\"huge\":123456789012345678901234567890}");
        assertTrue(m.get("int") instanceof Long);
        assertEquals(Long.valueOf(25L), m.get("int"));
        assertTrue(m.get("neg") instanceof Long);
        assertEquals(Long.valueOf(-7L), m.get("neg"));
        assertTrue(m.get("zero") instanceof Long);
        assertEquals(Long.valueOf(0L), m.get("zero"));
        assertTrue(m.get("dec") instanceof Double);
        assertEquals(1.5d, (Double) m.get("dec"), 0.0000001d);
        assertTrue(m.get("exp") instanceof Double);
        assertEquals(1200d, (Double) m.get("exp"), 0.0000001d);
        assertTrue(m.get("huge") instanceof Double);
    }

    @Test
    public void 解析布尔与null() {
        Map<String, Object> m = Json.parseObject("{\"t\":true,\"f\":false,\"n\":null}");
        assertEquals(Boolean.TRUE, m.get("t"));
        assertEquals(Boolean.FALSE, m.get("f"));
        assertTrue(m.containsKey("n"));
        assertNull(m.get("n"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void 解析嵌套对象与数组() {
        Map<String, Object> m = Json.parseObject("{\"a\":{\"b\":{\"c\":[1,2,{\"d\":\"x\"}]}}}");
        Map<String, Object> b = (Map<String, Object>) ((Map<String, Object>) m.get("a")).get("b");
        List<Object> c = (List<Object>) b.get("c");
        assertEquals(3, c.size());
        assertEquals(Long.valueOf(1L), c.get(0));
        assertEquals(Long.valueOf(2L), c.get(1));
        Map<String, Object> d = (Map<String, Object>) c.get(2);
        assertEquals("x", d.get("d"));
    }

    @Test
    @SuppressWarnings("unchecked")
    public void 解析空对象与空数组() {
        Map<String, Object> m = Json.parseObject("{\"o\":{},\"a\":[]}");
        assertTrue(((Map<String, Object>) m.get("o")).isEmpty());
        assertTrue(((List<Object>) m.get("a")).isEmpty());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void 区分估计值整数填充布尔与字符串数字键() {
        Map<String, Object> m = Json.parseObject(
                "{\"estimate\":3,\"filled\":true,\"pomodorosByMinutes\":{\"25\":2,\"40\":1}}");
        assertTrue(m.get("estimate") instanceof Long);
        assertEquals(Long.valueOf(3L), m.get("estimate"));
        assertTrue(m.get("filled") instanceof Boolean);
        assertEquals(Boolean.TRUE, m.get("filled"));
        Map<String, Object> buckets = (Map<String, Object>) m.get("pomodorosByMinutes");
        assertTrue(buckets.containsKey("25"));
        assertTrue(buckets.containsKey("40"));
        assertEquals(Long.valueOf(2L), buckets.get("25"));
    }

    @Test
    public void 非法JSON抛异常() {
        String[] bad = { "{", "{\"a\":}", "[1,]", "{\"a\":1}多余", "\"未闭合", "tru", "{" };
        for (String s : bad) {
            try {
                Json.parse(s);
                fail("应当抛出 JsonException：" + s);
            } catch (Json.JsonException e) {
                assertTrue(e.getMessage() != null && e.getMessage().length() > 0);
            }
        }
    }

    @Test
    public void 写出器可以被解析器读回() {
        Map<String, Object> body = new LinkedHashMap<String, Object>();
        body.put("type", "internal");
        body.put("title", "引号\"与换行\n");
        body.put("place", "today");
        body.put("count", 2);
        body.put("flag", Boolean.TRUE);
        body.put("missing", null);
        String text = JsonWriter.write(body);
        Map<String, Object> back = Json.parseObject(text);
        assertEquals("internal", back.get("type"));
        assertEquals("引号\"与换行\n", back.get("title"));
        assertEquals(Long.valueOf(2L), back.get("count"));
        assertEquals(Boolean.TRUE, back.get("flag"));
        assertNull(back.get("missing"));
    }
}
