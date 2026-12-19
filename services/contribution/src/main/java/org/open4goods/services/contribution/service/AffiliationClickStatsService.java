package org.open4goods.services.contribution.service;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.AffiliationClickStats;
import org.open4goods.services.contribution.model.AffiliationClickStats.ClickCounts;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayBreakdown;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayClicks;
import org.open4goods.services.contribution.model.AffiliationClickStats.MerchantClicks;
import org.open4goods.services.contribution.model.AffiliationClickStats.OriginClicks;
import org.open4goods.services.contribution.model.AffiliationNetwork;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregations;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

import co.elastic.clients.elasticsearch._types.FieldValue;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregate;
import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.CalendarInterval;
import co.elastic.clients.elasticsearch._types.aggregations.DateHistogramBucket;
import co.elastic.clients.elasticsearch._types.aggregations.FilterAggregate;
import co.elastic.clients.elasticsearch._types.aggregations.MultiTermLookup;
import co.elastic.clients.elasticsearch._types.aggregations.MultiTermsBucket;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;

/**
 * Reads the outbound affiliation clicks ({@code affiliation-clicks} index) with a single aggregation request: no
 * document is fetched. Shared so that the reader (api) and the writer (front-api, {@link AffiliationClick}) use the
 * same contract.
 * <p>
 * Failures (Elasticsearch unreachable, missing index...) are propagated: the caller decides how to report them, and
 * must never turn them into zero.
 */
public class AffiliationClickStatsService {

    /** Number of rows of the top merchants. */
    public static final int TOP_MERCHANTS = 20;
    /** Number of rows of the top origins. */
    public static final int TOP_ORIGINS = 50;
    /** Largest number of (merchant, network) pairs read by {@link #countByMerchant(long, long)}. */
    public static final int MAX_MERCHANT_PAIRS = 5000;
    /** Largest number of origins read by {@link #countByOrigin(long, long)}. */
    public static final int MAX_ORIGINS = 5000;
    /** Number of click ids per request of {@link #findByIds}. */
    public static final int IDS_BATCH = 500;

    private static final String AGG_NETWORKS = "networks";
    private static final String AGG_SHORT = "short";
    private static final String AGG_TOP = "top";
    private static final String AGG_CONTENT = "content";
    private static final String AGG_NO_CONTENT = "no_content";
    private static final String AGG_ORIGIN = "origin";
    private static final String AGG_DAYS = "days";
    private static final String EPOCH_MILLIS = "epoch_millis";

    private final ElasticsearchOperations elasticsearchOperations;

    public AffiliationClickStatsService(ElasticsearchOperations elasticsearchOperations) {
        this.elasticsearchOperations = elasticsearchOperations;
    }

