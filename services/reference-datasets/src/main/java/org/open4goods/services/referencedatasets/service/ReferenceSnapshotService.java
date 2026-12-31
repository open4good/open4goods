package org.open4goods.services.referencedatasets.service;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;

import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.open4goods.services.referencedatasets.model.EntryState;
import org.open4goods.services.referencedatasets.model.RecordState;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.model.ReferenceSnapshot;
import org.open4goods.services.referencedatasets.model.ReferenceSnapshotDiff;
import org.open4goods.services.referencedatasets.model.ReferenceSnapshotDiff.CurrentRecord;
import org.open4goods.services.referencedatasets.model.SnapshotEntry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.StreamWriteFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Keeps one state snapshot per reference source on disk, {@code <folder>/<sourceId>.json}
 * (ADR 0021, amendment of 2026-11-15), and diffs each run against it.
 * <p>
 * A run goes: {@link #diff(String, Stream, double, ReferenceImportReport)} reads the records,
 * applies the {@code min-rows-ratio} guard and returns what to project, without writing
 * anything; the projection then builds the {@link #next next snapshot} from its outcomes and
 * {@link #save saves} it atomically.
 */
public class ReferenceSnapshotService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ReferenceSnapshotService.class);

    /**
     * Version of the projection method, part of every content hash: bumping it makes every record
     * changed on the next pass, which projects it again in full. 2: a record replaces the previous
     * contribution of its source instead of merging into it (GOU-4166).
     */
    public static final int PROJECTION_VERSION = 2;

    private final Path folder;
    private final Clock clock;
    private final JsonMapper mapper = JsonMapper.builder().disable(StreamWriteFeature.AUTO_CLOSE_TARGET).build();

    /**
     * @param folder directory of the snapshots, created on first save
     */
    public ReferenceSnapshotService(Path folder) {
        this(folder, Clock.systemUTC());
    }

    /**
     * @param folder directory of the snapshots, created on first save
     * @param clock  clock dating the snapshots
     */
    public ReferenceSnapshotService(Path folder, Clock clock) {
        this.folder = Objects.requireNonNull(folder, "folder");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * @param sourceId identifier of the source
     * @return the snapshot file of the source
     * @throws IllegalArgumentException when the identifier is not a valid source identifier
     */
    public Path snapshotFile(String sourceId) {
        if (sourceId == null || !ReferenceDatasetsProperties.ID_PATTERN.matcher(sourceId).matches()) {
            throw new IllegalArgumentException("Invalid reference source identifier: " + sourceId);
        }
        return folder.resolve(sourceId + ".json");
    }

    /**
     * @param sourceId identifier of the source
     * @return the last saved snapshot, empty before the first run
     * @throws IOException when the file exists but cannot be read
     */
    public Optional<ReferenceSnapshot> load(String sourceId) throws IOException {
        Path file = snapshotFile(sourceId);
        if (!Files.exists(file)) {
            return Optional.empty();
        }
        try (InputStream in = Files.newInputStream(file)) {
            return Optional.of(mapper.readValue(in, ReferenceSnapshot.class));
        } catch (RuntimeException e) {
            throw new IOException("Unreadable reference snapshot " + file, e);
        }
    }

    /**
     * Reads the records of a run and diffs them against the saved snapshot, without writing
     * anything. A record whose identifier was already read is rejected as
     * {@link ReferenceImportReport#REJECTED_DUPLICATE_RECORD_ID}: the first one wins. A record of the snapshot the
     * provider could not read ({@link ReferenceImportReport#unreadable}) stays as it was: it is not removed.
     *
     * @param sourceId     identifier of the source
     * @param records      records of the run; the caller closes the stream
     * @param minRowsRatio minimum ratio of the previous row count, {@code 0} disables the guard
     * @param report       counters of the run, receives the removed count or the abort reason
     * @return the diff
     * @throws ReferenceRowCountException when the run lost too many rows: nothing must be written
     * @throws IOException                when the previous snapshot cannot be read
     */
    public ReferenceSnapshotDiff diff(String sourceId, Stream<ReferenceRecord> records, double minRowsRatio,
            ReferenceImportReport report) throws IOException, ReferenceRowCountException {
        ReferenceSnapshot previous = load(sourceId).orElse(null);
        Map<String, CurrentRecord> current = new LinkedHashMap<>();
        records.forEach(record -> {
            if (current.containsKey(record.sourceRecordId())) {
                report.reject(ReferenceImportReport.REJECTED_DUPLICATE_RECORD_ID);
                return;
            }
            current.put(record.sourceRecordId(), new CurrentRecord(contentHash(record), record.state()));
        });
        if (previous != null) {
            report.getUnreadable().stream().filter(previous.entries()::containsKey).forEach(id -> current.putIfAbsent(id,
                    new CurrentRecord(previous.entries().get(id).contentHash(), RecordState.ACTIVE)));
        }
        try {
            checkRowCount(sourceId, previous, current.size(), minRowsRatio);
        } catch (ReferenceRowCountException e) {
            report.abort(e.getMessage());
            throw e;
        }
        ReferenceSnapshotDiff diff = diff(sourceId, previous, current);
        report.removed(diff.removed().size());
        return diff;
    }

    /**
     * Compares the records of a run with the previous snapshot.
     *
     * @param sourceId identifier of the source
     * @param previous previous snapshot, {@code null} before the first run
     * @param current  record identifier to its hash and state in this run
     * @return the diff
     */
    public ReferenceSnapshotDiff diff(String sourceId, ReferenceSnapshot previous, Map<String, CurrentRecord> current) {
        Map<String, SnapshotEntry> before = previous == null ? Map.of() : previous.entries();
        Set<String> added = new HashSet<>();
        Set<String> changed = new HashSet<>();
        Set<String> retried = new HashSet<>();
        Set<String> unchanged = new HashSet<>();
        current.forEach((id, record) -> {
            SnapshotEntry entry = before.get(id);
            if (entry == null) {
                added.add(id);
            } else if (!entry.contentHash().equals(record.contentHash())) {
                changed.add(id);
            } else if (entry.state() == EntryState.PENDING) {
                retried.add(id);
            } else {
                unchanged.add(id);
            }
        });
        Set<String> removed = new HashSet<>(before.keySet());
        removed.removeAll(current.keySet());
        return new ReferenceSnapshotDiff(sourceId, current.size(), current, added, changed, retried, unchanged, removed);
    }

    /**
     * Applies the {@code min-rows-ratio} guard.
     *
     * @param sourceId     identifier of the source
     * @param previous     previous snapshot, {@code null} before the first run
     * @param rowCount     row count of this run
     * @param minRowsRatio minimum ratio of the previous row count, {@code 0} disables the guard
     * @throws ReferenceRowCountException when {@code rowCount < previous.rowCount * minRowsRatio}
     */
    public static void checkRowCount(String sourceId, ReferenceSnapshot previous, long rowCount, double minRowsRatio)
            throws ReferenceRowCountException {
        if (previous == null || previous.rowCount() <= 0 || minRowsRatio <= 0) {
            return;
        }
        if (rowCount < previous.rowCount() * minRowsRatio) {
            throw new ReferenceRowCountException(sourceId, previous.rowCount(), rowCount, minRowsRatio);
        }
    }

    /**
     * Builds the snapshot to save after the projection. A record keeps its projection outcome
     * when it has one, otherwise its previous state when unchanged; a record never projected is
     * {@link EntryState#ENDED} when ended in its source, {@link EntryState#PENDING} otherwise.
     * Removed records leave the snapshot.
     *
     * @param previous previous snapshot, {@code null} before the first run
     * @param diff     diff of the run
     * @param outcomes state reached by each projected record
     * @return the next snapshot, dated now
     */
    public ReferenceSnapshot next(ReferenceSnapshot previous, ReferenceSnapshotDiff diff, Map<String, EntryState> outcomes) {
        Map<String, SnapshotEntry> before = previous == null ? Map.of() : previous.entries();
        Map<String, SnapshotEntry> entries = new HashMap<>();
        diff.current().forEach((id, record) -> {
            EntryState state = outcomes.get(id);
            if (state == null && (diff.unchanged().contains(id) || diff.retried().contains(id))) {
                state = before.get(id).state();
            }
            if (state == null) {
                state = record.state() == RecordState.ENDED ? EntryState.ENDED : EntryState.PENDING;
            }
            entries.put(id, new SnapshotEntry(record.contentHash(), state));
        });
        return new ReferenceSnapshot(diff.sourceId(), clock.instant(), diff.rowCount(), entries);
    }

    /**
     * Snapshot of a source whose values are being removed from the products: the projected records are
     * {@link EntryState#PENDING} again, so that enabling the source projects them as they were.
     *
     * @param previous snapshot before the removal
     * @return the next snapshot, dated now
     */
    public ReferenceSnapshot retracted(ReferenceSnapshot previous) {
        Map<String, SnapshotEntry> entries = new HashMap<>();
        previous.entries().forEach((id, entry) -> entries.put(id, entry.state() == EntryState.PROJECTED
                ? new SnapshotEntry(entry.contentHash(), EntryState.PENDING) : entry));
        return new ReferenceSnapshot(previous.sourceId(), clock.instant(), previous.rowCount(), entries);
    }

    /**
     * Deletes the snapshot of a source, as before its first run.
     *
     * @param sourceId identifier of the source
     * @throws IOException when the file cannot be deleted
     */
    public void delete(String sourceId) throws IOException {
        Files.deleteIfExists(snapshotFile(sourceId));
    }

    /**
     * Saves a snapshot atomically: written and synced to a temporary file of the same folder,
     * then renamed over the previous one, so that a crash never leaves a partial snapshot.
     *
     * @param snapshot snapshot to save
     * @throws IOException when the folder or the file cannot be written; the previous snapshot is kept
     */
    public void save(ReferenceSnapshot snapshot) throws IOException {
        Path target = snapshotFile(snapshot.sourceId());
        Files.createDirectories(folder);
        Path tmp = Files.createTempFile(folder, snapshot.sourceId() + ".", ".tmp");
        try {
            try (FileChannel channel = FileChannel.open(tmp, StandardOpenOption.WRITE, StandardOpenOption.TRUNCATE_EXISTING)) {
                OutputStream out = Channels.newOutputStream(channel);
                mapper.writeValue(out, snapshot);
                out.flush();
                channel.force(true);
            }
            try {
                Files.move(tmp, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                LOGGER.warn("Atomic move not supported in {}, replacing {} non-atomically", folder, target);
                Files.move(tmp, target, StandardCopyOption.REPLACE_EXISTING);
            }
            LOGGER.info("Saved reference snapshot {}: {} rows, {} entries", target, snapshot.rowCount(), snapshot.entries().size());
        } finally {
            Files.deleteIfExists(tmp);
        }
    }

    /**
     * Content hash of a record: SHA-256 of a canonical form of every field but the identifier and the reading date,
     * so that a change of state, value, date or URL is a content change, and the order of sets
     * and maps is not. The images enter it only when there are some. The hash also carries
     * {@link #PROJECTION_VERSION}, so that a change of the projection method projects every record again on the next pass.
     *
     * @param record the record
     * @return lowercase hexadecimal SHA-256
     */
    public String contentHash(ReferenceRecord record) {
        Map<String, Object> canonical = new TreeMap<>();
        canonical.put("gtins", canonical(record.gtins()));
        canonical.put("brand", record.brand());
        canonical.put("models", canonical(record.models()));
        canonical.put("category", record.category());
        canonical.put("attributes", canonical(record.attributes()));
        canonical.put("payload", canonical(record.payload()));
        canonical.put("recordUrl", record.recordUrl());
        canonical.put("sourceUpdatedAt", canonical(record.sourceUpdatedAt()));
        canonical.put("state", record.state().name());
        canonical.put("projection", PROJECTION_VERSION);
        if (!record.images().isEmpty()) {
            canonical.put("images", canonical(record.images()));
        }
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            return HexFormat.of().formatHex(digest.digest(mapper.writeValueAsString(canonical).getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 not available", e);
        }
    }

    private static Object canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> sorted = new TreeMap<>();
            map.forEach((k, v) -> sorted.put(String.valueOf(k), canonical(v)));
            return sorted;
        }
        if (value instanceof Set<?> set) {
            List<Object> items = new ArrayList<>();
            set.forEach(item -> items.add(canonical(item)));
            items.sort((a, b) -> String.valueOf(a).compareTo(String.valueOf(b)));
            return items;
        }
        if (value instanceof Collection<?> collection) {
            List<Object> items = new ArrayList<>();
            collection.forEach(item -> items.add(canonical(item)));
            return items;
        }
        if (value instanceof Instant instant) {
            return instant.toString();
        }
        if (value instanceof Enum<?> e) {
            return e.name();
        }
        return value;
    }
}
