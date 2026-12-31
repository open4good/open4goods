package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import org.open4goods.model.localization.Market;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.product.VariantLines;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.data.elasticsearch.core.query.RuntimeField;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Elasticsearch side of the joined view of the same product (ADR 0027, GOU-5504): a list reads the offers of a page
 * and those copied from its twins ({@code modelGroup.twins}) as one set, like the page and the card
 * ({@link OfferFreshnessService#freshPrices(org.open4goods.model.product.Product, Market, boolean)}).
 *
 * <p>The filters are plain clauses. The sort and the aggregations need one value per page: runtime fields, only for the
 * index of one vertical, never the global index.</p>
 *
 * <p>The offers of the twins count while the best one is fresh. The indexed values of the page itself then count only
 * while its own best offer is fresh: a master page whose offers expired keeps its last price and count in the index.
 * Without twins, the values of the page count as before.</p>
 *
 * <p>A page moved to another vertical since the batch ignores its twins. {@code modelGroup.vertical} is not searchable:
 * the clauses read {@code duplicateGroup.vertical}, which the batch writes with it, from the same vertical. The exact
 * duplicates of a line (ADR 0031) have no duplicate group: the clauses read the start of their {@code lineKey}.</p>
 *
 * @param market     market of the edition
 * @param freshSince oldest timestamp of a fresh offer
 * @param now        current instant: a best offer whose {@code expiresAt} is after it is fresh too (GOU-5705)
 * @param verticals  verticals whose pages show the offers of their twins
 * @param scoped     whether the query already holds one of these verticals; otherwise each clause checks the vertical
 * @param lineVerticals those of {@code verticals} whose twins are the exact duplicates of a line (GOU-5763)
 */
record JoinedOffersQuery(Market market, long freshSince, long now, List<String> verticals, boolean scoped,
        List<String> lineVerticals)
        implements OffersView {

    /** Runtime fields, under the name of the field they replace. */
    private static final Map<String, String> RUNTIME_NAMES = Map.of(
            MarketPriceFields.MIN_PRICE, "joinedPrice",
            MarketPriceFields.OFFERS_COUNT, "joinedOffersCount",
            MarketPriceFields.CONDITIONS, "joinedConditions");

    private static final String GROUP_VERTICAL = "duplicateGroup.vertical";

    private static final String LINE_KEY = "modelGroup.lineKey";

    /** Above it, a filter on the number of offers behaves as this number: one clause per number. */
    private static final int MAX_FILTERED_COUNT = 100;

    /** Opens the scripts: {@code t}, the offers of the twins count; {@code u}, the values of the page count. */
    private static final String USABLE_SCRIPT = """
            boolean t = doc[params.group].size() > 0 && doc[params.group].value == params.vertical
                && ((doc.containsKey(params.twinsSeen) && doc[params.twinsSeen].size() > 0
                    && doc[params.twinsSeen].value.toInstant().toEpochMilli() >= params.since)
                || (doc.containsKey(params.twinsExpires) && doc[params.twinsExpires].size() > 0
                    && doc[params.twinsExpires].value.toInstant().toEpochMilli() > params.now));
            boolean u = !t || (doc.containsKey(params.ownSeen) && doc[params.ownSeen].size() > 0
                && doc[params.ownSeen].value.toInstant().toEpochMilli() >= params.since)
                || (doc.containsKey(params.ownExpires) && doc[params.ownExpires].size() > 0
                    && doc[params.ownExpires].value.toInstant().toEpochMilli() > params.now);
            boolean own = u && doc.containsKey(params.own) && doc[params.own].size() > 0;
            boolean twins = t && doc.containsKey(params.twins) && doc[params.twins].size() > 0;
            """;

    /** The same for the exact duplicates of a line, whose key starts with the vertical. */
    private static final String USABLE_LINE_SCRIPT = USABLE_SCRIPT.replace("value == params.vertical",
            "value.startsWith(params.vertical)");

    private static final Map<String, RuntimeScript> RUNTIME_SCRIPTS = Map.of(
            MarketPriceFields.MIN_PRICE, new RuntimeScript("double", """
                    if (own && twins) { emit(Math.min(doc[params.own].value, doc[params.twins].value)); }
                    else if (own) { emit(doc[params.own].value); }
                    else if (twins) { emit(doc[params.twins].value); }
                    """),
            MarketPriceFields.OFFERS_COUNT, new RuntimeScript("long", """
                    if (own || twins) {
                        emit((own ? doc[params.own].value : 0L) + (twins ? doc[params.twins].value : 0L));
                    }
                    """),
            MarketPriceFields.CONDITIONS, new RuntimeScript("keyword", """
                    Set conditions = new HashSet();
                    if (own) { conditions.addAll(doc[params.own]); }
                    if (twins) { conditions.addAll(doc[params.twins]); }
                    for (def condition : conditions) { emit(condition); }
                    """));

    private record RuntimeScript(String type, String source) {
    }

    JoinedOffersQuery {
        market = Market.orDefault(market);
        verticals = List.copyOf(verticals);
        lineVerticals = List.copyOf(lineVerticals);
    }

    /**
     * Products listed for their offers or those of their twins, on one of the listing markets of the edition.
     *
     * @param ownListed the rule of a list without joined view
     */
    @Override
    public Query listed(Query ownListed) {
        List<Query> twins = OfferFreshnessService.listingMarkets(market).stream().map(this::twinsUsable).toList();
        return Query.of(q -> q.bool(b -> b.should(ownListed).should(twins).minimumShouldMatch("1")));
    }

    /** @return whether a field of the index has a joined value: the price, the number of offers or the conditions */
    @Override
    public boolean covers(String field) {
        return publicName(field) != null;
    }

    @Override
    public boolean isKeyword(String field) {
        return MarketPriceFields.CONDITIONS.equals(publicName(field));
    }

    /** Filter on the conditions of the offers: {@code clause}, {@code null} for none, on the page or on the twins. */
    @Override
    public Query keyword(String field, Function<String, Query> clause) {
        return either(publicName(field), clause);
    }

    /** Filter on a numeric field that {@link #covers} accepts, on the joined value. */
    @Override
    public Query range(String field, Bounds bounds) {
        return MarketPriceFields.OFFERS_COUNT.equals(publicName(field)) ? count(bounds) : price(bounds);
    }

    /** The lowest usable price is in the bounds: one is below the maximum, none is below the minimum. */
    private Query price(Bounds bounds) {
        Query notAbove = either(MarketPriceFields.MIN_PRICE, path -> bounds.max() == null ? exists(path)
                : Query.of(q -> q.range(r -> r.number(n -> bounds.maxExclusive() ? n.field(path).lt(bounds.max())
                        : n.field(path).lte(bounds.max())))));
        if (bounds.min() == null) {
            return notAbove;
        }
        Query below = either(MarketPriceFields.MIN_PRICE, path -> Query.of(q -> q.range(r -> r.number(
                n -> bounds.minExclusive() ? n.field(path).lte(bounds.min()) : n.field(path).lt(bounds.min())))));
        return Query.of(q -> q.bool(b -> b.filter(notAbove).mustNot(below)));
    }

    private Query count(Bounds bounds) {
        Query notBelow = bounds.min() == null ? atLeast(0)
                : atLeast(bounds.minExclusive() ? Math.floor(bounds.min()) + 1 : Math.ceil(bounds.min()));
        if (bounds.max() == null) {
            return notBelow;
        }
        Query above = atLeast(bounds.maxExclusive() ? Math.ceil(bounds.max()) : Math.floor(bounds.max()) + 1);
        return Query.of(q -> q.bool(b -> b.filter(notBelow).mustNot(above)));
    }

    /** At least {@code count} offers: every way to share them between the page and its twins. */
    private Query atLeast(double count) {
        if (count <= 0) {
            return either(MarketPriceFields.OFFERS_COUNT, JoinedOffersQuery::exists);
        }
        int minimum = (int) Math.min(count, MAX_FILTERED_COUNT);
        String own = MarketPriceFields.path(market, MarketPriceFields.OFFERS_COUNT);
        String twins = MarketPriceFields.twinsPath(market, MarketPriceFields.OFFERS_COUNT);
        List<Query> shares = new ArrayList<>();
        for (int i = 0; i <= minimum; i++) {
            List<Query> share = new ArrayList<>();
            if (i > 0) {
                share.add(ownUsable());
                share.add(minimum(own, i));
            }
            if (i < minimum) {
                share.add(twinsUsable(market));
                share.add(minimum(twins, minimum - i));
            }
            shares.add(Query.of(q -> q.bool(b -> b.filter(share))));
        }
        return Query.of(q -> q.bool(b -> b.should(shares).minimumShouldMatch("1")));
    }

    /** {@code clause} on the value of the page when it counts, or on the value of the twins when they count. */
    private Query either(String field, Function<String, Query> clause) {
        Query own = clause.apply(MarketPriceFields.path(market, field));
        Query twins = clause.apply(MarketPriceFields.twinsPath(market, field));
        if (own == null || twins == null) {
            return null;
        }
        return Query.of(q -> q.bool(b -> b
                .should(s -> s.bool(o -> o.filter(ownUsable(), own)))
                .should(s -> s.bool(t -> t.filter(twinsUsable(market), twins)))
                .minimumShouldMatch("1")));
    }

    private Query twinsUsable(Market offersMarket) {
        Query fresh = since(MarketPriceFields.twinsPath(offersMarket, MarketPriceFields.MIN_PRICE_TIMESTAMP));
        return Query.of(q -> q.bool(b -> b.filter(fresh).should(verticals.stream().map(this::linkedIn).toList())
                .minimumShouldMatch("1")));
    }

    private Query linkedIn(String vertical) {
        Query linked = lineVerticals.contains(vertical)
                ? Query.of(q -> q.prefix(p -> p.field(LINE_KEY).value(VariantLines.lineKeyPrefix(vertical))))
                : term(GROUP_VERTICAL, vertical);
        return scoped ? linked : Query.of(q -> q.bool(b -> b.filter(linked, term("vertical", vertical))));
    }

    private static Query term(String path, String value) {
        return Query.of(q -> q.term(t -> t.field(path).value(value)));
    }

    private Query ownUsable() {
        Query fresh = since(MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE_TIMESTAMP));
        return Query.of(q -> q.bool(b -> b.should(fresh).should(s -> s.bool(n -> n.mustNot(twinsUsable(market))))
                .minimumShouldMatch("1")));
    }

    /** Fresh best offer on a {@code timeStamp} path: seen since {@link #freshSince} or expiring after {@link #now}. */
    private Query since(String path) {
        return ProductRepository.validOfferQuery(path, freshSince, now);
    }

    private static Query exists(String path) {
        return Query.of(q -> q.exists(e -> e.field(path)));
    }

    private static Query minimum(String path, int count) {
        return Query.of(q -> q.range(r -> r.number(n -> n.field(path).gte((double) count))));
    }

    /**
     * @param field field of the index to sort or aggregate on
     * @return the runtime field of its joined value, or the field itself without joined value
     */
    @Override
    public String computedName(String field) {
        String name = publicName(field);
        return name == null ? field : RUNTIME_NAMES.get(name);
    }

    /**
     * @param used fields that the request sorts or aggregates on
     * @return the definition of the runtime fields among them
     */
    @Override
    public List<RuntimeField> runtimeFields(Collection<String> used) {
        String vertical = verticals.getFirst();
        boolean lines = lineVerticals.contains(vertical);
        return RUNTIME_NAMES.entrySet().stream().filter(entry -> used.contains(entry.getValue())).map(entry -> {
            RuntimeScript script = RUNTIME_SCRIPTS.get(entry.getKey());
            return new RuntimeField(entry.getValue(), script.type(),
                    (lines ? USABLE_LINE_SCRIPT : USABLE_SCRIPT) + script.source(), Map.of(
                    "since", freshSince,
                    "now", now,
                    "group", lines ? LINE_KEY : GROUP_VERTICAL,
                    "vertical", lines ? VariantLines.lineKeyPrefix(vertical) : vertical,
                    "ownSeen", MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE_TIMESTAMP),
                    "twinsSeen", MarketPriceFields.twinsPath(market, MarketPriceFields.MIN_PRICE_TIMESTAMP),
                    "ownExpires", MarketPriceFields.path(market, MarketPriceFields.MIN_PRICE_EXPIRES_AT),
                    "twinsExpires", MarketPriceFields.twinsPath(market, MarketPriceFields.MIN_PRICE_EXPIRES_AT),
                    "own", MarketPriceFields.path(market, entry.getKey()),
                    "twins", MarketPriceFields.twinsPath(market, entry.getKey())));
        }).toList();
    }

    private String publicName(String field) {
        return RUNTIME_NAMES.keySet().stream().filter(name -> MarketPriceFields.path(market, name).equals(field))
                .findFirst().orElse(null);
    }
}
