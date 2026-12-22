package org.open4goods.services.productrepository.workers;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringReader;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.RefreshPolicy;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.testcontainers.elasticsearch.ElasticsearchContainer;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import co.elastic.clients.transport.TransportOptions;
import co.elastic.clients.transport.rest5_client.Rest5ClientOptions;
import co.elastic.clients.transport.rest5_client.low_level.HttpAsyncResponseConsumerFactory.BasicAsyncResponseConsumerFactory;
import co.elastic.clients.transport.rest5_client.low_level.RequestOptions;

/**
 * GOU-4852, GOU-4860: no product is lost when a bulk is above {@code http.max_content_length} or a lookup above the response
 * buffer of the client, 100 MB each in production. Its own container, not the one of the JVM: the limit is a static
 * setting of the node, lowered to 1 MB here. The client buffer is lowered to 512 KB for the lookups.
 */
class ElasticsearchSizeLimitsIT {

	private static final int KB = 1024;

	private static final String TV_INDEX = ProductIndexWriter.verticalIndex("tv");

	private static final ElasticsearchContainer CONTAINER = new ElasticsearchContainer(SharedElasticsearchContainer.IMAGE)
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node")
			.withEnv("http.max_content_length", "1mb")
			.withStartupTimeout(Duration.ofMinutes(4));

	private static ElasticsearchTemplate operations;

	private static long nextId = 1;

	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

	private final Logger logger = (Logger) LoggerFactory.getLogger(ProductIndexWriter.class);

	@BeforeAll
	static void createIndexes() {
		CONTAINER.start();
		operations = template(null);
		operations.setRefreshPolicy(RefreshPolicy.IMMEDIATE);
		operations.indexOps(Product.class).createWithMapping();
		operations.execute(client -> client.indices().create(r -> r.index(TV_INDEX + "-1").aliases(TV_INDEX, a -> a)
				.mappings(m -> m.withJson(new StringReader("{\"dynamic\": false}")))));
	}

	@AfterAll
	static void stopContainer() {
		CONTAINER.stop();
	}

