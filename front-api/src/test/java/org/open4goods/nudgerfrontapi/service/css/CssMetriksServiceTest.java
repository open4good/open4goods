package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.controller.api.MetriksController;
import org.open4goods.nudgerfrontapi.dto.metriks.MetriksEvent;
import org.open4goods.nudgerfrontapi.dto.metriks.MetriksResponse;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Events of {@code GET /api/metriks/css} (GOU-4498) built from real files: a dry run report written by a real
 * {@link CssDryRunService} run over test products (their GTIN in the NDJSON and the slugs), a state file keyed by GTINs
 * and a run history. Covers the counts per vertical and per reason, the explicit non-error states (no report,
 * synchronisation disabled, CSS disabled), the error events of an unreadable file (fixed message, no path, no exception
 * text), the stable ids and the absence of any GTIN in the HTTP response.
 */
@ExtendWith(OutputCaptureExtension.class)
class CssMetriksServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T12:00:00Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final List<String> HELD_GTINS = List.of("4006381333948", "4006381333955", "4006381333962",
            "4006381333979");

    /** Ids emitted whatever the state, in this order. */
    private static final List<String> FIXED_IDS = Stream.concat(
            Stream.concat(Stream.of("css.eligibility.eligible", "css.eligibility.examined"),
                    Arrays.stream(CssExclusionReason.values())
                            .map(r -> "css.eligibility.excluded." + r.name().toLowerCase())),
            Stream.of("css.sync.held", "css.sync.expiring_24h", "css.sync.inserted_24h", "css.sync.renewed_24h",
                    "css.sync.deleted_24h", "css.sync.rejected_24h", "css.sync.runs_24h", "css.sync.aborted_24h",
                    "css.sync.capped_24h", "css.sync.errors_24h", "css.sync.deletes_withheld_24h",
                    "css.sync.offer_deletes_alert_24h", "css.verdict.products", "css.verdict.approved", "css.verdict.pending",
                    "css.verdict.disapproved", "css.verdict.no_status", "css.verdict.approved_per_100",
                    "css.verdict.with_issues", "css.verdict.quota_usage_max"))
            .toList();

    @TempDir
    Path tmp;

    private CssProperties properties;
    private Path stateFile;
    private final ProductRepository repository = mock(ProductRepository.class);

    @BeforeEach
    void setUp() {
        properties = new CssProperties();
        properties.setEnabled(true);
        properties.setOutputDirectory(tmp.resolve("dry-run").toString());
        stateFile = tmp.resolve("sync").resolve("state.json");
        properties.getSync().setStateFile(stateFile.toString());
        properties.getSync().setEnabled(true);
        // One eligible product (two merchants) and one excluded (a single merchant), both real test products.
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(
                CssTestFixtures.product(CssTestFixtures.offer("shop-a.fr", 100), CssTestFixtures.offer("shop-b.fr", 110)),
                CssTestFixtures.product(CssTestFixtures.offer("shop-a.fr", 100))));
    }

    @Test
    void reportAndSynchronisationGiveCountsPerVerticalAndPerReason() throws Exception {
        dryRun().run();
        writeState();
        writeHistory();

        Map<String, MetriksEvent> events = byId(service().collect());

        assertThat(events.values()).extracting(MetriksEvent::status).containsOnly(MetriksEvent.STATUS_OK);
        assertThat(events.values()).allSatisfy(e -> {
            assertThat(e.groups()).containsExactly("css");
            assertThat(e.unit()).isEqualTo(e.id().equals("css.verdict.approved_per_100")
                    || e.id().equals("css.verdict.quota_usage_max") ? "percent" : "count");
            assertThat(e.description()).isNotBlank();
            assertThat(e.tags()).isNotEmpty();
        });

        MetriksEvent eligible = events.get("css.eligibility.eligible");
        assertThat(eligible.value()).isEqualTo(1L);
        assertThat(eligible.params()).containsEntry("state", "ok").containsEntry("generatedAt", "2026-12-18T04:00:00Z");
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> rows = (List<Map<String, Object>>) eligible.params().get("rows");
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst()).containsEntry("vertical", "tv").containsEntry("examined", 2L)
                .containsEntry("eligible", 1L);
        @SuppressWarnings("unchecked")
        Map<String, Long> exclusions = (Map<String, Long>) rows.getFirst().get("exclusions");
        assertThat(exclusions).containsOnlyKeys(Arrays.stream(CssExclusionReason.values()).map(Enum::name).toList())
                .containsEntry("NOT_ENOUGH_MERCHANT_DOMAINS", 1L).containsEntry("NO_IMAGE", 0L);

        assertThat(events.get("css.eligibility.examined").value()).isEqualTo(2L);
        assertThat(events.get("css.eligibility.excluded.not_enough_merchant_domains").value()).isEqualTo(1L);
        assertThat(events.get("css.eligibility.excluded.not_enough_merchant_domains").params())
                .containsEntry("reason", "NOT_ENOUGH_MERCHANT_DOMAINS");
        assertThat(events.get("css.eligibility.excluded.no_image").value()).isEqualTo(0L);
        assertThat(events.get("css.eligibility.vertical.tv.eligible").value()).isEqualTo(1L);
        assertThat(events.get("css.eligibility.vertical.tv.examined").value()).isEqualTo(2L);
        assertThat(events.get("css.eligibility.vertical.fridge.eligible").value()).isEqualTo(0L); // known by the state

        assertThat(events.get("css.sync.held").value()).isEqualTo(3L);
        assertThat(events.get("css.sync.held").params()).containsEntry("expired", 1L).containsEntry("syncEnabled", true);
        assertThat(events.get("css.sync.vertical.tv.held").value()).isEqualTo(2L);
        assertThat(events.get("css.sync.vertical.fridge.held").value()).isEqualTo(1L);
        assertThat(events.get("css.sync.expiring_24h").value()).isEqualTo(2L);
        assertThat(events.get("css.sync.inserted_24h").value()).isEqualTo(5L);
        assertThat(events.get("css.sync.renewed_24h").value()).isEqualTo(7L);
        assertThat(events.get("css.sync.deleted_24h").value()).isEqualTo(1L);
        assertThat(events.get("css.sync.rejected_24h").value()).isEqualTo(3L);
        assertThat(events.get("css.sync.rejected_24h").params().get("rows")).isEqualTo(List.of(
                Map.of("reason", "INVALID_ARGUMENT", "count", 1L), Map.of("reason", "RESOURCE_EXHAUSTED", "count", 2L)));
        assertThat(events.get("css.sync.runs_24h").value()).isEqualTo(2L);
        assertThat(events.get("css.sync.runs_24h").params()).containsEntry("lastRunAt", "2026-12-18T10:00:00Z")
                .containsEntry("from", "2026-12-17T12:00:00Z").containsEntry("to", "2026-12-18T12:00:00Z");
        assertThat(service().collect().period().dateFrom()).isEqualTo("2026-12-18");
    }

    @Test
    void missingReportGivesExplicitOkEvents() {
        Map<String, MetriksEvent> events = byId(service().collect());

        for (String id : eligibilityIds()) {
            MetriksEvent event = events.get(id);
            assertThat(event.status()).as(id).isEqualTo(MetriksEvent.STATUS_OK);
            assertThat(event.value()).as(id).isNull();
            assertThat(event.params()).as(id).containsEntry("state", "no_report");
            assertThat(event.name()).as(id).endsWith("(aucun rapport)");
        }
        assertThat(events).doesNotContainKey("css.eligibility.vertical.tv.eligible");
    }

    @Test
    void unreadableReportGivesErrorsWithoutPathNorExceptionText() throws Exception {
        Files.createDirectories(tmp.resolve("dry-run"));
        Files.writeString(tmp.resolve("dry-run").resolve("report.json"), "{\"generatedAt\":\"2026-12-18T04:00:00Z\",");

        MetriksResponse response = service().collect();
        Map<String, MetriksEvent> events = byId(response);

        for (String id : eligibilityIds()) {
            assertThat(events.get(id).status()).as(id).isEqualTo(MetriksEvent.STATUS_ERROR);
            assertThat(events.get(id).errorMessage()).as(id).isEqualTo(CssMetriksService.REPORT_UNREADABLE);
            assertThat(events.get(id).value()).as(id).isNull();
        }
        assertThat(events.get("css.sync.held").status()).isEqualTo(MetriksEvent.STATUS_OK);
        assertNoLeak(json(response));
    }

    @Test
    void disabledSynchronisationIsMarkedWithTheFiguresOfTheFiles() throws Exception {
        properties.getSync().setEnabled(false);
        writeState();

        Map<String, MetriksEvent> events = byId(service().collect());

        for (String id : syncIds()) {
            MetriksEvent event = events.get(id);
            assertThat(event.status()).as(id).isEqualTo(MetriksEvent.STATUS_OK);
            assertThat(event.params()).as(id).containsEntry("state", "sync_disabled")
                    .containsEntry("syncEnabled", false);
            assertThat(event.name()).as(id).endsWith("(synchro désactivée)");
        }
        assertThat(events.get("css.sync.held").value()).isEqualTo(3L);
        assertThat(events.get("css.sync.runs_24h").value()).isEqualTo(0L);
        assertThat(events.get("css.sync.runs_24h").params()).containsEntry("lastRunAt", null);
    }

    @Test
    void unreadableStateGivesErrorsOnTheHeldProductsOnly() throws Exception {
        Files.createDirectories(stateFile.getParent());
        Files.writeString(stateFile, "{\"entries\":{\"4006381333948\":");
        writeHistory();

        MetriksResponse response = service().collect();
        Map<String, MetriksEvent> events = byId(response);

        for (String id : List.of("css.sync.held", "css.sync.expiring_24h")) {
            assertThat(events.get(id).status()).as(id).isEqualTo(MetriksEvent.STATUS_ERROR);
            assertThat(events.get(id).errorMessage()).as(id).isEqualTo(CssMetriksService.STATE_FILE_UNREADABLE);
            assertThat(events.get(id).params()).as(id).containsEntry("state", "unreadable");
        }
        assertThat(events.get("css.sync.runs_24h").status()).isEqualTo(MetriksEvent.STATUS_OK);
        assertThat(events.get("css.sync.runs_24h").value()).isEqualTo(2L);
        assertNoLeak(json(response));
    }

    @Test
    void stateWithAnUnparsableExpirationGivesAnErrorNotA500() throws Exception {
        Files.createDirectories(stateFile.getParent());
        Files.writeString(stateFile,
                "{\"entries\":{\"4006381333948\":{\"fingerprint\":\"f\",\"vertical\":\"tv\",\"expiresAt\":\"soon\"}}}");

        MetriksResponse response = service().collect();

        assertThat(byId(response).get("css.sync.held").status()).isEqualTo(MetriksEvent.STATUS_ERROR);
        assertNoLeak(json(response));
    }

    @Test
    void figuresThatCannotBeBuiltGiveErrorsNotA500() throws Exception {
        CssSyncStatsService stats = mock(CssSyncStatsService.class);
        Map<String, Long> nullCount = new java.util.HashMap<>();
        nullCount.put("tv", null);
        when(stats.heldProducts(CssMetriksService.WINDOW)).thenReturn(new CssSyncStatsService.HeldProducts(nullCount, 0, 0));
        Map<String, Long> nullReason = new java.util.HashMap<>();
        nullReason.put(null, 1L);
        when(stats.lastRuns(CssMetriksService.WINDOW)).thenReturn(
                new CssSyncStatsService.SyncWindow("2026-12-17T12:00:00Z", 1, 0, 0, 0, nullReason, null, 0, 0,
                        Map.of()));
        CssMetriksService service = new CssMetriksService(properties, this::dryRun, () -> stats, CLOCK);

        Map<String, MetriksEvent> events = byId(service.collect());

        assertThat(syncIds()).allSatisfy(id -> assertThat(events.get(id).status()).as(id)
                .isEqualTo(MetriksEvent.STATUS_ERROR));
        assertThat(ids(service.collect())).containsExactlyElementsOf(FIXED_IDS);
    }

    @Test
    void corruptHistoryGivesErrorsOnTheRunEventsAndIsReplacedByTheNextRun() throws Exception {
        writeState();
        Path history = stateFile.resolveSibling("state-history.json");
        Files.writeString(history, "{\"runs\":[");

        MetriksResponse response = service().collect();
        Map<String, MetriksEvent> events = byId(response);

        assertHistoryErrors(events);
        assertThat(events.get("css.sync.held").status()).isEqualTo(MetriksEvent.STATUS_OK);
        assertNoLeak(json(response));

        // Write side of GOU-4497 unchanged: the next run replaces the corrupt history
        CssSyncHistoryStore.nextTo(stateFile).append(NOW.minus(Duration.ofHours(1)),
                new CssSyncReport(1, 1, 0, 0, 0, 0, Map.of(), false, false));
        MetriksEvent runs = byId(service().collect()).get("css.sync.runs_24h");
        assertThat(runs.status()).isEqualTo(MetriksEvent.STATUS_OK);
        assertThat(runs.value()).isEqualTo(1L);
    }

    @Test
    void historyWithAnUnknownFieldGivesErrors() throws Exception {
        // Written by a version with one more field: the next run of this version would drop it, so it is not shown
        Path history = stateFile.resolveSibling("state-history.json");
        Files.createDirectories(history.getParent());
        String run = "{\"finishedAt\":\"2026-12-18T10:00:00Z\",%s\"report\":{\"examined\":1,\"inserted\":1,"
                + "\"renewed\":0,\"deleted\":0,\"unchanged\":0,\"expired\":0,\"rejected\":{},\"capped\":false,"
                + "\"aborted\":false}}";
        // Control: the same run without the extra field is read
        Files.writeString(history, "{\"runs\":[" + run.formatted("") + "]}");
        MetriksEvent runs = byId(service().collect()).get("css.sync.runs_24h");
        assertThat(runs.status()).isEqualTo(MetriksEvent.STATUS_OK);
        assertThat(runs.value()).isEqualTo(1L);

        Files.writeString(history, "{\"runs\":[" + run.formatted("\"durationMs\":12,") + "]}");

        assertHistoryErrors(byId(service().collect()));
    }

    @Test
    void historyTheServiceCannotReadGivesErrors() throws Exception {
        writeHistory();
        Path history = stateFile.resolveSibling("state-history.json");
        Files.setPosixFilePermissions(history, Set.of());
        assumeFalse(Files.isReadable(history), "running as a user that reads any file (root)");

        assertHistoryErrors(byId(service().collect()));
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "{\"runs\":null}", "{\"runs\":[null]}",
            "{\"runs\":[{\"finishedAt\":\"2026-12-18T10:00:00Z\",\"report\":null}]}",
            "{\"runs\":[{\"finishedAt\":null,\"report\":{\"inserted\":1}}]}",
            "{\"runs\":[{\"report\":{\"inserted\":1}}]}" })
    void malformedHistoryGivesErrors(String content) throws Exception {
        Path history = stateFile.resolveSibling("state-history.json");
        Files.createDirectories(history.getParent());
        Files.writeString(history, content);

        assertHistoryErrors(byId(service().collect()));
    }

    @Test
    void historyPathThatIsADirectoryGivesErrors() throws Exception {
        Files.createDirectories(stateFile.resolveSibling("state-history.json"));

        assertHistoryErrors(byId(service().collect()));
    }

    @Test
    void unreadableStateIsLoggedWithoutTheGtin(CapturedOutput output) throws Exception {
        // An unknown field in an entry: the Jackson path of the error goes through the GTIN key of the entry
        Files.createDirectories(stateFile.getParent());
        Files.writeString(stateFile, "{\"entries\":{\"" + HELD_GTINS.getFirst() + "\":{\"fingerprint\":\"f\","
                + "\"vertical\":\"tv\",\"sentAt\":\"2026-12-17T06:00:00Z\",\"expiresAt\":\"2026-12-21T06:00:00Z\","
                + "\"since\":1}}}");

        MetriksResponse response = service().collect();

        assertThat(byId(response).get("css.sync.held").status()).isEqualTo(MetriksEvent.STATUS_ERROR);
        assertThat(output).contains("CSS Metriks: synchronisation state unreadable (")
                .doesNotContain(HELD_GTINS.getFirst()).doesNotContain("400638");
        assertNoLeak(json(response));
    }

    @Test
    void aVerticalWithNoProductLeftGoesToZeroInsteadOfDisappearing() throws Exception {
        // All tv products of the state expired, no report: tv is still known by the state
        Map<String, CssSyncState.Entry> entries = new TreeMap<>();
        entries.put(HELD_GTINS.get(0), new CssSyncState.Entry("f", "tv", "2026-12-14T06:00:00Z", "2026-12-17T06:00:00Z"));
        entries.put(HELD_GTINS.get(1), new CssSyncState.Entry("f", "fridge", "2026-12-17T06:00:00Z",
                "2026-12-21T06:00:00Z"));
        new CssSyncStateStore(stateFile).save(new CssSyncState(entries));

        Map<String, MetriksEvent> events = byId(service().collect());

        assertThat(events.get("css.sync.vertical.tv.held").value()).isEqualTo(0L);
        assertThat(events.get("css.sync.vertical.tv.held").status()).isEqualTo(MetriksEvent.STATUS_OK);
        assertThat(events.get("css.sync.vertical.fridge.held").value()).isEqualTo(1L);
        // No report: the per-vertical eligibility events exist, without a value
        assertThat(events.get("css.eligibility.vertical.tv.eligible").value()).isNull();
        assertThat(events.get("css.eligibility.vertical.tv.eligible").params()).containsEntry("state", "no_report");

        // Report on tv only, state without tv at all: tv held is 0, fridge eligibility is 0
        dryRun().run();
        entries.remove(HELD_GTINS.get(0));
        new CssSyncStateStore(stateFile).save(new CssSyncState(entries));
        events = byId(service().collect());
        assertThat(events.get("css.sync.vertical.tv.held").value()).isEqualTo(0L);
        assertThat(events.get("css.eligibility.vertical.fridge.eligible").value()).isEqualTo(0L);
        assertThat(events.get("css.eligibility.vertical.fridge.examined").value()).isEqualTo(0L);
        assertThat(events.get("css.eligibility.vertical.tv.eligible").value()).isEqualTo(1L);

        // State unreadable: the known verticals stay, in error
        Files.writeString(stateFile, "not json");
        events = byId(service().collect());
        assertThat(events.get("css.sync.vertical.tv.held").status()).isEqualTo(MetriksEvent.STATUS_ERROR);
        assertThat(events.get("css.sync.vertical.tv.held").errorMessage())
                .isEqualTo(CssMetriksService.STATE_FILE_UNREADABLE);
    }

    @Test
    void stateEntriesWithoutVerticalAreCountedUnderUnknown() throws Exception {
        Map<String, CssSyncState.Entry> entries = new TreeMap<>();
        entries.put(HELD_GTINS.get(0), new CssSyncState.Entry("f", null, "2026-12-17T06:00:00Z", "2026-12-21T06:00:00Z"));
        entries.put(HELD_GTINS.get(1), new CssSyncState.Entry("f", " ", "2026-12-17T06:00:00Z", "2026-12-21T06:00:00Z"));
        entries.put(HELD_GTINS.get(2), new CssSyncState.Entry("f", "tv", "2026-12-17T06:00:00Z", "2026-12-21T06:00:00Z"));
        new CssSyncStateStore(stateFile).save(new CssSyncState(entries));

        Map<String, MetriksEvent> events = byId(service().collect());

        assertThat(events.get("css.sync.vertical.unknown.held").value()).isEqualTo(2L);
        assertThat(events.get("css.sync.vertical.tv.held").value()).isEqualTo(1L);
        assertThat(events.get("css.sync.held").value()).isEqualTo(3L);
        assertThat(events.keySet()).noneMatch(id -> id.contains(".null.") || id.contains(" "))
                .doesNotContain("css.eligibility.vertical.unknown.eligible");
    }

    @Test
    void disabledCssModuleGivesExplicitOkEvents() {
        properties.setEnabled(false);
        CssMetriksService service = new CssMetriksService(properties, () -> null, () -> null, CLOCK);

        List<MetriksEvent> events = service.collect().events();

        assertThat(events).extracting(MetriksEvent::id).containsExactlyElementsOf(FIXED_IDS);
        assertThat(events).allSatisfy(e -> {
            assertThat(e.status()).isEqualTo(MetriksEvent.STATUS_OK);
            assertThat(e.value()).isNull();
            assertThat(e.params()).containsEntry("state", "css_disabled");
            assertThat(e.name()).endsWith("(CSS désactivé)");
        });
    }

    @Test
    void theFixedIdsAreEmittedWhateverTheState() throws Exception {
        assertThat(ids(service().collect())).containsExactlyElementsOf(FIXED_IDS); // no report, no state

        Files.createDirectories(tmp.resolve("dry-run"));
        Files.writeString(tmp.resolve("dry-run").resolve("report.json"), "not json");
        Files.createDirectories(stateFile.getParent());
        Files.writeString(stateFile, "not json");
        assertThat(ids(service().collect())).containsExactlyElementsOf(FIXED_IDS); // unreadable files

        dryRun().run();
        writeState();
        List<String> withData = ids(service().collect());
        assertThat(withData).containsAll(FIXED_IDS);
        assertThat(withData.stream().filter(id -> !FIXED_IDS.contains(id)).collect(Collectors.toSet()))
                .isEqualTo(Set.of("css.eligibility.vertical.tv.eligible", "css.eligibility.vertical.tv.examined",
                        "css.eligibility.vertical.fridge.eligible", "css.eligibility.vertical.fridge.examined",
                        "css.sync.vertical.tv.held", "css.sync.vertical.fridge.held"));
    }

    @Test
    void httpResponseHoldsNoGtin() throws Exception {
        dryRun().run();
        writeState();
        writeHistory();
        String ndjson = Files.readString(tmp.resolve("dry-run").resolve("tv.ndjson"), StandardCharsets.UTF_8);
        assertThat(ndjson).as("the dry run wrote real product lines").contains(CssTestFixtures.GTIN);
        assertThat(Files.readString(stateFile)).contains(HELD_GTINS.getFirst());
        MockMvc mockMvc = MockMvcBuilders.standaloneSetup(new MetriksController(service())).build();

        String body = mockMvc.perform(get("/api/metriks/css")).andExpect(status().isOk()).andReturn().getResponse()
                .getContentAsString(StandardCharsets.UTF_8);

        assertThat(body).contains("\"schemaVersion\":\"2.0\"").contains("css.eligibility.eligible");
        assertThat(body).doesNotContain(CssTestFixtures.GTIN);
        HELD_GTINS.forEach(gtin -> assertThat(body).doesNotContain(gtin));
        // Nor the sources of the stock measure (GOU-4907): they stay in the report, for the site editors
        assertThat(Files.readString(tmp.resolve("dry-run").resolve("report.json"))).contains("shop-a.fr");
        assertThat(body).doesNotContain("shop-a.fr");
        assertThat(body).doesNotContainPattern("\\d{8,}");
    }

    @Test
    void verdictGivesTheTotalsOfTheLastReadWithoutGtin() throws Exception {
        properties.getVerdict().setEnabled(true);
        CssVerdictStore.of(properties).writeSummary(new CssVerdictSummary(NOW.minus(Duration.ofHours(3)).toString(),
                null, "FR", 203, 150, 3, 50, 0, 60, List.of("css_organic_experiences"),
                List.of(new CssVerdictSummary.Issue("image_link_broken", "image_link", "disapproved", 40)),
                List.of(new CssVerdictSummary.Quota("css-products-list", 30, 1000, 100),
                        new CssVerdictSummary.Quota("css-product-inputs-insert", 500, 2000, 200))));

        MetriksResponse response = service().collect();
        Map<String, MetriksEvent> events = byId(response);

        assertThat(verdictIds()).allSatisfy(id -> {
            assertThat(events.get(id).status()).as(id).isEqualTo(MetriksEvent.STATUS_OK);
            assertThat(events.get(id).params()).as(id).containsEntry("state", "ok").containsEntry("country", "FR")
                    .containsEntry("readAt", "2026-12-18T09:00:00Z");
        });
        assertThat(events.get("css.verdict.products").value()).isEqualTo(203L);
        assertThat(events.get("css.verdict.approved").value()).isEqualTo(150L);
        assertThat(events.get("css.verdict.pending").value()).isEqualTo(3L);
        assertThat(events.get("css.verdict.disapproved").value()).isEqualTo(50L);
        assertThat(events.get("css.verdict.approved_per_100").value()).isEqualTo(73.9);
        assertThat(events.get("css.verdict.with_issues").value()).isEqualTo(60L);
        assertThat(events.get("css.verdict.with_issues").params().get("rows")).isEqualTo(List.of(Map.of("code",
                "image_link_broken", "attribute", "image_link", "servability", "disapproved", "count", 40L)));
        assertThat(events.get("css.verdict.quota_usage_max").value()).isEqualTo(25.0);
        assertNoLeak(json(response));
    }

    @Test
    void failedOrStaleVerdictIsAnErrorNeverAZero() throws Exception {
        properties.getVerdict().setEnabled(true);
        CssVerdictStore store = CssVerdictStore.of(properties);
        store.writeSummary(CssVerdictSummary.failed(NOW.minus(Duration.ofHours(1)).toString(), "PERMISSION_DENIED",
                "FR"));

        Map<String, MetriksEvent> failed = byId(service().collect());

        assertThat(verdictIds()).allSatisfy(id -> {
            assertThat(failed.get(id).status()).as(id).isEqualTo(MetriksEvent.STATUS_ERROR);
            assertThat(failed.get(id).value()).as(id).isNull();
            assertThat(failed.get(id).errorMessage()).as(id).isEqualTo(CssMetriksService.VERDICT_FAILED);
            assertThat(failed.get(id).params()).as(id).containsEntry("failure", "PERMISSION_DENIED");
        });

        store.writeSummary(new CssVerdictSummary(NOW.minus(Duration.ofDays(3)).toString(), null, "FR", 1, 1, 0, 0, 0,
                0, List.of(), List.of(), List.of()));
        Map<String, MetriksEvent> stale = byId(service().collect());
        assertThat(verdictIds()).allSatisfy(id -> {
            assertThat(stale.get(id).status()).as(id).isEqualTo(MetriksEvent.STATUS_ERROR);
            assertThat(stale.get(id).errorMessage()).as(id).isEqualTo(CssMetriksService.VERDICT_STALE);
        });

        Files.writeString(tmp.resolve("dry-run").resolve("verdict").resolve("summary.json"), "{\"readAt\":");
        Map<String, MetriksEvent> unreadable = byId(service().collect());
        assertThat(unreadable.get("css.verdict.approved").errorMessage())
                .isEqualTo(CssMetriksService.VERDICT_UNREADABLE);

        // Figures that cannot be built: errors, never a 500
        Files.writeString(tmp.resolve("dry-run").resolve("verdict").resolve("summary.json"),
                "{\"readAt\":\"not a date\",\"country\":\"FR\"}");
        Map<String, MetriksEvent> inconsistent = byId(service().collect());
        assertThat(verdictIds()).allSatisfy(id -> assertThat(inconsistent.get(id).errorMessage()).as(id)
                .isEqualTo(CssMetriksService.VERDICT_UNREADABLE));
    }

    @Test
    void verdictDisabledOrNotYetReadIsMarkedWithoutFigures() throws Exception {
        Map<String, MetriksEvent> disabled = byId(service().collect());
        assertThat(verdictIds()).allSatisfy(id -> {
            assertThat(disabled.get(id).status()).as(id).isEqualTo(MetriksEvent.STATUS_OK);
            assertThat(disabled.get(id).value()).as(id).isNull();
            assertThat(disabled.get(id).params()).as(id).containsEntry("state", "verdict_disabled");
        });

        properties.getVerdict().setEnabled(true);
        Map<String, MetriksEvent> noRead = byId(service().collect());
        assertThat(noRead.get("css.verdict.approved").params()).containsEntry("state", "no_verdict");
        assertThat(noRead.get("css.verdict.approved").value()).isNull();
    }

    @Test
    void failedAndCappedRunsAreCounted() throws Exception {
        CssSyncHistoryStore history = CssSyncHistoryStore.nextTo(stateFile);
        history.append(NOW.minus(Duration.ofHours(5)), new CssSyncReport(4, 1, 0, 0, 0, 0, Map.of(), false, true,
                "IllegalStateException"));
        history.append(NOW.minus(Duration.ofHours(4)), new CssSyncReport(4, 2, 0, 0, 0, 0, Map.of(), true, false));
        history.append(NOW.minus(Duration.ofHours(3)), new CssSyncReport(4, 2, 0, 0, 0, 0, Map.of(), false, true));

        Map<String, MetriksEvent> events = byId(service().collect());

        assertThat(events.get("css.sync.aborted_24h").value()).isEqualTo(2L);
        assertThat(events.get("css.sync.aborted_24h").params().get("rows"))
                .isEqualTo(List.of(Map.of("reason", "IllegalStateException", "count", 1L)));
        assertThat(events.get("css.sync.capped_24h").value()).isEqualTo(1L);
        assertThat(events.get("css.sync.runs_24h").value()).isEqualTo(3L);
        assertThat(events.get("css.sync.errors_24h").value()).isEqualTo(0L);
        assertThat(events.get("css.sync.deletes_withheld_24h").value()).isEqualTo(0L);
    }

    @Test
    void skippedProductsAndVerticalsAndWithheldDeletesAreCounted() throws Exception {
        CssSyncHistoryStore history = CssSyncHistoryStore.nextTo(stateFile);
        history.append(NOW.minus(Duration.ofHours(5)), new CssSyncReport(4, 1, 0, 9, 0, 0, Map.of(), false, false,
                null, 2, 1, 12, CssSyncReport.GUARD_TOO_MANY_DELETES, 9, true, new CssHeadlineStock(1, 0, 0, 0, 0),
                Map.of("shop-a.fr", new CssHeadlineDelivery(1, 0, 0, 0, 0))));
        history.append(NOW.minus(Duration.ofHours(3)), new CssSyncReport(4, 1, 0, 5, 0, 0, Map.of(), false, false,
                null, 1, 0, 3, CssSyncReport.GUARD_NO_PARTNERS, 4, false, null, null));

        Map<String, MetriksEvent> events = byId(service().collect());

        MetriksEvent errors = events.get("css.sync.errors_24h");
        assertThat(errors.value()).isEqualTo(4L);
        assertThat(errors.params()).containsEntry("products", 3L).containsEntry("verticals", 1L);
        MetriksEvent withheld = events.get("css.sync.deletes_withheld_24h");
        assertThat(withheld.status()).isEqualTo(MetriksEvent.STATUS_OK);
        assertThat(withheld.value()).isEqualTo(2L);
        assertThat(withheld.params()).containsEntry("deletesWithheld", 15L);
        assertThat(withheld.params().get("rows")).isEqualTo(List.of(Map.of("reason", "NO_PARTNERS", "count", 1L),
                Map.of("reason", "TOO_MANY_DELETES", "count", 1L)));
        // The deletes of the headline offer, part of the deletes sent (GOU-4897), on their event only
        assertThat(events.get("css.sync.deleted_24h").value()).isEqualTo(14L);
        assertThat(events.get("css.sync.deleted_24h").params()).containsEntry("offerDeleted", 13L);
        assertThat(events.get("css.sync.inserted_24h").params()).doesNotContainKey("offerDeleted");
        // Runs in alert on these deletes (GOU-4907)
        MetriksEvent alert = events.get("css.sync.offer_deletes_alert_24h");
        assertThat(alert.status()).isEqualTo(MetriksEvent.STATUS_OK);
        assertThat(alert.value()).isEqualTo(1L);
        assertThat(alert.params()).containsEntry("offerDeleted", 13L);
    }

    @Test
    void failedDryRunKeepsThePreviousFilesAndIsNoLongerShownOk() throws Exception {
        dryRun().run();
        Path ndjson = tmp.resolve("dry-run").resolve("tv.ndjson");
        String before = Files.readString(ndjson);
        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(
                CssTestFixtures.product(CssTestFixtures.offer("shop-a.fr", 100), CssTestFixtures.offer("shop-c.fr", 90)),
                null));

        assertThatThrownBy(() -> dryRun().run()).isInstanceOf(RuntimeException.class);

        assertThat(Files.readString(ndjson)).isEqualTo(before);
        assertThat(tmp.resolve("dry-run").resolve("tv.ndjson.tmp")).doesNotExist();
        Map<String, MetriksEvent> events = byId(service().collect());
        for (String id : eligibilityIds()) {
            assertThat(events.get(id).status()).as(id).isEqualTo(MetriksEvent.STATUS_ERROR);
            assertThat(events.get(id).errorMessage()).as(id).isEqualTo(CssMetriksService.DRY_RUN_FAILED);
            assertThat(events.get(id).params()).as(id).containsEntry("state", "failed")
                    .containsEntry("generatedAt", "2026-12-18T04:00:00Z");
        }
        assertThat(events.get("css.eligibility.vertical.tv.eligible").status()).isEqualTo(MetriksEvent.STATUS_ERROR);

        when(repository.getProductsMatchingVerticalId(any())).thenAnswer(i -> Stream.of(
                CssTestFixtures.product(CssTestFixtures.offer("shop-a.fr", 100), CssTestFixtures.offer("shop-b.fr", 110))));
        dryRun().run();
        assertThat(byId(service().collect()).get("css.eligibility.eligible").status()).isEqualTo(MetriksEvent.STATUS_OK);
    }

    // ------------------------------------------------------------------

    private CssMetriksService service() {
        CssSyncStatsService stats = new CssSyncStatsService(properties, CLOCK);
        CssDryRunService dryRun = dryRun();
        return new CssMetriksService(properties, () -> dryRun, () -> stats, CLOCK);
    }

    /** A dry run service over the test products, as in {@code CssDryRunServiceTest}. */
    private CssDryRunService dryRun() {
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigsWithoutDefault(true)).thenReturn(List.of(CssTestFixtures.vertical()));
        MerchantDomainsService domains = mock(MerchantDomainsService.class);
        when(domains.domainResolver()).thenReturn(CssTestFixtures.resolver());
        Clock runClock = Clock.fixed(Instant.parse("2026-12-18T04:00:00.123456789Z"), ZoneOffset.UTC);
        return new CssDryRunService(repository, verticals, domains, CssTestFixtures.eligibility(),
                CssTestFixtures.mapper(properties, runClock), properties, runClock);
    }

    /** Three held products (two tv, one fridge; two expiring within 24 h) and one expired, keyed by GTIN. */
    private void writeState() throws Exception {
        Map<String, CssSyncState.Entry> entries = new TreeMap<>();
        entries.put(HELD_GTINS.get(0), new CssSyncState.Entry("f", "tv", "2026-12-16T06:00:00Z", "2026-12-18T20:00:00Z"));
        entries.put(HELD_GTINS.get(1), new CssSyncState.Entry("f", "tv", "2026-12-17T06:00:00Z", "2026-12-21T06:00:00Z"));
        entries.put(HELD_GTINS.get(2), new CssSyncState.Entry("f", "fridge", "2026-12-17T06:00:00Z",
                "2026-12-19T06:00:00Z"));
        entries.put(HELD_GTINS.get(3), new CssSyncState.Entry("f", "fridge", "2026-12-14T06:00:00Z",
                "2026-12-17T06:00:00Z"));
        new CssSyncStateStore(stateFile).save(new CssSyncState(entries));
    }

    /** Two runs in the last 24 h (one with sub-second precision) and one older. */
    private void writeHistory() throws Exception {
        CssSyncHistoryStore history = CssSyncHistoryStore.nextTo(stateFile);
        history.append(NOW.minus(Duration.ofHours(30)), new CssSyncReport(9, 9, 9, 9, 0, 0, Map.of("OLD", 9L), false,
                false));
        history.append(NOW.minus(Duration.ofHours(8)), new CssSyncReport(10, 2, 3, 0, 5, 0,
                Map.of("RESOURCE_EXHAUSTED", 2L), false, false));
        history.append(NOW.minus(Duration.ofHours(2)).plusNanos(987_654_321), new CssSyncReport(10, 3, 4, 1, 2, 0,
                Map.of("INVALID_ARGUMENT", 1L), false, false));
    }

    private static Map<String, MetriksEvent> byId(MetriksResponse response) {
        Map<String, MetriksEvent> events = new LinkedHashMap<>();
        response.events().forEach(e -> assertThat(events.put(e.id(), e)).as("duplicate id " + e.id()).isNull());
        return events;
    }

    private static List<String> ids(MetriksResponse response) {
        return response.events().stream().map(MetriksEvent::id).toList();
    }

    private static void assertHistoryErrors(Map<String, MetriksEvent> events) {
        for (String id : List.of("css.sync.inserted_24h", "css.sync.renewed_24h", "css.sync.deleted_24h",
                "css.sync.rejected_24h", "css.sync.runs_24h", "css.sync.aborted_24h", "css.sync.capped_24h",
                "css.sync.errors_24h", "css.sync.deletes_withheld_24h", "css.sync.offer_deletes_alert_24h")) {
            assertThat(events.get(id).status()).as(id).isEqualTo(MetriksEvent.STATUS_ERROR);
            assertThat(events.get(id).value()).as(id).isNull();
            assertThat(events.get(id).errorMessage()).as(id).isEqualTo(CssMetriksService.HISTORY_UNREADABLE);
            assertThat(events.get(id).params()).as(id).containsEntry("state", "unreadable");
        }
    }

    private static List<String> eligibilityIds() {
        return FIXED_IDS.stream().filter(id -> id.startsWith("css.eligibility.")).toList();
    }

    private static List<String> syncIds() {
        return FIXED_IDS.stream().filter(id -> id.startsWith("css.sync.")).toList();
    }

    private static List<String> verdictIds() {
        return FIXED_IDS.stream().filter(id -> id.startsWith("css.verdict.")).toList();
    }

    private static String json(MetriksResponse response) throws Exception {
        return new ObjectMapper().writeValueAsString(response);
    }

    /** No file path, no exception class, no parser message reaches the response. */
    private void assertNoLeak(String json) {
        assertThat(json).doesNotContain(tmp.toString()).doesNotContain("Exception").doesNotContain("Unexpected")
                .doesNotContain("state.json").doesNotContain("report.json");
    }
}
