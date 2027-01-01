package org.open4goods.api.services.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.DatasourceOfferActivityService;
import org.open4goods.api.services.FeedLineRegistryService;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.OfferExpiryByFeedRead.PassVerdict;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedLineFingerprint;
import org.open4goods.services.feedservice.service.FeedLineRegistry;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.ProductWrite;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.slf4j.helpers.NOPLogger;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

/**
 * GOU-5665: two offers of a product, aggregated one while the other is read or written, against a real Elasticsearch
 * with the production mapping. Each offer is read in the version that holds the former, so both stay on the product.
 * The race is forced, not left to chance: the first read, or the first write, waits until the second read has ended,
 * at most {@link #HOLD}. Without the guarantee the second offer is read in the version without the first one, and the
 * last write erases it; with it, the second read only happens once the first write has ended, so the hold times out.
 * Run by failsafe (profile {@code it}): {@code mvn -Pit verify -pl api -am -Dit.test=DataFragmentStoreServiceIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (Docker required).
 */
@SharedElasticsearch
class DataFragmentStoreServiceIT {

	/** Longest hold of a read or a write, waiting for the second read */
	private static final Duration HOLD = Duration.ofSeconds(5);
	/** Longest wait for the fragments to be aggregated and their products written */
	private static final Duration SETTLE = Duration.ofSeconds(60);

	private static final String MERCHANT_A = "merchant-a.fr";
	private static final String MERCHANT_B = "merchant-b.fr";

	private static ElasticsearchOperations operations;

	private final BarcodeValidationService barcodes = new BarcodeValidationService();

	/** Reads of the aggregation, the second one releases the hold */
	private final AtomicInteger reads = new AtomicInteger();
	private final CountDownLatch secondRead = new CountDownLatch(1);
	private final AtomicInteger fullWrites = new AtomicInteger();
	private final AtomicInteger partialWrites = new AtomicInteger();

	private volatile boolean holdFirstRead;
	private volatile boolean holdFirstFullWrite;
	private volatile boolean failFirstFullWrite;
	private volatile boolean holdFirstPartialWrite;
	/** Id of a product whose document Elasticsearch refuses, 0 for none */
	private volatile long refused;

	private final PriceAggregationService prices = new PriceAggregationService(NOPLogger.NOP_LOGGER);

	private ProductRepository repository;
	private DataFragmentStoreService service;