    /**
     * Counts the clicks of {@code [longStart, end)} and of {@code [shortStart, end)}, per network, and, over the
     * long window, the {@code topMerchants} most clicked (merchant, network) pairs and the {@code topOrigins} most
     * clicked origins.
     * <p>
     * The origin of a click is its {@code contentPath} when it has one, otherwise its {@code originPath}, otherwise
     * {@value OriginClicks#NO_ORIGIN}. It is read without script: a {@code terms} aggregation on {@code contentPath},
     * and a {@code terms} aggregation on {@code originPath} ({@code missing} = {@value OriginClicks#NO_ORIGIN})
     * restricted to the clicks without {@code contentPath}. Both sets of clicks are disjoint, so their merged top is
     * exact; an origin present in both (a {@code /blog/} page as {@code originPath} of a click without
     * {@code contentPath}) is summed. On an index whose mapping does not hold {@code contentPath} yet, every click
     * counts by its {@code originPath}.
     *
     * @param longStart    start of the long window, epoch milliseconds, inclusive
     * @param shortStart   start of the short window, epoch milliseconds, inclusive ({@code >= longStart})
     * @param end          end of both windows, epoch milliseconds, exclusive
     * @param topMerchants number of top merchant rows
     * @param topOrigins   number of top origin rows
     * @return the aggregated clicks
     * @throws RuntimeException when Elasticsearch cannot answer (unreachable, missing index...)
     */
    public AffiliationClickStats read(long longStart, long shortStart, long end, int topMerchants, int topOrigins) {
        NativeQuery query = NativeQuery.builder()
                .withQuery(tsRange(longStart, end))
                .withAggregation(AGG_NETWORKS, networksAggregation())
                .withAggregation(AGG_SHORT, Aggregation.of(a -> a.filter(tsRange(shortStart, end))
                        .aggregations(AGG_NETWORKS, networksAggregation())))
                .withAggregation(AGG_TOP, Aggregation.of(a -> a.multiTerms(m -> m
                        .terms(MultiTermLookup.of(t -> t.field(AffiliationClick.FIELD_MERCHANT)),
                                MultiTermLookup.of(t -> t.field(AffiliationClick.FIELD_NETWORK)))
                        .size(topMerchants))))
                .withAggregation(AGG_CONTENT, contentAggregation(topOrigins))
                .withAggregation(AGG_NO_CONTENT, noContentAggregation(topOrigins))
                .withMaxResults(0)
                .withTrackTotalHits(true)
                .build();

        SearchHits<AffiliationClick> hits = elasticsearchOperations.search(query, AffiliationClick.class,
                IndexCoordinates.of(AffiliationClick.INDEX_NAME));
        ElasticsearchAggregations aggregations = (ElasticsearchAggregations) hits.getAggregations();
        if (aggregations == null) {
            throw new IllegalStateException("Elasticsearch returned no aggregation for " + AffiliationClick.INDEX_NAME);
        }

        FilterAggregate shortWindow = aggregate(aggregations, AGG_SHORT).filter();
        List<MerchantClicks> top = new ArrayList<>();
        for (MultiTermsBucket bucket : aggregate(aggregations, AGG_TOP).multiTerms().buckets().array()) {
            List<FieldValue> key = bucket.key();
            top.add(new MerchantClicks(key.get(0).stringValue(), key.get(1).stringValue(), bucket.docCount()));
        }
        return new AffiliationClickStats(
                perNetwork(shortWindow.aggregations().get(AGG_NETWORKS)),
                perNetwork(aggregate(aggregations, AGG_NETWORKS)),
                shortWindow.docCount(),
                hits.getTotalHits(),
                List.copyOf(top),
                topOrigins(aggregate(aggregations, AGG_CONTENT),
                        aggregate(aggregations, AGG_NO_CONTENT).filter().aggregations().get(AGG_ORIGIN), topOrigins));
    }

    /**
     * Counts the clicks of {@code [start, end)}, per network and in total, with a single aggregation request.
     *
     * @param start start of the window, epoch milliseconds, inclusive
     * @param end   end of the window, epoch milliseconds, exclusive
     * @return the clicks of the window
     * @throws RuntimeException when Elasticsearch cannot answer (unreachable, missing index...)
     */
    public ClickCounts count(long start, long end) {
        NativeQuery query = NativeQuery.builder()
                .withQuery(tsRange(start, end))
                .withAggregation(AGG_NETWORKS, networksAggregation())
                .withMaxResults(0)
                .withTrackTotalHits(true)
                .build();
        SearchHits<AffiliationClick> hits = elasticsearchOperations.search(query, AffiliationClick.class,
                IndexCoordinates.of(AffiliationClick.INDEX_NAME));
        ElasticsearchAggregations aggregations = (ElasticsearchAggregations) hits.getAggregations();
        if (aggregations == null) {
            throw new IllegalStateException("Elasticsearch returned no aggregation for " + AffiliationClick.INDEX_NAME);
        }
        return new ClickCounts(perNetwork(aggregate(aggregations, AGG_NETWORKS)), hits.getTotalHits());
    }

    /**
     * Counts the clicks of each day of {@code [first, last]}, per network and in total, with a single
     * {@code date_histogram} request whose days are those of {@code zone} (a day lasts 23 or 25 hours when the clock
     * changes).
     *
     * @param first first day, inclusive
     * @param last  last day, inclusive
     * @param zone  time zone of the days
     * @return one entry per day, in order, a day without click counting {@code 0}
     * @throws RuntimeException when Elasticsearch cannot answer (unreachable, missing index...)
     */
    public List<DayClicks> countByDay(LocalDate first, LocalDate last, ZoneId zone) {
        NativeQuery query = NativeQuery.builder()
                .withQuery(tsRange(first.atStartOfDay(zone).toInstant().toEpochMilli(),
                        last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()))
                .withAggregation(AGG_DAYS, Aggregation.of(a -> a
                        .dateHistogram(h -> h.field(AffiliationClick.FIELD_TS).calendarInterval(CalendarInterval.Day)
                                .timeZone(zone.getId()).format("yyyy-MM-dd"))
                        .aggregations(AGG_NETWORKS, networksAggregation())))
                .withMaxResults(0)
                .build();
        SearchHits<AffiliationClick> hits = elasticsearchOperations.search(query, AffiliationClick.class,
                IndexCoordinates.of(AffiliationClick.INDEX_NAME));
        ElasticsearchAggregations aggregations = (ElasticsearchAggregations) hits.getAggregations();
        if (aggregations == null) {
            throw new IllegalStateException("Elasticsearch returned no aggregation for " + AffiliationClick.INDEX_NAME);
        }
        Map<LocalDate, DayClicks> byDay = new LinkedHashMap<>();
        for (DateHistogramBucket bucket : aggregate(aggregations, AGG_DAYS).dateHistogram().buckets().array()) {
            LocalDate day = LocalDate.parse(bucket.keyAsString());
            byDay.put(day, new DayClicks(day, perNetwork(bucket.aggregations().get(AGG_NETWORKS)), bucket.docCount()));
        }
        List<DayClicks> days = new ArrayList<>();
        for (LocalDate day = first; !day.isAfter(last); day = day.plusDays(1)) {
            days.add(byDay.getOrDefault(day, new DayClicks(day, perNetwork(null), 0)));
        }
        return List.copyOf(days);
    }

