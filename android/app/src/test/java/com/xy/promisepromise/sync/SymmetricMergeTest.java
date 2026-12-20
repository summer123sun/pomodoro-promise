package com.xy.promisepromise.sync;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.engine.Values;
import com.xy.promisepromise.json.Json;

import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 对称合并与共享 golden 夹具回放（阶段3）：fixtures/golden/merge-vectors.json 与 snapshot-vectors.json。 */
public class SymmetricMergeTest {

    private static String readResource(String name) {
        InputStream in = SymmetricMergeTest.class.getResourceAsStream(name);
        if (in == null) throw new AssertionError("找不到夹具资源：" + name);
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            in.close();
            return new String(out.toByteArray(), "UTF-8");
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    @Test
    public void 信封合并向量与共享golden夹具逐条一致() {
        Map<String, Object> doc = Json.parseObject(readResource("/golden/merge-vectors.json"));
        List<Object> vectors = Values.asList(doc.get("vectors"));
        assertTrue(vectors.size() > 0);
        for (Object vo : vectors) {
            Map<String, Object> v = Values.asMap(vo);
            String id = Values.str(v, "id", "");
            Object a = v.get("a");
            Object b = v.get("b");
            Object expected = v.get("expected");
            Map<String, Object> actual = SymmetricMerge.mergeEnvelope(a, b);
            assertEquals("[" + id + "]",
                    SymmetricMerge.canonicalValue(expected), SymmetricMerge.canonicalValue(actual));
            Map<String, Object> reverse = SymmetricMerge.mergeEnvelope(b, a);
            assertEquals("[" + id + "] 交换律",
                    SymmetricMerge.canonicalValue(actual), SymmetricMerge.canonicalValue(reverse));
            Map<String, Object> idempotent = SymmetricMerge.mergeEnvelope(actual, expected);
            assertEquals("[" + id + "] 幂等",
                    SymmetricMerge.canonicalValue(expected), SymmetricMerge.canonicalValue(idempotent));
        }
    }

    @Test
    public void 快照合并向量与共享golden夹具逐条一致() {
        Map<String, Object> doc = Json.parseObject(readResource("/golden/snapshot-vectors.json"));
        List<Object> vectors = Values.asList(doc.get("vectors"));
        assertTrue(vectors.size() > 0);
        for (Object vo : vectors) {
            Map<String, Object> v = Values.asMap(vo);
            String id = Values.str(v, "id", "");
            Object local = v.get("local");
            Object remote = v.get("remote");
            Object expected = v.get("expected");
            Map<String, Object> actual = SymmetricMerge.mergeSnapshots(local, remote);
            assertEquals("[" + id + "]",
                    SymmetricMerge.canonicalValue(expected), SymmetricMerge.canonicalValue(actual));
            Map<String, Object> reverse = SymmetricMerge.mergeSnapshots(remote, local);
            assertEquals("[" + id + "] 交换律",
                    SymmetricMerge.canonicalValue(actual), SymmetricMerge.canonicalValue(reverse));
            Map<String, Object> idempotent = SymmetricMerge.mergeSnapshots(actual, expected);
            assertEquals("[" + id + "] 幂等",
                    SymmetricMerge.canonicalValue(expected), SymmetricMerge.canonicalValue(idempotent));
        }
    }

    @Test
    public void 字段时间戳相等时按规范化JSON字典序决胜() {
        Map<String, Object> aValue = new LinkedHashMap<String, Object>();
        aValue.put("n", Values.D(0.5));
        aValue.put("s", "中文");
        Map<String, Object> bValue = new LinkedHashMap<String, Object>();
        bValue.put("n", Values.D(0.25));
        bValue.put("s", "abc");

        Map<String, Object> a = new LinkedHashMap<String, Object>();
        a.put("value", aValue);
        a.put("updatedAt", "2026-12-03T02:00:00.000Z");
        a.put("fieldUpdatedAt", new LinkedHashMap<String, Object>());
        Map<String, Object> b = new LinkedHashMap<String, Object>();
        b.put("value", bValue);
        b.put("updatedAt", "2026-12-03T02:00:00.000Z");
        b.put("fieldUpdatedAt", new LinkedHashMap<String, Object>());

        Map<String, Object> merged = SymmetricMerge.mergeEnvelope(a, b);
        Map<String, Object> value = Values.asMap(merged.get("value"));
        assertEquals(0.5, Values.dbl(value, "n", 0), 0.0);
        assertEquals("中文", Values.str(value, "s", ""));

        assertEquals("0.5", SymmetricMerge.canonicalValue(Values.D(0.5)));
        assertEquals("2", SymmetricMerge.canonicalValue(Values.L(2)));
        assertEquals("\"中文\"", SymmetricMerge.canonicalValue("中文"));
        assertEquals("{\"a\":1,\"b\":2}", SymmetricMerge.canonicalValue(Values.map("b", Values.L(2), "a", Values.L(1))));
        assertTrue(SyncEntities.deepEqual(Values.L(2), Values.D(2.0)));
        assertTrue(!SyncEntities.deepEqual(Values.L(2), Values.D(2.5)));
    }
}
