package org.open4goods.nudgerfrontapi.service.question;

import java.util.concurrent.atomic.AtomicInteger;

import org.open4goods.nudgerfrontapi.config.properties.RateLimitProperties;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;

/**
 * Fixed-window, per-minute request limiter driven by {@link RateLimitProperties} ({@code front.rate-limit.*}).
 * Counters live in memory, per instance, and are purged after {@link RateLimitProperties#getCounterTtl()}.
 * Applied to the visitor questions endpoints (ADR 0023); the daily per-IP quota of submissions is a separate,
 * persistent rule of {@link QuestionService}.
 */
@Service
public class RateLimitService {

    private static final long WINDOW_MILLIS = 60_000L;

    private final RateLimitProperties properties;
    private final Cache<String, AtomicInteger> counters;

    /**
     * @param properties limits and counter TTL
     */
    public RateLimitService(RateLimitProperties properties) {
        this.properties = properties;
        this.counters = Caffeine.newBuilder().expireAfterWrite(properties.getCounterTtl()).maximumSize(100_000).build();
    }

    /**
     * Counts one request for a client and tells whether it is within the anonymous limit of the current minute.
     *
     * @param scope  endpoint family, part of the counter key
     * @param client client key (IP)
     * @param now    current time, epoch milliseconds
     * @return {@code true} when the request is allowed, {@code false} when the limit is exceeded
     */
    public boolean tryAcquire(String scope, String client, long now) {
        String key = scope + '|' + client + '|' + (now / WINDOW_MILLIS);
        return counters.get(key, k -> new AtomicInteger()).incrementAndGet() <= properties.getAnonymous();
    }
}
