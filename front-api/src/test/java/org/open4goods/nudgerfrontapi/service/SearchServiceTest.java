package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.lenient;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.open4goods.model.localization.Market;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.MasterCanonicalConfig;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationBucketDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationResponseDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.service.SearchService.GlobalSearchResult;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.SearchHitsImpl;
import org.springframework.data.elasticsearch.core.TotalHitsRelation;
import org.springframework.data.elasticsearch.core.query.FetchSourceFilter;

import co.elastic.clients.elasticsearch._types.query_dsl.Query;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.MapperFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;


@ExtendWith(MockitoExtension.class)
class SearchServiceTest {

    @Mock
    private ProductRepository repository;
    @Mock
    private VerticalsConfigService verticalsConfigService;
    @Mock
    private ProductMappingService productMappingService;
    @Mock
    private ApiProperties apiProperties;
    private SearchService searchService;

    @BeforeEach
    void setUp() {
        searchService = new SearchService(repository, verticalsConfigService, productMappingService, apiProperties,
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
    }

    @Test
    void globalSearch_shouldReturnVerticalCta_whenQueryMatchesVerticalExactly() {
        // GIVEN
        VerticalConfig tvConfig = new VerticalConfig();
        tvConfig.setId("tv");
        tvConfig.setVerticalImage("tv.png");

        ProductI18nElements frElements = new ProductI18nElements();
        frElements.setVerticalHomeTitle("Téléviseurs");
        frElements.setVerticalHomeUrl("televiseurs");
        tvConfig.setI18n(Map.of("fr", frElements));

        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(tvConfig));
        when(apiProperties.getResourceRootPath()).thenReturn("https://cdn.nudger.fr");

        searchService.initializeSuggestIndex();

        // Mock empty results for product searches while we focus on the CTA resolution.
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f, java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        // WHEN


        GlobalSearchResult result = searchService.globalSearch("téléviseurs", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        // THEN
        assertThat(result).isNotNull();
        assertThat(result.verticalCta()).isNotNull();
        assertThat(result.verticalCta().verticalId()).isEqualTo("tv");
        assertThat(result.verticalCta().verticalHomeTitle()).isEqualTo("Téléviseurs");
    }

    @Test
    @SuppressWarnings("unchecked")
    void globalSearch_shouldHideDisabledVertical_inCtaAndGroups() {
        VerticalConfig enabled = verticalConfig("tv", "Téléviseurs", "televiseurs", true);
        VerticalConfig disabled = verticalConfig("frz", "Congélateurs", "congelateurs", false);
        // Same filtering as VerticalsConfigService.getConfigsWithoutDefault(boolean)
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(enabled));
        when(verticalsConfigService.getConfigById("tv")).thenReturn(enabled);
        when(verticalsConfigService.getConfigById("frz")).thenReturn(disabled);
        when(apiProperties.getResourceRootPath()).thenReturn("https://cdn.nudger.fr");
        searchService.initializeSuggestIndex();

        long now = System.currentTimeMillis();
        SearchHits<Product> hits = mock(SearchHits.class);
        SearchHit<Product> tvHit = freshHit(1L, "tv", now);
        SearchHit<Product> frzHit = freshHit(2L, "frz", now);
        when(hits.isEmpty()).thenReturn(false);
        when(hits.getSearchHits()).thenReturn(List.of(tvHit, frzHit));
        when(repository.search(any())).thenReturn(hits);
        when(productMappingService.mapProduct(any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenReturn(mock(ProductDto.class));

        GlobalSearchResult hidden = searchService.globalSearch("congélateurs", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);
        assertThat(hidden.verticalCta()).isNull();
        assertThat(hidden.verticalGroups()).extracting(g -> g.verticalId()).containsExactly("tv");
    }

    private static VerticalConfig verticalConfig(String id, String title, String url, boolean enabled) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setEnabled(enabled);
        ProductI18nElements fr = new ProductI18nElements();
        fr.setVerticalHomeTitle(title);
        fr.setVerticalHomeUrl(url);
        config.setI18n(Map.of("fr", fr));
        return config;
    }

    @SuppressWarnings("unchecked")
    private static SearchHit<Product> freshHit(long id, String vertical, long now) {
        Product product = new Product(id);
        product.setVertical(vertical);
        product.setPrice(new AggregatedPrices());
        product.getPrice().getOffers().add(OfferFreshnessServiceTest.offer("fnac", 12.0,
                ProductCondition.NEW, now - Duration.ofHours(1).toMillis()));
        SearchHit<Product> hit = mock(SearchHit.class);
        when(hit.getContent()).thenReturn(product);
        return hit;
    }

    @Test
    void globalSearch_shouldNotReturnVerticalCta_whenQueryDoesNotMatchStrictly() {
        // GIVEN
        VerticalConfig tvConfig = new VerticalConfig();
        tvConfig.setId("tv");
        tvConfig.setI18n(Map.of("fr", new ProductI18nElements()));
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(tvConfig));
        when(apiProperties.getResourceRootPath()).thenReturn("https://cdn.nudger.fr");

        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f, java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        searchService.initializeSuggestIndex();

        // WHEN


        GlobalSearchResult result = searchService.globalSearch("something else", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        // THEN
        assertThat(result.verticalCta()).isNull();
    }

    @Test
    void globalSearch_shouldBuildOnlyLexicalQueries_whenNoVerticalCandidates() {
        // GIVEN initial setup
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(Collections.emptyList());
        searchService.initializeSuggestIndex();

        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f, java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);

        // Setup repository to return empty results
        when(repository.search(any())).thenReturn(emptyHits);

        // WHEN
        searchService.globalSearch("iphone", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        // THEN
        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository, atLeastOnce()).search(queryCaptor.capture());
        assertThat(queryCaptor.getAllValues()).allSatisfy(query -> {
            NativeQuery nativeQuery = (NativeQuery) query;
            assertThat(nativeQuery.getKnnSearches()).isEmpty();
            // GOU-2029: the lexical query is ranked (exact expression, offers count) by a function_score.
            assertThat(nativeQuery.getQuery().isFunctionScore()).isTrue();
            assertThat(nativeQuery.getQuery().functionScore().query().isBool()).isTrue();
        });
    }



    @Test
    @SuppressWarnings("unchecked")
    void suggest_shouldNotExposeStaleBestPrice() {
        long now = System.currentTimeMillis();
        Product freshProduct = new Product(1L);
        freshProduct.setPrice(new AggregatedPrices());
        freshProduct.getPrice().getOffers().add(OfferFreshnessServiceTest.offer("fnac", 12.0,
                ProductCondition.NEW, now - Duration.ofHours(1).toMillis()));
        Product staleProduct = new Product(2L);
        staleProduct.setPrice(new AggregatedPrices());
        AggregatedPrice stale = OfferFreshnessServiceTest.offer("rakuten", 7.0,
                ProductCondition.NEW, now - Duration.ofDays(28).toMillis());
        staleProduct.getPrice().getOffers().add(stale);
        // Precomputed at aggregation time from the stale offer.
        staleProduct.getPrice().setMinPrice(stale);

        SearchHits<Product> hits = mock(SearchHits.class);
        SearchHit<Product> freshHit = mock(SearchHit.class);
        SearchHit<Product> staleHit = mock(SearchHit.class);
        when(freshHit.getContent()).thenReturn(freshProduct);
        when(staleHit.getContent()).thenReturn(staleProduct);
        when(hits.isEmpty()).thenReturn(false);
        when(hits.getSearchHits()).thenReturn(List.of(freshHit, staleHit));
        when(repository.search(any())).thenReturn(hits);

        SearchService.SuggestResult result = searchService.suggest("livre", Edition.FR_FR, false);

        assertThat(result.productMatches()).hasSize(2);
        assertThat(result.productMatches().get(0).bestPrice()).isEqualTo(12.0);
        assertThat(result.productMatches().get(1).bestPrice()).isNull();
        assertThat(result.productMatches().get(1).bestPriceCurrency()).isNull();
    }

    /** The read of the suggestions is partial: it must hold all the rule of the shown score reads (GOU-5874). */
    @Test
    void suggest_showsTheImpactScoreThePageShows() {
        VerticalConfig tv = new VerticalConfig();
        tv.setId("tv");
        ImpactScoreConfig config = tv.getImpactScoreConfig();
        config.setV2(new ImpactScoreV2Config());
        config.setMethodologyVersionOverride(2);
        config.setCohortMarkets(Set.of(Market.FR, Market.BE));
        when(verticalsConfigService.getConfigById("tv")).thenReturn(tv);
        String revision = config.getMethodologyRevision();
        List<Product> products = List.of(
                suggested(1L, 2, "older", Market.FR, 1), // next batch: still shown
                suggested(2L, 2, "older", Market.BE, 1),
                suggested(3L, 2, revision, Market.FR, 0),
                suggested(4L, 2, "older", Market.FR, 0),
                suggested(5L, 1, revision, Market.FR, 1));
        when(repository.search(any())).thenAnswer(call -> {
            NativeQuery query = call.getArgument(0);
            return hits(products.stream().map(product -> read(product, query.getSourceFilter().getIncludes())).toList());
        });

        assertThat(searchService.suggest("televiseur", Edition.FR_FR, false).productMatches())
                .extracting(SearchService.ProductSuggestHit::ecoscoreValue)
                .containsExactly(12.0, 12.0, 12.0, null, null)
                .containsExactlyElementsOf(products.stream()
                        .map(product -> ProductIndexability.shownImpactScore(product, tv))
                        .map(score -> score == null ? null : score.getValue()).toList());
    }

    private static Product suggested(long gtin, int version, String revision, Market market, int offers) {
        Product product = rated(gtin, "tv", 12.0, 1);
        product.getImpactScoreMeta().setMethodologyVersion(version);
        product.getImpactScoreMeta().setMethodologyRevision(revision);
        product.setPrice(new AggregatedPrices());
        product.setOffersCount(market, offers);
        return product;
    }

