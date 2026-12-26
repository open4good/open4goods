package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import com.fasterxml.jackson.databind.ObjectMapper;

/** History of the synchronisation runs and held products (GOU-4497), read from files only. */
@ExtendWith(OutputCaptureExtension.class)
class CssSyncStatsServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-18T06:00:00Z");
    private static final Duration DAY = Duration.ofHours(24);

    @TempDir
    Path tmp;

    private CssProperties properties;
    private Path stateFile;

    @BeforeEach
    void setUp() {
        properties = new CssProperties();
        stateFile = tmp.resolve("state.json");
        properties.getSync().setStateFile(stateFile.toString());
    }

    private CssSyncStatsService stats() {
        return new CssSyncStatsService(properties, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private static CssSyncReport report(long inserted, long renewed, long deleted, Map<String, Long> rejected) {
        return new CssSyncReport(10, inserted, renewed, deleted, 0, 0, rejected, false, false);
    }

    @Test
    void historyIsNextToTheStateFile() throws Exception {
        CssSyncHistoryStore.nextTo(stateFile).append(NOW, report(1, 0, 0, Map.of()));

        assertThat(tmp.resolve("state-history.json")).isRegularFile();
    }

    @Test
    void historyWrittenBeforeTheErrorCountsStillReads() throws Exception {
        // A run of the history file as written before GOU-4569: no error count, no withheld delete
        Files.writeString(tmp.resolve("state-history.json"), "{\"runs\":[{\"finishedAt\":\"2026-12-18T05:00:00Z\","
                + "\"report\":{\"examined\":10,\"inserted\":2,\"renewed\":0,\"deleted\":1,\"unchanged\":7,"
                + "\"expired\":0,\"rejected\":{},\"capped\":false,\"aborted\":false,\"failure\":null}}]}");

        CssSyncStatsService.SyncWindow window = stats().lastRuns(DAY);

        assertThat(window.runs()).isEqualTo(1);
        assertThat(window.inserted()).isEqualTo(2);
        assertThat(window.productErrors()).isZero();
        assertThat(window.verticalErrors()).isZero();
        assertThat(window.deletesWithheld()).isZero();
        assertThat(window.withheld()).isEmpty();
    }

    @Test
    void historyWrittenBeforeTheOfferDeletesStillReadsAndIsKept() throws Exception {
        // Line written by the code before GOU-4897, copied from its file: no offerDeleted
        Files.writeString(tmp.resolve("state-history.json"), "{\"runs\":[{\"finishedAt\":\"2026-12-18T05:00:00Z\","
                + "\"report\":{\"examined\":120,\"inserted\":3,\"renewed\":4,\"deleted\":0,\"unchanged\":21,"
                + "\"expired\":0,\"rejected\":{\"INVALID_ARGUMENT\":1},\"capped\":false,\"aborted\":false,"
                + "\"failure\":null,\"productErrors\":1,\"verticalErrors\":0,\"deletesWithheld\":92,"
                + "\"deleteGuard\":\"TOO_MANY_DELETES\"}}]}");
        assertThat(stats().lastRuns(DAY).offerDeleted()).isZero();
        // Nor the stock and the alert of GOU-4907: null, not zero, and no alert
        CssSyncReport before = CssSyncHistoryStore.nextTo(stateFile).read().getFirst().report();
        assertThat(before.headlineStock()).isNull();
        assertThat(before.offerDeleteAlert()).isFalse();
        // Nor the delivery times of GOU-4949
        assertThat(before.deliveryBySource()).isNull();

        CssSyncHistoryStore.nextTo(stateFile).append(NOW, new CssSyncReport(120, 0, 0, 95, 25, 0, Map.of(), false,
                false, null, 0, 0, 0, null, 92, true, new CssHeadlineStock(20, 5, 0, 0, 0),
                Map.of("shop-a.fr", new CssHeadlineDelivery(5, 20, 0, 0, 0))));

        // The next run keeps the old line and both are summed
        CssSyncStatsService.SyncWindow window = stats().lastRuns(DAY);
        assertThat(window.runs()).isEqualTo(2);
        assertThat(window.inserted()).isEqualTo(3);
        assertThat(window.deleted()).isEqualTo(95);
        assertThat(window.offerDeleted()).isEqualTo(92);
        assertThat(window.offerDeleteAlerts()).isEqualTo(1);
        assertThat(CssSyncHistoryStore.nextTo(stateFile).read()).extracting(run -> run.report().headlineStock())
                .containsExactly(null, new CssHeadlineStock(20, 5, 0, 0, 0));
        assertThat(window.deletesWithheld()).isEqualTo(92);
        assertThat(window.withheld()).containsExactly(Map.entry("TOO_MANY_DELETES", 1L));
    }

    @Test
    void windowIncludesExactly24HoursAndSurvivesANewBean() throws Exception {
        CssSyncHistoryStore writer = CssSyncHistoryStore.nextTo(stateFile);
        writer.append(NOW.minus(DAY).minusSeconds(60), report(100, 100, 100, Map.of("INVALID_ARGUMENT", 9L)));
        writer.append(NOW.minus(DAY), report(2, 1, 0, Map.of("INVALID_ARGUMENT", 1L)));
        writer.append(NOW.minus(Duration.ofHours(6)), report(3, 0, 4, Map.of("INVALID_ARGUMENT", 2L, "QUOTA", 1L)));

        // New bean on the same files: what a restart sees
        CssSyncStatsService.SyncWindow window = stats().lastRuns(DAY);

        assertThat(window.from()).isEqualTo("2026-12-17T06:00:00Z");
        assertThat(window.runs()).isEqualTo(2);
        assertThat(window.inserted()).isEqualTo(5);
        assertThat(window.renewed()).isEqualTo(1);
        assertThat(window.deleted()).isEqualTo(4);
        assertThat(window.rejected()).containsExactlyEntriesOf(new TreeMap<>(Map.of("INVALID_ARGUMENT", 3L, "QUOTA", 1L)));
        assertThat(window.lastRunAt()).isEqualTo("2026-12-18T00:00:00Z");
    }

    @Test
    void noHistoryGivesAnEmptyWindow() throws Exception {
        CssSyncStatsService.SyncWindow window = stats().lastRuns(DAY);

        assertThat(window.runs()).isZero();
        assertThat(window.rejected()).isEmpty();
        assertThat(window.lastRunAt()).isNull();
    }

    @Test
    void corruptHistoryFailsTheFiguresAndIsReplacedByTheNextRun(CapturedOutput output) throws Exception {
        Path history = tmp.resolve("state-history.json");
        Files.writeString(history, "{\"runs\":[{\"finishedAt\":");

        // Strict read for the figures (GOU-4498): a failure, not an empty history
        assertThatThrownBy(() -> stats().lastRuns(DAY)).isInstanceOf(IOException.class);

        // Lenient read of the write side unchanged (GOU-4497): ignored with a WARN, replaced by the next run
        CssSyncHistoryStore.nextTo(stateFile).append(NOW, report(1, 0, 0, Map.of()));
        assertThat(output).contains("WARN").contains("history").contains("unreadable");
        assertThat(stats().lastRuns(DAY).runs()).isEqualTo(1);
    }

    @Test
    void historyWithAnInvalidInstantFailsTheFigures() throws Exception {
        Files.writeString(tmp.resolve("state-history.json"), "{\"runs\":[{\"finishedAt\":\"yesterday\",\"report\":"
                + "{\"examined\":1,\"inserted\":1,\"renewed\":0,\"deleted\":0,\"unchanged\":0,\"expired\":0,"
                + "\"rejected\":{},\"capped\":false,\"aborted\":false}}]}");

        assertThatThrownBy(() -> stats().lastRuns(DAY)).isInstanceOf(IOException.class);
    }

    @Test
    void runWithAnInvalidInstantIsSkippedByTheWriteSide(CapturedOutput output) throws Exception {
        String report = "{\"examined\":1,\"inserted\":1,\"renewed\":0,\"deleted\":0,\"unchanged\":0,\"expired\":0,"
                + "\"rejected\":{},\"capped\":false,\"aborted\":false}";
        Files.writeString(tmp.resolve("state-history.json"),
                "{\"runs\":[{\"finishedAt\":\"yesterday\",\"report\":" + report + "}]}");
        CssSyncHistoryStore store = CssSyncHistoryStore.nextTo(stateFile);

        // GOU-4509: a single invalid run is not left to the sort, it is skipped with a WARN
        assertThat(store.load()).isEmpty();
        assertThat(output).contains("WARN").contains("invalid end yesterday");

        store.append(NOW, report(1, 0, 0, Map.of()));
        assertThat(store.read()).extracting(CssSyncHistoryStore.Run::finishedAt).containsExactly(NOW.toString());
    }

    @Test
    void onlyTheInvalidRunIsSkippedByTheWriteSide() throws Exception {
        String report = "{\"examined\":1,\"inserted\":1,\"renewed\":0,\"deleted\":0,\"unchanged\":0,\"expired\":0,"
                + "\"rejected\":{},\"capped\":false,\"aborted\":false}";
        String valid = NOW.minus(Duration.ofHours(1)).toString();
        Files.writeString(tmp.resolve("state-history.json"), "{\"runs\":[{\"finishedAt\":\"yesterday\",\"report\":"
                + report + "},{\"finishedAt\":\"" + valid + "\",\"report\":" + report + "}]}");

        assertThat(CssSyncHistoryStore.nextTo(stateFile).load()).extracting(CssSyncHistoryStore.Run::finishedAt)
                .containsExactly(valid);
    }

    @ParameterizedTest
    @ValueSource(strings = { "null", "{\"runs\":null}", "{\"runs\":[null]}",
            "{\"runs\":[{\"finishedAt\":\"2026-12-18T10:00:00Z\",\"report\":null}]}",
            "{\"runs\":[{\"finishedAt\":null,\"report\":{\"inserted\":1}}]}",
            "{\"runs\":[{\"report\":{\"inserted\":1}}]}" })
    void malformedHistoryFailsTheFiguresButNotTheWriteSide(String content) throws Exception {
        Files.writeString(tmp.resolve("state-history.json"), content);

        assertThatThrownBy(() -> stats().lastRuns(DAY)).isInstanceOf(IOException.class);
        // load() unchanged (GOU-4497): skips what it cannot use, the next run replaces the file
        assertThat(CssSyncHistoryStore.nextTo(stateFile).load()).isEmpty();
    }

    @Test
    void historyPathThatIsADirectoryFailsTheFigures() throws Exception {
        Files.createDirectories(tmp.resolve("state-history.json"));

        assertThatThrownBy(() -> stats().lastRuns(DAY)).isInstanceOf(IOException.class);
        assertThat(CssSyncHistoryStore.nextTo(stateFile).load()).isEmpty();
    }

    @Test
    void entriesWithoutVerticalAndFullyExpiredVerticalsAreExplicit(CapturedOutput output) throws Exception {
        Map<String, CssSyncState.Entry> entries = new TreeMap<>();
        entries.put("4006381333931", new CssSyncState.Entry("f", null, "2026-12-17T06:00:00Z", "2026-12-20T06:00:00Z"));
        entries.put("4006381333948", new CssSyncState.Entry("f", "", "2026-12-17T06:00:00Z", "2026-12-20T06:00:00Z"));
        entries.put("4006381333955", new CssSyncState.Entry("f", "tv", "2026-12-14T06:00:00Z", "2026-12-17T06:00:00Z"));
        new CssSyncStateStore(stateFile).save(new CssSyncState(entries));

        CssSyncStatsService.HeldProducts held = stats().heldProducts(DAY);

        assertThat(held.byVertical()).containsExactlyEntriesOf(
                new TreeMap<>(Map.of(CssSyncStatsService.UNKNOWN_VERTICAL, 2L, "tv", 0L)));
        assertThat(held.expired()).isEqualTo(1);
        assertThat(output).contains("WARN").contains("2 entries without vertical").doesNotContain("400638");
    }

    @Test
    void historyIsBoundedByRetentionAndCount() throws Exception {
        Path file = tmp.resolve("bounded.json");
        CssSyncHistoryStore store = new CssSyncHistoryStore(file, Duration.ofDays(30), 3);
        store.append(NOW.minus(Duration.ofDays(33)), report(1, 0, 0, Map.of())); // 31 days before the next run
        store.append(NOW.minus(Duration.ofDays(2)), report(2, 0, 0, Map.of()));
        assertThat(store.load()).extracting(r -> r.report().inserted()).containsExactly(2L);

        for (int i = 3; i <= 6; i++) {
            store.append(NOW.minus(Duration.ofDays(1)).plusSeconds(i), report(i, 0, 0, Map.of()));
        }
        assertThat(store.load()).extracting(r -> r.report().inserted()).containsExactly(4L, 5L, 6L);
        assertThat(file.resolveSibling("bounded.json.tmp")).doesNotExist();
    }

    @Test
    void heldProductsAreCountedByVerticalWithoutGtin() throws Exception {
        Map<String, CssSyncState.Entry> entries = new TreeMap<>();
        entries.put("4006381333931", new CssSyncState.Entry("f", "tv", "2026-12-16T06:00:00Z", "2026-12-18T12:00:00Z"));
        entries.put("4006381333948", new CssSyncState.Entry("f", "tv", "2026-12-17T06:00:00Z", "2026-12-20T06:00:00Z"));
        entries.put("4006381333955", new CssSyncState.Entry("f", "fridge", "2026-12-17T06:00:00Z", "2026-12-19T06:00:00Z"));
        entries.put("4006381333962", new CssSyncState.Entry("f", "fridge", "2026-12-14T06:00:00Z", "2026-12-17T06:00:00Z"));
        new CssSyncStateStore(stateFile).save(new CssSyncState(entries));

        CssSyncStatsService.HeldProducts held = stats().heldProducts(DAY);

        assertThat(held.byVertical()).containsExactlyEntriesOf(new TreeMap<>(Map.of("fridge", 1L, "tv", 2L)));
        assertThat(held.expiringSoon()).isEqualTo(2); // 12:00 today and exactly 24 h, not 48 h
        assertThat(held.expired()).isEqualTo(1);
        String exposed = new ObjectMapper().writeValueAsString(held)
                + new ObjectMapper().writeValueAsString(stats().lastRuns(DAY));
        assertThat(exposed).doesNotContain("400638");
    }

    @Test
    void missingStateGivesNoHeldProduct() throws Exception {
        CssSyncStatsService.HeldProducts held = stats().heldProducts(DAY);

        assertThat(held.byVertical()).isEmpty();
        assertThat(held.expiringSoon()).isZero();
        assertThat(held.expired()).isZero();
    }
}
