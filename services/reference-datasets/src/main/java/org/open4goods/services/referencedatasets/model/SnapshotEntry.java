package org.open4goods.services.referencedatasets.model;

import java.util.Objects;

/**
 * State of one record in a {@link ReferenceSnapshot}.
 *
 * @param contentHash content hash of the record, see {@code ReferenceSnapshotService#contentHash}
 * @param state       state left by the last projection
 */
public record SnapshotEntry(String contentHash, EntryState state) {

    public SnapshotEntry {
        Objects.requireNonNull(contentHash, "contentHash");
        Objects.requireNonNull(state, "state");
    }
}
