package com.xy.promisepromise.model;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 完整状态（GET /api/state 的 state 字段，或任何写操作返回的 state 字段）。
 * 写操作一律返回完整新状态，客户端整体刷新，不做增量 diff。
 */
public final class AppState {

    public final Settings settings;
    public final List<ActivityItem> activityList;
    public final Today today;
    public final List<RecordRow> records;
    public final TimerState timer;

    public AppState(Settings settings, List<ActivityItem> activityList, Today today,
                    List<RecordRow> records, TimerState timer) {
        this.settings = (settings == null) ? new Settings("", 25, 5, 20, 4, 10, true) : settings;
        this.activityList = (activityList == null) ? new ArrayList<ActivityItem>() : activityList;
        this.today = (today == null) ? new Today("", null, null, null, 0, null) : today;
        this.records = (records == null) ? new ArrayList<RecordRow>() : records;
        this.timer = (timer == null) ? new TimerState("idle", "focus", 25, null, null, null, 0, 0, false, false) : timer;
    }

    public static AppState fromJson(Map<String, Object> map) {
        return fromJson(J.of(map));
    }

    public static AppState fromJson(J j) {
        List<ActivityItem> activities = new ArrayList<ActivityItem>();
        for (J a : j.list("activityList")) {
            activities.add(ActivityItem.fromJson(a));
        }
        List<RecordRow> records = new ArrayList<RecordRow>();
        for (J r : j.list("records")) {
            records.add(RecordRow.fromJson(r));
        }
        return new AppState(Settings.fromJson(j.obj("settings")), activities,
                Today.fromJson(j.obj("today")), records, TimerState.fromJson(j.obj("timer")));
    }

    /** 未完成的活动（与 GET /api/activities 的口径一致） */
    public List<ActivityItem> openActivities() {
        List<ActivityItem> out = new ArrayList<ActivityItem>();
        for (ActivityItem a : activityList) {
            if (!a.done) out.add(a);
        }
        return out;
    }
}
