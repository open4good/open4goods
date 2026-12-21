package org.open4goods.api.services.store;

/**
 * Progress of the realtime aggregation of the data fragments (GOU-4803), in queue order: a feed read is settled once
 * {@link #aggregatedThrough()} reaches the {@link #queuedFragments()} read at its end, so that its offers are in the
 * products before it can make offers expire.
 */
public interface FragmentProgress {

	/**
	 * @return fragments queued so far, never below the queue position of a fragment already queued
	 */
	long queuedFragments();

	/**
	 * @return queue position before which every fragment has been aggregated
	 */
	long aggregatedThrough();
}
