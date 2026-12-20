package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.StringReader;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.productindex.GlobalReindexService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.RefreshPolicy;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.Refresh;
import co.elastic.clients.elasticsearch.core.ReindexResponse;

/**
 * Clean reindex of the global index (ADR 0026, section 6) on a real Elasticsearch: lean target created by the api,
 * {@code _reindex} from a production-like index with a legacy root object, then the api startup on the lean index
 * after the switch.
 * <p>
 * {@code mvn -Pit verify -pl api -Dit.test=GlobalReindexIT -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false}
 */
@Testcontainers
class GlobalReindexIT {

	@Container
	static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
			DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
			.withEnv("xpack.security.enabled", "false")
			.withEnv("discovery.type", "single-node");

	private static final String OLD = "products-old";

	private static final String NEW = "products-new";

	private static final IndexCoordinates GLOBAL = IndexCoordinates.of(Product.INDEX_ALIAS);

	private static final int PRODUCTS = 12;

	static ElasticsearchClient client;

	static ElasticsearchTemplate operations;

	@BeforeAll
	static void connect() {
		client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(ClientConfiguration.builder()
				.connectedTo(ELASTICSEARCH.getHttpHostAddress()).build()));
		ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
		SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
		mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
		MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
		converter.setConversions(conversions);
		converter.afterPropertiesSet();
		operations = new ElasticsearchTemplate(client, converter);
		operations.setRefreshPolicy(RefreshPolicy.IMMEDIATE);
	}

	@Test
	void leanIndexTakesTheCopyAndStaysLeanAfterTheSwitch() throws Exception {
		// The production index: product-mappings.json, the alias products and a legacy root object (reviewMetadata)
		IndexOperations products = operations.indexOps(Product.class);
		client.indices().create(r -> r.index(OLD).aliases(Product.INDEX_ALIAS, a -> a)
				.settings(s -> s.withJson(new StringReader(products.createSettings().toJson())))
				.mappings(m -> m.withJson(new StringReader(products.createMapping().toJson()))));
		client.indices().putMapping(r -> r.index(OLD).withJson(new StringReader("""
				{"properties": {"reviewMetadata": {"properties": {"locales": {"properties": {"fr": {"properties": {
				  "createdMs": {"type": "long"}, "enoughData": {"type": "boolean"}}}}}}}}}""")));
		for (long id = 1; id <= PRODUCTS; id++) {
			operations.save(product(id, "ECOSCORE_" + id, "WEIGHT_" + id), GLOBAL);
		}
		client.update(u -> u.index(OLD).id("1").doc(Map.of("reviewMetadata", Map.of("locales", Map.of("fr",
				Map.of("enoughData", true))))).refresh(Refresh.True), Map.class);

		GlobalReindexService service = new GlobalReindexService(operations, client, NEW, "best_compression");
		service.createTarget();
		// A second startup keeps what exists
		service.createTarget();
		assertThat(client.indices().getAlias(r -> r.name(ProductIndexWriter.NEXT_GLOBAL_ALIAS)).aliases())
				.containsOnlyKeys(NEW);
		assertThat(client.indices().exists(r -> r.index(ProductIndexWriter.REPLAY_INDEX)).value()).isTrue();
		assertThat(GlobalReindexService.isLean(mapping(NEW))).isTrue();
		assertThat(GlobalReindexService.isLean(mapping(OLD))).isFalse();
		assertThat(client.indices().getSettings(r -> r.index(NEW)).get(NEW).settings().index().codec())
				.isEqualTo("best_compression");

		// The strict root accepts the legacy object, the disabled objects add no field
		ReindexResponse copy = client.reindex(r -> r.source(s -> s.index(OLD)).dest(d -> d.index(NEW))
				.refresh(true));
		assertThat(copy.failures()).isEmpty();
		assertThat(copy.created()).isEqualTo((long) PRODUCTS);
		assertThat(source(NEW, 1)).containsKeys("reviewMetadata", "scores", "attributes");
		long oldFields = ProductIndexMappingRunner.fieldCount(mapping(OLD).get("properties"));
		long newFields = ProductIndexMappingRunner.fieldCount(mapping(NEW).get("properties"));
		assertThat(newFields).isLessThan(oldFields - 2 * PRODUCTS);

		// Switch, then the api startup puts the lean mapping on the lean index instead of failing
		client.indices().updateAliases(r -> r
				.actions(a -> a.remove(x -> x.index(OLD).alias(Product.INDEX_ALIAS)))
				.actions(a -> a.add(x -> x.index(NEW).alias(Product.INDEX_ALIAS)))
				.actions(a -> a.remove(x -> x.index(NEW).alias(ProductIndexWriter.NEXT_GLOBAL_ALIAS))));
		assertThat(new ProductIndexMappingRunner(operations, client, Duration.ofMillis(1)).applyMapping())
				.isEqualTo(Optional.of(ProductIndexMappingRunner.Action.MAPPING_UPDATED));
		assertThat(GlobalReindexService.isLean(mapping(NEW))).isTrue();
		assertThat(ProductIndexMappingRunner.fieldCount(mapping(NEW).get("properties"))).isEqualTo(newFields);
	}

	private static Product product(long id, String scoreKey, String attributeKey) {
		Product product = new Product(id);
		product.getScores().put(scoreKey, new Score(scoreKey, 4.5d));
		product.getAttributes().getIndexed().put(attributeKey, new IndexedAttribute(attributeKey, "12.5"));
		return product;
	}

	private static Map<String, Object> mapping(String index) throws IOException {
		return operations.indexOps(IndexCoordinates.of(index)).getMapping();
	}

	@SuppressWarnings("unchecked")
	private static Map<String, Object> source(String index, long id) throws IOException {
		return client.get(g -> g.index(index).id(String.valueOf(id)), Map.class).source();
	}
}
