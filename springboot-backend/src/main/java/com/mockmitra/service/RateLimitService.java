package com.mockmitra.service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;

@Service
public class RateLimitService {

    public record RateLimitDecision(boolean allowed, long remaining, long retryAfterSeconds) {}

    private static final long WINDOW_MILLIS = 60_000L;
    private static final long DEFAULT_MAX_BUCKETS = 10_000L;
    private static final Duration BUCKET_TTL = Duration.ofMinutes(5);

    private final boolean enabled;
    private final int requestsPerMinute;
    private final Clock clock;
    private final Cache<String, Deque<Long>> buckets;

    @Autowired
    public RateLimitService(
            @Value("${app.rate-limit.enabled:true}") boolean enabled,
            @Value("${app.rate-limit.requests-per-minute:60}") int requestsPerMinute,
            @Value("${app.rate-limit.max-buckets:10000}") long maxBuckets
    ) {
        this(enabled, requestsPerMinute, Clock.systemUTC(), maxBuckets);
    }

    public RateLimitService(boolean enabled, int requestsPerMinute, Clock clock) {
        this(enabled, requestsPerMinute, clock, DEFAULT_MAX_BUCKETS);
    }

    public RateLimitService(boolean enabled, int requestsPerMinute, Clock clock, long maxBuckets) {
        this.enabled = enabled;
        this.requestsPerMinute = Math.max(1, requestsPerMinute);
        this.clock = clock;
        this.buckets = Caffeine.newBuilder()
                .maximumSize(Math.max(1L, maxBuckets))
                .expireAfterAccess(BUCKET_TTL)
                .ticker(() -> this.clock.millis() * 1_000_000L)
                .build();
    }

    public RateLimitDecision checkAndConsume(String key) {
        return checkAndConsume(key, requestsPerMinute);
    }

    public RateLimitDecision checkAndConsume(String key, int limitPerMinute) {
        int effectiveLimit = Math.max(1, limitPerMinute);
        if (!enabled) {
            return new RateLimitDecision(true, effectiveLimit, 0L);
        }

        String normalizedKey = (key == null || key.isBlank()) ? "anonymous" : key;
        long now = clock.millis();
        long cutoff = now - WINDOW_MILLIS;

        Deque<Long> timestamps = buckets.get(normalizedKey, k -> new ArrayDeque<>());
        synchronized (timestamps) {
            while (!timestamps.isEmpty() && timestamps.peekFirst() <= cutoff) {
                timestamps.pollFirst();
            }

            if (timestamps.size() >= effectiveLimit) {
                long oldest = timestamps.peekFirst();
                long waitMillis = Math.max(1_000L, (oldest + WINDOW_MILLIS) - now);
                long retryAfterSeconds = (waitMillis + 999L) / 1000L;
                return new RateLimitDecision(false, 0L, retryAfterSeconds);
            }

            timestamps.addLast(now);
            long remaining = Math.max(0L, effectiveLimit - timestamps.size());
            return new RateLimitDecision(true, remaining, 0L);
        }
    }

    public long estimatedBucketCount() {
        buckets.cleanUp();
        return buckets.estimatedSize();
    }

    public void clear() {
        buckets.invalidateAll();
    }
}
