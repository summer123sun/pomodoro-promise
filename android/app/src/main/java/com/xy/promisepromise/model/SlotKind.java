package com.xy.promisepromise.model;

/**
 * 预估格的形状（SPEC §6 slots 规则）。
 * box = 原始预估方格，circle = 二次预估圆圈，triangle = 三次预估三角。
 */
public enum SlotKind {
    BOX("box", "□"),
    CIRCLE("circle", "○"),
    TRIANGLE("triangle", "△");

    private final String wire;
    private final String symbol;

    SlotKind(String wire, String symbol) {
        this.wire = wire;
        this.symbol = symbol;
    }

    /** 服务端 wire 值 */
    public String wire() {
        return wire;
    }

    /** 空心形状字形：□ / ○ / △ */
    public String symbol() {
        return symbol;
    }

    /** 按 wire 值解析；未知值退回 BOX（服务端只会发这三种） */
    public static SlotKind fromWire(String value) {
        if (value != null) {
            for (SlotKind k : values()) {
                if (k.wire.equals(value)) return k;
            }
        }
        return BOX;
    }
}
