package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.SourceAttribution;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQueryBuilder;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-3302 (P0-5): {@code Product.sourceAttributions} against a real Elasticsearch with the production
 * {@code product-mappings.json}, whose root is {@code "dynamic": "strict"}. The field is stored and read back, its
 * content is not indexed ({@code "dynamic": false}), and an index created before the field gets it by the additive
 * {@code PUT _mapping} the api runs at startup, without reindexing. Run by failsafe (profile {@code it}, PR job
 * "Integration tests"): {@code mvn -Pit verify -pl services/product-repository
 * -Dit.test=ProductRepositorySourceAttributionsIT -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless
 * Docker required).
 */
@Testcontainers
class ProductRepositorySourceAttributionsIT {

    private static final long ID = 3_000_000_000_101L;

    private static final String SOURCE = "fr-indice-durabilite";

    private static final SourceAttribution ATTRIBUTION = new SourceAttribution("3600000000001",
            "https://www.data.gouv.fr/fr/datasets/indice-de-durabilite/", 1_764_460_800_000L, 1_764_547_200_000L,
            "c0ffee");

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

    static Product attributedProduct(long id) {
        Product product = new Product(id);
        product.setVertical("washing-machine");
        product.getDatasourceCodes().put(SOURCE, 1L);
        product.getSourceAttributions().put(SOURCE, ATTRIBUTION);
        product.getSourceAttributions().put("fr-indice-reparabilite",
                new SourceAttribution("42", null, null, 1_764_547_200_000L, "beef"));
        return product;
    }

    @Test
    void storesAndReadsBackTheAttributions() throws Exception {
        repository.forceIndex(attributedProduct(ID));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();

        Product read = repository.getById(ID);

        assertThat(read.getSourceAttributions()).containsOnlyKeys(SOURCE, "fr-indice-reparabilite");
        assertThat(read.getSourceAttributions().get(SOURCE)).isEqualTo(ATTRIBUTION);
        assertThat(read.getSourceAttributions().get("fr-indice-reparabilite").recordUrl()).isNull();
        assertThat(read.getSources()).containsExactly(SOURCE);
    }

    @Test
    @SuppressWarnings("unchecked")
    void doesNotIndexTheAttributionContent() {
        repository.forceIndex(attributedProduct(ID + 1));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();

        Map<String, Object> properties = (Map<String, Object>) operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO))
                .getMapping().get("properties");
        Map<String, Object> mapping = (Map<String, Object>) properties.get("sourceAttributions");
        assertThat(String.valueOf(mapping.get("dynamic"))).isEqualTo("false");
        assertThat(mapping).doesNotContainKey("properties");

        NativeQuery byUrl = NativeQuery.builder()
                .withQuery(q -> q.match(m -> m.field("sourceAttributions." + SOURCE + ".recordUrl")
                        .query(ATTRIBUTION.recordUrl())))
                .build();
        assertThat(operations.count(byUrl, Product.class, IndexCoordinates.of(Product.DEFAULT_REPO))).isZero();
    }

    @Test
    void anIndexCreatedBeforeTheFieldGetsItByAnAdditiveMappingUpdate() {
        IndexCoordinates legacy = IndexCoordinates.of("products-before-gou-3302");
        IndexOperations legacyIndex = operations.indexOps(legacy);
        IndexOperations productIndex = operations.indexOps(Product.class);
        Document mapping = productIndex.createMapping();
        Document before = Document.from(mapping);
        @SuppressWarnings("unchecked")
        Map<String, Object> beforeProperties = new HashMap<>((Map<String, Object>) before.get("properties"));
        beforeProperties.remove("sourceAttributions");
        before.put("properties", beforeProperties);
        legacyIndex.create(productIndex.createSettings(), before);

        // Strict root: the document is rejected while the index does not know the field.
        assertThatThrownBy(() -> operations.save(attributedProduct(ID + 2), legacy)).isInstanceOf(Exception.class);

        // What ProductIndexMappingRunner does at api startup on an existing index.
        assertThat(legacyIndex.putMapping(mapping)).isTrue();
        operations.save(attributedProduct(ID + 2), legacy);
        legacyIndex.refresh();

        Product read = operations.get(String.valueOf(ID + 2), Product.class, legacy);
        assertThat(read.getSourceAttributions().get(SOURCE)).isEqualTo(ATTRIBUTION);
    }

    /** GOU-3859 (P0-12): a document stored before {@code scope} existed reads back unchanged, with the SKU scope. */
    @Test
    @SuppressWarnings("unchecked")
    void anAttributionStoredBeforeTheScopeReadsBackAsSku() throws Exception {
        Document source = operations.getElasticsearchConverter().mapObject(attributedProduct(ID + 3));
        ((Map<String, Object>) source.get("sourceAttributions")).values()
                .forEach(attribution -> ((Map<String, Object>) attribution).remove("scope"));
        assertThat(source.toJson()).doesNotContain("\"scope\"");
        operations.index(new IndexQueryBuilder().withId(String.valueOf(ID + 3)).withSource(source.toJson()).build(),
                IndexCoordinates.of(Product.DEFAULT_REPO));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();

        Product read = repository.getById(ID + 3);

        assertThat(read.getSourceAttributions()).isEqualTo(attributedProduct(ID + 3).getSourceAttributions());
        assertThat(read.getSourceAttributions().values()).extracting(SourceAttribution::scope)
                .containsOnly(SourceAttribution.Scope.SKU);
    }

    @Test
    void aFamilyAttributionRoundTrips() throws Exception {
        SourceAttribution family = new SourceAttribution("EPEAT-1234", null, null, 1_764_547_200_000L, "f00d",
                SourceAttribution.Scope.FAMILY);
        Product product = attributedProduct(ID + 4);
        product.getSourceAttributions().put("epeat", family);
        repository.forceIndex(product);
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();

        Product read = repository.getById(ID + 4);

        assertThat(read.getSourceAttributions().get("epeat")).isEqualTo(family);
        assertThat(read.getSourceAttributions().get(SOURCE).scope()).isEqualTo(SourceAttribution.Scope.SKU);
    }
}
