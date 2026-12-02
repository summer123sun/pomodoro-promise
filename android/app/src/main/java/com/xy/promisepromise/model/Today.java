package com.xy.promisepromise.model;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 今日视图的全部数据。 */
public final class Today {

    public final String date;
    public final List<CommittedEntry> committed;
    public final List<UnplannedItem> unplannedUrgent;
    /** R14：任一时刻只有一个当前活动 */
    public final String currentActivityId;
    public final int pomodorosCompleted;
    /** R4：按长度分桶，key 是字符串数字（"25" / "40"） */
    public final Map<String, Integer> pomodorosByMinutes;

    public Today(String date, List<CommittedEntry> committed, List<UnplannedItem> unplannedUrgent,
                 String currentActivityId, int pomodorosCompleted, Map<String, Integer> pomodorosByMinutes) {
        this.date = (date == null) ? "" : date;
        this.committed = (committed == null) ? new ArrayList<CommittedEntry>() : committed;
        this.unplannedUrgent = (unplannedUrgent == null) ? new ArrayList<UnplannedItem>() : unplannedUrgent;
        this.currentActivityId = currentActivityId;
        this.pomodorosCompleted = pomodorosCompleted;
        this.pomodorosByMinutes = (pomodorosByMinutes == null)
                ? new LinkedHashMap<String, Integer>() : pomodorosByMinutes;
    }

    public static Today fromJson(J j) {
        List<CommittedEntry> committed = new ArrayList<CommittedEntry>();
        for (J e : j.list("committed")) {
            committed.add(CommittedEntry.fromJson(e));
        }
        List<UnplannedItem> urgent = new ArrayList<UnplannedItem>();
        for (J u : j.list("unplannedUrgent")) {
            urgent.add(UnplannedItem.fromJson(u));
        }
        Map<String, Integer> buckets = new LinkedHashMap<String, Integer>();
        J byMinutes = j.obj("pomodorosByMinutes");
        for (String key : byMinutes.raw().keySet()) {
            Object v = byMinutes.raw().get(key);
            buckets.put(key, (v instanceof Number) ? ((Number) v).intValue() : 0);
        }
        return new Today(j.str("date", ""), committed, urgent, j.strOrNull("currentActivityId"),
                j.i("pomodorosCompleted", 0), buckets);
    }

    /** 今日未完成预估 = 所有承诺的原始方格总数 */
    public int totalReserved() {
        int n = 0;
        for (CommittedEntry e : committed) {
            n += e.reservedBoxes();
        }
        return n;
    }

    /** 当前活动条目（可能为 null） */
    public CommittedEntry currentEntry() {
        if (currentActivityId == null) return null;
        for (CommittedEntry e : committed) {
            if (e.activityId.equals(currentActivityId)) return e;
        }
        return null;
    }
}
