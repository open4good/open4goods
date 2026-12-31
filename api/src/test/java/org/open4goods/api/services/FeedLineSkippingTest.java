package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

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
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.OfferExpiryByFeedRead.PassVerdict;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.api.services.store.DataFragmentStoreService;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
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
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.slf4j.helpers.NOPLogger;

/**
 * Mode {@code on} of the feed line registry (GOU-5707) with the real aggregation of the prices: a line is skipped only
 * while its product shows its offer. Two groups of one merchant; the products are kept in memory, every write succeeds.
 */
class FeedLineSkippingTest {

	private static final String GROUP_1 = "shop-1.yml";

	private static final String GROUP_2 = "shop-2.yml";

	private static final String MERCHANT = "shop.example";

	/** Not due for its weekly reread during the three days of a scenario, see {@link #setUp()}. */
	private static final String GTIN = "3760313249233";

	/** Another product, so that no file is empty. */
	private static final Row OTHER = new Row("3701741507403", "other", 50, true);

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

	/** A row of a feed. */
	private record Row(String gtin, String url, double price, boolean inStock) {
	}

	@BeforeEach
	void setUp() throws Exception {
		long day = FeedLineStamp.dayOf(START);
		assertThat(FeedLineSkipIndex.dueForReread(Long.parseLong(GTIN), day, day + 3)).isFalse();
		Clock clock = mock(Clock.class);
		when(clock.millis()).thenAnswer(call -> now.get());

		PriceAggregationService prices = new PriceAggregationService(NOPLogger.NOP_LOGGER) {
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
		journal = new FeedReadJournalService(dir.resolve("journal.json"), clock);
		registry = new FeedLineRegistryService(dir.resolve("registry"), journal, barcodes, () -> new long[0], clock,
				new FeedLineRegistryService.Skipping(() -> () -> true, mock(DatasourceOfferActivityService.class),
						(group, pass) -> PassVerdict.COMPLETE, null));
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
		String key = FeedKeys.of(group, url(group));
		long startedAt = now.addAndGet(1000);
		journal.readStarted(key, group, startedAt, pass, null);
		FeedLineRead read = registry.readStarted(key, group, MERCHANT, startedAt, pass, null);
		List<String> sent = new ArrayList<>();
		for (Row row : rows) {
			FeedLineFingerprint.Line line = FeedLineFingerprint.of(1, Map.of("ean", row.gtin(), "url", row.url(), "price",
					String.valueOf(row.price()), "stock", String.valueOf(row.inStock())));
			if (!read.skips(line, Market.FR)) {
				DataFragment fragment = fragment(group, row);
				read.sending(fragment, line);
				sent.add(row.gtin());
				assertThat(store.aggregateAndstore(List.of(fragment))).isEmpty();
				read.accepted(row.gtin(), line);
			}
		}
		journal.readEnded(key, startedAt, FeedReadOutcome.OK, rows.length, rows.length, null);
		read.ended(FeedReadOutcome.OK, 0);
		registry.commitWritten();
		return sent;
	}

	private DataFragment fragment(String group, Row row) {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(MERCHANT);
		fragment.setFeedKey(FeedKeys.of(group, url(group)));
		fragment.addReferentielAttribute(ReferentielKey.GTIN, row.gtin());
		fragment.setUrl(row.url());
		fragment.setPrice(new Price(row.price(), Currency.EUR));
		fragment.setInStock(row.inStock() ? InStock.INSTOCK : InStock.OUTOFSTOCK);
		fragment.setProductState(ProductCondition.NEW);
		fragment.setLastIndexationDate(now.get());
		fragment.setFragmentHashCode(row.hashCode());
		return fragment;
	}

	/** @return the offers of the product, URL and price */
	private List<String> shown() {
		return products.get(Long.valueOf(GTIN)).getPrice().getOffers().stream()
				.map(offer -> offer.getUrl() + " " + offer.getPrice()).toList();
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
			Function<Product, Runnable> onWritten = call.getArgument(1);
			call.<Collection<Product>>getArgument(0).forEach(product -> {
				products.put(product.getId(), product);
				run(onWritten.apply(product));
			});
			return null;
		}).when(repository).addToFullindexationQueue(any(), any());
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
