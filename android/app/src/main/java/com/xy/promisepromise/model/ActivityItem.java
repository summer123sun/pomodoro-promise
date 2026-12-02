package com.xy.promisepromise.model;

/** 活动清单里的一条活动。 */
public final class ActivityItem {

    public final String id;
    public final String title;
    public final int estimate;
    /** ISO 日期字符串或 null */
    public final String deadline;
    /** 原书里的 U 标记（计划外） */
    public final boolean unplanned;
    public final boolean done;
    public final String createdAt;
    public final String committedOn;

    public ActivityItem(String id, String title, int estimate, String deadline, boolean unplanned,
                        boolean done, String createdAt, String committedOn) {
        this.id = (id == null) ? "" : id;
        this.title = (title == null) ? "" : title;
        this.estimate = estimate;
        this.deadline = deadline;
        this.unplanned = unplanned;
        this.done = done;
        this.createdAt = (createdAt == null) ? "" : createdAt;
        this.committedOn = (committedOn == null) ? "" : committedOn;
    }

    public static ActivityItem fromJson(J j) {
        return new ActivityItem(j.str("id", ""), j.str("title", ""), j.i("estimate", 0),
                j.strOrNull("deadline"), j.b("unplanned", false), j.b("done", false),
                j.str("createdAt", ""), j.strOrNull("committedOn"));
    }
}
