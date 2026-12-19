package org.open4goods.api.services.metriks;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * One-value cache of the live Metriks response (GOU-4573), with a single computation at a time: concurrent callers
 * wait for the computation in progress and share its result, so the networks (TimeOne allows 3 calls per 15 minutes)
 * and Plausible are read once per validity period, however many callers ask.
 * <p>
 * A value is kept for {@code ttl}, or only for the shorter {@code errorTtl} when it holds a source in error, so that
 * a failure is retried soon without hammering a limited API. A loader that throws caches nothing and lets the
 * exception through to every waiting caller in turn.
 *
 * @param <T> cached value
 */
public class MetriksLiveCache<T> {

    private final Clock clock;
    private final Duration ttl;
    private final Duration errorTtl;
    private final Predicate<T> hasError;
    private final ReentrantLock lock = new ReentrantLock();
    private volatile Entry<T> entry;

    /**
     * @param clock    time source
     * @param ttl      validity of a complete value
     * @param errorTtl validity of a value that holds an error
     * @param hasError tells whether a value holds a source in error
     */
    public MetriksLiveCache(Clock clock, Duration ttl, Duration errorTtl, Predicate<T> hasError) {
        this.clock = clock;
        this.ttl = ttl;
        this.errorTtl = errorTtl;
        this.hasError = hasError;
    }

    /**
     * @param loader computes the value, called at most once at a time and only when the cached one has expired
     * @return the cached value, or the freshly computed one
     */
    public T get(Supplier<T> loader) {
        Entry<T> current = entry;
        if (current != null && current.validAt(clock.instant())) {
            return current.value();
        }
        lock.lock();
        try {
            current = entry;
            if (current != null && current.validAt(clock.instant())) {
                return current.value();
            }
            T value = loader.get();
            entry = new Entry<>(value, clock.instant().plus(hasError.test(value) ? errorTtl : ttl));
            return value;
        } finally {
            lock.unlock();
        }
    }

    private record Entry<T>(T value, Instant expiresAt) {
        boolean validAt(Instant now) {
            return now.isBefore(expiresAt);
        }
    }
}
