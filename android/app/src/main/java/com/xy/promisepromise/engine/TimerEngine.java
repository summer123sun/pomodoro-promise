package com.xy.promisepromise.engine;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** 计时器领域层（按 server/domain/timer.js 移植）。 */
public final class TimerEngine {

    public static final List<String> KINDS = Arrays.asList("focus", "shortBreak", "longBreak", "transaction");

    private final Clock clock;
    private final Rules rules;

    public TimerEngine(Clock clock, Rules rules) {
        this.clock = clock;
        this.rules = rules;
    }

    private static double orDefault(Object v, double def) {
        double d = Values.num(v);
        return (Double.isNaN(d) || d == 0) ? def : d;
    }

    private double defaultMinutes(Map<String, Object> state, String kind) {
        Map<String, Object> s = Values.asMap(state.get("settings"));
        if ("focus".equals(kind)) return orDefault(s == null ? null : s.get("pomodoroMinutes"), 25);
        if ("shortBreak".equals(kind)) return orDefault(s == null ? null : s.get("shortBreakMinutes"), 5);
        if ("longBreak".equals(kind)) return orDefault(s == null ? null : s.get("longBreakMinutes"), 20);
        return 40;
    }

    @SuppressWarnings("unchecked")
    public Map<String, Object> startTimer(Map<String, Object> state, Map<String, Object> payload) {
        Map<String, Object> body = (payload == null) ? new LinkedHashMap<String, Object>() : payload;
        Object kindObj = body.get("kind");
        String kind = Values.truthy(kindObj) ? Values.jsString(kindObj) : "focus";
        if (!KINDS.contains(kind)) throw new RuleException("未知的计时类型：" + kind);
        Map<String, Object> t = Values.asMap(state.get("timer"));
        if ("running".equals(t.get("status"))) throw new RuleException("已有计时器在运行");
        double minutes;
        Object rawMinutes = body.get("minutes");
        if (rawMinutes == null) {
            minutes = defaultMinutes(state, kind);
        } else {
            minutes = Values.num(rawMinutes);
        }
        if (Double.isNaN(minutes) || Double.isInfinite(minutes) || minutes <= 0 || minutes > 240) {
            throw new RuleException("计时长度必须是 1~240 分钟");
        }
        minutes = Math.floor(minutes + 0.5);
        Object activityId = null;
        if ("focus".equals(kind)) {
            Map<String, Object> today = Values.asMap(state.get("today"));
            Object bodyAid = body.get("activityId");
            activityId = Values.truthy(bodyAid) ? bodyAid : (today == null ? null : today.get("currentActivityId"));
            Map<String, Object> entry = (activityId != null && Values.truthy(activityId))
                    ? rules.findCommitted(state, Values.jsString(activityId)) : null;
            if (entry == null) throw new RuleException("请先在今日待办中选一个当前活动");
            if (Values.truthy(entry.get("completed"))) throw new RuleException("该活动已完成");
        }
        long now = clock.nowMs();
        t.put("status", "running");
        t.put("kind", kind);
        t.put("minutes", Values.L((long) minutes));
        t.put("activityId", activityId);
        t.put("startedAt", Rules.isoFromMs(now));
        t.put("endsAt", Rules.isoFromMs(now + (long) minutes * 60000L));
        t.put("remainingSeconds", Values.L((long) minutes * 60L));
        t.put("settled", null);
        t.put("ringing", Boolean.FALSE);
        return t;
    }

    public Map<String, Object> pauseTimer(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        if (!"running".equals(t.get("status"))) throw new RuleException("没有正在运行的计时器");
        t.put("remainingSeconds", Values.L(remainingSeconds(state)));
        t.put("status", "paused");
        return t;
    }

    public Map<String, Object> resumeTimer(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        if (!"paused".equals(t.get("status"))) throw new RuleException("没有已暂停的计时器");
        long now = clock.nowMs();
        long remain = Values.lng(t, "remainingSeconds", 0);
        t.put("endsAt", Rules.isoFromMs(now + remain * 1000L));
        t.put("status", "running");
        return t;
    }

