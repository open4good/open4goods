package org.open4goods.services.productrepository.workers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.net.ConnectException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.BulkFailureException.FailureDetails;
import org.springframework.data.elasticsearch.UncategorizedElasticsearchException;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.test.util.ReflectionTestUtils;

import co.elastic.clients.transport.TransportException;
import co.elastic.clients.transport.http.TransportHttpClient;

/**
 * Counting of the documents not written by the bulks of the full indexation (GOU-4535, GOU-4852, GOU-4860).
 */
class FullProductIndexationWorkerTest {

	private static final String FIELDS_LIMIT = "Limit of total fields [1500] has been exceeded while adding new fields [3]";

	private final ElasticsearchOperations operations = mock(ElasticsearchOperations.class);

	private final ProductRepository repository = new ProductRepository(operations);

	private final FullProductIndexationWorker worker = new FullProductIndexationWorker(repository, 10, 1, "worker-test");

	@BeforeEach
	void productsIndex() {
		when(operations.getIndexCoordinatesFor(Product.class)).thenReturn(IndexCoordinates.of(Product.DEFAULT_REPO));
		when(operations.getElasticsearchConverter()).thenReturn(ElasticsearchTestConverters.springBootConverter());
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

	/** GOU-5707: a refused document and a lost bulk leave their products unconfirmed. */
	@Test
	void onlyTheProductsElasticsearchWroteAreConfirmed() throws InterruptedException {
		List<Long> confirmed = new ArrayList<>();
		when(operations.bulkIndex(anyList(), any(IndexCoordinates.class)))
				.thenThrow(new BulkFailureException("partial", Map.of("2", new FailureDetails(400, FIELDS_LIMIT))))
				.thenThrow(new UncategorizedElasticsearchException("bulk failed", new ConnectException("refused")))
				.thenReturn(List.of());
		for (long id = 0; id < 3; id++) {
			long first = 10 * id;
			IndexationQueue<ProductWrite> queue = new IndexationQueue<>("full products", 3);
			// The second product is there twice: one refusal stands for both of its writes
			for (long product : new long[] { first + 1, first + 2, first + 2 }) {
				queue.put(ProductWrite.of(new Product(product)), () -> confirmed.add(product));
			}
			ReflectionTestUtils.setField(repository, "fullProductQueue", queue);
			worker.indexNextPage();
			assertThat(queue.settledThrough()).isEqualTo(3);
		}

		assertThat(confirmed).containsExactly(1L, 21L, 22L, 22L);
	}

	/** GOU-5707: the partial updates are confirmed the same way, by their own worker. */
	@Test
	void onlyThePartialUpdatesElasticsearchWroteAreConfirmed() throws InterruptedException {
		List<Long> confirmed = new ArrayList<>();
		doThrow(new BulkFailureException("partial", Map.of("2", new FailureDetails(404, "document missing")))).doThrow(
				new UncategorizedElasticsearchException("bulk failed", new ConnectException("refused"))).doNothing()
				.when(operations).bulkUpdate(anyList(), any(IndexCoordinates.class));
		IndexationQueue<ProductPartialUpdateHolder> queue = new IndexationQueue<>("partial products", 6);
		for (long id = 1; id <= 6; id++) {
			long product = id;
			ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(product, null);
			partial.addChange(ProductPartialUpdateField.LAST_CHANGE, 1L);
			queue.put(partial, () -> confirmed.add(product));
		}
		queue.close();
		ReflectionTestUtils.setField(repository, "partialProductQueue", queue);

		new PartialProductIndexationWorker(repository, 2, 1, "worker-test").run();

		assertThat(confirmed).containsExactly(1L, 5L, 6L);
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

	@ParameterizedTest
	@ValueSource(strings = { "Broken pipe", "Connection reset by peer" })
	void connectionCutOnSeveralProductsIsSentAgainInHalvesInOrder(String message) throws InterruptedException {
		queue(1L, 2L, 3L, 4L, 5L);
		List<String> written = new ArrayList<>();
		when(operations.bulkIndex(anyList(), any(IndexCoordinates.class))).thenAnswer(sent -> {
			List<IndexQuery> queries = sent.getArgument(0);
			if (queries.size() > 2) {
				throw connectionCut(message);
			}
			queries.forEach(query -> written.add(query.getId()));
			return List.of();
		});

		worker.indexNextPage();

		assertThat(written).containsExactly("1", "2", "3", "4", "5");
		assertThat(repository.getFullIndexationRejections().snapshot().total()).isZero();
	}

	/** One product is not declared too large without a 413; 200 products cut at every send stop at the first one. */
	@ParameterizedTest(name = "{0} products: {1} sends")
	@CsvSource({ "1, 1", "200, 8" })
	void connectionAlwaysCutStopsAtOneProductAndCountsTheProducts(int products, int sends) throws InterruptedException {
		queue(LongStream.rangeClosed(1, products).boxed().toArray(Long[]::new));
		when(operations.bulkIndex(anyList(), any(IndexCoordinates.class))).thenThrow(connectionCut("Broken pipe"));

		new FullProductIndexationWorker(repository, 200, 1, "worker-test").indexNextPage();

		verify(operations, times(sends)).bulkIndex(anyList(), any(IndexCoordinates.class));
		IndexationRejections.Snapshot rejections = repository.getFullIndexationRejections().snapshot();
		assertThat(rejections.byCause()).containsExactly(Map.entry("IOException Broken pipe", (long) products));
	}

	/** The error of the template when the server closes the connection while the client sends. */
	private static RuntimeException connectionCut(String message) {
		return new DataAccessResourceFailureException(message, new RuntimeException(message, new IOException(message)));
	}

	private void queue(Long... ids) throws InterruptedException {
		IndexationQueue<ProductWrite> queue = new IndexationQueue<>("full products", ids.length);
		for (Long id : ids) {
			queue.put(ProductWrite.of(new Product(id)));
		}
		ReflectionTestUtils.setField(repository, "fullProductQueue", queue);
	}
}
