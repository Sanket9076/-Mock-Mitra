package com.mockmitra.service;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class RateLimitService {

    public record RateLimitDecision(boolean allowed, long remaining, long retryAfterSeconds) {}

    private static final long WINDOW_MILLIS = 60_000L;

    private final boolean enabled;
    private final int requestsPerMinute;
    private final Clock clock;
    private final ConcurrentHashMap<String, Deque<Long>> buckets = new ConcurrentHashMap<>();

    @Autowired
    public RateLimitService(
            @Value("${app.rate-limit.enabled:true}") boolean enabled,
            @Value("${app.rate-limit.requests-per-minute:60}") int requestsPerMinute
    ) {
        this(enabled, requestsPerMinute, Clock.systemUTC());
    }

    public RateLimitService(boolean enabled, int requestsPerMinute, Clock clock) {
        this.enabled = enabled;
        this.requestsPerMinute = Math.max(1, requestsPerMinute);
        this.clock = clock;
    }

    public RateLimitDecision checkAndConsume(String key) {
        if (!enabled) {
            return new RateLimitDecision(true, requestsPerMinute, 0L);
        }

        String normalizedKey = (key == null || key.isBlank()) ? "anonymous" : key;
        long now = clock.millis();
        long cutoff = now - WINDOW_MILLIS;

        Deque<Long> timestamps = buckets.computeIfAbsent(normalizedKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }

            if (timestamps.size() >= requestsPerMinute) {
                long oldest = timestamps.peekFirst();
                long waitMillis = Math.max(1_000L, (oldest + WINDOW_MILLIS) - now);
                long retryAfterSeconds = (waitMillis + 999L) / 1000L;
                return new RateLimitDecision(false, 0L, retryAfterSeconds);
            }

            timestamps.addLast(now);
            long remaining = Math.max(0L, requestsPerMinute - timestamps.size());
            return new RateLimitDecision(true, remaining, 0L);
        }
    }

    public void clear() {
        buckets.clear();
    }
}
