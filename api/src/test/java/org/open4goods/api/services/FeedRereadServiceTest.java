package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.AwinFeedService;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Tests {@link FeedRereadService} (GOU-5439) on an Awin feed list loaded by the real services: only the queue is a mock.
 * Merchant Shop has the feeds 1, 2 and 3, merchant Solo the feed 9 only.
 */
class FeedRereadServiceTest {

	private static final String SECRET = "secret-key";

	private static final String BEFORE = "2026-12-27 20:00:00";

	private static final String AFTER = "2026-12-28 09:00:00";

	private static final long NIGHT = Instant.parse("2026-12-27T23:10:00Z").toEpochMilli();

	@TempDir
	Path folder;

	private final RemoteFileCachingService cache = mock(RemoteFileCachingService.class);

	private final FeedIndexingService queue = mock(FeedIndexingService.class);

	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

	private FeedReadJournalService journal;

	private AwinFeedService awin;

	private FeedService feedService;

	@BeforeEach
	void loadTheFeedListAsAtTheStartOfTheApi() throws Exception {
		Path merchants = Files.writeString(folder.resolve("merchants.json"), """
				[{"id":42,"name":"Shop","displayUrl":"https://www.shop.example"},
				 {"id":43,"name":"Solo","displayUrl":"https://www.solo.example"}]""");
		list(BEFORE, BEFORE, BEFORE, BEFORE);
		when(cache.retrieve(any())).thenReturn(folder.resolve("feeds.csv").toFile());
		when(cache.getResource(anyString(), anyInt())).thenReturn(merchants.toFile());
		FeedConfiguration config = new FeedConfiguration();
		config.setDefaultCsvProperties(new CsvDataSourceProperties());
		config.setCatalogUrl("https://awin.example/apikey/" + SECRET + "/list");
		config.setDatasourceKeyAttribute("Advertiser Name");
		config.setDatasourceUrlAttribute("URL");
		config.setDatasourceRegionAttribute("Primary Region");
		DataSourceConfigService configs = mock(DataSourceConfigService.class);
		awin = new AwinFeedService(config, cache, configs, new SerialisationService(), "123456", "token") {
			@Override
			protected Collection<AffiliationProgram> loadProgramsInternal() {
				return List.of();
			}

			@Override
			protected Collection<AffiliationPromotion> loadPromotionsInternal() {
				return List.of();
			}
		};
		feedService = new FeedService(List.of(awin), configs);
		clearInvocations(cache);
		journal = new FeedReadJournalService(folder.resolve("journal.json"),
				Clock.fixed(Instant.ofEpochMilli(NIGHT), ZoneOffset.UTC));
		when(queue.start(any(), anyString())).thenReturn(true);
		logs.start();
		((Logger) LoggerFactory.getLogger(FeedRereadService.class)).addAppender(logs);
	}

	@AfterEach
	void releaseTheLogs() {
		((Logger) LoggerFactory.getLogger(FeedRereadService.class)).detachAppender(logs);
	}

	@Test
	void withoutConfiguredFeedNothingIsDownloadedNorRead() throws Exception {
		service(Mode.ON, false).rereadChangedFeeds();

		verify(cache, never()).retrieve(any());
		verify(queue, never()).start(any(), anyString());
		assertThat(logs.list).isEmpty();
	}

	/** The list is downloaded again: the one in memory, loaded in the night, still shows the feed 1 unchanged. */
	@Test
	void onlyAFeedImportedSinceItsLastOkReadIsReadAgainOutsideAPass() throws Exception {
		nightPass(1, 2, 3);
		okRead(1, BEFORE);
		okRead(2, BEFORE);
		okRead(3, null);
		list(AFTER, BEFORE, AFTER, BEFORE);

		service(Mode.DRY_RUN, false, "1", "2", "3", "777").rereadChangedFeeds();

		verify(cache, times(1)).retrieve(any());
		ArgumentCaptor<DataSourceProperties> read = ArgumentCaptor.forClass(DataSourceProperties.class);
		// Queued without the start of a pass
		verify(queue).start(read.capture(), eq("Shop"));
		assertThat(read.getValue().getNetworkFeedId()).isEqualTo("1");
		assertThat(read.getValue().getImportedAt()).isEqualTo(epoch(AFTER));
		assertThat(slotLog()).contains("4 feeds configured", "1 read again [1 #", "1 unchanged [2 #", "2 skipped",
				"import date of the last OK read unknown=[3 #", "not in the Awin feed list=[777]");
	}

	@Test
	void aFeedWithoutImportDateInTheListIsNotReadAgain() throws Exception {
		nightPass(1, 2);
		okRead(1, BEFORE);
		list("", BEFORE, BEFORE, BEFORE);

		service(Mode.ON, false, "1", "2").rereadChangedFeeds();

		verify(queue, never()).start(any(), anyString());
		// The feed 2 was never read OK: no date to compare
		assertThat(slotLog()).contains("0 read again", "import date unknown=[1 #", "last OK read unknown=[2 #");
	}

	/** The next slot compares with the reread, not with the read of the night. */
	@Test
	void aFeedReadAgainIsUnchangedUntilItsNextImport() throws Exception {
		nightPass(1, 2);
		okRead(1, BEFORE);
		list(AFTER, BEFORE, BEFORE, BEFORE);
		okRead(1, AFTER);

		service(Mode.ON, false, "1").rereadChangedFeeds();

		verify(queue, never()).start(any(), anyString());
		assertThat(slotLog()).contains("1 unchanged");
	}

