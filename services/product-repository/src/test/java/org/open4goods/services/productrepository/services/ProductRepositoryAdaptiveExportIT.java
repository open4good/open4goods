package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.model.product.Product;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-2956: the adaptive export reads every product once through a point in time, {@code _shard_doc} and
 * {@code search_after}, against a real Elasticsearch with the production {@code product-mappings.json}. The halving
 * and the skip are covered by {@link AdaptiveExportReaderTest}.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -Dit.test=ProductRepositoryAdaptiveExportIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductRepositoryAdaptiveExportIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ProductRepository repository;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchOperations operations = new ElasticsearchTemplate(client, ElasticsearchTestConverters.springBootConverter());
        repository = new ProductRepository(operations);
        operations.indexOps(Product.class).createWithMapping();

        operations.save(LongStream.rangeClosed(1, 23).mapToObj(id -> {
            Product p = new Product(3_000_000_000_000L + id);
            p.setVertical(id % 3 == 0 ? "tv" : "washing-machine");
            p.getOfferNames().add("Product " + id);
            return p;
        }).toList(), ProductRepository.CURRENT_INDEX);
        operations.indexOps(ProductRepository.CURRENT_INDEX).refresh();
    }

    @Test
    void readsEveryProductOnceInPagesSmallerThanTheIndex() {
        ExportReadReport report = new ExportReadReport();
        List<Product> products;
        try (Stream<Product> stream = repository.exportAllAdaptive(new String[] { "id", "vertical" }, 4, report)) {
            products = stream.toList();
        }

        assertThat(products).extracting(Product::getId)
                .containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(1, 23)
                        .mapToObj(id -> 3_000_000_000_000L + id).toList());
        // The projection applies (GOU-2956: customSourceFilter sends "_source": true): offerNames is not read
        assertThat(products).allSatisfy(p -> assertThat(p.getOfferNames()).isNullOrEmpty());
        assertThat(report.pageReductions()).isZero();
        assertThat(report.skippedProducts()).isZero();
    }

    @Test
    void readsTheProductsOfTheVerticalsOnly() {
        List<Long> ids;
        try (Stream<Product> stream = repository.exportAllInVerticalsAdaptive(Set.of("tv"), new String[] { "id" }, 3,
                new ExportReadReport())) {
            ids = stream.map(Product::getId).toList();
        }

        assertThat(ids).containsExactlyInAnyOrderElementsOf(LongStream.rangeClosed(1, 23).filter(id -> id % 3 == 0)
                .mapToObj(id -> 3_000_000_000_000L + id).toList());
    }
}