	@BeforeAll
	static void connect() {
		ClientConfiguration configuration = ClientConfiguration.builder()
				.connectedTo(SharedElasticsearchContainer.httpHostAddress()).build();
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		operations = new ElasticsearchTemplate(
				ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(configuration)), converter);
		operations.indexOps(Product.class).createWithMapping();
	}

	@AfterEach
	void stop() {
		if (service != null) {
			service.destroy();
		}
		if (repository != null) {
			repository.destroy();
		}
	}

	@Test
	void twoWorkersKeepBothOffersOfAProductReadAtTheSameTime() throws Exception {
		holdFirstRead = true;
		start(2);

		aggregate(offer("8690842629433", MERCHANT_A, 1), offer("8690842629433", MERCHANT_B, 2));

		assertThat(written(8690842629433L).getDatasourceCodes()).containsKeys(MERCHANT_A, MERCHANT_B);
	}

	@Test
	void oneWorkerReadsAProductOnlyOnceItsFullWriteHasEnded() throws Exception {
		holdFirstFullWrite = true;
		start(1);

		aggregate(offer("4006381333931", MERCHANT_A, 1), offer("4006381333931", MERCHANT_B, 2));

		assertThat(written(4006381333931L).getDatasourceCodes()).containsKeys(MERCHANT_A, MERCHANT_B);
	}

	@Test
	void oneWorkerReadsAProductOnlyOnceItsPartialWriteHasEnded() throws Exception {
		// The offer of merchant A did not change: a partial update, then the new offer of merchant B, a full one
		Product existing = new Product();
		existing.setId(5901234123457L);
		existing.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, "5901234123457");
		existing.getDatasourceCodes().put(MERCHANT_A, 1L);
		existing.setOffersCount(0);
		operations.save(existing, index());
		holdFirstPartialWrite = true;
		start(1);

		aggregate(offer("5901234123457", MERCHANT_A, 1), offer("5901234123457", MERCHANT_B, 2));

		Product product = written(5901234123457L);
		assertThat(product.getDatasourceCodes()).containsKeys(MERCHANT_A, MERCHANT_B);
		// Each offer counted once: the full update read the product the partial update wrote
		assertThat(product.getOffersCount()).isEqualTo(2);
	}

	@Test
	void aGtin14WithALeadingZeroIsTheSameProductAsItsGtin13() throws Exception {
		holdFirstRead = true;
		start(2);

		aggregate(offer("07333394145372", MERCHANT_A, 1), offer("7333394145372", MERCHANT_B, 2));

		assertThat(written(7333394145372L).getDatasourceCodes()).containsKeys(MERCHANT_A, MERCHANT_B);
	}

	@Test
	void theNextOfferIsAggregatedWhenTheFormerWriteFailed() throws Exception {
		holdFirstFullWrite = true;
		failFirstFullWrite = true;
		start(1);

		aggregate(offer("3017620422003", MERCHANT_A, 1), offer("3017620422003", MERCHANT_B, 2));

		// The write of the first offer failed: lost, the next read of its feed brings it back (GOU-4852)
		assertThat(written(3017620422003L).getDatasourceCodes()).containsKey(MERCHANT_B).doesNotContainKey(MERCHANT_A);
	}

	/**
	 * GOU-5707, from the lines of a feed to Elasticsearch and back: the registry skips a line only once Elasticsearch
	 * wrote its product, in full or in part. Three products of one bulk: the second is refused by the index.
	 */
	@Test
	void theLineRegistrySkipsOnlyTheLinesElasticsearchWrote(@TempDir Path dir) throws Exception {
		List<String> gtins = List.of("3760313249233", "3701741507403", "3560070824458");
		refused = barcodes.toProductId(gtins.get(1));
		start(1, 200);
		// The price aggregation reads the clock of the system
		AtomicLong now = new AtomicLong(System.currentTimeMillis() - 600_000);
		Clock clock = mock(Clock.class);
		when(clock.millis()).thenAnswer(call -> now.get());
		FeedReadJournalService journal = new FeedReadJournalService(dir.resolve("journal.json"), clock);
		FeedLineRegistryService registry = new FeedLineRegistryService(dir.resolve("registry"), journal, barcodes,
				() -> new long[0], clock, new FeedLineRegistryService.Skipping(service,
						mock(DatasourceOfferActivityService.class), (group, pass) -> PassVerdict.COMPLETE, null));

		assertThat(readFeed(registry, now.get(), gtins)).containsExactlyElementsOf(gtins);
		registry.commitWritten();
		assertThat(registry.reports()).containsKey("shop.yml");
		assertThat(repository.getFullIndexationRejections().snapshot().total()).isEqualTo(1);
		assertThat(operations.exists(String.valueOf(refused), index())).isFalse();

		// Its document is accepted from now on
		long refusedBefore = refused;
		refused = 0;
		now.addAndGet(60_000);
		assertThat(readFeed(registry, now.get(), gtins)).containsExactly(gtins.get(1));
		registry.commitWritten();
		assertThat(written(refusedBefore)).isNotNull();

		// A partial write (same fragment as the one stored) confirms its line as well
		now.addAndGet(60_000);
		registry.reset("shop.yml");
		int partials = partialWrites.get();
		assertThat(readFeed(registry, now.get(), gtins)).containsExactlyElementsOf(gtins);
		registry.commitWritten();
		assertThat(partialWrites.get()).isGreaterThan(partials);
		now.addAndGet(60_000);
		assertThat(readFeed(registry, now.get(), gtins)).isEmpty();
	}

	/** Reads a feed outside a pass, one line per GTIN, until its products are written or refused. @return the GTINs sent */
	private List<String> readFeed(FeedLineRegistryService registry, long startedAt, List<String> gtins)
			throws InterruptedException {
		FeedLineRegistry.FeedLineRead read = registry.readStarted("feed", "shop.yml", MERCHANT_A, startedAt, null, null);
		List<DataFragment> fragments = new ArrayList<>();
		for (String gtin : gtins) {
			FeedLineFingerprint.Line line = FeedLineFingerprint.of(1, Map.of("ean", gtin));
			if (!read.skips(line, Market.FR)) {
				DataFragment fragment = offer(gtin, MERCHANT_A, 1);
				fragment.setUrl("https://shop.example/" + gtin);
				fragment.setLastIndexationDate(startedAt);
				fragment.setPrice(new Price(10.0, Currency.EUR));
				fragment.setProductState(ProductCondition.NEW);
				read.sending(fragment, line);
				fragments.add(fragment);
				service.enqueue(fragment);
				read.accepted(gtin, line);
			}
		}
		read.ended(FeedReadOutcome.OK, 0);
		aggregate();
		return fragments.stream().map(DataFragment::gtin).toList();
	}

	private void start(int workers) {
		start(workers, 1);
	}

	/**
	 * Starts a repository with one worker per product queue, writing {@code page} products at a time, and the
	 * aggregation with {@code workers} workers taking as many fragments at a time.
	 */
	private void start(int workers, int page) {
		IndexationConfig config = new IndexationConfig();
		config.setDataFragmentworkers(workers);
		config.setDataFragmentbulkPageSize(page);
		config.setProductWorkers(1);
		config.setProductsbulkPageSize(page);
		config.setPartialProductWorkers(1);
		config.setPartialProductsbulkPageSize(page);
		config.setPauseDuration(10);
		repository = new ProductRepository(config, operations) {
			@Override
			public AggregationLookup multiGetForAggregation(Collection<Long> ids) {
				AggregationLookup found = super.multiGetForAggregation(ids);
				// The first read to end waits for the other: both are read before either is written
				int read = reads.incrementAndGet();
				if (read == 2) {
					secondRead.countDown();
				} else if (read == 1 && holdFirstRead) {
					awaitSecondRead();
				}
				return found;
			}

			@Override
			public void write(Collection<ProductWrite> writes) {
				if (fullWrites.incrementAndGet() == 1) {
					if (holdFirstFullWrite) {
						awaitSecondRead();
					}
					if (failFirstFullWrite) {
						throw new IllegalStateException("GOU-5665: the first write fails");
					}
				}
				super.write(writes);
			}

			@Override
			public void bulkUpdateDocument(Collection<ProductPartialUpdateHolder> partialItemsResults) {
				if (partialWrites.incrementAndGet() == 1 && holdFirstPartialWrite) {
					awaitSecondRead();
				}
				super.bulkUpdateDocument(partialItemsResults);
			}
		};

		AggregationFacadeService generation = mock(AggregationFacadeService.class);
		try {
			when(generation.updateOne(any(), any())).thenAnswer(invocation -> {
				DataFragment df = invocation.getArgument(0);
				Product product = invocation.getArgument(1);
				if (product.getId() == null) {
					product.setId(barcodes.toProductId(df.gtin()));
				}
				addPrice(df, product);
				// Above the longest term of a keyword: Elasticsearch refuses this document alone
				product.setVertical(product.getId() == refused ? "x".repeat(40_000) : null);
				return product;
			});
			doAnswer(invocation -> {
				addPrice(invocation.getArgument(0), invocation.getArgument(1));
				return null;
			}).when(generation).updatePrices(any(), any());
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
		service = new DataFragmentStoreService(mock(StandardiserService.class), generation, repository, barcodes,
				config, mock(DatasourceOfferActivityService.class));
	}

	/** Queues the fragments, then waits until they are aggregated and their products written. */
	private void aggregate(DataFragment... fragments) throws InterruptedException {
		for (DataFragment fragment : fragments) {
			service.enqueue(fragment);
		}
		long end = System.nanoTime() + SETTLE.toNanos();
		while (!settled()) {
			assertThat(System.nanoTime()).as("fragments aggregated and products written within %s", SETTLE)
					.isLessThan(end);
			Thread.sleep(50);
		}
	}

	private boolean settled() {
		return service.aggregatedThrough() >= service.queuedFragments()
				&& repository.getFullProductQueue().settledThrough() >= repository.getFullProductQueue().queued()
				&& repository.getPartialProductQueue().settledThrough() >= repository.getPartialProductQueue().queued();
	}

	private void awaitSecondRead() {
		try {
			secondRead.await(HOLD.toMillis(), TimeUnit.MILLISECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}

	/** Counts a fragment; one with a price goes through the real price aggregation. */
	private void addPrice(DataFragment df, Product product) throws AggregationSkipException {
		if (df.hasPrice()) {
			prices.onDataFragment(df, product, null);
		} else {
			product.setOffersCount(offers(product) + 1);
		}
	}

	private static int offers(Product product) {
		return product.getOffersCount() == null ? 0 : product.getOffersCount();
	}

	private static DataFragment offer(String gtin, String merchant, int hash) {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName(merchant);
		fragment.addReferentielAttribute(ReferentielKey.GTIN, gtin);
		fragment.setFragmentHashCode(hash);
		return fragment;
	}

	private static IndexCoordinates index() {
		return operations.getIndexCoordinatesFor(Product.class);
	}

	private static Product written(long id) {
		Product product = operations.get(String.valueOf(id), Product.class, index());
		assertThat(product).as("product %s", id).isNotNull();
		return product;
	}
}
