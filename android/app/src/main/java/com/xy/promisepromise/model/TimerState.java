package com.xy.promisepromise.model;

/** 服务端计时器状态。番茄钟由服务端计时，客户端只做显示插值。 */
public final class TimerState {

    public static final String IDLE = "idle";
    public static final String RUNNING = "running";
    public static final String PAUSED = "paused";

    public final String status;
    public final String kind;
    public final int minutes;
    public final String activityId;
    public final String startedAt;
    public final String endsAt;
    public final int remainingSeconds;
    public final int voidedCount;
    public final boolean ringing;
    public final boolean settled;

    public TimerState(String status, String kind, int minutes, String activityId, String startedAt,
                      String endsAt, int remainingSeconds, int voidedCount, boolean ringing, boolean settled) {
        this.status = (status == null) ? IDLE : status;
        this.kind = (kind == null) ? "focus" : kind;
        this.minutes = minutes;
        this.activityId = activityId;
        this.startedAt = startedAt;
        this.endsAt = endsAt;
        this.remainingSeconds = remainingSeconds;
        this.voidedCount = voidedCount;
        this.ringing = ringing;
        this.settled = settled;
    }

    public static TimerState fromJson(J j) {
        return new TimerState(j.str("status", IDLE), j.str("kind", "focus"), j.i("minutes", 25),
                j.strOrNull("activityId"), j.strOrNull("startedAt"), j.strOrNull("endsAt"),
                j.i("remainingSeconds", 0), j.i("voidedCount", 0), j.b("ringing", false),
                j.has("settled"));
    }

    public boolean isRunning() {
        return RUNNING.equals(status);
    }

    public boolean isPaused() {
        return PAUSED.equals(status);
    }

    public boolean isIdle() {
        return IDLE.equals(status);
    }

    /** 计时总长度（秒） */
    public int totalSeconds() {
        return minutes * 60;
    }
}
