package org.open4goods.services.feedservice.service;

import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.services.feedservice.model.FeedReadOutcome;

/**
 * Registry of the feed lines read (GOU-5704, ADR 0030), kept by the owning application: per datasource configuration,
 * the fingerprints of the lines of each GTIN. The worker opens one {@link FeedLineRead} per feed URL read and tells it
 * each line it indexes. Feeds are identified by their {@link FeedKeys} key, never by their URL, which can carry an API
 * key.
 */
public interface FeedLineRegistry {

	/** Registry that records nothing, used when the application registers none or when the registry is off. */
	FeedLineRegistry NONE = (feedKey, datasourceConfigName, datasourceName, startedAt, passStartedAt, importedAt) -> null;

	/**
	 * Opens the record of the read of a feed URL, called after {@link FeedReadListener#readStarted}.
	 *
	 * @param feedKey              key of the feed ({@link FeedKeys})
	 * @param datasourceConfigName datasource configuration of the feed, the group of the registry
	 * @param datasourceName       name of the datasource (e.g. {@code darty.com}), shared by several groups
	 * @param startedAt            start of the read (epoch ms), as given to {@link FeedReadListener#readStarted}
	 * @param passStartedAt        start of the feed pass that queued the read, {@code null} outside a pass
	 * @param importedAt           last import of the feed by its network (epoch ms), {@code null} when unknown
	 * @return the record of the read, {@code null} when nothing is recorded: the worker then computes no fingerprint
	 */
	FeedLineRead readStarted(String feedKey, String datasourceConfigName, String datasourceName, long startedAt,
			Long passStartedAt, Long importedAt);

	/**
	 * Record of the lines of one feed URL read. Calls come from the worker reading the URL; the reads of several URLs
	 * of a group can run at the same time.
	 */
	interface FeedLineRead {

		/**
		 * Asks whether a line can be skipped (GOU-5707), before it is parsed. A skipped line is recorded as seen by this
		 * call: the worker sends no fragment for it, tells nothing else of it and counts it as an offer indexed.
		 *
		 * @param line   fingerprint of the line
		 * @param market market of the feed
		 * @return true when the line is unchanged and its offer is in the index, false to send it
		 */
		default boolean skips(FeedLineFingerprint.Line line, Market market) {
			return false;
		}

		/**
		 * Prepares the fragment of a line about to be sent to indexation (GOU-5707): the registry can give its offer an end
		 * of validity and ask to be told its write. Followed by {@link #accepted} once the fragment is sent.
		 *
		 * @param fragment the fragment, complete
		 * @param line     fingerprint of its line
		 */
		default void sending(DataFragment fragment, FeedLineFingerprint.Line line) {
		}

		/**
		 * A line sent to indexation.
		 *
		 * @param gtin GTIN of its offer, as the parsing gave it
		 * @param line fingerprint of the line, taken before the parsing
		 */
		void accepted(String gtin, FeedLineFingerprint.Line line);

		/** A line refused at the read: no offer sent, never in the registry. */
		void refused();

		/** The registry failed during the read: the next lines are sent without being told, only {@link #ended} follows. */
		default void abandoned() {
		}

		/**
		 * End of the read, called once, after {@link FeedReadListener#readEnded}.
		 *
		 * @param outcome          outcome of the read, as given to the read listener
		 * @param fingerprintNanos time spent computing the fingerprints of the lines
		 */
		void ended(FeedReadOutcome outcome, long fingerprintNanos);
	}
}