	@Test
	void nothingIsReadWhileAnotherFeedIsQueuedOrRead() throws Exception {
		changedFeed();
		when(queue.isBusy()).thenReturn(true);

		service(Mode.ON, false, "1").rereadChangedFeeds();

		assertSlotSkipped("feeds are queued or being read", 0);
	}

	@Test
	void nothingIsReadDuringACleanReindex() throws Exception {
		changedFeed();

		service(Mode.ON, true, "1").rereadChangedFeeds();

		assertSlotSkipped("clean reindex", 0);
	}

	@Test
	void nothingIsReadWhenOffersAreNotStoredPerFeed() throws Exception {
		changedFeed();

		service(Mode.OFF, false, "1").rereadChangedFeeds();

		assertSlotSkipped("by-feed-read is off", 0);
	}

	/** Awin answered 503 on 27/12: the feeds known before stay in memory for the pass of the night. */
	@Test
	void nothingIsReadWhenTheFeedListIsNotReloaded() throws Exception {
		changedFeed();
		when(cache.retrieve(any())).thenThrow(new IllegalStateException("503 on https://awin.example/apikey/" + SECRET));

		service(Mode.ON, false, "1").rereadChangedFeeds();

		assertSlotSkipped("could not be reloaded", 1);
		assertThat(feedService.getFeedsUrl()).hasSize(4);
	}

	/** An empty list is a failure too: it would leave the pass of the night without any feed. */
	@Test
	void nothingIsReadWhenTheFeedListIsEmpty() throws Exception {
		changedFeed();
		Files.writeString(folder.resolve("feeds.csv"), HEADER);

		service(Mode.ON, false, "1").rereadChangedFeeds();

		assertSlotSkipped("could not be reloaded", 1);
		assertThat(feedService.getFeedsUrl()).hasSize(4);
	}

	@Test
	void theFeedOfAMerchantWithOneSingleFeedIsRefused() throws Exception {
		okRead(9, BEFORE);
		// Shop has 3 feeds in the list, but a pass still kept expected only one
		nightPass(1);
		okRead(1, BEFORE);
		list(AFTER, BEFORE, BEFORE, AFTER);

		service(Mode.ON, false, "9", "1").rereadChangedFeeds();

		verify(queue, never()).start(any(), anyString());
		assertThat(slotLog()).contains("0 read again", "merchant with one single feed=[9 #");
	}

	private void changedFeed() throws IOException {
		nightPass(1, 2, 3);
		okRead(1, BEFORE);
		list(AFTER, BEFORE, BEFORE, BEFORE);
	}

	private void assertSlotSkipped(String reason, int downloads) throws Exception {
		verify(cache, times(downloads)).retrieve(any());
		verify(queue, never()).start(any(), anyString());
		assertThat(slotLog()).contains("1 feeds configured, none read", reason);
	}

	/** The single line of the slot, without URL nor key. */
	private String slotLog() {
		assertThat(logs.list).singleElement().satisfies(event -> assertThat(event.getLevel()).hasToString("WARN"));
		return assertThat(logs.list.getFirst().getFormattedMessage()).doesNotContain("http", SECRET).actual();
	}

	private FeedRereadService service(Mode mode, boolean frozen, String... feedIds) {
		FeedIndexingProperties.Reread settings = new FeedIndexingProperties.Reread();
		settings.setFeedIds(new LinkedHashSet<>(List.of(feedIds)));
		return new FeedRereadService(settings, awin, feedService, queue, journal,
				new OfferExpiryByFeedRead(mode, 0.7, journal), frozen);
	}

	private static final String HEADER =
			"Advertiser ID,Advertiser Name,Membership Status,Primary Region,Language,Feed ID,Last Imported,URL\n";

	private void list(String first, String second, String third, String solo) throws IOException {
		Files.writeString(folder.resolve("feeds.csv"), HEADER
				+ "42,Shop,Active,FR,fr,1," + first + "," + url(1) + "\n"
				+ "42,Shop,Active,FR,fr,2," + second + "," + url(2) + "\n"
				+ "42,Shop,Active,FR,fr,3," + third + "," + url(3) + "\n"
				+ "43,Solo,Active,FR,fr,9," + solo + "," + url(9) + "\n");
	}

	private static String url(int feedId) {
		return "https://awin.example/apikey/" + SECRET + "/fid/" + feedId + "/feed.csv";
	}

	private static String key(int feedId) {
		return FeedKeys.of(feedId == 9 ? "Solo" : "Shop", url(feedId));
	}

	private static long epoch(String imported) {
		return Instant.parse(imported.replace(' ', 'T') + "Z").toEpochMilli();
	}

	private void nightPass(Integer... feedIds) {
		List<DataSourceProperties> read = feedService.getFeedsUrl().stream()
				.filter(ds -> List.of(feedIds).contains(Integer.valueOf(ds.getNetworkFeedId()))).toList();
		journal.startPass(read, read);
	}

	private void okRead(int feedId, String imported) {
		String key = key(feedId);
		journal.readStarted(key, FeedKeys.datasourceConfigName(key), NIGHT, NIGHT,
				imported == null ? null : epoch(imported));
		journal.readEnded(key, NIGHT, FeedReadOutcome.OK, 10, 10, null);
	}
}