    /**
     * Counts the clicks of {@code [start, end)} per (merchant, network) pair, every pair, with a single aggregation
     * request.
     *
     * @param start start of the window, epoch milliseconds, inclusive
     * @param end   end of the window, epoch milliseconds, exclusive
     * @return the clicks of each pair, most clicked first
     * @throws IllegalStateException when there are more than {@value #MAX_MERCHANT_PAIRS} pairs (never truncated)
     * @throws RuntimeException      when Elasticsearch cannot answer (unreachable, missing index...)
     */
    public List<MerchantClicks> countByMerchant(long start, long end) {
        NativeQuery query = NativeQuery.builder()
                .withQuery(tsRange(start, end))
                .withAggregation(AGG_TOP, merchantsAggregation())
                .withMaxResults(0)
                .build();
        SearchHits<AffiliationClick> hits = elasticsearchOperations.search(query, AffiliationClick.class,
                IndexCoordinates.of(AffiliationClick.INDEX_NAME));
        ElasticsearchAggregations aggregations = (ElasticsearchAggregations) hits.getAggregations();
        if (aggregations == null) {
            throw new IllegalStateException("Elasticsearch returned no aggregation for " + AffiliationClick.INDEX_NAME);
        }
        return allMerchants(aggregate(aggregations, AGG_TOP));
    }

    /**
     * Counts the clicks of each day of {@code [first, last]} per (merchant, network) pair and per origin (the rule of
     * {@link #countByOrigin(long, long)}), every pair and every origin, with a single {@code date_histogram} request
     * whose days are those of {@code zone}.
     *
     * @param first first day, inclusive
     * @param last  last day, inclusive
     * @param zone  time zone of the days
     * @return the days with at least one click, in order
     * @throws IllegalStateException when a day has more than {@value #MAX_MERCHANT_PAIRS} pairs or {@value #MAX_ORIGINS}
     *                               origins (never truncated)
     * @throws RuntimeException      when Elasticsearch cannot answer (unreachable, missing index...)
     */
    public List<DayBreakdown> breakdownByDay(LocalDate first, LocalDate last, ZoneId zone) {
        NativeQuery query = NativeQuery.builder()
                .withQuery(tsRange(first.atStartOfDay(zone).toInstant().toEpochMilli(),
                        last.plusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()))
                .withAggregation(AGG_DAYS, Aggregation.of(a -> a
                        .dateHistogram(h -> h.field(AffiliationClick.FIELD_TS).calendarInterval(CalendarInterval.Day)
                                .timeZone(zone.getId()).format("yyyy-MM-dd"))
                        .aggregations(AGG_TOP, merchantsAggregation())
                        .aggregations(AGG_CONTENT, contentAggregation(MAX_ORIGINS))
                        .aggregations(AGG_NO_CONTENT, noContentAggregation(MAX_ORIGINS))))
                .withMaxResults(0)
                .build();
        SearchHits<AffiliationClick> hits = elasticsearchOperations.search(query, AffiliationClick.class,
                IndexCoordinates.of(AffiliationClick.INDEX_NAME));
        ElasticsearchAggregations aggregations = (ElasticsearchAggregations) hits.getAggregations();
        if (aggregations == null) {
            throw new IllegalStateException("Elasticsearch returned no aggregation for " + AffiliationClick.INDEX_NAME);
        }
        List<DayBreakdown> days = new ArrayList<>();
        for (DateHistogramBucket bucket : aggregate(aggregations, AGG_DAYS).dateHistogram().buckets().array()) {
            if (bucket.docCount() > 0) {
                Map<String, Aggregate> sub = bucket.aggregations();
                days.add(new DayBreakdown(LocalDate.parse(bucket.keyAsString()), allMerchants(sub.get(AGG_TOP)),
                        allOrigins(sub.get(AGG_CONTENT), sub.get(AGG_NO_CONTENT).filter().aggregations().get(AGG_ORIGIN))));
            }
        }
        return List.copyOf(days);
    }

