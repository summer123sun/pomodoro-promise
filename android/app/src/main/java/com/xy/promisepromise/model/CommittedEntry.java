package com.xy.promisepromise.model;

import java.util.ArrayList;
import java.util.List;

/** 今日待办中的一条承诺。 */
public final class CommittedEntry {

    public final String activityId;
    public final String title;
    public final List<Slot> slots;
    public final boolean completed;
    public final List<Mark> internalMarks;
    public final List<Mark> externalMarks;
    /** 0=未重估 1=二次预估 2=三次预估 */
    public final int reestimateLevel;
    /** 三次预估仍不够 -> 提示拆分活动 */
    public final boolean needsSplit;
    /** 有已消耗但无处安放的 X */
    public final boolean pendingFill;
    /** 下一次重估要追加的形状：circle / triangle / null */
    public final String pendingReestimate;
    public final int pendingReestimateCount;

    public CommittedEntry(String activityId, String title, List<Slot> slots, boolean completed,
                          List<Mark> internalMarks, List<Mark> externalMarks, int reestimateLevel,
                          boolean needsSplit, boolean pendingFill,
                          String pendingReestimate, int pendingReestimateCount) {
        this.activityId = (activityId == null) ? "" : activityId;
        this.title = (title == null) ? "" : title;
        this.slots = (slots == null) ? new ArrayList<Slot>() : slots;
        this.completed = completed;
        this.internalMarks = (internalMarks == null) ? new ArrayList<Mark>() : internalMarks;
        this.externalMarks = (externalMarks == null) ? new ArrayList<Mark>() : externalMarks;
        this.reestimateLevel = reestimateLevel;
        this.needsSplit = needsSplit;
        this.pendingFill = pendingFill;
        this.pendingReestimate = pendingReestimate;
        this.pendingReestimateCount = pendingReestimateCount;
    }

    public static CommittedEntry fromJson(J j) {
        List<Slot> slots = new ArrayList<Slot>();
        for (J s : j.list("slots")) {
            slots.add(Slot.fromJson(s));
        }
        List<Mark> internal = new ArrayList<Mark>();
        for (J m : j.list("internalMarks")) {
            internal.add(Mark.fromJson(m));
        }
        List<Mark> external = new ArrayList<Mark>();
        for (J m : j.list("externalMarks")) {
            external.add(Mark.fromJson(m));
        }
        J pending = j.obj("pendingReestimate");
        return new CommittedEntry(
                j.str("activityId", ""),
                j.str("title", ""),
                slots,
                j.b("completed", false),
                internal,
                external,
                j.i("reestimateLevel", 0),
                j.b("needsSplit", false),
                j.b("pendingFill", false),
                pending.has("next") ? pending.str("next", "") : null,
                pending.i("count", 0));
    }

    /** 原始预估方格数（= Web 版 totalReserved 的口径） */
    public int reservedBoxes() {
        int n = 0;
        for (Slot s : slots) {
            if (s.kind == SlotKind.BOX) n++;
        }
        return n;
    }

    /** 已消耗的格数（filled 的数量） */
    public int usedSlots() {
        int n = 0;
        for (Slot s : slots) {
            if (s.filled) n++;
        }
        return n;
    }
}
