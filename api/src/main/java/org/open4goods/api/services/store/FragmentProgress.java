package org.open4goods.api.services.store;

/**
 * Progress of the realtime aggregation of the data fragments (GOU-4803), in queue order: a feed read is settled once
 * {@link #aggregatedThrough()} reaches the {@link #queuedFragments()} read at its end. Aggregated means handed to the
 * indexation queues of the product repository, not written to the index yet; and a batch whose aggregation failed (an
 * exception caught by {@code aggregateAndstore}) moves the position as well. A settled read thus does not prove that
 * its offers are in the indexed products.
 */
public interface FragmentProgress {

	/**
	 * @return fragments queued so far, never below the queue position of a fragment already queued
	 */
	long queuedFragments();

	/**
	 * @return queue position before which every batch of fragments has been aggregated or has failed
	 */
	long aggregatedThrough();
}
