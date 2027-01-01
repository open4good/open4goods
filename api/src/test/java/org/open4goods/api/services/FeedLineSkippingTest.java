package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.RETURNS_DEEP_STUBS;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.dto.LineRegistryPassReport;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.FeedReadJournalService.PassResume;
import org.open4goods.api.services.OfferExpiryByFeedRead.PassVerdict;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.api.services.store.DataFragmentStoreService;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedLineFingerprint;
import org.open4goods.services.feedservice.service.FeedLineRegistry.FeedLineRead;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductIndexWriter.ScriptedUpdate;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.slf4j.helpers.NOPLogger;
import org.springframework.beans.BeanUtils;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.core.bulk.BulkResponseItem;
import co.elastic.clients.elasticsearch.core.bulk.OperationType;

/**
 * Mode {@code on} of the feed line registry (GOU-5707) with the real aggregation of the prices: a line is skipped only
 * while its product shows its offer. Two groups of one merchant; the products are kept in memory, every write succeeds.
 *
 * <p>Then the removal of the absent offers (GOU-5708), with the real expiry by feed read: an offer whose line is
 * skipped stays past 2 days, and goes when the registry no longer holds its GTIN.
 */
class FeedLineSkippingTest {

	private static final String GROUP_1 = "shop-1.yml";

	private static final String GROUP_2 = "shop-2.yml";

	private static final String MERCHANT = "shop.example";

	/** Not due for its weekly reread during the three days of a scenario, see {@link #setUp()}. */
	private static final String GTIN = "3760313249233";

	/** Another product, so that no file is empty. */
	private static final Row OTHER = new Row("3701741507403", "other", 50, true);

	private static final Row THIRD = new Row("3560070824458", "third", 60, true);

	private static final Row FOURTH = new Row("3017620422003", "fourth", 70, true);

	private static final Row FIFTH = new Row("5449000000996", "fifth", 80, true);

	/** A group of two files. */
	private static final String FILES = "shop-files.yml";

	private static final String FILE_A = "https://shop.example/files-a.csv";

	private static final String FILE_B = "https://shop.example/files-b.csv";

	private static final long DAY = Duration.ofDays(1).toMillis();

	private static final long START = Instant.parse("2026-12-20T14:00:00Z").toEpochMilli();

	@TempDir
	Path dir;

	private final AtomicLong now = new AtomicLong(START);

	private final BarcodeValidationService barcodes = new BarcodeValidationService();

	/** The index. */
	private final Map<Long, Product> products = new HashMap<>();

	private final List<DataSourceProperties> groups = List.of(group(GROUP_1), group(GROUP_2));

	private FeedReadJournalService journal;

	private FeedLineRegistryService registry;

	private DataFragmentStoreService store;

	private Clock clock;

	private PriceAggregationService prices;

	/** Expiry of offers by feed read: off for the tests of lot 3a, on for the removal of the absent offers. */
	private OfferExpiryByFeedRead expiry;

	/** What the ingestion does to the index while the offers of the absent GTINs are rewritten, once. */
	private Runnable duringTheRemoval;

	/** Name of the batch in progress, as {@code BatchService.runningBatch()} gives it. */
	private final AtomicReference<String> batch = new AtomicReference<>();

	/** A row of a feed. */
	private record Row(String gtin, String url, double price, boolean inStock, ProductCondition condition) {

		Row(String gtin, String url, double price, boolean inStock) {
			this(gtin, url, price, inStock, ProductCondition.NEW);
		}
	}

	@BeforeEach
	void setUp() throws Exception {
		long day = FeedLineStamp.dayOf(START);
		assertThat(FeedLineSkipIndex.dueForReread(Long.parseLong(GTIN), day, day + 3)).isFalse();
		clock = mock(Clock.class);
		when(clock.millis()).thenAnswer(call -> now.get());
		journal = new FeedReadJournalService(dir.resolve("journal.json"), clock);
		start(null, true);
	}

	/**
	 * Starts the api over the files of the former one.
	 *
	 * @param byFeedRead expiry of offers by feed read; {@code null} for none, every pass then taken as proven, as lot 3a
	 *                   tested the skipping
	 * @param skipping   whether {@code feed.indexation.line-registry} is on
	 */
	private void start(OfferExpiryByFeedRead byFeedRead, boolean skipping) throws Exception {
		expiry = byFeedRead == null ? OfferExpiryByFeedRead.OFF : byFeedRead;
		prices = new PriceAggregationService(NOPLogger.NOP_LOGGER, null, expiry) {
			@Override
			public void onProduct(Product data, VerticalConfig vConf) {
				refreshPrices(data, vConf, now.get());
			}
		};
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		when(aggregation.updateOne(any(), any())).thenAnswer(call -> {
			DataFragment fragment = call.getArgument(0);
			Product product = call.getArgument(1);
			product.setId(barcodes.toProductId(fragment.gtin()));
			prices.onDataFragment(fragment, product, null);
			return product;
		});
		doAnswer(call -> {
			prices.onDataFragment(call.getArgument(0), call.getArgument(1), null);
			return null;
		}).when(aggregation).updatePrices(any(), any());

		IndexationConfig config = new IndexationConfig();
		config.setDataFragmentworkers(0);
		store = new DataFragmentStoreService(mock(StandardiserService.class), aggregation, repository(), barcodes, config,
				mock(DatasourceOfferActivityService.class));
		Path folder = dir.resolve("registry");
		DatasourceOfferActivityService activity = mock(DatasourceOfferActivityService.class);
		if (!skipping) {
			registry = new FeedLineRegistryService(folder, journal, barcodes, () -> new long[0], clock);
		} else if (byFeedRead == null) {
			registry = new FeedLineRegistryService(folder, journal, barcodes, () -> new long[0], clock,
					new FeedLineRegistryService.Skipping(() -> () -> true, activity, (group, pass) -> PassVerdict.COMPLETE,
							null));
		} else {
			// As ApiConfig wires it
			registry = new FeedLineRegistryService(folder, journal, barcodes, () -> new long[0], clock,
					new FeedLineRegistryService.Skipping(() -> () -> true, activity, byFeedRead::verdict,
							new FeedLineAbsentOffers(folder, index(), mock(ElasticsearchClient.class, RETURNS_DEEP_STUBS),
									"products", byFeedRead, batch::get)));
			byFeedRead.follow(registry);
		}
	}

