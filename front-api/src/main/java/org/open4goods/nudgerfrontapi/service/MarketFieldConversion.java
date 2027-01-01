package org.open4goods.nudgerfrontapi.service;

import java.util.List;

import org.open4goods.model.localization.Market;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg;
import org.open4goods.nudgerfrontapi.dto.search.AggregationResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterGroup;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;

/**
 * Converts the price fields of a search between their public names, those of the French market
 * ({@code price.minPrice.price}, {@code offersCount}…), and the fields of the market of the edition in the index
 * ({@link MarketPriceFields#path}, ADR 0025 section 4). The site keeps the same names on every edition.
 *
 * With an {@link OffersView}, the sort and the aggregations read its runtime fields; the filters keep the indexed
 * fields, which it turns into clauses.
 *
 * @param market market of the edition
 * @param view   view of the list, {@code null} without one; France without view leaves every request and response as is
 */
record MarketFieldConversion(Market market, OffersView view) {

    MarketFieldConversion(Market market) {
        this(market, null);
    }

    private boolean unchanged() {
        return market == Market.FR && view == null;
    }

    FilterRequestDto toIndexed(FilterRequestDto request) {
        if (market == Market.FR || request == null) {
            return request;
        }
        return new FilterRequestDto(filters(request.filters()), request.filterGroups() == null ? null
                : request.filterGroups().stream().map(group -> group == null ? null
                        : new FilterGroup(filters(group.must()), filters(group.should()))).toList());
    }

    AggregationRequestDto toIndexed(AggregationRequestDto request) {
        if (unchanged() || request == null || request.aggs() == null) {
            return request;
        }
        return new AggregationRequestDto(request.aggs().stream()
                .map(agg -> agg == null ? null
                        : new Agg(agg.name(), computedPath(agg.field()), agg.type(), agg.min(), agg.max(), agg.buckets(),
                                agg.step()))
                .toList());
    }

    Pageable toIndexed(Pageable pageable) {
        if (unchanged() || pageable == null || pageable.isUnpaged() || pageable.getSort().isUnsorted()) {
            return pageable;
        }
        return PageRequest.of(pageable.getPageNumber(), pageable.getPageSize(), Sort.by(pageable.getSort().stream()
                .map(order -> order.withProperty(computedPath(order.getProperty()))).toList()));
    }

    /** Gives the results of the aggregations the field names of the request. */
    List<AggregationResponseDto> toPublic(List<AggregationResponseDto> aggregations, AggregationRequestDto request) {
        if (unchanged() || request == null || request.aggs() == null) {
            return aggregations;
        }
        return aggregations.stream()
                .map(result -> request.aggs().stream()
                        .filter(agg -> agg != null && agg.field() != null && agg.type() == result.type()
                                && computedPath(agg.field()).equals(result.field()))
                        .findFirst()
                        .map(agg -> new AggregationResponseDto(result.name(), agg.field(), result.type(),
                                result.buckets(), result.min(), result.max()))
                        .orElse(result))
                .toList();
    }

    private List<Filter> filters(List<Filter> filters) {
        return filters == null ? null : filters.stream()
                .map(filter -> filter == null ? null
                        : new Filter(path(filter.field()), filter.operator(), filter.terms(), filter.min(),
                                filter.max(), filter.minExclusive(), filter.maxExclusive()))
                .toList();
    }

    /** @return whether a field of an aggregation given by {@link #toIndexed} holds the conditions of the offers */
    boolean isConditions(String indexedField) {
        return computedPath(MarketPriceFields.CONDITIONS).equals(indexedField);
    }

    /** Field of a sort or of an aggregation. */
    private String computedPath(String field) {
        return view == null || field == null ? path(field) : view.computedName(path(field));
    }

    private String path(String field) {
        return field == null ? null : MarketPriceFields.path(market, field.trim());
    }
}
