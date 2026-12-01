package org.open4goods.services.referencedatasets.model;

/**
 * State of a record as published by its source.
 */
public enum RecordState {
    /** The record is in force. */
    ACTIVE,
    /** The source marks the record as ended (withdrawn index, closed recall...). */
    ENDED
}