	/** Mode on as lot 3b runs it: offers expire by feed read, which proves the passes; every read is settled at once. */
	private void followOffers() throws Exception {
		journal.setFragmentProgress(new FragmentProgress() {
			@Override
			public long queuedFragments() {
				return 0;
			}

			@Override
			public long aggregatedThrough() {
				return 0;
			}

			@Override
			public boolean lostSince(String feedKey, long since) {
				return false;
			}
		});
		start(new OfferExpiryByFeedRead(Mode.ON, 0.5, journal), true);
	}

	/** The offer of one group hides that of the other, then its line goes: the other line must bring its offer back. */
	@Test
	void theOfferOfTheOtherGroupComesBackWhenTheShownOneGoes() {
		long pass = pass();
		assertThat(read(GROUP_1, pass, row("a", 8))).containsExactly(GTIN);
		assertThat(read(GROUP_2, pass, row("b", 10))).containsExactly(GTIN);
		assertThat(shown()).containsExactly("a 8.0");

		theOfferOfGroup1GoesAndThatOfGroup2ComesBack();
	}

	/** Same end, but the second group is read first: its offer is shown when it is written, then hidden by the other. */
	@Test
	void anOfferShownThenHiddenByTheOtherGroupComesBackToo() {
		long pass = pass();
		read(GROUP_1, pass, row("a", 8));
		read(GROUP_2, pass, row("b", 10));

		now.addAndGet(Duration.ofDays(1).toMillis());
		pass = pass();
		assertThat(read(GROUP_2, pass, row("b", 10))).containsExactly(GTIN);
		assertThat(shown()).containsExactly("b 10.0");
		assertThat(read(GROUP_1, pass, row("a", 8))).containsExactly(GTIN);
		assertThat(shown()).containsExactly("a 8.0");

		theOfferOfGroup1GoesAndThatOfGroup2ComesBack();
	}

	/** The state of the first group is lost: the second one no longer sees the GTIN they share. */
	@Test
	void anOfferSharedWithAGroupResetAloneComesBack() {
		long pass = pass();
		read(GROUP_1, pass, row("a", 8));
		read(GROUP_2, pass, row("b", 10));
		now.addAndGet(Duration.ofDays(1).toMillis());
		pass = pass();
		read(GROUP_2, pass, row("b", 10));
		read(GROUP_1, pass, row("a", 8));

		registry.reset(GROUP_1);
		theOfferOfGroup1GoesAndThatOfGroup2ComesBack();
	}

	private void theOfferOfGroup1GoesAndThatOfGroup2ComesBack() {
		now.addAndGet(Duration.ofDays(1).toMillis());
		long pass = pass();
		read(GROUP_1, pass, OTHER);
		assertThat(read(GROUP_2, pass, row("b", 10))).as("sent once more").containsExactly(GTIN);
		assertThat(shown()).containsExactly("b 10.0");

		now.addAndGet(Duration.ofHours(1).toMillis());
		pass = pass();
		read(GROUP_1, pass, OTHER);
		assertThat(read(GROUP_2, pass, row("b", 10))).as("then skipped").isEmpty();
		assertThat(shown()).containsExactly("b 10.0");
	}

	/** Two reads less than 12 h apart: the product keeps the lowest price, the next pass must bring the new one. */
	@Test
	void aPriceRaisedBetweenTwoCloseReadsIsSentAgainByTheNextPass() {
		assertThat(read(GROUP_1, pass(), row("a", 20))).containsExactly(GTIN);

		now.addAndGet(Duration.ofHours(11).toMillis());
		assertThat(read(GROUP_1, pass(), row("a", 21))).containsExactly(GTIN);
		assertThat(shown()).as("lowest price of the last 12 h").containsExactly("a 20.0");

		now.addAndGet(Duration.ofHours(22).toMillis());
		assertThat(read(GROUP_1, pass(), row("a", 21))).containsExactly(GTIN);
		assertThat(shown()).containsExactly("a 21.0");

		now.addAndGet(Duration.ofHours(1).toMillis());
		assertThat(read(GROUP_1, pass(), row("a", 21))).isEmpty();
	}

	/** A price that falls is shown at once: its line is skipped from the next pass. */
	@Test
	void aPriceLoweredBetweenTwoCloseReadsIsConfirmed() {
		read(GROUP_1, pass(), row("a", 20));
		now.addAndGet(Duration.ofHours(1).toMillis());
		read(GROUP_1, pass(), row("a", 19));
		now.addAndGet(Duration.ofHours(1).toMillis());
		assertThat(read(GROUP_1, pass(), row("a", 19))).isEmpty();
		assertThat(shown()).containsExactly("a 19.0");
	}

	/** Out of stock on the same row, its offer is gone: nothing more to say. On another URL, the former offer stays. */
	@Test
	void aLineOutOfStockIsSkippedOnlyOnceItsMerchantShowsNoOffer() {
		read(GROUP_1, pass(), row("a", 20));
		now.addAndGet(Duration.ofHours(1).toMillis());
		read(GROUP_1, pass(), new Row(GTIN, "a", 20, false));
		assertThat(shown()).isEmpty();
		now.addAndGet(Duration.ofHours(1).toMillis());
		assertThat(read(GROUP_1, pass(), new Row(GTIN, "a", 20, false))).isEmpty();

		read(GROUP_1, pass(), row("a", 20));
		for (int i = 0; i < 2; i++) {
			now.addAndGet(Duration.ofHours(1).toMillis());
			assertThat(read(GROUP_1, pass(), new Row(GTIN, "moved", 20, false))).containsExactly(GTIN);
			assertThat(shown()).containsExactly("a 20.0");
		}
	}

