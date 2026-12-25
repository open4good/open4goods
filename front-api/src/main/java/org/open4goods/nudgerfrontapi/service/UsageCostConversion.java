package org.open4goods.nudgerfrontapi.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.dto.search.AggregationBucketDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.AggType;
import org.open4goods.nudgerfrontapi.dto.search.AggregationResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterGroup;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;

/**
 * Converts the bounds of a search on {@code USAGE_COST_YEAR} between the market of an edition and the index, which holds
 * the cost at the French electricity price (GOU-5238). The cost is proportional to that price, so a sort needs nothing.
 *
 * @param factor factor from the indexed cost to the cost of the market; 1 leaves every request and response as is
 */
record UsageCostConversion(double factor) {

    /** Indexed field of the usage cost. */
    static final String FIELD = "attributes.indexed." + ProductFactualSummaryService.USAGE_COST_ATTRIBUTE
            + ".numericValue";

    /**
     * @param config  vertical of the search, may be {@code null}
     * @param edition edition of the request
     * @return the conversion; none for France, without vertical, or when the price of the market is unknown (the field is
     *         then not offered, see {@link SearchService#resolveVerticalFields})
     */
    static UsageCostConversion of(VerticalConfig config, Edition edition) {
        Double factor = config == null ? null : config.usageCostFactor(Edition.orDefault(edition).market());
        return new UsageCostConversion(factor == null ? 1.0 : factor);
    }

    FilterRequestDto toIndexed(FilterRequestDto request) {
        if (factor == 1.0 || request == null) {
            return request;
        }
        return new FilterRequestDto(filters(request.filters()), request.filterGroups() == null ? null
                : request.filterGroups().stream().map(group -> group == null ? null
                        : new FilterGroup(filters(group.must()), filters(group.should()))).toList());
    }

    AggregationRequestDto toIndexed(AggregationRequestDto request) {
        if (factor == 1.0 || request == null || request.aggs() == null) {
            return request;
        }
        return new AggregationRequestDto(request.aggs().stream()
                .map(agg -> agg == null || agg.type() != AggType.range || !FIELD.equals(agg.field()) ? agg
                        : new Agg(agg.name(), agg.field(), agg.type(), divide(agg.min()), divide(agg.max()),
                                agg.buckets(), divide(agg.step())))
                .toList());
    }

    List<AggregationResponseDto> toMarket(List<AggregationResponseDto> aggregations) {
        if (factor == 1.0 || aggregations == null) {
            return aggregations;
        }
        return aggregations.stream()
                .map(aggregation -> aggregation == null || aggregation.type() != AggType.range
                        || !FIELD.equals(aggregation.field()) ? aggregation
                                : new AggregationResponseDto(aggregation.name(), aggregation.field(),
                                        aggregation.type(), buckets(aggregation.buckets()),
                                        multiply(aggregation.min()), multiply(aggregation.max())))
                .toList();
    }

    private List<Filter> filters(List<Filter> filters) {
        return filters == null ? null : filters.stream()
                .map(filter -> filter == null || filter.operator() != FilterOperator.range
                        || !FIELD.equals(filter.field()) ? filter
                                : new Filter(filter.field(), filter.operator(), filter.terms(),
                                        cents(divide(filter.min())), cents(divide(filter.max())),
                                        filter.minExclusive(), filter.maxExclusive()))
                .toList();
    }

    private List<AggregationBucketDto> buckets(List<AggregationBucketDto> buckets) {
        return buckets == null ? null : buckets.stream()
                .map(bucket -> bucket.missing() ? bucket
                        : new AggregationBucketDto(Double.toString(multiply(Double.valueOf(bucket.key()))),
                                multiply(bucket.to()), bucket.count(), false, bucket.label()))
                .toList();
    }

    private Double divide(Double value) {
        return value == null ? null : value / factor;
    }

    private Double multiply(Double value) {
        return value == null ? null : cents(value * factor);
    }

    /** The indexed and the shown costs are both in cents: a bound taken from a shown cost finds its product again. */
    private static Double cents(Double value) {
        // Not a ternary: mixing Double and double would unbox a null bound
        if (value == null || !Double.isFinite(value)) {
            return value;
        }
        return BigDecimal.valueOf(value).setScale(2, RoundingMode.HALF_UP).doubleValue();
    }
}
