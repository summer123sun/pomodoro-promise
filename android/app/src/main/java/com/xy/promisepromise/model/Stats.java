package com.xy.promisepromise.model;

/** GET /api/stats 的内容。 */
public final class Stats {

    public final double avgDailyPomodoros;
    public final double avgPomodorosPerActivity;
    public final double avgLeadTimeDays;
    public final DrumBufferRope drumBufferRope;

    public Stats(double avgDailyPomodoros, double avgPomodorosPerActivity, double avgLeadTimeDays,
                 DrumBufferRope drumBufferRope) {
        this.avgDailyPomodoros = avgDailyPomodoros;
        this.avgPomodorosPerActivity = avgPomodorosPerActivity;
        this.avgLeadTimeDays = avgLeadTimeDays;
        this.drumBufferRope = (drumBufferRope == null) ? new DrumBufferRope(0, 0, 0, 10, DrumBufferRope.BALANCED, 0) : drumBufferRope;
    }

    public static Stats fromJson(J j) {
        return new Stats(j.d("avgDailyPomodoros", 0), j.d("avgPomodorosPerActivity", 0),
                j.d("avgLeadTimeDays", 0), DrumBufferRope.fromJson(j.obj("drumBufferRope")));
    }
}
