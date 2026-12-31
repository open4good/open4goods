package org.open4goods.services.referencedatasets.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.services.referencedatasets.model.EntryState;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.model.ReferenceSnapshot;
import org.open4goods.services.referencedatasets.model.ReferenceSnapshotDiff;
import org.open4goods.services.referencedatasets.model.SnapshotEntry;

class ReferenceSnapshotServiceTest {

    private static final String SOURCE = "fr-indice-durabilite";
    private static final Instant NOW = Instant.parse("2026-12-01T04:30:00Z");

    @TempDir
    Path folder;

    private ReferenceSnapshotService service;

    @BeforeEach
    void setUp() {
        service = new ReferenceSnapshotService(folder, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    @Test
    void firstRunAddsEveryRecord() throws Exception {
        ReferenceImportReport report = new ReferenceImportReport(SOURCE);

        ReferenceSnapshotDiff diff = service.diff(SOURCE, Stream.of(record("a", "7.1"), record("b", "6.4")), 0.8, report);

        assertThat(diff.added()).containsExactlyInAnyOrder("a", "b");
        assertThat(diff.changed()).isEmpty();
        assertThat(diff.removed()).isEmpty();
        assertThat(diff.toProject()).containsExactlyInAnyOrder("a", "b");
        assertThat(diff.rowCount()).isEqualTo(2);
        assertThat(report.isAborted()).isFalse();
    }

    @Test
    void diffSortsNewChangedRetriedUnchangedAndRemovedRecords() throws Exception {
        ReferenceRecord unchanged = record("unchanged", "7.1");
        ReferenceRecord changed = record("changed", "6.4");
        ReferenceRecord pending = record("pending", "5.0");
        ReferenceRecord ending = record("ending", "8.0");
        service.save(new ReferenceSnapshot(SOURCE, NOW, 5, Map.of(
                "unchanged", new SnapshotEntry(service.contentHash(unchanged), EntryState.PROJECTED),
                "changed", new SnapshotEntry(service.contentHash(changed), EntryState.PROJECTED),
                "pending", new SnapshotEntry(service.contentHash(pending), EntryState.PENDING),
                "ending", new SnapshotEntry(service.contentHash(ending), EntryState.PROJECTED),
                "gone", new SnapshotEntry("0000", EntryState.PROJECTED))));
        ReferenceImportReport report = new ReferenceImportReport(SOURCE);

        ReferenceSnapshotDiff diff = service.diff(SOURCE, Stream.of(
                unchanged,
                record("changed", "6.5"),
                pending,
                withState(ending, RecordState.ENDED),
                record("new", "4.2")), 0.8, report);

        assertThat(diff.added()).containsExactly("new");
        assertThat(diff.changed()).containsExactlyInAnyOrder("changed", "ending");
        assertThat(diff.retried()).containsExactly("pending");
        assertThat(diff.unchanged()).containsExactly("unchanged");
        assertThat(diff.removed()).containsExactly("gone");
        assertThat(diff.toProject()).containsExactlyInAnyOrder("new", "changed", "ending", "pending");
        assertThat(report.getRemoved()).isEqualTo(1);
    }

    /**
     * GOU-5535: the hash of a record of a source already in service, computed outside this class. Another value
     * projects every record of every source again at the next pass: {@code PROJECTION_VERSION} is the way to ask it.
     */
    @Test
    void contentHashOfAnExistingRecordStaysTheSame() {
        ReferenceRecord record = new ReferenceRecord("1", Set.of("3760123456784"), "ACME", Set.of("WM-1"),
                "washing-machine", Map.of("DURABILITY_INDEX", "7.4"), Map.of(), "https://example.org/1",
                Instant.parse("2026-11-30T00:00:00Z"), RecordState.ACTIVE);
        ReferenceRecord readLater = new ReferenceRecord(record.sourceRecordId(), record.gtins(), record.brand(),
                record.models(), record.category(), record.attributes(), record.payload(), record.recordUrl(),
                record.sourceUpdatedAt(), record.state(), Instant.parse("2026-12-29T08:00:00Z"));

        assertThat(service.contentHash(record)).isEqualTo("b8bc4f5854bb20e6528ebfb44108e7dbb6254d29607511d84eb7168197216d48");
        assertThat(service.contentHash(readLater)).isEqualTo("b8bc4f5854bb20e6528ebfb44108e7dbb6254d29607511d84eb7168197216d48");
        // GOU-5536: the images count only when there are some, and their order is the one of the page
        List<String> images = List.of("https://example.org/1.webp", "https://example.org/2.webp");
        assertThat(service.contentHash(withImages(record, List.of()))).isEqualTo(service.contentHash(record));
        assertThat(service.contentHash(withImages(record, images))).isNotEqualTo(service.contentHash(record))
                .isNotEqualTo(service.contentHash(withImages(record, images.reversed())));
    }

    private static ReferenceRecord withImages(ReferenceRecord record, List<String> images) {
        return new ReferenceRecord(record.sourceRecordId(), record.gtins(), record.brand(), record.models(),
                record.category(), record.attributes(), record.payload(), record.recordUrl(), record.sourceUpdatedAt(),
                record.state(), record.retrievedAt(), images);
    }

    @Test
    void contentHashIgnoresSetAndMapOrderButNotValues() {
        Set<String> gtins = new LinkedHashSet<>(List.of("3700000000001", "3700000000002"));
        Set<String> reversed = new LinkedHashSet<>(List.of("3700000000002", "3700000000001"));
        Map<String, String> attributes = new LinkedHashMap<>();
        attributes.put("note_id", "7.1");
        attributes.put("marque", "ACME");
        Map<String, String> reordered = new LinkedHashMap<>();
        reordered.put("marque", "ACME");
        reordered.put("note_id", "7.1");

        String hash = service.contentHash(new ReferenceRecord("a", gtins, "ACME", Set.of(), "TV", attributes, Map.of(), null, null, null));
        String sameContent = service.contentHash(new ReferenceRecord("a", reversed, "ACME", Set.of(), "TV", reordered, Map.of(), null, null, null));
        String otherCategory = service.contentHash(new ReferenceRecord("a", gtins, "ACME", Set.of(), "WASHING_MACHINE", attributes, Map.of(), null, null, null));

        assertThat(hash).hasSize(64).isEqualTo(sameContent).isNotEqualTo(otherCategory);
    }

    /**
     * GOU-4166: a record projected by the previous method (hash without {@code PROJECTION_VERSION}) is changed on
     * the next pass, so that it is projected again in full.
     */
    @Test
    void recordHashedByThePreviousProjectionMethodIsProjectedAgain() throws Exception {
        ReferenceRecord record = new ReferenceRecord("a", Set.of("3700000000001"), "ACME", Set.of(), "TV",
                Map.of("note_id", "7.1"), Map.of(), null, null, null);
        // SHA-256 of the canonical form of this record as written before GOU-4166.
        String previousHash = "d13de09c85f740dee89e7bb269381bc517bdc72232827d9eb56ff2b0ecd929a9";
        service.save(new ReferenceSnapshot(SOURCE, NOW, 1,
                Map.of("a", new SnapshotEntry(previousHash, EntryState.PROJECTED))));

        ReferenceSnapshotDiff diff = service.diff(SOURCE, Stream.of(record), 0.8, new ReferenceImportReport(SOURCE));

        assertThat(diff.changed()).containsExactly("a");
        assertThat(diff.unchanged()).isEmpty();
    }

    @Test
    void duplicateRecordIdKeepsTheFirstAndIsReported() throws Exception {
        ReferenceImportReport report = new ReferenceImportReport(SOURCE);

        ReferenceSnapshotDiff diff = service.diff(SOURCE, Stream.of(record("a", "7.1"), record("a", "2.0")), 0.8, report);

        assertThat(diff.rowCount()).isEqualTo(1);
        assertThat(diff.current().get("a").contentHash()).isEqualTo(service.contentHash(record("a", "7.1")));
        assertThat(report.getRejected()).containsEntry(ReferenceImportReport.REJECTED_DUPLICATE_RECORD_ID, 1L);
    }

    @Test
    void minRowsRatioStopsTheRunBeforeAnyWrite() throws Exception {
        service.save(snapshotOf(records(100)));
        Path file = service.snapshotFile(SOURCE);
        byte[] before = Files.readAllBytes(file);
        ReferenceImportReport report = new ReferenceImportReport(SOURCE);

        assertThatThrownBy(() -> service.diff(SOURCE, records(79).stream(), 0.8, report))
                .isInstanceOf(ReferenceRowCountException.class)
                .hasMessageContaining("read 79 rows")
                .hasMessageContaining("0.80 x 100");

        assertThat(report.isAborted()).isTrue();
        assertThat(report.getAbortReason()).contains("before any write");
        assertThat(report.getFinishedAt()).isNotNull();
        assertThat(Files.readAllBytes(file)).isEqualTo(before);
        try (Stream<Path> files = Files.list(folder)) {
            assertThat(files).containsExactly(file);
        }
    }

    @Test
    void minRowsRatioLetsAnAllowedLossThrough() throws Exception {
        service.save(snapshotOf(records(100)));

        ReferenceSnapshotDiff diff = service.diff(SOURCE, records(80).stream(), 0.8, new ReferenceImportReport(SOURCE));

        assertThat(diff.removed()).hasSize(20);
    }

    @Test
    void minRowsRatioZeroDisablesTheGuard() throws Exception {
        service.save(snapshotOf(records(100)));

        ReferenceSnapshotDiff diff = service.diff(SOURCE, Stream.empty(), 0, new ReferenceImportReport(SOURCE));

        assertThat(diff.removed()).hasSize(100);
    }

    @Test
    void nextSnapshotKeepsOutcomesPreviousStatesAndDropsRemovedRecords() throws Exception {
        ReferenceRecord unchanged = record("unchanged", "7.1");
        ReferenceRecord pending = record("pending", "5.0");
        ReferenceSnapshot previous = new ReferenceSnapshot(SOURCE, NOW.minusSeconds(86400), 3, Map.of(
                "unchanged", new SnapshotEntry(service.contentHash(unchanged), EntryState.PROJECTED),
                "pending", new SnapshotEntry(service.contentHash(pending), EntryState.PENDING),
                "gone", new SnapshotEntry("0000", EntryState.PROJECTED)));
        service.save(previous);
        ReferenceSnapshotDiff diff = service.diff(SOURCE, Stream.of(unchanged, pending, record("projected", "6.0"),
                record("unknown", "3.0"), withState(record("ended", "1.0"), RecordState.ENDED)), 0.5,
                new ReferenceImportReport(SOURCE));

        ReferenceSnapshot next = service.next(previous, diff, Map.of("projected", EntryState.PROJECTED));

        assertThat(next.takenAt()).isEqualTo(NOW);
        assertThat(next.rowCount()).isEqualTo(5);
        assertThat(next.entries()).doesNotContainKey("gone");
        assertThat(next.entries().get("unchanged").state()).isEqualTo(EntryState.PROJECTED);
        assertThat(next.entries().get("pending").state()).isEqualTo(EntryState.PENDING);
        assertThat(next.entries().get("projected").state()).isEqualTo(EntryState.PROJECTED);
        assertThat(next.entries().get("unknown").state()).isEqualTo(EntryState.PENDING);
        assertThat(next.entries().get("ended").state()).isEqualTo(EntryState.ENDED);
        assertThat(next.entries().get("projected").contentHash()).isEqualTo(service.contentHash(record("projected", "6.0")));
    }

    @Test
    void saveReplacesTheSnapshotAtomicallyAndLoadsItBack() throws Exception {
        service.save(snapshotOf(records(3)));
        ReferenceSnapshot second = snapshotOf(records(5));

        service.save(second);

        assertThat(service.load(SOURCE)).contains(second);
        try (Stream<Path> files = Files.list(folder)) {
            assertThat(files).containsExactly(folder.resolve(SOURCE + ".json"));
        }
    }

    @Test
    void loadIsEmptyBeforeTheFirstRun() throws Exception {
        assertThat(service.load(SOURCE)).isEmpty();
    }

    @Test
    void unreadableSnapshotIsAnIoError() throws Exception {
        Files.writeString(folder.resolve(SOURCE + ".json"), "{not json");

        assertThatThrownBy(() -> service.load(SOURCE)).isInstanceOf(IOException.class);
    }

    @Test
    void sourceIdOutsideTheIdentifierPatternIsRefused() {
        assertThatThrownBy(() -> service.snapshotFile("../etc/passwd")).isInstanceOf(IllegalArgumentException.class);
    }

    private ReferenceSnapshot snapshotOf(List<ReferenceRecord> records) {
        Map<String, SnapshotEntry> entries = new LinkedHashMap<>();
        records.forEach(r -> entries.put(r.sourceRecordId(), new SnapshotEntry(service.contentHash(r), EntryState.PROJECTED)));
        return new ReferenceSnapshot(SOURCE, NOW, records.size(), entries);
    }

    private static List<ReferenceRecord> records(int count) {
        return IntStream.range(0, count).mapToObj(i -> record("r" + i, "5." + i)).toList();
    }

    private static ReferenceRecord record(String id, String score) {
        return new ReferenceRecord(id, Set.of("3700000000001"), "ACME", Set.of("M-" + id), "TV",
                Map.of("note_id", score), Map.of(), "https://example.org/" + id, Instant.parse("2026-11-30T00:00:00Z"),
                RecordState.ACTIVE);
    }

    private static ReferenceRecord withState(ReferenceRecord r, RecordState state) {
        return new ReferenceRecord(r.sourceRecordId(), r.gtins(), r.brand(), r.models(), r.category(), r.attributes(),
                r.payload(), r.recordUrl(), r.sourceUpdatedAt(), state);
    }
}
