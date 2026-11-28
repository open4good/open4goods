package org.open4goods.mcpserver.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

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

    /** One covered category. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record CategoryView(String id, String name, String description, String url) {
    }

    /**
     * ImpactScore of a product. {@code rated} is false when Nudger does not score the product: the
     * product must then not be presented as an eco recommendation.
     *
     * @param scoreOn20          ImpactScore out of 20, {@code null} when not rated
     * @param position           rank in its category (1 is best), V2 methodology only
     * @param ratedCount         rated products of the category, V2 methodology only
     * @param betterThanPercent  share of the category that scores lower, V2 methodology only
     * @param level              position level ({@code excellent}, {@code good}, {@code fair}, {@code poor})
     * @param notRatedReason     why the product is not rated
     * @param methodologyVersion version of the methodology of the category
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ImpactScoreView(boolean rated, Double scoreOn20, Integer position, Integer ratedCount,
            Double betterThanPercent, String level, String notRatedReason, Integer methodologyVersion) {
    }

    /** One merchant offer with its tracked affiliate link. */
    public record OfferView(String merchant, String condition, Double price, String link) {
    }

    /** Product line of a search or a comparison. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSummary(Long gtin, String name, String brand, String model, String categoryId,
            boolean categoryCovered, ImpactScoreView impactScore, Integer offersCount, boolean hasUsedOffers,
            OfferView bestOffer, String productUrl) {
    }

    /** Product outside the covered categories: no score, no link. */
    public record NotCoveredProduct(Long gtin, String name) {
    }

    /** Result of {@code search_products}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record SearchResult(String categoryId, String rankedBy, List<ProductSummary> products,
            List<NotCoveredProduct> notCovered, String note, String disclosure) {
    }

    /** One ImpactScore criterion of a product. */
    public record CriterionView(String id, String name, Double scoreOn20) {
    }

    /** Price facts of one condition (new or used). */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceTrendView(Double currentPrice, String trend, Double lastVariation, Double lowestPrice,
            LocalDate lowestPriceDate, Double averagePrice, Double highestPrice) {
    }

    /** Result of {@code get_product}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSheet(ProductSummary product, String energyClass, List<CriterionView> criteria,
            List<OfferView> newOffers, List<OfferView> usedOffers, PriceTrendView newPrices, String note,
            String disclosure) {
    }

    /** Result of {@code compare_products}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComparisonResult(List<ComparedProduct> products, List<Long> notFound, Long bestImpactGtin,
            String note, String disclosure) {
    }

    /** One product of a comparison. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ComparedProduct(ProductSummary product, String energyClass, Map<String, Double> criteriaOn20) {
    }

    /** Result of {@code find_used_alternatives}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record UsedAlternativesResult(ProductSummary product, Double bestNewPrice, List<OfferView> usedOffers,
            Double savingPercent, PriceTrendView usedPrices, String note, String disclosure) {
    }

    /** One commercial event (sales, Black Friday). */
    public record EventView(String label, LocalDate startDate, LocalDate endDate) {
    }

    /** Result of {@code price_advice}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record PriceAdviceResult(ProductSummary product, PriceTrendView newPrices, PriceTrendView usedPrices,
            String signal, String signalRule, List<EventView> upcomingEvents, String note, String disclosure) {
    }

    /** Result of {@code explain_impact_score}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record MethodologyResult(String categoryId, String categoryName, Integer methodologyVersion,
            String methodologyRevision, Map<String, Double> criteriaWeightsPercent, List<PositionLevelView> positionLevels,
            String principles, String categoryUrl, String methodologyUrl) {
    }

    /** Threshold of a position level: products better than {@code minBetterThanPercent} % of the category. */
    public record PositionLevelView(String level, Double minBetterThanPercent) {
    }
}
