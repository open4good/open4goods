package org.open4goods.mcpserver.dto;

import java.time.LocalDate;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * JSON results returned by the MCP tools: the public contract seen by agents.
 *
 * <p>Prices are in euros. Links always point at the public site: {@code productUrl} is the Nudger
 * product page, {@code link} of an offer is a tracked {@code /contrib/} affiliate link.</p>
 */
public final class ToolResults {

    private ToolResults() {
    }

    /** Result of {@code list_categories}. */
    public record CategoriesResult(List<CategoryView> categories, String note) {
    }

    /** One covered category, with its sub-categories when it has some. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryView(String id, String name, String description, String url,
            List<SubcategoryView> subcategories) {
    }

    /** One sub-category (search-intent page) of a covered category: {@code id} is the {@code subcategoryId}. */
    public record SubcategoryView(String id, String name, String url) {
    }

    /**
     * ImpactScore of a product. {@code rated} is false when Nudger does not score the product: the
     * product must then not be presented as an eco recommendation.
     *
     * @param scoreOn20          ImpactScore out of 20, {@code null} when not rated
     * @param position           rank among the products of its category rated by the last scoring run (1 is best,
     *                           tied products share it), V2 methodology only
     * @param rankedAmong        products of the category rated by that last scoring run, the population of
     *                           {@code position}; not the current count of {@code get_category_stats.ratedCount}
     * @param betterThanPercent  whole percent of the other ranked products strictly worse, rounded down
     * @param level              position level ({@code excellent}, {@code good}, {@code fair}, {@code poor})
     * @param notRatedReason     why the product is not rated: {@code UNCLASSIFIED} (no category yet),
     *                           {@code CATEGORY_NOT_COVERED} (a category Nudger does not rate) or front-api's reason
     * @param noPositionReason   why a rated product has no position: {@code METHODOLOGY_V1} (its category still uses
     *                           methodology 1) or {@code NOT_IN_LAST_RANKING} (no offer at the last scoring run)
     * @param methodologyVersion version of the methodology of the category
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ImpactScoreView(boolean rated, Double scoreOn20, Integer position, Integer rankedAmong,
            Integer betterThanPercent, String level, String notRatedReason, String noPositionReason,
            Integer methodologyVersion) {
    }

    /** One merchant offer with its tracked affiliate link; no {@code link} when the agent asked for none. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record OfferView(String merchant, String condition, Double price, String link) {
    }

    /**
     * Product line of a search or a comparison.
     *
     * @param capacity size that frames the comparison, with its unit: place settings of a dishwasher, kg of a washing
     *                 machine, litres of a refrigerator or an oven, inches of a TV
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSummary(Long gtin, String name, String brand, String model, String categoryId,
            boolean categoryCovered, String capacity, ImpactScoreView impactScore, Integer offersCount,
            boolean hasUsedOffers, OfferView bestOffer, String productUrl) {
    }

    /** Product outside the covered categories: no score, no link. */
    public record NotCoveredProduct(Long gtin, String name) {
    }

    /** Result of {@code search_products}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SearchResult(String categoryId, String subcategoryId, String rankedBy, List<ProductSummary> products,
            List<NotCoveredProduct> notCovered, String note, String disclosure) {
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
    public record CriterionView(String id, String name, Double scoreOn20, Double weightPercent, Boolean imputed) {
    }

    /**
     * Price facts of one condition (new or used), in euros with their cents.
     *
     * @param medianPrice  median of the best prices recorded since {@code historySince}, each change counting once;
     *                     absent below 3 records
     * @param historySince date of the first price recorded by Nudger for this condition
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceTrendView(Double currentPrice, String trend, Double lastVariation, Double lowestPrice,
            LocalDate lowestPriceDate, Double medianPrice, Double highestPrice, LocalDate historySince) {
    }

    /** Result of {@code get_product}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSheet(ProductSummary product, String energyClass, List<CriterionView> criteria,
            List<AttributeView> attributes, List<OfferView> newOffers, List<OfferView> usedOffers,
            PriceTrendView newPrices, String note, String disclosure) {
    }

    /** One technical attribute of a product (dimension, capacity...), {@code key} as in {@code list_category_filters}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record AttributeView(String key, String name, String value, String unit) {
    }

    /** Result of {@code compare_products}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComparisonResult(List<ComparedProduct> products, List<Long> notFound, Long bestImpactGtin,
            String note, String disclosure) {
    }

    /** One product of a comparison, with the criteria of {@code get_product}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComparedProduct(ProductSummary product, String energyClass, List<CriterionView> criteria) {
    }

    /** Result of {@code find_used_alternatives}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UsedAlternativesResult(ProductSummary product, Double bestNewPrice, List<OfferView> usedOffers,
            Double savingPercent, PriceTrendView usedPrices, String note, String disclosure) {
    }

    /** Result of {@code price_advice}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceAdviceResult(ProductSummary product, PriceTrendView newPrices, PriceTrendView usedPrices,
            String signal, String signalRule, String note, String disclosure) {
    }

    /** Result of {@code explain_impact_score}: {@code criteria} are the matrix of the category, heaviest first. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MethodologyResult(String categoryId, String categoryName, Integer methodologyVersion,
            String methodologyRevision, List<CriterionWeightView> criteria, List<PositionLevelView> positionLevels,
            String principles, String categoryUrl, String methodologyUrl) {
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
    public record PositionLevelView(String level, Double minBetterThanPercent) {
    }

    /**
     * Result of {@code get_category_stats}.
     *
     * @param asOf                  date the figures were computed
     * @param productsCount         products of the category known to Nudger, excluded ones aside (category only)
     * @param withActiveOffersCount products with at least one active offer
     * @param ratedCount            products with an ImpactScore among them
     * @param newPrice              price of the best active new offer, one value per product
     * @param impactScore           distribution of the ImpactScore of the rated products
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryStatsResult(String categoryId, String subcategoryId, LocalDate asOf, Long productsCount,
            Long withActiveOffersCount, Long ratedCount, NewPriceStats newPrice, ImpactScoreDistribution impactScore,
            String categoryUrl, String subcategoryUrl, String note) {
    }

    /**
     * New price figures in euros. {@code approximate} is false when every value is an actual price at its rank
     * (nearest rank), true when the quartiles are interpolated from a histogram.
     *
     * @param productsCount         products the figures are computed on: those whose cheapest offer is new
     * @param newOfferProductsCount products with at least one active new offer, cheapest or not
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record NewPriceStats(Double min, Double p25, Double median, Double p75, Double max, boolean approximate,
            Long productsCount, Long newOfferProductsCount) {
    }

    /** ImpactScore median and histogram (10 bands of 2 points over 0-20) of the rated products. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ImpactScoreDistribution(Double median, List<ScoreBucket> buckets) {
    }

    /** Rated products whose ImpactScore is in {@code [from, to[} (the last band includes 20). */
    public record ScoreBucket(int from, int to, long count) {
    }

    /** Result of {@code list_category_filters}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryFiltersResult(String categoryId, List<FilterView> filters, String note) {
    }

    /**
     * One filter accepted by {@code search_products.filters}: {@code numeric} takes min/max, {@code keyword} takes
     * values. {@code min}/{@code max} are the observed bounds and {@code values} the most frequent values among
     * the products with an active offer.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record FilterView(String key, String name, String type, String unit, Double min, Double max,
            List<String> values) {
    }
}
