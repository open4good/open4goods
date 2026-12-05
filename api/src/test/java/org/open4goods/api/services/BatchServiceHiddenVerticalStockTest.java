package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyCollection;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;

/**
 * GOU-3413: the batch of a hidden vertical also loads the products without vertical of its categories, so that its
 * classification moves in the stock indexed before the vertical existed. GOU-3675: a published vertical does the same
 * when {@code batchUnclassifiedStock} is on, and loads its products only when it is off. The query (only the products
 * without vertical of a listed category) runs against Elasticsearch in {@code ProductRepositoryUnclassifiedCategoriesIT}.
 */
class BatchServiceHiddenVerticalStockTest {

	private final ProductRepository repository = mock(ProductRepository.class);
	private final AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
	private final CompletionFacadeService completion = mock(CompletionFacadeService.class);
	private final VerticalConfig vertical = new VerticalConfig();
	private final List<Product> queued = new ArrayList<>();
	private BatchService batch;

	private final Product typed = product(1L, "wine-cooler");
	private final Product wineCooler = product(2L, null);
	private final Product furniture = product(3L, null);

	@BeforeEach
	void setUp() {
		vertical.setId("wine-cooler");
		when(repository.getProductsMatchingVerticalId(vertical)).thenAnswer(call -> Stream.of(typed));
		when(repository.getUnclassifiedProductsMatchingCategories(vertical))
				.thenAnswer(call -> Stream.of(wineCooler, furniture));
		doAnswer(call -> queued.addAll(call.<Collection<Product>>getArgument(0))).when(repository)
				.addToFullindexationQueue(anyCollection());
		// The taxonomy gives the vertical to the wine cooler, not to the furniture filed in a wine cooler category
		doAnswer(call -> {
			wineCooler.setVertical("wine-cooler");
			return null;
		}).when(aggregation).classificationAggregator(eq(vertical), anySet());
		batch = new BatchService(aggregation, completion, mock(VerticalsConfigService.class), repository,
				mock(FeedIndexingService.class), mock(FeedService.class), mock(SerialisationService.class),
				mock(ResourceService.class), new ApiProperties());
	}

	private static Product product(long id, String vertical) {
		Product product = new Product(id);
		product.setVertical(vertical);
		product.setOffersCount(1);
		return product;
	}

	@Test
	void hiddenVerticalClassifiesAndCompletesTheStockOfItsCategories() {
		vertical.setEnabled(false);
		List<Set<Product>> completed = new ArrayList<>();
		doAnswer(call -> {
			completed.add(Set.copyOf(call.<Set<Product>>getArgument(0)));
			return null;
		}).when(completion).processAll(anySet(), eq(vertical));

		batch.batch(vertical);

		verify(repository).getUnclassifiedProductsMatchingCategories(vertical);
		assertThat(completed).containsExactly(Set.of(typed, wineCooler));
		// Every loaded product is written back: the furniture stays without vertical
		assertThat(queued).containsExactlyInAnyOrder(typed, wineCooler, furniture);
		assertThat(furniture.getVertical()).isNull();
	}

	@Test
	void publishedVerticalClassifiesAndCompletesTheStockOfItsCategories() {
		vertical.setEnabled(true);
		vertical.setBatchUnclassifiedStock(true);
		List<Set<Product>> completed = new ArrayList<>();
		doAnswer(call -> {
			completed.add(Set.copyOf(call.<Set<Product>>getArgument(0)));
			return null;
		}).when(completion).processAll(anySet(), eq(vertical));

		batch.batch(vertical);

		verify(repository).getUnclassifiedProductsMatchingCategories(vertical);
		assertThat(completed).containsExactly(Set.of(typed, wineCooler));
		assertThat(queued).containsExactlyInAnyOrder(typed, wineCooler, furniture);
		assertThat(wineCooler.getVertical()).isEqualTo("wine-cooler");
		assertThat(furniture.getVertical()).isNull();
	}

	@Test
	void publishedVerticalWithoutTheFlagLoadsItsProductsOnly() {
		vertical.setEnabled(true);
		vertical.setBatchUnclassifiedStock(false);

		batch.batch(vertical);

		verify(repository, never()).getUnclassifiedProductsMatchingCategories(vertical);
		assertThat(queued).containsExactly(typed);
	}
}
