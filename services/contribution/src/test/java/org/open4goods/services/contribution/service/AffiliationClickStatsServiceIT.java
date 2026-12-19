package org.open4goods.services.contribution.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.AffiliationClickStats;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayBreakdown;
import org.open4goods.services.contribution.model.AffiliationClickStats.DayClicks;
import org.open4goods.services.contribution.model.AffiliationClickStats.MerchantClicks;
import org.open4goods.services.contribution.model.AffiliationClickStats.OriginClicks;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * Integration coverage of {@link AffiliationClickStatsService} against a real Elasticsearch: the
 * {@link AffiliationClick} mapping (keyword fields, epoch-millis date), window bounds, per-network counts, top
 * merchants, top origins, and failure on a missing index (never zero).
 */
@Testcontainers
class AffiliationClickStatsServiceIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;

    private static final Instant END = Instant.parse("2026-10-21T22:00:00Z");
    private static final long LONG_START = END.minus(Duration.ofDays(28)).toEpochMilli();
    private static final long SHORT_START = END.minus(Duration.ofDays(7)).toEpochMilli();

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        operations = new ElasticsearchTemplate(client);
    }

    @AfterEach
    void cleanUp() {
        operations.indexOps(AffiliationClick.class).delete();
    }

    private static void createIndex() {
        IndexOperations indexOps = operations.indexOps(AffiliationClick.class);
        indexOps.createWithMapping();
    }

    private static AffiliationClick click(String merchant, String url, Instant ts) {
        return AffiliationClick.of(merchant, url, "0123456789012", "/fours/foo", ts.toEpochMilli());
    }

    @Test
    void mapping_indexesEveryFieldAsKeywordAndTsAsDate() {
        createIndex();

        Map<String, Object> mapping = operations.indexOps(AffiliationClick.class).getMapping();

        @SuppressWarnings("unchecked")
        Map<String, Map<String, Object>> properties = (Map<String, Map<String, Object>>) mapping.get("properties");
        assertThat(properties.get("ts")).containsEntry("type", "date");
        for (String field : List.of("network", "merchant", "gtin", "originPath", "contentPath", "targetHost")) {
            assertThat(properties.get(field)).as(field).containsEntry("type", "keyword").doesNotContainKey("index");
        }
        assertThat(properties).doesNotContainKeys("ip", "ua", "url");
    }

    @Test
    void read_countsPerNetworkAndWindowAndRanksMerchants() {
        createIndex();
        List<AffiliationClick> clicks = new ArrayList<>();
        Instant inShort = END.minus(Duration.ofDays(2));
        Instant inLongOnly = END.minus(Duration.ofDays(20));
        // Short window: awin x3 (darty x2, fnac x1), effiliation x1, other x1.
        clicks.add(click("darty.com", "https://www.awin1.com/cread.php?a=1", inShort));
        clicks.add(click("darty.com", "https://www.awin1.com/cread.php?a=2", inShort));
        clicks.add(click("fnac.com", "https://www.awin1.com/cread.php?a=3", inShort));
        clicks.add(click("boulanger.com", "https://track.effiliation.com/servlet/effi.redir", inShort));
        clicks.add(click("shop.example", "https://shop.example/p/1", inShort));
        // Long window only: darty awin x1, effinity x2.
        clicks.add(click("darty.com", "https://www.awin1.com/cread.php?a=4", inLongOnly));
        clicks.add(click("boulanger.com", "https://track.effinity.fr/r", inLongOnly));
        clicks.add(click("boulanger.com", "https://track.effinity.fr/r", inLongOnly));
        // Bounds: exactly at the start of the long window (counted), at the end (excluded), before (excluded).
        clicks.add(click("edge.example", "https://edge.example/", Instant.ofEpochMilli(LONG_START)));
        clicks.add(click("future.example", "https://www.awin1.com/future", END));
        clicks.add(click("old.example", "https://www.awin1.com/old", Instant.ofEpochMilli(LONG_START - 1)));
        operations.save(clicks);
        operations.indexOps(AffiliationClick.class).refresh();

        AffiliationClickStats stats = new AffiliationClickStatsService(operations)
                .read(LONG_START, SHORT_START, END.toEpochMilli(), 20, 50);

        assertThat(stats.clicksShort()).containsExactlyInAnyOrderEntriesOf(
                Map.of("awin", 3L, "effiliation", 1L, "kwanko", 0L, "tradetracker", 0L, "materielnet", 0L, "amazon", 0L, "other", 1L));
        assertThat(stats.totalShort()).isEqualTo(5);
        assertThat(stats.clicksLong()).containsExactlyInAnyOrderEntriesOf(
                Map.of("awin", 4L, "effiliation", 3L, "kwanko", 0L, "tradetracker", 0L, "materielnet", 0L, "amazon", 0L, "other", 2L));
        assertThat(stats.totalLong()).isEqualTo(9);
        // Most clicked first, ties ordered by key.
        assertThat(stats.topMerchantsLong()).containsExactly(
                new MerchantClicks("boulanger.com", "effiliation", 3),
                new MerchantClicks("darty.com", "awin", 3),
                new MerchantClicks("edge.example", "other", 1),
                new MerchantClicks("fnac.com", "awin", 1),
                new MerchantClicks("shop.example", "other", 1));
    }

    @Test
    void read_reportsZeroForANetworkWithoutClick() {
        createIndex();
        operations.save(click("shop.example", "https://shop.example/p/1", END.minus(Duration.ofDays(1))));
        operations.indexOps(AffiliationClick.class).refresh();

        AffiliationClickStats stats = new AffiliationClickStatsService(operations)
                .read(LONG_START, SHORT_START, END.toEpochMilli(), 1, 50);

        assertThat(stats.clicksLong()).containsExactlyInAnyOrderEntriesOf(
                Map.of("awin", 0L, "effiliation", 0L, "kwanko", 0L, "tradetracker", 0L, "materielnet", 0L, "amazon", 0L, "other", 1L));
        assertThat(stats.topMerchantsLong()).containsExactly(new MerchantClicks("shop.example", "other", 1));
    }

    private static AffiliationClick originClick(String originPath, String contentPath, Instant ts) {
        return AffiliationClick.of("darty.com", "https://www.awin1.com/cread.php", null, originPath, contentPath,
                ts.toEpochMilli());
    }

    @Test
    void read_ranksOriginsByContentPathThenOriginPath() {
        createIndex();
        Instant in = END.minus(Duration.ofDays(3));
        List<AffiliationClick> clicks = new ArrayList<>();
        // contentPath wins over originPath.
        clicks.add(originClick("/fours/foo", "/blog/choisir-un-four", in));
        clicks.add(originClick("/fours/bar", "/blog/choisir-un-four", in));
        clicks.add(originClick("/fours/foo", "/blog/choisir-un-four", in));
        clicks.add(originClick("/fours/foo", "/guides/lave-linge", in));
        // Without contentPath: originPath.
        clicks.add(originClick("/fours/foo", null, in));
        clicks.add(originClick("/fours/foo", null, in));
        clicks.add(originClick("/lave-linge/baz", null, in));
        // The same path as originPath of a click without contentPath is summed with its contentPath clicks.
        clicks.add(originClick("/guides/lave-linge", null, in));
        // Neither: (none).
        clicks.add(originClick(null, null, in));
        clicks.add(originClick(null, null, in));
        clicks.add(originClick(null, null, in));
        // Outside the long window: ignored.
        clicks.add(originClick("/old", "/blog/old", Instant.ofEpochMilli(LONG_START - 1)));
        operations.save(clicks);
        operations.indexOps(AffiliationClick.class).refresh();

        AffiliationClickStatsService service = new AffiliationClickStatsService(operations);
        AffiliationClickStats stats = service.read(LONG_START, SHORT_START, END.toEpochMilli(), 20, 50);

        // Most clicked first, ties ordered by origin.
        assertThat(stats.topOriginsLong()).containsExactly(
                new OriginClicks("(none)", 3),
                new OriginClicks("/blog/choisir-un-four", 3),
                new OriginClicks("/fours/foo", 2),
                new OriginClicks("/guides/lave-linge", 2),
                new OriginClicks("/lave-linge/baz", 1));
        assertThat(stats.totalLong()).isEqualTo(11);
        assertThat(service.read(LONG_START, SHORT_START, END.toEpochMilli(), 20, 2).topOriginsLong()).containsExactly(
                new OriginClicks("(none)", 3),
                new OriginClicks("/blog/choisir-un-four", 3));
    }

    @Test
    void read_capsTheTopOriginsAtTheRequestedSize() {
        createIndex();
        Instant in = END.minus(Duration.ofDays(3));
        List<AffiliationClick> clicks = new ArrayList<>();
        // 30 articles with 2 clicks each, 30 product pages with 1 click each: the top 50 is 30 articles then the
        // first 20 product pages by path.
        for (int i = 0; i < 30; i++) {
            String article = "/blog/article-%02d".formatted(i);
            clicks.add(originClick("/fours/x", article, in));
            clicks.add(originClick("/fours/x", article, in));
            clicks.add(originClick("/fours/produit-%02d".formatted(i), null, in));
        }
        operations.save(clicks);
        operations.indexOps(AffiliationClick.class).refresh();

        List<OriginClicks> top = new AffiliationClickStatsService(operations)
                .read(LONG_START, SHORT_START, END.toEpochMilli(), 20, 50).topOriginsLong();

        assertThat(top).hasSize(50);
        assertThat(top.get(0)).isEqualTo(new OriginClicks("/blog/article-00", 2));
        assertThat(top.get(29)).isEqualTo(new OriginClicks("/blog/article-29", 2));
        assertThat(top.get(30)).isEqualTo(new OriginClicks("/fours/produit-00", 1));
        assertThat(top.get(49)).isEqualTo(new OriginClicks("/fours/produit-19", 1));
    }

    @Test
    void read_countsByOriginPathOnAnIndexWithoutContentPathMapping() {
        // Index created before GOU-1828, not updated yet: contentPath is not mapped.
        IndexOperations indexOps = operations.indexOps(IndexCoordinates.of(AffiliationClick.INDEX_NAME));
        indexOps.create();
        indexOps.putMapping(Document.parse(AffiliationClickMappingServiceIT.MAPPING_BEFORE_CONTENT_PATH));
        operations.save(click("darty.com", "https://www.awin1.com/cread.php", END.minus(Duration.ofDays(1))));
        operations.indexOps(AffiliationClick.class).refresh();

        AffiliationClickStats stats = new AffiliationClickStatsService(operations)
                .read(LONG_START, SHORT_START, END.toEpochMilli(), 20, 50);

        assertThat(stats.topOriginsLong()).containsExactly(new OriginClicks("/fours/foo", 1));
    }

    @Test
    void countByDay_cutsTheDaysInTheZoneAcrossTheClockChange() {
        createIndex();
        // Paris goes back from CEST to CET on 2026-10-25 at 01:00Z: that day lasts 25 hours, from 24T22:00Z to 25T23:00Z.
        List<AffiliationClick> clicks = new ArrayList<>();
        clicks.add(click("darty.com", "https://www.awin1.com/a", Instant.parse("2026-10-22T21:59:00Z"))); // 22, excluded
        clicks.add(click("darty.com", "https://www.awin1.com/a", Instant.parse("2026-10-24T21:59:00Z"))); // 24 23:59
        clicks.add(click("darty.com", "https://www.awin1.com/a", Instant.parse("2026-10-24T22:30:00Z"))); // 25 00:30
        clicks.add(click("darty.com", "https://www.awin1.com/a", Instant.parse("2026-10-25T00:30:00Z"))); // 25 02:30 CEST
        clicks.add(click("darty.com", "https://www.awin1.com/a", Instant.parse("2026-10-25T01:30:00Z"))); // 25 02:30 CET
        clicks.add(click("boulanger.com", "https://track.effiliation.com/r", Instant.parse("2026-10-25T22:30:00Z"))); // 25
        clicks.add(click("darty.com", "https://www.awin1.com/a", Instant.parse("2026-10-25T23:30:00Z"))); // 26 00:30
        clicks.add(click("darty.com", "https://www.awin1.com/a", Instant.parse("2026-10-26T23:00:00Z"))); // 27, excluded
        operations.save(clicks);
        operations.indexOps(AffiliationClick.class).refresh();

        List<DayClicks> days = new AffiliationClickStatsService(operations).countByDay(LocalDate.parse("2026-10-23"),
                LocalDate.parse("2026-10-26"), ZoneId.of("Europe/Paris"));

        assertThat(days).extracting(DayClicks::date).containsExactly(LocalDate.parse("2026-10-23"),
                LocalDate.parse("2026-10-24"), LocalDate.parse("2026-10-25"), LocalDate.parse("2026-10-26"));
        assertThat(days).extracting(DayClicks::total).containsExactly(0L, 1L, 4L, 1L);
        assertThat(days.get(0).clicks()).containsEntry("awin", 0L).hasSize(7);
        assertThat(days.get(2).clicks()).containsEntry("awin", 3L).containsEntry("effiliation", 1L)
                .containsEntry("other", 0L).hasSize(7);
    }

    @Test
    void breakdownByDay_givesTheMerchantsAndOriginsOfEachDayInTheZone() {
        createIndex();
        String awin = "https://www.awin1.com/a";
        List<AffiliationClick> clicks = new ArrayList<>();
        // Paris day of 25/10 (25 hours, 24T22:00Z to 25T23:00Z).
        clicks.add(AffiliationClick.of("darty.com", awin, null, "/fours/foo", "/blog/four", Instant.parse("2026-10-24T22:30:00Z").toEpochMilli()));
        clicks.add(AffiliationClick.of("darty.com", awin, null, "/fours/foo", null, Instant.parse("2026-10-25T01:30:00Z").toEpochMilli()));
        clicks.add(AffiliationClick.of("darty.com", awin, null, null, null, Instant.parse("2026-10-25T22:30:00Z").toEpochMilli()));
        clicks.add(AffiliationClick.of("boulanger.com", "https://track.effiliation.com/r", null, "/blog/four", null,
                Instant.parse("2026-10-25T22:59:00Z").toEpochMilli()));
        // 24/10 at 23:59 in Paris; the first click above (24T22:30Z) is the 25th in Paris but the 24th in UTC.
        clicks.add(AffiliationClick.of("darty.com", awin, null, "/fours/bar", null, Instant.parse("2026-10-24T21:59:00Z").toEpochMilli()));
        // 26/10 at 00:30 in Paris (25T23:30Z): the 26th, out of the range.
        clicks.add(AffiliationClick.of("darty.com", awin, null, "/fours/foo", null, Instant.parse("2026-10-25T23:30:00Z").toEpochMilli()));
        operations.save(clicks);
        operations.indexOps(AffiliationClick.class).refresh();
        AffiliationClickStatsService service = new AffiliationClickStatsService(operations);

        List<DayBreakdown> days = service.breakdownByDay(LocalDate.parse("2026-10-23"), LocalDate.parse("2026-10-25"),
                ZoneId.of("Europe/Paris"));

        // The 23rd has no click: absent.
        assertThat(days).extracting(DayBreakdown::date).containsExactly(LocalDate.parse("2026-10-24"),
                LocalDate.parse("2026-10-25"));
        assertThat(days.get(0).merchants()).containsExactly(new MerchantClicks("darty.com", "awin", 1));
        assertThat(days.get(0).origins()).containsExactly(new OriginClicks("/fours/bar", 1));
        assertThat(days.get(1).merchants()).containsExactly(new MerchantClicks("darty.com", "awin", 3),
                new MerchantClicks("boulanger.com", "effiliation", 1));
        // contentPath first, else originPath, else (none); the same path from both sides is summed.
        assertThat(days.get(1).origins()).containsExactly(new OriginClicks("/blog/four", 2),
                new OriginClicks("(none)", 1), new OriginClicks("/fours/foo", 1));
        // Same rules as the window counts over the same range.
        long start = LocalDate.parse("2026-10-23").atStartOfDay(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli();
        long end = LocalDate.parse("2026-10-26").atStartOfDay(ZoneId.of("Europe/Paris")).toInstant().toEpochMilli();
        assertThat(service.countByMerchant(start, end)).containsExactly(new MerchantClicks("darty.com", "awin", 4),
                new MerchantClicks("boulanger.com", "effiliation", 1));
        assertThat(service.countByOrigin(start, end)).containsExactly(new OriginClicks("/blog/four", 2),
                new OriginClicks("(none)", 1), new OriginClicks("/fours/bar", 1), new OriginClicks("/fours/foo", 1));
    }

    @Test
    void read_failsWhenTheIndexDoesNotExist() {
        operations.indexOps(IndexCoordinates.of(AffiliationClick.INDEX_NAME)).delete();

        assertThatThrownBy(() -> new AffiliationClickStatsService(operations)
                .read(LONG_START, SHORT_START, END.toEpochMilli(), 20, 50))
                .isInstanceOf(RuntimeException.class);
    }
}
