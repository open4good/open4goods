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
 */
public record FeedRead(long startedAt, Long endedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed) {

	/**
	 * @return true when the read is still running
	 */
	public boolean running() {
		return outcome == null;
	}
}
