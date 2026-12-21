package org.open4goods.api.dto;

import java.util.List;

import org.open4goods.api.model.FeedRead;

/**
 * Feed read journal served on {@code GET /feeds/reads} (GOU-4801). Feeds are identified by their key, never by their
 * URL, which can carry an API key.
 *
 * @param generatedAt     date of the report (epoch ms)
 * @param maxOkGapMs      largest {@code okGapMs} of the journal, {@code null} when no feed has two {@code OK} reads
 * @param maxOkGapFeedKey feed of {@code maxOkGapMs}
 * @param feeds           feeds of the journal, sorted by key
 */
public record FeedReadJournalReport(long generatedAt, Long maxOkGapMs, String maxOkGapFeedKey, List<Feed> feeds) {

	/**
	 * Reads of one feed.
	 *
	 * @param feedKey              key of the feed: datasource configuration and URL label
	 * @param datasourceConfigName datasource configuration of the feed
	 * @param lastRead             last read started, running or ended
	 * @param okReads              last {@code OK} reads, newest first
	 * @param okGapMs              time between the starts of the two last {@code OK} reads, {@code null} with fewer
	 *                             than two
	 */
	public record Feed(String feedKey, String datasourceConfigName, FeedRead lastRead, List<FeedRead> okReads,
			Long okGapMs) {
	}
}
