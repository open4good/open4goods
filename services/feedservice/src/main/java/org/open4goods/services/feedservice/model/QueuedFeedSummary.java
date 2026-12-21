package org.open4goods.services.feedservice.model;

import java.util.List;

/**
 * A datasource waiting in the feed indexing queue, as served on {@code GET /feed/queue} (GOU-4819). It never holds
 * the datasource nor its URLs, which can carry API keys (Awin, Effinity).
 *
 * @param datasourceConfigName configuration name of the datasource
 * @param feedKeys             keys of its feed URLs, sorted: configuration name, then scheme, host and a hash of the
 *                             URL ({@code FeedKeys}), as in {@code GET /feeds/reads}
 * @param queuedAt             date it was queued (epoch ms)
 */
public record QueuedFeedSummary(String datasourceConfigName, List<String> feedKeys, long queuedAt) {
}
