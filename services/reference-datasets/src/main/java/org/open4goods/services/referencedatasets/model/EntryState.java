package org.open4goods.services.referencedatasets.model;

/**
 * State of a record in a {@link ReferenceSnapshot}, as left by the last projection.
 */
public enum EntryState {
    /** Projected onto its product: unchanged content is skipped at the next run. */
    PROJECTED,
    /** Not projected yet (unknown product in {@code ENRICH_EXISTING}): retried at each run. */
    PENDING,
    /** The record is {@link RecordState#ENDED} and its data was handled as such. */
    ENDED
}
