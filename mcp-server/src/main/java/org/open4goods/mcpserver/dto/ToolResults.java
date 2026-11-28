package org.open4goods.mcpserver.dto;

import java.time.LocalDate;
import java.util.List;

import org.jspecify.annotations.Nullable;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * JSON results returned by the MCP tools: the public contract seen by agents.
 *
 * <p>Each tool publishes the JSON Schema of its result ({@code outputSchema}) and returns it as
 * {@code structuredContent}, with the same JSON as text for clients that do not read it. The schema is generated
 * from these records: a component is required unless it is {@link Nullable}, and every record omits its null
 * components ({@code NON_NULL}). A component that can be null must therefore be {@link Nullable}, or the SDK
 * rejects the result against its own schema and the agent gets an error ({@code McpServerApplicationTest} calls
 * every tool with null-heavy answers).</p>
 *
 * <p>Prices are in euros, with their cents. GTINs are strings of digits, padded to 13 like the product page URL
 * ({@code 0684910432559}). Links always point at the public site: {@code productUrl} is the Nudger product page,
 * {@code link} of an offer is a tracked {@code /contrib/} affiliate link.</p>
 */
public final class ToolResults {

    private ToolResults() {
    }

    /** Result of {@code list_categories}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoriesResult(List<CategoryView> categories, String note) {
    }

    /** One covered category, with its sub-categories when it has some. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryView(String id, @Nullable String name, @Nullable String url,
            @Nullable List<SubcategoryView> subcategories) {
    }

    /** One sub-category (search-intent page) of a covered category: {@code id} is the {@code subcategoryId}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SubcategoryView(String id, String name, @Nullable String url) {
    }

    /**
     * ImpactScore of a product. {@code rated} is false when Nudger does not score the product: the
     * product must then not be presented as an eco recommendation.
     *
     * @param scoreOn20          ImpactScore out of 20, {@code null} when not rated
     * @param position           rank among the products of its category rated by the last scoring run (1 is best,
     *                           tied products share it), V2 methodology only
     * @param rankedAmong        products of the category rated by that last scoring run, the population of
     *                           {@code position}; not the current count of {@code get_category_stats.ratedCount}.
     *                           Given once by the search result when every product shares it
     * @param betterThanPercent  whole percent of the other ranked products strictly worse, rounded down
     * @param level              position level ({@code excellent}, {@code good}, {@code fair}, {@code poor})
     * @param notRatedReason     why the product is not rated: {@code UNCLASSIFIED} (no category yet),
     *                           {@code CATEGORY_NOT_COVERED} (a category Nudger does not rate) or front-api's reason
     * @param noPositionReason   why a rated product has no position: {@code METHODOLOGY_V1} (its category still uses
     *                           methodology 1) or {@code NOT_IN_LAST_RANKING} (no offer at the last scoring run)
     * @param methodologyVersion version of the methodology of the category; given once by the search result when
     *                           every product shares it
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ImpactScoreView(boolean rated, @Nullable Double scoreOn20, @Nullable Integer position,
            @Nullable Integer rankedAmong, @Nullable Integer betterThanPercent, @Nullable String level,
            @Nullable String notRatedReason, @Nullable String noPositionReason, @Nullable Integer methodologyVersion) {

        /**
         * @return this view without the fields a search result gives once for all its products
         */
        public ImpactScoreView withoutShared(boolean rankedAmongShared, boolean methodologyShared) {
            return new ImpactScoreView(rated, scoreOn20, position, rankedAmongShared ? null : rankedAmong,
                    betterThanPercent, level, notRatedReason, noPositionReason,
                    methodologyShared ? null : methodologyVersion);
        }
    }

    /** One merchant offer with its tracked affiliate link; no {@code link} when the agent asked for none. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OfferView(@Nullable String merchant, String condition, @Nullable Double price, @Nullable String link) {
    }

    /**
     * Product line of a search or a comparison.
     *
     * @param categoryId      category of the product; given once by a search result when every product shares it
     * @param categoryCovered whether Nudger rates its category; given once by a search result when every product
     *                        shares it
     * @param capacity        size that frames the comparison, with its unit: place settings of a dishwasher, kg of a
     *                        washing machine, litres of a refrigerator or an oven, inches of a TV
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSummary(String gtin, @Nullable String name, @Nullable String brand, @Nullable String model,
            @Nullable String categoryId, @Nullable Boolean categoryCovered, @Nullable String capacity,
            ImpactScoreView impactScore, @Nullable Integer offersCount, boolean hasUsedOffers,
            @Nullable OfferView bestOffer, @Nullable String productUrl) {

        /**
         * @return this line without the fields a search result gives once for all its products
         */
        public ProductSummary withoutShared(boolean categoryShared, boolean coveredShared, boolean rankedAmongShared,
                boolean methodologyShared) {
            return new ProductSummary(gtin, name, brand, model, categoryShared ? null : categoryId,
                    coveredShared ? null : categoryCovered, capacity,
                    impactScore.withoutShared(rankedAmongShared, methodologyShared), offersCount, hasUsedOffers,
                    bestOffer, productUrl);
        }
    }

    /** Product of a site-wide search outside the rated categories: no score, no link. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NotCoveredProduct(String gtin, @Nullable String name) {
    }

    /**
     * Result of {@code search_products}. {@code categoryCovered}, {@code methodologyVersion} and {@code rankedAmong}
     * are given here, once, when every product shares them, and then left out of the products.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SearchResult(@Nullable String categoryId, @Nullable String subcategoryId,
            @Nullable Boolean categoryCovered, @Nullable Integer methodologyVersion, @Nullable Integer rankedAmong,
            @Nullable String rankedBy, List<ProductSummary> products, @Nullable List<NotCoveredProduct> notCovered,
            @Nullable String note, @Nullable String disclosure) {
    }

    /**
     * One criterion of the ImpactScore matrix of the product's category, id as in {@code explain_impact_score}.
     * In methodology 2, a criterion the product does not fill in has no score and no weight: its weight is spread
     * over the others, so the ImpactScore is the sum of {@code weightPercent × scoreOn20 / 100}. In methodology 1,
     * every criterion keeps its weight in the whole matrix and an imputed score counts.
     *
     * @param scoreOn20     score of the product on this criterion against its category, out of 20
     * @param weightPercent weight applied to this criterion for this product, in percent
     * @param imputed       true when the score is imputed, not measured (methodology 1 only)
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CriterionView(String id, String name, @Nullable Double scoreOn20, @Nullable Double weightPercent,
            @Nullable Boolean imputed) {
    }

    /**
     * Price facts of one condition (new or used), in euros with their cents.
     *
     * @param medianPrice  median of the best prices recorded since {@code historySince}, each change counting once;
     *                     absent below 3 records
     * @param historySince date of the first price recorded by Nudger for this condition
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceTrendView(@Nullable Double currentPrice, @Nullable String trend, @Nullable Double lastVariation,
            @Nullable Double lowestPrice, @Nullable LocalDate lowestPriceDate, @Nullable Double medianPrice,
            @Nullable Double highestPrice, @Nullable LocalDate historySince) {
    }

    /**
     * Result of {@code get_product}. {@code newOffers} and {@code usedOffers} are the next cheapest offers after
     * {@code product.bestOffer}, which they do not repeat.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSheet(ProductSummary product, @Nullable String energyClass, List<CriterionView> criteria,
            @Nullable List<AttributeView> attributes, List<OfferView> newOffers, List<OfferView> usedOffers,
            @Nullable PriceTrendView newPrices, @Nullable String note, String disclosure) {
    }

    /** One technical attribute of a product (dimension, capacity...), {@code key} as in {@code list_category_filters}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AttributeView(String key, @Nullable String name, String value, @Nullable String unit) {
    }

    /** Result of {@code compare_products}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComparisonResult(List<ComparedProduct> products, @Nullable List<String> notFound,
            @Nullable String bestImpactGtin, String note, String disclosure) {
    }

    /** One product of a comparison, with the criteria of {@code get_product}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComparedProduct(ProductSummary product, @Nullable String energyClass,
            @Nullable List<CriterionView> criteria) {
    }

    /**
     * Result of {@code find_used_alternatives}. {@code usedOffers} are the next cheapest used offers after
     * {@code product.bestOffer}, which they do not repeat.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UsedAlternativesResult(ProductSummary product, @Nullable Double bestNewPrice,
            List<OfferView> usedOffers, @Nullable Double savingPercent, @Nullable PriceTrendView usedPrices, String note,
            String disclosure) {
    }

    /** Result of {@code price_advice}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceAdviceResult(ProductSummary product, @Nullable PriceTrendView newPrices,
            @Nullable PriceTrendView usedPrices, String signal, String signalRule, String note, String disclosure) {
    }

    /** Result of {@code explain_impact_score}: {@code criteria} are the matrix of the category, heaviest first. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MethodologyResult(@Nullable String categoryId, @Nullable String categoryName,
            @Nullable Integer methodologyVersion, @Nullable String methodologyRevision,
            @Nullable List<CriterionWeightView> criteria, @Nullable List<PositionLevelView> positionLevels,
            String principles, @Nullable String categoryUrl, String methodologyUrl) {
    }

    /**
     * One criterion of the ImpactScore matrix of a category, id as in the {@code criteria} of a product.
     *
     * @param weightPercent weight of the criterion in the matrix, in percent
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CriterionWeightView(String id, String name, Double weightPercent) {
    }

    /** Threshold of a position level: products better than {@code minBetterThanPercent} % of the category. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PositionLevelView(@Nullable String level, @Nullable Double minBetterThanPercent) {
    }

    /**
     * Result of {@code get_category_stats}.
     *
     * @param asOf                  date the figures were computed
     * @param productsCount         products of the category known to Nudger, excluded ones aside (category only)
     * @param withActiveOffersCount products with at least one active offer
     * @param ratedCount            products rated now among them; not the {@code rankedAmong} of a product, counted at
     *                              the last scoring run
     * @param newPrice              price of the best active new offer, one value per product
     * @param impactScore           distribution of the ImpactScore of the rated products
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryStatsResult(String categoryId, @Nullable String subcategoryId, LocalDate asOf,
            @Nullable Long productsCount, @Nullable Long withActiveOffersCount, @Nullable Long ratedCount,
            @Nullable NewPriceStats newPrice, @Nullable ImpactScoreDistribution impactScore,
            @Nullable String categoryUrl, @Nullable String subcategoryUrl, @Nullable String note) {
    }

    /**
     * New price figures in euros. {@code approximate} is false when every value is an actual price at its rank
     * (nearest rank), true when the quartiles are interpolated from a histogram.
     *
     * @param productsCount         products the figures are computed on: those whose cheapest offer is new
     * @param newOfferProductsCount products with at least one active new offer, cheapest or not
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NewPriceStats(@Nullable Double min, @Nullable Double p25, @Nullable Double median,
            @Nullable Double p75, @Nullable Double max, boolean approximate, @Nullable Long productsCount,
            @Nullable Long newOfferProductsCount) {
    }

    /** ImpactScore median and histogram (10 bands of 2 points over 0-20) of the rated products. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ImpactScoreDistribution(@Nullable Double median, List<ScoreBucket> buckets) {
    }

    /** Rated products whose ImpactScore is in {@code [from, to[} (the last band includes 20). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ScoreBucket(int from, int to, long count) {
    }

    /** Result of {@code list_category_filters}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryFiltersResult(String categoryId, List<FilterView> filters, String note) {
    }

    /**
     * One filter accepted by {@code search_products.filters}: {@code numeric} takes min/max, {@code keyword} takes
     * values. {@code min}/{@code max} are the observed bounds and {@code values} the most frequent values among
     * the products with an active offer, in the configured order of the attribute when it has one (energy classes
     * from A+++ to G).
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FilterView(String key, String name, String type, @Nullable String unit, @Nullable Double min,
            @Nullable Double max, @Nullable List<String> values) {
    }
}
