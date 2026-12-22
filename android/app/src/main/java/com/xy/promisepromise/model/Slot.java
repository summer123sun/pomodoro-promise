package com.xy.promisepromise.model;

/**
 * 一个预估格。filled=true 时在形状内画红色 X（SPEC §9.2）。
 * 渲染顺序 = slots 数组顺序（本地引擎保证 box -> circle -> triangle），本类不另立排序规则。
 */
public final class Slot {

    public final SlotKind kind;
    public final boolean filled;

    public Slot(SlotKind kind, boolean filled) {
        this.kind = (kind == null) ? SlotKind.BOX : kind;
        this.filled = filled;
    }

    public static Slot fromJson(J j) {
        return new Slot(SlotKind.fromWire(j.str("kind", SlotKind.BOX.wire())), j.b("filled", false));
    }

    /** 空心形状：□ / ○ / △ */
    public String shape() {
        return kind.symbol();
    }

    /** 形状内是否画红色 X */
    public boolean hasCross() {
        return filled;
    }

    /** 纯文本描述（无障碍标签与单测断言用） */
    public String describe() {
        return filled ? (kind.symbol() + "(✕)") : kind.symbol();
    }

    @Override
    public String toString() {
        return describe();
    }
}
