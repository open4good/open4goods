package org.open4goods.api.model;

import org.open4goods.services.feedservice.model.FeedReadOutcome;

/**
 * One read of a feed URL in the feed read journal (GOU-4801).
 *
 * @param startedAt     start of the read (epoch ms), which identifies it; the offers it indexed are not older
 * @param endedAt       end of the read (epoch ms), {@code null} while it runs, or when the JVM stopped without
 *                      reporting it (read back as {@link FeedReadOutcome#INTERRUPTED})
 * @param outcome       outcome of the read, {@code null} while it runs
 * @param linesRead     lines read from the file
 * @param offersIndexed offers sent to indexation
 * @param settledAt     date (epoch ms) the fragments queued before the end of an {@code OK} read were all seen
 *                      aggregated (GOU-4803): handed to the indexation queues, not yet written to the index;
 *                      {@code null} before, and forever when the api stopped first (its queued fragments were lost) or
 *                      when one of their batches failed (GOU-4953)
 * @param passStartedAt start of the feed pass that queued the read ({@link FeedPass#startedAt()}, GOU-4952),
 *                      {@code null} for a read queued by hand ({@code POST /feeds/by-key}...)
 */
public record FeedRead(long startedAt, Long endedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
		Long settledAt, Long passStartedAt) {

	/**
	 * A read not settled, queued outside a feed pass.
	 */
	public FeedRead(long startedAt, Long endedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed) {
		this(startedAt, endedAt, outcome, linesRead, offersIndexed, null, null);
	}

	/**
	 * @return true when the read is still running
	 */
	public boolean running() {
		return outcome == null;
	}

	/**
	 * @param at date the fragments queued before the end of the read were all seen aggregated
	 * @return this read, settled
	 */
	public FeedRead settled(long at) {
		return new FeedRead(startedAt, endedAt, outcome, linesRead, offersIndexed, at, passStartedAt);
	}
}
