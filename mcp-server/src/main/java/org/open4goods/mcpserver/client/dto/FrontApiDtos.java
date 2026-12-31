package org.open4goods.mcpserver.client.dto;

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
            Eprel eprel, Offers offers, Attributes attributes) {
    }

    /**
     * Attributes facet, reduced to the indexed (typed) attributes of the vertical. The raw, classified and
     * referential attributes and the sourcing details are not mapped.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Attributes(Map<String, IndexedAttribute> indexedAttributes) {
    }

    /** One indexed attribute: {@code name} is the localised name, or the key when the vertical has no config. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record IndexedAttribute(String name, String value, Double numericValue) {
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

    /**
     * One score of a product. {@code relativ.value} is the score of a criterion on 0-5 against its category, the value
     * the ImpactScore V2 combines; {@code on20} is front-api's whole-number rounding of it. A virtual score is imputed,
     * not measured.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Score(String id, String name, Boolean virtual, Double value, Double on20, Cardinality relativ) {
    }

    /** Cardinality of a score, reduced to the value of the product. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Cardinality(Double value) {
    }

    /**
     * ImpactScore status: {@code NOT_RATED} products must never be recommended. {@code position} and
     * {@code ratedCount} come from the vertical's last scoring run; a rated product that run did not rank has none.
     * {@code methodologyVersion} is the version of the product's score, {@code currentMethodologyVersion} the one of
     * its category: they differ between the deployment of a version and its batch.
     *
     * <p>Methodology version 3 (GOU-5825): {@code realCriteriaCount} and {@code totalCriteriaCount} count the known
     * criteria among those that apply; {@code possibleMin}, {@code possibleMax} and {@code criteria} are the detail of
     * the score, given by the product endpoint only, and absent when front-api does not explain the stored score.</p>
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ImpactScoreStatus(String status, String notRatedReason, Integer methodologyVersion,
            Integer currentMethodologyVersion, Integer position, Integer ratedCount, Integer betterThanPercent,
            String level, Integer realCriteriaCount, Integer totalCriteriaCount, Double possibleMin, Double possibleMax,
            List<CriterionDetail> criteria) {

        /** A status without the fields of methodology version 3. */
        public ImpactScoreStatus(String status, String notRatedReason, Integer methodologyVersion,
                Integer currentMethodologyVersion, Integer position, Integer ratedCount, Integer betterThanPercent,
                String level) {
            this(status, notRatedReason, methodologyVersion, currentMethodologyVersion, position, ratedCount,
                    betterThanPercent, level, null, null, null, null, null);
        }
    }

    /**
     * What one criterion gives to the ImpactScore of a product in methodology version 3 (front-api
     * {@code ProductImpactScoreCriterionDto}). {@code status} is {@code known}, {@code unknown} (counted at the low
     * value of the category, in {@code relativeValue}) or {@code notApplicable} (not counted, no points);
     * {@code type} is {@code brand} for a brand criterion. {@code relativeValue} is out of 5, {@code points} and
     * {@code maxPoints} out of 20: the points add up to the score. {@code valueLabel} names the value a value table
     * read for the product ("R32", "OLED"), for a criterion read in such a table.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CriterionDetail(String criterion, String status, String type, Double relativeValue, Double weight,
            Double points, Double maxPoints, String valueLabel) {

        /** A criterion that is not read in a value table. */
        public CriterionDetail(String criterion, String status, String type, Double relativeValue, Double weight,
                Double points, Double maxPoints) {
            this(criterion, status, type, relativeValue, weight, points, maxPoints, null);
        }
    }

    /** EPREL facet, reduced to the energy label. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Eprel(String energyClass) {
    }

    /**
     * Offers facet, already filtered for freshness by front-api. A product card ({@code POST /products/cards}) has
     * no {@code hasOccasions} nor histories. {@code newMerchantHistory} and {@code occasionMerchantHistory} hold the
     * prices of each merchant with a current offer, best price or not (GOU-3211); {@code null} before front-api
     * exposes them, or for a product without vertical.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Offers(Integer offersCount, Boolean hasOccasions, Price bestPrice, Price bestNewOffer,
            Price bestOccasionOffer, Map<String, List<Price>> offersByCondition, PriceHistory newHistory,
            PriceHistory occasionHistory, PriceTrend newTrend, PriceTrend occasionTrend,
            List<PriceHistoryEntry> newMerchantHistory, List<PriceHistoryEntry> occasionMerchantHistory) {
    }

    /**
     * One merchant offer. {@code url} is only used when it is a {@code /contrib/} path; no
     * compensation (see the class Javadoc).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Price(String datasourceName, String condition, String affiliationToken, String url, Double price,
            String currency) {
    }

    /**
     * Price history of one condition: {@code entries} are the changes of the best price, in time order. The
     * {@code average} of front-api is the plain mean of those points, which one short-lived expensive offer
     * pollutes: it is not read.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceHistory(List<PriceHistoryEntry> entries, PriceHistoryEntry lowest, PriceHistoryEntry highest) {
    }

    /**
     * One point of a price history: the best price and the datasource (merchant) of its offer, {@code null} for a
     * point recorded before GOU-3000. In a merchant history, the price of that merchant.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceHistoryEntry(Long timestamp, Double price, String datasourceName) {
    }

    /**
     * Price trend of the best offer: {@code lastPrice} is its merchant's previous price when the history has one,
     * otherwise the previous best price; {@code lastPriceDatasourceName} is the merchant of {@code lastPrice},
     * {@code null} when unknown (GOU-3000).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PriceTrend(String trend, Double actualPrice, Double lastPrice, Double variation,
            Double historicalLowestPrice, String lastPriceDatasourceName) {
    }

    /** {@code POST /products} response. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProductSearchResponse(ProductPage products, List<AggregationResult> aggregations) {

        /**
         * @return the number of matching products, 0 when front-api gives none
         */
        public long totalElements() {
            return products == null || products.page() == null || products.page().totalElements() == null ? 0
                    : products.page().totalElements();
        }

        /**
         * @return the products of the page, possibly empty
         */
        public List<Product> data() {
            return products == null || products.data() == null ? List.of() : products.data();
        }

        /**
         * @param name aggregation name of the request
         * @return the aggregation, {@code null} when absent
         */
        public AggregationResult aggregation(String name) {
            return aggregations == null ? null : aggregations.stream()
                    .filter(aggregation -> aggregation != null && name.equals(aggregation.name()))
                    .findFirst()
                    .orElse(null);
        }
    }

    /** Page of products. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ProductPage(PageMeta page, List<Product> data) {
    }

    /** Pagination metadata: {@code totalElements} is the number of matching products. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PageMeta(Long totalElements) {
    }

    /**
     * One aggregation of a search. A {@code range} aggregation is a histogram whose {@code min} and {@code max}
     * are the exact observed bounds; a {@code terms} aggregation lists values by count.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AggregationResult(String name, String field, String type, List<AggregationBucket> buckets,
            Double min, Double max) {
    }

    /**
     * One bucket: {@code key} is the value or the lower bound; {@code missing} counts products without value;
     * {@code label} is the label of a value code in French, absent when the catalogue has none (ADR 0025, section 10).
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AggregationBucket(String key, Double to, Long count, Boolean missing, String label) {

        /** Bucket without label. */
        public AggregationBucket(String key, Double to, Long count, Boolean missing) {
            this(key, to, count, missing, null);
        }
    }

    /** {@code GET /products/fields/filters/{verticalId}} response: filterable fields of a vertical. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FieldOptions(List<FieldMetadata> global, List<FieldMetadata> impact, List<FieldMetadata> technical) {
    }

    /** One filterable field: {@code mapping} is the index path, {@code valueType} {@code numeric} or {@code text}. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record FieldMetadata(String mapping, String title, String valueType) {
    }

    /**
     * {@code GET /category/{id}/impact-score-stats} response, measured by front-api on the products with an
     * active offer of the current methodology: {@code scoreHistogram} counts the rated products per band of
     * {@code scoreBandWidth} points, from 0.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ImpactScoreStats(Long ratedCount, List<Long> scoreHistogram, Integer scoreBandWidth,
            Double scoreMedian) {
    }

    /** {@code GET /stats/categories} response, reduced to the per vertical counts. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CategoriesStats(Map<String, VerticalStats> detailedStats) {
    }

    /** Counts of one vertical: {@code totalProducts} includes the excluded products and the ones without offer. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record VerticalStats(Long totalProducts, Long excludedProducts, Long validProducts, Long ratedProducts) {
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
            String verticalHomeDescription, String verticalHomeUrl, List<SubCategory> subCategories,
            ReservedPlaces reservedPlaces) {
    }

    /**
     * Sub-category (search-intent landing page): its page is {@code <verticalHomeUrl>/<slug>} and its listing
     * always applies {@code activatedFilters}.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SubCategory(String id, String slug, String h1Title, List<SubsetCriteria> activatedFilters) {
    }

    /**
     * One criterion of a sub-category: {@code operator} is {@code EQUALS}, {@code CONTAINS}, {@code LOWER_THAN},
     * {@code LOWER_THAN_OR_EQUAL}, {@code GREATER_THAN} or {@code GREATER_THAN_OR_EQUAL}; percents make it a
     * ranking percentile criterion.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record SubsetCriteria(String field, String operator, String value, Integer fromPercent, Integer toPercent) {
    }

    /**
     * Category detail from {@code GET /category/{id}}. {@code impactScoreConfig} also carries internal
     * prompts ({@code yamlPrompt}, {@code aiJsonResponse}) that are not mapped and never exposed.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CategoryDetails(String id, Boolean enabled, String verticalHomeTitle, String verticalHomeUrl,
            ImpactScoreConfig impactScoreConfig, AttributesConfig attributesConfig) {
    }

    /** Attribute configurations of a vertical, in display order. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AttributesConfig(List<AttributeConfig> configs) {
    }

    /**
     * Configuration of one attribute: localised name, unit (or display suffix), {@code filteringType}
     * ({@code NUMERIC}, {@code TEXT} or {@code BOOLEAN}), which gives its indexed sub-field, and the label of its
     * score. {@code attributeValuesOrdering} {@code MAPPED} orders its values as {@code parser.tokenMatch}
     * (reversed by {@code attributeValuesReverseOrder}); front-api returns them by count.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AttributeConfig(String key, String name, String unit, String suffix, String filteringType,
            String scoreTitle, String attributeValuesOrdering, Boolean attributeValuesReverseOrder,
            AttributeParser parser) {
    }

    /** Parser of an attribute, reduced to its ordered list of accepted values. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record AttributeParser(List<String> tokenMatch) {
    }

    /** Public part of the ImpactScore configuration of a category. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ImpactScoreConfig(Map<String, Double> criteriasPonderation, Integer methodologyVersion,
            String methodologyRevision, Double minRealWeightCoverage, List<PositionLabel> positionLabels,
            List<BrandCriterionSource> brandCriteria, String scaleRevision, String scaleDate, String lowValueRule,
            List<CriterionScale> criteria) {

        /** A configuration without the frozen scale of methodology version 3. */
        public ImpactScoreConfig(Map<String, Double> criteriasPonderation, Integer methodologyVersion,
                String methodologyRevision, Double minRealWeightCoverage, List<PositionLabel> positionLabels,
                List<BrandCriterionSource> brandCriteria) {
            this(criteriasPonderation, methodologyVersion, methodologyRevision, minRealWeightCoverage, positionLabels,
                    brandCriteria, null, null, null, null);
        }
    }

    /**
     * A weighted criterion of a category in methodology version 3 (front-api {@code ImpactScoreCriterionConfigDto},
     * GOU-5825): why it has its weight, and the frozen scale its scores are computed with. {@code scaleType} is
     * {@code bounds} ({@code worstValue} is worth 0, {@code bestValue} 5) or {@code grades}; {@code lowValue} is the
     * score out of 5 counted for an unknown value. A brand criterion ({@code type} {@code brand}) has no scale.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record CriterionScale(String criterion, Double weight, String type, String reason, List<WeightSource> sources,
            String scaleType, Double worstValue, Double bestValue, List<Grade> grades, Double lowValue) {
    }

    /** Source of the reason of a weight. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record WeightSource(String title, String url) {
    }

    /** Score out of 5 of one class of a criterion rated by class. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Grade(String grade, Double relativeValue) {
    }

    /**
     * First places reserved to the products whose criteria are filled in enough (front-api
     * {@code ImpactScoreReservedPlacesDto}, GOU-5744); absent from front-api's answer while a category has none.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record ReservedPlaces(int places, double minRealWeightCoverage) {
    }

    /**
     * Active brand criterion of a category (front-api {@code ImpactScoreBrandSourceDto}, GOU-4438): its source and
     * edition; absent from front-api's answer while no brand criterion is active.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record BrandCriterionSource(String criterion, String source, String edition, String publishedAt,
            String url) {
    }

    /** Position label threshold of the ImpactScore V2. */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record PositionLabel(String level, Double minBetterThan) {
    }

    /** Body of {@code POST /products}. */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record ProductSearchRequest(SortRequest sort, AggregationRequest aggs, FilterRequest filters) {

        /**
         * @param sort    sort clauses, possibly {@code null}
         * @param filters filter clauses, possibly {@code null}
         */
        public ProductSearchRequest(SortRequest sort, FilterRequest filters) {
            this(sort, null, filters);
        }
    }

    /** Aggregations of a search (front-api honours at most 20 and skips those without name). */
    public record AggregationRequest(List<Agg> aggs) {
    }

    /**
     * One aggregation: {@code terms} with {@code buckets} values, or {@code range} (histogram of {@code step},
     * between {@code min} and {@code max}, with the exact observed bounds). A range aggregation must always carry a
     * {@code step}: without it front-api uses an interval of 1.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Agg(String name, String field, String type, Double min, Double max, Integer buckets, Double step) {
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

    /**
     * One filter clause: {@code term} or {@code contains} with terms, {@code range} with min/max (inclusive unless
     * {@code minExclusive} / {@code maxExclusive}), or {@code rankingPercentile} with percents in min/max.
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Filter(String field, String operator, List<String> terms, Double min, Double max,
            Boolean minExclusive, Boolean maxExclusive) {

        /**
         * @param field    index path
         * @param operator {@code term}, {@code contains}, {@code range} or {@code rankingPercentile}
         * @param terms    accepted values, possibly {@code null}
         * @param min      inclusive lower bound, possibly {@code null}
         * @param max      inclusive upper bound, possibly {@code null}
         */
        public Filter(String field, String operator, List<String> terms, Double min, Double max) {
            this(field, operator, terms, min, max, null, null);
        }
    }
}
