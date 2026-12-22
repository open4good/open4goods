package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.wikidataservice.client.WikidataApiClient;
import org.open4goods.services.wikidataservice.client.WikidataUnavailableException;
import org.open4goods.services.wikidataservice.config.WikidataServiceProperties;
import org.open4goods.services.wikidataservice.model.WikidataEntity;
import org.open4goods.services.wikidataservice.repository.WikidataEntityRepository;
import org.open4goods.services.wikidataservice.service.WikidataLookupService;
import org.open4goods.services.wikidataservice.service.WikidataSearchService;
import org.open4goods.verticals.VerticalsConfigService;

import ch.qos.logback.classic.Level;

/**
 * Refresh rule of the Wikidata completion (GOU-2099): a product for which no entity was found is not searched again
 * on each daily batch.
 */
class WikidataCompletionServiceTest {

	private static final long DAY_MS = 24L * 3600 * 1000;

	private WikidataCompletionService service;
	private WikidataSearchService searchService;
	private Function<WikidataSearchService, WikidataCompletionService> serviceFactory;
	private final VerticalConfig vertical = new VerticalConfig();
	private WikidataServiceProperties properties;
	private Product product;

	@BeforeEach
	void setUp() {
		ApiProperties apiProperties = mock(ApiProperties.class);
		when(apiProperties.logsFolder()).thenReturn("/tmp/logs");
		when(apiProperties.aggLogLevel()).thenReturn(Level.INFO);
		AggregationFacadeService aggregationFacadeService = mock(AggregationFacadeService.class);
		when(aggregationFacadeService.getStandardAggregator())
				.thenReturn(mock(StandardAggregator.class));
		searchService = mock(WikidataSearchService.class);
		properties = new WikidataServiceProperties();
		properties.setPolitenessDelayMs(0);

		serviceFactory = search -> new WikidataCompletionService(mock(ProductRepository.class),
				mock(VerticalsConfigService.class), apiProperties, mock(DataSourceConfigService.class),
				aggregationFacadeService, search, mock(WikidataLookupService.class), properties);
		service = serviceFactory.apply(searchService);
		product = new Product(3_760_000_000_017L);
	}

	@Test
	void productNotFoundIsNotSearchedAgainWithinTheMissWindow() {
		when(searchService.searchByGtin(anyString())).thenReturn(Optional.empty());
		when(searchService.searchByBrandModel(any(), anyList())).thenReturn(Optional.empty());

		assertThat(service.shouldProcess(vertical, product)).isTrue();
		service.processProduct(vertical, product);

		assertThat(product.getDatasourceCodes()).containsKey(WikidataCompletionService.MISS_CODE);
		assertThat(service.shouldProcess(vertical, product)).isFalse();
	}

	@Test
	void productNotFoundIsSearchedAgainAfterTheMissWindow() {
		// Window of 7 days plus an offset under 7 days (GOU-3238)
		product.getDatasourceCodes().put(WikidataCompletionService.MISS_CODE, System.currentTimeMillis() - 14 * DAY_MS);

		assertThat(service.shouldProcess(vertical, product)).isTrue();
	}

	@Test
	void foundProductKeepsItsRefreshWindow() {
		product.getDatasourceCodes().put(WikidataCompletionService.DATASOURCE_NAME,
				System.currentTimeMillis() - 2 * DAY_MS);

		assertThat(service.shouldProcess(vertical, product)).isFalse();

		product.getDatasourceCodes().put(WikidataCompletionService.DATASOURCE_NAME,
				System.currentTimeMillis() - 60 * DAY_MS);

		assertThat(service.shouldProcess(vertical, product)).isTrue();
	}

	@Test
	void refreshWindowIsThePeriodPlusAStableOffsetBelowIt() {
		for (long gtin = 3_760_000_000_000L; gtin < 3_760_000_001_000L; gtin++) {
			Product other = new Product(gtin);
			long window = WikidataCompletionService.spreadWindowMs(7, other);

			assertThat(window).isBetween(7 * DAY_MS, 14 * DAY_MS - 1)
					.isEqualTo(WikidataCompletionService.spreadWindowMs(7, new Product(gtin)));
		}
		assertThat(WikidataCompletionService.spreadWindowMs(0, product)).isZero();
	}