    /** With the parameter names, Jackson picks the copy constructors of the products, which fail. */
    private static final JsonMapper PRODUCTS = JsonMapper.builder().disable(MapperFeature.DETECT_PARAMETER_NAMES)
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();

    /** The product as Elasticsearch returns it: only the fields of the source filter. */
    private static Product read(Product product, String[] includes) {
        ObjectNode source = PRODUCTS.valueToTree(product);
        ObjectNode kept = PRODUCTS.createObjectNode();
        for (String include : includes) {
            JsonNode value = source.at("/" + include.replace('.', '/'));
            if (!value.isMissingNode() && !value.isNull()) {
                String[] path = include.split("\\.");
                ObjectNode parent = kept;
                for (int i = 0; i < path.length - 1; i++) {
                    parent = parent.withObjectProperty(path[i]);
                }
                parent.set(path[path.length - 1], value);
            }
        }
        return PRODUCTS.treeToValue(kept, Product.class);
    }

    @Test
    void suggest_shouldExecuteOneLexicalProductQuery_whenNoProductsMatch() {
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);

        when(repository.search(any())).thenReturn(emptyHits);

        searchService.suggest("iphone", Edition.FR_FR, false);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository, times(1)).search(queryCaptor.capture());
        NativeQuery nativeQuery = (NativeQuery) queryCaptor.getValue();
        assertThat(nativeQuery.getKnnSearches()).isEmpty();
        // The projection applies (GOU-2960) and covers what the mapping reads: fresh offers and display name
        FetchSourceFilter sourceFilter = (FetchSourceFilter) nativeQuery.getSourceFilter();
        assertThat(sourceFilter.fetchSource()).isNull();
        assertThat(sourceFilter.getIncludes()).contains(SearchService.SUGGEST_SOURCE_INCLUDES)
                .contains("price.offers", "names.displayName", "scores.ECOSCORE", "coverImagePath");
    }
    @Test
    void search_shouldUseFilterQuery_whenQueryIsEmpty() {
        // GIVEN
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        // WHEN
        searchService.search(org.springframework.data.domain.Pageable.unpaged(), null, null, null, null, Market.FR);

        // THEN
        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor.forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(queryCaptor.capture());

        org.springframework.data.elasticsearch.core.query.Query capturedQuery = queryCaptor.getValue();
        assertThat(capturedQuery).isInstanceOf(NativeQuery.class);
        NativeQuery nativeQuery = (NativeQuery) capturedQuery;

        Query esQuery = nativeQuery.getQuery();
        // After fix, it should NOT use FunctionScore query for empty input, but a BoolQuery directly
        assertThat(esQuery.isFunctionScore()).isFalse();
        assertThat(esQuery.isBool()).isTrue();
        assertThat(nativeQuery.getKnnSearches()).isEmpty();
        assertSearchUsesProductProjection(nativeQuery);
    }

    @Test
    void search_shouldUseMultiMatchQuery_whenQueryIsProvided() {
        // GIVEN
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        // WHEN
        searchService.search(org.springframework.data.domain.Pageable.unpaged(), null, "some query", null, null, Market.FR);

        // THEN
        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor.forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(queryCaptor.capture());

        org.springframework.data.elasticsearch.core.query.Query capturedQuery = queryCaptor.getValue();
        assertThat(capturedQuery).isInstanceOf(NativeQuery.class);
        NativeQuery nativeQuery = (NativeQuery) capturedQuery;

        Query esQuery = nativeQuery.getQuery();
        assertThat(esQuery.isBool()).isTrue();
        assertThat(esQuery.bool().must()).isNotEmpty();
        boolean hasMultiMatch = esQuery.bool().must().stream().anyMatch(Query::isMultiMatch);
        assertThat(hasMultiMatch).isTrue();
        assertThat(nativeQuery.getKnnSearches()).isEmpty();
        assertSearchUsesProductProjection(nativeQuery);
    }

    private void assertSearchUsesProductProjection(NativeQuery nativeQuery) {
        assertThat(nativeQuery.getSourceFilter()).isInstanceOf(FetchSourceFilter.class);
        FetchSourceFilter sourceFilter = (FetchSourceFilter) nativeQuery.getSourceFilter();
        // fetchSource set would make Spring Data send "_source": true and drop the excludes (GOU-2960)
        assertThat(sourceFilter.fetchSource()).isNull();
        assertThat(sourceFilter.getIncludes()).isNull();
        assertThat(sourceFilter.getExcludes()).contains("embedding", "resources.imageInfo.embedding");
    }

    @Test
    void buildSearchCapabilities_shouldIncludeAllowedGlobalAggregations_whenVerticalIsNull() {
        SearchService.SearchCapabilities capabilities = searchService.buildSearchCapabilities(null, Edition.FR_FR, Collections.emptyList());

        assertThat(capabilities.allowedAggregations()).contains("gtinInfos.country");
    }

    @Test
    void resolveVerticalFields_shouldIncludeRelativValue_forImpactScores() {
        // GIVEN
        VerticalConfig config = new VerticalConfig();
        config.setId("test-vertical");
        config.setAvailableImpactScoreCriterias(List.of("ECOSCORE"));
        // Ensure attributes config is not null to avoid potential NPEs, though logic handles nulls
        config.setAttributesConfig(new org.open4goods.model.vertical.AttributesConfig());

        // WHEN
        org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse response = searchService.resolveVerticalFields(config, Edition.FR_FR, Collections.emptyList());

        // THEN
        // Verify that the standard value mapping is present
        assertThat(response.impact()).anyMatch(field -> field.mapping().equals("scores.ECOSCORE.value"));
        // relativ is not indexed: its mapping is no longer published (ADR 0026, section 5)
        assertThat(response.impact()).noneMatch(field -> field.mapping().endsWith(".relativ.value"));
    }

    @Test
    void termsBuckets_shouldCarryTheLabelOfTheirCode_inTheLanguageOfTheEditionOnly() {
        // GIVEN INSTALLATION_TYPE labelled in the vertical and COLOR in the catalogue only (ADR 0025 section 10)
        Localisable<String, String> freeStanding = new Localisable<>();
        freeStanding.put("fr", "Pose libre");
        AttributeConfig installation = new AttributeConfig();
        installation.setKey("INSTALLATION_TYPE");
        installation.setValues(Map.of("FREE_STANDING", freeStanding));
        VerticalConfig dishwasher = new VerticalConfig();
        dishwasher.setId("dishwasher");
        dishwasher.setAttributesConfig(new AttributesConfig(List.of(installation)));
        Localisable<String, String> black = new Localisable<>();
        black.put("fr", "Noir");
        AttributeConfig colour = new AttributeConfig();
        colour.setKey("COLOR");
        colour.setValues(Map.of("BLACK", black));
        when(verticalsConfigService.getConfigById("dishwasher")).thenReturn(dishwasher);
        when(verticalsConfigService.getCatalogAttributeConfig("COLOR")).thenReturn(colour);
        AggregationResponseDto installations = new AggregationResponseDto("installation",
                "attributes.indexed.INSTALLATION_TYPE.value", AggregationRequestDto.AggType.terms,
                List.of(new AggregationBucketDto("FREE_STANDING", null, 4, false),
                        new AggregationBucketDto("BUILT_IN", null, 2, false),
                        new AggregationBucketDto("ES-MISSING", null, 1, true)), null, null);
        AggregationResponseDto colours = new AggregationResponseDto("colour", "attributes.indexed.COLOR.value",
                AggregationRequestDto.AggType.terms, List.of(new AggregationBucketDto("BLACK", null, 3, false)), null,
                null);
        AggregationResponseDto prices = new AggregationResponseDto("price", "price.minPrice.price",
                AggregationRequestDto.AggType.range, List.of(new AggregationBucketDto("0.0", 100d, 5, false)), 0d,
                100d);

        // WHEN
        List<AggregationResponseDto> french = searchService.withValueLabels(List.of(installations, colours, prices),
                "dishwasher", Edition.FR_FR);
        List<AggregationResponseDto> austrian = searchService.withValueLabels(List.of(installations, colours, prices),
                "dishwasher", Edition.DE_AT);

        // THEN a code with a label in that language reads it; any other bucket has none
        assertThat(french.get(0).buckets()).extracting(AggregationBucketDto::label)
                .containsExactly("Pose libre", null, null);
        assertThat(french.get(1).buckets()).extracting(AggregationBucketDto::label).containsExactly("Noir");
        assertThat(french.get(2)).isSameAs(prices);
        assertThat(austrian.get(0).buckets()).extracting(AggregationBucketDto::label).containsOnlyNulls();
        assertThat(austrian.get(0).buckets()).extracting(AggregationBucketDto::key)
                .containsExactly("FREE_STANDING", "BUILT_IN", "ES-MISSING");
    }

    @Test
    void impactAggregations_shouldAcceptTheV2MatrixCriteria_absentFromTheAvailableCriteria() {
        // GIVEN a V2 vertical (washing machines, GOU-3803): ENERGY_EFFICIENCY_INDEX weighs in the V2 matrix but is not
        // in availableImpactScoreCriterias, and the product page aggregates every key of the active matrix
        VerticalConfig config = washingMachineConfig(ImpactScoreConfig.METHODOLOGY_V2);
        when(verticalsConfigService.getConfigById("washing-machine")).thenReturn(config);

        // WHEN
        SearchService.SearchCapabilities capabilities = searchService.buildSearchCapabilities("washing-machine",
                Edition.FR_FR, Collections.emptyList());
        org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse response = searchService
                .resolveVerticalFields(config, Edition.FR_FR, Collections.emptyList());

        // THEN its score is aggregatable as a value, and the V1 list stays published
        assertThat(capabilities.allowedAggregations()).contains("scores.ENERGY_EFFICIENCY_INDEX.value",
                "scores.WATER_CONSUMPTION.value", "scores.WARRANTY.value")
                .doesNotContain("scores.ENERGY_EFFICIENCY_INDEX.relativ.value");
        // THEN the impact filter keeps the attribute title, not the raw key, and is published once
        assertThat(response.impact()).filteredOn(field -> "scores.ENERGY_EFFICIENCY_INDEX.value".equals(field.mapping()))
                .singleElement().satisfies(field -> assertThat(field.title()).isEqualTo("Indice d'efficacité énergétique"));
        assertThat(response.impact()).filteredOn(field -> "scores.WATER_CONSUMPTION.value".equals(field.mapping()))
                .hasSize(1);
    }

    @Test
    void impactAggregations_shouldIgnoreTheInactiveV2Matrix_inV1() {
        // GIVEN the same vertical still in V1: its v2 block is not the active matrix
        VerticalConfig config = washingMachineConfig(ImpactScoreConfig.METHODOLOGY_V1);
        when(verticalsConfigService.getConfigById("washing-machine")).thenReturn(config);

        // WHEN
        SearchService.SearchCapabilities capabilities = searchService.buildSearchCapabilities("washing-machine",
                Edition.FR_FR, Collections.emptyList());

        // THEN only the V1 criteria are aggregatable, as before
        assertThat(capabilities.allowedAggregations()).contains("scores.WATER_CONSUMPTION.value",
                "scores.WARRANTY.value")
                .doesNotContain("scores.ENERGY_EFFICIENCY_INDEX.value", "scores.ENERGY_EFFICIENCY_INDEX.relativ.value");
    }

    @Test
    void impactAggregations_shouldFollowTheActiveMatrix_whenNoAvailableCriteriaAreListed() {
        // GIVEN a V2 vertical without availableImpactScoreCriterias
        VerticalConfig config = washingMachineConfig(ImpactScoreConfig.METHODOLOGY_V2);
        config.setAvailableImpactScoreCriterias(List.of());
        when(verticalsConfigService.getConfigById("washing-machine")).thenReturn(config);

        // WHEN
        SearchService.SearchCapabilities capabilities = searchService.buildSearchCapabilities("washing-machine",
                Edition.FR_FR, Collections.emptyList());

        // THEN the matrix keys are still aggregatable
        assertThat(capabilities.allowedAggregations()).contains("scores.ENERGY_EFFICIENCY_INDEX.value",
                "scores.WATER_CONSUMPTION.value");
    }

    private static VerticalConfig washingMachineConfig(int methodologyVersion) {
        VerticalConfig config = new VerticalConfig();
        config.setId("washing-machine");
        config.setAvailableImpactScoreCriterias(List.of("WATER_CONSUMPTION", "WARRANTY"));

        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setMethodologyVersion(methodologyVersion);
        impactScoreConfig.setCriteriasPonderation(Map.of("WATER_CONSUMPTION", 0.5, "WARRANTY", 0.5));
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        java.util.LinkedHashMap<String, Double> v2Weights = new java.util.LinkedHashMap<>();
        v2Weights.put(" ENERGY_EFFICIENCY_INDEX ", 0.25);
        v2Weights.put("WATER_CONSUMPTION", 0.75);
        v2.setCriteriasPonderation(v2Weights);
        impactScoreConfig.setV2(v2);
        config.setImpactScoreConfig(impactScoreConfig);

        AttributesConfig attributesConfig = new AttributesConfig();
        AttributeConfig energyEfficiency = new AttributeConfig();
        energyEfficiency.setKey("ENERGY_EFFICIENCY_INDEX");
        energyEfficiency.setFilteringType(AttributeType.NUMERIC);
        Localisable<String, String> scoreTitle = new Localisable<>();
        scoreTitle.put("fr", "Indice d'efficacité énergétique");
        energyEfficiency.setScoreTitle(scoreTitle);
        attributesConfig.setConfigs(List.of(energyEfficiency));
        config.setAttributesConfig(attributesConfig);
        return config;
    }

    @Test
    void resolveVerticalFields_shouldPlaceCountryInImpact_andMoneyFiltersLastInGlobal() {
        // GIVEN
        VerticalConfig config = new VerticalConfig();
        config.setId("tv");
        config.setMoneyFilters(List.of("USAGE_COST_YEAR"));
        config.setAverageKwhCost(0.194);
        config.setAverageKwhCostByMarket(Map.of(Market.BE, 0.3575));

        AttributesConfig attributesConfig = new AttributesConfig();
        AttributeConfig usageCost = new AttributeConfig();
        usageCost.setKey("USAGE_COST_YEAR");
        usageCost.setFilteringType(AttributeType.NUMERIC);
        attributesConfig.setConfigs(List.of(usageCost));
        config.setAttributesConfig(attributesConfig);

        // Simulate the controller passing the two core global numeric fields.
        var price = new org.open4goods.nudgerfrontapi.dto.product.FieldMetadataDto(
                "price.minPrice.price", null, null, "numeric", null);
        var offersCount = new org.open4goods.nudgerfrontapi.dto.product.FieldMetadataDto(
                "offersCount", null, null, "numeric", null);

        // WHEN
        org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse response = searchService
                .resolveVerticalFields(config, Edition.FR_FR, List.of(price, offersCount));

        // THEN: country sits in the impact group, never in global.
        assertThat(response.impact()).anyMatch(field -> "gtinInfos.country".equals(field.mapping()));
        assertThat(response.global()).noneMatch(field -> "gtinInfos.country".equals(field.mapping()));

        // THEN: the money filter is appended last in the global group.
        List<String> globalMappings = response.global().stream().map(field -> field.mapping()).toList();
        assertThat(globalMappings).containsExactly(
                "price.minPrice.price", "offersCount", "attributes.indexed.USAGE_COST_YEAR.numericValue");

        // THEN: a market without an electricity price has no filter on the usage cost (GOU-5238)
        assertThat(searchService.resolveVerticalFields(config, Edition.FR_BE, List.of()).global())
                .extracting(field -> field.mapping()).containsExactly(UsageCostConversion.FIELD);
        assertThat(searchService.resolveVerticalFields(config, Edition.DE_AT, List.of()).global()).isEmpty();
    }

    @Test
    void booleanAttribute_shouldBePublishedAndAggregatedOnItsKeywordValue() {
        // GIVEN a BOOLEAN attribute, indexed as an object whose keyword "value" holds "TRUE" (GOU-3030)
        VerticalConfig config = new VerticalConfig();
        config.setId("refrigerator");
        config.setTechnicalFilters(List.of("LOW_NOISE"));

        AttributesConfig attributesConfig = new AttributesConfig();
        AttributeConfig lowNoise = new AttributeConfig();
        lowNoise.setKey("LOW_NOISE");
        lowNoise.setFilteringType(AttributeType.BOOLEAN);
        attributesConfig.setConfigs(List.of(lowNoise));
        config.setAttributesConfig(attributesConfig);
        when(verticalsConfigService.getConfigById("refrigerator")).thenReturn(config);

        // WHEN
        org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse response = searchService
                .resolveVerticalFields(config, Edition.FR_FR, Collections.emptyList());
        SearchService.SearchCapabilities capabilities = searchService.buildSearchCapabilities("refrigerator",
                Edition.FR_FR, Collections.emptyList());

        // THEN the published path is the keyword value, never the bare object
        assertThat(response.technical())
                .anyMatch(field -> "attributes.indexed.LOW_NOISE.value".equals(field.mapping())
                        && "text".equals(field.valueType()))
                .noneMatch(field -> "attributes.indexed.LOW_NOISE".equals(field.mapping()));
        assertThat(capabilities.allowedFilters()).contains("attributes.indexed.LOW_NOISE.value")
                .doesNotContain("attributes.indexed.LOW_NOISE");
        assertThat(capabilities.allowedAggregations()).contains("attributes.indexed.LOW_NOISE.value");
    }

    @Test
    void resolveVerticalFields_shouldMapEcoFiltersToImpact_andNotToTechnical() {
        // GIVEN
        VerticalConfig config = new VerticalConfig();
        config.setId("tv");
        config.setEcoFilters(List.of("CLASSE_ENERGY"));
        config.setTechnicalFilters(List.of("DIAGONALE_POUCES"));
        config.setGlobalTechnicalFilters(List.of("WEIGHT"));

        AttributesConfig attributesConfig = new AttributesConfig();
        AttributeConfig energyClass = new AttributeConfig();
        energyClass.setKey("CLASSE_ENERGY");
        energyClass.setFilteringType(AttributeType.TEXT);

        AttributeConfig diagonal = new AttributeConfig();
        diagonal.setKey("DIAGONALE_POUCES");
        diagonal.setFilteringType(AttributeType.NUMERIC);

        AttributeConfig weight = new AttributeConfig();
        weight.setKey("WEIGHT");
        weight.setFilteringType(AttributeType.NUMERIC);

        attributesConfig.setConfigs(List.of(energyClass, diagonal, weight));
        config.setAttributesConfig(attributesConfig);

        // WHEN
        org.open4goods.nudgerfrontapi.dto.product.ProductFieldOptionsResponse response = searchService
                .resolveVerticalFields(config, Edition.FR_FR, Collections.emptyList());

        // THEN
        Set<String> impactMappings = response.impact().stream()
                .map(field -> field.mapping())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
        Set<String> technicalMappings = response.technical().stream()
                .map(field -> field.mapping())
                .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));

        assertThat(impactMappings).contains("attributes.indexed.CLASSE_ENERGY.value");
        assertThat(technicalMappings).contains("attributes.indexed.DIAGONALE_POUCES.numericValue");
        assertThat(technicalMappings).contains("attributes.indexed.WEIGHT.numericValue");
        assertThat(technicalMappings).doesNotContain("attributes.indexed.CLASSE_ENERGY.value");
    }

    @Test
    void rangeBoundsDerivation_shouldIgnoreMissingBucket() {
        List<AggregationBucketDto> buckets = List.of(
                new AggregationBucketDto("ES-UNKNOWN", null, 12L, true),
                new AggregationBucketDto("10.0", 20.0, 3L, false),
                new AggregationBucketDto("20.0", 30.0, 1L, false),
                new AggregationBucketDto("ES-UNKNOWN", null, 5L, true));

        assertThat(SearchService.firstNumericRangeBucketKey(buckets)).isEqualTo(10.0);
        assertThat(SearchService.lastNumericRangeBucketTo(buckets)).isEqualTo(30.0);
    }

    @Test
    void rangeBoundsDerivation_shouldReturnNullForOnlyMissingBuckets() {
        List<AggregationBucketDto> buckets = List.of(
                new AggregationBucketDto("ES-UNKNOWN", null, 12L, true));

        assertThat(SearchService.firstNumericRangeBucketKey(buckets)).isNull();
        assertThat(SearchService.lastNumericRangeBucketTo(buckets)).isNull();
    }

    @Test
    void search_shouldBoundPageSizeAndAggregations() {
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);
        java.util.List<org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg> aggs = new java.util.ArrayList<>();
        for (int i = 0; i < SearchService.MAX_AGGREGATIONS + 16; i++) {
            aggs.add(new org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg("t" + i, "vertical",
                    org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.AggType.terms, null, null,
                    Integer.MAX_VALUE, null));
        }

        searchService.search(org.springframework.data.domain.PageRequest.of(2, 100000), null, null,
                new org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto(aggs), null, Market.FR);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> captor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(captor.capture());
        NativeQuery nativeQuery = (NativeQuery) captor.getValue();
        assertThat(nativeQuery.getPageable().getPageSize()).isEqualTo(SearchService.MAX_PAGE_SIZE);
        assertThat(nativeQuery.getAggregations()).hasSize(SearchService.MAX_AGGREGATIONS);
        nativeQuery.getAggregations().values().forEach(a -> assertThat(a.terms().size())
                .isEqualTo(SearchService.MAX_AGG_BUCKETS));
    }

    @Test
    void search_shouldServeTheThirtySevenAggregationsOfTheFridgeCategoryPage() {
        // GOU-3113: /frigos asks 37 aggregations; the former bound (20) silently emptied the
        // technical facets beyond the 20th (LOW_NOISE, CLIMATE_CLASS...).
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);
        java.util.List<org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg> aggs = new java.util.ArrayList<>();
        for (int i = 0; i < 37; i++) {
            aggs.add(new org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg("t" + i, "vertical",
                    org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.AggType.terms, null, null,
                    null, null));
        }

        searchService.search(org.springframework.data.domain.PageRequest.of(0, 20), null, null,
                new org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto(aggs), null, Market.FR);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> captor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(captor.capture());
        NativeQuery nativeQuery = (NativeQuery) captor.getValue();
        assertThat(nativeQuery.getAggregations()).hasSize(37).containsKeys("t0", "t28", "t36");
    }

    @Test
    void search_shouldThrowExplicitExceptionWhenElasticsearchResponseTooLarge() {
        when(repository.search(any())).thenThrow(
                new org.springframework.dao.DataAccessResourceFailureException("failed",
                        new java.io.IOException("entity content is too long [104862036] for the configured buffer limit [104857600]")));

        org.junit.jupiter.api.Assertions.assertThrows(
                org.open4goods.nudgerfrontapi.service.exception.SearchResponseTooLargeException.class,
                () -> searchService.search(org.springframework.data.domain.PageRequest.of(0, 20), null, null, null, null, Market.FR));
    }

    /**
     * GOU-1897 point 5: the GTIN closes every explicit sort so that ties never swap between requests or pages.
     * GOU-1940: the tie-break must never be {@code id} (no doc values, Elasticsearch rejects the search with a 500).
     */
    @Test
    void stableTieBreakAppendsTheNormalizedGtinToAnExplicitSort() {
        org.springframework.data.domain.Pageable sorted = org.springframework.data.domain.PageRequest.of(2, 20,
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Order.desc("scores.ECOSCORE.value")));

        org.springframework.data.domain.Pageable result = SearchService.withStableTieBreak(sorted);

        assertThat(result.getSort().stream().map(o -> o.getProperty() + ":" + o.getDirection()).toList())
                .containsExactly("scores.ECOSCORE.value:DESC", "gtinInfos.normalizedGtin14:ASC");
        assertThat(result.getSort().getOrderFor("id")).isNull();
        org.springframework.data.elasticsearch.core.query.Order tieBreak = (org.springframework.data.elasticsearch.core.query.Order) result
                .getSort().getOrderFor(ProductRepository.STABLE_SORT_TIE_BREAK_FIELD);
        assertThat(tieBreak.getUnmappedType()).isEqualTo("keyword");
        assertThat(tieBreak.getMissing()).isEqualTo("_last");
        assertThat(result.getPageNumber()).isEqualTo(2);
        assertThat(SearchService.withStableTieBreak(result)).isSameAs(result);
        org.springframework.data.domain.Pageable relevance = org.springframework.data.domain.PageRequest.of(0, 20);
        assertThat(SearchService.withStableTieBreak(relevance)).isSameAs(relevance);
    }

    /** GOU-1940: the query sent to Elasticsearch for an ImpactScore listing ends on the GTIN, never on {@code id}. */
    @Test
    void search_sortedByImpactScoreSendsTheGtinTieBreakToElasticsearch() {
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        searchService.search(org.springframework.data.domain.PageRequest.of(0, 20,
                org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Order.desc("scores.ECOSCORE.value"))),
                "airconditioner", null, null, null, Market.FR);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> captor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(captor.capture());
        assertThat(captor.getValue().getSort().stream().map(org.springframework.data.domain.Sort.Order::getProperty).toList())
                .containsExactly("scores.ECOSCORE.value", ProductRepository.STABLE_SORT_TIE_BREAK_FIELD);
    }

    /**
     * GOU-1881: a listed product without ECOSCORE (EPREL filter lifted, below the coverage threshold) is sorted last
     * in both directions.
     */
    @Test
    void globalSortPutsProductsWithoutImpactScoreLast() throws Exception {
        Product rated = new Product(1L);
        org.open4goods.model.product.Score score = new org.open4goods.model.product.Score();
        score.setName("ECOSCORE");
        score.setValue(12.0);
        rated.getScores().put("ECOSCORE", score);
        Product unrated = new Product(2L);

        java.lang.reflect.Method method = SearchService.class.getDeclaredMethod("buildGlobalSortComparator",
                org.springframework.data.domain.Sort.class, Market.class, boolean.class);
        method.setAccessible(true);
        for (org.springframework.data.domain.Sort.Direction direction : org.springframework.data.domain.Sort.Direction.values()) {
            @SuppressWarnings("unchecked")
            java.util.Comparator<SearchHit<Product>> comparator = (java.util.Comparator<SearchHit<Product>>) method
                    .invoke(searchService, org.springframework.data.domain.Sort.by(direction, "scores.ECOSCORE.value"),
                            Market.FR, false);
            SearchHit<Product> ratedHit = org.mockito.Mockito.mock(SearchHit.class);
            when(ratedHit.getContent()).thenReturn(rated);
            SearchHit<Product> unratedHit = org.mockito.Mockito.mock(SearchHit.class);
            when(unratedHit.getContent()).thenReturn(unrated);
            assertThat(java.util.stream.Stream.of(unratedHit, ratedHit).sorted(comparator).toList())
                    .containsExactly(ratedHit, unratedHit);
        }
    }

    @Test
    @SuppressWarnings("unchecked")
    void globalSortPutsTheReservedPlacesFirstInsideTheirVertical() throws Exception {
        VerticalConfig tv = new VerticalConfig();
        tv.setId("tv");
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setReservedPlaces(new ImpactScoreReservedPlaces());
        tv.getImpactScoreConfig().setV2(v2);
        tv.getImpactScoreConfig().setMethodologyVersionOverride(2);
        tv.getImpactScoreConfig().setReservedPlacesEnabled(true);
        lenient().when(verticalsConfigService.getConfigById("tv")).thenReturn(tv);
        // tv: 3 holds the reserved place with the lowest score; oven has no rule
        List<Product> products = List.of(rated(1L, "tv", 18.0, 2), rated(2L, "oven", 15.0, 1),
                rated(3L, "tv", 9.0, 1), rated(4L, "tv", 12.0, 3));
        products.forEach(product -> product.getImpactScoreMeta()
                .setMethodologyRevision(tv.getImpactScoreConfig().getMethodologyRevision()));
        List<SearchHit<Product>> hits = hits(products).getSearchHits();
        java.lang.reflect.Method method = SearchService.class.getDeclaredMethod("sortGlobalHits", List.class,
                org.springframework.data.domain.Sort.class, Market.class, boolean.class);
        method.setAccessible(true);

        for (var direction : org.springframework.data.domain.Sort.Direction.values()) {
            List<SearchHit<Product>> sorted = (List<SearchHit<Product>>) method.invoke(searchService, hits,
                    org.springframework.data.domain.Sort.by(direction, "scores.ECOSCORE.value"), Market.FR, false);
            // By score: 1 (18), 2 (15), 4 (12), 3 (9). The places held by tv stay those of tv
            assertThat(sorted).extracting(hit -> hit.getContent().getId())
                    .containsExactly(direction.isDescending() ? new Long[] { 3L, 2L, 1L, 4L }
                            : new Long[] { 3L, 4L, 2L, 1L });
        }
    }

    private static Product rated(long gtin, String vertical, double value, long position) {
        Product product = new Product(gtin);
        product.setVertical(vertical);
        product.getScores().put("ECOSCORE", new org.open4goods.model.product.Score("ECOSCORE", value));
        EcoScoreRanking ranking = new EcoScoreRanking();
        ranking.setGlobalPosition(position);
        ranking.setReservedCount(1L);
        product.setRanking(ranking);
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(2);
        product.setImpactScoreMeta(meta);
        return product;
    }

    /**
     * Query sent by {@code search()} (category pages, /api/products) for a text query, recorded before GOU-2029, plus
     * the exclusion of the products whose only indexed offer is stale (offers fresh since epoch 1000) and the offers
     * kept by a future {@code expiresAt} (GOU-5705, now = 172801000). The global search relevance rules must never
     * reach it.
     */
    private static final String SEARCH_QUERY_BEFORE_GOU_2029 = "Query: {\"bool\":{\"filter\":[{\"bool\":{"
            + "\"minimum_should_match\":\"1\",\"should\":[{\"range\":{\"lastChange\":{\"gt\":\"0\"}}},"
            + "{\"range\":{\"price.minPrice.expiresAt\":{\"gt\":\"172801000\"}}}]}},"
            + "{\"bool\":{\"filter\":[{\"range\":{\"offersCount\":{\"gt\":0.0}}}],"
            + "\"must_not\":[{\"bool\":{\"minimum_should_match\":\"1\","
            + "\"must_not\":[{\"range\":{\"offersCount\":{\"gt\":1.0}}},"
            + "{\"range\":{\"price.minPrice.expiresAt\":{\"gt\":\"172801000\"}}}],"
            + "\"should\":[{\"range\":{\"price.minPrice.timeStamp\":{\"lt\":\"1000\"}}},"
            + "{\"bool\":{\"must_not\":[{\"exists\":{\"field\":\"price.minPrice.timeStamp\"}}]}}]}}]}},"
            + "{\"term\":{\"excluded\":{\"value\":false}}}],"
            + "\"must\":[{\"multi_match\":{\"fields\":[\"offerNames\",\"attributes.referentielAttributes.BRAND.keyword\","
            + "\"attributes.referentielAttributes.MODEL.keyword\"],\"operator\":\"and\",\"query\":\"machine a cafe\","
            + "\"type\":\"best_fields\"}}]}}";

    /** Instant used by the freshness-dependent query tests. */
    private static final Instant FIXED_NOW = Instant.parse("2026-11-29T09:00:00Z");

    @Test
    void search_queryIsUnchangedByTheGlobalSearchRules() {
        // Offers are fresh since epoch 1000 with the default max age
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties(),
                Clock.fixed(Instant.ofEpochMilli(ProductRepository.VALID_UNTIL_DURATION + 1_000L), ZoneOffset.UTC));
        SearchService withAccessoryTerms = new SearchService(repository, verticalsConfigService, productMappingService,
                apiProperties, freshness, GlobalSearchRelevanceTest.properties(List.of("filtre", "diffuseur")),
                new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        withAccessoryTerms.search(org.springframework.data.domain.PageRequest.of(0, 20), null, "machine a cafe", null,
                null, Market.FR);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(queryCaptor.capture());
        Query esQuery = ((NativeQuery) queryCaptor.getValue()).getQuery();
        assertThat(esQuery.toString()).isEqualTo(SEARCH_QUERY_BEFORE_GOU_2029)
                .doesNotContain("intervals", "function_score", "boosting", "match_phrase");
    }

    @Test
    void globalSearch_setsAccessoriesApartFromTheLongTailAndDemotesThemInGroups() throws Exception {
        lenient().when(verticalsConfigService.getConfigById("coffee-machine")).thenReturn(verticalConfig("coffee-machine", "t", "u", true));
        Product tv = GlobalSearchRelevanceTest.displayable(10, "Machine à café Philips grain", now());
        tv.setVertical("coffee-machine");
        Product machine = GlobalSearchRelevanceTest.displayable(1, "Machine à café Delonghi Magnifica", now());
        Product diffuser = GlobalSearchRelevanceTest.displayable(2, "Diffuseur pour machine à café", now());
        List<NativeQuery> queries = stubGlobalSearch(List.of(tv), List.of(machine), List.of(diffuser));

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("machine a cafe", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(gtins(result.missingVerticalResults())).containsExactly(1L);
        assertThat(gtins(result.accessoryResults())).containsExactly(2L);
        assertThat(result.verticalGroups()).hasSize(1);
        assertThat(gtins(result.verticalGroups().get(0).results())).containsExactly(10L);
        NativeQuery verticalQuery = queries.stream().filter(q -> isVerticalQuery(q)).findFirst().orElseThrow();
        assertThat(verticalQuery.getQuery().isBoosting()).isTrue();
        assertThat(verticalQuery.getQuery().boosting().negative().isIntervals()).isTrue();
        assertThat(verticalQuery.getQuery().toString()).doesNotContain("nature");
        assertThat(verticalQuery.getQuery().boosting().positive().isFunctionScore()).isTrue();
        assertThat(queries.stream().filter(SearchServiceTest::isLongTailQuery)).hasSize(1);
        assertThat(queries.stream().filter(SearchServiceTest::isAccessoryQuery)).hasSize(1);
    }

    @Test
    void globalSearch_germanQueryUsesTheGermanRelevanceRules() throws Exception {
        Product machine = GlobalSearchRelevanceTest.displayable(1, "Delonghi kaffeemaschine Magnifica", now());
        Product diffuser = GlobalSearchRelevanceTest.displayable(2, "Diffuser für kaffeemaschine", now());
        List<NativeQuery> queries = stubGlobalSearch(List.of(), List.of(machine), List.of(diffuser));

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("kaffeemaschine", Edition.DE_AT, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(gtins(result.missingVerticalResults())).containsExactly(1L);
        NativeQuery verticalQuery = queries.stream().filter(q -> isVerticalQuery(q)).findFirst().orElseThrow();
        assertThat(verticalQuery.getQuery().boosting().negative().toString()).contains("\"fur kaffeemaschine\"")
                .doesNotContain("pour");
        NativeQuery accessoryQuery = queries.stream().filter(SearchServiceTest::isAccessoryQuery).findFirst()
                .orElseThrow();
        assertThat(accessoryQuery.getQuery().toString()).contains("\"fur kaffeemaschine\"").doesNotContain("pour");
    }

    @Test
    void search_excludesProductsWhoseOnlyIndexedOfferIsStale_withTheConfiguredMaxAge() {
        OfferFreshnessService freshness = freshness(Duration.ofDays(3));
        SearchService service = new SearchService(repository, verticalsConfigService, productMappingService,
                apiProperties, freshness, new GlobalSearchProperties(), new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        service.search(org.springframework.data.domain.Pageable.unpaged(), null, null, null, null, Market.FR);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(queryCaptor.capture());
        Query esQuery = ((NativeQuery) queryCaptor.getValue()).getQuery();
        long freshSince = FIXED_NOW.toEpochMilli() - Duration.ofDays(3).toMillis();
        assertThat(esQuery.bool().filter()).extracting(Query::toString)
                .contains(SearchService.listedQuery(Market.FR, freshSince, FIXED_NOW.toEpochMilli()).toString());
        assertThat(esQuery.toString()).contains("{\"lt\":\"" + freshSince + "\"}");
    }

    @Test
    void suggest_excludesProductsWhoseOnlyIndexedOfferIsStale() {
        OfferFreshnessService freshness = freshness(Duration.ofDays(2));
        SearchService service = new SearchService(repository, verticalsConfigService, productMappingService,
                apiProperties, freshness, new GlobalSearchProperties(), new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        service.suggest("iphone", Edition.FR_FR, false);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(queryCaptor.capture());
        Query esQuery = ((NativeQuery) queryCaptor.getValue()).getQuery();
        assertThat(esQuery.functionScore().query().bool().filter()).extracting(Query::toString)
                .contains(SearchService.listedQuery(Market.FR, freshness.freshSince(), freshness.now())
                        .toString());
    }

    @Test
    void singleStaleOfferQuery_matchesWhatOfferFreshnessServiceCallsStale() {
        OfferFreshnessService freshness = freshness(Duration.ofDays(2));
        long freshSince = freshness.freshSince();

        Query query = SearchService.singleStaleOfferQuery(Market.FR, freshSince, freshness.now());

        // Only products with at most one indexed offer, no count at all included: that offer is price.minPrice
        assertThat(query.bool().mustNot()).hasSize(2);
        assertThat(query.bool().mustNot().get(0).range().number().field()).isEqualTo("offersCount");
        assertThat(query.bool().mustNot().get(0).range().number().gt()).isEqualTo(1.0);
        // An offer whose expiresAt is in the future is not stale (GOU-5705)
        var expiresLater = query.bool().mustNot().get(1).range().date();
        assertThat(expiresLater.field()).isEqualTo("price.minPrice.expiresAt");
        assertThat(expiresLater.gt()).isEqualTo(String.valueOf(freshness.now()));
        assertThat(query.bool().minimumShouldMatch()).isEqualTo("1");
        assertThat(query.bool().should()).hasSize(2);
        // Strictly older than freshSince: an offer stamped exactly at freshSince is still served
        var olderThanFreshSince = query.bool().should().get(0).range().date();
        assertThat(olderThanFreshSince.field()).isEqualTo("price.minPrice.timeStamp");
        assertThat(olderThanFreshSince.lt()).isEqualTo(String.valueOf(freshSince));
        assertThat(olderThanFreshSince.lte()).isNull();
        assertThat(freshness.isFresh(OfferFreshnessServiceTest.offer("fnac", 10.0, ProductCondition.NEW, freshSince)))
                .isTrue();
        assertThat(freshness.isFresh(OfferFreshnessServiceTest.offer("fnac", 10.0, ProductCondition.NEW,
                freshSince - 1))).isFalse();
        // No timestamp: stale, as for OfferFreshnessService
        assertThat(query.bool().should().get(1).bool().mustNot().get(0).exists().field())
                .isEqualTo("price.minPrice.timeStamp");
        assertThat(freshness.isFresh(OfferFreshnessServiceTest.offer("fnac", 10.0, ProductCondition.NEW, null)))
                .isFalse();
    }

    /**
     * @param maxAge {@code front.offers.max-age}
     * @return a freshness service at {@link #FIXED_NOW}
     */
    private static OfferFreshnessService freshness(Duration maxAge) {
        OfferFreshnessProperties properties = new OfferFreshnessProperties();
        properties.setMaxAge(maxAge);
        return new OfferFreshnessService(properties, Clock.fixed(FIXED_NOW, ZoneOffset.UTC));
    }

    @Test
    void gtinDocumentIdReadsEightToFourteenDigitsWithoutLeadingZeros() {
        assertThat(SearchService.gtinDocumentId("6901101830371")).isEqualTo("6901101830371");
        assertThat(SearchService.gtinDocumentId("0684910432559")).isEqualTo("684910432559");
        assertThat(SearchService.gtinDocumentId(" 12345670 ")).isEqualTo("12345670");
        assertThat(SearchService.gtinDocumentId("00012345600012")).isEqualTo("12345600012");
        assertThat(SearchService.gtinDocumentId("1234567")).isNull();
        assertThat(SearchService.gtinDocumentId("123456789012345")).isNull();
        assertThat(SearchService.gtinDocumentId("iphone 15")).isNull();
        assertThat(SearchService.gtinDocumentId("6901101830371 hisense")).isNull();
        assertThat(SearchService.gtinDocumentId(null)).isNull();
    }

    @Test
    void globalSearch_aGtinTypedAsTextMatchesTheProductOfThatGtin() throws Exception {
        lenient().when(verticalsConfigService.getConfigById("washing-machine"))
                .thenReturn(verticalConfig("washing-machine", "t", "u", true));
        Product washer = GlobalSearchRelevanceTest.displayable(684910432559L, "Lave-linge Hisense", now());
        washer.setVertical("washing-machine");
        List<NativeQuery> queries = stubGlobalSearch(List.of(washer), List.of(), List.of());

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("0684910432559", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(gtins(result.verticalGroups().get(0).results())).containsExactly(684910432559L);
        List<NativeQuery> textQueries = queries.stream().filter(query -> !query.getQuery().isIds()).toList();
        assertThat(textQueries).isNotEmpty().allSatisfy(query -> assertThat(query.getQuery().toString())
                .contains("\"must\":[{\"bool\":{\"minimum_should_match\":\"1\",\"should\":[{\"multi_match\"")
                .contains("{\"ids\":{\"values\":[\"684910432559\"]}}"));
    }

    @Test
    void search_aGtinTypedAsTextInACategoryMatchesTheProductOfThatGtin() {
        String query = searchQueryWithText("6901101830371");

        assertThat(query).contains("\"must\":[{\"bool\":{\"minimum_should_match\":\"1\",\"should\":[{\"multi_match\"")
                .contains("{\"ids\":{\"values\":[\"6901101830371\"]}}");
    }

    @Test
    void search_aTextQueryIsNotTreatedAsAGtin() {
        assertThat(searchQueryWithText("lave linge 1400")).doesNotContain("\"ids\"");
    }

    @Test
    void typoToleranceIsForWordsWithoutDigits() {
        assertThat(SearchService.isTypoTolerant("lave linge hisence")).isTrue();
        assertThat(SearchService.isTypoTolerant("réfrigérateur américain")).isTrue();
        assertThat(SearchService.isTypoTolerant("hisense wf8041ibwp")).isFalse();
        assertThat(SearchService.isTypoTolerant("6901101830371")).isFalse();
        assertThat(SearchService.isTypoTolerant("lave linge 8 kg")).isFalse();
        assertThat(SearchService.isTypoTolerant(" ")).isFalse();
        assertThat(SearchService.isTypoTolerant(null)).isFalse();
    }

    @Test
    void globalSearch_retriesWithTypoToleranceWhenNothingIsFound() throws Exception {
        lenient().when(verticalsConfigService.getConfigById("washing-machine"))
                .thenReturn(verticalConfig("washing-machine", "t", "u", true));
        Product washer = GlobalSearchRelevanceTest.displayable(6901101830371L, "Lave-linge Hisense WF3S8043BB3", now());
        washer.setVertical("washing-machine");
        List<NativeQuery> queries = stubTypoTolerantSearch(List.of(washer));

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("lave linge hisence", Edition.FR_FR,
                null, org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(result.verticalGroups()).hasSize(1);
        assertThat(gtins(result.verticalGroups().get(0).results())).containsExactly(6901101830371L);
        List<NativeQuery> fuzzy = queries.stream().filter(SearchServiceTest::isFuzzy).toList();
        assertThat(fuzzy).as("vertical and long tail queries of the second pass").hasSizeGreaterThanOrEqualTo(2)
                .allSatisfy(query -> assertThat(query.getQuery().toString())
                        .contains("\"fuzziness\":\"AUTO\"", "\"prefix_length\":1"));
        assertThat(queries.stream().filter(query -> !query.getQuery().isIds()).filter(query -> !isFuzzy(query)))
                .as("the exact pass comes first").isNotEmpty();
    }

    @Test
    void globalSearch_doesNotRetryAQueryHoldingDigits() throws Exception {
        List<NativeQuery> queries = stubTypoTolerantSearch(List.of());

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("hisense wf8041ibwq", Edition.FR_FR,
                null, org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(result.verticalGroups()).isEmpty();
        assertThat(queries).noneMatch(SearchServiceTest::isFuzzy);
    }

    @Test
    void globalSearch_doesNotRetryWhenTheExactPassFindsProducts() throws Exception {
        lenient().when(verticalsConfigService.getConfigById("washing-machine"))
                .thenReturn(verticalConfig("washing-machine", "t", "u", true));
        Product washer = GlobalSearchRelevanceTest.displayable(6901101830371L, "Lave-linge Hisense WF3S8043BB3", now());
        washer.setVertical("washing-machine");
        List<NativeQuery> queries = stubGlobalSearch(List.of(washer), List.of(), List.of());

        serviceWithAccessoryTerms().globalSearch("lave linge hisense", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(queries).noneMatch(SearchServiceTest::isFuzzy);
    }

    @Test
    void search_inACategoryIsNeverTypoTolerant() {
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        searchService.search(org.springframework.data.domain.PageRequest.of(0, 20), null, "lave linge hisence", null,
                null, Market.FR);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(queryCaptor.capture());
        assertThat(((NativeQuery) queryCaptor.getValue()).getQuery().toString()).doesNotContain("fuzziness");
    }

    /** GOU-5361: only the editions in another language than the offer names look for a category name. */
    @ParameterizedTest
    @EnumSource(value = Edition.class, names = { "FR_FR", "FR_BE" })
    void frenchSearchOfACategoryNameKeepsItsQuery(Edition edition) {
        VerticalConfig washer = verticalConfig("washing-machine", "Lave-linge", "lave-linge", true);
        washer.getI18n().get("fr").setProductType("lave-linge");
        when(verticalsConfigService.getConfigsWithoutDefault(true)).thenReturn(List.of(washer));
        searchService.initializeSuggestIndex();
        List<NativeQuery> queries = stubTypoTolerantSearch(List.of());

        searchService.globalSearch("lave-linge", edition, null, org.springframework.data.domain.Sort.unsorted(), null, false);
        searchService.searchProducts(org.springframework.data.domain.PageRequest.of(0, 20), Set.of(), null, edition,
                null, "lave-linge", null, false);

        String names = "\"must\":[{\"multi_match\":{\"fields\":[\"offerNames\","
                + "\"attributes.referentielAttributes.BRAND.keyword\",\"attributes.referentielAttributes.MODEL.keyword\"],"
                + "\"operator\":\"and\",\"query\":\"lave linge\",\"type\":\"best_fields\"}}]";
        assertThat(queries).anyMatch(SearchServiceTest::isVerticalQuery);
        assertThat(queries).filteredOn(query -> !isFuzzy(query))
                .allSatisfy(query -> assertThat(query.getQuery().toString()).contains(names));
        assertThat(queries).allSatisfy(query -> {
            assertThat(query.getQuery().toString()).doesNotContain("constant_score", "washing-machine");
            assertThat(query.getSortOptions()).isEmpty();
        });
    }

    /**
     * Answers the global search queries as an index where only the typo-tolerant vertical query finds
     * {@code vertical}. Every query is recorded.
     */
    private List<NativeQuery> stubTypoTolerantSearch(List<Product> vertical) {
        Map<String, Product> byId = new java.util.HashMap<>();
        vertical.forEach(product -> byId.put(String.valueOf(product.getId()), product));
        List<NativeQuery> queries = new java.util.ArrayList<>();
        when(repository.search(any())).thenAnswer(invocation -> {
            NativeQuery query = invocation.getArgument(0);
            queries.add(query);
            if (query.getQuery().isIds()) {
                return hits(query.getQuery().ids().values().stream().map(byId::get).toList());
            }
            return hits(isFuzzy(query) && isVerticalQuery(query) ? vertical : List.of());
        });
        lenient().when(productMappingService.mapProduct(any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenAnswer(invocation -> {
                    Product product = invocation.getArgument(0);
                    ProductDto dto = mock(ProductDto.class);
                    lenient().when(dto.gtin()).thenReturn(product.getId());
                    return dto;
                });
        return queries;
    }

    private static boolean isFuzzy(NativeQuery query) {
        return query.getQuery().toString().contains("\"fuzziness\"");
    }

    @Test
    void globalSearch_dropsVerticalProductsWithoutFreshOffer() throws Exception {
        lenient().when(verticalsConfigService.getConfigById("tv")).thenReturn(verticalConfig("tv", "t", "u", true));
        Product withOffer = GlobalSearchRelevanceTest.displayable(10, "Téléviseur LG OLED", now());
        withOffer.setVertical("tv");
        Product expired = GlobalSearchRelevanceTest.displayable(11, "Téléviseur Samsung HG50BU800EU",
                now() - Duration.ofDays(60).toMillis());
        expired.setVertical("tv");
        stubGlobalSearch(List.of(expired, withOffer), List.of(), List.of());

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("televiseur", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(result.verticalGroups()).hasSize(1);
        assertThat(gtins(result.verticalGroups().get(0).results())).containsExactly(10L);
    }

    @Test
    void globalSearch_keepsAccessoriesInPlaceWhenTheQueryNamesOne() throws Exception {
        Product filter = GlobalSearchRelevanceTest.displayable(2, "Filtre à eau pour machine à café", now());
        List<NativeQuery> queries = stubGlobalSearch(List.of(), List.of(filter), List.of());

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("filtre machine a cafe",
                Edition.FR_FR, null, org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(gtins(result.missingVerticalResults())).containsExactly(2L);
        assertThat(result.accessoryResults()).isEmpty();
        assertThat(queries).allSatisfy(query -> assertThat(query.getQuery().toString()).doesNotContain("intervals"));
        assertThat(queries.stream().filter(SearchServiceTest::isVerticalQuery).findFirst().orElseThrow().getQuery()
                .isFunctionScore()).isTrue();
    }

    @Test
    void globalSearch_longTailKeepsOnlyProductsWithAFreshOfferAnImageAndAReadableTitle() throws Exception {
        Product ok = GlobalSearchRelevanceTest.displayable(1, "Perceuse visseuse Makita 18V", now());
        Product noImage = GlobalSearchRelevanceTest.displayable(2, "Perceuse visseuse Bosch 18V", now());
        noImage.setResources(new java.util.HashSet<>());
        Product brandAndCode = GlobalSearchRelevanceTest.displayable(3, "DELONGHI ECAM22110", now());
        Product stale = GlobalSearchRelevanceTest.displayable(4, "Perceuse visseuse Ryobi 18V",
                now() - Duration.ofDays(20).toMillis());
        Product other = GlobalSearchRelevanceTest.displayable(5, "Perceuse visseuse Dewalt 18V", now());
        List<NativeQuery> queries = stubGlobalSearch(List.of(), List.of(ok, noImage, brandAndCode, stale, other),
                List.of());

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("perceuse visseuse", Edition.FR_FR,
                null, org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(gtins(result.missingVerticalResults())).containsExactly(1L, 5L);
        // Every candidate was read (5 < 60): the total is exact.
        assertThat(result.missingVerticalTotalElements()).isEqualTo(2);
        assertThat(result.missingVerticalTotalPages()).isEqualTo(1);
        NativeQuery longTail = queries.stream().filter(SearchServiceTest::isLongTailQuery).findFirst().orElseThrow();
        assertThat(longTail.getPageable().getPageSize()).isEqualTo(60);
        assertThat(longTail.getSourceFilter().getIncludes()).contains("offerNames", "resources.url", "price.offers");
        NativeQuery fetch = queries.stream().filter(q -> q.getQuery().isIds()).findFirst().orElseThrow();
        assertThat(fetch.getQuery().ids().values()).containsExactly("1", "5");
    }

    @Test
    void globalSearch_longTailPagesTheDisplayableProducts() throws Exception {
        List<Product> longTail = new java.util.ArrayList<>();
        for (long id = 1; id <= 5; id++) {
            longTail.add(GlobalSearchRelevanceTest.displayable(id, "Perceuse visseuse modele " + id, now()));
        }
        stubGlobalSearch(List.of(), longTail, List.of());

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("perceuse visseuse", Edition.FR_FR,
                null, org.springframework.data.domain.Sort.unsorted(), org.springframework.data.domain.PageRequest.of(1, 2), false);

        assertThat(gtins(result.missingVerticalResults())).containsExactly(3L, 4L);
        assertThat(result.missingVerticalTotalElements()).isEqualTo(5);
        assertThat(result.missingVerticalTotalPages()).isEqualTo(3);
        assertThat(result.missingVerticalPageNumber()).isEqualTo(1);
    }

    @Test
    void globalSearch_setsForeignHeadNamesApartFromTheLongTail() throws Exception {
        Product washer = GlobalSearchRelevanceTest.displayable(1, "Lave-linge Samsung WW10T654DLH", now());
        washer.setDatasourceCategories(Set.of(
                "GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT | LAVE-LINGE | LAVE-LINGE HUBLOT"));
        Product spring = GlobalSearchRelevanceTest.displayable(2, "Ressort Lave-linge - Twinstar", now());
        // Categorized part without accessory marker in its category (GOU-2497).
        Product stackingKit = GlobalSearchRelevanceTest.displayable(3,
                "Kit de superposition lave-linge seche-linge unite de rangement au-dessus du lave-linge", now());
        stackingKit.setDatasourceCategories(Set.of("ELECTROMENAGER | ELECTROMENAGER > LAVAGE-SECHAGE > KIT DE"
                + " SUPERPOSITION | LAVAGE-SECHAGE | KIT DE SUPERPOSITION"));
        Product filter = GlobalSearchRelevanceTest.displayable(4, "Filtre pour lave-linge", now());
        Product dryer = GlobalSearchRelevanceTest.displayable(5, "Lave-linge séchant LG F964V42IXRS", now());
        dryer.setDatasourceCategories(Set.of(
                "GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE SECHANT | LAVE-LINGE | LAVE-LINGE SECHANT"));
        List<NativeQuery> queries = stubGlobalSearch(List.of(), List.of(spring, washer, stackingKit, dryer),
                List.of(filter));

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("lave-linge", Edition.FR_FR, null,
                org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(gtins(result.missingVerticalResults())).containsExactly(1L, 5L);
        assertThat(result.missingVerticalTotalElements()).isEqualTo(2);
        // Merged by score: the spring (4.0) and the kit (2.0) before the filter (1.0).
        assertThat(gtins(result.accessoryResults())).containsExactly(2L, 3L, 4L);
        NativeQuery longTail = queries.stream().filter(SearchServiceTest::isLongTailQuery).findFirst().orElseThrow();
        assertThat(longTail.getSourceFilter().getIncludes()).contains("datasourceCategories");
    }

    @Test
    void globalSearch_queryNamingAnAccessoryKeepsCategorizedForeignHeadNames() throws Exception {
        Product stackingKit = GlobalSearchRelevanceTest.displayable(3,
                "Kit de superposition lave-linge seche-linge unite de rangement au-dessus du lave-linge", now());
        stackingKit.setDatasourceCategories(Set.of("ELECTROMENAGER > LAVAGE-SECHAGE > KIT DE SUPERPOSITION"));
        stubGlobalSearch(List.of(), List.of(stackingKit), List.of());

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("filtre lave-linge", Edition.FR_FR,
                null, org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(gtins(result.missingVerticalResults())).containsExactly(3L);
        assertThat(result.accessoryResults()).isEmpty();
    }

    @Test
    void globalSearch_accessoryResultsAreBounded() throws Exception {
        List<Product> accessories = new java.util.ArrayList<>();
        for (long id = 100; id < 112; id++) {
            accessories.add(GlobalSearchRelevanceTest.displayable(id, "Filtre pour machine à café modele " + id, now()));
        }
        List<NativeQuery> queries = stubGlobalSearch(List.of(), List.of(), accessories);

        GlobalSearchResult result = serviceWithAccessoryTerms().globalSearch("machine a cafe", Edition.FR_FR,
                null, org.springframework.data.domain.Sort.unsorted(), null, false);

        assertThat(result.accessoryResults()).hasSize(8);
        assertThat(gtins(result.accessoryResults())).startsWith(100L, 101L);
        NativeQuery accessoryQuery = queries.stream().filter(SearchServiceTest::isAccessoryQuery).findFirst()
                .orElseThrow();
        assertThat(accessoryQuery.getPageable().getPageSize()).isEqualTo(24);
    }

    private SearchService serviceWithAccessoryTerms() {
        return new SearchService(repository, verticalsConfigService, productMappingService, apiProperties,
                new OfferFreshnessService(new OfferFreshnessProperties()),
                GlobalSearchRelevanceTest.properties(List.of("filtre", "diffuseur")), new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
    }

    /**
     * Answers the global search queries: the vertical search, the long tail candidates, the accessory candidates
     * and the fetch of complete products by id. Every query is recorded.
     */
    private List<NativeQuery> stubGlobalSearch(List<Product> vertical, List<Product> longTail,
            List<Product> accessories) {
        Map<String, Product> byId = new java.util.HashMap<>();
        java.util.stream.Stream.of(vertical, longTail, accessories).flatMap(List::stream)
                .forEach(product -> byId.put(String.valueOf(product.getId()), product));
        List<NativeQuery> queries = new java.util.ArrayList<>();
        when(repository.search(any())).thenAnswer(invocation -> {
            NativeQuery query = invocation.getArgument(0);
            queries.add(query);
            if (query.getQuery().isIds()) {
                return hits(query.getQuery().ids().values().stream().map(byId::get).toList());
            }
            if (isVerticalQuery(query)) {
                return hits(vertical);
            }
            if (isAccessoryQuery(query)) {
                return hits(accessories);
            }
            return hits(longTail);
        });
        lenient().when(productMappingService.mapProduct(any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenAnswer(invocation -> {
                    Product product = invocation.getArgument(0);
                    ProductDto dto = mock(ProductDto.class);
                    lenient().when(dto.gtin()).thenReturn(product.getId());
                    return dto;
                });
        return queries;
    }

    private static boolean isVerticalQuery(NativeQuery query) {
        String json = query.getQuery().toString();
        return !query.getQuery().isIds() && !json.contains("\"must_not\":[{\"exists\":{\"field\":\"vertical\"}}");
    }

    private static boolean isAccessoryQuery(NativeQuery query) {
        return !isVerticalQuery(query) && query.getQuery().toString().contains("\"filter\":[{\"bool\":{\"minimum_should_match\":\"1\",\"should\":[{\"intervals\"");
    }

    private static boolean isLongTailQuery(NativeQuery query) {
        return !query.getQuery().isIds() && !isVerticalQuery(query) && !isAccessoryQuery(query);
    }

    private static SearchHits<Product> hits(List<Product> products) {
        List<SearchHit<Product>> hits = new java.util.ArrayList<>();
        float score = products.size();
        for (Product product : products) {
            if (product == null) {
                continue;
            }
            hits.add(new SearchHit<>(Product.DEFAULT_REPO, String.valueOf(product.getId()), null,
                    score--, null, null, null, null, null, null, product));
        }
        return new SearchHitsImpl<>(hits.size(), TotalHitsRelation.EQUAL_TO, products.size(), Duration.ZERO, null,
                null, hits, null, null, null);
    }

    private static List<Long> gtins(List<SearchService.GlobalSearchHit> hits) {
        return hits.stream().map(hit -> hit.product().gtin()).toList();
    }

    private static long now() {
        return System.currentTimeMillis();
    }

    private static final String WEIGHT_FIELD = "attributes.indexed.WEIGHT.numericValue";

    /**
     * Runs a search with the given text and returns the Elasticsearch query sent to the repository.
     */
    private String searchQueryWithText(String text) {
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        searchService.search(org.springframework.data.domain.PageRequest.of(0, 20), null, text, null, null, Market.FR);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(queryCaptor.capture());
        return ((NativeQuery) queryCaptor.getValue()).getQuery().toString();
    }

    /**
     * Runs a search with the given filters and returns the Elasticsearch query sent to the repository.
     */
    private String searchQueryWithFilters(FilterRequestDto filters) {
        SearchHits<Product> emptyHits = new SearchHitsImpl<Product>(0L, TotalHitsRelation.EQUAL_TO, 0.0f,
                java.time.Duration.ZERO, null, null, java.util.Collections.emptyList(), null, null, null);
        when(repository.search(any())).thenReturn(emptyHits);

        searchService.search(org.springframework.data.domain.PageRequest.of(0, 20), null, null, null, filters, Market.FR);

        ArgumentCaptor<org.springframework.data.elasticsearch.core.query.Query> queryCaptor = ArgumentCaptor
                .forClass(org.springframework.data.elasticsearch.core.query.Query.class);
        verify(repository).search(queryCaptor.capture());
        return ((NativeQuery) queryCaptor.getValue()).getQuery().toString();
    }

    @Test
    void search_exclusiveUpperBoundExcludesTheBoundValue() {
        // LOWER_THAN 8 (subcategory "moins de 8 kg"): a product weighing exactly 8 kg must not match (GOU-2586)
        FilterRequestDto.Filter lowerThan8 = new FilterRequestDto.Filter(WEIGHT_FIELD,
                FilterRequestDto.FilterOperator.range, null, null, 8.0, null, true);

        String query = searchQueryWithFilters(new FilterRequestDto(List.of(lowerThan8), null));

        assertThat(query).contains("{\"range\":{\"" + WEIGHT_FIELD + "\":{\"lt\":8.0}}}")
                .doesNotContain("\"lte\":8.0");
    }

    @Test
    void search_exclusiveBoundsInAShouldGroupUseGtAndLt() {
        FilterRequestDto.Filter between8And10 = new FilterRequestDto.Filter(WEIGHT_FIELD,
                FilterRequestDto.FilterOperator.range, null, 8.0, 10.0, true, true);

        String query = searchQueryWithFilters(
                new FilterRequestDto(null, List.of(new FilterRequestDto.FilterGroup(null, List.of(between8And10)))));

        assertThat(query).contains("{\"range\":{\"" + WEIGHT_FIELD + "\":{\"gt\":8.0,\"lt\":10.0}}}");
    }

    @Test
    void search_rangeBoundsStayInclusiveByDefault() {
        // Manual range sliders send neither minExclusive nor maxExclusive
        FilterRequestDto.Filter slider = new FilterRequestDto.Filter(WEIGHT_FIELD,
                FilterRequestDto.FilterOperator.range, null, 8.0, 10.0, null, null);
        FilterRequestDto.Filter explicitInclusive = new FilterRequestDto.Filter("price.minPrice.price",
                FilterRequestDto.FilterOperator.range, null, 100.0, 500.0, false, false);

        String query = searchQueryWithFilters(new FilterRequestDto(List.of(slider, explicitInclusive), null));

        assertThat(query).contains("{\"range\":{\"" + WEIGHT_FIELD + "\":{\"gte\":8.0,\"lte\":10.0}}}")
                .contains("{\"range\":{\"price.minPrice.price\":{\"gte\":100.0,\"lte\":500.0}}}");
    }

    @Test
    void normalizeFilters_keepsTheStricterBoundWhenMergingRanges() {
        FilterRequestDto merged = searchService.normalizeFilters(new FilterRequestDto(List.of(
                new FilterRequestDto.Filter(WEIGHT_FIELD, FilterRequestDto.FilterOperator.range, null, 8.0, 10.0,
                        null, null),
                new FilterRequestDto.Filter(WEIGHT_FIELD, FilterRequestDto.FilterOperator.range, null, 8.0, 10.0,
                        true, null),
                new FilterRequestDto.Filter(WEIGHT_FIELD, FilterRequestDto.FilterOperator.range, null, null, 9.0,
                        null, true)), null));

        // Same lower bound: the exclusive one wins. Lower upper bound: it replaces 10 with its own exclusivity.
        assertThat(merged.filters()).containsExactly(new FilterRequestDto.Filter(WEIGHT_FIELD,
                FilterRequestDto.FilterOperator.range, null, 8.0, 9.0, true, true));
    }

    @Test
    void normalizeFilters_dropsTheExclusivityOfAReplacedBound() {
        FilterRequestDto merged = searchService.normalizeFilters(new FilterRequestDto(List.of(
                new FilterRequestDto.Filter(WEIGHT_FIELD, FilterRequestDto.FilterOperator.range, null, 8.0, 10.0,
                        true, true),
                new FilterRequestDto.Filter(WEIGHT_FIELD, FilterRequestDto.FilterOperator.range, null, 9.0, 9.5,
                        null, null)), null));

        assertThat(merged.filters()).containsExactly(new FilterRequestDto.Filter(WEIGHT_FIELD,
                FilterRequestDto.FilterOperator.range, null, 9.0, 9.5, null, null));
    }

    // GOU-3326: the duplicate pages canonicalised to their master page leave the product lists

    @Test
    void canonicalisingVerticals_followTheFlagOfTheScopedVertical() {
        when(verticalsConfigService.getConfigById("dishwasher")).thenReturn(masterCanonical("dishwasher", true));
        when(verticalsConfigService.getConfigById("oven")).thenReturn(masterCanonical("oven", false));
        when(verticalsConfigService.getConfigById("smartphones")).thenReturn(masterCanonical("smartphones", true));

        assertThat(searchService.canonicalisingVerticals("dishwasher")).containsExactly("dishwasher");
        assertThat(searchService.canonicalisingVerticals("oven")).isEmpty();
        assertThat(searchService.canonicalisingVerticals("smartphones")).isEmpty();
    }

    @Test
    void canonicalisingVerticals_withoutScopeListEveryEnabledVertical_withTheEnvironmentList() {
        MasterCanonicalProperties properties = new MasterCanonicalProperties();
        properties.setEnabledVerticals(new LinkedHashSet<>(List.of("oven")));
        SearchService service = new SearchService(repository, verticalsConfigService, productMappingService,
                apiProperties, new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                properties,
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(
                masterCanonical("dishwasher", true), masterCanonical("oven", false),
                masterCanonical("washing-machine", false), masterCanonical("smartphones", true)));

        assertThat(service.canonicalisingVerticals(null)).containsExactly("dishwasher", "oven");
    }

    @Test
    void canonicalisedDuplicatesQuery_isEmptyWithoutEnabledVertical() {
        assertThat(SearchService.canonicalisedDuplicatesQuery(List.of(), null)).isEmpty();
        assertThat(SearchService.canonicalisedDuplicatesQuery(null, null)).isEmpty();
    }

    @Test
    void canonicalisedDuplicatesQuery_matchesNonMasterPagesOfAGroupOfTheirOwnVertical() {
        Query query = SearchService.canonicalisedDuplicatesQuery(List.of("dishwasher", "oven"), null).orElseThrow();

        assertThat(query.toString()).isEqualTo("Query: {\"bool\":{\"filter\":[{\"term\":{\"duplicateGroup.canonicalised\""
                + ":{\"value\":true}}}],\"minimum_should_match\":\"1\",\"should\":["
                + "{\"bool\":{\"filter\":[{\"term\":{\"vertical\":{\"value\":\"dishwasher\"}}},"
                + "{\"term\":{\"duplicateGroup.vertical\":{\"value\":\"dishwasher\"}}}]}},"
                + "{\"bool\":{\"filter\":[{\"term\":{\"vertical\":{\"value\":\"oven\"}}},"
                + "{\"term\":{\"duplicateGroup.vertical\":{\"value\":\"oven\"}}}]}}]}}");
    }

    private static VerticalConfig masterCanonical(String id, boolean enabled) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setEnabled(true);
        MasterCanonicalConfig masterCanonical = new MasterCanonicalConfig();
        masterCanonical.setEnabled(enabled);
        config.setMasterCanonical(masterCanonical);
        return config;
    }
}
