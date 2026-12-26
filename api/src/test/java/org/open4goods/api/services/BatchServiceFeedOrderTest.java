package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.InOrder;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.AwinFeedService;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;

/**
 * Ensures the nightly feed pass queues the feeds in the order of their last successful read, never shuffled
 * (GOU-4801).
 */
class BatchServiceFeedOrderTest {

	private static final long HOUR = 3_600_000L;

	/** Start of the passes, as the clock of the journal gives it. */
	private static final long PASS = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();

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
		when(feedIndexingService.start(any(), anyString(), any())).thenReturn(true);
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
				order.verify(feedIndexingService).start(ds, ds.getDatasourceConfigName(), PASS);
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
			order.verify(feedIndexingService).start(ds, ds.getDatasourceConfigName(), PASS);
		}
	}

	/**
	 * A journal that cannot order the feeds never stops the nightly pass: the feeds are queued unordered.
	 */
	@Test
	void aJournalFailureStillQueuesEveryFeed() {
		FeedReadJournalService journal = mock(FeedReadJournalService.class);
		when(journal.readOrder(any())).thenThrow(new IllegalStateException("journal down"));
		when(journal.startPass(any(), any())).thenThrow(new IllegalStateException("journal down"));
		DataSourceProperties a = datasource("a.yml");
		DataSourceProperties b = datasource("b.yml");
		FeedIndexingService feedIndexingService = mock(FeedIndexingService.class);
		BatchService batchService = batchService(feedIndexingService, Set.of(a, b));
		batchService.setFeedReadJournal(journal);

		batchService.fetchFeeds(null);

		verify(feedIndexingService).start(a, "a.yml", null);
		verify(feedIndexingService).start(b, "b.yml", null);
	}

	/**
	 * GOU-4952: the pass is recorded with the feeds of each merchant, and its start given to each feed queued. A pass
	 * over one provider still expects the feeds the merchant has at the others.
	 */
	@Test
	void aPassOverOneProviderExpectsEveryFeedOfItsMerchants() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"),
				Clock.fixed(Instant.ofEpochMilli(PASS), ZoneOffset.UTC));
		DataSourceProperties awin = datasource("manomano.fr");
		DataSourceProperties effinity = datasource("manomano.fr");
		effinity.getCsvDatasource().setDatasourceUrls(Set.of("https://effinity.example/feed.csv"));
		FeedIndexingService feedIndexingService = mock(FeedIndexingService.class);
		FeedService feedService = mock(FeedService.class);
		when(feedService.getFeedsUrl(null)).thenReturn(Set.of(awin, effinity));
		when(feedService.getFeedsUrl("awin")).thenReturn(Set.of(awin));
		BatchService batchService = batchService(feedIndexingService, feedService);
		batchService.setFeedReadJournal(journal);

		batchService.fetchFeeds("awin");

		verify(feedIndexingService).start(awin, "manomano.fr", PASS);
		verifyNoMoreInteractions(feedIndexingService);
		assertThat(journal.passes("manomano.fr")).singleElement()
				.satisfies(pass -> assertThat(pass.startedAt()).isEqualTo(PASS))
				.satisfies(pass -> assertThat(pass.feedKeys()).hasSize(2));
	}

	/**
	 * GOU-5190: with a maximum import age, a frozen feed of the Awin list is neither queued nor expected by the pass of
	 * its merchant, which the other feed can then complete.
	 */
	@Test
	void aFrozenAwinFeedIsNotExpectedByThePassOfItsMerchant() throws Exception {
		String imported = LocalDateTime.now(ZoneOffset.UTC).truncatedTo(ChronoUnit.SECONDS).toString();
		String frozen = LocalDateTime.now(ZoneOffset.UTC).minusDays(31).truncatedTo(ChronoUnit.SECONDS).toString();
		Path list = Files.writeString(folder.resolve("feeds.csv"),
				"Advertiser ID,Advertiser Name,Membership Status,Primary Region,Language,Feed ID,Last Imported,URL\n"
						+ "42,Shop,Active,FR,fr,1," + imported + ",https://awin.example/fid/1/feed.csv\n"
						+ "42,Shop,Active,FR,fr,2," + frozen + ",https://awin.example/fid/2/feed.csv\n");
		FeedConfiguration config = new FeedConfiguration();
		config.getAwin().setMaxImportAge(Duration.ofDays(30));
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"),
				Clock.fixed(Instant.ofEpochMilli(PASS), ZoneOffset.UTC));
		FeedIndexingService feedIndexingService = mock(FeedIndexingService.class);
		BatchService batchService = batchService(feedIndexingService, awinFeeds(config, list));
		batchService.setFeedReadJournal(journal);

		batchService.fetchFeeds(null);

		verify(feedIndexingService).start(any(), eq("Shop"), eq(PASS));
		assertThat(journal.passes("Shop")).singleElement().satisfies(pass -> assertThat(pass.feedKeys())
				.containsExactly(FeedKeys.of("Shop", "https://awin.example/fid/1/feed.csv")));
	}

	/**
	 * GOU-5257: once a feed read by the pass before is excluded by its {@code Feed ID}, the pass of its merchant
	 * completes with the other feed alone.
	 */
	@Test
	void thePassCompletesWithoutAnAwinFeedExcludedByItsFeedId() throws Exception {
		Path list = Files.writeString(folder.resolve("feeds.csv"),
				"Advertiser ID,Advertiser Name,Membership Status,Primary Region,Language,Feed ID,URL\n"
						+ "42,Shop,Active,FR,fr,1,https://awin.example/fid/1/feed.csv\n"
						+ "42,Shop,Active,FR,fr,2,https://awin.example/fid/2/feed.csv\n");
		String kept = FeedKeys.of("Shop", "https://awin.example/fid/1/feed.csv");
		String excluded = FeedKeys.of("Shop", "https://awin.example/fid/2/feed.csv");
		Clock clock = mock(Clock.class);
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), clock);
		journal.setFragmentProgress(mock(FragmentProgress.class));

		FeedConfiguration config = new FeedConfiguration();
		pass(journal, clock, PASS, config, list);
		assertThat(journal.passes("Shop").getFirst().feedKeys()).containsExactlyInAnyOrder(kept, excluded);
		settledRead(journal, kept, PASS);
		settledRead(journal, excluded, PASS);

		config.getAwin().setExcludeFeedIds(Set.of("2"));
		long second = PASS + Duration.ofDays(1).toMillis();
		pass(journal, clock, second, config, list);
		assertThat(journal.passes("Shop").getFirst().feedKeys()).containsExactly(kept);
		settledRead(journal, kept, second);

		// A pass is judged once the next one starts
		pass(journal, clock, second + Duration.ofDays(1).toMillis(), config, list);
		assertThat(journal.lastRead(excluded)).isPresent();
		assertThat(journal.incompletePasses("Shop")).isEmpty();
	}

	private void pass(FeedReadJournalService journal, Clock clock, long at, FeedConfiguration config, Path list)
			throws Exception {
		when(clock.millis()).thenReturn(at);
		BatchService batchService = batchService(mock(FeedIndexingService.class), awinFeeds(config, list));
		batchService.setFeedReadJournal(journal);
		batchService.fetchFeeds(null);
	}

	private static void settledRead(FeedReadJournalService journal, String feedKey, long pass) {
		journal.readStarted(feedKey, "Shop", pass + 1, pass, null);
		journal.readEnded(feedKey, pass + 1, FeedReadOutcome.OK, 10, 10, null);
		journal.settleReads();
	}

	/** The feeds of an Awin feed list, loaded by the real service; {@code config} is completed. */
	private FeedService awinFeeds(FeedConfiguration config, Path list) throws Exception {
		Path merchants = Files.writeString(folder.resolve("merchants.json"),
				"[{\"id\":42,\"name\":\"Shop\",\"displayUrl\":\"https://www.shop.example\"}]");
		RemoteFileCachingService cache = mock(RemoteFileCachingService.class);
		when(cache.retrieve(any())).thenReturn(list.toFile());
		when(cache.getResource(anyString(), anyInt())).thenReturn(merchants.toFile());
		config.setDefaultCsvProperties(new CsvDataSourceProperties());
		config.setCatalogUrl("https://awin.example/list");
		config.setDatasourceKeyAttribute("Advertiser Name");
		config.setDatasourceUrlAttribute("URL");
		config.setDatasourceRegionAttribute("Primary Region");
		DataSourceConfigService configs = mock(DataSourceConfigService.class);
		AwinFeedService awin = new AwinFeedService(config, cache, configs, new SerialisationService(), "123456", "key") {
			@Override
			protected Collection<AffiliationProgram> loadProgramsInternal() {
				return List.of();
			}

			@Override
			protected Collection<AffiliationPromotion> loadPromotionsInternal() {
				return List.of();
			}
		};
		return new FeedService(List.of(awin), configs);
	}

	private static BatchService batchService(FeedIndexingService feedIndexingService, Set<DataSourceProperties> datasources) {
		FeedService feedService = mock(FeedService.class);
		when(feedService.getFeedsUrl(null)).thenReturn(new HashSet<>(datasources));
		return batchService(feedIndexingService, feedService);
	}

	private static BatchService batchService(FeedIndexingService feedIndexingService, FeedService feedService) {
		return new BatchService(mock(AggregationFacadeService.class), mock(CompletionFacadeService.class),
				mock(VerticalsConfigService.class), mock(ProductRepository.class), feedIndexingService, feedService,
				mock(SerialisationService.class), mock(ResourceService.class), mock(ApiProperties.class));
	}

	private static void ok(FeedReadJournalService journal, DataSourceProperties ds, long startedAt) {
		String key = FeedKeys.of(ds.getDatasourceConfigName(), ds.getCsvDatasource().getDatasourceUrls().iterator().next());
		journal.readStarted(key, ds.getDatasourceConfigName(), startedAt, null, null);
		journal.readEnded(key, startedAt, FeedReadOutcome.OK, 10, 10, null);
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
