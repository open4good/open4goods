package org.open4goods.nudgerfrontapi.config;

import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;
import com.github.benmanes.caffeine.cache.Weigher;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.BaseUnits;
import io.micrometer.core.instrument.binder.MeterBinder;
import io.micrometer.core.instrument.binder.cache.CaffeineCacheMetrics;
import org.open4goods.model.constants.CacheConstants;
import org.open4goods.nudgerfrontapi.config.properties.CacheProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.caffeine.CaffeineCache;
import org.springframework.cache.support.SimpleCacheManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;
import java.util.Arrays;

/**
 * Cache configuration backed by byte-budgeted {@link Caffeine} caches.
 *
 * <p>Caches use {@link Caffeine#maximumWeight(long)} with a {@link CacheValueWeigher}
 * rather than count-based {@code maximumSize}: a single cached entry (e.g. a
 * search result holding 100 enriched product DTOs) can be megabytes, so capping
 * by entry count gives no OOM guarantee. Each cache is therefore sized in bytes
 * via {@link CacheProperties}.</p>
 *
 * <p>Each cache refuses a value heavier than {@code 1/}{@value #MAX_ENTRY_FRACTION} of its budget
 * or that could not be measured ({@link BoundedCaffeineCache}) and exposes {@code cache.weighted.size},
 * {@code cache.max.weight}, {@code cache.oversized.rejections} and {@code cache.weigher.fallbacks} next to the
 * {@link CaffeineCacheMetrics} meters.</p>
 */
@Configuration
public class CacheConfig {

    /** A cached value may weigh at most {@code maxBytes / MAX_ENTRY_FRACTION}. */
    static final int MAX_ENTRY_FRACTION = 16;

    @Bean
    CacheManager cacheManager(@Autowired final Ticker ticker,
                              @Autowired final CacheProperties cacheProperties,
                              @Autowired final Weigher<Object, Object> cacheValueWeigher) {
        final CaffeineCache foreverCache = buildCache(CacheConstants.FOREVER_LOCAL_CACHE_NAME, ticker,
                cacheProperties.getForeverMaxBytes().toBytes(), null, cacheValueWeigher);
        final CaffeineCache hourCache = buildCache(CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME, ticker,
                cacheProperties.getOneHourMaxBytes().toBytes(), cacheProperties.getOneHourTtl(), cacheValueWeigher);
        final CaffeineCache minuteCache = buildCache(CacheConstants.ONE_MINUTE_LOCAL_CACHE_NAME, ticker,
                cacheProperties.getOneMinuteMaxBytes().toBytes(), cacheProperties.getOneMinuteTtl(), cacheValueWeigher);
        final CaffeineCache dayCache = buildCache(CacheConstants.ONE_DAY_LOCAL_CACHE_NAME, ticker,
                cacheProperties.getOneDayMaxBytes().toBytes(), cacheProperties.getOneDayTtl(), cacheValueWeigher);
        final SimpleCacheManager manager = new SimpleCacheManager();
        manager.setCaches(Arrays.asList(foreverCache, dayCache, hourCache, minuteCache));
        return manager;
    }

    /**
     * Builds a byte-budgeted cache.
     *
     * <p>Caffeine applies the weight-based eviction in its maintenance task, by default scheduled on
     * {@link java.util.concurrent.ForkJoinPool#commonPool()}. When blocking work holds every common
     * pool worker, that task is delayed and inserted entries stay in the map, unaccounted, up to the
     * write buffer size (128 &times; CPU count rounded to a power of two): with megabyte search pages
     * this retained 5.8 GiB in production (GOU-3631). {@code executor(Runnable::run)} runs the
     * maintenance on the writing thread, so the budget holds whatever the common pool does.</p>
     */
    private CaffeineCache buildCache(final String name, final Ticker ticker, final long maxBytes,
                                     final Duration ttl, final Weigher<Object, Object> weigher) {
        final BoundedCaffeineCache.GuardedWeigher guardedWeigher = new BoundedCaffeineCache.GuardedWeigher(weigher);
        final Caffeine<Object, Object> builder = Caffeine.newBuilder()
                .recordStats()
                .ticker(ticker)
                .executor(Runnable::run)
                .maximumWeight(maxBytes)
                .weigher(guardedWeigher);
        if (ttl != null) {
            builder.expireAfterWrite(ttl);
        }
        return new BoundedCaffeineCache(name, builder.build(), guardedWeigher, maxBytes / MAX_ENTRY_FRACTION);
    }

    @Bean
    Weigher<Object, Object> cacheValueWeigher() {
        return new CacheValueWeigher();
    }

    @Bean
    MeterBinder caffeineCacheMetricsBinder(@Autowired final CacheManager cacheManager) {
        return registry -> cacheManager.getCacheNames().forEach(cacheName -> {
            final Cache cache = cacheManager.getCache(cacheName);
            if (cache instanceof CaffeineCache caffeineCache) {
                CaffeineCacheMetrics.monitor(registry, caffeineCache.getNativeCache(), cacheName);
                bindWeightMetrics(registry, caffeineCache, cacheName);
            }
        });
    }

    private static void bindWeightMetrics(final MeterRegistry registry, final CaffeineCache cache, final String cacheName) {
        final com.github.benmanes.caffeine.cache.Cache<Object, Object> nativeCache = cache.getNativeCache();
        if (nativeCache.policy().eviction().isEmpty()) {
            return;
        }
        Gauge.builder("cache.weighted.size", nativeCache,
                        c -> c.policy().eviction().map(e -> e.weightedSize().orElse(0L)).orElse(0L))
                .tag("cache", cacheName)
                .baseUnit(BaseUnits.BYTES)
                .description("Bytes currently accounted by the cache weigher")
                .register(registry);
        Gauge.builder("cache.max.weight", nativeCache,
                        c -> c.policy().eviction().map(e -> e.getMaximum()).orElse(0L))
                .tag("cache", cacheName)
                .baseUnit(BaseUnits.BYTES)
                .description("Byte budget of the cache")
                .register(registry);
        if (cache instanceof BoundedCaffeineCache bounded) {
            FunctionCounter.builder("cache.oversized.rejections", bounded, BoundedCaffeineCache::oversizedRejections)
                    .tag("cache", cacheName)
                    .description("Values not cached because they exceed a fraction of the cache budget")
                    .register(registry);
            FunctionCounter.builder("cache.weigher.fallbacks", bounded, BoundedCaffeineCache::weigherFallbacks)
                    .tag("cache", cacheName)
                    .description("Values not cached because the weigher could not measure them")
                    .register(registry);
        }
    }

    @Bean
    Ticker ticker() {
        return Ticker.systemTicker();
    }
}
