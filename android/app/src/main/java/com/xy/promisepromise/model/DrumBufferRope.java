package com.xy.promisepromise.model;

/** 鼓-缓冲区-绳子（SPEC §7 R13）。 */
public final class DrumBufferRope {

    public static final String SURPLUS = "surplus";
    public static final String SCARCE = "scarce";
    public static final String BALANCED = "balanced";

    public final double drum;
    public final int buffer;
    public final double target;
    public final int bufferDays;
    public final String status;
    public final int todayPomodoros;

    public DrumBufferRope(double drum, int buffer, double target, int bufferDays, String status,
                          int todayPomodoros) {
        this.drum = drum;
        this.buffer = buffer;
        this.target = target;
        this.bufferDays = bufferDays;
        this.status = (status == null) ? BALANCED : status;
        this.todayPomodoros = todayPomodoros;
    }

    public static DrumBufferRope fromJson(J j) {
        return new DrumBufferRope(j.d("drum", 0), j.i("buffer", 0), j.d("target", 0),
                j.i("bufferDays", 10), j.str("status", BALANCED), j.i("todayPomodoros", 0));
    }

    /** status 的中文标签 */
    public String statusLabel() {
        if (SURPLUS.equals(status)) return "过剩";
        if (SCARCE.equals(status)) return "萧条";
        return "平衡";
    }
}
