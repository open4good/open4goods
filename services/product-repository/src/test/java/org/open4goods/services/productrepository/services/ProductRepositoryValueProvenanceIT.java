package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.matrix.SourceConfidence;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-3941: {@code attributes.indexed.<KEY>.provenance} against a real Elasticsearch with the production
 * {@code product-mappings.json}. The provenance is stored and read back, never typed by dynamic mapping (template
 * {@code disable_indexed_provenance}: an {@code enabled: false} object), a document written before it reads back
 * without it, and an index created before the template gets it by the additive {@code PUT _mapping} the api runs at
 * startup, without reindexing. Run by failsafe (profile {@code it}): {@code mvn -Pit verify -pl
 * services/product-repository -Dit.test=ProductRepositoryValueProvenanceIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductRepositoryValueProvenanceIT {

    private static final long ID = 3_000_000_000_201L;

    private static final long ICECAT_CALL = 1_764_547_200_000L;

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;
    static ProductRepository repository;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        repository = new ProductRepository(operations);

        IndexOperations index = operations.indexOps(Product.class);
        index.create(index.createSettings(), index.createMapping());
    }

    static ValueProvenance icecatProvenance() {
        return new ValueProvenance("ICECAT", "icecat.biz", "Weight", 94, ICECAT_CALL, SourceConfidence.MEDIUM);
    }

    static Product weighedProduct(long id, ValueProvenance provenance) {
        Product product = new Product(id);
        product.setVertical("laptop");
        IndexedAttribute weight = new IndexedAttribute("WEIGHT", "1.4");
        weight.setProvenance(provenance);
        product.getAttributes().getIndexed().put("WEIGHT", weight);
        return product;
    }

    @Test
    void storesAndReadsBackTheProvenance() throws Exception {
        repository.forceIndex(weighedProduct(ID, icecatProvenance()));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();

        IndexedAttribute read = repository.getById(ID).getAttributes().getIndexed().get("WEIGHT");

        assertThat(read.getNumericValue()).isEqualTo(1.4);
        assertThat(read.getProvenance()).isEqualTo(icecatProvenance());
        assertNotTypedByDynamicMapping(provenanceMapping(IndexCoordinates.of(Product.DEFAULT_REPO)));
    }

    @Test
    void aDocumentWrittenBeforeTheProvenanceReadsBackWithoutIt() throws Exception {
        repository.forceIndex(weighedProduct(ID + 1, null));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();

        IndexedAttribute read = repository.getById(ID + 1).getAttributes().getIndexed().get("WEIGHT");

        assertThat(read.getValue()).isEqualTo("1.4");
        assertThat(read.getProvenance()).isNull();
    }

    @Test
    void anIndexCreatedBeforeTheTemplateGetsItByAnAdditiveMappingUpdate() {
        IndexCoordinates legacy = IndexCoordinates.of("products-before-gou-3941");
        IndexOperations legacyIndex = operations.indexOps(legacy);
        IndexOperations productIndex = operations.indexOps(Product.class);
        Document mapping = productIndex.createMapping();
        Document before = Document.from(mapping);
        @SuppressWarnings("unchecked")
        List<Map<String, Object>> templates = (List<Map<String, Object>>) before.get("dynamic_templates");
        before.put("dynamic_templates",
                templates.stream().filter(t -> !t.containsKey("disable_indexed_provenance")).toList());
        legacyIndex.create(productIndex.createSettings(), before);
        // A product indexed before the release: attributes.indexed.WEIGHT exists, without provenance.
        operations.save(weighedProduct(ID + 2, null), legacy);

        // What ProductIndexMappingRunner does at api startup on an existing index.
        assertThat(legacyIndex.putMapping(mapping)).isTrue();
        operations.save(weighedProduct(ID + 3, icecatProvenance()), legacy);
        legacyIndex.refresh();

        assertThat(operations.get(String.valueOf(ID + 3), Product.class, legacy).getAttributes().getIndexed()
                .get("WEIGHT").getProvenance()).isEqualTo(icecatProvenance());
        assertThat(operations.get(String.valueOf(ID + 2), Product.class, legacy).getAttributes().getIndexed()
                .get("WEIGHT").getProvenance()).isNull();
        assertNotTypedByDynamicMapping(provenanceMapping(legacy));
    }

    private static void assertNotTypedByDynamicMapping(Map<String, Object> provenance) {
        assertThat(String.valueOf(provenance.get("enabled"))).isEqualTo("false");
        assertThat(provenance).doesNotContainKey("properties");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> provenanceMapping(IndexCoordinates index) {
        Map<String, Object> properties = (Map<String, Object>) operations.indexOps(index).getMapping().get("properties");
        Map<String, Object> attributes = (Map<String, Object>) ((Map<String, Object>) properties.get("attributes"))
                .get("properties");
        Map<String, Object> indexed = (Map<String, Object>) ((Map<String, Object>) attributes.get("indexed"))
                .get("properties");
        Map<String, Object> weight = (Map<String, Object>) ((Map<String, Object>) indexed.get("WEIGHT"))
                .get("properties");
        return (Map<String, Object>) weight.get("provenance");
    }
}
