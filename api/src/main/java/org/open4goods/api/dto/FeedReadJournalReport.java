package org.open4goods.api.dto;

import java.util.List;

import org.open4goods.api.model.FeedPass;
import org.open4goods.api.model.FeedRead;

/**
 * Feed read journal served on {@code GET /feeds/reads} (GOU-4801). Feeds are identified by their key, never by their
 * URL, which can carry an API key.
 *
 * @param generatedAt         date of the report (epoch ms)
 * @param maxOkGapMs          largest {@code maxOkGapMs} of the feeds, {@code null} when no feed has two {@code OK}
 *                            reads
 * @param maxOkGapFeedKey     feed of {@code maxOkGapMs}
 * @param maxLastOkAgeMs      largest {@code lastOkAgeMs} of the feeds: a feed no longer read {@code OK} shows here
 * @param maxLastOkAgeFeedKey feed of {@code maxLastOkAgeMs}
 * @param feeds               feeds of the journal, sorted by key
 * @param passes              last feed passes of each datasource configuration, newest first (GOU-4952)
 */
public record FeedReadJournalReport(long generatedAt, Long maxOkGapMs, String maxOkGapFeedKey, Long maxLastOkAgeMs,
		String maxLastOkAgeFeedKey, List<Feed> feeds, List<FeedPass> passes) {

	/**
	 * Reads of one feed.
	 *
	 * @param feedKey              key of the feed: datasource configuration and URL label
	 * @param datasourceConfigName datasource configuration of the feed
	 * @param lastRead             last read started, running or ended
	 * @param okReads              last {@code OK} reads, newest first
	 * @param okGapMs              time between the starts of the two last {@code OK} reads, {@code null} with fewer
	 *                             than two
	 * @param maxOkGapMs           largest time between the starts of two successive kept {@code OK} reads
	 * @param lastOkAgeMs          time since the start of the last {@code OK} read, {@code null} when never read
	 *                             {@code OK}
	 */
	public record Feed(String feedKey, String datasourceConfigName, FeedRead lastRead, List<FeedRead> okReads,
			Long okGapMs, Long maxOkGapMs, Long lastOkAgeMs) {
	}
}
