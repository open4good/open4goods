package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.StringReader;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.RefreshPolicy;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.json.jackson.Jackson3JsonpMapper;

/**
 * {@link ProductIndexWriter} on a real Elasticsearch (ADR 0026, section 2): the global index and the vertical aliases
 * {@code products-v-tv}, {@code products-v-smartphones} and {@code products-v-laptop}, the last one on a
 * write-blocked index: full writes, partial updates through {@link ProductRepository} and the reconciliation.
 */
@Testcontainers
class ProductIndexWriterIT {

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	private static final IndexCoordinates GLOBAL = IndexCoordinates.of(Product.DEFAULT_REPO);

	/** The writer does not depend on the generated vertical mapping */
	private static final String VERTICAL_MAPPING = "{\"dynamic\": false, \"properties\": {\"vertical\": {\"type\": \"keyword\"}}}";

	private static ElasticsearchTemplate operations;

	private final IndexationRejections rejections = new IndexationRejections();

	private final ProductIndexWriter writer = new ProductIndexWriter(operations, List.of("tv", "smartphones", "laptop"),
			rejections);

	private static long nextId = 1;

	@BeforeAll
	static void createIndexes() {
		operations = new ElasticsearchTemplate(ElasticsearchClients.createImperative(
				Rest5Clients.getRest5Client(ClientConfiguration.builder()
						.connectedTo(ELASTICSEARCH.getHttpHostAddress()).build()), null, new Jackson3JsonpMapper()),
				ElasticsearchTestConverters.springBootConverter());
		operations.setRefreshPolicy(RefreshPolicy.IMMEDIATE);
		operations.indexOps(Product.class).createWithMapping();
		createVerticalIndex("tv", false);
		createVerticalIndex("smartphones", false);
		createVerticalIndex("laptop", true);
	}

	private static void createVerticalIndex(String vertical, boolean writeBlocked) {
		String alias = ProductIndexWriter.verticalIndex(vertical);
		operations.execute(client -> client.indices().create(r -> r.index(alias + "-1")
				.aliases(alias, a -> a)
				.mappings(m -> m.withJson(new StringReader(VERTICAL_MAPPING)))
				.settings(s -> s.withJson(new StringReader("{\"index.blocks.write\": " + writeBlocked + "}")))));
	}

	private static Product product(String vertical) {
		Product product = new Product(nextId++);
		product.setVertical(vertical);
		return product;
	}

	private static boolean holds(String index, Product product) {
		return operations.get(String.valueOf(product.getId()), Map.class, IndexCoordinates.of(index)) != null;
	}

	@Test
	void changeOfVerticalMovesTheProductBetweenVerticalIndexes() {
		Product product = product("tv");
		writer.index(List.of(product), GLOBAL);
		assertThat(holds("products-v-tv", product)).isTrue();

		// The caller does not tell the previous vertical: the writer reads it from the global index
		Product moved = product("smartphones");
		moved.setId(product.getId());
		writer.index(List.of(moved), GLOBAL);

		assertThat(operations.get(String.valueOf(product.getId()), Product.class, GLOBAL).getVertical())
				.isEqualTo("smartphones");
		assertThat(holds("products-v-smartphones", product)).isTrue();
		assertThat(holds("products-v-tv", product)).isFalse();
		assertThat(rejections.snapshot().total()).isZero();
	}

	@Test
	void productWithoutVerticalIsWrittenToTheGlobalIndexOnly() {
		Product unclassified = product(null);
		Product leaving = product("tv");
		Product unlisted = product("washing-machine");
		writer.index(List.of(leaving), GLOBAL);

		leaving.setVertical(null);
		writer.index(List.of(unclassified, leaving, unlisted), GLOBAL);

		assertThat(holds(Product.DEFAULT_REPO, unclassified)).isTrue();
		assertThat(holds(Product.DEFAULT_REPO, leaving)).isTrue();
		assertThat(holds(Product.DEFAULT_REPO, unlisted)).isTrue();
		assertThat(holds("products-v-tv", leaving)).isFalse();
		assertThat(operations.indexOps(IndexCoordinates.of("products-v-washing-machine")).exists()).isFalse();
		assertThat(rejections.snapshot().total()).isZero();
	}

