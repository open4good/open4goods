package org.open4goods.api.services.metriks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.Test;

/**
 * Tests {@link MetriksLiveCache}: one computation per validity period, one at a time, shorter validity on error.
 */
class MetriksLiveCacheTest {

    private static final Duration TTL = Duration.ofHours(1);
    private static final Duration ERROR_TTL = Duration.ofMinutes(10);

    /** A clock the test moves. */
    private static final class MovableClock extends Clock {
        private Instant now = Instant.parse("2026-12-19T10:00:00Z");

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public java.time.ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }

    private final MovableClock clock = new MovableClock();
    private final AtomicInteger loads = new AtomicInteger();
    /** A value is "in error" when negative. */
    private final MetriksLiveCache<Integer> cache = new MetriksLiveCache<>(clock, TTL, ERROR_TTL, value -> value < 0);

    @Test
    void twoCallsWithinTheTtl_loadOnce() {
        assertThat(cache.get(() -> loads.incrementAndGet())).isEqualTo(1);
        clock.advance(Duration.ofMinutes(59));
        assertThat(cache.get(() -> loads.incrementAndGet())).isEqualTo(1);

        clock.advance(Duration.ofMinutes(2));
        assertThat(cache.get(() -> loads.incrementAndGet())).isEqualTo(2);
    }

    @Test
    void aValueInError_expiresAfterTheErrorTtl() {
        assertThat(cache.get(() -> -loads.incrementAndGet())).isEqualTo(-1);
        clock.advance(Duration.ofMinutes(9));
        assertThat(cache.get(() -> -loads.incrementAndGet())).isEqualTo(-1);

        clock.advance(Duration.ofMinutes(2));
        assertThat(cache.get(() -> loads.incrementAndGet())).isEqualTo(2);
        clock.advance(Duration.ofMinutes(30));
        assertThat(cache.get(() -> loads.incrementAndGet())).isEqualTo(2);
    }

    @Test
    void concurrentCalls_shareASingleComputation() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Future<Integer>> results = new ArrayList<>();
            results.add(pool.submit(() -> cache.get(() -> {
                started.countDown();
                await(release);
                return loads.incrementAndGet();
            })));
            assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();
            for (int i = 0; i < 7; i++) {
                results.add(pool.submit(() -> cache.get(() -> loads.incrementAndGet())));
            }
            Thread.sleep(200);
            release.countDown();
            for (Future<Integer> result : results) {
                assertThat(result.get(5, TimeUnit.SECONDS)).isEqualTo(1);
            }
            assertThat(loads).hasValue(1);
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void aFailingLoader_cachesNothing() {
        assertThatThrownBy(() -> cache.get(() -> {
            throw new IllegalStateException("boom");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(cache.get(() -> loads.incrementAndGet())).isEqualTo(1);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
