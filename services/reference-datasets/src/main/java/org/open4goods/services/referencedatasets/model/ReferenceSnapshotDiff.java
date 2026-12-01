package org.open4goods.services.referencedatasets.model;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;

/**
 * Difference between the records of a run and the previous {@link ReferenceSnapshot}.
 * Every record of the run is in exactly one of {@code added}, {@code changed}, {@code retried}
 * and {@code unchanged}.
 *
 * @param sourceId  identifier of the source
 * @param rowCount  number of records read by the run
 * @param current   record identifier to its content hash and state in this run
 * @param added     records absent from the previous snapshot
 * @param changed   records whose content hash differs (a state change is a content change)
 * @param retried   records with the same hash, left {@link EntryState#PENDING} by the previous run
 * @param unchanged records with the same hash, already {@link EntryState#PROJECTED} or {@link EntryState#ENDED}
 * @param removed   records of the previous snapshot absent from this run
 */
public record ReferenceSnapshotDiff(
        String sourceId,
        long rowCount,
        Map<String, CurrentRecord> current,
        Set<String> added,
        Set<String> changed,
        Set<String> retried,
        Set<String> unchanged,
        Set<String> removed) {

    /**
     * Content hash and state of a record read by the run.
     *
     * @param contentHash content hash of the record
     * @param state       state of the record in its source
     */
    public record CurrentRecord(String contentHash, RecordState state) {
    }

    public ReferenceSnapshotDiff {
        current = Map.copyOf(current);
        added = Set.copyOf(added);
        changed = Set.copyOf(changed);
        retried = Set.copyOf(retried);
        unchanged = Set.copyOf(unchanged);
        removed = Set.copyOf(removed);
    }

    /**
     * @return the records the projection must read and write: added, changed and retried
     */
    public Set<String> toProject() {
        Set<String> ids = new HashSet<>(added);
        ids.addAll(changed);
        ids.addAll(retried);
        return Set.copyOf(ids);
    }
}