	/**
	 * Two offers of the merchant for each product, in one page. They are aggregated in no defined order: with 60 products,
	 * a decision taken before the last fragment would confirm some of the dearer ones.
	 */
	@Test
	void ofTwoFragmentsInAPageOnlyTheOneShownIsConfirmed() {
		List<DataFragment> page = new ArrayList<>();
		AtomicInteger cheap = new AtomicInteger();
		AtomicInteger dear = new AtomicInteger();
		for (int i = 0; i < 60; i++) {
			String gtin = ean(i);
			page.add(told(fragment(GROUP_1, new Row(gtin, "dear", 10, true)), dear));
			page.add(told(fragment(GROUP_2, new Row(gtin, "cheap", 8, true)), cheap));
		}
		assertThat(store.aggregateAndstore(page)).isEmpty();
		assertThat(products).hasSize(60);
		assertThat(cheap).hasValue(60);
		assertThat(dear).hasValue(0);
	}

	/** In doubt, not confirmed: a line that gives neither offer nor condition, while its merchant shows an offer. */
	@Test
	void aLineWithoutOfferNorConditionIsNotConfirmedWhileItsMerchantShowsAnOffer() {
		AtomicInteger told = new AtomicInteger();
		DataFragment nothing = told(fragment(GROUP_1, new Row(GTIN, "moved", 20, false)), told);
		nothing.setProductState(null);
		store.aggregateAndstore(List.of(fragment(GROUP_1, row("a", 20)), nothing));
		assertThat(told).hasValue(0);

		products.clear();
		store.aggregateAndstore(List.of(nothing));
		assertThat(told).hasValue(1);
	}

	/** The same price read again is another read: the shipping cost or the stock can differ. */
	@Test
	void anOfferOfTheSamePriceButOfAnotherReadIsNotTheOneOfTheLine() {
		DataFragment fragment = fragment(GROUP_1, row("a", 20));
		store.aggregateAndstore(List.of(fragment));
		Product product = products.get(Long.valueOf(GTIN));
		assertThat(PriceAggregationService.showsFragment(fragment, product)).isTrue();
		now.addAndGet(1000);
		assertThat(PriceAggregationService.showsFragment(fragment(GROUP_1, row("a", 20)), product)).isFalse();
	}

	// ---- Removal of the absent offers (GOU-5708). The offer of GTIN is written on the first day, then its line is
	// skipped: from the third day it is older than 2 days, and stays by its expiresAt as long as the registry holds it

	/** The first day sends the catalogue, the second one skips it: a pass proven complete. */
	private void twoDays(Row... catalogue) throws Exception {
		followOffers();
		assertThat(read(GROUP_1, pass(), catalogue)).contains(GTIN);
		assertThat(lastReport(GROUP_1).kind()).as("no read before it to judge its volume").isEqualTo("PASS_INCOMPLETE");
		now.addAndGet(DAY);
		assertThat(read(GROUP_1, pass(), catalogue)).doesNotContain(GTIN);
		assertThat(lastReport(GROUP_1).kind()).isEqualTo("PASS_COMPLETE");
		assertThat(shown()).containsExactly("a 20.0");
	}

	@Test
	void anOfferAbsentFromACompletePassGoesAtOnce() throws Exception {
		twoDays(row("a", 20), OTHER);

		now.addAndGet(DAY);
		read(GROUP_1, pass(), OTHER, THIRD);
		assertThat(lastReport(GROUP_1).kind()).isEqualTo("PASS_COMPLETE");
		assertThat(lastReport(GROUP_1).unfollowed()).isEqualTo(1);
		assertThat(shown()).as("removed from the index by the registry").isEmpty();
		assertThat(kept(OTHER.gtin())).containsExactly("other 50.0");
		assertThat(handedOver()).isEmpty();
	}

	/**
	 * GOU-5871: the line goes from a complete pass merged while a batch runs. Its offer is left in the index, where the
	 * batch computes prices again, and goes at the first check after the batch.
	 */
	@Test
	void anOfferAbsentFromACompletePassWaitsForTheEndOfTheBatch() throws Exception {
		twoDays(row("a", 20), OTHER);

		batch.set("scheduled full batch");
		now.addAndGet(DAY);
		read(GROUP_1, pass(), OTHER, THIRD);
		assertThat(lastReport(GROUP_1).kind()).isEqualTo("PASS_COMPLETE");
		assertThat(lastReport(GROUP_1).unfollowed()).isEqualTo(1);
		assertThat(handedOver()).containsExactly(Long.valueOf(GTIN));
		assertThat(shown()).as("left in the index during the batch").containsExactly("a 20.0");
		assertThat(products.get(Long.valueOf(GTIN)).getPrice().getOffers()).allMatch(offer -> offer.getExpiresAt() != null);

		now.addAndGet(Duration.ofHours(2).toMillis());
		tick();
		assertThat(handedOver()).containsExactly(Long.valueOf(GTIN));
		assertThat(shown()).containsExactly("a 20.0");

		batch.set(null);
		now.addAndGet(Duration.ofMinutes(1).toMillis());
		tick();
		assertThat(shown()).isEmpty();
		assertThat(handedOver()).isEmpty();
	}

