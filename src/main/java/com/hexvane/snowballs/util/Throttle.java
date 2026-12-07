package com.hexvane.snowballs.util;

import java.util.concurrent.atomic.AtomicLong;

/** Lets something happen at most once per interval, such as a warning that would otherwise repeat every tick. */
public final class Throttle {
    private final long intervalMillis;
    private final AtomicLong last = new AtomicLong();

    public Throttle(long intervalMillis) {
        this.intervalMillis = intervalMillis;
    }

    /** True if the interval has passed since the last time this returned true. */
    public boolean tryAcquire() {
        long now = System.currentTimeMillis();
        long previous = last.get();
        return now - previous >= intervalMillis && last.compareAndSet(previous, now);
    }
}
