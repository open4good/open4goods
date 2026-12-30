package org.open4goods.mcpserver.service;

import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Agg;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationBucket;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.AggregationResult;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoriesStats;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.CategoryDetails;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Filter;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.FilterRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ImpactScoreStats;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Offers;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Product;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.ProductSearchResponse;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SortOption;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SortRequest;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.SubCategory;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.VerticalStats;
import org.open4goods.mcpserver.dto.ToolResults.CategoryStatsResult;
import org.open4goods.mcpserver.dto.ToolResults.ImpactScoreDistribution;
import org.open4goods.mcpserver.dto.ToolResults.NewPriceStats;
import org.open4goods.mcpserver.dto.ToolResults.ScoreBucket;
import org.open4goods.mcpserver.edition.Edition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Figures of a category or sub-category for {@code get_category_stats}, read from front-api and cached one hour.
 *
 * <p>Sources, exact unless said otherwise:</p>
 * <ul>
 * <li>{@code productsCount}: {@code GET /stats/categories}, products of the vertical minus the excluded ones
 * (category only: products without offer cannot be filtered by a sub-category);</li>
 * <li>{@code withActiveOffersCount}: total of {@code POST /products}, which only lists products with a recent
 * offer on the market of the edition that are not excluded, and {@code newPrice.newOfferProductsCount} its
 * {@code price.conditions} aggregation;</li>
 * <li>{@code ratedCount} and the ImpactScore histogram: {@code GET /category/{id}/impact-score-stats} for a
 * category (front-api's median); for a sub-category, {@code POST /products} restricted to the rated products of
 * the current methodology, a histogram aggregation and the median read at its rank. These figures are not per market:
 * outside France they also count the products offered in France only, as {@code productsCount}, and the note says
 * so;</li>
 * <li>{@code newPrice}: products whose cheapest offer is new ({@code price.minPrice.productState}), so that the
 * indexed minimum price is their best new offer. min and max are the exact bounds of a range aggregation, the
 * quartiles and the median the best active new offer of the product at their nearest rank in a price-sorted
 * {@code POST /products}. Beyond twice the front-api result window, the quartiles are interpolated from a
 * histogram and marked approximate.</li>
 * </ul>
 */
@Service
public class CategoryStatsService {

    /** front-api rejects pages beyond {@code (pageNumber + 1) * pageSize > 10000}. */
    static final int RESULT_WINDOW = 10_000;

    private static final Logger LOGGER = LoggerFactory.getLogger(CategoryStatsService.class);
    private static final String PRICE_FIELD = "price.minPrice.price";
    private static final String PRICE_CONDITION_FIELD = "price.minPrice.productState";
    private static final String IMPACT_FIELD = "scores.ECOSCORE.value";
    private static final String STATUS_FIELD = "impactScoreMeta.status";
    private static final String METHODOLOGY_FIELD = "impactScoreMeta.methodologyVersion";
    private static final String CONDITIONS_FIELD = "price.conditions";
    private static final String CONDITIONS_AGG = "conditions";
    private static final String PRICE_AGG = "newPrice";
    private static final String IMPACT_AGG = "impactScore";
    /** One histogram bucket: only the exact bounds of the range aggregation are read. */
    private static final double BOUNDS_ONLY_STEP = 1.0E9;
    private static final int PRICE_HISTOGRAM_BUCKETS = 200;
    private static final int SCORE_BAND_WIDTH = 2;
    private static final int SCORE_BANDS = 10;

    private final FrontApiClient frontApiClient;
    private final CategoryCatalogService catalog;
    private final Clock clock;

    /**
     * @param frontApiClient front-api client
     * @param catalog        covered categories and sub-categories
     * @param clock          clock of the {@code asOf} date
     */
    public CategoryStatsService(FrontApiClient frontApiClient, CategoryCatalogService catalog, Clock clock) {
        this.frontApiClient = frontApiClient;
        this.catalog = catalog;
        this.clock = clock;
    }

    /**
     * Cached one hour under the edition and the trimmed identifiers (a blank sub-category is none): a cache miss costs
     * 6 or 7 front-api calls. A failure is not cached. No {@code sync}: waiters of a failing loader would each run it in
     * turn, outside the bulkhead; the normalized key, the bulkhead and the TTL bound the load.
     *
     * @param edition       edition of the call
     * @param categoryId    covered category identifier
     * @param subcategoryId sub-category of the category, optional
     * @return the figures
     */
    @Cacheable(value = "categoryStats",
            key = "{#edition, T(org.open4goods.mcpserver.service.CategoryCatalogService).normalizedId(#categoryId), "
                    + "T(org.open4goods.mcpserver.service.CategoryCatalogService).normalizedId(#subcategoryId)}")
    public CategoryStatsResult stats(Edition edition, String categoryId, String subcategoryId) {
        Category category = catalog.requireCovered(edition, categoryId);
        SubCategory subcategory = StringUtils.hasText(subcategoryId) ? catalog.requireSubcategory(category, subcategoryId)
                : null;
        LOGGER.info("MCP tool get_category_stats category {} subcategory {}", category.id(),
                subcategory == null ? "-" : subcategory.id());
        List<Filter> base = subcategory == null ? List.of() : CategoryCatalogService.activatedFilters(subcategory);

        ProductSearchResponse offers = search(edition, category.id(), null,
                new Agg(CONDITIONS_AGG, CONDITIONS_FIELD, "terms", null, null, 5, null), base, FrontApiClient.COUNT_INCLUDE, 0);
        long withActiveOffers = offers.totalElements();
        Long newOfferProducts = conditionCount(offers.aggregation(CONDITIONS_AGG), ProductViewMapper.NEW);
        Long productsCount = subcategory == null ? productsCount(edition, category.id()) : null;
        Long ratedCount;
        ImpactScoreDistribution impactScore;
        if (subcategory == null) {
            ImpactScoreStats stats = frontApiClient.impactScoreStats(edition, category.id()).orElse(null);
            ratedCount = stats == null ? null : stats.ratedCount();
            impactScore = stats == null ? null : distribution(stats);
        }
        else {
            List<Filter> rated = new ArrayList<>(base);
            rated.add(new Filter(STATUS_FIELD, "term", List.of("RATED"), null, null));
            Integer methodology = methodologyVersion(edition, category.id());
            if (methodology != null && methodology >= 2) {
                // Version 1 also counts the products without recorded version: no filter then.
                rated.add(new Filter(METHODOLOGY_FIELD, "term", List.of(String.valueOf(methodology)), null, null));
            }
            ProductSearchResponse response = frontApiClient.searchCohort(edition, category.id(), request(null,
                    new Agg(IMPACT_AGG, IMPACT_FIELD, "range", 0.0, 20.0, null, (double) SCORE_BAND_WIDTH), rated),
                    FrontApiClient.COUNT_INCLUDE, 0, 1);
            ratedCount = response.totalElements();
            Double median = ratedCount == 0 ? null
                    : ProductViewMapper.round(impactScoreAt(edition, category.id(), rated, nearestRank(0.5, ratedCount),
                            ratedCount));
            impactScore = new ImpactScoreDistribution(median, bands(response.aggregation(IMPACT_AGG)));
        }
        NewPriceStats newPrice = newPrice(edition, category.id(), base, newOfferProducts);

        String note = "newPrice : meilleure offre neuve active, une valeur par produit, sur les produits dont l'offre "
                + "la moins chère est neuve (newPrice.productsCount sur newPrice.newOfferProductsCount ayant une offre "
                + "neuve) ; médiane et quartiles au rang le plus proche.";
        if (subcategory != null) {
            note += " Sous-catégorie : filtres de sa page appliqués, productsCount non disponible.";
        }
        if (edition != Edition.FR_FR) {
            note += (subcategory == null ? " productsCount, ratedCount" : " ratedCount")
                    + " et impactScore comptent aussi des produits sans offre sur ce marché.";
        }
        return new CategoryStatsResult(edition.market(), category.id(), subcategory == null ? null : subcategory.id(),
                LocalDate.now(clock), productsCount, withActiveOffers, ratedCount, newPrice, impactScore,
                catalog.categoryUrl(edition, category),
                subcategory == null ? null : catalog.subcategoryUrl(edition, category, subcategory),
                note);
    }

    private Long productsCount(Edition edition, String categoryId) {
        CategoriesStats stats = frontApiClient.categoriesStats(edition);
        VerticalStats vertical = stats.detailedStats() == null ? null : stats.detailedStats().get(categoryId);
        if (vertical == null || vertical.totalProducts() == null) {
            return null;
        }
        long excluded = vertical.excludedProducts() == null ? 0 : vertical.excludedProducts();
        return Math.max(0, vertical.totalProducts() - excluded);
    }

    private Integer methodologyVersion(Edition edition, String categoryId) {
        return frontApiClient.category(edition, categoryId)
                .map(CategoryDetails::impactScoreConfig)
                .map(config -> config.methodologyVersion())
                .orElse(null);
    }

    private static Long conditionCount(AggregationResult aggregation, String condition) {
        return filled(aggregation).stream()
                .filter(bucket -> condition.equals(bucket.key()))
                .map(AggregationBucket::count)
                .findFirst()
                .orElse(aggregation == null ? null : 0L);
    }

    private NewPriceStats newPrice(Edition edition, String categoryId, List<Filter> base, Long newOfferProducts) {
        List<Filter> filters = new ArrayList<>(base);
        filters.add(new Filter(PRICE_CONDITION_FIELD, "term", List.of(ProductViewMapper.NEW), null, null));
        ProductSearchResponse first = search(edition, categoryId, new SortOption(PRICE_FIELD, "asc"),
                new Agg(PRICE_AGG, PRICE_FIELD, "range", null, null, null, BOUNDS_ONLY_STEP), filters,
                FrontApiClient.OFFERS_INCLUDE, 0);
        long count = first.totalElements();
        if (count == 0) {
            return null;
        }
        AggregationResult bounds = first.aggregation(PRICE_AGG);
        Double min = bounds == null || !finite(bounds.min()) ? newOfferPrice(first) : bounds.min();
        Double max = bounds == null || !finite(bounds.max()) ? null : bounds.max();
        if (count <= 2L * RESULT_WINDOW) {
            return new NewPriceStats(ProductViewMapper.round2(min),
                    ProductViewMapper.round2(newPriceAt(edition, categoryId, filters, nearestRank(0.25, count), count)),
                    ProductViewMapper.round2(newPriceAt(edition, categoryId, filters, nearestRank(0.5, count), count)),
                    ProductViewMapper.round2(newPriceAt(edition, categoryId, filters, nearestRank(0.75, count), count)),
                    ProductViewMapper.round2(max), false, count, newOfferProducts);
        }
        if (min == null || max == null || max <= min) {
            return new NewPriceStats(ProductViewMapper.round2(min), null, null, null, ProductViewMapper.round2(max),
                    true, count, newOfferProducts);
        }
        ProductSearchResponse histogram = search(edition, categoryId, null,
                new Agg(PRICE_AGG, PRICE_FIELD, "range", min, max, PRICE_HISTOGRAM_BUCKETS,
                        (max - min) / PRICE_HISTOGRAM_BUCKETS),
                filters, FrontApiClient.COUNT_INCLUDE, 0);
        List<AggregationBucket> buckets = filled(histogram.aggregation(PRICE_AGG));
        return new NewPriceStats(ProductViewMapper.round2(min),
                ProductViewMapper.round2(interpolate(buckets, 0.25)),
                ProductViewMapper.round2(interpolate(buckets, 0.5)),
                ProductViewMapper.round2(interpolate(buckets, 0.75)),
                ProductViewMapper.round2(max), true, count, newOfferProducts);
    }

    private Double newPriceAt(Edition edition, String categoryId, List<Filter> filters, long rank, long count) {
        return newOfferPrice(search(edition, categoryId, sortToRank(PRICE_FIELD, rank), null, filters,
                FrontApiClient.OFFERS_INCLUDE, page(rank, count)));
    }

    private Double impactScoreAt(Edition edition, String categoryId, List<Filter> filters, long rank, long count) {
        ProductSearchResponse response = frontApiClient.searchCohort(edition, categoryId,
                request(sortToRank(IMPACT_FIELD, rank), null, filters), FrontApiClient.SCORES_INCLUDE,
                page(rank, count), 1);
        return response.data().isEmpty() ? null : ProductViewMapper.impactScoreValue(response.data().getFirst());
    }

    /**
     * The order that reaches the product at a rank of the ascending order of a field: from the end when the rank is
     * beyond the result window. front-api breaks ties on the GTIN, so the order is stable between calls.
     */
    private static SortOption sortToRank(String field, long rank) {
        return new SortOption(field, rank < RESULT_WINDOW ? "asc" : "desc");
    }

    /** The page of one product that holds the rank, in the order of {@link #sortToRank}. */
    private static int page(long rank, long count) {
        return (int) (rank < RESULT_WINDOW ? rank : count - 1 - rank);
    }

    /** Products with an active offer on the market of the edition. */
    private ProductSearchResponse search(Edition edition, String categoryId, SortOption sort, Agg agg,
            List<Filter> filters, String include, int pageNumber) {
        return frontApiClient.searchProducts(edition, categoryId, null, request(sort, agg, filters), include,
                pageNumber, 1);
    }

    private static ProductSearchRequest request(SortOption sort, Agg agg, List<Filter> filters) {
        return new ProductSearchRequest(sort == null ? null : new SortRequest(List.of(sort)),
                agg == null ? null : new AggregationRequest(List.of(agg)),
                filters.isEmpty() ? null : new FilterRequest(filters));
    }

    /**
     * @param share percentile between 0 and 1
     * @param count number of values, at least 1
     * @return the zero-based nearest rank {@code ceil(share * count) - 1}
     */
    static long nearestRank(double share, long count) {
        return Math.max(0, Math.min(count - 1, (long) Math.ceil(share * count) - 1));
    }

    private static Double newOfferPrice(ProductSearchResponse response) {
        if (response.data().isEmpty()) {
            return null;
        }
        Offers offers = response.data().getFirst().offers();
        if (offers == null) {
            return null;
        }
        if (offers.bestNewOffer() != null && offers.bestNewOffer().price() != null) {
            return offers.bestNewOffer().price();
        }
        return offers.bestPrice() != null && ProductViewMapper.NEW.equals(offers.bestPrice().condition())
                ? offers.bestPrice().price()
                : null;
    }

    private static ImpactScoreDistribution distribution(ImpactScoreStats stats) {
        int width = stats.scoreBandWidth() == null || stats.scoreBandWidth() <= 0 ? SCORE_BAND_WIDTH
                : stats.scoreBandWidth();
        List<ScoreBucket> buckets = new ArrayList<>();
        List<Long> histogram = stats.scoreHistogram() == null ? List.of() : stats.scoreHistogram();
        int bands = histogram.isEmpty() ? 20 / width : histogram.size();
        for (int band = 0; band < bands; band++) {
            Long count = band < histogram.size() ? histogram.get(band) : null;
            buckets.add(new ScoreBucket(band * width, (band + 1) * width, count == null ? 0 : count));
        }
        return new ImpactScoreDistribution(ProductViewMapper.round(stats.scoreMedian()), buckets);
    }

    /**
     * Folds a histogram of step 2 into the 10 bands of 0-20, a score of exactly 20 in the last band, as front-api
     * does for the method page.
     */
    private static List<ScoreBucket> bands(AggregationResult aggregation) {
        long[] counts = new long[SCORE_BANDS];
        for (AggregationBucket bucket : filled(aggregation)) {
            Double from = number(bucket.key());
            if (from == null) {
                continue;
            }
            int band = (int) Math.min(Math.max(Math.floor(from / SCORE_BAND_WIDTH), 0), SCORE_BANDS - 1);
            counts[band] += bucket.count();
        }
        List<ScoreBucket> buckets = new ArrayList<>();
        for (int band = 0; band < SCORE_BANDS; band++) {
            buckets.add(new ScoreBucket(band * SCORE_BAND_WIDTH, (band + 1) * SCORE_BAND_WIDTH, counts[band]));
        }
        return buckets;
    }

    /**
     * Linear interpolation of a percentile inside the histogram bucket that holds it.
     */
    static Double interpolate(List<AggregationBucket> buckets, double share) {
        long total = buckets.stream().mapToLong(AggregationBucket::count).sum();
        if (total == 0) {
            return null;
        }
        double target = share * total;
        long cumulated = 0;
        for (AggregationBucket bucket : buckets) {
            Double from = number(bucket.key());
            if (from == null || bucket.to() == null) {
                continue;
            }
            if (cumulated + bucket.count() >= target) {
                double within = (target - cumulated) / bucket.count();
                return from + within * (bucket.to() - from);
            }
            cumulated += bucket.count();
        }
        AggregationBucket last = buckets.getLast();
        return last.to();
    }

    private static List<AggregationBucket> filled(AggregationResult aggregation) {
        if (aggregation == null || aggregation.buckets() == null) {
            return List.of();
        }
        return aggregation.buckets().stream()
                .filter(Objects::nonNull)
                .filter(bucket -> !Boolean.TRUE.equals(bucket.missing()))
                .filter(bucket -> bucket.count() != null && bucket.count() > 0)
                .toList();
    }

    private static Double number(String value) {
        try {
            return value == null ? null : Double.valueOf(value);
        }
        catch (NumberFormatException exception) {
            return null;
        }
    }

    private static boolean finite(Double value) {
        return value != null && Double.isFinite(value);
    }
}
