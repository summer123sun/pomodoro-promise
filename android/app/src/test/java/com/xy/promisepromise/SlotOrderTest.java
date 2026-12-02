package com.xy.promisepromise;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.json.Json;
import com.xy.promisepromise.model.CommittedEntry;
import com.xy.promisepromise.model.J;
import com.xy.promisepromise.model.SlotKind;

import org.junit.Test;

import java.util.Map;

/** slots 顺序与 filled 判定：服务端给的数组顺序即渲染顺序，本端不重排。 */
public class SlotOrderTest {

    private static CommittedEntry entry(String json) {
        Map<String, Object> map = Json.parseObject(json);
        return CommittedEntry.fromJson(J.of(map));
    }

    @Test
    public void 顺序保真且filled判定正确() {
        CommittedEntry e = entry("{\"slots\":["
                + "{\"kind\":\"box\",\"filled\":true},"
                + "{\"kind\":\"box\",\"filled\":false},"
                + "{\"kind\":\"circle\",\"filled\":false},"
                + "{\"kind\":\"circle\",\"filled\":true},"
                + "{\"kind\":\"triangle\",\"filled\":false}]}");

        assertEquals(5, e.slots.size());
        assertEquals(SlotKind.BOX, e.slots.get(0).kind);
        assertEquals(SlotKind.BOX, e.slots.get(1).kind);
        assertEquals(SlotKind.CIRCLE, e.slots.get(2).kind);
        assertEquals(SlotKind.CIRCLE, e.slots.get(3).kind);
        assertEquals(SlotKind.TRIANGLE, e.slots.get(4).kind);

        assertTrue(e.slots.get(0).filled);
        assertFalse(e.slots.get(1).filled);
        assertFalse(e.slots.get(2).filled);
        assertTrue(e.slots.get(3).filled);
        assertFalse(e.slots.get(4).filled);

        assertEquals("□", e.slots.get(0).shape());
        assertEquals("○", e.slots.get(2).shape());
        assertEquals("△", e.slots.get(4).shape());

        assertEquals(2, e.usedSlots());
        assertEquals(2, e.reservedBoxes());
    }

    @Test
    public void 不自行重排slots顺序() {
        CommittedEntry e = entry("{\"slots\":["
                + "{\"kind\":\"circle\",\"filled\":false},"
                + "{\"kind\":\"box\",\"filled\":false}]}");
        assertEquals(SlotKind.CIRCLE, e.slots.get(0).kind);
        assertEquals(SlotKind.BOX, e.slots.get(1).kind);
    }

    @Test
    public void 空slots不报错() {
        CommittedEntry e = entry("{\"slots\":[]}");
        assertEquals(0, e.slots.size());
        assertEquals(0, e.reservedBoxes());
        assertEquals(0, e.usedSlots());
    }

    @Test
    public void filled缺失时按未填充处理() {
        CommittedEntry e = entry("{\"slots\":[{\"kind\":\"box\"}]}");
        assertEquals(1, e.slots.size());
        assertFalse(e.slots.get(0).filled);
    }
}
