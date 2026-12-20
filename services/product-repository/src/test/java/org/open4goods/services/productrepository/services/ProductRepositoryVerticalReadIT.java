package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.stream.LongStream;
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

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-3417: the vertical batch loads every product of its vertical, with or without offers, through a point in time
 * read over several pages, against a real Elasticsearch with the production {@code product-settings.json} (10 shards)
 * and {@code product-mappings.json}. The failed shards are covered by {@link CompleteProductReaderTest}.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -Dit.test=ProductRepositoryVerticalReadIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductRepositoryVerticalReadIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    /** More products than two pages of {@link ProductRepository#VERTICAL_READ_PAGE_SIZE}, two thirds without offers. */
    private static final int REFRIGERATORS = 2 * ProductRepository.VERTICAL_READ_PAGE_SIZE + 237;

    private static final long FIRST_ID = 6_000_000_000_000L;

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

        operations.save(LongStream.range(0, REFRIGERATORS + 300).mapToObj(i -> {
            Product p = new Product(FIRST_ID + i);
            p.setVertical(i < REFRIGERATORS ? "refrigerator" : "freezer");
            p.setOffersCount(i % 3 == 0 ? 1 : 0);
            p.getOfferNames().add("Glacière électrique 32 l " + i);
            return p;
        }).toList(), IndexCoordinates.of(Product.DEFAULT_REPO));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();
    }

    private static VerticalConfig vertical(String id) {
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId(id);
        return vertical;
    }

    @Test
    void loadsEveryProductOfTheVerticalWithOrWithoutOffers() {
        List<Product> products;
        try (Stream<Product> stream = repository.getProductsMatchingVerticalId(vertical("refrigerator"))) {
            products = stream.toList();
        }

        assertThat(repository.countItemsByVertical("refrigerator")).isEqualTo(REFRIGERATORS);
        assertThat(products).extracting(Product::getId).containsExactlyInAnyOrderElementsOf(
                LongStream.range(0, REFRIGERATORS).mapToObj(i -> FIRST_ID + i).toList());
        assertThat(products).filteredOn(p -> p.getOffersCount() == 0).hasSize(REFRIGERATORS - (REFRIGERATORS + 2) / 3);
        // Complete products: the classification reads the offer names
        assertThat(products).allSatisfy(p -> assertThat(p.getOfferNames()).isNotEmpty());
    }

    @Test
    void loadsNothingForAnEmptyVertical() {
        try (Stream<Product> stream = repository.getProductsMatchingVerticalId(vertical("wine-cooler"))) {
            assertThat(stream).isEmpty();
        }
    }
}
