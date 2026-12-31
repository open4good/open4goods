package org.open4goods.api.services;

import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Makes a long background work wait while a batch runs, complete or of one vertical (GOU-5871). The feed reads, the
 * backups, the open data and the resource cleanup, which hold {@link BatchRunningMarker} too, make nothing wait.
 *
 * <p>The wait ends once the products of the batch are written. The search shows them only after the next refresh of the
 * index: a caller that then reads products to write them refreshes it first.
 */
public class BatchPause {

	private static final Logger logger = LoggerFactory.getLogger(BatchPause.class);

	/** Delay between two checks: also the longest a stop of the api waits for this one. */
	private static final Duration CHECK_INTERVAL = Duration.ofSeconds(1);

	private final Supplier<String> runningBatch;
	private final Duration checkInterval;

	/** @param runningBatch name of the batch in progress, null without one ({@code BatchService::runningBatch}) */
	public BatchPause(Supplier<String> runningBatch) {
		this(runningBatch, CHECK_INTERVAL);
	}

	BatchPause(Supplier<String> runningBatch, Duration checkInterval) {
		this.runningBatch = Objects.requireNonNull(runningBatch, "runningBatch");
		this.checkInterval = Objects.requireNonNull(checkInterval, "checkInterval");
	}

	/**
	 * Waits until no batch runs. Returns at once, without log, when none does.
	 *
	 * @param paused    what waits, for the INFO lines
	 * @param stopping  true once the api stops
	 * @param meanwhile called at each check during the wait; its failure is logged, once per series of failures, and
	 *                  never ends the wait
	 * @return the time waited, zero without wait
	 * @throws CancellationException if the api stops, or the thread is interrupted, during the wait
	 */
	public Duration awaitNoBatch(String paused, BooleanSupplier stopping, Runnable meanwhile) {
		String batch = runningBatch.get();
		if (batch == null) {
			return Duration.ZERO;
		}
		long started = System.nanoTime();
		logger.info("{} paused: {} in progress", paused, batch);
		boolean failing = false;
		do {
			if (stopping.getAsBoolean()) {
				throw new CancellationException("The api stops");
			}
			try {
				meanwhile.run();
				failing = false;
			} catch (RuntimeException e) {
				if (!failing) {
					logger.error("Task run during the pause of {} failed, the pause goes on", paused, e);
				}
				failing = true;
			}
			try {
				Thread.sleep(checkInterval);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				throw (CancellationException) new CancellationException("Interrupted during the pause").initCause(e);
			}
		} while (runningBatch.get() != null);
		Duration waited = Duration.ofNanos(System.nanoTime() - started);
		logger.info("{} resumed after a pause of {} s", paused, waited.toSeconds());
		return waited;
	}
}
