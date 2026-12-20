package com.xy.promisepromise.engine;

/** 系统时钟。 */
public final class SystemClock implements Clock {
    @Override
    public long nowMs() {
        return System.currentTimeMillis();
    }
}
