package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.SortedSet;
import java.util.TreeSet;
import java.util.function.Function;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregations;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Ticker;

import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.StatsAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Brand score per vertical (GOU-3433, lot 1, card C): the mean ImpactScore of the rated products of a brand in a
 * vertical, its rank among the brands of the vertical and the mean of the vertical.
 *
 * <p>Definitions (document {@code cadrage-lot1} of GOU-3433):</p>
 * <ul>
 * <li>a rated product is a product of the vertical's category page ({@link SearchService#verticalProductsQuery})
 * holding {@code scores.ECOSCORE.value}, the absolute ImpactScore on the scale already displayed (0 to 20), of the
 * vertical's current methodology ({@link ProductRepository#currentImpactScoreQuery(int, String, Collection)}, the rule
 * of the sitemap; in version 3, a score of version 2 counts too until the batch): a product the page shows as not rated
 * ({@code OUTDATED_METHOD}) is left out of the count, the mean and the rank (GOU-3556);</li>
 * <li>the raw {@code BRAND} values go through {@link BrandService#resolve(String)}: values resolving to the same brand
 * (case variants, synonyms of the referential) are merged, their mean weighted by their number of products; the
 * merged raw values are kept, so that a link to the category page can filter on all of them (GOU-3501);</li>
 * <li>a brand gets a score only from {@value #MIN_RATED_PRODUCTS} rated products; below, only its number of products
 * is given;</li>
 * <li>the brands holding a score are ranked by decreasing mean rounded to two decimals; equal means share the same
 * rank and the next rank is skipped (1, 2, 2, 4);</li>
 * <li>the mean of the vertical is the mean of all its rated products, brands below the threshold included.</li>
 * </ul>
 *
 * <p>No brand criterion, xmeta, agency rating or {@code BRAND_*_SCORING} enters this score, and nothing is written to
 * the products or the ImpactScore. One Elasticsearch aggregation per vertical, kept in memory for
 * {@code front.brands.score-cache-ttl}; a failed aggregation is not cached and its exception reaches the caller.
 * {@link #refreshEnabledVerticals()} fills the cache off the request threads
 * every {@code front.brands.score-refresh-interval} and keeps the last good scores when an aggregation fails;
 * {@link #cachedScores(String)} reads the cache only and never computes (GOU-4661).</p>
 */
@Service
public class BrandScoreService {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandScoreService.class);

    /** Minimum number of rated products of a brand in a vertical to hold a score (decision 3 of GOU-3433). */
    public static final int MIN_RATED_PRODUCTS = 5;

    /**
     * Size of the terms aggregation on the brand: above the number of brands of a vertical (367 brands across every
     * rated product on 03/12/2026), so every brand gets its bucket.
     */
    static final int MAX_BRAND_BUCKETS = 1000;

    static final String BRAND_FIELD = "attributes.referentielAttributes.BRAND";
    static final String SCORE_FIELD = "scores.ECOSCORE.value";

    private static final String VERTICAL_AGG = "vertical";
    private static final String BRANDS_AGG = "brands";
    private static final String SCORE_AGG = "score";

    private final SearchService searchService;
    private final ProductRepository repository;
    private final BrandService brandService;
    private final VerticalsConfigService verticalsConfigService;
    private final Cache<CacheKey, VerticalBrandScores> cache;

    public BrandScoreService(SearchService searchService, ProductRepository repository, BrandService brandService,
            VerticalsConfigService verticalsConfigService, BrandsProperties properties, Ticker ticker) {
        this.searchService = searchService;
        this.repository = repository;
        this.brandService = brandService;
        this.verticalsConfigService = verticalsConfigService;
        this.cache = Caffeine.newBuilder()
                .ticker(ticker)
                .expireAfterWrite(properties.getScoreCacheTtl())
                .build();
    }

    /**
     * Brand scores of a vertical, from the cache or from a new aggregation when the cached one is older than the TTL.
     *
     * @param verticalId vertical identifier
     * @return the scores, empty when the vertical is unknown; a vertical without rated product gives no brand and a
     *         {@code null} mean
     */
    public Optional<VerticalBrandScores> scores(String verticalId) {
        CacheKey key = cacheKey(verticalId);
        return key == null ? Optional.empty() : Optional.of(cache.get(key, this::compute));
    }

    /**
     * Brand scores of a vertical already in the cache, for the product page (GOU-4661): reads the cache only and
     * never computes, so that no product page waits for or retries an Elasticsearch aggregation.
     *
     * @param verticalId vertical identifier
     * @return the cached scores, empty when the vertical is unknown or its scores are not (or no longer) cached
     */
    public Optional<VerticalBrandScores> cachedScores(String verticalId) {
        CacheKey key = cacheKey(verticalId);
        return key == null ? Optional.empty() : Optional.ofNullable(cache.getIfPresent(key));
    }

    /**
     * Recomputes the brand scores of every enabled vertical, on the scheduler thread: a first time shortly after
     * startup, then every {@code front.brands.score-refresh-interval}, below the cache TTL so that the cache never runs
     * cold. Never throws: a failing vertical is logged and keeps its previous scores until they expire.
     */
    @Scheduled(initialDelayString = "PT30S", fixedDelayString = "${front.brands.score-refresh-interval:PT2H}")
    public void refreshEnabledVerticals() {
        for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault(true)) {
            CacheKey key = cacheKey(vertical.getId());
            if (key == null) {
                continue;
            }
            try {
                cache.put(key, compute(key));
            } catch (RuntimeException e) {
                LOGGER.warn("Brand scores of vertical {} not refreshed, previous scores kept", vertical.getId(), e);
            }
        }
    }

    /**
     * @param verticalId vertical identifier
     * @return the cache key of the vertical's current methodology, {@code null} when the vertical is unknown; also the
     *         methodology part of the key of {@link BrandTopProductsService}
     */
    CacheKey cacheKey(String verticalId) {
        VerticalConfig vertical = StringUtils.isBlank(verticalId) ? null : verticalsConfigService.getConfigById(verticalId);
        if (vertical == null) {
            return null;
        }
        ImpactScoreConfig impactScoreConfig = vertical.getImpactScoreConfig();
        int methodologyVersion = impactScoreConfig == null ? ImpactScoreConfig.METHODOLOGY_V1
                : impactScoreConfig.effectiveMethodologyVersion();
        String methodologyRevision = impactScoreConfig == null ? null : impactScoreConfig.getMethodologyRevision();
        Set<Market> cohortMarkets = impactScoreConfig == null ? Set.of(Market.FR)
                : Set.copyOf(impactScoreConfig.getCohortMarkets());
        return new CacheKey(vertical.getId(), methodologyVersion, methodologyRevision, cohortMarkets);
    }

    /**
     * Score of one brand in a vertical.
     *
     * @param verticalId vertical identifier
     * @param brandName  raw or canonical brand name, resolved through {@link BrandService#resolve(String)}
     * @return the brand's entry, empty when the vertical is unknown or the brand has no rated product in it
     */
    public Optional<BrandScore> brandScore(String verticalId, String brandName) {
        String canonical = canonicalName(brandName);
        if (canonical == null) {
            return Optional.empty();
        }
        return scores(verticalId).flatMap(scores -> scores.brand(canonical));
    }

    /**
     * Runs the aggregation of a vertical and ranks its brands.
     *
     * @param key known vertical and its methodology
     * @return the vertical's brand scores
     */
    private VerticalBrandScores compute(CacheKey key) {
        String verticalId = key.verticalId();
        Query rated = ratedProductsQuery(key);
        NativeQueryBuilder query = new NativeQueryBuilder()
                .withQuery(rated)
                .withAggregation(VERTICAL_AGG, Aggregation.of(a -> a.stats(s -> s.field(SCORE_FIELD))))
                .withAggregation(BRANDS_AGG, Aggregation.of(a -> a
                        .terms(t -> t.field(BRAND_FIELD).size(MAX_BRAND_BUCKETS))
                        .aggregations(SCORE_AGG, Aggregation.of(s -> s.stats(st -> st.field(SCORE_FIELD))))))
                .withPageable(PageRequest.of(0, 1))
                .withSourceFilter(ProductRepository.noSourceFilter());

        SearchHits<Product> hits = repository.searchVertical(query.build(), verticalId);
        if (hits == null || !(hits.getAggregations() instanceof ElasticsearchAggregations aggregations)) {
            return rank(verticalId, 0, 0, List.of(), this::canonicalName);
        }
        StatsAggregate verticalStats = aggregations.get(VERTICAL_AGG).aggregation().getAggregate().stats();
        StringTermsAggregate terms = aggregations.get(BRANDS_AGG).aggregation().getAggregate().sterms();
        if (terms.sumOtherDocCount() != null && terms.sumOtherDocCount() > 0) {
            // Never expected: the size is above the number of brands. Logged so that a truncation is seen.
            LOGGER.warn("Brand score of vertical {}: {} rated products left out of the {} brand buckets", verticalId,
                    terms.sumOtherDocCount(), MAX_BRAND_BUCKETS);
        }
        List<BrandBucket> buckets = new ArrayList<>();
        for (StringTermsBucket bucket : terms.buckets().array()) {
            StatsAggregate stats = bucket.aggregations().get(SCORE_AGG).stats();
            buckets.add(new BrandBucket(bucket.key().stringValue(), stats.count(), stats.sum()));
        }
        VerticalBrandScores scores = rank(verticalId, verticalStats.count(), verticalStats.sum(), buckets,
                this::canonicalName);
        LOGGER.info("Brand scores of vertical {}: {} rated products, {} brands, {} ranked", verticalId,
                scores.ratedProductCount(), scores.brands().size(), scores.rankedBrandCount());
        return scores;
    }

    /**
     * Rated products of a vertical: the products of its category page ({@link SearchService#verticalProductsQuery})
     * holding an ImpactScore of its current methodology. The cohort of the brand score, and of the best rated products
     * of a brand page ({@link BrandTopProductsService}).
     *
     * @param key known vertical and its methodology
     * @return the query of the vertical's rated products
     */
    Query ratedProductsQuery(CacheKey key) {
        Query cohort = searchService.verticalProductsQuery(key.verticalId());
        Query currentScore = ProductRepository.currentImpactScoreQuery(key.methodologyVersion(),
                key.methodologyRevision(), key.cohortMarkets());
        return Query.of(q -> q.bool(b -> b.filter(cohort).filter(currentScore)));
    }

    /**
     * Canonical name of a raw brand value.
     *
     * @param rawBrand raw {@code BRAND} value
     * @return the name of the brand resolved by {@link BrandService#resolve(String)}, {@code null} when blank
     */
    private String canonicalName(String rawBrand) {
        Brand brand = brandService.resolve(rawBrand);
        return brand == null || StringUtils.isBlank(brand.getBrandName()) ? null : brand.getBrandName();
    }

    /**
     * Merges the brand buckets resolving to the same brand, applies the threshold and ranks the brands.
     *
     * @param verticalId     vertical identifier
     * @param ratedCount     number of rated products of the vertical
     * @param ratedSum       sum of their ImpactScores
     * @param buckets        one bucket per raw {@code BRAND} value
     * @param canonicalNames raw value to canonical brand name, {@code null} for a value to ignore
     * @return the ranked brand scores: ranked brands by rank then name, then the brands below the threshold by
     *         decreasing number of products then name
     */
    static VerticalBrandScores rank(String verticalId, long ratedCount, double ratedSum, List<BrandBucket> buckets,
            Function<String, String> canonicalNames) {
        Map<String, BrandBucket> merged = new LinkedHashMap<>();
        Map<String, SortedSet<String>> rawValues = new LinkedHashMap<>();
        for (BrandBucket bucket : buckets) {
            String name = canonicalNames.apply(bucket.key());
            if (name == null || bucket.count() <= 0) {
                continue;
            }
            merged.merge(name, new BrandBucket(name, bucket.count(), bucket.sum()),
                    (a, b) -> new BrandBucket(name, a.count() + b.count(), a.sum() + b.sum()));
            rawValues.computeIfAbsent(name, ignored -> new TreeSet<>()).add(bucket.key());
        }

        List<BrandBucket> ranked = merged.values().stream()
                .filter(b -> b.count() >= MIN_RATED_PRODUCTS)
                .sorted(Comparator.comparingDouble((BrandBucket b) -> round2(b.sum() / b.count())).reversed()
                        .thenComparing(BrandBucket::key))
                .toList();
        List<BrandScore> brands = new ArrayList<>(merged.size());
        int rank = 0;
        Double previous = null;
        for (int i = 0; i < ranked.size(); i++) {
            BrandBucket bucket = ranked.get(i);
            double average = round2(bucket.sum() / bucket.count());
            if (previous == null || average != previous) {
                rank = i + 1;
                previous = average;
            }
            brands.add(new BrandScore(bucket.key(), bucket.count(), average, rank,
                    List.copyOf(rawValues.get(bucket.key()))));
        }
        merged.values().stream()
                .filter(b -> b.count() < MIN_RATED_PRODUCTS)
                .sorted(Comparator.comparingLong(BrandBucket::count).reversed().thenComparing(BrandBucket::key))
                .forEach(b -> brands.add(new BrandScore(b.key(), b.count(), null, null,
                        List.copyOf(rawValues.get(b.key())))));

        Double verticalAverage = ratedCount > 0 ? round2(ratedSum / ratedCount) : null;
        return new VerticalBrandScores(verticalId, ratedCount, verticalAverage, ranked.size(), List.copyOf(brands));
    }

    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    /**
     * Cache key: the methodology version and revision are part of it, so that a change of the vertical's methodology
     * never serves the scores of the other one.
     *
     * @param verticalId          vertical identifier
     * @param methodologyVersion  effective ImpactScore methodology version
     * @param methodologyRevision matrix fingerprint, {@code null} without configuration
     * @param cohortMarkets       markets whose offers put a product in the score cohort
     */
    record CacheKey(String verticalId, int methodologyVersion, String methodologyRevision,
            Set<Market> cohortMarkets) {
    }

    /**
     * Rated products of one raw {@code BRAND} value (or of one merged brand).
     *
     * @param key   raw value, or canonical name once merged
     * @param count number of rated products
     * @param sum   sum of their ImpactScores
     */
    record BrandBucket(String key, long count, double sum) {
    }

    /**
     * Brand scores of a vertical.
     *
     * @param verticalId        vertical identifier
     * @param ratedProductCount number of rated products of the vertical
     * @param verticalAverage   mean ImpactScore of the vertical's rated products, rounded to two decimals; {@code null}
     *                          without rated product
     * @param rankedBrandCount  number of brands holding a score (the "17" of "3rd out of 17")
     * @param brands            every brand with at least one rated product: ranked brands first by rank, then the brands
     *                          below the threshold
     */
    public record VerticalBrandScores(String verticalId, long ratedProductCount, Double verticalAverage,
            int rankedBrandCount, List<BrandScore> brands) {

        /**
         * Entry of a brand.
         *
         * @param canonicalName canonical brand name, as given by {@link BrandService#resolve(String)}
         * @return the brand's entry, empty when it has no rated product in the vertical
         */
        public Optional<BrandScore> brand(String canonicalName) {
            return brands.stream().filter(b -> b.brandName().equals(canonicalName)).findFirst();
        }
    }

    /**
     * Score of a brand in a vertical.
     *
     * @param brandName    canonical brand name
     * @param productCount number of rated products of the brand in the vertical
     * @param average      mean ImpactScore of these products, rounded to two decimals; {@code null} below
     *                     {@value BrandScoreService#MIN_RATED_PRODUCTS} products
     * @param rank         rank among the brands holding a score (1 is the best), shared by equal means; {@code null}
     *                     below the threshold
     * @param brandValues  raw {@code BRAND} values of the vertical merged into this brand, in natural order: the
     *                     values a filter on {@value BrandScoreService#BRAND_FIELD} needs to find its products
     */
    public record BrandScore(String brandName, long productCount, Double average, Integer rank,
            List<String> brandValues) {
    }
}
