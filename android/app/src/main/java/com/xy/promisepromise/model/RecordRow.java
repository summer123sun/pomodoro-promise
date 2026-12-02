package com.xy.promisepromise.model;

import java.util.LinkedHashMap;
import java.util.Map;

/** 记录表的一行（SPEC §7 R12）。 */
public final class RecordRow {

    public final String date;
    public final int pomodoros;
    /** 预估误差 = 预留方格总数 - 实际消耗番茄钟数；正为高估，负为低估 */
    public final int estimateError;
    public final int reestimates;
    public final boolean reviewed;
    /** 每日回顾四阶段：tracked / recorded / processed / visualized */
    public final Map<String, Boolean> stages;

    public RecordRow(String date, int pomodoros, int estimateError, int reestimates, boolean reviewed,
                     Map<String, Boolean> stages) {
        this.date = (date == null) ? "" : date;
        this.pomodoros = pomodoros;
        this.estimateError = estimateError;
        this.reestimates = reestimates;
        this.reviewed = reviewed;
        this.stages = (stages == null) ? new LinkedHashMap<String, Boolean>() : stages;
    }

    public static RecordRow fromJson(J j) {
        Map<String, Boolean> stages = new LinkedHashMap<String, Boolean>();
        J s = j.obj("stages");
        for (String key : s.raw().keySet()) {
            stages.put(key, s.b(key, false));
        }
        return new RecordRow(j.str("date", ""), j.i("pomodoros", 0), j.i("estimateError", 0),
                j.i("reestimates", 0), j.b("reviewed", false), stages);
    }

    public boolean stageDone(String stage) {
        Boolean v = stages.get(stage);
        return v != null && v.booleanValue();
    }
}
