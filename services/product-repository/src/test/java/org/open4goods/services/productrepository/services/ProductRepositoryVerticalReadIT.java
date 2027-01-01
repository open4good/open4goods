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
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.Query;

/**
 * GOU-3417: the vertical batch loads every product of its vertical, with or without offers, through a point in time
 * read over several pages, against a real Elasticsearch with the production {@code product-settings.json} (10 shards)
 * and {@code product-mappings.json}. The failed shards are covered by {@link CompleteProductReaderTest}.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -am -Dit.test=ProductRepositoryVerticalReadIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ProductRepositoryVerticalReadIT {

    /** More products than two pages of {@link ProductRepository#VERTICAL_READ_PAGE_SIZE}, two thirds without offers. */
    private static final int REFRIGERATORS = 2 * ProductRepository.VERTICAL_READ_PAGE_SIZE + 237;

    private static final long FIRST_ID = 6_000_000_000_000L;

    static ElasticsearchTemplate operations;

    static ProductRepository repository;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        operations = new ElasticsearchTemplate(client, ElasticsearchTestConverters.springBootConverter());
        repository = new ProductRepository(operations);
        operations.indexOps(Product.class).createWithMapping();

        operations.save(LongStream.range(0, REFRIGERATORS + 300).mapToObj(i -> {
            Product p = new Product(FIRST_ID + i);
            p.setVertical(i < REFRIGERATORS ? "refrigerator" : "freezer");
            p.setOffersCount(i % 3 == 0 ? 1 : 0);
            p.getOfferNames().add("Glacière électrique 32 l " + i);
            return p;
        }).toList(), IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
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

    /**
     * GOU-5867: a product written is read in its former version until the next refresh, 80 s in production. The batch
     * that follows an EPREL replay reads the vertical after {@code refreshVertical}, which refreshes its index too.
     */
    @Test
    void aWriteIsReadAfterTheRefreshOfTheVertical() {
        IndexCoordinates verticalIndex = IndexCoordinates.of(ProductIndexWriter.verticalIndex("tumble-drier"));
        operations.execute(client -> client.indices().create(r -> r.index(verticalIndex.getIndexName() + "-1")
                .aliases(verticalIndex.getIndexName(), a -> a)
                .settings(s -> s.refreshInterval(t -> t.time("-1")))));
        ProductRepository repository = new ProductRepository(operations, List.of("tumble-drier"));
        VerticalConfig dryers = vertical("tumble-drier");
        Product product = new Product(FIRST_ID - 1);
        product.setVertical("tumble-drier");
        repository.forceIndex(product);
        try (Stream<Product> stream = repository.getProductsMatchingVerticalId(dryers)) {
            assertThat(stream).isEmpty();
        }

        assertThat(operations.count(Query.findAll(), verticalIndex)).isZero();

        repository.refreshVertical("tumble-drier");

        assertThat(operations.count(Query.findAll(), verticalIndex)).isEqualTo(1);
        try (Stream<Product> stream = repository.getProductsMatchingVerticalId(dryers)) {
            assertThat(stream).extracting(Product::getId).containsExactly(FIRST_ID - 1);
        }
    }

    @Test
    void loadsNothingForAnEmptyVertical() {
        try (Stream<Product> stream = repository.getProductsMatchingVerticalId(vertical("wine-cooler"))) {
            assertThat(stream).isEmpty();
        }
    }
}
