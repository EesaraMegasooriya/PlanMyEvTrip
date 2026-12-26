package com.planmyevtrip.account;

import java.time.Clock;
import java.util.HashMap;
import java.util.Map;
import org.springframework.stereotype.Component;

/** Counts events per key in fixed time windows. Kept in memory only. */
@Component
public class Limits {
    private record Window(long number, int count) {}

    private final Map<String, Window> seen = new HashMap<>();
    private final Clock clock;

    public Limits(Clock clock) {
        this.clock = clock;
    }

    /** Counts this event, and says whether it is still within the limit. */
    public synchronized boolean allow(String key, int most, int seconds) {
        return count(key, seconds, 1) <= most;
    }

    /** Looks without counting. */
    public synchronized boolean reached(String key, int most, int seconds) {
        return count(key, seconds, 0) >= most;
    }

    public synchronized void clear(String key) {
        seen.remove(key);
    }

    private int count(String key, int seconds, int add) {
        long number = clock.instant().getEpochSecond() / seconds;
        if (seen.size() > 20_000) {
            seen.clear();
        }
        Window w = seen.get(key);
        int count = (w == null || w.number() != number ? 0 : w.count()) + add;
        if (add > 0) {
            seen.put(key, new Window(number, count));
        }
        return count;
    }
}