    /**
     * Counts the clicks of {@code [start, end)} per origin (the {@code contentPath} of the click, otherwise its
     * {@code originPath}, otherwise {@value OriginClicks#NO_ORIGIN}), every origin, with a single aggregation request.
     *
     * @param start start of the window, epoch milliseconds, inclusive
     * @param end   end of the window, epoch milliseconds, exclusive
     * @return the clicks of each origin, most clicked first
     * @throws IllegalStateException when there are more than {@value #MAX_ORIGINS} origins (never truncated)
     * @throws RuntimeException      when Elasticsearch cannot answer (unreachable, missing index...)
     */
    public List<OriginClicks> countByOrigin(long start, long end) {
        NativeQuery query = NativeQuery.builder()
                .withQuery(tsRange(start, end))
                .withAggregation(AGG_CONTENT, contentAggregation(MAX_ORIGINS))
                .withAggregation(AGG_NO_CONTENT, noContentAggregation(MAX_ORIGINS))
                .withMaxResults(0)
                .build();
        SearchHits<AffiliationClick> hits = elasticsearchOperations.search(query, AffiliationClick.class,
                IndexCoordinates.of(AffiliationClick.INDEX_NAME));
        ElasticsearchAggregations aggregations = (ElasticsearchAggregations) hits.getAggregations();
        if (aggregations == null) {
            throw new IllegalStateException("Elasticsearch returned no aggregation for " + AffiliationClick.INDEX_NAME);
        }
        return allOrigins(aggregate(aggregations, AGG_CONTENT),
                aggregate(aggregations, AGG_NO_CONTENT).filter().aggregations().get(AGG_ORIGIN));
    }

    /** Every (merchant, network) pair, at most {@value #MAX_MERCHANT_PAIRS}. */
    private static Aggregation merchantsAggregation() {
        return Aggregation.of(a -> a.multiTerms(m -> m
                .terms(MultiTermLookup.of(t -> t.field(AffiliationClick.FIELD_MERCHANT)),
                        MultiTermLookup.of(t -> t.field(AffiliationClick.FIELD_NETWORK)))
                .size(MAX_MERCHANT_PAIRS)));
    }

    /** Clicks per {@code contentPath}. */
    private static Aggregation contentAggregation(int size) {
        return Aggregation.of(a -> a.terms(t -> t.field(AffiliationClick.FIELD_CONTENT_PATH).size(size)));
    }

    /** Clicks without {@code contentPath}, per {@code originPath} ({@value OriginClicks#NO_ORIGIN} when missing). */
    private static Aggregation noContentAggregation(int size) {
        return Aggregation.of(a -> a
                .filter(f -> f.bool(b -> b.mustNot(n -> n.exists(e -> e.field(AffiliationClick.FIELD_CONTENT_PATH)))))
                .aggregations(AGG_ORIGIN, Aggregation.of(o -> o.terms(t -> t
                        .field(AffiliationClick.FIELD_ORIGIN_PATH)
                        .missing(OriginClicks.NO_ORIGIN)
                        .size(size)))));
    }

    /** Pairs of {@link #merchantsAggregation()}, most clicked first; throws rather than truncate. */
    private static List<MerchantClicks> allMerchants(Aggregate pairs) {
        var multiTerms = pairs.multiTerms();
        if (multiTerms.sumOtherDocCount() > 0) {
            throw new IllegalStateException("More than " + MAX_MERCHANT_PAIRS + " (merchant, network) pairs in "
                    + AffiliationClick.INDEX_NAME);
        }
        List<MerchantClicks> clicks = new ArrayList<>();
        for (MultiTermsBucket bucket : multiTerms.buckets().array()) {
            List<FieldValue> key = bucket.key();
            clicks.add(new MerchantClicks(key.get(0).stringValue(), key.get(1).stringValue(), bucket.docCount()));
        }
        return List.copyOf(clicks);
    }

