package com.xy.promisepromise.engine;

/** 固定时钟（JVM 单测/golden 回放用）。 */
public final class FixedClock implements Clock {
    private final long ms;

    public FixedClock(long ms) {
        this.ms = ms;
    }

    @Override
    public long nowMs() {
        return ms;
    }
}
