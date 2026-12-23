package org.open4goods.api.services.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.DatasourceOfferActivityService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;

/**
 * GOU-4803: the aggregation progress of the fragment queue, in queue order. A position is passed once every fragment
 * before it has been aggregated, whatever the order in which the workers end their batches.
 */
class DataFragmentStoreProgressTest {

	private final ProductRepository repository = mock(ProductRepository.class);

	private DataFragmentStoreService service;

	@BeforeEach
	void setUp() {
		IndexationConfig indexationConfig = new IndexationConfig();
		indexationConfig.setDataFragmentworkers(0);
		service = new DataFragmentStoreService(mock(StandardiserService.class), mock(AggregationFacadeService.class),
				repository, new BarcodeValidationService(), indexationConfig,
				mock(DatasourceOfferActivityService.class));
	}

	@Test
	void aPositionIsPassedOnceEveryFragmentBeforeItIsAggregated() {
		for (int i = 0; i < 5; i++) {
			service.enqueue(new DataFragment());
		}
		assertThat(service.queuedFragments()).isEqualTo(5);
		assertThat(service.aggregatedThrough()).isZero();

		List<DataFragment> first = new ArrayList<>();
		List<DataFragment> second = new ArrayList<>();
		List<DataFragment> third = new ArrayList<>();
		long firstBatch = service.takeBatch(first, 2);
		long secondBatch = service.takeBatch(second, 2);
		long thirdBatch = service.takeBatch(third, 2);
		assertThat(List.of(firstBatch, secondBatch, thirdBatch)).containsExactly(0L, 2L, 4L);
		assertThat(third).hasSize(1);
		assertThat(service.takeBatch(new ArrayList<>(), 2)).isEqualTo(-1L);

		// The second worker ends first: the fragments of the first batch still wait
		service.batchAggregated(secondBatch);
		assertThat(service.aggregatedThrough()).isZero();
		service.batchAggregated(firstBatch);
		assertThat(service.aggregatedThrough()).isEqualTo(4);
		service.batchAggregated(thirdBatch);
		assertThat(service.aggregatedThrough()).isEqualTo(5);
	}

	/**
	 * GOU-4953: a batch whose aggregation fails, here on the product lookup, moves the position too, and the feeds of its
	 * fragments are known by then. The worker itself runs the batches.
	 */
	@Test
	void theFeedsOfAFailedBatchAreKnownOnceItsPositionIsPassed() {
		when(repository.multiGetForAggregation(any())).thenThrow(new IllegalStateException("Elasticsearch unavailable"))
				.thenReturn(new AggregationLookup(new HashMap<>(), Set.of()));
		Thread worker = new Thread(new DataFragmentAggregationWorker(service, 10, 1, "test"));
		try {
			service.enqueue(fragment("lost.yml | feed", 1_000L));
			service.enqueue(fragment("lost.yml | feed", 2_000L));
			service.enqueue(fragment(null, 3_000L));
			worker.start();
			await().atMost(Duration.ofSeconds(20)).until(() -> service.aggregatedThrough() == 3);
			assertThat(service.lostSince("lost.yml | feed", 2_000L)).isTrue();
			assertThat(service.lostSince("lost.yml | feed", 2_001L)).isFalse();

			service.enqueue(fragment("aggregated.yml | feed", 4_000L));
			await().atMost(Duration.ofSeconds(20)).until(() -> service.aggregatedThrough() == 4);
			assertThat(service.lostSince("aggregated.yml | feed", 0L)).isFalse();
		} finally {
			service.destroy();
			worker.interrupt();
		}
	}

	private static DataFragment fragment(String feedKey, long readAt) {
		DataFragment fragment = new DataFragment();
		fragment.setUrl("https://shop.example/" + readAt);
		fragment.setFeedKey(feedKey);
		fragment.setLastIndexationDate(readAt);
		return fragment;
	}
}
