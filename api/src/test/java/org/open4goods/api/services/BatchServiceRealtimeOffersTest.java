package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.lenient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.aggregation.services.realtime.IdentityAggregationService;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.commons.services.BarcodeForensicsService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.commons.services.Gs1PrefixService;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.product.BarcodeForensics;
import org.open4goods.model.product.BarcodeType;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.ProductWrite;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.query.Query;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-1709: {@link BatchService#batch(VerticalConfig)} loads a vertical at the start of the 13:00 batch and
 * writes it back at the end. Offer updates indexed meanwhile (full product, partial update, or already in the
 * index) must survive: the queue is no longer flushed, and the batch never writes offers older than the latest
 * realtime update.
 */
class BatchServiceRealtimeOffersTest {

	private static final long GTIN = 7333394145372L;
	private static final long OTHER_GTIN = 8690842629433L;
	private static final long LOADED_AT = 1_700_000_000_000L;
	private static final long UPDATED_AT = LOADED_AT + 60_000L;

	private final VerticalConfig vertical = new VerticalConfig();
	private ElasticsearchOperations elasticsearchOperations;
	private CompletionFacadeService completionFacadeService;
	private ProductRepository repository;
	private BatchService batchService;

	/** Documents the index returns when the batch reads back the products it is about to write. */
	private final Map<Long, Product> indexed = new HashMap<>();

	@BeforeEach
	void setUp() {
		vertical.setId("dishwasher");

		IndexationConfig indexationConfig = new IndexationConfig();
		indexationConfig.setProductWorkers(0);
		indexationConfig.setPartialProductWorkers(0);
		elasticsearchOperations = mock(ElasticsearchOperations.class);
		when(elasticsearchOperations.search(any(Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
				.thenAnswer(inv -> searchHits(new ArrayList<>(indexed.values())));
		lenient().when(elasticsearchOperations.getIndexCoordinatesFor(Product.class))
				.thenReturn(IndexCoordinates.of(Product.DEFAULT_REPO));
		repository = spy(new ProductRepository(indexationConfig, elasticsearchOperations));
		doAnswer(inv -> Stream.of(loadedProduct())).when(repository).getProductsMatchingVerticalId(vertical);

		completionFacadeService = mock(CompletionFacadeService.class);
		// No worker writes the queue: the batch must not wait for it
		indexationConfig.setBatchWriteTimeout(Duration.ZERO);
		ApiProperties properties = mock(ApiProperties.class);
		when(properties.getIndexationConfig()).thenReturn(indexationConfig);
		batchService = new BatchService(mock(AggregationFacadeService.class), completionFacadeService,
				mock(VerticalsConfigService.class), repository, mock(FeedIndexingService.class), mock(FeedService.class),
				mock(SerialisationService.class), mock(ResourceService.class), properties);
	}

	/** The product as the batch loads it: one offer, never updated since {@link #LOADED_AT}. */
	private Product loadedProduct() {
		Product product = new Product();
		product.setId(GTIN);
		product.setVertical(vertical.getId());
		product.setLastChange(LOADED_AT);
		product.setOffersCount(1);
		return product;
	}

	/** The same product after a realtime aggregation, while the batch computes: a second offer. */
	private static Product realtimeUpdate(long lastChange) {
		Product product = new Product();
		product.setId(GTIN);
		product.setLastChange(lastChange);
		product.setOffersCount(2);
		product.setPrice(new AggregatedPrices());
		return product;
	}

	/** Runs {@code realtime} while the batch completes the products it loaded. */
	private void duringBatch(Runnable realtime) {
		doAnswer(inv -> {
			realtime.run();
			return null;
		}).when(completionFacadeService).processAll(anySet(), eq(vertical));
	}

	@SuppressWarnings("unchecked")
	private static SearchHits<Product> searchHits(List<Product> products) {
		List<SearchHit<Product>> hits = new ArrayList<>();
		for (Product product : products) {
			SearchHit<Product> hit = mock(SearchHit.class);
			when(hit.getContent()).thenReturn(product);
			hits.add(hit);
		}
		SearchHits<Product> searchHits = mock(SearchHits.class);
		when(searchHits.getSearchHits()).thenReturn(hits);
		return searchHits;
	}

	/** Products of the full indexation queue, in the order the workers will index them. */
	private List<Product> fullQueue() {
		return repository.getFullProductQueue().stream().map(ProductWrite::product).toList();
	}

	@Test
	void fullUpdateQueuedDuringTheBatchSurvivesIt() {
		Product realtime = realtimeUpdate(UPDATED_AT);
		Product otherVertical = new Product();
		otherVertical.setId(OTHER_GTIN);
		duringBatch(() -> repository.addToFullindexationQueue(List.of(realtime, otherVertical)));

		batchService.batch(vertical);

		// Nothing realtime is dropped, and the batch version, indexed last, carries the newer offers
		assertThat(fullQueue()).hasSize(3);
		assertThat(fullQueue().subList(0, 2)).containsExactly(realtime, otherVertical);
		Product written = fullQueue().get(2);
		assertThat(written).isNotSameAs(realtime);
		assertThat(written.getId()).isEqualTo(GTIN);
		assertThat(written.getVertical()).isEqualTo(vertical.getId());
		assertThat(written.getOffersCount()).isEqualTo(2);
		assertThat(written.getPrice()).isSameAs(realtime.getPrice());
		assertThat(written.getLastChange()).isEqualTo(UPDATED_AT);
	}

	@Test
	void partialUpdateQueuedDuringTheBatchSurvivesIt() {
		AggregatedPrices price = new AggregatedPrices();
		ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(GTIN);
		partial.addChange(ProductPartialUpdateField.LAST_CHANGE, UPDATED_AT);
		partial.addChange(ProductPartialUpdateField.PRICE, price);
		partial.addChange(ProductPartialUpdateField.OFFERS_COUNT, 2);
		duringBatch(() -> repository.addToPartialIndexationQueue(List.of(partial)));

		batchService.batch(vertical);

		assertThat(repository.getPartialProductQueue()).containsExactly(partial);
		assertThat(fullQueue()).singleElement().satisfies(written -> {
			assertThat(written.getOffersCount()).isEqualTo(2);
			assertThat(written.getPrice()).isSameAs(price);
			assertThat(written.getLastChange()).isEqualTo(UPDATED_AT);
		});
	}

	@Test
	void updateIndexedDuringTheBatchIsNotOverwritten() {
		Product realtime = realtimeUpdate(UPDATED_AT);
		duringBatch(() -> indexed.put(GTIN, realtime));

		batchService.batch(vertical);

		assertThat(fullQueue()).singleElement().satisfies(written -> {
			assertThat(written.getOffersCount()).isEqualTo(2);
			assertThat(written.getPrice()).isSameAs(realtime.getPrice());
			assertThat(written.getLastChange()).isEqualTo(UPDATED_AT);
		});
	}

	/**
	 * A completion (EPREL, Icecat, Wikidata, Amazon) aggregates its fragments through the standard chain, whose
	 * identity service runs first and moves {@code lastChange}, the version {@code applyNewerOfferStates} compares.
	 * An offer indexed in realtime before the completion must still survive the batch.
	 */
	@Test
	@SuppressWarnings("unchecked")
	void updateIndexedBeforeACompletionIsNotOverwritten() {
		Product realtime = realtimeUpdate(UPDATED_AT);
		IdentityAggregationService identity = identityService();
		doAnswer(inv -> {
			indexed.put(GTIN, realtime);
			for (Product loaded : (Set<Product>) inv.getArgument(0)) {
				identity.onDataFragment(completionFragment(), loaded, vertical);
			}
			return null;
		}).when(completionFacadeService).processAll(anySet(), eq(vertical));

		batchService.batch(vertical);

		// Offers only: the written lastChange depends on the fix chosen (no bump at completion, or a separate version)
		assertThat(fullQueue()).singleElement().satisfies(written -> {
			assertThat(written.getOffersCount()).isEqualTo(2);
			assertThat(written.getPrice()).isSameAs(realtime.getPrice());
		});
	}

	/**
	 * The Amazon completion adds an offer to a product, and a merchant offer of the same product is indexed in
	 * realtime meanwhile: both are written, the batch's offer merged into a copy of the realtime prices and the best
	 * offer recomputed.
	 */
	@Test
	@SuppressWarnings("unchecked")
	void amazonOfferOfTheBatchIsMergedWithAnOfferWrittenInRealtime() throws Exception {
		long now = System.currentTimeMillis();
		long loadedAt = now - Duration.ofHours(2).toMillis();
		long realtimeAt = now - Duration.ofHours(1).toMillis();
		Product loaded = recentProduct(loadedAt);
		doAnswer(inv -> Stream.of(loaded)).when(repository).getProductsMatchingVerticalId(vertical);
		// Indexed in realtime during the batch: the fnac offer of the load, plus a darty offer
		Product realtime = recentProduct(loadedAt);
		PRICES.onDataFragment(merchantOffer("darty.com", 479.0, realtimeAt), realtime, vertical);
		realtime.setLastChange(realtimeAt);
		IdentityAggregationService identity = identityService();
		doAnswer(inv -> {
			indexed.put(GTIN, realtime);
			for (Product product : (Set<Product>) inv.getArgument(0)) {
				// A completion that brings an offer: the standard chain, identity (moves lastChange) then price
				DataFragment amazon = merchantOffer("amazon.fr", 489.0, now - Duration.ofMinutes(10).toMillis());
				identity.onDataFragment(amazon, product, vertical);
				PRICES.onDataFragment(amazon, product, vertical);
			}
			return null;
		}).when(completionFacadeService).processAll(anySet(), eq(vertical));

		batchService.batch(vertical);

		assertThat(fullQueue()).singleElement().satisfies(written -> {
			assertThat(written.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
					.containsExactlyInAnyOrder("fnac.com", "darty.com", "amazon.fr");
			assertThat(written.getOffersCount()).isEqualTo(3);
			assertThat(written.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");
			assertThat(written.getLastChange()).isGreaterThan(realtimeAt);
		});
		// The realtime prices, possibly still queued, are not changed in place
		assertThat(realtime.getPrice().getOffers()).hasSize(2);
	}

	/** GOU-4375: an Austrian offer written in realtime survives the French Amazon offer of the batch, in its market. */
	@Test
	@SuppressWarnings("unchecked")
	void theOfferOfTheBatchJoinsItsMarketAndKeepsTheRealtimeOffersOfTheOthers() throws Exception {
		long now = System.currentTimeMillis();
		long loadedAt = now - Duration.ofHours(2).toMillis();
		long realtimeAt = now - Duration.ofHours(1).toMillis();
		Product loaded = recentProduct(loadedAt);
		doAnswer(inv -> Stream.of(loaded)).when(repository).getProductsMatchingVerticalId(vertical);
		Product realtime = recentProduct(loadedAt);
		DataFragment austrian = merchantOffer("mediamarkt.at", 399.0, realtimeAt);
		austrian.setMarket(Market.AT);
		PRICES.onDataFragment(austrian, realtime, vertical);
		realtime.setLastChange(realtimeAt);
		doAnswer(inv -> {
			indexed.put(GTIN, realtime);
			for (Product product : (Set<Product>) inv.getArgument(0)) {
				PRICES.onDataFragment(merchantOffer("amazon.fr", 489.0, now - Duration.ofMinutes(10).toMillis()),
						product, vertical);
			}
			return null;
		}).when(completionFacadeService).processAll(anySet(), eq(vertical));

		batchService.batch(vertical);

		assertThat(fullQueue()).singleElement().satisfies(written -> {
			assertThat(written.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
					.containsExactlyInAnyOrder("fnac.com", "amazon.fr");
			assertThat(written.getOffersCount()).isEqualTo(2);
			assertThat(written.getPrice().getMinPrice().getDatasourceName()).isEqualTo("amazon.fr");
			assertThat(written.getPrice().forMarket(Market.AT).getMinPrice().getPrice()).isEqualTo(399.0);
			assertThat(written.offersCount(Market.AT)).isEqualTo(1);
		});
	}

	/** Without realtime write during the batch, the batch product is written as computed, its Amazon offer included. */
	@Test
	@SuppressWarnings("unchecked")
	void withoutRealtimeWriteTheBatchProductIsWrittenAsComputed() throws Exception {
		long now = System.currentTimeMillis();
		long loadedAt = now - Duration.ofHours(2).toMillis();
		Product loaded = recentProduct(loadedAt);
		doAnswer(inv -> Stream.of(loaded)).when(repository).getProductsMatchingVerticalId(vertical);
		IdentityAggregationService identity = identityService();
		doAnswer(inv -> {
			for (Product product : (Set<Product>) inv.getArgument(0)) {
				DataFragment amazon = merchantOffer("amazon.fr", 489.0, now - Duration.ofMinutes(10).toMillis());
				identity.onDataFragment(amazon, product, vertical);
				PRICES.onDataFragment(amazon, product, vertical);
			}
			return null;
		}).when(completionFacadeService).processAll(anySet(), eq(vertical));

		batchService.batch(vertical);

		assertThat(fullQueue()).singleElement().satisfies(written -> {
			assertThat(written).isSameAs(loaded);
			assertThat(written.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
					.containsExactlyInAnyOrder("fnac.com", "amazon.fr");
			assertThat(written.getOffersCount()).isEqualTo(2);
			// The completion moved lastChange, as before
			assertThat(written.getLastChange()).isGreaterThan(loadedAt);
		});
	}

	/** Price aggregation of the standard chain. */
	private static final PriceAggregationService PRICES =
			new PriceAggregationService(LoggerFactory.getLogger(BatchServiceRealtimeOffersTest.class));

	/**
	 * @param lastChange {@code lastChange} of the product
	 * @return a product of the vertical with one fnac offer, seen an hour before {@code lastChange}
	 */
	private Product recentProduct(long lastChange) throws Exception {
		Product product = new Product();
		product.setId(GTIN);
		product.setVertical(vertical.getId());
		PRICES.onDataFragment(merchantOffer("fnac.com", 499.0, lastChange - Duration.ofHours(1).toMillis()), product,
				vertical);
		product.setLastChange(lastChange);
		return product;
	}

	/**
	 * @param datasource merchant datasource
	 * @param price      offer price, in euros
	 * @param seenAt     date of the fragment
	 * @return a fragment carrying a new-condition offer of {@link #GTIN}
	 */
	private static DataFragment merchantOffer(String datasource, double price, long seenAt) {
		DataFragment fragment = DataFragment.newOffer("https://" + datasource + "/offer", datasource);
		fragment.addName("Offer " + datasource);
		fragment.getReferentielAttributes().put(ReferentielKey.GTIN, String.valueOf(GTIN));
		fragment.setProductState(ProductCondition.NEW);
		Price offerPrice = new Price();
		offerPrice.setCurrency(Currency.EUR);
		offerPrice.setPrice(price);
		offerPrice.setTimeStamp(seenAt);
		fragment.setPrice(offerPrice);
		fragment.setLastIndexationDate(seenAt);
		return fragment;
	}

	/** Identity service of the standard chain, with a real barcode validation. */
	private static IdentityAggregationService identityService() {
		BarcodeForensicsService forensics = mock(BarcodeForensicsService.class);
		when(forensics.analyze(any())).thenReturn(
				new BarcodeForensics(false, BarcodeType.UNKNOWN, null, null, null, null, null, null, null, 0));
		return new IdentityAggregationService(LoggerFactory.getLogger(BatchServiceRealtimeOffersTest.class),
				mock(Gs1PrefixService.class), new BarcodeValidationService(), forensics);
	}

	/** A completion fragment: product data, no offer. */
	private static DataFragment completionFragment() {
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName("eprel");
		fragment.getReferentielAttributes().put(ReferentielKey.GTIN, String.valueOf(GTIN));
		return fragment;
	}

	@Test
	void olderStateNeverReplacesTheBatchOffers() {
		Product stale = realtimeUpdate(LOADED_AT - 1);
		duringBatch(() -> {
			indexed.put(GTIN, stale);
			repository.addToFullindexationQueue(List.of(stale));
		});

		batchService.batch(vertical);

		Product written = fullQueue().get(1);
		assertThat(written).isNotSameAs(stale);
		assertThat(written.getOffersCount()).isEqualTo(1);
		assertThat(written.getPrice()).isNotSameAs(stale.getPrice());
		assertThat(written.getLastChange()).isEqualTo(LOADED_AT);
	}

	@Test
	void indexReadFailureStillWritesTheBatchWithQueuedOffers() {
		when(elasticsearchOperations.search(any(Query.class), eq(Product.class), eq(IndexCoordinates.of(Product.DEFAULT_REPO))))
				.thenThrow(new IllegalStateException("es_rejected_execution_exception"));
		Product realtime = realtimeUpdate(UPDATED_AT);
		duringBatch(() -> repository.addToFullindexationQueue(List.of(realtime)));

		batchService.batch(vertical);

		assertThat(fullQueue()).hasSize(2);
		assertThat(fullQueue().get(1).getOffersCount()).isEqualTo(2);
	}
}
