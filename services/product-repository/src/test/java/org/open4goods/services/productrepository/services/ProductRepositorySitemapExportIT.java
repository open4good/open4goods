package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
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

    /**
     * GOU-5820: the rule "is this score current" is written in Java ({@code isCurrentMethodology}), as a query and as a
     * sort script. Each reader is compared with the same table, written by hand, over every configured version, stored
     * version, offer and revision. Version 3 accepts a score of version 2 until the batch, with offers or not, whatever
     * {@code impactscore.score-without-offers-verticals} says (GOU-5967).
     */
    @Test
    void everyReaderOfTheRuleKeepsTheSameScores() {
        // configuration / stored version ("-": none), with offers on a market of the cohort: whatever the revision
        Set<String> currentInCohort = Set.of("1/-", "1/1", "2/2", "3/2", "3/3", "3 two markets/2", "3 two markets/3",
                "3 setting on/2", "3 setting on/3");
        // without: configuration / stored version / stored revision; "real" is the one of the stored version
        Set<String> currentOutOfCohort = Set.of("1/1/real", "2/2/real",
                "3/2/real", "3/2/other", "3/2/none", "3/3/real", "3/3/other", "3/3/none",
                "3 two markets/2/real", "3 two markets/2/other", "3 two markets/2/none",
                "3 two markets/3/real", "3 two markets/3/other", "3 two markets/3/none",
                "3 setting on/2/real", "3 setting on/2/other", "3 setting on/2/none",
                "3 setting on/3/real", "3 setting on/3/other", "3 setting on/3/none");

        Map<String, ImpactScoreConfig> byName = new java.util.LinkedHashMap<>();
        for (String name : List.of("1", "2", "3", "3 two markets", "3 setting on")) {
            ImpactScoreConfig config = new ImpactScoreConfig();
            config.setMethodologyVersion(Character.getNumericValue(name.charAt(0)));
            byName.put(name, config);
        }
        byName.get("3 two markets").setCohortMarkets(Set.of(Market.FR, Market.AT));
        // impactscore.score-without-offers-verticals, which the api alone reads: the same answers as "3"
        byName.get("3 setting on").setScoredWithoutOffers(true);

        Map<String, ImpactScoreConfig> configs = new java.util.HashMap<>();
        List<Product> products = new ArrayList<>();
        Map<Long, String> cases = new java.util.TreeMap<>();
        Set<String> inCohort = new TreeSet<>();
        Set<String> expected = new TreeSet<>();
        byName.forEach((configured, config) -> {
            String vertical = "rule " + configured;
            configs.put(vertical, config);
            for (String stored : List.of("-", "1", "2", "3")) {
                for (String offers : List.of("FR", "AT", "none")) {
                    for (String revision : stored.equals("-") ? List.of("none") : List.of("real", "other", "none")) {
                        Product product = product(1_000L + products.size(), vertical, !offers.equals("none"), 5.0, false);
                        if (offers.equals("AT")) {
                            product.setOffersCount(0);
                            product.setOffersCount(Market.AT, 1);
                        }
                        if (!stored.equals("-")) {
                            scoredWith(product, Integer.parseInt(stored), switch (revision) {
                            case "real" -> byName.get(stored).getMethodologyRevision();
                            case "other" -> "0123abcd";
                            default -> null;
                            });
                        }
                        String name = configured + "/" + stored + "/" + revision + "/" + offers;
                        products.add(product);
                        cases.put(product.getId(), name);
                        boolean scoredByTheBatch = offers.equals("FR")
                                || offers.equals("AT") && configured.equals("3 two markets");
                        if (scoredByTheBatch) {
                            inCohort.add(name);
                        }
                        if (scoredByTheBatch ? currentInCohort.contains(configured + "/" + stored)
                                : currentOutOfCohort.contains(configured + "/" + stored + "/" + revision)) {
                            expected.add(name);
                        }
                    }
                }
            }
        });
        operations.save(products, IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();

        Set<String> page = new TreeSet<>();
        products.stream()
                .filter(p -> ImpactScoreConfig.isCurrentMethodology(configs.get(p.getVertical()), p))
                .forEach(p -> page.add(cases.get(p.getId())));
        assertThat(page).as("the page, the search cards and the sitemap filter").isEqualTo(expected);

        Query ruled = Query.of(q -> q.terms(t -> t.field("vertical").terms(v -> v.value(configs.keySet().stream()
                .map(co.elastic.clients.elasticsearch._types.FieldValue::of).toList()))));
        assertThat(names(cases, ruled, ProductRepository.currentImpactScoreQuery(configs)))
                .as("the filter over several verticals").isEqualTo(expected);

        Set<String> oneByOne = new TreeSet<>();
        Set<String> sitemap = new TreeSet<>();
        configs.forEach((vertical, config) -> {
            Query own = Query.of(q -> q.term(t -> t.field("vertical").value(vertical)));
            oneByOne.addAll(names(cases, own, ProductRepository.currentImpactScoreQuery(config)));
            try (var stream = repository.exportVerticalForSitemap(vertical, Market.FR, config.effectiveMethodologyVersion(),
                    config.requiredRevisionWithoutOffers(), config.getCohortMarkets())) {
                stream.map(p -> cases.get(p.getId())).forEach(sitemap::add);
            }
            // The figures of a vertical only read the products with offers on a market of its cohort
            var stats = repository.impactScoreVerticalStats(vertical, config.effectiveMethodologyVersion(),
                    config.getCohortMarkets());
            List<String> offered = inCohort.stream()
                    .filter(name -> name.startsWith(vertical.substring("rule ".length()) + "/")).toList();
            assertThat(stats.outdatedCount()).as("outdated products of %s", vertical)
                    .isEqualTo(offered.stream().filter(name -> !expected.contains(name)).count());
        });
        assertThat(oneByOne).as("the filter of one vertical").isEqualTo(expected);
        assertThat(sitemap.stream().filter(name -> !name.endsWith("/FR")))
                .as("the French sitemap, which lists every product with an offer in France")
                .containsExactlyInAnyOrderElementsOf(expected.stream().filter(name -> !name.endsWith("/FR")).toList());

        var sorted = new NativeQueryBuilder().withQuery(ruled)
                .withSort(ProductRepository.currentImpactScoreSort(configs))
                .withPageable(PageRequest.of(0, 200)).build();
        Set<String> first = new TreeSet<>();
        operations.search(sorted, Product.class, IndexCoordinates.of(Product.INDEX_ALIAS)).forEach(hit -> {
            if (((Number) hit.getSortValues().getFirst()).intValue() == 0) {
                first.add(cases.get(hit.getContent().getId()));
            }
        });
        assertThat(first).as("the sort key").isEqualTo(expected);
    }

    private static Set<String> names(Map<Long, String> cases, Query scope, Query rule) {
        var query = new NativeQueryBuilder().withQuery(Query.of(q -> q.bool(b -> b.filter(scope).filter(rule))))
                .withPageable(PageRequest.of(0, 200)).build();
        return operations.search(query, Product.class, IndexCoordinates.of(Product.INDEX_ALIAS)).stream()
                .map(hit -> cases.get(hit.getContent().getId())).collect(Collectors.toCollection(TreeSet::new));
    }
}
