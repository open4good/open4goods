package org.open4goods.services.feedservice.service;

/**
 * Told when a feed enters the indexing queue and when its import ends, so that the owning application can hold a
 * "work in progress" signal while feeds are queued or imported.
 *
 * <p>The api holds its deployment marker with it (GOU-3118): a release that restarted the api in the middle of a feed
 * import lost the run without a log line. Every {@link #feedQueued()} is followed by exactly one {@link #feedEnded()},
 * whatever the outcome of the import.
 */
public interface FeedIndexingActivityListener {

	/** Listener that does nothing, used when the application registers none. */
	FeedIndexingActivityListener NONE = new FeedIndexingActivityListener() {
		@Override
		public void feedQueued() {
		}

		@Override
		public void feedEnded() {
		}
	};

	/**
	 * Called before a feed is put in the indexing queue.
	 */
	void feedQueued();

	/**
	 * Called once the import of a queued feed ends (done, failed, or never put in the queue).
	 */
	void feedEnded();
}
