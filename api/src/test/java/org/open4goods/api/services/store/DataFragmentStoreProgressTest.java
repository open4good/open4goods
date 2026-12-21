package org.open4goods.api.services.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.DatasourceOfferActivityService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;

/**
 * GOU-4803: the aggregation progress of the fragment queue, in queue order. A position is passed once every fragment
 * before it has been aggregated, whatever the order in which the workers end their batches.
 */
class DataFragmentStoreProgressTest {

	private DataFragmentStoreService service;

	@BeforeEach
	void setUp() {
		IndexationConfig indexationConfig = new IndexationConfig();
		indexationConfig.setDataFragmentworkers(0);
		service = new DataFragmentStoreService(mock(StandardiserService.class), mock(AggregationFacadeService.class),
				mock(ProductRepository.class), new BarcodeValidationService(), indexationConfig,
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
}
