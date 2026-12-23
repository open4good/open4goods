package org.open4goods.api.model;

import java.util.List;

/**
 * One feed pass ({@code BatchService.fetchFeeds}) over the feeds of a datasource configuration, its group, in the feed
 * read journal (GOU-4952). Its reads are those of the journal whose {@link FeedRead#passStartedAt()} is its start.
 *
 * @param datasourceConfigName datasource configuration shared by the feeds of the group
 * @param startedAt            start of the pass (epoch ms), before any of its reads
 * @param feedKeys             keys of the feeds of the group configured when the pass started, sorted: the pass is
 *                             complete once it read each of them
 */
public record FeedPass(String datasourceConfigName, long startedAt, List<String> feedKeys) {

	public FeedPass {
		feedKeys = feedKeys == null ? List.of() : List.copyOf(feedKeys);
	}
}
