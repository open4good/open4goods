package org.open4goods.mcpserver.client.dto;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Subset of the front-api JSON contract read by the MCP server.
 *
 * <p>Only the fields the tools need are mapped; every other field is ignored. An offer's
 * {@code url} is front-api's tracked {@code /contrib/<token>} path whenever the offer has a
 * datasource and a merchant URL ({@code ProductMappingService.mapAggregatedPrice}); otherwise it
 * may be the raw merchant URL, which {@code LinkService} never hands out. {@code compensation} is
 * left out on purpose and must never be added: the commission must never reach the ranking nor
 * the agent.</p>
 */
public final class FrontApiDtos {

    private FrontApiDtos() {
    }

    /** Product as returned by {@code GET /products/{gtin}} and the search endpoints. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Product(Long gtin, String fullSlug, Base base, Identity identity, Names names, Scores scores,
            Eprel eprel, Offers offers) {
    }

    /** Core product facet. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Base(String vertical, String bestName) {
    }

    /** Brand and model facet. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Identity(String brand, String model, String bestName) {
    }

    /** Localised names facet. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Names(String displayName, String cardName) {
    }

    /** Scores facet: {@code scores.ECOSCORE.value} is the ImpactScore out of 20. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Scores(Map<String, Score> scores, ImpactScoreStatus impactScore) {
    }

    /** One score of a product. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Score(String id, String name, Double value, Double on20) {
    }

    /** ImpactScore V2 status: {@code NOT_RATED} products must never be recommended. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ImpactScoreStatus(String status, String notRatedReason, Integer methodologyVersion,
            Integer currentMethodologyVersion, Integer position, Integer ratedCount, Double betterThanPercent,
            String level) {
    }

    /** EPREL facet, reduced to the energy label. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Eprel(String energyClass) {
    }

    /** Offers facet, already filtered for freshness by front-api. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Offers(Integer offersCount, Boolean hasOccasions, Price bestPrice, Price bestNewOffer,
            Price bestOccasionOffer, Map<String, List<Price>> offersByCondition, PriceHistory newHistory,
            PriceHistory occasionHistory, PriceTrend newTrend, PriceTrend occasionTrend) {
    }

    /**
     * One merchant offer. {@code url} is only used when it is a {@code /contrib/} path; no
     * compensation (see the class Javadoc).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Price(String datasourceName, String condition, String affiliationToken, String url, Double price,
            String currency) {
    }

    /** Price history summary; the raw entries are not mapped. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceHistory(PriceHistoryEntry lowest, PriceHistoryEntry highest, Double average) {
    }

    /** One point of a price history. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceHistoryEntry(Long timestamp, Double price) {
    }

    /** Price trend between the two last measurements. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceTrend(String trend, Double actualPrice, Double lastPrice, Double variation,
            Double historicalLowestPrice) {
    }

    /** {@code POST /products} response. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProductSearchResponse(ProductPage products) {
    }

    /** Page of products. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProductPage(List<Product> data) {
    }

    /** {@code POST /products/search} (global search) response. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GlobalSearchResponse(List<VerticalGroup> verticalGroups, List<GlobalSearchResult> missingVerticalResults,
            List<GlobalSearchResult> accessoryResults) {
    }

    /** Results of one vertical in a global search. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VerticalGroup(String verticalId, List<GlobalSearchResult> results) {
    }

    /** One global search hit. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record GlobalSearchResult(Product product) {
    }

    /** Category as listed by {@code GET /category}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Category(String id, Boolean enabled, Integer order, String verticalHomeTitle,
            String verticalHomeDescription, String verticalHomeUrl) {
    }

    /**
     * Category detail from {@code GET /category/{id}}. {@code impactScoreConfig} also carries internal
     * prompts ({@code yamlPrompt}, {@code aiJsonResponse}) that are not mapped and never exposed.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CategoryDetails(String id, Boolean enabled, String verticalHomeTitle, String verticalHomeUrl,
            ImpactScoreConfig impactScoreConfig) {
    }

    /** Public part of the ImpactScore configuration of a category. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ImpactScoreConfig(Map<String, Double> criteriasPonderation, Integer methodologyVersion,
            String methodologyRevision, Double minRealWeightCoverage, List<PositionLabel> positionLabels) {
    }

    /** Position label threshold of the ImpactScore V2. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PositionLabel(String level, Double minBetterThan) {
    }

    /** Commercial event (sales, Black Friday). */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CommercialEvent(String label, LocalDate startDate, LocalDate endDate) {
    }

    /** Body of {@code POST /products}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSearchRequest(SortRequest sort, FilterRequest filters) {
    }

    /** Body of {@code POST /products/search}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record GlobalSearchRequest(String query, FilterRequest filters, SortRequest sort, Integer pageNumber,
            Integer pageSize) {
    }

    /** Sort clauses. */
    public record SortRequest(List<SortOption> sorts) {
    }

    /** One sort clause ({@code asc} or {@code desc}). */
    public record SortOption(String field, String order) {
    }

    /** Filter clauses. */
    public record FilterRequest(List<Filter> filters) {
    }

    /** One filter clause: {@code term} with terms, or {@code range} with min/max. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Filter(String field, String operator, List<String> terms, Double min, Double max) {
    }
}