    public Map<String, Object> stopTimer(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        if ("idle".equals(t.get("status"))) throw new RuleException("没有正在运行的计时器");
        t.put("voidedCount", Values.L(Values.lng(t, "voidedCount", 0) + 1));
        t.put("status", "idle");
        t.put("startedAt", null);
        t.put("endsAt", null);
        t.put("remainingSeconds", Values.L(0));
        t.put("activityId", null);
        t.put("settled", null);
        t.put("ringing", Boolean.FALSE);
        return t;
    }

    public long remainingSeconds(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        String status = Values.str(t, "status", "idle");
        if ("paused".equals(status)) {
            long v = Values.lng(t, "remainingSeconds", 0);
            return Math.max(0L, v);
        }
        if (!"running".equals(status)) return 0L;
        String endsAt = Values.strOrNull(t, "endsAt");
        if (endsAt == null) return 0L;
        double left = Math.ceil((Rules.parseIso(endsAt) - clock.nowMs()) / 1000.0);
        return left > 0 ? (long) left : 0L;
    }

    public boolean settleIfDue(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        if (!"running".equals(t.get("status"))) return false;
        String endsAt = Values.strOrNull(t, "endsAt");
        if (endsAt == null) return false;
        if (Values.truthy(t.get("settled"))) return false;
        if (clock.nowMs() < Rules.parseIso(endsAt)) return false;
        settle(state);
        return true;
    }

    public Map<String, Object> settle(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        Map<String, Object> today = Values.asMap(state.get("today"));
        Object minutesObj = t.get("minutes");
        String bucket = Values.numberString(minutesObj instanceof Number ? (Number) minutesObj : Values.L(0));
        Map<String, Object> buckets = Values.asMap(today.get("pomodorosByMinutes"));
        if (buckets == null) {
            buckets = new LinkedHashMap<String, Object>();
            today.put("pomodorosByMinutes", buckets);
        }
        Map<String, Object> settled = new LinkedHashMap<String, Object>();
        settled.put("at", Rules.isoFromMs(clock.nowMs()));
        settled.put("kind", t.get("kind"));
        settled.put("minutes", t.get("minutes"));
        settled.put("activityId", t.get("activityId"));
        t.put("settled", settled);
        t.put("ringing", Boolean.TRUE);
        t.put("status", "idle");
        t.put("startedAt", null);
        t.put("endsAt", null);
        t.put("remainingSeconds", Values.L(0));
        String kind = Values.str(t, "kind", "focus");
        if ("focus".equals(kind) || "transaction".equals(kind)) {
            long n = Values.lng(buckets, bucket, 0);
            buckets.put(bucket, Values.L(n + 1));
        }
        if ("focus".equals(kind)) {
            Map<String, Object> settings = Values.asMap(state.get("settings"));
            double std = orDefault(settings == null ? null : settings.get("pomodoroMinutes"), 25);
            double mins = Values.num(minutesObj);
            if (mins == std) {
                today.put("pomodorosCompleted", Values.L(Values.lng(today, "pomodorosCompleted", 0) + 1));
            }
            Object activityId = t.get("activityId");
            if (Values.truthy(activityId)) {
                Map<String, Object> entry = rules.findCommitted(state, Values.jsString(activityId));
                if (entry != null && !Values.truthy(entry.get("completed"))) {
                    rules.drawX(state, Values.jsString(activityId));
                }
            }
        }
        return settled;
    }

    public Map<String, Object> ackTimer(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        settleIfDue(state);
        t.put("ringing", Boolean.FALSE);
        return t;
    }

    public Map<String, Object> timerState(Map<String, Object> state) {
        Map<String, Object> t = Values.asMap(state.get("timer"));
        Map<String, Object> out = new LinkedHashMap<String, Object>();
        out.put("status", t.get("status"));
        out.put("kind", t.get("kind"));
        out.put("minutes", t.get("minutes"));
        out.put("activityId", t.get("activityId"));
        out.put("startedAt", t.get("startedAt"));
        out.put("endsAt", t.get("endsAt"));
        out.put("remainingSeconds", Values.L(remainingSeconds(state)));
        out.put("voidedCount", Values.L(Values.lng(t, "voidedCount", 0)));
        out.put("ringing", Boolean.valueOf(Values.truthy(t.get("ringing"))));
        Object settled = t.get("settled");
        out.put("settled", Values.truthy(settled) ? settled : null);
        return out;
    }
}
