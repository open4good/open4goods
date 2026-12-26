package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Market;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreConfig;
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
import org.springframework.data.elasticsearch.core.IndexOperations;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-1744, GOU-1882: runs {@link ProductRepository#exportVerticalForSitemap} against a real
 * Elasticsearch with the production {@code product-mappings.json}.
 * Run by failsafe (profile {@code it}, PR job "Integration tests"):
 * {@code mvn -Pit verify -pl services/product-repository -am -Dit.test=ProductRepositorySitemapExportIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ProductRepositorySitemapExportIT {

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

        IndexOperations indexOps = operations.indexOps(Product.class);
        indexOps.createWithMapping();
    }

    private static Product product(long id, String vertical, boolean recentOffer, Double score, boolean excluded) {
        Product p = new Product(id);
        p.setVertical(vertical);
        p.setExcluded(excluded);
        p.setLastChange(recentOffer ? System.currentTimeMillis() : 1_000L);
        p.setOffersCount(recentOffer ? 2 : 0);
        if (score != null) {
            p.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", score)));
        }
        return p;
    }

    private static Product offers(Product product, int offersCount) {
        product.setOffersCount(offersCount);
        return product;
    }

    private static Product scoredWith(Product product, int methodologyVersion) {
        return scoredWith(product, methodologyVersion, "0123abcd");
    }

    private static Product scoredWith(Product product, int methodologyVersion, String methodologyRevision) {
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(methodologyVersion);
        meta.setMethodologyRevision(methodologyRevision);
        meta.setScoredAt(System.currentTimeMillis());
        meta.setStatus(ImpactScoreMeta.Status.RATED.name());
        meta.setRealWeightCoverage(0.8);
        meta.setRealCriteriaCount(4);
        meta.setTotalCriteriaCount(5);
        product.setImpactScoreMeta(meta);
        return product;
    }

    @Test
    void keepsOfferOrScoreProductsOrderedByScoreAndDropsExcludedAndOtherVerticals() {
        operations.save(List.of(
                product(1, "tv", true, 3.0, false),     // offer + score
                product(2, "tv", false, 4.0, false),    // no offer + score (GOU-1744)
                product(3, "tv", true, null, false),    // offer, no score
                product(4, "tv", false, null, false),   // neither: out
                product(5, "tv", true, 5.0, true),      // excluded: out
                product(6, "tv", false, 5.0, true),     // excluded without offer: out
                product(7, "phone", true, 5.0, false), // other vertical: out
                offers(product(12, "tv", false, null, false), 2), // offers without a recent change, no score: out
                offers(product(13, "tv", true, null, false), 0),  // recent change without offers, no score: out
                scoredWith(product(8, "oven", false, 4.0, false), 1), // no offer, V1 score
                scoredWith(product(9, "oven", false, 3.0, false), 2), // no offer, V2 score
                product(10, "oven", false, 2.0, false),               // no offer, legacy score (no version)
                scoredWith(product(11, "oven", true, 1.0, false), 2)), // offer, V2 score
                IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();

        List<Long> ids;
        try (var stream = repository.exportVerticalForSitemap("tv", Market.FR, 1, null, Set.of(Market.FR))) {
            ids = stream.map(Product::getId).collect(Collectors.toList());
        }

        // by score desc (2: 4.0, 1: 3.0), product without score last
        assertThat(ids).containsExactly(2L, 1L, 3L);

        // GOU-1882: without a recent offer, only a score of the current methodology keeps a product listed
        try (var stream = repository.exportVerticalForSitemap("oven", Market.FR, 1, null, Set.of(Market.FR))) {
            ids = stream.map(Product::getId).collect(Collectors.toList());
        }
        assertThat(ids).containsExactly(8L, 10L, 11L);
        try (var stream = repository.exportVerticalForSitemap("oven", Market.FR, 2, null, Set.of(Market.FR))) {
            ids = stream.map(Product::getId).collect(Collectors.toList());
        }
        assertThat(ids).containsExactly(9L, 11L);
    }

    /** GOU-4375: the products sold on the market of the edition; the revision rule reads the markets of the cohort. */
    @Test
    void eachMarketExportsTheProductsOfferedOnIt() {
        Product french = product(31, "washer", true, null, false);
        Product austrian = offers(product(32, "washer", true, null, false), 0);
        austrian.setOffersCount(Market.AT, 1);
        // Scored by an older revision: rescored by the next batch only when its market is in the cohort
        Product austrianScored = offers(scoredWith(product(33, "washer", true, 4.0, false), 2, "0123abcd"), 0);
        austrianScored.setOffersCount(Market.AT, 1);
        operations.save(List.of(french, austrian, austrianScored), IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();

        assertThat(exported(Market.FR, Set.of(Market.FR))).containsExactly(31L);
        assertThat(exported(Market.AT, Set.of(Market.FR))).containsExactly(33L, 32L);
        assertThat(exported(Market.BE, Set.of(Market.FR))).isEmpty();
        assertThat(exported(Market.FR, Set.of(Market.FR, Market.AT))).containsExactly(33L, 31L);
    }

    private static List<Long> exported(Market market, Set<Market> cohort) {
        try (var stream = repository.exportVerticalForSitemap("washer", market, 2, "current", cohort)) {
            return stream.map(Product::getId).toList();
        }
    }

    /**
     * GOU-4734: without offers, only a score of the vertical's current revision of the matrix counts; with offers the
     * next batch rescores the product, so any revision of the current version counts. The sitemap, the single
     * vertical rule and the rule over several verticals (filter and sort of the search) agree.
     */
    @Test
    void withoutOffersOnlyAScoreOfTheCurrentRevisionCounts() {
        ImpactScoreConfig fridge = new ImpactScoreConfig();
        fridge.setMethodologyVersionOverride(2);
        String current = fridge.getMethodologyRevision();
        operations.save(List.of(
                scoredWith(product(21, "fridge", false, 4.0, false), 2, current),     // no offer, current revision
                scoredWith(product(22, "fridge", false, 5.0, false), 2, "0123abcd"),  // no offer, older revision: out
                scoredWith(product(23, "fridge", false, 6.0, false), 2, null),        // no offer, no revision: out
                scoredWith(product(24, "fridge", true, 3.0, false), 2, "0123abcd")),  // offer, older revision
                IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();

        List<Long> ids;
        try (var stream = repository.exportVerticalForSitemap("fridge", Market.FR, 2, current, Set.of(Market.FR))) {
            ids = stream.map(Product::getId).collect(Collectors.toList());
        }
        assertThat(ids).containsExactly(21L, 24L);
        // without the revision rule, every score of the version counts
        try (var stream = repository.exportVerticalForSitemap("fridge", Market.FR, 2, null, Set.of(Market.FR))) {
            ids = stream.map(Product::getId).collect(Collectors.toList());
        }
        assertThat(ids).containsExactly(23L, 22L, 21L, 24L);

        Map<String, ImpactScoreConfig> configs = Map.of("fridge", fridge);
        var fridgeOnly = Query.of(q -> q.term(t -> t.field("vertical").value("fridge")));
        var filtered = new NativeQueryBuilder()
                .withQuery(Query.of(q -> q.bool(b -> b.filter(fridgeOnly)
                        .filter(ProductRepository.currentImpactScoreQuery(configs)))))
                .build();
        assertThat(operations.search(filtered, Product.class, IndexCoordinates.of(Product.INDEX_ALIAS))
                .stream().map(hit -> hit.getContent().getId()).toList()).containsExactlyInAnyOrder(21L, 24L);

        // the current scores first whatever their value, then the stale ones, each group by score descending
        var sorted = new NativeQueryBuilder()
                .withQuery(fridgeOnly)
                .withSort(ProductRepository.currentImpactScoreSort(configs))
                .withPageable(PageRequest.of(0, 10, Sort.by(Sort.Direction.DESC, ProductRepository.IMPACT_SCORE_FIELD)))
                .build();
        assertThat(operations.search(sorted, Product.class, IndexCoordinates.of(Product.INDEX_ALIAS))
                .stream().map(hit -> hit.getContent().getId()).toList()).containsExactly(21L, 24L, 23L, 22L);
    }
}
