package org.open4goods.nudgerfrontapi.config;

import com.github.benmanes.caffeine.cache.Policy;
import com.github.benmanes.caffeine.cache.Ticker;
import com.github.benmanes.caffeine.cache.Weigher;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.constants.CacheConstants;
import org.open4goods.nudgerfrontapi.config.properties.CacheProperties;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.util.unit.DataSize;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ForkJoinPool;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproduces the production leak of GOU-3631: Caffeine applies weight-based eviction during its
 * maintenance task, scheduled by default on {@link ForkJoinPool#commonPool()}. When blocking tasks
 * hold every common pool worker, the maintenance never runs and inserted entries stay in the map,
 * unaccounted, beyond the byte budget.
 */
class CacheConfigTest {

    private static final int ENTRY_BYTES = 64 * 1024;
    private static final int WRITER_THREADS = 4;
    /** Below the smallest Caffeine write buffer (128 entries), so no writer drains it inline. */
    private static final int ENTRIES_PER_THREAD = 30;

    /** Weigher that fails on a {@code byte[]} only. */
    private static final Weigher<Object, Object> UNMEASURABLE_PAGES =
            (key, value) -> value instanceof byte[] ? CacheValueWeigher.UNMEASURABLE : 100;

    private final CountDownLatch releaseCommonPool = new CountDownLatch(1);

    @AfterEach
    void releaseCommonPool() {
        releaseCommonPool.countDown();
    }

    @Test
    void weightBudgetHoldsWhileCommonPoolIsSaturated() throws Exception {
        final CacheValueWeigher weigher = new CacheValueWeigher();
        final CacheManager cacheManager = cacheManager(DataSize.ofMegabytes(4), weigher);
        final CaffeineCache cache = (CaffeineCache) cacheManager.getCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);
        final long maxBytes = DataSize.ofMegabytes(4).toBytes();

        saturateCommonPool();

        final List<Thread> writers = new ArrayList<>();
        for (int t = 0; t < WRITER_THREADS; t++) {
            final int thread = t;
            writers.add(Thread.ofPlatform().start(() -> {
                for (int i = 0; i < ENTRIES_PER_THREAD; i++) {
                    cache.put("search-" + thread + "-" + i, new byte[ENTRY_BYTES]);
                }
            }));
        }
        for (final Thread writer : writers) {
            writer.join();
        }
        // One last write once the concurrent writers are done, as the next request would do.
        cache.put("search-last", new byte[ENTRY_BYTES]);

        final long retainedBytes = cache.getNativeCache().asMap().entrySet().stream()
                .mapToLong(entry -> weigher.weigh(entry.getKey(), entry.getValue()))
                .sum();
        final Policy.Eviction<Object, Object> eviction = cache.getNativeCache().policy().eviction().orElseThrow();

        assertThat((WRITER_THREADS * ENTRIES_PER_THREAD + 1L) * ENTRY_BYTES).isGreaterThan(maxBytes);
        assertThat(eviction.weightedSize().orElseThrow()).isLessThanOrEqualTo(maxBytes);
        assertThat(retainedBytes).isLessThanOrEqualTo(maxBytes);
    }

    @Test
    void oversizedValueIsServedButNotCached() throws Exception {
        final CacheManager cacheManager = cacheManager(DataSize.ofMegabytes(1), new CacheValueWeigher());
        final BoundedCaffeineCache cache =
                (BoundedCaffeineCache) cacheManager.getCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);

        assertThat(cache.maxEntryWeight()).isEqualTo(DataSize.ofMegabytes(1).toBytes() / CacheConfig.MAX_ENTRY_FRACTION);

        cache.put("page", new byte[1024]);
        assertThat(cache.get("page")).isNotNull();

        cache.put("page", new byte[(int) cache.maxEntryWeight()]);
        assertThat(cache.putIfAbsent("deep-page", new byte[(int) cache.maxEntryWeight()])).isNull();

        assertThat(cache.get("page")).isNull();
        assertThat(cache.get("deep-page")).isNull();
        assertThat(cache.oversizedRejections()).isEqualTo(2);
    }

    /** GOU-4626: refused whatever the budget, here one whose 16th exceeds the heaviest weight Caffeine accepts. */
    @Test
    void unmeasurableValueIsServedButNeverCached() throws Exception {
        final CacheManager cacheManager = cacheManager(DataSize.ofGigabytes(64), UNMEASURABLE_PAGES);
        final BoundedCaffeineCache cache =
                (BoundedCaffeineCache) cacheManager.getCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);
        assertThat(cache.maxEntryWeight()).isGreaterThan(Integer.MAX_VALUE);

        cache.put("page", "measurable");
        assertThat(cache.get("page")).isNotNull();

        cache.put("page", new byte[1]);
        assertThat(cache.putIfAbsent("other-page", new byte[1])).isNull();

        assertThat(cache.getNativeCache().asMap()).isEmpty();
        assertThat(cache.weigherFallbacks()).isEqualTo(2);
        assertThat(cache.oversizedRejections()).isZero();
    }

    /** Path of {@code @Cacheable(sync = true)}: Caffeine calls the weigher itself, without the guard. */
    @Test
    void unmeasurableValueWeighedByCaffeineIsServedButNeverCached() throws Exception {
        final CacheManager cacheManager = cacheManager(new CacheProperties().getOneHourMaxBytes(), UNMEASURABLE_PAGES);
        final BoundedCaffeineCache cache =
                (BoundedCaffeineCache) cacheManager.getCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);
        final byte[] page = new byte[1];

        assertThat(cache.get("page", () -> page)).isSameAs(page);

        assertThat(cache.getNativeCache().asMap()).isEmpty();
        assertThat(cache.weigherFallbacks()).isEqualTo(1);
    }

    @Test
    void valueIsWeighedOncePerInsertion() throws Exception {
        final AtomicInteger weighings = new AtomicInteger();
        final CacheManager cacheManager = cacheManager(DataSize.ofMegabytes(1), (key, value) -> {
            weighings.incrementAndGet();
            return 100;
        });
        final Cache cache = cacheManager.getCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);

        cache.put("a", "value");
        cache.putIfAbsent("b", "value");

        assertThat(weighings).hasValue(2);
    }

    @Test
    void weightMetricsAreExposedPerCache() throws Exception {
        final CacheManager cacheManager = cacheManager(DataSize.ofMegabytes(1), new CacheValueWeigher());
        final MeterRegistry registry = new SimpleMeterRegistry();
        new CacheConfig().caffeineCacheMetricsBinder(cacheManager).bindTo(registry);
        final Cache cache = cacheManager.getCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME);

        cache.put("page", new byte[1024]);
        cache.put("deep-page", new byte[128 * 1024]);

        final String name = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME;
        assertThat(registry.get("cache.weighted.size").tag("cache", name).gauge().value()).isBetween(1024.0, 2048.0);
        assertThat(registry.get("cache.max.weight").tag("cache", name).gauge().value())
                .isEqualTo((double) DataSize.ofMegabytes(1).toBytes());
        assertThat(registry.get("cache.oversized.rejections").tag("cache", name).functionCounter().count()).isEqualTo(1.0);
        assertThat(registry.get("cache.weigher.fallbacks").tag("cache", name).functionCounter().count()).isZero();
    }

    private static CacheManager cacheManager(final DataSize oneHourMaxBytes, final Weigher<Object, Object> weigher)
            throws Exception {
        final CacheProperties properties = new CacheProperties();
        properties.setOneHourMaxBytes(oneHourMaxBytes);
        final CacheManager cacheManager = new CacheConfig().cacheManager(Ticker.systemTicker(), properties, weigher);
        ((InitializingBean) cacheManager).afterPropertiesSet();
        return cacheManager;
    }

    private void saturateCommonPool() throws InterruptedException {
        final int workers = ForkJoinPool.getCommonPoolParallelism();
        final CountDownLatch blocked = new CountDownLatch(workers);
        for (int i = 0; i < workers; i++) {
            ForkJoinPool.commonPool().execute(() -> {
                blocked.countDown();
                try {
                    releaseCommonPool.await();
                } catch (final InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            });
        }
        assertThat(blocked.await(10, TimeUnit.SECONDS)).isTrue();
    }
}
