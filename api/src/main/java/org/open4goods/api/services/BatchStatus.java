package org.open4goods.api.services;

import java.time.Instant;

/**
 * Answer of {@code GET /batch/status} (GOU-5867).
 *
 * @param commit    full SHA of the code running, null when it was built without git
 * @param startedAt start of the api process
 * @param running   name of the batch in progress, complete or of one vertical, null without one
 * @param lastRun   current or last batch started by {@code POST /batch/{vertical}} since the start of the api
 */
public record BatchStatus(String commit, Instant startedAt, String running, OnDemandBatchStatus lastRun) {
}