	@Test
	void itemRefusedByAVerticalIndexIsCountedWithoutFailingTheGlobalWrite() {
		Product laptop = product("laptop");
		Product tv = product("tv");

		writer.index(List.of(laptop, tv), GLOBAL);

		assertThat(holds(Product.DEFAULT_REPO, laptop)).isTrue();
		assertThat(holds(Product.DEFAULT_REPO, tv)).isTrue();
		assertThat(holds("products-v-tv", tv)).isTrue();
		IndexationRejections.Snapshot refused = rejections.snapshot();
		assertThat(refused.total()).isEqualTo(1);
		assertThat(refused.byCause().keySet()).singleElement().asString().startsWith("403 ");
	}

	@Test
	void deleteRemovesTheIdFromTheGlobalAndVerticalIndexes() {
		Product product = product("tv");
		writer.index(List.of(product), GLOBAL);

		writer.delete(product, GLOBAL);

		assertThat(holds(Product.DEFAULT_REPO, product)).isFalse();
		assertThat(holds("products-v-tv", product)).isFalse();
	}

	@Test
	void partialUpdateOfAVerticalProductUpdatesBothIndexes() {
		IndexationConfig config = new IndexationConfig();
		config.setProductWorkers(0);
		config.setPartialProductWorkers(0);
		ProductRepository repository = new ProductRepository(config, operations, List.of("tv"));
		Product tv = product("tv");
		Product notYetInItsIndex = product("tv");
		Product unclassified = product(null);
		repository.getIndexWriter().index(List.of(tv, unclassified), GLOBAL);
		operations.save(notYetInItsIndex, GLOBAL);

		repository.bulkUpdateDocument(List.of(offers(tv, 3), offers(notYetInItsIndex, 4), offers(unclassified, 5)));

		assertThat(offersCount(Product.DEFAULT_REPO, tv)).isEqualTo(3);
		assertThat(offersCount("products-v-tv", tv)).isEqualTo(3);
		assertThat(offersCount(Product.DEFAULT_REPO, notYetInItsIndex)).isEqualTo(4);
		assertThat(holds("products-v-tv", notYetInItsIndex)).as("added by the batch, not by a partial update").isFalse();
		assertThat(offersCount(Product.DEFAULT_REPO, unclassified)).isEqualTo(5);
		assertThat(repository.getFullIndexationRejections().snapshot().total()).isZero();
	}

	@Test
	void reconciliationDeletesTheProductsThatLeftTheVertical() {
		Product kept = product("tv");
		Product moved = product("tv");
		Product deleted = product("tv");
		writer.index(List.of(kept, moved, deleted), GLOBAL);
		// Writes that bypassed the vertical index, as a failed delete would leave it
		moved.setVertical("smartphones");
		operations.save(moved, GLOBAL);
		operations.delete(String.valueOf(deleted.getId()), GLOBAL);

		ProductIndexWriter.Reconciliation result = writer.reconcile("tv", GLOBAL);

		assertThat(result.deleted()).isEqualTo(2);
		assertThat(result.verticalIndex()).isGreaterThanOrEqualTo(3);
		assertThat(result.global()).isGreaterThanOrEqualTo(1);
		assertThat(holds("products-v-tv", kept)).isTrue();
		assertThat(holds("products-v-tv", moved)).isFalse();
		assertThat(holds("products-v-tv", deleted)).isFalse();
		assertThat(writer.reconcile("washing-machine", GLOBAL)).as("no index").isNull();
	}

	private static ProductPartialUpdateHolder offers(Product product, int offersCount) {
		ProductPartialUpdateHolder update = new ProductPartialUpdateHolder(product.getId(), product.getVertical());
		update.addChange(ProductPartialUpdateField.OFFERS_COUNT, offersCount);
		return update;
	}

	private static Object offersCount(String index, Product product) {
		return operations.get(String.valueOf(product.getId()), Map.class, IndexCoordinates.of(index)).get("offersCount");
	}
}
