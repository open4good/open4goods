package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.AggType;
import org.open4goods.nudgerfrontapi.dto.search.AggregationResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-4588: a product rated with another methodology than its vertical's current one (the page shows it as not
 * rated) goes after all the rated products in every ImpactScore sort, and enters no ImpactScore filter nor
 * aggregation, against a real Elasticsearch with the production product mapping. A vertical still in version 1 keeps
 * its legacy scores (no version) and its version 1 scores. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl front-api -am -Dit.test=SearchServiceImpactScoreMethodologyIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class SearchServiceImpactScoreMethodologyIT {

    private static final String SCORE_FIELD = "scores.ECOSCORE.value";

    /** TV, version 2: current scores A (12) and B (8). */
    private static final long A = 3_000_000_200_001L;
    private static final long B = 3_000_000_200_002L;
    /** TV, version 2: stale scores S (19, recorded version 1) and T (18, no recorded version), never rated N. */
    private static final long S = 3_000_000_200_003L;
    private static final long T = 3_000_000_200_004L;
    private static final long N = 3_000_000_200_005L;
    /** TV, version 2: stale score L (3, recorded version 1), lower than every current score. */
    private static final long L = 3_000_000_200_006L;
    /** Fridge, version 1: legacy score F1 (10, no version) and version 1 score F2 (14); F3 (20) is version 2. */
    private static final long F1 = 3_000_000_200_011L;
    private static final long F2 = 3_000_000_200_012L;
    private static final long F3 = 3_000_000_200_013L;
    private static final long F0 = 3_000_000_200_014L;

    /** Oven, version 2, two reserved places: O3 and O4 hold them, O5 has no rank, O6 is stale. */
    private static final long O1 = 3_000_000_200_021L;
    private static final long O2 = 3_000_000_200_022L;
    private static final long O3 = 3_000_000_200_023L;
    private static final long O4 = 3_000_000_200_024L;
    private static final long O5 = 3_000_000_200_025L;
    private static final long O6 = 3_000_000_200_026L;

    static ElasticsearchOperations operations;

    private VerticalConfig tv;
    private VerticalConfig oven;

    private SearchService searchService;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(Product.class).createWithMapping();

        long now = System.currentTimeMillis();
        List<Product> products = new ArrayList<>();
        products.add(methodology(product(A, "tv", 12.0, now), 2));
        products.add(methodology(product(B, "tv", 8.0, now), 2));
        products.add(methodology(product(S, "tv", 19.0, now), 1));
        products.add(product(T, "tv", 18.0, now));
        products.add(product(N, "tv", null, now));
        products.add(methodology(product(L, "tv", 3.0, now), 1));
        products.add(product(F1, "fridge", 10.0, now));
        products.add(methodology(product(F2, "fridge", 14.0, now), 1));
        products.add(methodology(product(F3, "fridge", 20.0, now), 2));
        products.add(product(F0, "fridge", null, now));
        products.add(ranked(methodology(product(O3, "oven", 10.0, now), 2), 1));
        products.add(ranked(methodology(product(O4, "oven", 6.0, now), 2), 2));
        products.add(ranked(methodology(product(O1, "oven", 18.0, now), 2), 3));
        products.add(ranked(methodology(product(O2, "oven", 7.0, now), 2), 4));
        products.add(methodology(product(O5, "oven", 13.0, now), 2));
        products.add(methodology(product(O6, "oven", 19.0, now), 1));
        operations.save(products, IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    @BeforeEach
    void setUp() throws Exception {
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        tv = vertical("tv", true);
        oven = vertical("oven", true);
        VerticalConfig fridge = vertical("fridge", false);
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(tv, fridge, oven));
        when(verticalsConfigService.getConfigById("tv")).thenReturn(tv);
        when(verticalsConfigService.getConfigById("fridge")).thenReturn(fridge);
        when(verticalsConfigService.getConfigById("oven")).thenReturn(oven);
        searchService = new SearchService(new ProductRepository(operations), verticalsConfigService,
                mock(ProductMappingService.class), mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
    }

    @Test
    void v2VerticalDescending_staleScoresComeAfterAllRatedProducts() {
        // S (19) and T (18) hold the highest values of the vertical but are not rated with version 2
        assertThat(ids("tv", Sort.Direction.DESC, null)).containsExactly(A, B, S, T, L, N);
    }

    @Test
    void v2VerticalAscending_staleScoresStillComeAfterAllRatedProducts() {
        // L (3) is below every current score: only the first sort key keeps it after A and B
        assertThat(ids("tv", Sort.Direction.ASC, null)).containsExactly(B, A, L, T, S, N);
    }

    @Test
    void v1VerticalKeepsItsLegacyAndVersion1ScoresRated() {
        // F3 (20) is a version 2 score in a vertical still in version 1: not rated
        assertThat(ids("fridge", Sort.Direction.DESC, null)).containsExactly(F2, F1, F3, F0);
    }

    /** GOU-5820: tv moves to version 3, its batch has not run; the version 1 scores stay stale. */
    @Test
    void aVerticalMovedToVersion3KeepsItsVersion2ScoresRatedUntilItsBatch() {
        tv.getImpactScoreConfig().setMethodologyVersionOverride(3);

        assertThat(ids("tv", Sort.Direction.DESC, null)).containsExactly(A, B, S, T, L, N);
        assertThat(ids("tv", Sort.Direction.ASC, null)).containsExactly(B, A, L, T, S, N);
        assertThat(ids("tv", Sort.Direction.DESC, minScore(0))).containsExactly(A, B);
        // The other verticals keep their rule in the same request: F3 (version 2) stays stale in version 1
        FilterRequestDto verticals = new FilterRequestDto(List.of(new Filter("vertical", FilterOperator.term,
                List.of("tv", "fridge"), null, null, null, null)), List.of());
        assertThat(ids(null, Sort.Direction.DESC, verticals).subList(0, 7)).containsExactly(F2, A, F1, B, F3, S, T);
    }

    @Test
    void reservedPlacesComeFirstThenTheScoreOrder() {
        reservePlaces(oven);

        // Holders O3 (rank 1) and O4 (rank 2), then the scores: O1, O5 without rank, O2; the stale score O6 last
        assertThat(ids("oven", Sort.Direction.DESC, null)).containsExactly(O3, O4, O1, O5, O2, O6);
        // A filter keeps the order and gives no new place
        assertThat(ids("oven", Sort.Direction.DESC, minScore(9))).containsExactly(O3, O1, O5);
        // The other orders are those of the scores
        assertThat(ids("oven", Sort.Direction.ASC, null)).containsExactly(O4, O2, O3, O5, O1, O6);
    }

    @Test
    void placesAreNotReservedWhenTheRuleIsOff() {
        assertThat(ids("oven", Sort.Direction.DESC, null)).containsExactly(O1, O5, O3, O2, O4, O6);
    }

    @Test
    void aVerticalRankedBeforeTheRuleKeepsTheScoreOrder() {
        // tv: rule on, no rank written by a batch that knows it
        reservePlaces(tv);
        assertThat(ids("tv", Sort.Direction.DESC, null)).containsExactly(A, B, S, T, L, N);
    }

    @Test
    void severalVerticals_keepTheOrderOfTheScores() {
        reservePlaces(oven);
        FilterRequestDto verticals = new FilterRequestDto(List.of(new Filter("vertical", FilterOperator.term,
                List.of("tv", "oven"), null, null, null, null)), List.of());

        // O1 18, O5 13, A 12, O3 10, B 8, O2 7, O4 6: a place in one vertical does not compare with another vertical
        assertThat(ids(null, Sort.Direction.DESC, verticals).subList(0, 7)).containsExactly(O1, O5, A, O3, B, O2, O4);
    }

    @Test
    void severalVerticals_eachProductIsJudgedByItsOwnVertical() {
        FilterRequestDto verticals = new FilterRequestDto(List.of(new Filter("vertical", FilterOperator.term,
                List.of("tv", "fridge"), null, null, null, null)), List.of());

        // current scores by value (F2 14, A 12, F1 10, B 8), then the others by value (F3 20, S 19, T 18, then unrated)
        List<Long> ids = ids(null, Sort.Direction.DESC, verticals);
        assertThat(ids.subList(0, 7)).containsExactly(F2, A, F1, B, F3, S, T);
        assertThat(ids.get(7)).isEqualTo(L);
        assertThat(ids.subList(8, 10)).containsExactlyInAnyOrder(N, F0);
    }

    @Test
    void minimumImpactScoreFilterKeepsOnlyCurrentScores() {
        assertThat(ids("tv", Sort.Direction.DESC, minScore(10))).containsExactly(A);
        assertThat(ids("fridge", Sort.Direction.DESC, minScore(10))).containsExactly(F2, F1);
        assertThat(ids("tv", Sort.Direction.DESC, minScore(0))).containsExactly(A, B);
    }

    @Test
    void impactScoreHistogramLeavesOutStaleScores_andCountsThemAsNotRated() {
        AggregationRequestDto aggs = new AggregationRequestDto(
                List.of(new Agg("impact", SCORE_FIELD, AggType.range, 0.0, 20.0, null, 2.0)));

        AggregationResponseDto impact = searchService.search(PageRequest.of(0, 10), "tv", null, aggs, null, Market.FR)
                .aggregations().getFirst();

        assertThat(impact.buckets()).filteredOn(bucket -> !bucket.missing()).extracting(bucket -> bucket.key())
                .containsExactly("8.0", "12.0");
        assertThat(impact.buckets()).filteredOn(bucket -> !bucket.missing()).extracting(bucket -> bucket.count())
                .containsExactly(1L, 1L);
        assertThat(impact.min()).isEqualTo(8.0);
        assertThat(impact.max()).isEqualTo(12.0);
        // S, T, L (stale) and N (never rated)
        assertThat(impact.buckets()).filteredOn(bucket -> bucket.missing()).extracting(bucket -> bucket.count())
                .containsExactly(4L);
    }

    private List<Long> ids(String verticalId, Sort.Direction direction, FilterRequestDto filters) {
        Sort sort = Sort.by(new Sort.Order(direction, SCORE_FIELD));
        return searchService.search(PageRequest.of(0, 20, sort), verticalId, null, null, filters, Market.FR).hits()
                .getSearchHits().stream().map(SearchHit::getContent).map(Product::getId).toList();
    }

    private static FilterRequestDto minScore(double min) {
        return new FilterRequestDto(List.of(new Filter(SCORE_FIELD, FilterOperator.range, null, min, null, null, null)),
                List.of());
    }

    private static VerticalConfig vertical(String id, boolean version2) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setEnabled(true);
        if (version2) {
            config.getImpactScoreConfig().setMethodologyVersionOverride(2);
        }
        return config;
    }

    private static void reservePlaces(VerticalConfig vertical) {
        ImpactScoreReservedPlaces reserved = new ImpactScoreReservedPlaces();
        reserved.setPlaces(2);
        reserved.setMinRealWeightCoverage(0.8);
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setReservedPlaces(reserved);
        vertical.getImpactScoreConfig().setV2(v2);
        vertical.getImpactScoreConfig().setReservedPlacesEnabled(true);
    }

    /** Rank among four ranked products, two of them holding a reserved place, as the batch writes it. */
    private static Product ranked(Product product, int position) {
        EcoScoreRanking ranking = new EcoScoreRanking();
        ranking.setGlobalCount(4);
        ranking.setGlobalPosition(position);
        ranking.setReservedCount(2L);
        product.setRanking(ranking);
        product.ecoscore().setRanking(4 - position);
        return product;
    }

    private static Product methodology(Product product, int methodologyVersion) {
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(methodologyVersion);
        product.setImpactScoreMeta(meta);
        return product;
    }

    private static Product product(long id, String vertical, Double impactScore, long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = new Product(id);
        product.setVertical(vertical);
        product.setExcluded(false);
        product.setLastChange(now);
        product.setOfferNames(Set.of("offer " + id));
        if (impactScore != null) {
            product.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, impactScore));
        }
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        prices.getOffers().add(OfferFreshnessServiceTest.offer("darty", 529.0, ProductCondition.NEW, fresh));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        product.setPrice(prices);
        product.setOffersCount(2);
        return product;
    }
}
