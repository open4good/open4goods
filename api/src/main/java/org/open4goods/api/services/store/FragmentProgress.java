package org.open4goods.api.services.store;

/**
 * Progress of the realtime aggregation of the data fragments (GOU-4803), in queue order: a feed read is settled once
 * {@link #aggregatedThrough()} reaches the {@link #queuedFragments()} read at its end, unless one of its fragments was
 * lost with a failed batch ({@link #lostSince}, GOU-4953). Aggregated means handed to the indexation queues of the
 * product repository, not written to the index yet: a settled read does not prove that its offers are in the indexed
 * products.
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

	/**
	 * Tells whether the aggregation of a batch holding fragments of a feed failed (GOU-4953). Known no later than
	 * {@link #aggregatedThrough()} passes the batch.
	 *
	 * @param feedKey key of the feed
	 * @param since   epoch ms, the start of a read of the feed
	 * @return true when a failed batch held a fragment of the feed read at this date or later
	 */
	boolean lostSince(String feedKey, long since);
}
