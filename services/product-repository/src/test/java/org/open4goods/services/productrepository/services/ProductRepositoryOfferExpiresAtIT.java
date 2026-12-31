package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ScoreRange;
import org.open4goods.model.vertical.SubsetCriteriaOperator;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.Criteria;
import org.springframework.data.elasticsearch.core.query.CriteriaQuery;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-5705: an offer stays valid past the 2 days while its {@code expiresAt} is in the future. Against a real
 * Elasticsearch with the production {@code product-mappings.json}: a product seen 5 days ago, not written since, is
 * counted and exported for the sitemap with a future {@code expiresAt}, and absent with a past one or none. Every
 * read built on {@link ProductRepository#getRecentPriceQuery()} is run here (GOU-5794). Run by
 * failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl services/product-repository -am -Dit.test=ProductRepositoryOfferExpiresAtIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class ProductRepositoryOfferExpiresAtIT {

    private static final long NOW = System.currentTimeMillis();
    private static final long FIVE_DAYS_AGO = NOW - Duration.ofDays(5).toMillis();

    /** Seen 5 days ago, expires in 3 days: alive. */
    private static final long FUTURE = 1;
    /** Seen 5 days ago, expired an hour ago: dead. */
    private static final long PAST = 2;
    /** Seen 5 days ago, no expiresAt: dead, as before GOU-5705. */
    private static final long NONE = 3;
    /** Seen now: alive, as before GOU-5705. */
    private static final long RECENT = 4;
    /** Offered in Austria only, seen 5 days ago, expires in 3 days: alive on the Austrian market. */
    private static final long AUSTRIAN_FUTURE = 5;
    /** Without vertical, same offers as {@link #FUTURE}, {@link #PAST}, {@link #NONE} and {@link #RECENT}. */
    private static final long UNCLASSIFIED_FUTURE = 11;
    private static final long UNCLASSIFIED_PAST = 12;
    private static final long UNCLASSIFIED_NONE = 13;
    private static final long UNCLASSIFIED_RECENT = 14;
    /** Without vertical, seen now, without any offer: never counted. */
    private static final long UNCLASSIFIED_WITHOUT_OFFER = 15;

    /** Not the ImpactScore, which would list the dead products in the sitemap. */
    private static final String SCORE = "REPAIRABILITY_INDEX";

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

        Product austrian = product(AUSTRIAN_FUTURE, FIVE_DAYS_AGO, null);
        austrian.setOffersCount(0);
        austrian.setPrice(new AggregatedPrices());
        AggregatedPrice austrianOffer = offer(FIVE_DAYS_AGO, NOW + Duration.ofDays(3).toMillis());
        austrianOffer.setMarket(Market.AT);
        AggregatedPrices at = austrian.getPrice().forMarketToUpdate(Market.AT);
        at.getOffers().add(austrianOffer);
        at.setMinPrice(austrianOffer);
        austrian.setOffersCount(Market.AT, 1);

        Product withoutOffer = unclassified(UNCLASSIFIED_WITHOUT_OFFER, NOW, null);
        withoutOffer.setPrice(new AggregatedPrices());
        withoutOffer.setOffersCount(0);

        // The dead products hold the extreme scores and the nearest embeddings: a lost filter shows in every read
        operations.save(List.of(
                scored(product(FUTURE, FIVE_DAYS_AGO, NOW + Duration.ofDays(3).toMillis()), 3.0),
                scored(product(PAST, FIVE_DAYS_AGO, NOW - Duration.ofHours(1).toMillis()), 1.0),
                scored(product(NONE, FIVE_DAYS_AGO, null), 5.0),
                scored(product(RECENT, NOW, null), 4.0),
                austrian,
                unclassified(UNCLASSIFIED_FUTURE, FIVE_DAYS_AGO, NOW + Duration.ofDays(3).toMillis()),
                unclassified(UNCLASSIFIED_PAST, FIVE_DAYS_AGO, NOW - Duration.ofHours(1).toMillis()),
                unclassified(UNCLASSIFIED_NONE, FIVE_DAYS_AGO, null),
                unclassified(UNCLASSIFIED_RECENT, NOW, null),
                withoutOffer), IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    /** A product in the vertical {@code tv} whose single offer was seen, and the product written, at {@code seenAt}. */
    private static Product product(long id, long seenAt, Long expiresAt) {
        Product product = new Product(id);
        product.setVertical("tv");
        product.setExcluded(false);
        product.setLastChange(seenAt);
        AggregatedPrice offer = offer(seenAt, expiresAt);
        product.getPrice().getOffers().add(offer);
        product.getPrice().setMinPrice(offer);
        product.setOffersCount(1);
        return product;
    }

    private static Product unclassified(long id, long seenAt, Long expiresAt) {
        Product product = product(id, seenAt, expiresAt);
        product.setVertical(null);
        product.setEmbedding(embedding(id));
        return product;
    }

    private static Product scored(Product product, double score) {
        product.setScores(Map.of(SCORE, new Score(SCORE, score)));
        product.setEmbedding(embedding(product.getId()));
        return product;
    }

    /** Along the first axis for a dead product or one without offer, away from it for a live one. */
    private static float[] embedding(long id) {
        float[] vector = new float[512];
        vector[0] = 1f;
        vector[1] = Set.of(FUTURE, RECENT, UNCLASSIFIED_FUTURE, UNCLASSIFIED_RECENT).contains(id) ? 1f : 0f;
        return vector;
    }

    private static AggregatedPrice offer(long seenAt, Long expiresAt) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName("darty.com");
        offer.setUrl("https://darty.com/offer");
        offer.setPrice(499.0);
        offer.setCurrency(Currency.EUR);
        offer.setProductState(ProductCondition.NEW);
        offer.setTimeStamp(seenAt);
        offer.setExpiresAt(expiresAt);
        return offer;
    }

    @Test
    void indexesTheExpiresAtOfTheBestOffer() {
        Product stored = operations.get(String.valueOf(FUTURE), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS));
        assertThat(stored.getPrice().getMinPrice().getExpiresAt()).isGreaterThan(NOW);
        assertThat(operations.get(String.valueOf(NONE), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS))
                .getPrice().getMinPrice().getExpiresAt()).isNull();
    }

    @Test
    void countsTheProductsKeptByAFutureExpiresAt() {
        // getRecentPriceQuery() then an AND: the OR on expiresAt stays grouped
        assertThat(repository.countMainIndexHavingVertical("tv")).isEqualTo(2L);
        List<Long> recent = operations.search(new CriteriaQuery(repository.getRecentPriceQuery()
                .and(new Criteria("vertical").is("tv"))), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS))
                .stream().map(hit -> hit.getContent().getId()).toList();
        assertThat(recent).containsExactlyInAnyOrder(FUTURE, RECENT);
    }

    @Test
    void countsTheLiveProductsWithoutVertical() {
        // UNCLASSIFIED_FUTURE and UNCLASSIFIED_RECENT, no product of tv
        assertThat(repository.countMainIndexWithoutVertical()).isEqualTo(2L);
    }

    @Test
    void countsAndRangesTheScoresOfTheLiveProducts() {
        // Scores of the live products: 3 (FUTURE) and 4 (RECENT); of the dead ones: 1 and 5
        assertThat(repository.countMainIndexHavingScoreWithFilters(SCORE, "tv")).isEqualTo(2L);
        assertThat(repository.countMainIndexHavingScoreThreshold(SCORE, "tv", SubsetCriteriaOperator.LOWER_THAN, 3.5))
                .isEqualTo(1L);
        assertThat(repository.countMainIndexHavingScoreThreshold(SCORE, "tv", SubsetCriteriaOperator.GREATER_THAN, 3.5))
                .isEqualTo(1L);
        assertThat(repository.getScoreRange(SCORE, "tv", 100)).isEqualTo(new ScoreRange(3.0, 4.0));
    }

    @Test
    void exportsTheLiveProductsOfAVertical() {
        VerticalConfig tv = new VerticalConfig();
        tv.setId("tv");
        assertThat(ids(repository.exportVerticalWithValidDate(tv, false))).containsExactlyInAnyOrder(FUTURE, RECENT);
        assertThat(ids(repository.exportVerticalWithValidDate(tv, true))).containsExactlyInAnyOrder(FUTURE, RECENT);
        assertThat(ids(repository.exportVerticalWithOffersCountGreater(tv, 1))).containsExactlyInAnyOrder(FUTURE, RECENT);
        assertThat(ids(repository.exportVerticalWithOffersCountGreater(tv, 2))).isEmpty();
    }

    @Test
    void searchesByEmbeddingAmongTheLiveProducts() {
        float[] nearestToTheDeadProducts = new float[512];
        nearestToTheDeadProducts[0] = 1f;
        assertThat(repository.knnSearchByEmbedding(nearestToTheDeadProducts,
                co.elastic.clients.elasticsearch._types.query_dsl.Query.of(q -> q.term(t -> t.field("vertical").value("tv"))), 10)
                .stream().map(hit -> hit.getContent().getId())).containsExactlyInAnyOrder(FUTURE, RECENT);
        assertThat(repository.knnSearchByEmbedding(nearestToTheDeadProducts, null, 10)
                .stream().map(hit -> hit.getContent().getId()))
                .containsExactlyInAnyOrder(FUTURE, RECENT, UNCLASSIFIED_FUTURE, UNCLASSIFIED_RECENT);
    }

    @Test
    void exportsForTheSitemapTheProductsKeptByAFutureExpiresAt() {
        assertThat(sitemap(Market.FR)).containsExactlyInAnyOrder(FUTURE, RECENT);
        assertThat(sitemap(Market.AT)).containsExactly(AUSTRIAN_FUTURE);
    }

    @Test
    void aliveQueryReadsTheExpiresAtOfEachMarket() {
        long expiration = repository.expirationClause();
        assertThat(alive(ProductRepository.aliveQuery(expiration, NOW, List.of(Market.FR))))
                .containsExactlyInAnyOrder(FUTURE, RECENT);
        assertThat(alive(ProductRepository.aliveQuery(expiration, NOW, List.of(Market.FR, Market.AT))))
                .containsExactlyInAnyOrder(FUTURE, RECENT, AUSTRIAN_FUTURE);
        // An hour before the past expiresAt, that product was alive too
        long hourAndMinuteAgo = NOW - Duration.ofMinutes(61).toMillis();
        assertThat(alive(ProductRepository.aliveQuery(expiration, hourAndMinuteAgo, List.of(Market.FR))))
                .containsExactlyInAnyOrder(FUTURE, PAST, RECENT);
    }

    private static List<Long> sitemap(Market market) {
        try (var stream = repository.exportVerticalForSitemap("tv", market, 1, null, Set.of(market))) {
            return stream.map(Product::getId).toList();
        }
    }

    private static List<Long> ids(Stream<Product> products) {
        try (products) {
            return products.map(Product::getId).toList();
        }
    }

    /** The products of {@code tv} matching the query. */
    private static List<Long> alive(co.elastic.clients.elasticsearch._types.query_dsl.Query query) {
        return operations.search(new org.springframework.data.elasticsearch.client.elc.NativeQueryBuilder()
                .withQuery(q -> q.bool(b -> b.filter(query).filter(f -> f.term(t -> t.field("vertical").value("tv")))))
                .build(), Product.class, IndexCoordinates.of(Product.INDEX_ALIAS))
                .stream().map(hit -> hit.getContent().getId()).toList();
    }
}
