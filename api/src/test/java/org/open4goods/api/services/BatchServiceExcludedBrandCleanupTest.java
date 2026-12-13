package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;

/**
 * GOU-4179: the end of the batch re-aggregates the products without vertical still holding a brand excluded by
 * {@code _default.yml}, only when enabled and bounded. The re-aggregation itself is covered by
 * {@code AggregationFacadeServiceExcludedBrandsTest}, the query by {@code ProductRepositoryExcludedBrandIT}.
 */
class BatchServiceExcludedBrandCleanupTest {

	private final ProductRepository repository = mock(ProductRepository.class);
	private final VerticalsConfigService verticals = mock(VerticalsConfigService.class);
	private final AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
	private final ApiProperties properties = new ApiProperties();
	private final VerticalConfig defaults = new VerticalConfig();
	private BatchService batch;

	@BeforeEach
	void setUp() {
		VerticalConfig tv = new VerticalConfig();
		tv.setId("tv");
		defaults.setBrandsExclusion(Set.of("SuperMerchantEU", "MANOMANO FR"));
		when(verticals.getConfigsWithoutDefault()).thenReturn(List.of(tv));
		when(verticals.getDefaultConfig()).thenReturn(defaults);
		batch = new BatchService(aggregation, mock(CompletionFacadeService.class), verticals, repository,
				mock(FeedIndexingService.class), mock(FeedService.class), mock(SerialisationService.class),
				mock(ResourceService.class), properties);
	}

	@Test
	void disabledByDefaultOnlyCounts() {
		when(repository.countWithoutVerticalByBrand("SUPERMERCHANTEU")).thenReturn(5040L);
		when(repository.countWithoutVerticalByBrand("MANOMANO FR")).thenReturn(7_881_763L);

		batch.sanitizeExcludedBrandsOutsideVerticals();

		assertThat(properties.getExcludedBrandCleanup().isEnabled()).isFalse();
		verify(repository).countWithoutVerticalByBrand("SUPERMERCHANTEU");
		verify(repository).countWithoutVerticalByBrand("MANOMANO FR");
		verify(aggregation, never()).sanitizeExcludedBrandsOutsideVerticals(anyCollection(), anyLong());
	}

	@Test
	void enabledReaggregatesTheDefaultExclusionsWithinTheBound() {
		properties.getExcludedBrandCleanup().setEnabled(true);
		properties.getExcludedBrandCleanup().setMaxProducts(1234);

		batch.sanitizeExcludedBrandsOutsideVerticals();

		verify(aggregation).sanitizeExcludedBrandsOutsideVerticals(defaults.getBrandsExclusion(), 1234);
	}

	@Test
	void aFailureNeverStopsTheBatch() {
		properties.getExcludedBrandCleanup().setEnabled(true);
		when(aggregation.sanitizeExcludedBrandsOutsideVerticals(anyCollection(), anyLong()))
				.thenThrow(new IllegalStateException("es down"));

		batch.sanitizeExcludedBrandsOutsideVerticals();
	}

	@Test
	void runsAtTheEndOfTheBatch() {
		properties.getExcludedBrandCleanup().setEnabled(true);
		when(repository.getProductsMatchingVerticalId(any())).thenReturn(Stream.empty());

		batch.batch();

		verify(aggregation).sanitizeExcludedBrandsOutsideVerticals(defaults.getBrandsExclusion(),
				properties.getExcludedBrandCleanup().getMaxProducts());
		verify(repository, never()).countWithoutVerticalByBrand(anyString());
	}
}
