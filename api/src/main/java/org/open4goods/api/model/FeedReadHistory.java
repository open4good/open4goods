package org.open4goods.api.model;

import java.util.List;

/**
 * Reads of one feed URL kept by the feed read journal (GOU-4801).
 *
 * @param feedKey              key of the feed ({@code FeedKeys}): datasource configuration and URL label, never the
 *                             URL
 * @param datasourceConfigName datasource configuration of the feed
 * @param lastRead             last read started, running or ended
 * @param okReads              last {@code OK} reads, newest first, at most
 *                             {@code FeedReadJournalService.KEPT_OK_READS} of feed passes and as many queued outside a
 *                             pass; the last read is the first one when it ended {@code OK}
 */
public record FeedReadHistory(String feedKey, String datasourceConfigName, FeedRead lastRead, List<FeedRead> okReads) {

	public FeedReadHistory {
		okReads = okReads == null ? List.of() : List.copyOf(okReads);
	}
}
