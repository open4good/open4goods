package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.FeedReadJournalService.PassResume;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.api.services.OfferExpiryByFeedRead.PassVerdict;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.DataFragmentCompletionService;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.LoggerFactory;

import com.sun.net.httpserver.HttpServer;

/**
 * GOU-4803, GOU-4952: the price aggregation expires an offer once every feed of its datasource configuration ended, in
 * one feed pass, a valid and settled read without it, keeps one offer per feed apart from the displayed one when enabled, and changes nothing when off. The rule reads a real feed
 * read journal (GOU-4801), so the median of the previous {@code OK} reads is computed as in production.
 */
class PriceAggregationFeedReadExpiryTest {

	private static final long HOUR = 3_600_000L;

	private static final long NOW = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();

	/** Feed of darty.com read directly. */
	private static final String URL_A = "https://feeds.example.org/darty.csv?key=secret";
	private static final String FEED_A = FeedKeys.of("darty.yml", URL_A);

	/** Another feed giving the same datasource name, through a network. */
	private static final String URL_B = "https://productdata.awin.com/fid/1/feed.csv";
	private static final String FEED_B = FeedKeys.of("darty-awin.yml", URL_B);

	/** Feeds of one merchant, which moves its products between them. */
	private static final String MANO = "manomano.fr";
	private static final String URL_MANO_A = "https://productdata.awin.com/fid/10/feed.csv";
	private static final String URL_MANO_Z = "https://productdata.awin.com/fid/36/feed.csv";
	private static final String MANO_A = FeedKeys.of(MANO, URL_MANO_A);
	private static final String MANO_Z = FeedKeys.of(MANO, URL_MANO_Z);

	/** Starts of the passes of the night before (N) and of the last night (N+1). */
	private static final long NIGHT = NOW - 34 * HOUR;
	private static final long NEXT_NIGHT = NOW - 10 * HOUR;

	@TempDir
	Path folder;

	private FeedReadJournalService journal;

	/** Time given by the clock of the journal. */
	private long clockMillis = NOW;

	/** Fragments queued and aggregated, as the realtime aggregation counts them. */
	private final MutableProgress progress = new MutableProgress();

	@BeforeEach
	void setUp() {
		journal = startJournal();
	}

	/** Opens the journal, reading back its file as a start of the api does. */
	private FeedReadJournalService startJournal() {
		FeedReadJournalService started = new FeedReadJournalService(folder.resolve("journal.json"), new Clock() {
			@Override
			public Instant instant() {
				return Instant.ofEpochMilli(clockMillis);
			}

			@Override
			public ZoneId getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(ZoneId zone) {
				return this;
			}
		});
		started.setFragmentProgress(progress);
		return started;
	}

