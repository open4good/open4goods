package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashSet;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.slf4j.LoggerFactory;

/**
 * GOU-4803: the price aggregation expires an offer once its feed ended a valid and settled read without it, keeps one
 * offer per feed apart from the displayed one when enabled, and changes nothing when off. The rule reads a real feed
 * read journal (GOU-4801), so the median of the previous {@code OK} reads is computed as in production.
 */
class PriceAggregationFeedReadExpiryTest {

	private static final long HOUR = 3_600_000L;

	private static final long NOW = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();

	/** Feed of darty.com read directly. */
	private static final String FEED_A = FeedKeys.of("darty.yml", "https://feeds.example.org/darty.csv?key=secret");

	/** Another feed giving the same datasource name, through a network. */
	private static final String FEED_B = FeedKeys.of("darty-awin.yml", "https://productdata.awin.com/fid/1/feed.csv");

	@TempDir
	Path folder;

	private FeedReadJournalService journal;

	/** Fragments queued and aggregated, as the realtime aggregation counts them. */
	private final MutableProgress progress = new MutableProgress();

	@BeforeEach
	void setUp() {
		journal = new FeedReadJournalService(folder.resolve("journal.json"), Clock.fixed(Instant.ofEpochMilli(NOW),
				ZoneOffset.UTC));
		journal.setFragmentProgress(progress);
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

	@ParameterizedTest
	@EnumSource(value = FeedReadOutcome.class, names = { "FAILED", "INTERRUPTED" })
	void aFailedOrInterruptedReadExpiresNothing(FeedReadOutcome outcome) {
		validHistory(FEED_A);
		journal.readStarted(FEED_A, "darty.yml", NOW - 2 * HOUR);
		journal.readEnded(FEED_A, NOW - 2 * HOUR, outcome, 3, 2);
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
	 * Three valid OK reads, two days to four days ago, 100 offers each: the median of a next read.
	 */
	private void validHistory(String feedKey) {
		okRead(feedKey, NOW - 96 * HOUR, 100);
		okRead(feedKey, NOW - 72 * HOUR, 100);
		okRead(feedKey, NOW - 48 * HOUR, 100);
	}

	private void okRead(String feedKey, long startedAt, long offersIndexed) {
		journal.readStarted(feedKey, "conf.yml", startedAt);
		journal.readEnded(feedKey, startedAt, FeedReadOutcome.OK, offersIndexed, offersIndexed);
	}

	private OfferExpiryByFeedRead expiry(Mode mode) {
		return new OfferExpiryByFeedRead(mode, 0.7, journal);
	}

	private PriceAggregationService aggregation(Mode mode) {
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

		@Override
		public long queuedFragments() {
			return queued;
		}

		@Override
		public long aggregatedThrough() {
			return aggregated;
		}
	}
}
