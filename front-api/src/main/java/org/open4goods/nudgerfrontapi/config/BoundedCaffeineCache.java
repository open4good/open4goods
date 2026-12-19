package org.open4goods.nudgerfrontapi.config;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Weigher;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.caffeine.CaffeineCache;

import java.util.concurrent.atomic.LongAdder;

/**
 * {@link CaffeineCache} that refuses values heavier than a fraction of the cache byte budget.
 *
 * <p>A single oversized value (e.g. a deep search page) would otherwise evict a large part of the
 * cache on its own, or exceed the budget alone. Such values are served to the caller but not
 * cached; each refusal increments {@link #oversizedRejections()}, exposed as the
 * {@code cache.oversized.rejections} counter by {@link CacheConfig}.</p>
 *
 * <p>A value that could not be measured ({@link CacheValueWeigher#UNMEASURABLE}) is refused the same way, whatever
 * the budget, and counted apart by {@link #weigherFallbacks()} ({@code cache.weigher.fallbacks}): caching it would
 * turn the byte budget into a number of entries (GOU-4626).</p>
 *
 * <p>The value is weighed once: the weight computed for the guard is handed over to Caffeine
 * through {@link GuardedWeigher}, because walking a large object graph with JOL is costly.
 * {@link #get(Object, java.util.concurrent.Callable)} (only used by {@code @Cacheable(sync = true)},
 * absent from front-api) is not guarded: Caffeine weighs the value itself and drops one heavier than the whole
 * budget, hence an unmeasurable one as long as the budget is under 2 GB.</p>
 */
public final class BoundedCaffeineCache extends CaffeineCache {

    private static final Logger LOGGER = LoggerFactory.getLogger(BoundedCaffeineCache.class);

    private final GuardedWeigher weigher;
    private final long maxEntryWeight;
    private final LongAdder oversizedRejections = new LongAdder();

    /**
     * @param name           cache name
     * @param cache          native cache, built with {@code weigher} as its weigher
     * @param weigher        weigher shared with the native cache
     * @param maxEntryWeight heaviest value, in bytes, accepted in the cache
     */
    public BoundedCaffeineCache(final String name, final Cache<Object, Object> cache,
                                final GuardedWeigher weigher, final long maxEntryWeight) {
        super(name, cache);
        this.weigher = weigher;
        this.maxEntryWeight = maxEntryWeight;
    }

    @Override
    public void put(final Object key, final @Nullable Object value) {
        if (admit(key, value)) {
            try {
                super.put(key, value);
            } finally {
                weigher.forget();
            }
        }
    }

    @Override
    public @Nullable ValueWrapper putIfAbsent(final Object key, final @Nullable Object value) {
        if (!admit(key, value)) {
            return null;
        }
        try {
            return super.putIfAbsent(key, value);
        } finally {
            weigher.forget();
        }
    }

    /** @return number of values refused because they exceeded {@link #maxEntryWeight()} */
    public long oversizedRejections() {
        return oversizedRejections.sum();
    }

    /** @return number of values that could not be measured, hence not cached */
    public long weigherFallbacks() {
        return weigher.fallbacks.sum();
    }

    /** @return heaviest value, in bytes, accepted in the cache */
    public long maxEntryWeight() {
        return maxEntryWeight;
    }

    private boolean admit(final Object key, final @Nullable Object value) {
        final int weight = weigher.weighAndRemember(key, toStoreValue(value));
        final boolean measured = weight != CacheValueWeigher.UNMEASURABLE;
        if (measured && weight <= maxEntryWeight) {
            return true;
        }
        weigher.forget();
        if (measured) {
            oversizedRejections.increment();
        }
        // Drop any previous value so the cache never serves an older answer than the caller got.
        evict(key);
        LOGGER.debug("Cache {} refused a {} bytes value (max {} bytes) for key {}", getName(), weight,
                maxEntryWeight, key);
        return false;
    }

    /**
     * Weigher that returns the weight already computed by the guard for the value being inserted by
     * the current thread, instead of walking its object graph a second time. Caffeine weighs on the
     * inserting thread, inside {@code put} and {@code computeIfAbsent}.
     */
    public static final class GuardedWeigher implements Weigher<Object, Object> {

        private final Weigher<Object, Object> delegate;
        private final ThreadLocal<Weighed> lastWeighed = new ThreadLocal<>();
        private final LongAdder fallbacks = new LongAdder();

        public GuardedWeigher(final Weigher<Object, Object> delegate) {
            this.delegate = delegate;
        }

        @Override
        public int weigh(final Object key, final Object value) {
            final Weighed last = lastWeighed.get();
            if (last != null && last.value() == value) {
                return last.weight();
            }
            return measure(key, value);
        }

        int weighAndRemember(final Object key, final Object value) {
            final int weight = measure(key, value);
            lastWeighed.set(new Weighed(value, weight));
            return weight;
        }

        private int measure(final Object key, final Object value) {
            final int weight = delegate.weigh(key, value);
            if (weight == CacheValueWeigher.UNMEASURABLE) {
                fallbacks.increment();
            }
            return weight;
        }

        void forget() {
            lastWeighed.remove();
        }

        private record Weighed(Object value, int weight) {
        }
    }
}
