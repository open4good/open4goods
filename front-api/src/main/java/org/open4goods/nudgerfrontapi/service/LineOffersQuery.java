package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Stream;

import org.open4goods.model.localization.Market;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.VariantLines;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterGroup;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.data.elasticsearch.core.query.RuntimeField;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Elasticsearch side of a list with one entry per line (ADR 0031 section 4, GOU-5763): a line head shows the summary of
 * its line ({@code modelGroup.line}), and the other pages of the line leave the list. The price, the number of offers
 * and the conditions are read in one place, the runtime fields, by the sort, the filters and the aggregations; the card
 * applies the same rule ({@link ProductVariantsService#line}).
 *
 * <p>A bucket of the summary, new or second-hand, counts while its best offer is fresh. A page without any, because the
 * batch has not summarised it yet or its summary is out of date, keeps its own indexed values as without lines.</p>
 *
 * <p>Runtime fields exist on the index of one vertical only, a few thousand pages: never on the global index.</p>
 *
 * @param market          market of the edition
 * @param freshSince      oldest timestamp of a fresh offer
 * @param now             current instant: a best offer whose {@code expiresAt} is after it is fresh too
 * @param vertical        vertical of the list, whose variants are on
 * @param colourAttribute key of its colour attribute, {@code null} without one
 * @param bucket          bucket that the filters ask for ({@link #bucketOf}), {@code null} for both: the price and the
 *                        number of offers then leave the other one out
 */
record LineOffersQuery(Market market, long freshSince, long now, String vertical, String colourAttribute,
        ProductCondition bucket) implements OffersView {

    private static final String LINE_HEAD = "modelGroup.lineHead";
    private static final String LINE_KEY = "modelGroup.lineKey";
    private static final String LINE_COLOURS = "modelGroup.line.colors";
    private static final String LINE_PRICES = "modelGroup.line.prices.";
    private static final String NEW_PRICE = ".newPrice";
    private static final String USED_PRICE = ".usedPrice";
    private static final String SEEN = ".timeStamp";

    private static final String PRICE = "linePrice";
    private static final String COUNT = "lineOffersCount";
    private static final String CONDITIONS = "lineConditions";
    private static final String COLOURS = "lineColours";

    /** Opens the scripts: {@code n} and {@code u}, the new and the second-hand offers of the line count. */
    private static final String LINE_SCRIPT = """
            boolean filled(def doc, String path) { return doc.containsKey(path) && doc[path].size() > 0; }
            boolean fresh(def doc, def params, String offer) {
                return filled(doc, offer + '.price')
                    && ((filled(doc, offer + '.timeStamp')
                        && doc[offer + '.timeStamp'].value.toInstant().toEpochMilli() >= params.since)
                    || (filled(doc, offer + '.expiresAt')
                        && doc[offer + '.expiresAt'].value.toInstant().toEpochMilli() > params.now));
            }
            boolean head = filled(doc, params.head) && doc[params.head].value;
            boolean n = head && fresh(doc, params, params.newPrice);
            boolean u = head && fresh(doc, params, params.usedPrice);
            boolean line = n || u;
            n = n && params.bucket != 'OCCASION';
            u = u && params.bucket != 'NEW';
            """;

    private static final String PRICE_SCRIPT = """
            if (n && u) {
                emit(Math.min(doc[params.newPrice + '.price'].value, doc[params.usedPrice + '.price'].value));
            }
            else if (n) { emit(doc[params.newPrice + '.price'].value); }
            else if (u) { emit(doc[params.usedPrice + '.price'].value); }
            else if (!line && filled(doc, params.own)) { emit(doc[params.own].value); }
            """;

    private static final String COUNT_SCRIPT = """
            String newCount = params.newPrice + '.offersCount';
            String usedCount = params.usedPrice + '.offersCount';
            if (line) {
                emit((n && filled(doc, newCount) ? doc[newCount].value : 0L)
                    + (u && filled(doc, usedCount) ? doc[usedCount].value : 0L));
            }
            else if (filled(doc, params.own)) { emit(doc[params.own].value); }
            """;

    private static final String CONDITIONS_SCRIPT = """
            if (n) { emit('NEW'); }
            if (u) { emit('OCCASION'); }
            if (!line && filled(doc, params.own)) { for (def condition : doc[params.own]) { emit(condition); } }
            """;

    private static final String COLOURS_SCRIPT = """
            String path = head && filled(doc, params.colours) ? params.colours : params.own;
            if (filled(doc, path)) { for (def colour : doc[path]) { emit(colour); } }
            """;

    LineOffersQuery {
        market = Market.orDefault(market);
        Objects.requireNonNull(vertical, "vertical");
    }

    /**
     * The same view for the filters of one list.
     *
     * @param filters filters on the fields of the index, may be {@code null}
     */
    LineOffersQuery forFilters(FilterRequestDto filters) {
        return new LineOffersQuery(market, freshSince, now, vertical, colourAttribute, bucketOf(filters));
    }

    /**
     * Bucket that every product must match: a list of new offers sorts, filters and shows the new price of each line.
     *
     * @return {@link ProductCondition#NEW}, {@link ProductCondition#OCCASION}, or {@code null} for both
     */
    private ProductCondition bucketOf(FilterRequestDto filters) {
        if (filters == null) {
            return null;
        }
        Stream<Filter> alone = filters.filters() == null ? Stream.empty() : filters.filters().stream();
        Stream<Filter> grouped = filters.filterGroups() == null ? Stream.empty()
                : filters.filterGroups().stream().filter(Objects::nonNull).flatMap(LineOffersQuery::required);
        String conditions = MarketPriceFields.path(market, MarketPriceFields.CONDITIONS);
        Set<ProductCondition> buckets = new LinkedHashSet<>(List.of(ProductCondition.NEW, ProductCondition.OCCASION));
        Stream.concat(alone, grouped)
                .filter(filter -> filter != null && filter.field() != null && conditions.equals(filter.field().trim())
                        && filter.operator() == FilterOperator.term && filter.terms() != null
                        && !filter.terms().isEmpty())
                .forEach(filter -> buckets.removeIf(kept -> filter.terms().stream().filter(Objects::nonNull)
                        .noneMatch(term -> kept == ProductCondition.NEW == term.trim().equals("NEW"))));
        return buckets.size() == 1 ? buckets.iterator().next() : null;
    }

    private static Stream<Filter> required(FilterGroup group) {
        Stream<Filter> must = group.must() == null ? Stream.empty() : group.must().stream();
        return group.should() == null || group.should().size() != 1 ? must
                : Stream.concat(must, group.should().stream());
    }

    @Override
    public List<String> verticals() {
        return List.of();
    }

    /**
     * Line heads and pages alone on their line, listed for their own offers or for those of the line. Only
     * {@code lineHead: false} leaves a page out: one that the batch has not linked yet stays, and so does one moved from
     * another vertical, whose line key still starts with that one.
     */
    @Override
    public Query listed(Query ownListed) {
        List<Query> fresh = new ArrayList<>();
        for (Market listing : OfferFreshnessService.listingMarkets(market)) {
            for (String offers : List.of(NEW_PRICE, USED_PRICE)) {
                fresh.add(ProductRepository.validOfferQuery(LINE_PRICES + listing.name() + offers + SEEN, freshSince,
                        now));
            }
        }
        Query line = Query.of(q -> q.bool(b -> b.filter(lineHead(true)).should(fresh).minimumShouldMatch("1")));
        Query otherOfLine = Query.of(q -> q.bool(b -> b.filter(lineHead(false))
                .filter(f -> f.prefix(p -> p.field(LINE_KEY).value(VariantLines.lineKeyPrefix(vertical))))));
        return Query.of(q -> q.bool(b -> b.should(ownListed).should(line).minimumShouldMatch("1")
                .mustNot(otherOfLine)));
    }

    private static Query lineHead(boolean value) {
        return Query.of(q -> q.term(t -> t.field(LINE_HEAD).value(value)));
    }

    @Override
    public boolean covers(String field) {
        return !computedName(field).equals(field);
    }

    @Override
    public boolean isKeyword(String field) {
        return Set.of(CONDITIONS, COLOURS).contains(computedName(field));
    }

    @Override
    public Query keyword(String field, Function<String, Query> clause) {
        return clause.apply(computedName(field));
    }

    @Override
    public Query range(String field, Bounds bounds) {
        return Query.of(q -> q.range(r -> r.number(n -> {
            n.field(computedName(field));
            if (bounds.min() != null) {
                n = bounds.minExclusive() ? n.gt(bounds.min()) : n.gte(bounds.min());
            }
            if (bounds.max() != null) {
                n = bounds.maxExclusive() ? n.lt(bounds.max()) : n.lte(bounds.max());
            }
            return n;
        })));
    }

    @Override
    public String computedName(String field) {
        if (own(MarketPriceFields.MIN_PRICE).equals(field)) {
            return PRICE + suffix(bucket);
        }
        if (own(MarketPriceFields.OFFERS_COUNT).equals(field)) {
            return COUNT + suffix(bucket);
        }
        if (own(MarketPriceFields.CONDITIONS).equals(field)) {
            return CONDITIONS;
        }
        return field != null && field.equals(ownColour()) ? COLOURS : field;
    }

    /** Every field of the view: the filters read them too, and one that no clause reads costs nothing. */
    @Override
    public List<RuntimeField> runtimeFields(Collection<String> used) {
        List<RuntimeField> fields = new ArrayList<>();
        for (ProductCondition one : new ProductCondition[] { null, ProductCondition.NEW, ProductCondition.OCCASION }) {
            fields.add(field(PRICE + suffix(one), "double", PRICE_SCRIPT, own(MarketPriceFields.MIN_PRICE), one));
            fields.add(field(COUNT + suffix(one), "long", COUNT_SCRIPT, own(MarketPriceFields.OFFERS_COUNT), one));
        }
        fields.add(field(CONDITIONS, "keyword", CONDITIONS_SCRIPT, own(MarketPriceFields.CONDITIONS), null));
        if (colourAttribute != null) {
            fields.add(field(COLOURS, "keyword", COLOURS_SCRIPT, ownColour(), null));
        }
        return fields;
    }

    private RuntimeField field(String name, String type, String script, String own, ProductCondition only) {
        Map<String, Object> params = new HashMap<>(Map.of(
                "since", freshSince,
                "now", now,
                "head", LINE_HEAD,
                "newPrice", LINE_PRICES + market.name() + NEW_PRICE,
                "usedPrice", LINE_PRICES + market.name() + USED_PRICE,
                "colours", LINE_COLOURS,
                "own", own,
                "bucket", only == null ? "" : only.name()));
        return new RuntimeField(name, type, LINE_SCRIPT + script, params);
    }

    private String own(String field) {
        return MarketPriceFields.path(market, field);
    }

    private String ownColour() {
        return colourAttribute == null ? null : "attributes.indexed." + colourAttribute + ".value";
    }

    private static String suffix(ProductCondition bucket) {
        return bucket == null ? "" : bucket == ProductCondition.NEW ? "New" : "Used";
    }
}
