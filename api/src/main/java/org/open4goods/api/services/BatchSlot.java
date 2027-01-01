package org.open4goods.api.services;

import org.slf4j.Logger;

/**
 * The single place of the batch, in memory (one api instance): held from the claim to the release, by any thread. A
 * claim fails at once while it is held; the scheduled batch waits for it instead, and goes before any later claim
 * (GOU-5091).
 */
final class BatchSlot {

	/** Name of the batch in progress, {@code null} when the place is free. */
	private String running;

	/** Name of the batch waiting for the place, {@code null} without one. */
	private String waiting;

	/**
	 * Takes the place, or fails at once.
	 *
	 * @param batch name of the batch to run
	 * @throws BatchAlreadyRunningException if a batch runs, or waits for the place just released
	 */
	synchronized void claim(String batch) {
		String busy = running != null ? running : waiting;
		if (busy != null) {
			throw new BatchAlreadyRunningException(busy);
		}
		running = batch;
	}

	/**
	 * Takes the place, after the end of the batch in progress if there is one.
	 *
	 * @param batch  name of the batch to run
	 * @param logger where the wait is logged in WARN
	 * @throws InterruptedException if the thread is interrupted while it waits: the place is then not taken
	 */
	synchronized void waitAndClaim(String batch, Logger logger) throws InterruptedException {
		if (running != null) {
			waiting = batch;
			logger.warn("Batch waiting: {} starts at the end of {}", batch, running);
			try {
				while (running != null) {
					wait();
				}
			} finally {
				waiting = null;
			}
		}
		running = batch;
	}

	/** Frees the place. */
	synchronized void release() {
		running = null;
		notifyAll();
	}

	/**
	 * @return the name of the batch in progress, or of the one about to take the place just released, {@code null}
	 *         when a {@link #claim} would succeed
	 */
	synchronized String running() {
		return running != null ? running : waiting;
	}
}