	/** Criterion: feed down for more than 48 h. */
	@Test
	void theOffersOfAFeedDownGo48HoursAfterTheyWereLastSeen() throws Exception {
		twoDays(row("a", 20), OTHER);

		now.addAndGet(DAY);
		read(GROUP_1, url(GROUP_1), pass(), FeedReadOutcome.FAILED, 0);
		assertThat(lastReport(GROUP_1).kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(shown()).containsExactly("a 20.0");
		assertThat(kept(GTIN)).as("older than 2 days, last seen 24 h ago").containsExactly("a 20.0");

		now.addAndGet(DAY + Duration.ofHours(1).toMillis());
		read(GROUP_1, url(GROUP_1), pass(), FeedReadOutcome.FAILED, 0);
		assertThat(lastReport(GROUP_1).unfollowed()).isEqualTo(2);
		assertThat(shown()).as("last seen 49 h ago").isEmpty();
		assertThat(kept(OTHER.gtin())).isEmpty();
	}

	/** Criterion: a feed cut by its network. The offers it still gives stay, the others for 48 h after they were seen. */
	@Test
	void aFeedCutByItsNetworkKeepsTheOffersItGives() throws Exception {
		twoDays(row("a", 20), OTHER);

		// The line of OTHER is after the cut
		now.addAndGet(DAY);
		assertThat(read(GROUP_1, url(GROUP_1), pass(), FeedReadOutcome.OK, 10_000, row("a", 20))).isEmpty();
		assertThat(journal.passes(GROUP_1).getFirst().incompleteBy()).isEqualTo(PassIncompleteCause.NOT_EXHAUSTIVE);
		assertThat(lastReport(GROUP_1).kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport(GROUP_1).unfollowed()).isZero();
		assertThat(kept(GTIN)).containsExactly("a 20.0");
		assertThat(kept(OTHER.gtin())).as("not given, last seen 24 h ago").containsExactly("other 50.0");

		now.addAndGet(DAY + Duration.ofHours(1).toMillis());
		assertThat(read(GROUP_1, url(GROUP_1), pass(), FeedReadOutcome.OK, 10_000, row("a", 20))).isEmpty();
		assertThat(lastReport(GROUP_1).unfollowed()).isEqualTo(1);
		assertThat(shown()).as("seen by each cut read, written 3 days ago").containsExactly("a 20.0");
		assertThat(kept(GTIN)).containsExactly("a 20.0");
		assertThat(kept(OTHER.gtin())).as("not given, last seen 49 h ago").isEmpty();
	}

	/** Criterion: a volume that falls. Its pass proves no absence. */
	@Test
	void aPassWhoseVolumeFallsRemovesNothingAtOnce() throws Exception {
		twoDays(row("a", 20), OTHER, THIRD, FOURTH);

		now.addAndGet(DAY);
		read(GROUP_1, pass(), OTHER);
		assertThat(journal.passes(GROUP_1).getFirst().incompleteBy()).isEqualTo(PassIncompleteCause.VOLUME_DROP);
		assertThat(lastReport(GROUP_1).kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport(GROUP_1).unfollowed()).isZero();
		assertThat(handedOver()).isEmpty();
		assertThat(shown()).containsExactly("a 20.0");
		assertThat(kept(GTIN)).containsExactly("a 20.0");
		assertThat(kept(THIRD.gtin())).containsExactly("third 60.0");
	}

	/** Criterion: a product moved from one file of its merchant to another. Seen by the pass, its offer stays. */
	@Test
	void aProductMovedToAnotherFileOfItsGroupKeepsItsOffer() throws Exception {
		followOffers();
		DataSourceProperties files = group(FILES);
		files.getCsvDatasource().setDatasourceUrls(new LinkedHashSet<>(List.of(FILE_A, FILE_B)));
		for (int day = 0; day < 2; day++) {
			now.addAndGet(DAY);
			long pass = journal.startPass(List.of(files), List.of(files));
			read(FILES, FILE_A, pass, FeedReadOutcome.OK, 2, row("a", 20), OTHER);
			read(FILES, FILE_B, pass, FeedReadOutcome.OK, 2, THIRD, FOURTH);
		}
		assertThat(lastReport(FILES).kind()).isEqualTo("PASS_COMPLETE");

		for (int day = 0; day < 2; day++) {
			now.addAndGet(DAY);
			long pass = journal.startPass(List.of(files), List.of(files));
			read(FILES, FILE_A, pass, FeedReadOutcome.OK, 2, OTHER, FIFTH);
			assertThat(read(FILES, FILE_B, pass, FeedReadOutcome.OK, 3, THIRD, FOURTH, row("a", 20))).doesNotContain(GTIN);
			assertThat(lastReport(FILES).kind()).isEqualTo("PASS_COMPLETE");
			assertThat(lastReport(FILES).unfollowed()).isZero();
			// Its offer still carries the key of the file that no longer gives it: its date would make it expire
			AggregatedPrice offer = products.get(Long.valueOf(GTIN)).getPrice().getOffers().iterator().next();
			assertThat(offer.getFeedKey()).isEqualTo(FeedKeys.of(FILES, FILE_A));
			assertThat(offer.getTimeStamp()).isLessThan(expiry.expiredBefore(FILES).orElseThrow());
			assertThat(expiry.isExpired(offer, Long.valueOf(GTIN))).isFalse();
			assertThat(kept(GTIN)).containsExactly("a 20.0");
		}
	}

	/**
	 * The api is stopped right after the merge of a pass of two files, then resumes the pass at its last file
	 * (GOU-5539). The journal still proves the pass, but the run opened again read this file alone: the offers of the
	 * first file, skipped, stay.
	 */
	@Test
	void aPassResumedAfterItsMergeKeepsTheOffersOfTheFilesItDoesNotReadAgain() throws Exception {
		followOffers();
		DataSourceProperties files = group(FILES);
		files.getCsvDatasource().setDatasourceUrls(new LinkedHashSet<>(List.of(FILE_A, FILE_B)));
		long pass = 0;
		for (int day = 0; day < 3; day++) {
			now.addAndGet(DAY);
			pass = journal.startPass(List.of(files), List.of(files));
			read(FILES, FILE_A, pass, FeedReadOutcome.OK, 2, row("a", 20), OTHER);
			read(FILES, FILE_B, pass, FeedReadOutcome.OK, 2, THIRD, FOURTH);
		}
		assertThat(lastReport(FILES).kind()).isEqualTo("PASS_COMPLETE");
		assertThat(kept(GTIN)).as("skipped for 2 days").containsExactly("a 20.0");

		now.addAndGet(Duration.ofMinutes(3).toMillis());
		followOffers();
		assertThat(read(FILES, FILE_B, pass, FeedReadOutcome.OK, 2, THIRD, FOURTH)).doesNotContain(GTIN);
		assertThat(expiry.verdict(FILES, pass)).as("the journal still proves the pass").isEqualTo(PassVerdict.COMPLETE);
		assertThat(lastReport(FILES).kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport(FILES).unfollowed()).isZero();
		assertThat(handedOver()).isEmpty();
		AggregatedPrice offer = products.get(Long.valueOf(GTIN)).getPrice().getOffers().iterator().next();
		assertThat(expiry.isExpired(offer, Long.valueOf(GTIN))).isFalse();
		assertThat(kept(GTIN)).containsExactly("a 20.0");
		assertThat(kept(OTHER.gtin())).containsExactly("other 50.0");
	}

	/**
	 * The api stops while the second file of a pass is downloaded (GOU-5870): its read, started, ends INTERRUPTED without
	 * a line. Nothing is merged at the stop. The pass resumed reads this file alone (GOU-5539) and the journal proves the
	 * pass again, but the run opened again goes on from the observations left by the stop and did not read the first
	 * file itself. Either is enough: merged as incomplete, it removes nothing at once, neither the offers of the file
	 * cut nor those of the first one.
	 */
	@Test
	void aPassCutByAStopDuringADownloadThenResumedRemovesNothingAtOnce() throws Exception {
		followOffers();
		DataSourceProperties files = group(FILES);
		files.getCsvDatasource().setDatasourceUrls(new LinkedHashSet<>(List.of(FILE_A, FILE_B)));
		long pass = 0;
		for (int day = 0; day < 2; day++) {
			now.addAndGet(DAY);
			pass = journal.startPass(List.of(files), List.of(files));
			read(FILES, FILE_A, pass, FeedReadOutcome.OK, 2, row("a", 20), OTHER);
			read(FILES, FILE_B, pass, FeedReadOutcome.OK, 2, THIRD, FOURTH);
		}
		long merged = pass;

		now.addAndGet(DAY);
		long cut = journal.startFullPass(List.of(files));
		assertThat(read(FILES, FILE_A, cut, FeedReadOutcome.OK, 2, row("a", 20), OTHER)).doesNotContain(GTIN);
		assertThat(read(FILES, FILE_B, cut, FeedReadOutcome.INTERRUPTED, 0)).isEmpty();
		journal.stoppedWithoutLoss(true);
		assertThat(lastReport(FILES).runId()).as("nothing merged at the stop").isEqualTo(merged);
		assertThat(handedOver()).isEmpty();

		// The api starts again and resumes the pass at the file it did not read
		now.addAndGet(Duration.ofMinutes(3).toMillis());
		journal = new FeedReadJournalService(dir.resolve("journal.json"), clock);
		followOffers();
		PassResume resume = journal.resumeFullPass(List.of(files), Duration.ofHours(16), 3, true);
		assertThat(resume.refusal()).isNull();
		assertThat(resume.startedAt()).isEqualTo(cut);
		assertThat(resume.feedKeys()).containsExactly(FeedKeys.of(FILES, FILE_B));
		tick();
		assertThat(lastReport(FILES).runId()).as("nothing merged before the file is read").isEqualTo(merged);

		read(FILES, FILE_B, cut, FeedReadOutcome.OK, 2, THIRD, FOURTH);
		assertThat(expiry.verdict(FILES, cut)).as("the journal proves the pass again").isEqualTo(PassVerdict.COMPLETE);
		assertThat(lastReport(FILES).runId()).isEqualTo(cut);
		assertThat(lastReport(FILES).kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport(FILES).unfollowed()).isZero();
		assertThat(handedOver()).isEmpty();
		assertThat(kept(GTIN)).containsExactly("a 20.0");
		assertThat(kept(OTHER.gtin())).containsExactly("other 50.0");
		assertThat(kept(THIRD.gtin())).containsExactly("third 60.0");
		assertThat(kept(FOURTH.gtin())).containsExactly("fourth 70.0");
	}

	/** Criterion: registry lost. The first complete pass that follows tells which older offers are gone. */
	@Test
	void afterALostRegistryTheNextCompletePassRemovesTheOlderOffersItDidNotSee() throws Exception {
		twoDays(row("a", 20), OTHER);
		long written = products.get(Long.valueOf(OTHER.gtin())).getPrice().getOffers().iterator().next().getTimeStamp();

		now.addAndGet(Duration.ofHours(1).toMillis());
		assertThat(registry.reset(GROUP_1)).isTrue();
		assertThat(kept(GTIN)).containsExactly("a 20.0");

		// Every line is sent again, GTIN is no longer in the feed
		now.addAndGet(DAY);
		assertThat(read(GROUP_1, pass(), OTHER, THIRD)).containsExactly(OTHER.gtin(), THIRD.gtin());
		assertThat(lastReport(GROUP_1).kind()).isEqualTo("PASS_COMPLETE");
		assertThat(lastReport(GROUP_1).startedFrom()).isEqualTo("missing");
		AggregatedPrice offer = products.get(Long.valueOf(GTIN)).getPrice().getOffers().iterator().next();
		assertThat(expiry.isExpired(offer, Long.valueOf(GTIN))).isTrue();
		assertThat(kept(GTIN)).isEmpty();
		assertThat(kept(OTHER.gtin())).containsExactly("other 50.0");
		assertThat(products.get(Long.valueOf(OTHER.gtin())).getPrice().getOffers().iterator().next().getTimeStamp())
				.isGreaterThan(written);
	}

	/**
	 * Criterion: back to off, with an offer skipped for more than 2 days. The 2 days apply to every offer again. Offers
	 * do not expire by feed read after the restart: the 2 days alone make the offer go.
	 */
	@Test
	void backToOffAnOfferSkippedForMoreThanTwoDaysGoes() throws Exception {
		twoDays(row("a", 20), OTHER);
		now.addAndGet(DAY);
		assertThat(read(GROUP_1, pass(), row("a", 20), OTHER)).doesNotContain(GTIN);
		assertThat(kept(GTIN)).as("skipped for 2 days").containsExactly("a 20.0");
		assertThat(Files.list(dir.resolve("registry")).map(file -> file.getFileName().toString()))
				.anyMatch(name -> name.endsWith(".reg"));

		// The api restarts with feed.indexation.line-registry: off
		now.addAndGet(Duration.ofHours(1).toMillis());
		start(null, false);
		assertThat(Files.list(dir.resolve("registry")).map(file -> file.getFileName().toString()))
				.noneMatch(name -> name.endsWith(".reg") || name.contains(FeedLineAbsentOffers.SUFFIX));
		assertThat(expiry.honoursExpiresAt()).isFalse();
		assertThat(expiry).as("offers do not expire by feed read").isSameAs(OfferExpiryByFeedRead.OFF);
		assertThat(kept(GTIN)).as("2 days for every offer").isEmpty();

		// The next pass sends every line, its offers carry no end of validity
		now.addAndGet(DAY);
		assertThat(read(GROUP_1, pass(), row("a", 20), OTHER)).containsExactly(GTIN, OTHER.gtin());
		assertThat(shown()).containsExactly("a 20.0");
		assertThat(products.get(Long.valueOf(GTIN)).getPrice().getOffers()).allMatch(offer -> offer.getExpiresAt() == null);
	}

	/**
	 * Back to off where offers expire by feed read: the date of an offer decides again, and an offer skipped once is
	 * older than the last complete pass. It goes at the next aggregation of its product, although still on sale, until
	 * a pass writes it again: a pass has to follow the restart at once. Where offers do not expire by feed read, the
	 * same offer stays.
	 */
	@Test
	void backToOffWhereOffersExpireByFeedReadAnOfferSkippedOnceGoesUntilTheNextPass() throws Exception {
		twoDays(row("a", 20), OTHER);

		now.addAndGet(Duration.ofHours(1).toMillis());
		start(null, false);
		assertThat(kept(GTIN)).as("written 25 h ago, no expiry by feed read").containsExactly("a 20.0");
		start(new OfferExpiryByFeedRead(Mode.ON, 0.5, journal), false);
		assertThat(expiry.honoursExpiresAt()).isFalse();
		assertThat(kept(GTIN)).as("written before the last complete pass, which skipped it").isEmpty();

		assertThat(read(GROUP_1, pass(), row("a", 20), OTHER)).contains(GTIN);
		assertThat(kept(GTIN)).containsExactly("a 20.0");
	}

	/**
	 * A line that changes and leaves its former offer on the product: that offer no longer waits for its 8 days, but
	 * for 2 days from this read.
	 */
	@Test
	void aLineThatMovesToAnotherOfferLeavesTheFormerOneTwoDaysFromItsRead() throws Exception {
		twoDays(row("a", 20), OTHER);

		now.addAndGet(DAY);
		assertThat(read(GROUP_1, pass(), new Row(GTIN, "moved", 20, false), OTHER)).contains(GTIN);
		assertThat(shown()).as("out of stock on another URL").containsExactly("a 20.0");
		assertThat(products.get(Long.valueOf(GTIN)).getPrice().getOffers()).singleElement()
				.satisfies(offer -> assertThat(offer.getExpiresAt()).isBetween(now.get() + 2 * DAY - 60_000, now.get() + 2 * DAY));

		now.addAndGet(2 * DAY);
		assertThat(kept(GTIN)).isEmpty();
	}

	/**
	 * A second line appears for a product whose first line, unchanged, is skipped. The offer of the first line is still
	 * on sale: it stays, as if its line had been read, and the next pass, which skips no line of a product with several,
	 * writes it again.
	 */
	@Test
	void aSecondLineOfASkippedProductLeavesTheOfferOfTheFirstOne() throws Exception {
		twoDays(row("a", 20), OTHER);
		Row used = new Row(GTIN, "used", 15, true, ProductCondition.OCCASION);

		now.addAndGet(DAY);
		assertThat(read(GROUP_1, pass(), row("a", 20), used, OTHER)).as("the first line is skipped").containsOnlyOnce(GTIN);
		assertThat(shown()).containsExactlyInAnyOrder("a 20.0", "used 15.0");
		assertThat(kept(GTIN)).containsExactlyInAnyOrder("a 20.0", "used 15.0");

		now.addAndGet(DAY);
		long pass = pass();
		assertThat(read(GROUP_1, pass, row("a", 20), used, OTHER).stream().filter(GTIN::equals)).hasSize(2);
		assertThat(products.get(Long.valueOf(GTIN)).getPrice().getOffers()).hasSize(2)
				.allMatch(offer -> offer.getTimeStamp() > pass);
	}

	/**
	 * Known, and left as it is (ADR 0030, "Left open after lot 3b"): the second line is of the same condition as the
	 * first one. The aggregation keeps one offer per datasource and condition, among those of the latest run
	 * ({@code PriceAggregationService.FEED_RUN_WINDOW}): the offer of the skipped line, cheaper but older, is set aside,
	 * and the product shows the new line alone until the next pass, which writes both lines.
	 */
	@Test
	void aSecondLineOfTheSameConditionHidesTheOfferOfTheSkippedOneUntilTheNextPass() throws Exception {
		twoDays(row("a", 20), OTHER);
		Row dearer = row("b", 30);

		now.addAndGet(DAY);
		assertThat(read(GROUP_1, pass(), row("a", 20), dearer, OTHER)).as("the first line is skipped").containsOnlyOnce(GTIN);
		assertThat(shown()).containsExactly("b 30.0");
		assertThat(kept(GTIN)).containsExactly("b 30.0");

		now.addAndGet(DAY);
		assertThat(read(GROUP_1, pass(), row("a", 20), dearer, OTHER).stream().filter(GTIN::equals)).hasSize(2);
		assertThat(shown()).containsExactly("a 20.0");
		assertThat(kept(GTIN)).containsExactly("a 20.0");
	}

	/** The same known case where the second line comes in another file of the group: the first offer is kept, not shown. */
	@Test
	void aSecondLineOfTheSameConditionInAnotherFileHidesTheOfferOfTheSkippedOneUntilTheNextPass() throws Exception {
		followOffers();
		DataSourceProperties files = group(FILES);
		files.getCsvDatasource().setDatasourceUrls(new LinkedHashSet<>(List.of(FILE_A, FILE_B)));
		for (int day = 0; day < 2; day++) {
			now.addAndGet(DAY);
			long pass = journal.startPass(List.of(files), List.of(files));
			read(FILES, FILE_A, pass, FeedReadOutcome.OK, 2, row("a", 20), OTHER);
			read(FILES, FILE_B, pass, FeedReadOutcome.OK, 2, THIRD, FOURTH);
		}
		Row dearer = row("b", 30);

		now.addAndGet(DAY);
		long pass = journal.startPass(List.of(files), List.of(files));
		assertThat(read(FILES, FILE_A, pass, FeedReadOutcome.OK, 2, row("a", 20), OTHER)).as("the first line is skipped")
				.doesNotContain(GTIN);
		assertThat(read(FILES, FILE_B, pass, FeedReadOutcome.OK, 3, THIRD, FOURTH, dearer)).containsOnlyOnce(GTIN);
		assertThat(shown()).containsExactly("b 30.0");
		assertThat(products.get(Long.valueOf(GTIN)).getPrice().getFeedOffers()).extracting(offer -> offer.getUrl())
				.containsExactly("a");

		now.addAndGet(DAY);
		pass = journal.startPass(List.of(files), List.of(files));
		assertThat(read(FILES, FILE_A, pass, FeedReadOutcome.OK, 2, row("a", 20), OTHER)).containsOnlyOnce(GTIN);
		assertThat(read(FILES, FILE_B, pass, FeedReadOutcome.OK, 3, THIRD, FOURTH, dearer)).containsOnlyOnce(GTIN);
		assertThat(shown()).containsExactly("a 20.0");
	}

	/** The guard of the write: a product the ingestion changed since it was read is left, then read again. */
	@Test
	void anOfferReadAgainWhileTheRegistryRewritesItsProductIsKept() throws Exception {
		twoDays(row("a", 20), OTHER);

		now.addAndGet(DAY);
		duringTheRemoval = () -> {
			now.addAndGet(1000);
			store.aggregateAndstore(List.of(fragment(GROUP_1, row("a", 19))));
		};
		read(GROUP_1, pass(), OTHER, THIRD);
		assertThat(lastReport(GROUP_1).unfollowed()).isEqualTo(1);
		assertThat(shown()).containsExactly("a 19.0");
		assertThat(handedOver()).as("left as it was read: tried again").containsExactly(Long.valueOf(GTIN));

		tick();
		assertThat(handedOver()).isEmpty();
		assertThat(shown()).as("seen after the merge: not an offer of the absent line").containsExactly("a 19.0");
	}

	/** GTINs whose offers still wait to lose their longer validity. */
	private List<Long> handedOver() throws Exception {
		List<Long> gtins = new ArrayList<>();
		try (var files = Files.newDirectoryStream(dir.resolve("registry"), "*" + FeedLineAbsentOffers.SUFFIX)) {
			for (Path file : files) {
				try (FeedLineRegistryFiles.RecordReader reader = new FeedLineRegistryFiles.RecordReader(file,
						FeedLineRegistryFiles.HEADER, 0)) {
					while (reader.next()) {
						gtins.add(reader.gtin);
					}
				}
			}
		}
		return gtins;
	}

	private static DataFragment told(DataFragment fragment, AtomicInteger counter) {
		fragment.setOnWritten(counter::incrementAndGet);
		return fragment;
	}

	private static Row row(String url, double price) {
		return new Row(GTIN, url, price, true);
	}

	private long pass() {
		return journal.startPass(groups, groups);
	}

	/** Reads the only file of a group in a pass, each line aggregated alone, then merges it. @return the GTINs sent */
	private List<String> read(String group, long pass, Row... rows) {
		return read(group, url(group), pass, FeedReadOutcome.OK, rows.length, rows);
	}

	/**
	 * Reads a file of a group in a pass, then lets the schedulers run.
	 *
	 * @param linesRead lines of the file as its network gave it: 10 000 for a file cut at this cap
	 * @return the GTINs sent
	 */
	private List<String> read(String group, String url, long pass, FeedReadOutcome outcome, long linesRead, Row... rows) {
		String key = FeedKeys.of(group, url);
		long startedAt = now.addAndGet(1000);
		journal.readStarted(key, group, startedAt, pass, null);
		FeedLineRead read = registry.readStarted(key, group, MERCHANT, startedAt, pass, null);
		List<String> sent = new ArrayList<>();
		for (Row row : rows) {
			FeedLineFingerprint.Line line = FeedLineFingerprint.of(1, Map.of("ean", row.gtin(), "url", row.url(), "price",
					String.valueOf(row.price()), "stock", String.valueOf(row.inStock()), "condition",
					row.condition().name()));
			if (!read.skips(line, Market.FR)) {
				DataFragment fragment = fragment(group, url, row);
				read.sending(fragment, line);
				sent.add(row.gtin());
				assertThat(store.aggregateAndstore(List.of(fragment))).isEmpty();
				read.accepted(row.gtin(), line);
			}
		}
		journal.readEnded(key, startedAt, outcome, linesRead, rows.length, null);
		read.ended(outcome, 0);
		tick();
		return sent;
	}

	/** What the schedulers do: reads settled then judged, runs merged, offers of the GTINs no longer held rewritten. */
	private void tick() {
		journal.settleReads();
		if (expiry != OfferExpiryByFeedRead.OFF) {
			expiry.recordInvalidReads(GROUP_1, 0);
			expiry.recordInvalidReads(FILES, 0);
		}
		registry.commitWritten();
	}

	private DataFragment fragment(String group, Row row) {
		return fragment(group, url(group), row);
	}

	private DataFragment fragment(String group, String url, Row row) {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(MERCHANT);
		fragment.setFeedKey(FeedKeys.of(group, url));
		fragment.addReferentielAttribute(ReferentielKey.GTIN, row.gtin());
		fragment.setUrl(row.url());
		fragment.setPrice(new Price(row.price(), Currency.EUR));
		fragment.setInStock(row.inStock() ? InStock.INSTOCK : InStock.OUTOFSTOCK);
		fragment.setProductState(row.condition());
		fragment.setLastIndexationDate(now.get());
		fragment.setFragmentHashCode(row.hashCode());
		return fragment;
	}

	/** @return the offers of the product, URL and price */
	private List<String> shown() {
		return products.get(Long.valueOf(GTIN)).getPrice().getOffers().stream()
				.map(offer -> offer.getUrl() + " " + offer.getPrice()).toList();
	}

	/** @return the offers of a product that an aggregation keeps now, URL and price: the index is left as it is */
	private List<String> kept(String gtin) {
		Product product = copy(products.get(Long.valueOf(gtin)));
		prices.refreshPrices(product, now.get());
		return product.getPrice().getOffers().stream().map(offer -> offer.getUrl() + " " + offer.getPrice()).toList();
	}

	private LineRegistryPassReport lastReport(String group) {
		return registry.reports().get(group).getFirst();
	}

	/** A product as read from the index: nothing shared with the one it holds. */
	private static Product copy(Product indexed) {
		Product product = new Product(indexed.getId());
		product.setLastChange(indexed.getLastChange());
		product.setOffersCount(indexed.getOffersCount());
		AggregatedPrices price = BatchOfferMerger.copyOf(indexed.getPrice());
		for (AggregatedPrices market : price.everyMarket()) {
			for (Set<AggregatedPrice> offers : List.of(market.getOffers(), market.getFeedOffers())) {
				List<AggregatedPrice> copies = offers.stream().map(offer -> {
					AggregatedPrice copy = new AggregatedPrice();
					BeanUtils.copyProperties(offer, copy);
					return copy;
				}).toList();
				offers.clear();
				offers.addAll(copies);
			}
		}
		product.setPrice(price);
		return product;
	}

	/**
	 * The index as {@link FeedLineAbsentOffers} uses it: products read as copies, written by the guarded script of the
	 * sweeps, which leaves a product whose {@code lastChange} moved since it was read.
	 */
	private ProductRepository index() throws Exception {
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.multiGetForAggregation(any())).thenAnswer(call -> {
			Map<Long, Product> found = new HashMap<>();
			for (Long id : call.<Collection<Long>>getArgument(0)) {
				if (products.containsKey(id)) {
					found.put(id, copy(products.get(id)));
				}
			}
			Runnable meanwhile = duringTheRemoval;
			duringTheRemoval = null;
			if (meanwhile != null) {
				meanwhile.run();
			}
			return new AggregationLookup(found, Set.of());
		});
		ProductIndexWriter writer = mock(ProductIndexWriter.class);
		when(writer.update(any(), any(), any(), anyInt(), any())).thenAnswer(call -> call
				.<List<ScriptedUpdate>>getArgument(2).stream().map(this::guardedUpdate).toList());
		when(repository.getIndexWriter()).thenReturn(writer);
		return repository;
	}

