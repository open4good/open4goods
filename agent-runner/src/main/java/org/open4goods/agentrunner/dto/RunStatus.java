package org.open4goods.agentrunner.dto;

/**
 * Lifecycle of a run.
 */
public enum RunStatus {
    /** Accepted, waiting for a free slot. */
    QUEUED,
    /** CLI process running. */
    RUNNING,
    /** Finished with a valid result. */
    SUCCEEDED,
    /** Finished without a valid result (see {@code error}). */
    FAILED,
    /** Killed by the wall-clock timeout. */
    TIMED_OUT
}