    /** Every origin of {@link #contentAggregation} and {@link #noContentAggregation}; throws rather than truncate. */
    private static List<OriginClicks> allOrigins(Aggregate content, Aggregate origin) {
        if ((content.isSterms() && content.sterms().sumOtherDocCount() > 0)
                || (origin != null && origin.isSterms() && origin.sterms().sumOtherDocCount() > 0)) {
            throw new IllegalStateException("More than " + MAX_ORIGINS + " origins in " + AffiliationClick.INDEX_NAME);
        }
        return topOrigins(content, origin, Integer.MAX_VALUE);
    }

    /**
     * Reads clicks by id, in batches of {@value #IDS_BATCH}. An unknown id is absent from the result (never an
     * error).
     *
     * @param ids click ids (blank and duplicate ids are ignored)
     * @return the clicks found, by id
     * @throws RuntimeException when Elasticsearch cannot answer (unreachable, missing index...)
     */
    public Map<String, AffiliationClick> findByIds(java.util.Collection<String> ids) {
        List<String> distinct = ids.stream().filter(id -> id != null && !id.isBlank()).distinct().toList();
        Map<String, AffiliationClick> found = new LinkedHashMap<>();
        for (int from = 0; from < distinct.size(); from += IDS_BATCH) {
            List<String> batch = distinct.subList(from, Math.min(from + IDS_BATCH, distinct.size()));
            NativeQuery query = NativeQuery.builder()
                    .withQuery(Query.of(q -> q.ids(i -> i.values(batch))))
                    .withMaxResults(batch.size())
                    .build();
            SearchHits<AffiliationClick> hits = elasticsearchOperations.search(query, AffiliationClick.class,
                    IndexCoordinates.of(AffiliationClick.INDEX_NAME));
            hits.forEach(hit -> found.put(hit.getContent().getId(), hit.getContent()));
        }
        return Collections.unmodifiableMap(found);
    }

    /**
     * Merges the {@code contentPath} and {@code originPath} buckets: most clicked first, ties ordered by origin,
     * at most {@code size} rows.
     */
    private static List<OriginClicks> topOrigins(Aggregate content, Aggregate origin, int size) {
        if (origin == null) {
            throw new IllegalStateException("Missing aggregation '" + AGG_ORIGIN + "' on " + AffiliationClick.INDEX_NAME);
        }
        Map<String, Long> counts = new LinkedHashMap<>();
        for (Aggregate terms : List.of(content, origin)) {
            if (terms.isUmterms()) {
                // Field not mapped yet (index not updated since GOU-1828): no click carries it.
                continue;
            }
            for (StringTermsBucket bucket : terms.sterms().buckets().array()) {
                counts.merge(bucket.key().stringValue(), bucket.docCount(), Long::sum);
            }
        }
        return counts.entrySet().stream()
                .map(entry -> new OriginClicks(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparingLong(OriginClicks::clicks).reversed()
                        .thenComparing(OriginClicks::origin))
                .limit(size)
                .toList();
    }

    private static Query tsRange(long start, long end) {
        return Query.of(q -> q.range(r -> r.date(d -> d.field(AffiliationClick.FIELD_TS)
                .gte(String.valueOf(start))
                .lt(String.valueOf(end))
                .format(EPOCH_MILLIS))));
    }

    private static Aggregation networksAggregation() {
        return Aggregation.of(a -> a.terms(t -> t.field(AffiliationClick.FIELD_NETWORK)
                .size(AffiliationNetwork.values().length + 1)));
    }

    private static Aggregate aggregate(ElasticsearchAggregations aggregations, String name) {
        var aggregation = aggregations.get(name);
        if (aggregation == null) {
            throw new IllegalStateException("Missing aggregation '" + name + "' on " + AffiliationClick.INDEX_NAME);
        }
        return aggregation.aggregation().getAggregate();
    }

    /**
     * Clicks per network key, every known network present (0 when it has no bucket, or when {@code terms} is
     * {@code null}).
     */
    private static Map<String, Long> perNetwork(Aggregate terms) {
        Map<String, Long> counts = new LinkedHashMap<>();
        for (AffiliationNetwork network : AffiliationNetwork.values()) {
            counts.put(network.key(), 0L);
        }
        for (StringTermsBucket bucket : terms == null ? List.<StringTermsBucket>of() : terms.sterms().buckets().array()) {
            String key = bucket.key().stringValue();
            if (counts.containsKey(key)) {
                counts.put(key, bucket.docCount());
            }
        }
        return Collections.unmodifiableMap(counts);
    }
}
