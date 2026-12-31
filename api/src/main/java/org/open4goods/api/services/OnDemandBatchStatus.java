package org.open4goods.api.services;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Snapshot of the current or last batch of one vertical started by {@code POST /batch/{vertical}} (GOU-5867), in memory
 * only. The json leaves the null fields and the empty lists out.
 *
 * @param runId           identifier of the run, null when IDLE; unknown after a restart of the api
 * @param vertical        id of the vertical, null when IDLE
 * @param eprelReplay     whether an EPREL replay of the vertical comes before the batch, null when IDLE
 * @param state           see {@link State}
 * @param startedAt       start of the run
 * @param finishedAt      end of the run, its products written; null while RUNNING
 * @param durationSeconds time between both, null while RUNNING
 * @param rejected        products Elasticsearch refused between the start and the end of the run, those the feeds queued
 *                        meanwhile included. Counted once the products are written, it can be above the {@code rejected=}
 *                        of {@code endLine}, counted when they are queued; null while RUNNING and after an exception
 * @param endLine         {@code Batch of vertical ... : end in ...} line of {@code batch-timings.log}, null when the batch
 *                        did not queue its products
 * @param error           cause of a NOT_INDEXED or FAILED run
 * @param alerts          violations of the ImpactScore checks of this batch
 */
public record OnDemandBatchStatus(
		String runId,
		String vertical,
		Boolean eprelReplay,
		State state,
		Instant startedAt,
		Instant finishedAt,
		Long durationSeconds,
		Long rejected,
		String endLine,
		String error,
		List<ImpactScoreBatchGuard.Violation> alerts) {

	public enum State {
		/** No run since the start of the api. */
		IDLE,
		RUNNING,
		/** The products of the vertical left the indexation queue; {@code rejected} counts those refused. */
		COMPLETED,
		/** Scoring failure, or blocking ImpactScore check: the batch indexed nothing. */
		NOT_INDEXED,
		/**
		 * The products queued before the batch could not be read again, or the EPREL replay failed: the batch did not run.
		 * Or failure of the batch, or its products not written in time.
		 */
		FAILED
	}

	static OnDemandBatchStatus idle() {
		return new OnDemandBatchStatus(null, null, null, State.IDLE, null, null, null, null, null, null, List.of());
	}

	static OnDemandBatchStatus running(String runId, String vertical, boolean eprelReplay, Instant startedAt) {
		return new OnDemandBatchStatus(runId, vertical, eprelReplay, State.RUNNING, startedAt, null, null, null, null, null,
				List.of());
	}

	/**
	 * @param outcome    outcome of the batch of the vertical
	 * @param rejected   products refused since the start of the run
	 * @param notWritten why some products may not be written, null when they all left the queue
	 * @return the final state of this run
	 */
	OnDemandBatchStatus ended(VerticalOutcome outcome, long rejected, String notWritten) {
		if (outcome.notIndexed() != null) {
			return end(State.NOT_INDEXED, rejected, null, outcome.notIndexed(), outcome.alerts());
		}
		return end(notWritten == null ? State.COMPLETED : State.FAILED, rejected, outcome.endLine(), notWritten,
				outcome.alerts());
	}

	/** @return the final state of this run, stopped by an exception */
	OnDemandBatchStatus failed(String cause) {
		return end(State.FAILED, null, null, cause, List.of());
	}

	private OnDemandBatchStatus end(State end, Long refused, String line, String cause,
			List<ImpactScoreBatchGuard.Violation> violations) {
		Instant now = Instant.now();
		return new OnDemandBatchStatus(runId, vertical, eprelReplay, end, startedAt, now,
				Duration.between(startedAt, now).toSeconds(), refused, line, cause, violations);
	}
}
