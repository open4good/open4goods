package org.open4goods.api.model;

import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;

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
 *                      {@code null} for a read queued by hand ({@code POST /feeds/by-key}...) or read again (GOU-5439)
 * @param importedAt    last import of the feed by its network (epoch ms), as its feed list gave it (GOU-5190); {@code null}
 *                      when unknown
 * @param stockValues   summary of the raw stock values of its lines (GOU-5306); {@code null} while it runs, when the api
 *                      stopped during it, or for a read made before GOU-5306
 */
public record FeedRead(long startedAt, Long endedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
		Long settledAt, Long passStartedAt, Long importedAt, FeedStockValues stockValues) {

	/** Networks cut a file at a multiple of it, the header counted or not (GOU-5035). */
	private static final long CAP_STEP = 10_000;

	/** Networks also stop some files just under a million lines, at a count that varies (999 913, 999 995). */
	private static final long MILLION_CAP_FROM = 999_900;
	private static final long MILLION_CAP_TO = 1_000_000;

	/**
	 * A read not settled, queued outside a feed pass.
	 */
	public FeedRead(long startedAt, Long endedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed) {
		this(startedAt, endedAt, outcome, linesRead, offersIndexed, null, null, null, null);
	}

	/**
	 * @return true when the read is still running
	 */
	public boolean running() {
		return outcome == null;
	}

	/**
	 * Whether the number of lines looks like a cap of the network, not the end of the catalogue (GOU-5035): a multiple of
	 * 10 000, or one line less (999 999, 500 000), or from 999 900 to 1 000 000 lines. The offers after the cut are
	 * missing from the file, not from the merchant. The cap just under a million is likely, not proven (GOU-5030), and a
	 * full file ends at a round number by chance about once in 5 000: the offers of the feed then only keep the 48 h rule.
	 *
	 * @return true when the file was probably cut
	 */
	public boolean capped() {
		boolean roundNumber = linesRead >= CAP_STEP && (linesRead + 1) % CAP_STEP <= 1;
		return roundNumber || linesRead >= MILLION_CAP_FROM && linesRead <= MILLION_CAP_TO;
	}

	/**
	 * @param at date the fragments queued before the end of the read were all seen aggregated, {@code null} to forget it
	 * @return this read, settled at this date
	 */
	public FeedRead settled(Long at) {
		return new FeedRead(startedAt, endedAt, outcome, linesRead, offersIndexed, at, passStartedAt, importedAt,
				stockValues);
	}
}
