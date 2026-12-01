package org.open4goods.services.referencedatasets.model;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;

/**
 * State snapshot of one reference source, kept on disk between two runs (ADR 0021, amendment
 * of 2026-11-15): identifier, content hash and state of each record, plus the row count used
 * by the {@code min-rows-ratio} guard.
 *
 * @param sourceId identifier of the source, e.g. {@code fr-indice-durabilite}
 * @param takenAt  date of the run that produced the snapshot
 * @param rowCount number of records read by that run
 * @param entries  record identifier to its entry
 */
public record ReferenceSnapshot(String sourceId, Instant takenAt, long rowCount, Map<String, SnapshotEntry> entries) {

    public ReferenceSnapshot {
        Objects.requireNonNull(sourceId, "sourceId");
        entries = entries == null ? Map.of() : Map.copyOf(entries);
    }
}
