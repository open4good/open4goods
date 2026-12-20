package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.InstanceOfAssertFactories.MAP;

import java.io.IOException;
import java.io.StringReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * ADR 0026, section 4 (lot 1, GOU-4647): on Elasticsearch 9, {@code PUT _mapping} sets {@code dynamic: false} on
 * {@code scores} and {@code attributes.indexed} of an existing products index. A key written afterwards stays in
 * {@code _source} and creates no field; the keys mapped before stay searchable. This is the interim step of lot 5,
 * proven before any production change.
 * <p>
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl api -Dit.test=ProductIndexDynamicMappingIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductIndexDynamicMappingIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    private static final String DYNAMIC_FALSE = """
            {"properties": {"scores": {"type": "object", "dynamic": false},
              "attributes": {"properties": {"indexed": {"type": "object", "dynamic": false}}}}}""";

    static ElasticsearchClient client;
    static ElasticsearchOperations operations;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        // The converter as Spring Boot builds it: BigDecimal and the other store types are simple types.
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
    }

    @AfterEach
    void cleanUp() throws IOException {
        client.indices().delete(r -> r.index(Product.DEFAULT_REPO).ignoreUnavailable(true));
    }

    @Test
    void newKeysStayInSourceWithoutFieldOnceDynamicIsFalse() throws IOException {
        IndexOperations productOperations = operations.indexOps(Product.class);
        productOperations.createWithMapping();
        operations.save(product(1L, "ECOSCORE", "WEIGHT"));
        assertThat(mappedPaths()).contains("scores.ECOSCORE.value", "attributes.indexed.WEIGHT.numericValue");
        long fieldsBefore = fieldCount();

        assertThat(client.indices().putMapping(r -> r.index(Product.DEFAULT_REPO)
                .withJson(new StringReader(DYNAMIC_FALSE))).acknowledged()).isTrue();

        assertThat(productOperations.getMapping()).extractingByKey("properties").asInstanceOf(MAP)
                .extractingByKey("scores").asInstanceOf(MAP).extractingByKey("dynamic").asString()
                .isEqualTo("false");
        operations.save(product(2L, "NEW_SCORE", "NEW_ATTRIBUTE"));
        operations.save(product(3L, "ECOSCORE", "WEIGHT"));
        productOperations.refresh();

        assertThat(fieldCount()).as("no field created").isEqualTo(fieldsBefore);
        assertThat(mappedPaths()).noneMatch(path -> path.contains("NEW_SCORE") || path.contains("NEW_ATTRIBUTE"));
        assertThat(source(2L)).extractingByKey("scores").asInstanceOf(MAP).containsKey("NEW_SCORE");
        assertThat(source(2L)).extractingByKey("attributes").asInstanceOf(MAP).extractingByKey("indexed")
                .asInstanceOf(MAP).containsKey("NEW_ATTRIBUTE");
        assertThat(hits("scores.NEW_SCORE.value")).as("a key without field is not searchable").isZero();
        assertThat(hits("scores.ECOSCORE.value")).as("keys mapped before stay searchable").isEqualTo(2);
        assertThat(hits("attributes.indexed.WEIGHT.numericValue")).isEqualTo(2);

        // product-mappings.json says dynamic: true, and the api puts it at each startup: lot 5 changes the file.
        assertThat(productOperations.putMapping()).isTrue();
        assertThat(productOperations.getMapping()).extractingByKey("properties").asInstanceOf(MAP)
                .extractingByKey("scores").asInstanceOf(MAP).extractingByKey("dynamic").asString()
                .isEqualTo("true");
    }

    private static Product product(long id, String scoreKey, String attributeKey) {
        Product product = new Product(id);
        product.getScores().put(scoreKey, new Score(scoreKey, 4.5d));
        product.getAttributes().getIndexed().put(attributeKey, new IndexedAttribute(attributeKey, "12.5"));
        return product;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> source(long id) throws IOException {
        return client.get(g -> g.index(Product.DEFAULT_REPO).id(String.valueOf(id)), Map.class).source();
    }

    private static long hits(String field) throws IOException {
        return client.search(s -> s.index(Product.DEFAULT_REPO).query(q -> q.exists(e -> e.field(field))), Void.class)
                .hits().total().value();
    }

    private static List<String> mappedPaths() {
        return paths("", operations.indexOps(Product.class).getMapping().get("properties"));
    }

    private static long fieldCount() {
        return mappedPaths().size();
    }

    /** Every mapped object and leaf, as Elasticsearch counts them against the field limit (multi-fields included). */
    private static List<String> paths(String prefix, Object properties) {
        List<String> paths = new ArrayList<>();
        if (properties instanceof Map<?, ?> fields) {
            for (Map.Entry<?, ?> field : fields.entrySet()) {
                String path = prefix + field.getKey();
                paths.add(path);
                Map<?, ?> definition = (Map<?, ?>) field.getValue();
                paths.addAll(paths(path + ".", definition.get("properties")));
                paths.addAll(paths(path + ".", definition.get("fields")));
            }
        }
        return paths;
    }
}
