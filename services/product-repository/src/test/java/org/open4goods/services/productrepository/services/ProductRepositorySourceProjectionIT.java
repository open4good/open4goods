package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.query.Query;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-2960: the source projections built by {@link ProductRepository#customSourceFilter(String[], String[])} reach
 * Elasticsearch, against a real Elasticsearch with the production {@code product-mappings.json}. Before the fix,
 * {@code fetchSource} was set, so Spring Data sent {@code "_source": true} and every read got the whole product.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -Dit.test=ProductRepositorySourceProjectionIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductRepositorySourceProjectionIT {

    private static final long ID = 3_000_000_000_001L;

    /** Fields of the front-api long tail candidate read ({@code GlobalSearchRelevance.CANDIDATE_SOURCE_FIELDS}). */
    private static final String[] CANDIDATE_FIELDS = { "id", "offerNames", "coverImagePath", "resources.url",
            "attributes.referentielAttributes.BRAND", "price.offers", "offersCount", "vertical",
            "datasourceCategories" };

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;
    static ProductRepository repository;

    @BeforeAll
    static void connect() throws Exception {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        // The converter as Spring Boot builds it: without it, the float[] vectors are not read back.
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        repository = new ProductRepository(operations);
        // Like the production index, created before Elasticsearch 9.1: its vectors stay in _source. A newer index
        // leaves them out of every read (index.mapping.exclude_source_vectors), the projection would prove nothing.
        IndexOperations index = operations.indexOps(Product.class);
        Settings settings = index.createSettings();
        settings.put("index.mapping.exclude_source_vectors", false);
        index.create(settings, index.createMapping());

        operations.save(List.of(completeProduct(ID), completeProduct(ID + 1)), IndexCoordinates.of(Product.DEFAULT_REPO));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();
    }

    /** A product holding the dense vectors, offers, attributes and resources that a partial read must not drop. */
    static Product completeProduct(long id) throws Exception {
        Product product = new Product(id);
        product.setVertical("tv");
        product.getOfferNames().add("Téléviseur OLED 55 pouces " + id);
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "ACME");
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "OLED55");
        product.getDatasourceCategories().add("TV");
        float[] vector = new float[512];
        Arrays.fill(vector, 0.5f);
        product.setEmbedding(vector);
        Resource image = new Resource("https://img.example/" + id + ".jpg");
        image.setResourceType(ResourceType.IMAGE);
        image.setCacheKey("key-" + id);
        ImageInfo imageInfo = new ImageInfo();
        imageInfo.setEmbedding(vector.clone());
        image.setImageInfo(imageInfo);
        product.getResources().add(image);
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName("fnac.com");
        offer.setUrl("https://fnac.example/" + id);
        offer.setOfferName("ACME OLED55");
        offer.setPrice(499.0);
        offer.setCurrency(Currency.EUR);
        offer.setTimeStamp(System.currentTimeMillis());
        product.getPrice().getOffers().add(offer);
        product.setOffersCount(1);
        return product;
    }

    @Test
    void exportAllReadsTheIncludedFieldsOnly() {
        List<Product> products;
        try (Stream<Product> stream = repository.exportAll(new String[] { "id", "vertical" }, 4)) {
            products = stream.toList();
        }

        assertThat(products).hasSize(2).allSatisfy(product -> {
            assertThat(product.getVertical()).isEqualTo("tv");
            assertThat(product.getOfferNames()).isNullOrEmpty();
            assertThat(product.getEmbedding()).isNull();
            assertThat(product.getResources()).isNullOrEmpty();
        });
    }

    @Test
    void withoutVectorsReadsEverythingButTheVectors() throws Exception {
        Product single = repository.getByIdWithoutEmbedding(ID);
        Map<String, Product> multi = repository.multiGetByIdWithoutEmbedding(List.of(ID, ID + 1));

        assertThat(multi).hasSize(2);
        for (Product product : Stream.concat(Stream.of(single), multi.values().stream()).toList()) {
            assertThat(product.getEmbedding()).isNull();
            assertThat(product.getResources()).singleElement().satisfies(resource -> {
                assertThat(resource.getUrl()).startsWith("https://img.example/");
                assertThat(resource.getCacheKey()).startsWith("key-");
                assertThat(resource.getImageInfo() == null ? null : resource.getImageInfo().getEmbedding()).isNull();
            });
            assertThat(product.getOfferNames()).isNotEmpty();
            assertThat(product.brand()).isEqualTo("ACME");
            assertThat(product.getPrice().getOffers()).hasSize(1);
        }
    }

    @Test
    void candidateProjectionReadsTheCandidateFieldsOnly() {
        NativeQuery query = NativeQuery.builder()
                .withQuery(Query.findAll())
                .withSourceFilter(ProductRepository.customSourceFilter(CANDIDATE_FIELDS, null))
                .build();

        List<Product> products = repository.search(query, Product.DEFAULT_REPO).getSearchHits().stream()
                .map(SearchHit::getContent).toList();

        assertThat(products).hasSize(2).allSatisfy(product -> {
            assertThat(product.getOfferNames()).isNotEmpty();
            assertThat(product.getPrice().getOffers()).hasSize(1);
            assertThat(product.getAttributes().getReferentielAttributes()).containsOnlyKeys(ReferentielKey.BRAND);
            assertThat(product.getResources()).singleElement().satisfies(resource -> {
                assertThat(resource.getUrl()).isNotNull();
                assertThat(resource.getCacheKey()).isNull();
                assertThat(resource.getImageInfo()).isNull();
            });
            assertThat(product.getEmbedding()).isNull();
        });
    }

    @Test
    void fullProjectionStillReadsTheVectors() {
        Product product = operations.get(String.valueOf(ID), Product.class, IndexCoordinates.of(Product.DEFAULT_REPO));

        assertThat(product.getEmbedding()).hasSize(512);
        assertThat(product.getResources()).singleElement()
                .satisfies(resource -> assertThat(resource.getImageInfo().getEmbedding()).hasSize(512));
    }
}
