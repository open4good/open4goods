package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Function;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.brand.service.BrandRecallService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.BrandBucket;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.BrandScore;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.VerticalBrandScores;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.elasticsearch.core.SearchHits;

/**
 * Ranking rules of {@link BrandScoreService} (threshold, rank, ties, merge of the values resolving to the same brand,
 * vertical without rated product), its per-vertical cache, its scheduled refresh and the cache-only read of the product
 * page link (GOU-4661). The aggregation itself is checked against a real
 * Elasticsearch by {@code BrandScoreServiceIT}.
 */
class BrandScoreServiceTest {

    private BrandService brandService;
    private Function<String, String> canonicalNames;
    private SearchService searchService;
    private VerticalsConfigService verticals;
    private BrandsProperties properties;

    @BeforeEach
    void setUp() throws Exception {
        brandService = brandService();
        canonicalNames = raw -> {
            String name = brandService.resolve(raw).getBrandName();
            return name == null || name.isBlank() ? null : name;
        };
    }

    @Test
    void brandBelowTheThresholdHasNoScoreNorRank_butKeepsItsProductCount() {
        VerticalBrandScores scores = BrandScoreService.rank("tv", 9, 9 * 12.0, List.of(
                bucket("SAMSUNG", 5, 12.0),
                bucket("SONY", 4, 12.0)), canonicalNames);

        assertThat(scores.rankedBrandCount()).isEqualTo(1);
        assertThat(scores.brands()).containsExactly(
                new BrandScore("SAMSUNG", 5, 12.0, 1, List.of("SAMSUNG")),
                new BrandScore("SONY", 4, null, null, List.of("SONY")));
    }

