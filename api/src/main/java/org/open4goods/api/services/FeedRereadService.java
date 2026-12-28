package org.open4goods.api.services;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.model.FeedRead;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.service.AwinFeedService;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Reads a few Awin feeds again between two feed passes (GOU-5439), only when Awin imported them since their last
 * {@code OK} read. The feeds are queued outside a pass, so no offer expires because a reread lacks it: that needs a pass
 * complete for the whole merchant. A merchant with one single feed is the exception, any valid read of it makes its
 * offers expire ({@link OfferExpiryByFeedRead}): it is refused.
 */
public class FeedRereadService {

	private static final Logger logger = LoggerFactory.getLogger(FeedRereadService.class);

	private final Set<String> feedIds;
	private final AwinFeedService awinFeedService;
	private final FeedService feedService;
	private final FeedIndexingService feedIndexingService;
	private final FeedReadJournalService journal;
	private final OfferExpiryByFeedRead offerExpiry;
	private final boolean frozenForReindex;

	/**
	 * @param settings         feeds to read again
	 * @param frozenForReindex true during a clean reindex of the global index: nothing is read again
	 */
	public FeedRereadService(FeedIndexingProperties.Reread settings, AwinFeedService awinFeedService,
			FeedService feedService, FeedIndexingService feedIndexingService, FeedReadJournalService journal,
			OfferExpiryByFeedRead offerExpiry, boolean frozenForReindex) {
		this.feedIds = settings.getFeedIds();
		this.awinFeedService = awinFeedService;
		this.feedService = feedService;
		this.feedIndexingService = feedIndexingService;
		this.journal = journal;
		this.offerExpiry = offerExpiry;
		this.frozenForReindex = frozenForReindex;
	}

	/**
	 * One slot: downloads the Awin feed list once, then queues the configured feeds that changed. Logs one WARN, the
	 * level beta and prod keep, without any feed URL.
	 */
	@Scheduled(cron = "${feed.indexation.reread.cron:-}", zone = "Europe/Paris")
	public void rereadChangedFeeds() {
		if (feedIds.isEmpty()) {
			return;
		}
		String refusal = slotRefusal();
		if (refusal != null) {
			logger.warn("Feed reread slot skipped, {} feeds configured, none read: {}", feedIds.size(), refusal);
			return;
		}

		Collection<DataSourceProperties> datasources = feedService.getFeedsUrl();
		Map<String, DataSourceProperties> byFeedId = datasources.stream().filter(ds -> ds.getNetworkFeedId() != null)
				.collect(Collectors.toMap(DataSourceProperties::getNetworkFeedId, Function.identity(), (first, second) -> first));
		List<String> queued = new ArrayList<>();
		List<String> unchanged = new ArrayList<>();
		Map<String, List<String>> skipped = new TreeMap<>();
		for (String feedId : feedIds) {
			DataSourceProperties datasource = byFeedId.get(feedId);
			String feedKey = datasource == null ? null
					: FeedReadJournalService.feedKeys(datasource).stream().findFirst().orElse(null);
			String label = label(feedId, feedKey);
			String reason = feedKey == null ? "not in the Awin feed list" : feedRefusal(datasource, feedKey, datasources);
			if (reason != null) {
				skipped.computeIfAbsent(reason, key -> new ArrayList<>()).add(label);
			} else if (datasource.getImportedAt() <= lastOkImport(feedKey)) {
				unchanged.add(label);
			} else if (feedIndexingService.start(datasource, datasource.getDatasourceConfigName())) {
				queued.add(label);
			} else {
				skipped.computeIfAbsent("not accepted by the queue", key -> new ArrayList<>()).add(label);
			}
		}
		logger.warn("Feed reread slot: {} feeds configured, {} read again {}, {} unchanged {}, {} skipped {}", feedIds.size(),
				queued.size(), queued, unchanged.size(), unchanged,
				skipped.values().stream().mapToInt(List::size).sum(), skipped);
	}

	/**
	 * Downloads the feed list last, only when nothing else prevents the slot.
	 *
	 * @return why nothing is read in this slot, {@code null} when it can go on
	 */
	private String slotRefusal() {
		if (!offerExpiry.storesOfferPerFeed()) {
			// The offers of the other feeds of the merchant are then unknown: a reread would hide or drop them (GOU-5438)
			return "api.offer-expiry.by-feed-read is off";
		}
		if (frozenForReindex) {
			return "clean reindex of the global index in progress";
		}
		if (feedIndexingService.isBusy()) {
			return "feeds are queued or being read";
		}
		return awinFeedService.reloadDatasources() ? null : "the Awin feed list could not be reloaded";
	}

	/**
	 * @return why a feed is not read again whatever its import date, {@code null} when its dates decide
	 */
	private String feedRefusal(DataSourceProperties datasource, String feedKey, Collection<DataSourceProperties> datasources) {
		if (singleFeed(datasource.getDatasourceConfigName(), datasources)) {
			return "merchant with one single feed";
		}
		if (datasource.getImportedAt() == null) {
			return "import date unknown";
		}
		return lastOkImport(feedKey) == null ? "import date of the last OK read unknown" : null;
	}

	/**
	 * Whether a merchant has one single feed, now or in a pass still kept: its rereads would make offers expire.
	 */
	private boolean singleFeed(String datasourceConfigName, Collection<DataSourceProperties> datasources) {
		return datasourceConfigName == null
				|| datasources.stream().filter(ds -> datasourceConfigName.equals(ds.getDatasourceConfigName()))
						.flatMap(ds -> FeedReadJournalService.feedKeys(ds).stream()).distinct().count() < 2
				|| journal.passes(datasourceConfigName).stream().anyMatch(pass -> pass.feedKeys().size() < 2);
	}

	private Long lastOkImport(String feedKey) {
		List<FeedRead> okReads = journal.okReads(feedKey);
		return okReads.isEmpty() ? null : okReads.getFirst().importedAt();
	}

	/**
	 * @return the Feed ID with the hash that ends the feed key, to find the feed in the other logs and in the journal
	 */
	private static String label(String feedId, String feedKey) {
		String hash = StringUtils.substringAfterLast(feedKey, "#");
		return StringUtils.isEmpty(hash) ? feedId : feedId + " #" + hash;
	}
}