	private static ElasticsearchTemplate template(TransportOptions options) {
		return new ElasticsearchTemplate(ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(
				ClientConfiguration.builder().connectedTo(CONTAINER.getHttpHostAddress()).build()), options,
				new Jackson3JsonpMapper()), ElasticsearchTestConverters.springBootConverter());
	}

	@BeforeEach
	void captureLogs() {
		logs.start();
		logger.addAppender(logs);
	}

	@AfterEach
	void releaseLogs() {
		logger.detachAppender(logs);
	}

	/** Far above the limit, Elasticsearch cuts the connection before the client reads the 413 (GOU-4860). */
	@ParameterizedTest(name = "vertical index: {0}, products of {1} KB, the heaviest of {2} KB")
	@CsvSource({ "false, 80, 300", "true, 80, 300", "false, 400, 450", "true, 400, 450" })
	void bulkAboveTheLimitIsWrittenInHalvesInOrder(boolean verticalIndex, int size, int heaviestSize)
			throws InterruptedException {
		List<Product> products = new ArrayList<>();
		for (int i = 0; i < 20; i++) {
			products.add(product(size * KB));
		}
		Product heaviest = product(heaviestSize * KB);
		products.add(12, heaviest);
		// The first product again at the end: its last version is in the other half
		Product first = products.getFirst();
		first.setOffersCount(1);
		Product last = product(size * KB);
		last.setId(first.getId());
		last.setOffersCount(2);
		products.add(last);
		ProductRepository repository = repository(operations, verticalIndex);

		index(repository, products);

		assertThat(products).allSatisfy(product -> assertWritten(product, verticalIndex));
		for (String index : verticalIndex ? List.of(Product.INDEX_ALIAS, TV_INDEX) : List.of(Product.INDEX_ALIAS)) {
			assertThat(operations.get(String.valueOf(first.getId()), Map.class, IndexCoordinates.of(index)))
					.containsEntry("offersCount", 2);
		}
		assertThat(repository.getFullIndexationRejections().snapshot().total()).isZero();
		assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
				.anyMatch(message -> message.startsWith("Bulk of 22 products (")
						&& message.contains("heaviest products: [" + heaviest.getId() + " ("));
	}

	@ParameterizedTest(name = "vertical index: {0}")
	@ValueSource(booleans = { false, true })
	void productAboveTheLimitAloneIsCountedAndNamed(boolean verticalIndex) throws InterruptedException {
		// Just above the limit with all its copies: the client has sent it all when Elasticsearch answers the 413
		Product tooLarge = product((verticalIndex ? 515 : 1030) * KB);
		List<Product> others = List.of(product(KB), product(KB), product(KB), product(KB));
		List<Product> products = new ArrayList<>(others);
		products.add(1, tooLarge);
		ProductRepository repository = repository(operations, verticalIndex);

		index(repository, products);

		assertThat(others).allSatisfy(product -> assertWritten(product, verticalIndex));
		assertThat(holds(Product.INDEX_ALIAS, tooLarge)).isFalse();
		IndexationRejections.Snapshot rejections = repository.getFullIndexationRejections().snapshot();
		assertThat(rejections.total()).isEqualTo(1);
		assertThat(rejections.byCause()).containsOnlyKeys("413 product alone above http.max_content_length");
		assertThat(logs.list).extracting(ILoggingEvent::getFormattedMessage)
				.anyMatch(message -> message.startsWith("Product " + tooLarge.getId() + " not written: alone"));
	}

	@Test
	void lookupAboveTheResponseBufferIsReadInHalves() throws InterruptedException {
		List<Product> readable = new ArrayList<>();
		for (int i = 0; i < 10; i++) {
			readable.add(product(100 * KB));
		}
		Product tooLarge = product(700 * KB);
		List<Product> products = new ArrayList<>(readable);
		products.add(3, tooLarge);
		index(repository(operations, false), products);
		long absent = nextId++;
		List<Long> ids = new ArrayList<>(products.stream().map(Product::getId).toList());
		ids.add(absent);
		RequestOptions buffer = RequestOptions.DEFAULT.toBuilder()
				.setHttpAsyncResponseConsumerFactory(new BasicAsyncResponseConsumerFactory(512 * KB)).build();

		AggregationLookup lookup = repository(template(new Rest5ClientOptions(buffer, false)), false)
				.multiGetForAggregation(ids);

		assertThat(lookup.found()).containsOnlyKeys(readable.stream().map(Product::getId).toList());
		assertThat(lookup.failedIds()).as("may exist: never created again").containsExactly(tooLarge.getId());
	}

	private static ProductRepository repository(ElasticsearchTemplate template, boolean verticalIndex) {
		IndexationConfig config = new IndexationConfig();
		config.setProductWorkers(0);
		config.setPartialProductWorkers(0);
		return new ProductRepository(config, template, verticalIndex ? List.of("tv") : List.of());
	}

	/** Writes the products in one page of the full indexation worker. */
	private static void index(ProductRepository repository, List<Product> products) throws InterruptedException {
		repository.addToFullindexationQueue(products);
		new FullProductIndexationWorker(repository, 200, 1, "worker-test").indexNextPage();
	}

	/** A product of the vertical {@code tv} whose document is a little above {@code size} bytes. */
	private static Product product(int size) {
		Product product = new Product(nextId++);
		product.setVertical("tv");
		product.getDescriptionsByDatasource().put("shop", "x".repeat(size));
		return product;
	}

	private static void assertWritten(Product product, boolean verticalIndex) {
		assertThat(holds(Product.INDEX_ALIAS, product)).isTrue();
		assertThat(holds(TV_INDEX, product)).isEqualTo(verticalIndex);
	}

	private static boolean holds(String index, Product product) {
		return operations.exists(String.valueOf(product.getId()), IndexCoordinates.of(index));
	}
}
