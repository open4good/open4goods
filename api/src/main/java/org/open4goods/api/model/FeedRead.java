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

	/** Networks cut a file at a multiple of it, the header counted or not (GOU-5035). */
	private static final long CAP_STEP = 10_000;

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
	 * Whether the number of lines looks like a cap of the network, not the end of the catalogue (GOU-5035): a multiple of
	 * 10 000, or one line less (999 999, 500 000). The offers after the cut are missing from the file, not from the
	 * merchant. A full file ends there by chance about once in 5 000: its offers then only keep the 48 h rule.
	 *
	 * @return true when the file was probably cut
	 */
	public boolean capped() {
		return linesRead >= CAP_STEP && (linesRead + 1) % CAP_STEP <= 1;
	}

	/**
	 * @param at date the fragments queued before the end of the read were all seen aggregated
	 * @return this read, settled
	 */
	public FeedRead settled(long at) {
		return new FeedRead(startedAt, endedAt, outcome, linesRead, offersIndexed, at, passStartedAt);
	}
}
