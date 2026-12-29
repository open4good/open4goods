package org.open4goods.services.feedservice.service;

import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;

/**
 * Told when the read of a feed URL starts and ends, so that the owning application can keep a journal of the reads
 * per feed (GOU-4801). Feeds are identified by their {@link FeedKeys} key, never by their URL, which can carry an API
 * key.
 *
 * <p>Each {@link #readStarted} is followed by at most one {@link #readEnded} with the same key and start date: none
 * when the JVM stops before the end of the read.
 */
public interface FeedReadListener {

	/** Listener that does nothing, used when the application registers none. */
	FeedReadListener NONE = new FeedReadListener() {
		@Override
		public void readStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt,
				Long importedAt) {
		}

		@Override
		public void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
				FeedStockValues stockValues) {
		}
	};

	/**
	 * Called when the worker takes a feed URL: before its download, or after the start of a download made ahead (GOU-5247).
	 *
	 * @param feedKey              key of the feed ({@link FeedKeys})
	 * @param datasourceConfigName datasource configuration of the feed
	 * @param startedAt            start of the read (epoch ms), which identifies it: the start of the download, even made ahead
	 * @param passStartedAt        start of the feed pass that queued the read, as given to
	 *                             {@link FeedIndexingService#start(org.open4goods.commons.config.yml.datasource.DataSourceProperties, String, Long)};
	 *                             {@code null} for a read queued outside a pass (GOU-4952)
	 * @param importedAt           last import of the feed by its network (epoch ms), as its feed list gave it: the file can
	 *                             be newer. {@code null} when unknown (GOU-5190)
	 */
	void readStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt, Long importedAt);

	/**
	 * Called once the read of a feed URL ends, or when the api stops during it ({@link FeedReadOutcome#INTERRUPTED}).
	 *
	 * @param feedKey       key of the feed ({@link FeedKeys})
	 * @param startedAt     start of the read, as given to {@link #readStarted}
	 * @param outcome       outcome of the read
	 * @param linesRead     lines read from the file
	 * @param offersIndexed offers sent to indexation
	 * @param stockValues   summary of the raw stock values of the lines (GOU-5306), {@code null} when the api stops during
	 *                      the read
	 */
	void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
			FeedStockValues stockValues);

	/**
	 * Gives the stock values of the last {@link FeedReadOutcome#OK} read of a feed, which say whether its "in stock" is a
	 * proof (GOU-5306). A failed or interrupted read is never used.
	 *
	 * @param feedKey key of the feed ({@link FeedKeys})
	 * @return the summary, {@code null} without such a read or when it was made before GOU-5306
	 */
	default FeedStockValues lastOkStockValues(String feedKey) {
		return null;
	}

	/**
	 * Whether a feed was already read by a pass that the api resumes after a stop (GOU-5539): the worker then skips its
	 * URL. Always false for a pass that is not resumed.
	 *
	 * @param feedKey       key of the feed ({@link FeedKeys})
	 * @param passStartedAt start of the feed pass that queued the datasource, {@code null} outside a pass
	 * @return true when the URL must not be read again
	 */
	default boolean readBeforeResume(String feedKey, Long passStartedAt) {
		return false;
	}
}