	private BulkResponseItem guardedUpdate(ScriptedUpdate update) {
		Product product = products.get(Long.valueOf(update.id()));
		boolean unchanged = product != null
				&& product.getLastChange() == update.params().get("lastChange").to(Long.class);
		if (unchanged) {
			product.setPrice(update.params().get("price").to(AggregatedPrices.class));
			product.setOffersCount(update.params().get("offersCount").to(Integer.class));
		}
		return BulkResponseItem.of(item -> item.operationType(OperationType.Update).index("products").id(update.id())
				.status(product == null ? 404 : 200).result(unchanged ? "updated" : "noop"));
	}

	/** A repository in memory, whose writes succeed at once. */
	private ProductRepository repository() {
		ProductRepository repository = mock(ProductRepository.class);
		when(repository.pendingWrites(any())).thenReturn(Set.of());
		when(repository.multiGetForAggregation(any())).thenAnswer(call -> {
			Map<Long, Product> found = new HashMap<>(products);
			found.keySet().retainAll(call.<Collection<Long>>getArgument(0));
			return new AggregationLookup(found, Set.of());
		});
		doAnswer(call -> {
			Function<Product, Runnable> onWritten = call.getArgument(2);
			call.<Collection<Product>>getArgument(0).forEach(product -> {
				// As the aggregation dates each product it changes
				product.setLastChange(now.get());
				products.put(product.getId(), product);
				run(onWritten.apply(product));
			});
			return null;
		}).when(repository).addToFullindexationQueue(any(), any(), any());
		doAnswer(call -> {
			Function<ProductPartialUpdateHolder, Runnable> onWritten = call.getArgument(1);
			call.<Collection<ProductPartialUpdateHolder>>getArgument(0).forEach(partial -> run(onWritten.apply(partial)));
			return null;
		}).when(repository).addToPartialIndexationQueue(any(), any());
		return repository;
	}

	private static void run(Runnable onWritten) {
		if (onWritten != null) {
			onWritten.run();
		}
	}

	/** A valid EAN-13, its check digit computed. */
	private static String ean(int n) {
		String base = String.format("376%09d", n);
		int sum = 0;
		for (int i = 0; i < 12; i++) {
			sum += (base.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
		}
		return base + (10 - sum % 10) % 10;
	}

	private static String url(String group) {
		return "https://shop.example/" + group + ".csv";
	}

	private static DataSourceProperties group(String name) {
		DataSourceProperties group = new DataSourceProperties();
		group.setName(MERCHANT);
		group.setDatasourceConfigName(name);
		CsvDataSourceProperties csv = new CsvDataSourceProperties();
		csv.setDatasourceUrls(new LinkedHashSet<>(List.of(url(name))));
		group.setCsvDatasource(csv);
		return group;
	}
}
