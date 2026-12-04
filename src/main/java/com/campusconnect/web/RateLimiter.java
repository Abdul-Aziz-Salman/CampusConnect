package com.campusconnect.web;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;

/** Allows at most 'max' actions per 'windowMillis' for each key (an IP address or a username). */
public class RateLimiter {
    private final int max;
    private final long windowMillis;
    private final Map<String, ArrayDeque<Long>> hits = new HashMap<>();

    public RateLimiter(int max, long windowMillis) {
        this.max = max;
        this.windowMillis = windowMillis;
    }

    public synchronized boolean allow(String key) {
        return allow(key, System.currentTimeMillis());
    }

    public synchronized boolean allow(String key, long now) {
        if (hits.size() > 10_000) {
            prune(now);
        }
        ArrayDeque<Long> times = hits.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!times.isEmpty() && now - times.peekFirst() >= windowMillis) {
            times.pollFirst();
        }
        if (times.size() >= max) {
            return false;
        }
        times.addLast(now);
        return true;
    }

    private void prune(long now) {
        hits.values().removeIf(times -> times.isEmpty() || now - times.peekLast() >= windowMillis);
        if (hits.size() > 50_000) {
            hits.clear(); // last resort so memory can never grow without limit
        }
    }
}
