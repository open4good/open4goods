package org.open4goods.api.services;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;

/**
 * Ensures the nightly feed pass queues the feeds in the order of their last successful read, never shuffled
 * (GOU-4801).
 */
class BatchServiceFeedOrderTest {

	private static final long HOUR = 3_600_000L;

	@TempDir
	Path folder;

	@Test
	void feedsAreQueuedFromTheOldestSuccessfulReadNeverReadFirst() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"),
				Clock.fixed(Instant.parse("2026-12-21T08:00:00Z"), ZoneOffset.UTC));
		DataSourceProperties recent = datasource("recent.yml");
		DataSourceProperties old = datasource("old.yml");
		DataSourceProperties never = datasource("never.yml");
		ok(journal, recent, 30 * HOUR);
		ok(journal, old, 6 * HOUR);
		FeedService feedService = mock(FeedService.class);
		when(feedService.getFeedsUrl(null)).thenReturn(new HashSet<>(Set.of(recent, old, never)));
		FeedIndexingService feedIndexingService = mock(FeedIndexingService.class);
		when(feedIndexingService.start(any(), anyString())).thenReturn(true);
		BatchService batchService = new BatchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class),
				mock(VerticalsConfigService.class), mock(ProductRepository.class), feedIndexingService, feedService,
				mock(SerialisationService.class), mock(ResourceService.class), mock(ApiProperties.class));
		batchService.setFeedReadJournal(journal);

		// Two passes give the same order: nothing is shuffled
		batchService.fetchFeeds(null);
		batchService.fetchFeeds(null);

		InOrder order = inOrder(feedIndexingService);
		for (int pass = 0; pass < 2; pass++) {
			for (DataSourceProperties ds : List.of(never, old, recent)) {
				order.verify(feedIndexingService).start(ds, ds.getDatasourceConfigName());
			}
		}
	}

	/**
	 * Datasources with a null URL or no URL set, among feeds never read, are all queued.
	 */
	@Test
	void datasourcesWithoutUsableUrlAreQueuedWithTheOthers() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"),
				Clock.fixed(Instant.parse("2026-12-21T08:00:00Z"), ZoneOffset.UTC));
		DataSourceProperties nullUrl = datasource("a-null.yml");
		nullUrl.getCsvDatasource().setDatasourceUrls(new HashSet<>(Arrays.asList((String) null)));
		DataSourceProperties noUrlSet = datasource("b-no-set.yml");
		noUrlSet.getCsvDatasource().setDatasourceUrls(null);
		DataSourceProperties never = datasource("c-never.yml");
		FeedIndexingService feedIndexingService = mock(FeedIndexingService.class);
		BatchService batchService = batchService(feedIndexingService, Set.of(never, noUrlSet, nullUrl));
		batchService.setFeedReadJournal(journal);

		batchService.fetchFeeds(null);

		InOrder order = inOrder(feedIndexingService);
		for (DataSourceProperties ds : List.of(nullUrl, noUrlSet, never)) {
			order.verify(feedIndexingService).start(ds, ds.getDatasourceConfigName());
		}
	}

	/**
	 * A journal that cannot order the feeds never stops the nightly pass: the feeds are queued unordered.
	 */
	@Test
	void aJournalFailureStillQueuesEveryFeed() {
		FeedReadJournalService journal = mock(FeedReadJournalService.class);
		when(journal.readOrder(any())).thenThrow(new IllegalStateException("journal down"));
		DataSourceProperties a = datasource("a.yml");
		DataSourceProperties b = datasource("b.yml");
		FeedIndexingService feedIndexingService = mock(FeedIndexingService.class);
		BatchService batchService = batchService(feedIndexingService, Set.of(a, b));
		batchService.setFeedReadJournal(journal);

		batchService.fetchFeeds(null);

		verify(feedIndexingService).start(a, "a.yml");
		verify(feedIndexingService).start(b, "b.yml");
	}

	private static BatchService batchService(FeedIndexingService feedIndexingService, Set<DataSourceProperties> datasources) {
		FeedService feedService = mock(FeedService.class);
		when(feedService.getFeedsUrl(null)).thenReturn(new HashSet<>(datasources));
		return new BatchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class),
				mock(VerticalsConfigService.class), mock(ProductRepository.class), feedIndexingService, feedService,
				mock(SerialisationService.class), mock(ResourceService.class), mock(ApiProperties.class));
	}

	private static void ok(FeedReadJournalService journal, DataSourceProperties ds, long startedAt) {
		String key = FeedKeys.of(ds.getDatasourceConfigName(), ds.getCsvDatasource().getDatasourceUrls().iterator().next());
		journal.readStarted(key, ds.getDatasourceConfigName(), startedAt);
		journal.readEnded(key, startedAt, FeedReadOutcome.OK, 10, 10);
	}

	private static DataSourceProperties datasource(String configName) {
		DataSourceProperties ds = new DataSourceProperties();
		ds.setName(configName);
		ds.setDatasourceConfigName(configName);
		CsvDataSourceProperties csv = new CsvDataSourceProperties();
		csv.getDatasourceUrls().add("https://" + configName + ".example/feed.csv");
		ds.setCsvDatasource(csv);
		return ds;
	}
}
