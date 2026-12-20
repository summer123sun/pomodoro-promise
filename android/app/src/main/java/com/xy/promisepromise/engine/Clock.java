package com.xy.promisepromise.engine;

/** 可注入时钟（生产用 SystemClock，单测用 FixedClock）。 */
public interface Clock {
    long nowMs();
}
