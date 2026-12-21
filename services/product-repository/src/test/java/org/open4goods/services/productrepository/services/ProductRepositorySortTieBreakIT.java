package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-1940: sorts a product search on the ImpactScore plus {@link ProductRepository#stableSortTieBreak()} against a
 * real Elasticsearch with the production {@code product-mappings.json}. The former tie-break on {@code id} (mapped
 * without doc values) made every sorted product search fail with a 500.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -am -Dit.test=ProductRepositorySortTieBreakIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ProductRepositorySortTieBreakIT {

    static ElasticsearchOperations operations;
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

        operations.save(List.of(
                product(3_000_000_000_003L, 16.9, true),
                product(3_000_000_000_002L, 13.7, true),
                product(3_000_000_000_001L, 13.7, true),
                product(3_000_000_000_004L, 13.7, false),
                product(3_000_000_000_005L, 15.7, true)),
                IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    private static Product product(long id, double score, boolean withNormalizedGtin) {
        Product p = new Product(id);
        p.setVertical("airconditioner");
        p.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", score)));
        if (withNormalizedGtin) {
            p.getGtinInfos().setNormalizedGtin14(String.format("%014d", id));
        }
        return p;
    }

    private static SearchHits<Product> searchSortedBy(Sort sort) {
        return repository.search(new NativeQueryBuilder()
                .withPageable(PageRequest.of(0, 20, sort))
                .build(), Product.INDEX_ALIAS);
    }

    @Test
    void impactScoreSortWithTieBreakSucceedsAndOrdersTiesByGtin() {
        Sort sort = Sort.by(Sort.Order.desc("scores.ECOSCORE.value")).and(Sort.by(ProductRepository.stableSortTieBreak()));

        List<Long> ids = searchSortedBy(sort).getSearchHits().stream().map(SearchHit::getContent).map(Product::getId).toList();

        // Best score first, then the 13.7 ties by GTIN, the tie without normalized GTIN last.
        assertThat(ids).containsExactly(3_000_000_000_003L, 3_000_000_000_005L, 3_000_000_000_001L,
                3_000_000_000_002L, 3_000_000_000_004L);
    }

    @Test
    void sortingOnTheIdFieldIsRejectedByElasticsearch() {
        // Documents the root cause: "id" is mapped without doc values, Elasticsearch cannot sort on it.
        Sort sort = Sort.by(Sort.Order.desc("scores.ECOSCORE.value")).and(Sort.by(Sort.Order.asc("id")));

        assertThatThrownBy(() -> searchSortedBy(sort)).isInstanceOf(RuntimeException.class)
                .hasStackTraceContaining("search_phase_execution_exception");
    }
}
