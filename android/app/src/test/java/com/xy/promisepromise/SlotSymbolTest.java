package com.xy.promisepromise;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.xy.promisepromise.model.Slot;
import com.xy.promisepromise.model.SlotKind;

import org.junit.Test;

/** 符号映射：box -> □，circle -> ○，triangle -> △；filled 则形状内画红色 X。 */
public class SlotSymbolTest {

    @Test
    public void 形状字形映射() {
        assertEquals("□", SlotKind.BOX.symbol());
        assertEquals("○", SlotKind.CIRCLE.symbol());
        assertEquals("△", SlotKind.TRIANGLE.symbol());
    }

    @Test
    public void wire名映射() {
        assertEquals("box", SlotKind.BOX.wire());
        assertEquals("circle", SlotKind.CIRCLE.wire());
        assertEquals("triangle", SlotKind.TRIANGLE.wire());
    }

    @Test
    public void 按wire名解析形状() {
        assertEquals(SlotKind.BOX, SlotKind.fromWire("box"));
        assertEquals(SlotKind.CIRCLE, SlotKind.fromWire("circle"));
        assertEquals(SlotKind.TRIANGLE, SlotKind.fromWire("triangle"));
        assertEquals(SlotKind.BOX, SlotKind.fromWire("unknown"));
    }

    @Test
    public void 未填充为空心填充则带X() {
        Slot empty = new Slot(SlotKind.BOX, false);
        assertEquals("□", empty.shape());
        assertFalse(empty.hasCross());
        assertEquals("□", empty.describe());

        Slot filled = new Slot(SlotKind.BOX, true);
        assertEquals("□", filled.shape());
        assertTrue(filled.hasCross());
        assertEquals("□(✕)", filled.describe());
    }

    @Test
    public void 圆与三角同样支持填充态() {
        assertEquals("○", new Slot(SlotKind.CIRCLE, false).shape());
        assertTrue(new Slot(SlotKind.CIRCLE, true).hasCross());
        assertEquals("△", new Slot(SlotKind.TRIANGLE, false).shape());
        assertTrue(new Slot(SlotKind.TRIANGLE, true).hasCross());
    }
}