    @Test
    void ranksByDecreasingMean_andGivesTheMeanOfEveryRatedProductOfTheVertical() {
        VerticalBrandScores scores = BrandScoreService.rank("tv", 23, 6 * 10.0 + 5 * 14.0 + 10 * 12.0 + 2 * 20.0,
                List.of(
                        bucket("LG", 6, 10.0),
                        bucket("SAMSUNG", 5, 14.0),
                        bucket("TCL", 10, 12.0),
                        bucket("OUKITEL", 2, 20.0)),
                canonicalNames);

        assertThat(scores.brands()).extracting(BrandScore::brandName, BrandScore::rank)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("SAMSUNG", 1),
                        org.assertj.core.groups.Tuple.tuple("TCL", 2),
                        org.assertj.core.groups.Tuple.tuple("LG", 3),
                        org.assertj.core.groups.Tuple.tuple("OUKITEL", null));
        // the brand below the threshold counts in the mean of the vertical: (60 + 70 + 120 + 40) / 23
        assertThat(scores.verticalAverage()).isEqualTo(12.61);
        assertThat(scores.ratedProductCount()).isEqualTo(23);
    }

    @Test
    void equalMeansShareTheirRank_andTheNextRankIsSkipped() {
        VerticalBrandScores scores = BrandScoreService.rank("oven", 26, 0, List.of(
                bucket("BOSCH", 5, 15.0),
                bucket("BEKO", 6, 13.0),
                bucket("BRANDT", 5, 13.0),
                bucket("CANDY", 5, 11.0),
                bucket("HAIER", 5, 12.996)), canonicalNames);

        // 12.996 rounds to 13.00: it ties with the two brands at 13
        assertThat(scores.brands()).extracting(BrandScore::brandName, BrandScore::rank, BrandScore::average)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("BOSCH", 1, 15.0),
                        org.assertj.core.groups.Tuple.tuple("BEKO", 2, 13.0),
                        org.assertj.core.groups.Tuple.tuple("BRANDT", 2, 13.0),
                        org.assertj.core.groups.Tuple.tuple("HAIER", 2, 13.0),
                        org.assertj.core.groups.Tuple.tuple("CANDY", 5, 11.0));
        assertThat(scores.rankedBrandCount()).isEqualTo(5);
    }

    @Test
    void valuesResolvingToTheSameBrandMerge_withAMeanWeightedByTheirProducts() {
        VerticalBrandScores scores = BrandScoreService.rank("dishwasher", 13, 0, List.of(
                bucket("Miele", 3, 16.0),
                bucket("MIELE", 2, 11.0),
                bucket("HOTPOINT/ARISTON", 3, 10.0),
                bucket("Hotpoint", 4, 12.0),
                bucket("Proline", 1, 8.0)), canonicalNames);

        // Miele: 3 + 2 products, (3 * 16 + 2 * 11) / 5 = 14, and no longer below the threshold
        // Hotpoint: the referential's synonym merges with the canonical name, (30 + 48) / 7 = 11.14
        // Each brand keeps its raw values, sorted, for the filter of the category page (GOU-3501)
        assertThat(scores.brands()).containsExactly(
                new BrandScore("MIELE", 5, 14.0, 1, List.of("MIELE", "Miele")),
                new BrandScore("HOTPOINT", 7, 11.14, 2, List.of("HOTPOINT/ARISTON", "Hotpoint")),
                new BrandScore("PROLINE", 1, null, null, List.of("Proline")));
        assertThat(scores.brand("HOTPOINT")).isPresent();
        assertThat(scores.brand("HOTPOINT/ARISTON")).isEmpty();
    }

    @Test
    void blankBrandValuesAreLeftOutOfTheBrands_butNotOutOfTheVertical() {
        VerticalBrandScores scores = BrandScoreService.rank("tv", 6, 6 * 10.0, List.of(
                bucket(" ", 6, 10.0)), canonicalNames);

        assertThat(scores.brands()).isEmpty();
        assertThat(scores.verticalAverage()).isEqualTo(10.0);
    }

    @Test
    void verticalWithoutRatedProductHasNoBrandAndNoMean() {
        VerticalBrandScores scores = BrandScoreService.rank("air-conditioner", 0, 0, List.of(), canonicalNames);

        assertThat(scores.brands()).isEmpty();
        assertThat(scores.rankedBrandCount()).isZero();
        assertThat(scores.ratedProductCount()).isZero();
        assertThat(scores.verticalAverage()).isNull();
    }

    @Test
    void scoresAreCachedPerVerticalUntilTheTtl_andAnUnknownVerticalIsEmpty() {
        ProductRepository repository = mock(ProductRepository.class);
        @SuppressWarnings("unchecked")
        SearchHits<org.open4goods.model.product.Product> hits = mock(SearchHits.class);
        when(repository.searchVertical(any(), any())).thenReturn(hits);
        AtomicLong nanos = new AtomicLong();
        BrandScoreService service = service(repository, nanos);

        assertThat(service.scores("tv")).hasValueSatisfying(s -> assertThat(s.verticalAverage()).isNull());
        service.scores("tv");
        nanos.addAndGet(Duration.ofHours(2).toNanos());
        service.scores("tv");
        verify(repository, times(1)).searchVertical(any(), any());

        service.scores("oven");
        verify(repository, times(2)).searchVertical(any(), any());

        nanos.addAndGet(Duration.ofHours(2).toNanos());
        service.scores("tv");
        verify(repository, times(3)).searchVertical(any(), any());

        assertThat(service.scores("unknown")).isEmpty();
        assertThat(service.scores(null)).isEmpty();
        verify(repository, times(3)).searchVertical(any(), any());
    }

    @Test
    void aFailedAggregationIsNotCached() {
        ProductRepository repository = mock(ProductRepository.class);
        @SuppressWarnings("unchecked")
        SearchHits<org.open4goods.model.product.Product> hits = mock(SearchHits.class);
        when(repository.searchVertical(any(), any())).thenThrow(new IllegalStateException("es down")).thenReturn(hits);
        BrandScoreService service = service(repository, new AtomicLong());

        assertThatThrownBy(() -> service.scores("tv")).isInstanceOf(IllegalStateException.class);
        assertThat(service.scores("tv")).isPresent();
        verify(repository, times(2)).searchVertical(any(), any());
    }

    @Test
    void cachedScores_readsTheCacheOnly_andNeverComputes() {
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.searchVertical(any(), any())).thenReturn(hits());
        AtomicLong nanos = new AtomicLong();
        BrandScoreService service = service(repository, nanos);
        properties.setEnabled(true);

        // Cold cache: no aggregation, no slug on the product page.
        assertThat(service.cachedScores("tv")).isEmpty();
        assertThat(brandPageService(service).servedSlug("HOTPOINT")).isEmpty();
        verifyNoInteractions(repository, searchService);

        VerticalBrandScores scores = service.scores("tv").orElseThrow();
        assertThat(service.cachedScores("tv")).containsSame(scores);
        assertThat(service.cachedScores("unknown")).isEmpty();

        // Expired: the product page reads nothing and does not recompute.
        nanos.addAndGet(Duration.ofHours(4).toNanos());
        assertThat(service.cachedScores("tv")).isEmpty();
        verify(repository, times(1)).searchVertical(any(), any());
    }

    @Test
    void refresh_fillsTheCache_andKeepsTheLastGoodScoresWhenAnAggregationFails() {
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.searchVertical(any(), any())).thenReturn(hits())
                .thenThrow(new IllegalStateException("es down"));
        BrandScoreService service = service(repository, new AtomicLong());
        properties.setEnabled(true);

        service.refreshEnabledVerticals();
        VerticalBrandScores scores = service.cachedScores("tv").orElseThrow();

        service.refreshEnabledVerticals();
        assertThat(service.cachedScores("tv")).containsSame(scores);
        verify(repository, times(2)).searchVertical(any(), any());
    }

    @Test
    void failedWarmUp_productPageDoesNotRetryTheAggregation() {
        ProductRepository repository = mock(ProductRepository.class);
        when(repository.searchVertical(any(), any())).thenThrow(new IllegalStateException("es down"));
        BrandScoreService service = service(repository, new AtomicLong());
        properties.setEnabled(true);
        BrandPageService pages = brandPageService(service);

        service.refreshEnabledVerticals();
        for (int i = 0; i < 3; i++) {
            assertThat(pages.servedSlug("HOTPOINT")).isEmpty();
        }
        verify(repository, times(1)).searchVertical(any(), any());
    }

    @Test
    void refresh_disabledFlag_runsNoAggregation() {
        ProductRepository repository = mock(ProductRepository.class);
        BrandScoreService service = service(repository, new AtomicLong());

        service.refreshEnabledVerticals();

        verifyNoInteractions(repository, searchService);
        assertThat(service.cachedScores("tv")).isEmpty();
    }

    @SuppressWarnings("unchecked")
    private static SearchHits<org.open4goods.model.product.Product> hits() {
        return mock(SearchHits.class);
    }

    private BrandPageService brandPageService(BrandScoreService service) {
        return new BrandPageService(service, brandService, verticals, mock(BrandRecallService.class), properties,
                mock(ImpactScoreBrandSourceService.class), Clock.systemUTC());
    }

    private BrandScoreService service(ProductRepository repository, AtomicLong nanos) {
        verticals = mock(VerticalsConfigService.class);
        when(verticals.getConfigById("tv")).thenReturn(vertical("tv"));
        when(verticals.getConfigById("oven")).thenReturn(vertical("oven"));
        when(verticals.getConfigsWithoutDefault(true)).thenReturn(List.of(vertical("tv")));
        searchService = mock(SearchService.class);
        properties = new BrandsProperties();
        properties.setScoreCacheTtl(Duration.ofHours(3));
        return new BrandScoreService(searchService, repository, brandService, verticals, properties, nanos::get);
    }

    private static VerticalConfig vertical(String id) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        return config;
    }

    private static BrandBucket bucket(String key, long count, double mean) {
        return new BrandBucket(key, count, count * mean);
    }

    /**
     * A referential knowing Hotpoint with its {@code HOTPOINT/ARISTON} synonym; Miele and Proline are unknown, as on
     * 03/12/2026, and resolve to their normalised name.
     */
    static BrandService brandService() throws Exception {
        String referential = """
                {
                  "version": 3,
                  "updatedAt": "2026-12-03",
                  "brands": [
                    {
                      "canonicalName": "HOTPOINT",
                      "normalizedName": "HOTPOINT",
                      "status": "reviewed",
                      "synonyms": ["HOTPOINT/ARISTON", "HOTPOINT ARISTON"]
                    }
                  ],
                  "suggestions": []
                }
                """;
        return new BrandService(mock(RemoteFileCachingService.class), new SerialisationService(), () -> referential,
                id -> "{}");
    }
}
