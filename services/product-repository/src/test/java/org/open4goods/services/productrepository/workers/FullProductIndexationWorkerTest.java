package org.open4goods.services.productrepository.workers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.ConnectException;
import java.util.Map;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.BulkFailureException.FailureDetails;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.test.util.ReflectionTestUtils;

import co.elastic.clients.transport.TransportException;
import co.elastic.clients.transport.http.TransportHttpClient;

/**
 * Counting of the documents not written by the bulks of the full indexation (GOU-4535, GOU-4852).
 */
class FullProductIndexationWorkerTest {

	private static final String FIELDS_LIMIT = "Limit of total fields [1500] has been exceeded while adding new fields [3]";

	private final ElasticsearchOperations operations = mock(ElasticsearchOperations.class);

	private final ProductRepository repository = new ProductRepository(operations);

	private final FullProductIndexationWorker worker = new FullProductIndexationWorker(repository, 10, 1, "worker-test");

	@BeforeEach
	void productsIndex() {
		when(operations.getIndexCoordinatesFor(Product.class)).thenReturn(IndexCoordinates.of(Product.DEFAULT_REPO));
	}

	@Test
	void partialBulkFailureCountsTheRefusedDocumentsByCause() throws InterruptedException {
		queue(1L, 2L, 3L, 4L);
		// Elasticsearch writes 1 and refuses 2, 3 (fields limit) and 4 (mapping conflict) of the same bulk
		when(operations.bulkIndex(anyList(), any(IndexCoordinates.class))).thenThrow(new BulkFailureException(
				"Bulk operation has failures", Map.of(
						"2", new FailureDetails(400, FIELDS_LIMIT),
						"3", new FailureDetails(400, FIELDS_LIMIT),
						"4", new FailureDetails(400, "failed to parse field [price.minPrice.price] of type [double] "
								+ "in document with id '4'. Preview of field's value: 'abc'"))));

		worker.indexNextPage();

		IndexationRejections.Snapshot rejections = repository.getFullIndexationRejections().snapshot();
		assertThat(rejections.total()).isEqualTo(3);
		assertThat(rejections.byCause()).containsExactly(
				Map.entry("400 " + FIELDS_LIMIT, 2L),
				Map.entry("400 failed to parse field [price.minPrice.price] of type [double] in document with i…", 1L));
		// The rejections of a period are the difference of two snapshots
		assertThat(rejections.since(IndexationRejections.Snapshot.NONE)).isEqualTo(rejections);
		assertThat(rejections.since(rejections).total()).isZero();
		assertThat(rejections.since(rejections).byCause()).isEmpty();
	}

	@Test
	void bulkWithoutErrorCountsNothing() throws InterruptedException {
		queue(1L, 2L);

		worker.indexNextPage();

		verify(operations).bulkIndex(anyList(), any(IndexCoordinates.class));
		assertThat(repository.getFullIndexationRejections().snapshot().total()).isZero();
		assertThat(repository.getFullIndexationRejections().snapshot().byCause()).isEmpty();
	}

	@ParameterizedTest
	@MethodSource("failuresOfAWholeBulk")
	void failureOfTheWholeBulkIsNotSplitAndCountsItsProducts(IOException error, String cause) throws InterruptedException {
		queue(1L, 2L, 3L);
		when(operations.bulkIndex(anyList(), any(IndexCoordinates.class)))
				.thenThrow(new UncategorizedElasticsearchException("bulk failed", error));

		worker.indexNextPage();

		verify(operations, times(1)).bulkIndex(anyList(), any(IndexCoordinates.class));
		IndexationRejections.Snapshot rejections = repository.getFullIndexationRejections().snapshot();
		assertThat(rejections.total()).isEqualTo(3);
		assertThat(rejections.byCause()).containsExactly(Map.entry(cause, 3L));
	}

	static Stream<Arguments> failuresOfAWholeBulk() {
		TransportHttpClient.Response response = mock(TransportHttpClient.Response.class);
		when(response.statusCode()).thenReturn(500);
		TransportException serverError = new TransportException(response, "server error", "es/bulk");
		return Stream.of(
				Arguments.of(serverError, "TransportException " + serverError.getMessage()),
				Arguments.of(new ConnectException("Connection refused"), "ConnectException Connection refused"));
	}

	private void queue(Long... ids) {
		LinkedBlockingQueue<Product> queue = new LinkedBlockingQueue<>();
		for (Long id : ids) {
			queue.add(new Product(id));
		}
		ReflectionTestUtils.setField(repository, "fullProductQueue", queue);
	}
}
