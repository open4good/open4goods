package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.json.jackson.Jackson3JsonpMapper;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-3413: the products without vertical holding a matching category of a vertical, whatever the datasource the
 * category is listed under, are found, and only them, against a real Elasticsearch with the production
 * {@code product-mappings.json}. Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -Dit.test=ProductRepositoryUnclassifiedCategoriesIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductRepositoryUnclassifiedCategoriesIT {

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	private static final String ALL = "ELECTROMENAGER | ELECTROMENAGER > FROID > CAVE A VIN | FROID | CAVE A VIN";
	private static final String BOULANGER = "GROS ELECTROMENAGER>CAVE A VIN>CAVE DE SERVICE | CAVE DE SERVICE";

	private static ElasticsearchOperations operations;
	private static ProductRepository repository;

	@BeforeAll
	static void createIndex() {
		ClientConfiguration clientConfiguration = ClientConfiguration.builder()
				.connectedTo(ELASTICSEARCH.getHttpHostAddress())
				.build();
		operations = new ElasticsearchTemplate(ElasticsearchClients.createImperative(
				Rest5Clients.getRest5Client(clientConfiguration), null, new Jackson3JsonpMapper()),
				ElasticsearchTestConverters.springBootConverter());
		operations.indexOps(Product.class).createWithMapping();
		repository = new ProductRepository(operations);
	}

	private static Product product(long id, String vertical, String... categories) {
		Product product = new Product(id);
		product.setVertical(vertical);
		product.setOffersCount(1);
		product.getDatasourceCategories().addAll(List.of(categories));
		return product;
	}

	private static VerticalConfig wineCooler() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("wine-cooler");
		vertical.setMatchingCategories(Map.of("all", Set.of(ALL), "Boulanger", Set.of(BOULANGER)));
		return vertical;
	}

	@Test
	void findsTheProductsWithoutVerticalOfTheMatchingCategoriesOnly() {
		operations.save(List.of(
				product(101, null, ALL),
				product(102, null, "MEUBLE | BUFFET", BOULANGER),
				product(103, null, "ELECTROMENAGER | CAVE-A-VIN"),
				product(104, "wine-cooler", ALL),
				product(105, "refrigerator", ALL, BOULANGER),
				product(106, null)), IndexCoordinates.of(Product.DEFAULT_REPO));
		operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();

		List<Long> ids;
		try (Stream<Product> stream = repository.getUnclassifiedProductsMatchingCategories(wineCooler())) {
			ids = stream.map(Product::getId).toList();
		}

		// A category listed under a datasource matches whatever datasource sent it: the classification decides
		assertThat(ids).containsExactlyInAnyOrder(101L, 102L);
	}

	@Test
	void verticalWithoutMatchingCategoryFindsNothing() {
		VerticalConfig empty = new VerticalConfig();
		empty.setId("empty");

		try (Stream<Product> stream = repository.getUnclassifiedProductsMatchingCategories(empty)) {
			assertThat(stream).isEmpty();
		}
	}
}