	/**
	 * The defect of GOU-3238: products of a vertical searched in the same batch (consecutive GTINs, as for a brand)
	 * all came due again in the same batch. They now come due spread over the following batches.
	 */
	@Test
	void productsSearchedTogetherAreSearchedAgainOverSeveralBatches() {
		long searchedAt = System.currentTimeMillis();
		int count = 13_000;
		List<Product> cohort = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			Product other = new Product(3_760_000_000_000L + i);
			other.getDatasourceCodes().put(WikidataCompletionService.MISS_CODE, searchedAt);
			cohort.add(other);
		}

		Set<Product> searched = new HashSet<>();
		int maxPerBatch = 0;
		for (int day = 1; day <= 14; day++) {
			long batchTime = searchedAt + day * DAY_MS;
			int due = 0;
			for (Product other : cohort) {
				if (!searched.contains(other) && isDue(other, batchTime)) {
					searched.add(other);
					due++;
				}
			}
			if (day < 7) {
				assertThat(due).as("batch of day %d", day).isZero();
			}
			maxPerBatch = Math.max(maxPerBatch, due);
		}

		assertThat(searched).hasSize(count);
		// 1/7 of the cohort per batch, with some room for the hash: never the whole cohort at once
		assertThat(maxPerBatch).isLessThan(count / 5);
	}

	private boolean isDue(Product other, long batchTime) {
		long lastMiss = other.getDatasourceCodes().get(WikidataCompletionService.MISS_CODE);
		// shouldProcess reads the clock: shift the miss date instead of the clock
		other.getDatasourceCodes().put(WikidataCompletionService.MISS_CODE,
				lastMiss - (batchTime - System.currentTimeMillis()));
		try {
			return service.shouldProcess(vertical, other);
		} finally {
			other.getDatasourceCodes().put(WikidataCompletionService.MISS_CODE, lastMiss);
		}
	}

	@Test
	void unavailableWikidataDoesNotMarkTheProductAsMissing() {
		when(searchService.searchByGtin(anyString())).thenThrow(new WikidataUnavailableException("502 Bad Gateway"));

		service.processProduct(vertical, product);

		assertThat(product.getDatasourceCodes()).doesNotContainKey(WikidataCompletionService.MISS_CODE)
				.doesNotContainKey(WikidataCompletionService.DATASOURCE_NAME);
		assertThat(service.shouldProcess(vertical, product)).isTrue();
	}

	/**
	 * An empty answer to the query loading every Wikidata GTIN must not date the whole catalogue as not found
	 * (GOU-4862).
	 */
	@Test
	void emptyGtinTableDoesNotMarkProductsAsMissing() {
		WikidataApiClient client = mock(WikidataApiClient.class);
		when(client.sparqlSelect(anyString())).thenReturn(List.of());
		service = serviceFactory.apply(new WikidataSearchService(client, mock(WikidataEntityRepository.class),
				mock(WikidataLookupService.class), properties));

		for (long gtin = 3_760_000_000_000L; gtin < 3_760_000_000_010L; gtin++) {
			Product other = withModel(gtin, "XR-100");
			service.processProduct(vertical, other);
			assertThat(other.getDatasourceCodes()).isEmpty();
		}

		verify(client, times(1)).sparqlSelect(anyString());
	}

	@Test
	void brandAndModelAreNotSearchedByDefault() {
		when(searchService.searchByGtin(anyString())).thenReturn(Optional.empty());

		service.processProduct(vertical, withModel(3_760_000_000_024L, "XR-100"));

		verify(searchService).searchByGtin(anyString());
		verify(searchService, never()).searchByBrandModel(any(), anyList());
	}

	@Test
	void openCircuitBreakerSkipsProductsWithoutCallingWikidata() {
		properties.setCircuitBreakerFailureThreshold(2);
		properties.setCircuitBreakerOpenDurationMs(60_000);
		when(searchService.searchByGtin(anyString())).thenThrow(new WikidataUnavailableException("timeout"));

		service.processProduct(vertical, new Product(3_760_000_000_024L));
		service.processProduct(vertical, new Product(3_760_000_000_031L));
		service.processProduct(vertical, product);

		verify(searchService, times(2)).searchByGtin(anyString());
		assertThat(product.getDatasourceCodes()).isEmpty();
	}

	@Test
	void circuitBreakerProbesWikidataAgainAfterItsDelay() throws InterruptedException {
		properties.setCircuitBreakerFailureThreshold(1);
		properties.setCircuitBreakerOpenDurationMs(1);
		when(searchService.searchByGtin(anyString())).thenThrow(new WikidataUnavailableException("timeout"))
				.thenReturn(Optional.empty());
		when(searchService.searchByBrandModel(any(), anyList())).thenReturn(Optional.empty());

		service.processProduct(vertical, new Product(3_760_000_000_024L));
		Thread.sleep(10);
		service.processProduct(vertical, product);

		verify(searchService, times(2)).searchByGtin(anyString());
		assertThat(product.getDatasourceCodes()).containsKey(WikidataCompletionService.MISS_CODE);
	}

	@Test
	void disabledCircuitBreakerNeverSkips() {
		properties.setCircuitBreakerFailureThreshold(0);
		when(searchService.searchByGtin(anyString())).thenThrow(new WikidataUnavailableException("timeout"));

		for (int i = 0; i < 3; i++) {
			service.processProduct(vertical, product);
		}

		verify(searchService, times(3)).searchByGtin(anyString());
		verify(searchService, never()).searchByBrandModel(any(), anyList());
	}

	/**
	 * Yield of the brand+model fallback (GOU-3242): each processed product counts in one outcome, and a failure tells
	 * whether it came from the fallback.
	 */
	@Test
	void outcomesCountHowEachProductWasResolved() {
		properties.setBrandModelFallbackEnabled(true);
		WikidataCompletionService.Outcomes before = service.outcomes();
		Product byGtin = new Product(3_760_000_000_024L);
		Product byBrandModel = withModel(3_760_000_000_031L, "XR-100");
		Product missing = withModel(3_760_000_000_048L, "XR-200");
		Product failing = withModel(3_760_000_000_055L, "XR-300");
		when(searchService.searchByGtin(byGtin.gtin())).thenReturn(Optional.of(entity("Q1")));
		when(searchService.searchByGtin(byBrandModel.gtin())).thenReturn(Optional.empty());
		when(searchService.searchByGtin(missing.gtin())).thenReturn(Optional.empty());
		when(searchService.searchByGtin(failing.gtin())).thenReturn(Optional.empty());
		when(searchService.searchByBrandModel(any(), anyList())).thenAnswer(call -> {
			List<String> models = call.getArgument(1);
			if (models.contains("XR-100")) {
				return Optional.of(entity("Q2"));
			}
			if (models.contains("XR-300")) {
				throw new WikidataUnavailableException("502 Bad Gateway");
			}
			return Optional.empty();
		});

		for (Product other : List.of(byGtin, byBrandModel, missing, failing)) {
			service.processProduct(vertical, other);
		}

		WikidataCompletionService.Outcomes pass = service.outcomes().minus(before);
		assertThat(pass).isEqualTo(new WikidataCompletionService.Outcomes(0, 1, 1, 1, 1, 1, 0));
		assertThat(pass.summary()).isEqualTo("refreshed by Q-id 0, found by GTIN 1, found by brand+model 1, "
				+ "not found 1, failed 1 (1 in brand+model), skipped circuit open 0");
	}

	private static Product withModel(long gtin, String model) {
		Product other = new Product(gtin);
		other.addModel(model);
		return other;
	}

	private static WikidataEntity entity(String qId) {
		WikidataEntity entity = new WikidataEntity();
		entity.setQId(qId);
		return entity;
	}
}