	@Test
	void aValidReadExpiresTheOffersOfItsFeedItDidNotHoldAndKeepsTheOthers() {
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 2 * HOUR, 100);
		Product product = product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A),
				offer("darty.com", ProductCondition.REFURBISHED, 399, NOW - HOUR, FEED_A),
				offer("fnac.com", ProductCondition.NEW, 509, NOW - 30 * HOUR, null));

		aggregation(Mode.ON).refreshPrices(product, NOW);

		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName, AggregatedPrice::getProductState)
				.containsExactlyInAnyOrder(tuple("darty.com", ProductCondition.REFURBISHED),
						tuple("fnac.com", ProductCondition.NEW));
		assertThat(product.getOffersCount()).isEqualTo(2);
		assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(399);
		assertThat(product.getPrice().getOfferFeedKeys()).containsExactly(FEED_A);
	}

	/** GOU-4375: the offer of a feed is withdrawn from the prices of its market, whichever it is. */
	@Test
	void aValidReadExpiresTheOffersOfItsFeedInTheirMarket() {
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 2 * HOUR, 100);
		Product product = product(offer("fnac.com", ProductCondition.NEW, 509, NOW - HOUR, null));
		AggregatedPrice gone = offer("darty.com", ProductCondition.NEW, 399, NOW - 30 * HOUR, FEED_A);
		gone.setMarket(Market.AT);
		AggregatedPrice kept = offer("mediamarkt.at", ProductCondition.NEW, 449, NOW - HOUR, null);
		kept.setMarket(Market.AT);
		product.getPrice().addOffer(gone);
		product.getPrice().addOffer(kept);

		aggregation(Mode.ON).refreshPrices(product, NOW);

		assertThat(product.getPrice().forMarket(Market.AT).getOffers()).containsExactly(kept);
		assertThat(product.getPrice().forMarket(Market.AT).getMinPrice()).isEqualTo(kept);
		assertThat(product.offersCount(Market.AT)).isEqualTo(1);
		assertThat(product.getPrice().getOfferFeedKeys()).isEmpty();
		assertThat(product.getOffersCount()).isEqualTo(1);
		assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(509);
	}

	@ParameterizedTest
	@EnumSource(value = FeedReadOutcome.class, names = { "FAILED", "INTERRUPTED" })
	void aFailedOrInterruptedReadExpiresNothing(FeedReadOutcome outcome) {
		validHistory(FEED_A);
		journal.readStarted(FEED_A, "darty.yml", NOW - 2 * HOUR, pass(NOW - 2 * HOUR, "darty.yml", URL_A), null);
		journal.readEnded(FEED_A, NOW - 2 * HOUR, outcome, 3, 2, null);
		Product product = product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A));

		aggregation(Mode.ON).refreshPrices(product, NOW);

		// The previous valid read started before the offer was seen
		assertThat(product.getPrice().getOffers()).hasSize(1);
	}

	@Test
	void aReadWhoseVolumeFallsExpiresNothing() {
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 2 * HOUR, 69);
		Product product = product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A));

		aggregation(Mode.ON).refreshPrices(product, NOW);

		assertThat(product.getPrice().getOffers()).hasSize(1);
	}

	@Test
	void aReadExpiresNothingUntilItsFragmentsAreAggregated() {
		validHistory(FEED_A);
		// 5 fragments queued during the read, none aggregated yet
		progress.queued = 5;
		okRead(FEED_A, NOW - 2 * HOUR, 100);
		OfferExpiryByFeedRead expiry = expiry(Mode.ON);
		Product product = product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A));

		new PriceAggregationService(LoggerFactory.getLogger(getClass()), null, expiry).refreshPrices(product, NOW);
		assertThat(product.getPrice().getOffers()).hasSize(1);

		progress.aggregated = 5;
		journal.settleReads();
		new PriceAggregationService(LoggerFactory.getLogger(getClass()), null, expiry).refreshPrices(product, NOW);
		assertThat(product.getPrice().getOffers()).isEmpty();
		assertThat(journal.lastRead(FEED_A)).hasValueSatisfying(read -> assertThat(read.settledAt()).isEqualTo(NOW));
	}

	@Test
	void aReadWithoutPreviousOkReadHasNoVolumeToBeJudgedAndExpiresNothing() {
		okRead(FEED_A, NOW - 2 * HOUR, 100);
		Product product = product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A));

		aggregation(Mode.ON).refreshPrices(product, NOW);

		assertThat(product.getPrice().getOffers()).hasSize(1);
	}

	@Test
	void aFeedWithoutJournalKeepsThe48HourRule() {
		Product product = product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A),
				offer("boulanger.com", ProductCondition.NEW, 489, NOW - 49 * HOUR, FEED_B));

		aggregation(Mode.ON).refreshPrices(product, NOW);

		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_A);
	}

	/**
	 * Two feeds give darty.com: both offers are stored, one shown; the valid read of one feed expires its own offer
	 * only, and the other one is shown.
	 */
	@Test
	void theExpiryOfAFeedNeverTouchesTheOfferOfAnotherFeedOfTheSameName() {
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 2 * HOUR, 100);
		validHistory(FEED_B);
		Product product = product(offer("darty.com", ProductCondition.NEW, 479, NOW - 30 * HOUR, FEED_A),
				offer("darty.com", ProductCondition.NEW, 489, NOW - 30 * HOUR, FEED_B));

		aggregation(Mode.DRY_RUN).refreshPrices(product, NOW);

		// Dry run: nothing expires, the cheapest is shown, the other feed's offer is kept apart
		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_A);
		assertThat(product.getPrice().getFeedOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_B);
		assertThat(product.getOffersCount()).isEqualTo(1);
		assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(479);
		assertThat(product.getPrice().getOfferFeedKeys()).containsExactlyInAnyOrder(FEED_A, FEED_B);

		aggregation(Mode.ON).refreshPrices(product, NOW);

		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_B);
		assertThat(product.getPrice().getFeedOffers()).isEmpty();
		assertThat(product.getOffersCount()).isEqualTo(1);
		assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(489);
		assertThat(product.getPrice().getOfferFeedKeys()).containsExactly(FEED_B);
	}

	/**
	 * GOU-4952: ManoMano moves a product from feed A to feed Z between two nights, and A is read first. The offer stays
	 * during the whole pass, also when Z was read after A the night before: that read of Z is no evidence.
	 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void anOfferMovedToAnotherFeedOfItsMerchantNeverExpires(boolean otherFeedReadLastTheNightBefore) {
		manoHistory();
		pass(NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NIGHT + (otherFeedReadLastTheNightBefore ? 1 : 5) * HOUR, NIGHT, 100);
		read(MANO_Z, NIGHT + (otherFeedReadLastTheNightBefore ? 5 : 1) * HOUR, NIGHT, 100);
		Product product = product(mano(499, NIGHT + (otherFeedReadLastTheNightBefore ? 1 : 5) * HOUR + 1, MANO_A));
		aggregation(Mode.ON).refreshPrices(product, NIGHT + 6 * HOUR);
		assertThat(product.getPrice().getOffers()).hasSize(1);

		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		aggregation(Mode.ON).refreshPrices(product, NEXT_NIGHT);
		assertThat(product.getPrice().getOffers()).hasSize(1);
		// The rule by feed made it expire here
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		aggregation(Mode.ON).refreshPrices(product, NEXT_NIGHT + 2 * HOUR);
		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(MANO_A);

		// Feed Z gives it again
		product.getPrice().getOffers().add(mano(489, NEXT_NIGHT + 6 * HOUR + 1, MANO_Z));
		read(MANO_Z, NEXT_NIGHT + 6 * HOUR, NEXT_NIGHT, 100);
		aggregation(Mode.ON).refreshPrices(product, NOW);
		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(MANO_Z);
		// The copy of feed A has expired
		assertThat(product.getPrice().getFeedOffers()).isEmpty();
	}

	@Test
	void anOfferNoFeedOfItsMerchantGivesExpiresOnceTheLastOneIsSettled() {
		manoHistory();
		Product product = product(mano(499, NIGHT + HOUR, MANO_A));
		OfferExpiryByFeedRead expiry = expiry(Mode.ON);

		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		assertThat(offersLeft(expiry, product)).isEqualTo(1);
		// The last feed is read, its fragments wait
		progress.queued = 5;
		read(MANO_Z, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, 100);
		assertThat(offersLeft(expiry, product)).isEqualTo(1);

		progress.aggregated = 5;
		assertThat(offersLeft(expiry, product)).isZero();
		assertThat(expiry.expiredBefore(MANO)).hasValue(NEXT_NIGHT);
	}

	@ParameterizedTest
	@ValueSource(strings = { "FAILED", "INTERRUPTED", "FALLING", "NOT_READ" })
	void aFeedNotValidlyReadKeepsTheOffersOfItsWholeMerchant(String read) {
		manoHistory();
		Product product = product(mano(499, NIGHT + HOUR, MANO_A));

		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		if (read.equals("FALLING")) {
			read(MANO_Z, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, 69);
		} else if (!read.equals("NOT_READ")) {
			journal.readStarted(MANO_Z, MANO, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, null);
			journal.readEnded(MANO_Z, NEXT_NIGHT + 2 * HOUR, FeedReadOutcome.valueOf(read), 100, 100, null);
		}

		assertThat(offersLeft(expiry(Mode.ON), product)).isEqualTo(1);
		// The complete pass before still applies
		assertThat(expiry(Mode.ON).expiredBefore(MANO)).hasValue(NIGHT - 24 * HOUR);
	}

	/**
	 * GOU-5035: a file cut at a round number of lines, or just under a million, lacks offers still on sale. It keeps the
	 * offers of its whole merchant, with one feed or several; other volumes expire them as before.
	 */
	@ParameterizedTest
	@CsvSource({ "999999, 1", "1000000, 1", "500000, 1", "20000, 1", "10000, 1", "190183, 0", "9999, 0", "20001, 0",
			"499998, 0", "999900, 1", "999913, 1", "999995, 1", "999899, 0", "1000001, 0", "984450, 0", "987831, 0" })
	void aReadCutByTheNetworkExpiresNothing(long lines, int offersLeft) {
		manoHistory();
		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		read(MANO_Z, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, lines);
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 2 * HOUR, lines);

		assertThat(offersLeft(expiry(Mode.ON), product(mano(499, NIGHT + HOUR, MANO_A)))).isEqualTo(offersLeft);
		assertThat(offersLeft(expiry(Mode.ON),
				product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A)))).isEqualTo(offersLeft);
	}

	/** GOU-5035: a feed cut the night before is not judged complete because it ends just under the cap tonight. */
	@Test
	void aFeedCutTheNightBeforeStillExpiresNothing() {
		manoHistory();
		pass(NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NIGHT + HOUR, NIGHT, 100);
		read(MANO_Z, NIGHT + 2 * HOUR, NIGHT, 500_000);
		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		read(MANO_Z, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, 499_812);
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 26 * HOUR, 500_000);
		okRead(FEED_A, NOW - 2 * HOUR, 499_812);

		assertThat(offersLeft(expiry(Mode.ON), product(mano(499, NIGHT + HOUR, MANO_A)))).isEqualTo(1);
		assertThat(offersLeft(expiry(Mode.ON),
				product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A)))).isEqualTo(1);
	}

	/**
	 * A feed read by hand, or still queued by the pass before when the next one starts, does not complete the pass: the
	 * feeds were not read together. The late read completes its own pass.
	 */
	@Test
	void aReadQueuedOutsideThePassDoesNotCompleteIt() {
		manoHistory();
		Product product = product(mano(499, NIGHT + HOUR, MANO_A));
		pass(NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NIGHT + HOUR, NIGHT, 100);
		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, 100);
		OfferExpiryByFeedRead expiry = expiry(Mode.ON);

		read(MANO_Z, NEXT_NIGHT + 3 * HOUR, null, 100);
		assertThat(offersLeft(expiry, product)).isEqualTo(1);
		assertThat(expiry.expiredBefore(MANO)).hasValue(NIGHT - 24 * HOUR);

		read(MANO_Z, NEXT_NIGHT + 4 * HOUR, NIGHT, 100);
		assertThat(offersLeft(expiry, product)).isEqualTo(1);
		assertThat(expiry.expiredBefore(MANO)).hasValue(NIGHT);
	}

	/**
	 * A feed taken out of the configuration no longer blocks its merchant, and its offers expire with the others.
	 */
	@ParameterizedTest
	@ValueSource(booleans = { true, false })
	void aFeedNoLongerConfiguredDoesNotBlockItsMerchant(boolean oneFeedLeft) {
		String urlB = "https://productdata.awin.com/fid/11/feed.csv";
		String[] left = oneFeedLeft ? new String[] { URL_MANO_A } : new String[] { URL_MANO_A, urlB };
		manoHistory();
		pass(NIGHT, MANO, URL_MANO_A, URL_MANO_Z, urlB);
		for (String url : List.of(URL_MANO_A, urlB)) {
			read(FeedKeys.of(MANO, url), NIGHT + HOUR, NIGHT, 100);
		}
		Product product = product(mano(499, NIGHT + 2 * HOUR, MANO_Z));

		pass(NEXT_NIGHT, MANO, left);
		assertThat(offersLeft(expiry(Mode.ON), product)).isEqualTo(1);
		for (String url : left) {
			read(FeedKeys.of(MANO, url), NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		}

		assertThat(offersLeft(expiry(Mode.ON), product)).isZero();
	}

	/** GOU-4953: a batch of the read of feed A failed, its offers may not be refreshed: the pass expires no offer. */
	@Test
	void aPassWithALostBatchExpiresNothingInItsMerchant() {
		manoHistory();
		journal.settleReads();
		Product product = product(mano(499, NIGHT + HOUR, MANO_A));
		Product ofOtherFeed = product(mano(499, NIGHT + HOUR, MANO_Z));
		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		progress.lostFeed = MANO_A;
		progress.lostAt = NEXT_NIGHT + HOUR + 1;
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		read(MANO_Z, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, 100);
		OfferExpiryByFeedRead expiry = expiry(Mode.ON);

		assertThat(offersLeft(expiry, product)).isEqualTo(1);
		assertThat(offersLeft(expiry, ofOtherFeed)).isEqualTo(1);
		assertThat(expiry.expiredBefore(MANO)).hasValue(NIGHT - 24 * HOUR);
	}

	/**
	 * GOU-4953: once the expiry date of a group is known, the aggregation of its offers does not wait for the journal,
	 * held here by another thread; a change of the journal is seen by the next one.
	 */
	@Test
	void theAggregationTakesNoLockOfTheJournalWhileNothingChanged() throws Exception {
		manoHistory();
		OfferExpiryByFeedRead expiry = expiry(Mode.ON);
		assertThat(offersLeft(expiry, product(mano(499, NIGHT + HOUR, MANO_A)))).isEqualTo(1);
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Thread holder = new Thread(() -> {
			synchronized (journal) {
				held.countDown();
				try {
					release.await();
				} catch (InterruptedException e) {
					Thread.currentThread().interrupt();
				}
			}
		});
		holder.start();
		try {
			held.await();
			Product product = product(mano(499, NIGHT - 25 * HOUR, MANO_A), mano(489, NIGHT + HOUR, MANO_Z));
			assertTimeoutPreemptively(Duration.ofSeconds(10),
					() -> new PriceAggregationService(LoggerFactory.getLogger(getClass()), null, expiry)
							.refreshPrices(product, NIGHT + 2 * HOUR));
			assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(MANO_Z);
		} finally {
			release.countDown();
			holder.join();
		}

		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		read(MANO_Z, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		assertThat(offersLeft(expiry, product(mano(499, NIGHT + HOUR, MANO_A)))).isZero();
	}

	/** The api restarts in the middle of a pass: its queue is lost, the pass is never complete, the next one is. */
	@Test
	void aRestartInTheMiddleOfAPassLeavesItIncomplete() {
		manoHistory();
		Product product = product(mano(499, NIGHT + HOUR, MANO_A));
		pass(NEXT_NIGHT, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		journal.settleReads();
		journal.readStarted(MANO_Z, MANO, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, null);

		journal = startJournal();
		assertThat(offersLeft(expiry(Mode.ON), product)).isEqualTo(1);
		// The complete pass before the restart is kept
		assertThat(expiry(Mode.ON).expiredBefore(MANO)).hasValue(NIGHT - 24 * HOUR);
		read(MANO_Z, NEXT_NIGHT + 4 * HOUR, null, 100);
		assertThat(offersLeft(expiry(Mode.ON), product)).isEqualTo(1);

		long afterRestart = NEXT_NIGHT + 5 * HOUR;
		pass(afterRestart, MANO, URL_MANO_A, URL_MANO_Z);
		read(MANO_A, afterRestart + HOUR, afterRestart, 100);
		read(MANO_Z, afterRestart + 2 * HOUR, afterRestart, 100);
		assertThat(offersLeft(expiry(Mode.ON), product)).isZero();
	}

	/**
	 * GOU-5539: the same restart with the pass resumed. The merchant is complete at the original start of the pass, so an
	 * offer read before the stop does not expire, and one the pass did not see does.
	 */
	@Test
	void aResumedPassExpiresFromItsOriginalStart() {
		manoHistory();
		List<DataSourceProperties> feeds = List.of(datasource(MANO, URL_MANO_A), datasource(MANO, URL_MANO_Z));
		clockMillis = NEXT_NIGHT;
		assertThat(journal.startFullPass(feeds)).isEqualTo(NEXT_NIGHT);
		clockMillis = NEXT_NIGHT + HOUR;
		read(MANO_A, NEXT_NIGHT + HOUR, NEXT_NIGHT, 100);
		clockMillis = NEXT_NIGHT + 2 * HOUR;
		journal.readStarted(MANO_Z, MANO, NEXT_NIGHT + 2 * HOUR, NEXT_NIGHT, null);
		journal.stoppedWithoutLoss(true);
		clockMillis = NEXT_NIGHT + 3 * HOUR;

		journal = startJournal();
		assertThat(journal.incompletePasses(MANO)).containsEntry(PassIncompleteCause.RESTART, 1L);
		PassResume resume = journal.resumeFullPass(feeds, Duration.ofHours(16), 3, true);
		assertThat(resume.startedAt()).isEqualTo(NEXT_NIGHT);
		assertThat(resume.feedKeys()).containsExactly(MANO_Z);
		Product product = product(mano(499, NIGHT + HOUR, MANO_A), mano(500, NEXT_NIGHT + HOUR, MANO_A));
		// Nothing expires before the cut file is read
		assertThat(expiry(Mode.ON).expiredBefore(MANO)).hasValue(NIGHT - 24 * HOUR);

		read(MANO_Z, NEXT_NIGHT + 4 * HOUR, resume.startedAt(), 100);

		assertThat(expiry(Mode.ON).expiredBefore(MANO)).hasValue(NEXT_NIGHT);
		assertThat(offersLeft(expiry(Mode.ON), product)).isEqualTo(1);
		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getTimeStamp)
				.containsExactly(NEXT_NIGHT + HOUR);
		assertThat(journal.incompletePasses(MANO)).isEmpty();
	}

	/** A merchant of one feed keeps the rule by feed: a valid read queued by hand expires its offers too. */
	@Test
	void theOnlyFeedOfAMerchantReadByHandExpiresItsOffers() {
		validHistory(FEED_A);
		read(FEED_A, NOW - 2 * HOUR, null, 100);
		Product product = product(offer("darty.com", ProductCondition.NEW, 499, NOW - 30 * HOUR, FEED_A));

		assertThat(offersLeft(expiry(Mode.ON), product)).isZero();
		assertThat(expiry(Mode.ON).expiredBefore("darty.yml")).hasValue(NOW - 2 * HOUR);
	}

	/**
	 * Off by default: a valid read expires nothing and one offer per datasource name and condition is kept, as with
	 * the price aggregation built without the rule. Offers kept apart by a former dry run are ignored and dropped.
	 */
	@Test
	void offChangesNothing() {
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 2 * HOUR, 100);
		Product off = product(offer("darty.com", ProductCondition.NEW, 479, NOW - 30 * HOUR, FEED_A),
				offer("darty.com", ProductCondition.NEW, 489, NOW - 30 * HOUR, FEED_B));
		Product before = product(offer("darty.com", ProductCondition.NEW, 479, NOW - 30 * HOUR, FEED_A),
				offer("darty.com", ProductCondition.NEW, 489, NOW - 30 * HOUR, FEED_B));

		aggregation(Mode.OFF).refreshPrices(off, NOW);
		new PriceAggregationService(LoggerFactory.getLogger(getClass())).refreshPrices(before, NOW);

		assertThat(off.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_A);
		assertThat(off.getPrice().getFeedOffers()).isEmpty();
		assertThat(off.getPrice().getOfferFeedKeys()).containsExactly(FEED_A);
		assertThat(before.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_A);
		assertThat(before.getPrice().getOfferFeedKeys()).containsExactly(FEED_A);

		// The offers kept by a former dry run are never candidates in off, and are dropped
		Product formerDryRun = product(offer("darty.com", ProductCondition.NEW, 479, NOW - 30 * HOUR, FEED_A));
		formerDryRun.getPrice().getFeedOffers().add(offer("darty.com", ProductCondition.NEW, 469, NOW - 30 * HOUR, FEED_B));
		aggregation(Mode.OFF).refreshPrices(formerDryRun, NOW);
		assertThat(formerDryRun.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey).containsExactly(FEED_A);
		assertThat(formerDryRun.getPrice().getMinPrice().getPrice()).isEqualTo(479);
		assertThat(formerDryRun.getPrice().getFeedOffers()).isEmpty();
		assertThat(formerDryRun.getPrice().getOfferFeedKeys()).containsExactly(FEED_A);
	}

	/**
	 * Review of #4556: darty.com given by two feeds. Feed B read at 20:30 gives b1 at 90 EUR; feed A, a long read,
	 * gives two rows of the product, a1 at 100 EUR (23:30) then a2 at 120 EUR (09:00). Off shows a2: b1 is out of the
	 * 12 h window of a2, and a1 lost to b1 at 23:30. A dry run shows exactly the same, and only stores b1 apart.
	 */
	@Test
	void aDryRunShowsTheSameOfferPriceAndCountAsOff() {
		Product off = longReadOfFeedA(Mode.OFF);
		Product dryRun = longReadOfFeedA(Mode.DRY_RUN);
		Product before = longReadOfFeedA(null);

		assertThat(off.getPrice().getOffers()).extracting(AggregatedPrice::getPrice).containsExactly(120.0);
		for (Product product : List.of(off, before)) {
			assertThat(dryRun.getPrice().getOffers()).usingRecursiveFieldByFieldElementComparator()
					.containsExactlyInAnyOrderElementsOf(product.getPrice().getOffers());
			assertThat(dryRun.getPrice().getMinPrice().getPrice()).isEqualTo(product.getPrice().getMinPrice().getPrice());
			assertThat(dryRun.getOffersCount()).isEqualTo(product.getOffersCount()).isEqualTo(1);
			assertThat(dryRun.getPrice().getNewPricehistory()).extracting(PriceHistory::getPrice)
					.containsExactlyElementsOf(product.getPrice().getNewPricehistory().stream().map(PriceHistory::getPrice).toList());
		}
		assertThat(dryRun.getPrice().getFeedOffers()).extracting(AggregatedPrice::getPrice).containsExactly(90.0);
		assertThat(dryRun.getPrice().getOfferFeedKeys()).containsExactlyInAnyOrder(FEED_A, FEED_B);
		assertThat(off.getPrice().getFeedOffers()).isEmpty();
	}

	/**
	 * Same feeds in mode on: one {@code currentOffer} over the valid offers of every feed, the rule of off. Anchored on
	 * a2 (09:00), b1 (20:30) is out of the window and a1 (23:30), kept for feed A, is the lowest in it.
	 */
	@Test
	void onShowsTheRuleOfOffOverTheValidOffersOfEveryFeed() {
		Product on = longReadOfFeedA(Mode.ON);

		assertThat(on.getPrice().getOffers()).extracting(AggregatedPrice::getPrice).containsExactly(100.0);
		assertThat(on.getPrice().getMinPrice().getPrice()).isEqualTo(100.0);
		assertThat(on.getOffersCount()).isEqualTo(1);
		assertThat(on.getPrice().getFeedOffers()).extracting(AggregatedPrice::getPrice).containsExactly(90.0);
	}

	/**
	 * GOU-4896: a row read out of stock also loses the copy of its offer kept for its feed, which would otherwise come
	 * back at the next aggregation.
	 */
	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void aRowOutOfStockLosesItsCopyKeptForItsFeed(Mode mode) throws Exception {
		long now = System.currentTimeMillis();
		AggregatedPrice otherFeed = offer("darty.com", ProductCondition.NEW, 499, now - HOUR, FEED_A);
		Product product = product(offer("darty.com", ProductCondition.NEW, 489, now - HOUR, FEED_B), otherFeed);
		aggregation(mode).refreshPrices(product, now);
		assertThat(product.getPrice().getFeedOffers()).containsExactly(otherFeed);

		DataFragment outOfStock = DataFragment.newOffer(otherFeed.getUrl(), "darty.com");
		outOfStock.setInStock(InStock.OUTOFSTOCK);
		aggregation(mode).onDataFragment(outOfStock, product, null);

		assertThat(product.getPrice().getFeedOffers()).isEmpty();
		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getPrice).containsExactly(489.0);
	}

	/**
	 * Replays the feeds of the review scenario, each offer aggregated when it is read.
	 *
	 * @param mode mode of the expiry, {@code null} for the price aggregation built without it
	 */
	private Product longReadOfFeedA(Mode mode) {
		PriceAggregationService aggregation = mode == null ? new PriceAggregationService(LoggerFactory.getLogger(getClass()))
				: aggregation(mode);
		long evening = NOW - 24 * HOUR;
		Product product = new Product(123L);
		for (AggregatedPrice offer : List.of(offer("darty.com", ProductCondition.NEW, 90, evening, FEED_B),
				offer("darty.com", ProductCondition.NEW, 100, evening + 3 * HOUR, FEED_A),
				offer("darty.com", ProductCondition.NEW, 120, evening + 12 * HOUR + HOUR / 2, FEED_A))) {
			product.getPrice().getOffers().add(offer);
			aggregation.refreshPrices(product, offer.getTimeStamp());
		}
		return product;
	}

	/**
	 * GOU-5247: the second and third files are downloaded while the one before is processed. Their reads are dated from
	 * the download, and none of the offers they hold expires, in a merchant of one feed (darty) as in a merchant of
	 * several feeds; the offer the feed no longer gives does.
	 */
	@Test
	void theOffersOfAFileDownloadedAheadNeverExpire() throws Exception {
		CountDownLatch queued = new CountDownLatch(1);
		CountDownLatch aheadServed = new CountDownLatch(1);
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			await(queued);
			byte[] body = "name;price;productURL\na;10;https://shop.example/a\nb;11;https://shop.example/b\n"
					.getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
			if (exchange.getRequestURI().getPath().endsWith("darty.csv")) {
				aheadServed.countDown();
			}
		});
		server.start();
		String base = "http://127.0.0.1:" + server.getAddress().getPort();
		String dartyUrl = base + "/darty.csv";
		String manoUrl = base + "/mano-1.csv";
		String otherManoUrl = base + "/mano-2.csv";
		long now = System.currentTimeMillis();
		long night = now - 24 * HOUR;
		for (int nights = 3; nights >= 1; nights--) {
			long before = now - nights * 24 * HOUR;
			read(FeedKeys.of("darty.yml", dartyUrl), before, pass(before, "darty.yml", dartyUrl), 2);
			long manoPass = pass(before, MANO, manoUrl, otherManoUrl);
			read(FeedKeys.of(MANO, manoUrl), before, manoPass, 2);
			read(FeedKeys.of(MANO, otherManoUrl), before, manoPass, 2);
		}
		long dartyPass = pass(now, "darty.yml", dartyUrl);
		long manoPass = pass(now, MANO, manoUrl, otherManoUrl);
		clockMillis = now;

		FeedIndexingProperties properties = new FeedIndexingProperties();
		properties.setWorkerPauseDurationMs(10);
		properties.setDownloadAhead(true);
		List<AggregatedPrice> offers = new CopyOnWriteArrayList<>();
		FeedIndexingService feeds = new FeedIndexingService(properties, new DataFragmentCompletionService(),
				(fragment, name) -> {
					// The next file is downloaded before the first offer of the current one is dated in the index
					await(aheadServed);
					offers.add(offer(name, ProductCondition.NEW, fragment.getPrice().getPrice(),
							fragment.getPrice().getTimeStamp(), fragment.getFeedKey()));
				}, new RemoteFileCachingService(folder.resolve("cache").toString(), new RemoteFileCachingProperties(),
						folder.resolve("feeds").toFile()), folder.resolve("logs").toString());
		feeds.setReadListener(journal);
		try {
			feeds.start(datasource(MANO, manoUrl), MANO, manoPass);
			feeds.start(datasource("darty.yml", dartyUrl), "darty.yml", dartyPass);
			feeds.start(datasource(MANO, otherManoUrl), MANO, manoPass);
			queued.countDown();
			long deadline = System.nanoTime() + Duration.ofSeconds(20).toNanos();
			while (System.nanoTime() < deadline && (offers.size() < 6
					|| journal.lastRead(FeedKeys.of(MANO, otherManoUrl)).filter(read -> read.outcome() == FeedReadOutcome.OK
							&& Long.valueOf(manoPass).equals(read.passStartedAt())).isEmpty())) {
				Thread.sleep(10);
			}
		} finally {
			feeds.destroy();
			server.stop(0);
		}

		assertThat(offers).hasSize(6);
		OfferExpiryByFeedRead expiry = expiry(Mode.ON);
		// Both passes make offers expire: darty from the start of its read, dated before the end of the file before it
		long dartyRead = journal.lastRead(FeedKeys.of("darty.yml", dartyUrl)).orElseThrow().startedAt();
		assertThat(expiry.expiredBefore("darty.yml")).hasValue(dartyRead);
		assertThat(expiry.expiredBefore(MANO)).hasValue(manoPass);
		assertThat(dartyRead).isBetween(dartyPass, offers.get(1).getTimeStamp());
		assertThat(offers).noneMatch(offer -> expiry.isExpired(offer, null));
		assertThat(expiry.isExpired(offer("darty.yml", ProductCondition.NEW, 9, night, FeedKeys.of("darty.yml", dartyUrl)),
				null)).isTrue();
	}

	// ---- Offers the feed line registry follows (GOU-5708, ADR 0030)

	/**
	 * What must hold before the removal by the registry is merged: while {@code feed.indexation.line-registry} is not
	 * on, nothing follows the offers, and an {@code expiresAt} changes neither what expires nor what is kept, in any mode
	 * of the expiry by feed read.
	 */
	@ParameterizedTest
	@EnumSource(Mode.class)
	void withoutTheLineRegistryAnOfferGoesByItsDateWhateverItsExpiresAt(Mode mode) {
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 2 * HOUR, 100);
		OfferExpiryByFeedRead expiry = expiry(mode);
		assertThat(expiry.honoursExpiresAt()).isFalse();
		for (long seenAt : List.of(NOW - 72 * HOUR, NOW - 30 * HOUR, NOW - HOUR)) {
			AggregatedPrice plain = offer("darty.com", ProductCondition.NEW, 499, seenAt, FEED_A);
			AggregatedPrice extended = offer("darty.com", ProductCondition.NEW, 499, seenAt, FEED_A);
			extended.setExpiresAt(NOW + 120 * HOUR);
			assertThat(expiry.follows(extended)).isFalse();
			assertThat(expiry.isExpired(plain, 123L)).isEqualTo(mode == Mode.ON && seenAt < NOW - 2 * HOUR);
			assertThat(expiry.isExpired(extended, 123L)).isEqualTo(expiry.isExpired(plain, 123L));
			// 2 days for every offer, then the read of its feed in mode on
			int left = seenAt < NOW - 48 * HOUR || expiry.isExpired(plain, 123L) ? 0 : 1;
			assertThat(offersLeft(expiry, product(plain))).isEqualTo(left);
			assertThat(offersLeft(expiry, product(extended))).isEqualTo(left);
		}
		assertThat(expiry.verdict("darty.yml", NOW - 2 * HOUR))
				.isEqualTo(mode == Mode.ON ? PassVerdict.COMPLETE : PassVerdict.INCOMPLETE);
	}

	/** In on, the registry decides for the offers it follows, not their date: a skipped line no longer writes it. */
	@Test
	void anOfferTheLineRegistryFollowsExpiresWhenTheRegistryNoLongerHoldsItsGtin() {
		validHistory(FEED_A);
		okRead(FEED_A, NOW - 2 * HOUR, 100);
		OfferExpiryByFeedRead expiry = expiry(Mode.ON);
		Set<Long> gone = new HashSet<>();
		expiry.follow(registry(gone));
		assertThat(expiry.honoursExpiresAt()).isTrue();

		AggregatedPrice skipped = offer("darty.com", ProductCondition.NEW, 499, NOW - 72 * HOUR, FEED_A);
		skipped.setExpiresAt(NOW + 120 * HOUR);
		AggregatedPrice byDate = offer("darty.com", ProductCondition.REFURBISHED, 399, NOW - 30 * HOUR, FEED_A);
		assertThat(expiry.follows(skipped)).isTrue();
		assertThat(expiry.follows(byDate)).isFalse();
		assertThat(expiry.isExpired(skipped, 123L)).as("older than the last read of its feed, and than 2 days").isFalse();
		assertThat(expiry.isExpired(byDate, 123L)).isTrue();
		assertThat(offersLeft(expiry, product(skipped, byDate))).isEqualTo(1);

		gone.add(123L);
		assertThat(expiry.isExpired(skipped, 123L)).isTrue();
		assertThat(expiry.isExpired(skipped, 124L)).isFalse();
		assertThat(expiry.isExpired(skipped, null)).as("product unknown: no doubt removes an offer").isFalse();
		assertThat(offersLeft(expiry, product(skipped))).isZero();

		// In dry run nothing expires by feed read, the offer lives until the registry takes its expiresAt away
		OfferExpiryByFeedRead dryRun = expiry(Mode.DRY_RUN);
		dryRun.follow(registry(gone));
		assertThat(dryRun.isExpired(skipped, 123L)).isFalse();
		assertThat(offersLeft(dryRun, product(skipped))).isEqualTo(1);
	}

	/**
	 * A line read for a product leaves the older offers of its feeds on that product 2 days from this read, not their 8
	 * days: the line of such an offer changed, or it is another line of the product and the first one is still on sale.
	 */
	@ParameterizedTest
	@EnumSource(Mode.class)
	void aLineReadLeavesTheFormerOffersOfItsGroupTwoDaysFromThisRead(Mode mode) {
		long written = hoursAgo(72);
		AggregatedPrice former = offer("darty.com", ProductCondition.REFURBISHED, 399, written, FEED_A);
		former.setExpiresAt(written + 192 * HOUR);
		AggregatedPrice otherGroup = offer("darty.com", ProductCondition.OCCASION, 299, written, FEED_B);
		otherGroup.setExpiresAt(written + 192 * HOUR);
		Product product = product(former, otherGroup);
		OfferExpiryByFeedRead expiry = new OfferExpiryByFeedRead(mode, 0.7, journal);
		expiry.follow(registry(Set.of()));
		PriceAggregationService aggregation = new PriceAggregationService(LoggerFactory.getLogger(getClass()), null, expiry);

		DataFragment line = fragment(FEED_A, 499, hoursAgo(1), null);
		line.setExpiresAt(hoursAgo(1) + 192 * HOUR);
		try {
			aggregation.onDataFragment(line, product, null);
		} catch (AggregationSkipException e) {
			throw new AssertionError(e);
		}
		aggregation.refreshPrices(product, NOW_REAL);

		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getPrice, AggregatedPrice::getExpiresAt)
				.containsExactlyInAnyOrder(tuple(399.0, hoursAgo(1) + 48 * HOUR), tuple(499.0, hoursAgo(1) + 192 * HOUR),
						tuple(299.0, written + 192 * HOUR));

		aggregation.refreshPrices(product, NOW_REAL + 47 * HOUR + 1);
		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getPrice)
				.as("2 days after the read of the line").containsExactlyInAnyOrder(499.0, 299.0);
	}

	/** The registry removes at once what a pass did not see only for a pass this proves, each feed read by the pass. */
	@Test
	void aPassIsProvenForTheLineRegistryOnceItsReadsAreSettledAndValidInModeOn() {
		validHistory(FEED_A);
		long pass = pass(NOW - 2 * HOUR, "darty.yml", URL_A);
		journal.readStarted(FEED_A, "darty.yml", NOW - 2 * HOUR + 1, pass, null);
		OfferExpiryByFeedRead expiry = new OfferExpiryByFeedRead(Mode.ON, 0.7, journal);
		assertThat(expiry.verdict("darty.yml", pass)).as("read running").isEqualTo(PassVerdict.PENDING);
		progress.queued = 5;
		journal.readEnded(FEED_A, NOW - 2 * HOUR + 1, FeedReadOutcome.OK, 100, 100, null);
		journal.settleReads();
		assertThat(expiry.verdict("darty.yml", pass)).as("fragments not aggregated").isEqualTo(PassVerdict.PENDING);
		progress.aggregated = 5;
		journal.settleReads();
		assertThat(expiry.verdict("darty.yml", pass)).isEqualTo(PassVerdict.COMPLETE);
		assertThat(expiry.verdict("darty.yml", NOW - 48 * HOUR)).as("not the last complete pass")
				.isNotEqualTo(PassVerdict.COMPLETE);
		assertThat(expiry.verdict("darty-awin.yml", pass)).isEqualTo(PassVerdict.INCOMPLETE);
		for (Mode mode : List.of(Mode.OFF, Mode.DRY_RUN)) {
			assertThat(new OfferExpiryByFeedRead(mode, 0.7, journal).verdict("darty.yml", pass))
					.as("offers do not expire by feed read").isEqualTo(PassVerdict.INCOMPLETE);
		}

		// The same feed read again by hand: the group of one feed now goes by this read, not by the pass
		read(FEED_A, NOW - HOUR, null, 100);
		journal.settleReads();
		assertThat(expiry.verdict("darty.yml", pass)).isNotEqualTo(PassVerdict.COMPLETE);
	}

	@ParameterizedTest
	@CsvSource({ "10, OK", "100, FAILED" })
	void aPassWhoseVolumeFallsOrWhoseReadFailsIsNeverProven(long offersIndexed, FeedReadOutcome outcome) {
		validHistory(FEED_A);
		long pass = pass(NOW - 2 * HOUR, "darty.yml", URL_A);
		journal.readStarted(FEED_A, "darty.yml", NOW - 2 * HOUR + 1, pass, null);
		journal.readEnded(FEED_A, NOW - 2 * HOUR + 1, outcome, offersIndexed, offersIndexed, null);
		journal.settleReads();
		assertThat(new OfferExpiryByFeedRead(Mode.ON, 0.7, journal).verdict("darty.yml", pass))
				.isNotEqualTo(PassVerdict.COMPLETE);
	}

	/** A registry that says gone the offers of these products, in the group of {@link #FEED_A}. */
	private static OfferExpiryByFeedRead.FollowedOffers registry(Set<Long> gone) {
		return new OfferExpiryByFeedRead.FollowedOffers() {
			@Override
			public boolean isAbsent(String datasourceConfigName, long gtin, long seenAt) {
				return "darty.yml".equals(datasourceConfigName) && gone.contains(gtin);
			}

			@Override
			public boolean isMerging(String datasourceConfigName) {
				return false;
			}
		};
	}

	/** GOU-5438: 11 hours after the pass, so within the window of its offers, the price read again replaces the old one. */
	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void aPriceReadAgainAfterThePassReplacesTheOneOfItsFeedWhenItRises(Mode mode) {
		Product product = new Product(123L);
		passRead(mode, product, FEED_A, 100, hoursAgo(11));

		readAgain(mode, product, FEED_A, 120, hoursAgo(0));

		assertShown(product, 120, FEED_A);
		assertThat(product.getPrice().getFeedOffers()).isEmpty();
		// Read once more, the price falls, then rises: each read corrects the one before
		readAgain(mode, product, FEED_A, 110, hoursAgo(0) + 1);
		assertShown(product, 110, FEED_A);
		readAgain(mode, product, FEED_A, 130, hoursAgo(0) + 2);
		assertShown(product, 130, FEED_A);
	}

	/** GOU-5438: more than 12 hours after the pass, the offers of the other feeds keep their place in its run. */
	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void aFeedReadAgainNeverPushesOutTheCheaperOfferOfAnotherFeed(Mode mode) {
		Product product = new Product(123L);
		passRead(mode, product, FEED_B, 100, hoursAgo(18));
		passRead(mode, product, FEED_A, 90, hoursAgo(17));
		assertShown(product, 90, FEED_A);

		readAgain(mode, product, FEED_A, 120, hoursAgo(0));

		assertShown(product, 100, FEED_B);
		assertThat(product.getPrice().getFeedOffers()).extracting(AggregatedPrice::getPrice).containsExactly(120d);
		// Computed again without any new offer (sweeps, batch)
		aggregation(mode).refreshPrices(product, NOW_REAL);
		assertShown(product, 100, FEED_B);
		readAgain(mode, product, FEED_A, 95, hoursAgo(0) + 1);
		assertShown(product, 95, FEED_A);
	}

	/** GOU-5438: an offer the last pass had already left behind does not come back when its successor is corrected. */
	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void aFeedReadAgainNeverBringsBackAnOfferOfAnEarlierPass(Mode mode) {
		Product product = new Product(123L);
		passRead(mode, product, FEED_B, 80, hoursAgo(41));
		passRead(mode, product, FEED_A, 100, hoursAgo(17));
		assertShown(product, 100, FEED_A);

		readAgain(mode, product, FEED_A, 120, hoursAgo(0));

		assertShown(product, 120, FEED_A);
	}

	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void aLowerPriceReadAgainIsShownAtOnce(Mode mode) {
		Product product = new Product(123L);
		passRead(mode, product, FEED_B, 90, hoursAgo(18));
		passRead(mode, product, FEED_A, 100, hoursAgo(17));

		// Two rows of the product in the same read: the lowest wins, as in a pass
		long startedAt = hoursAgo(1);
		aggregate(mode, product, fragment(FEED_A, 80, startedAt + 10, startedAt));
		aggregate(mode, product, fragment(FEED_A, 85, startedAt + 20, startedAt));

		assertShown(product, 80, FEED_A);
	}

	/**
	 * GOU-5438: after the next pass, nothing is left of the read in between, whether feed A still gives the product or
	 * feed B gives it instead (ManoMano).
	 */
	@ParameterizedTest
	@CsvSource({ "DRY_RUN, true", "DRY_RUN, false", "ON, true", "ON, false" })
	void theNextPassGivesTheSamePriceAsWithoutTheReadInBetween(Mode mode, boolean moved) {
		for (double priceReadAgain : new double[] { 50, 70, 150 }) {
			Product readAgain = new Product(123L);
			Product passesOnly = new Product(123L);
			for (Product product : List.of(readAgain, passesOnly)) {
				passRead(mode, product, FEED_A, 60, hoursAgo(26));
			}
			readAgain(mode, readAgain, FEED_A, priceReadAgain, hoursAgo(9));
			assertShown(readAgain, priceReadAgain, FEED_A);
			for (Product product : List.of(readAgain, passesOnly)) {
				if (!moved) {
					passRead(mode, product, FEED_A, 95, hoursAgo(2));
				}
				passRead(mode, product, FEED_B, 99, hoursAgo(1));
			}

			assertShown(readAgain, moved ? 99 : 95, moved ? FEED_B : FEED_A);
			assertThat(readAgain.getPrice().getOffers()).usingRecursiveFieldByFieldElementComparator()
					.containsExactlyElementsOf(passesOnly.getPrice().getOffers());
		}
	}

	/** GOU-5438: a pass over the feed soon after it was read again leaves nothing of that read either. */
	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void aPassSoonAfterAFeedWasReadAgainReplacesItsPrice(Mode mode) {
		Product product = new Product(123L);
		readAgain(mode, product, FEED_A, 80, hoursAgo(3));
		assertShown(product, 80, FEED_A);
		passRead(mode, product, FEED_B, 90, hoursAgo(2));
		readAgain(mode, product, FEED_A, 70, hoursAgo(1));
		assertShown(product, 70, FEED_A);

		passRead(mode, product, FEED_A, 100, hoursAgo(0));

		assertShown(product, 90, FEED_B);
	}

	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void aRowOutOfStockReadAgainLosesItsOffer(Mode mode) {
		Product product = new Product(123L);
		passRead(mode, product, FEED_A, 100, hoursAgo(17));
		DataFragment outOfStock = fragment(FEED_A, 100, hoursAgo(0), hoursAgo(0));
		outOfStock.setInStock(InStock.OUTOFSTOCK);

		aggregate(mode, product, outOfStock);

		assertThat(product.getPrice().getOffers()).isEmpty();
		assertThat(product.getPrice().getMinPrice()).isNull();
	}

	/** GOU-5438: the offer a row also gives in Belgium follows the same rule, in the prices of that market. */
	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void theOfferOfASecondMarketReadAgainFollowsTheSameRule(Mode mode) {
		Product product = new Product(123L);
		product.setVertical("tv");
		for (DataFragment fragment : List.of(fragment(FEED_B, 100, hoursAgo(18), null),
				fragment(FEED_A, 90, hoursAgo(17), null), fragment(FEED_A, 120, hoursAgo(0), hoursAgo(0)))) {
			fragment.setSecondMarkets(List.of(new SecondMarket(Market.BE, Set.of("tv"))));
			aggregate(mode, product, fragment);
		}

		assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(100);
		assertThat(product.getPrice().forMarket(Market.BE).getOffers()).extracting(AggregatedPrice::getPrice)
				.containsExactly(100d);
		assertThat(product.getPrice().forMarket(Market.BE).getMinPrice().getPrice()).isEqualTo(100);
	}

	/** GOU-5438: off, the offers of the other feeds are not known, and a feed read again is read as in a pass. */
	@Test
	void aFeedReadAgainChangesNothingInOff() {
		Product readAgain = new Product(123L);
		Product passesOnly = new Product(123L);
		for (Product product : List.of(readAgain, passesOnly)) {
			passRead(Mode.OFF, product, FEED_B, 100, hoursAgo(12));
			passRead(Mode.OFF, product, FEED_A, 90, hoursAgo(11));
			// Left by an earlier dry run
			product.getPrice().getOffers().iterator().next().setLastPassSeenAt(product == readAgain ? 1L : null);
		}

		readAgain(Mode.OFF, readAgain, FEED_A, 120, hoursAgo(0));
		passRead(Mode.OFF, passesOnly, FEED_A, 120, hoursAgo(0));

		assertShown(readAgain, 90, FEED_A);
		assertThat(readAgain.getPrice()).usingRecursiveComparison().isEqualTo(passesOnly.getPrice());
	}

	/**
	 * GOU-5438, GOU-3211: the history of a merchant keeps one entry per day, however often a feed is read again. In the
	 * history of the best price, the last entry may repeat a day until the next aggregation, as before.
	 */
	@ParameterizedTest
	@EnumSource(value = Mode.class, names = { "DRY_RUN", "ON" })
	void aFeedReadAgainKeepsOneHistoryEntryPerDay(Mode mode) {
		Product product = new Product(123L);
		product.setVertical("tv");
		passRead(mode, product, FEED_B, 95, hoursAgo(30));
		passRead(mode, product, FEED_A, 90, hoursAgo(29));
		int price = 100;
		for (int hour = 20; hour >= 0; hour -= 2) {
			readAgain(mode, product, FEED_A, price += hour % 4 == 0 ? 7 : -9, hoursAgo(hour));
		}

		assertThat(product.getPrice().getNewMerchantPricehistory()).isNotEmpty().extracting(PriceHistory::getDay)
				.doesNotHaveDuplicates();
		List<PriceHistory> bestPrices = product.getPrice().getNewPricehistory();
		assertThat(bestPrices.subList(0, bestPrices.size() - 1)).isNotEmpty().extracting(PriceHistory::getDay)
				.doesNotHaveDuplicates();
	}

	/** Date of the tests that aggregate fragments, which the aggregation compares with the current time. */
	private static final long NOW_REAL = System.currentTimeMillis();

	private static long hoursAgo(int hours) {
		return NOW_REAL - hours * HOUR;
	}

	private void passRead(Mode mode, Product product, String feedKey, double price, long seenAt) {
		aggregate(mode, product, fragment(feedKey, price, seenAt, null));
	}

	private void readAgain(Mode mode, Product product, String feedKey, double price, long seenAt) {
		aggregate(mode, product, fragment(feedKey, price, seenAt, seenAt));
	}

	private void aggregate(Mode mode, Product product, DataFragment fragment) {
		try {
			aggregation(mode).onDataFragment(fragment, product, null);
		} catch (AggregationSkipException e) {
			throw new AssertionError(e);
		}
	}

	private static DataFragment fragment(String feedKey, double price, long seenAt, Long offPassReadStartedAt) {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName("darty.com");
		fragment.setFeedKey(feedKey);
		fragment.setUrl("https://darty.com/" + Math.abs(feedKey.hashCode()));
		fragment.setPrice(new Price(price, Currency.EUR));
		fragment.setProductState(ProductCondition.NEW);
		fragment.setLastIndexationDate(seenAt);
		fragment.setOffPassReadStartedAt(offPassReadStartedAt);
		return fragment;
	}

	private static void assertShown(Product product, double price, String feedKey) {
		assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getPrice, AggregatedPrice::getFeedKey)
				.containsExactly(tuple(price, feedKey));
		assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(price);
		assertThat(product.getOffersCount()).isEqualTo(1);
	}

	private static DataSourceProperties datasource(String configName, String url) {
		DataSourceProperties datasource = new DataSourceProperties();
		datasource.setName(configName);
		datasource.setDatasourceConfigName(configName);
		datasource.setCsvDatasource(new CsvDataSourceProperties());
		datasource.getCsvDatasource().setDatasourceUrls(Set.of(url));
		return datasource;
	}

	private static void await(CountDownLatch latch) {
		try {
			latch.await(10, TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/**
	 * Three valid OK reads, two days to four days ago, 100 offers each: the median of a next read.
	 */
	private void validHistory(String feedKey) {
		okRead(feedKey, NOW - 96 * HOUR, 100);
		okRead(feedKey, NOW - 72 * HOUR, 100);
		okRead(feedKey, NOW - 48 * HOUR, 100);
	}

	/** A pass over a merchant of one feed, whose read ends OK. */
	private void okRead(String feedKey, long startedAt, long offersIndexed) {
		String url = feedKey.equals(FEED_A) ? URL_A : URL_B;
		read(feedKey, startedAt, pass(startedAt, FeedKeys.datasourceConfigName(feedKey), url), offersIndexed);
	}

	/** Three complete passes over the two feeds of ManoMano, the last one the night before {@link #NIGHT}. */
	private void manoHistory() {
		for (int nights = 3; nights >= 1; nights--) {
			long start = pass(NIGHT - nights * 24 * HOUR, MANO, URL_MANO_A, URL_MANO_Z);
			read(MANO_A, start + HOUR, start, 100);
			read(MANO_Z, start + 2 * HOUR, start, 100);
		}
	}

	/** Starts a pass over the feeds of a datasource configuration, one datasource per feed as networks give them. */
	private long pass(long startedAt, String configName, String... urls) {
		List<DataSourceProperties> datasources = Arrays.stream(urls).map(url -> {
			DataSourceProperties datasource = new DataSourceProperties();
			datasource.setDatasourceConfigName(configName);
			datasource.setCsvDatasource(new CsvDataSourceProperties());
			datasource.getCsvDatasource().setDatasourceUrls(Set.of(url));
			return datasource;
		}).toList();
		clockMillis = startedAt;
		assertThat(journal.startPass(datasources, datasources)).isEqualTo(startedAt);
		clockMillis = NOW;
		return startedAt;
	}

	/** A read ending OK, queued by the pass started at {@code pass}, {@code null} by hand. */
	private void read(String feedKey, long startedAt, Long pass, long offersIndexed) {
		journal.readStarted(feedKey, FeedKeys.datasourceConfigName(feedKey), startedAt, pass, null);
		journal.readEnded(feedKey, startedAt, FeedReadOutcome.OK, offersIndexed, offersIndexed, null);
	}

	private int offersLeft(OfferExpiryByFeedRead expiry, Product product) {
		journal.settleReads();
		new PriceAggregationService(LoggerFactory.getLogger(getClass()), null, expiry).refreshPrices(product, NOW);
		return product.getPrice().getOffers().size();
	}

	private static AggregatedPrice mano(double price, long seenAt, String feedKey) {
		return offer("manomano.fr", ProductCondition.NEW, price, seenAt, feedKey);
	}

	private OfferExpiryByFeedRead expiry(Mode mode) {
		journal.settleReads();
		return new OfferExpiryByFeedRead(mode, 0.7, journal);
	}

	/** The reads whose fragments are aggregated are settled first, as the scheduled sweep does. */
	private PriceAggregationService aggregation(Mode mode) {
		journal.settleReads();
		return new PriceAggregationService(LoggerFactory.getLogger(getClass()), null, expiry(mode));
	}

	private static Product product(AggregatedPrice... offers) {
		Product product = new Product(123L);
		product.getPrice().setOffers(new HashSet<>(List.of(offers)));
		return product;
	}

	private static AggregatedPrice offer(String datasource, ProductCondition condition, double price, long seenAt,
			String feedKey) {
		AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
		offer.setDatasourceName(datasource);
		offer.setProductState(condition);
		offer.setTimeStamp(seenAt);
		offer.setFeedKey(feedKey);
		offer.setUrl("https://" + datasource + "/" + price);
		return offer;
	}

	/** Fragments queued and aggregated, set by the tests. */
	private static final class MutableProgress implements FragmentProgress {

		private long queued;

		private long aggregated;

		private String lostFeed;

		private long lostAt;

		@Override
		public long queuedFragments() {
			return queued;
		}

		@Override
		public long aggregatedThrough() {
			return aggregated;
		}

		@Override
		public boolean lostSince(String feedKey, long since) {
			return feedKey.equals(lostFeed) && since <= lostAt;
		}
	}
}
