package com.xy.promisepromise.model;

/** 服务端设置（PUT /api/settings 的内容）。 */
public final class Settings {

    public final String userName;
    public final int pomodoroMinutes;
    public final int shortBreakMinutes;
    public final int longBreakMinutes;
    public final int longBreakEvery;
    public final int bufferDays;
    public final boolean soundEnabled;

    public Settings(String userName, int pomodoroMinutes, int shortBreakMinutes, int longBreakMinutes,
                    int longBreakEvery, int bufferDays, boolean soundEnabled) {
        this.userName = (userName == null) ? "" : userName;
        this.pomodoroMinutes = pomodoroMinutes;
        this.shortBreakMinutes = shortBreakMinutes;
        this.longBreakMinutes = longBreakMinutes;
        this.longBreakEvery = longBreakEvery;
        this.bufferDays = bufferDays;
        this.soundEnabled = soundEnabled;
    }

    public static Settings fromJson(J j) {
        return new Settings(j.str("userName", ""), j.i("pomodoroMinutes", 25),
                j.i("shortBreakMinutes", 5), j.i("longBreakMinutes", 20),
                j.i("longBreakEvery", 4), j.i("bufferDays", 10), j.b("soundEnabled", true));
    }
}
