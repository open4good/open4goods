package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchAggregations;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch._types.aggregations.Aggregation;
import co.elastic.clients.elasticsearch._types.aggregations.StringTermsBucket;
import co.elastic.clients.json.jackson.Jackson3JsonpMapper;

/**
 * GOU-4686: {@code price.datasources} against a real Elasticsearch with the production {@code product-mappings.json}.
 * The datasource names of the current offers are written by a full save (Spring Data converter) and by the partial
 * price update of the aggregation (Jackson), and a {@code terms} aggregation on {@code vertical} gives the number of
 * merchants with an offer per vertical ({@code cardinality}) and the products with an offer of each merchant
 * ({@code terms}): the reading recipe of the quality indicator. Run by failsafe (profile {@code it}, PR job
 * "Integration tests"): {@code mvn -Pit verify -pl services/product-repository
 * -Dit.test=ProductRepositoryOfferDatasourcesIT -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless
 * Docker required).
 */
@Testcontainers
class ProductRepositoryOfferDatasourcesIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    private static final long NOW = 1_766_188_800_000L;

    static ElasticsearchOperations operations;

    @BeforeAll
    static void createIndex() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        operations = new ElasticsearchTemplate(ElasticsearchClients.createImperative(
                Rest5Clients.getRest5Client(clientConfiguration), null, new Jackson3JsonpMapper()),
                ElasticsearchTestConverters.springBootConverter());
        operations.indexOps(Product.class).createWithMapping();
    }

    private static AggregatedPrice offer(String datasource, double price) {
        AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
        offer.setTimeStamp(NOW);
        offer.setDatasourceName(datasource);
        offer.setProductState(ProductCondition.NEW);
        return offer;
    }

    private static AggregatedPrices prices(AggregatedPrice... offers) {
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(new HashSet<>(List.of(offers)));
        prices.refreshDatasources();
        return prices;
    }

    private static Product product(long id, String vertical, AggregatedPrices prices) {
        Product product = new Product(id);
        product.setVertical(vertical);
        product.setLastChange(NOW);
        product.setOffersCount(prices.getOffers().size());
        product.setPrice(prices);
        return product;
    }

    @Test
    void aggregatesMerchantsWithAnOfferPerVertical() {
        IndexCoordinates index = IndexCoordinates.of(Product.INDEX_ALIAS);
        operations.save(product(1L, "tv", prices(offer("darty.com", 499.0), offer("fnac.com", 509.0))), index);
        operations.save(product(2L, "tv", prices(offer("darty.com", 799.0))), index);
        operations.save(product(3L, "laptop", prices(offer("boulanger.com", 999.0))), index);
        // No offer left: no merchant counted
        operations.save(product(4L, "laptop", prices()), index);
        // Saved without offer, then given one by the partial price update of the aggregation
        Product updated = product(5L, "laptop", prices());
        operations.save(updated, index);
        ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(updated.getId());
        partial.addChange(ProductPartialUpdateField.LAST_CHANGE, NOW);
        partial.addChange(ProductPartialUpdateField.PRICE, prices(offer("ldlc.com", 1099.0)));
        partial.addChange(ProductPartialUpdateField.OFFERS_COUNT, 1);
        new ProductRepository(operations).bulkUpdateDocument(List.of(partial));
        operations.indexOps(index).refresh();

        NativeQuery query = NativeQuery.builder()
                .withQuery(q -> q.matchAll(m -> m))
                .withAggregation("verticals", Aggregation.of(a -> a
                        .terms(t -> t.field("vertical"))
                        .aggregations("merchants", m -> m.cardinality(c -> c.field("price.datasources")))
                        .aggregations("productsByMerchant", m -> m.terms(t -> t.field("price.datasources")))))
                .withMaxResults(0)
                .build();
        SearchHits<Product> hits = operations.search(query, Product.class, index);

        List<StringTermsBucket> verticals = ((ElasticsearchAggregations) hits.getAggregations()).get("verticals")
                .aggregation().getAggregate().sterms().buckets().array();
        Map<String, Long> merchants = verticals.stream().collect(Collectors.toMap(b -> b.key().stringValue(),
                b -> b.aggregations().get("merchants").cardinality().value()));
        assertThat(merchants).containsExactlyInAnyOrderEntriesOf(Map.of("tv", 2L, "laptop", 2L));

        Map<String, Map<String, Long>> productsByMerchant = verticals.stream().collect(Collectors.toMap(
                b -> b.key().stringValue(),
                b -> b.aggregations().get("productsByMerchant").sterms().buckets().array().stream()
                        .collect(Collectors.toMap(m -> m.key().stringValue(), StringTermsBucket::docCount))));
        assertThat(productsByMerchant.get("tv")).containsExactlyInAnyOrderEntriesOf(
                Map.of("darty.com", 2L, "fnac.com", 1L));
        assertThat(productsByMerchant.get("laptop")).containsExactlyInAnyOrderEntriesOf(
                Map.of("boulanger.com", 1L, "ldlc.com", 1L));
        assertThat(Set.copyOf(productsByMerchant.keySet())).containsExactlyInAnyOrder("tv", "laptop");
    }
}
