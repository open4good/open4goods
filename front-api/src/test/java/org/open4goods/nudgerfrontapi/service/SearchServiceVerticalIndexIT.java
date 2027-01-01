package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockingDetails;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.assertj.core.groups.Tuple;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.dto.search.ProductSearchResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationBucketDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.LineSummary;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.VariantPrices;
import org.open4goods.model.product.VariantSummaries;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.MasterCanonicalConfig;
import org.open4goods.model.vertical.SameProductConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.VariantsProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductLineDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.AggType;
import org.open4goods.nudgerfrontapi.dto.search.AggregationResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.elc.NativeQuery;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.index.AliasAction;
import org.springframework.data.elasticsearch.core.index.AliasActionParameters;
import org.springframework.data.elasticsearch.core.index.AliasActions;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.data.elasticsearch.core.query.Query;
import org.springframework.data.elasticsearch.core.query.RuntimeField;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * ADR 0026, lots 3 and 4b: the TV category search served by {@code products-v-tv} gives the page of the global index
 * (hits, order, totals, aggregations, filters, percentiles, excluded products), and so does the navigation of several
 * verticals served by {@code products-verticals}, against a real Elasticsearch. The vertical index uses the
 * production {@code product-mappings.json} with {@code scores} and {@code attributes.indexed} generated as the api's
 * {@code VerticalIndexMappingFactory} does ({@code dynamic: false}, declared keys only). Run by failsafe:
 * {@code mvn -Pit verify -pl front-api -am -Dit.test=SearchServiceVerticalIndexIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class SearchServiceVerticalIndexIT {

    private static final long BASE = 3_000_000_400_000L;
    private static final String SCORE = "scores.ECOSCORE.value";
    private static final String WEIGHT = "attributes.indexed.WEIGHT";
    private static final String RANKING = "scores.ECOSCORE.ranking";
    /** ImpactScore ranking written by the batch: 0 for the worst rated TV, 3 for the best, of 4 rated TVs. */
    private static final Map<Long, Integer> RANKINGS = Map.of(5L, 0, 2L, 1, 1L, 2, 3L, 3);

    private static final String PRICE = "price.minPrice.price";
    private static final String COUNT = "offersCount";
    private static final String CONDITIONS = "price.conditions";
    private static final List<Product> HOODS = new ArrayList<>();

    private static final String PHONES = "smartphones";
    private static final String COLOUR = "attributes.indexed.COLOR.value";
    private static final Map<Long, Product> PHONE_PAGES = new LinkedHashMap<>();
    private static VerticalsConfigService phoneVerticals;

    static ElasticsearchOperations operations;

    private SearchService global;
    private SearchService vertical;
    private VerticalsConfigService verticals;

    @BeforeAll
    static void connect() throws IOException {
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(
                ClientConfiguration.builder().connectedTo(SharedElasticsearchContainer.httpHostAddress()).build()));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(Product.class).createWithMapping();

        long now = System.currentTimeMillis();
        List<Product> tv = List.of(product(1, "tv", 12.0, 9.5, false, now), product(2, "tv", 8.0, 14.0, false, now),
                product(3, "tv", 16.0, 9.5, true, now), product(4, "tv", null, null, false, now),
                product(5, "tv", 4.0, 21.0, false, now));
        save(tv, Product.INDEX_ALIAS);
        List<Product> oven = List.of(product(8, "oven", 15.0, 30.0, false, now), product(9, "oven", 3.0, 31.0, false, now));
        ranked(oven.get(1), 1);
        ranked(oven.get(0), 2);
        save(List.of(product(6, "fridge", 10.0, 40.0, false, now), product(7, "laptop", 5.0, 2.0, false, now)),
                Product.INDEX_ALIAS);
        save(oven, Product.INDEX_ALIAS);
        // products-v-tv holds every TV product, excluded ones included; products-v-fridge is still empty
        save(tv, verticalIndex("tv"));
        verticalIndex("fridge");
        save(oven, verticalIndex("oven"));
        List<Product> dryers = List.of(
                product(20, "dryer", null, null, false, now),
                // Its single French offer has expired, the Austrian one is alive
                austrian(stale(product(21, "dryer", null, null, false, now)), 50.0, ProductCondition.NEW, now),
                austrian(product(22, "dryer", null, null, false, now), 80.0, ProductCondition.OCCASION, now),
                austrian(withoutFrenchOffer(product(23, "dryer", null, null, false, now)), 40.0, ProductCondition.NEW,
                        now - Duration.ofDays(5).toMillis()),
                austrian(withoutFrenchOffer(product(24, "dryer", null, null, false, now)), 60.0, ProductCondition.NEW,
                        now));
        save(dryers, Product.INDEX_ALIAS);
        save(dryers, verticalIndex("dryer"));
        HOODS.addAll(hoods(now));
        save(HOODS, Product.INDEX_ALIAS);
        save(HOODS, verticalIndex("hood"));
        phoneVerticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver());
        phones(now).forEach(page -> PHONE_PAGES.put(page.getId() - BASE, page));
        save(List.copyOf(PHONE_PAGES.values()), Product.INDEX_ALIAS);
        save(List.copyOf(PHONE_PAGES.values()), verticalIndex(PHONES));
    }

    @BeforeEach
    void setUp() {
        verticals = mock(VerticalsConfigService.class);
        List<VerticalConfig> configs = List.of(vertical("tv"), vertical("fridge"), vertical("laptop"),
                vertical("oven"), vertical("dryer"), hoodVertical());
        when(verticals.getConfigsWithoutDefault()).thenReturn(configs);
        configs.forEach(config -> when(verticals.getConfigById(config.getId())).thenReturn(config));
        global = service(new ProductRepository(operations), verticals);
        // laptop is listed but its index is missing
        vertical = service(new ProductRepository(operations, List.of("tv", "fridge", "laptop", "oven", "dryer", "hood")),
                verticals);
    }

    @Test
    void tvCategoryPageIsTheSameOnTheVerticalIndex() {
        AggregationRequestDto aggs = new AggregationRequestDto(List.of(
                new Agg("impact", SCORE, AggType.range, 0.0, 20.0, null, 2.0),
                new Agg("weight", WEIGHT + ".numericValue", AggType.range, 0.0, 30.0, null, 5.0),
                new Agg("weights", WEIGHT + ".value", AggType.terms, null, null, 10, null),
                new Agg("price", "price.minPrice.price", AggType.range, 0.0, 1000.0, null, 100.0)));
        List<FilterRequestDto> filters = List.of(
                new FilterRequestDto(List.of(), List.of()),
                filters(new Filter(SCORE, FilterOperator.range, null, 6.0, null, null, null)),
                filters(new Filter(WEIGHT + ".value", FilterOperator.term, List.of("9.5"), null, null, null, null)),
                // Admin view: the excluded products too
                filters(new Filter("excluded", FilterOperator.term, List.of("true", "false"), null, null, null, null)));

        for (FilterRequestDto filter : filters) {
            for (Sort.Direction direction : Sort.Direction.values()) {
                for (String field : List.of(SCORE, WEIGHT + ".numericValue", "price.minPrice.price")) {
                    PageRequest page = PageRequest.of(0, 3, Sort.by(direction, field));
                    SearchService.SearchResult expected = global.search(page, "tv", null, aggs, filter, Market.FR);
                    SearchService.SearchResult actual = vertical.search(page, "tv", null, aggs, filter, Market.FR);

                    assertThat(ids(actual)).as("%s %s %s", filter, direction, field).isEqualTo(ids(expected))
                            .isNotEmpty();
                    assertThat(actual.hits().getTotalHits()).isEqualTo(expected.hits().getTotalHits());
                    assertThat(actual.aggregations()).isEqualTo(expected.aggregations());
                }
            }
        }
    }

    @Test
    void listedVerticalReadsItsIndex_missingIndexReadsTheGlobalIndex() {
        assertThat(ids(vertical.search(PageRequest.of(0, 10), "fridge", null, null, null, Market.FR))).isEmpty();
        assertThat(ids(global.search(PageRequest.of(0, 10), "fridge", null, null, null, Market.FR))).containsExactly(BASE + 6);
        // The percentile is read on the vertical index too: no ranked fridge there, no product
        assertThat(ids(vertical.search(PageRequest.of(0, 10), "fridge", null, null, percentile(0.0, 100.0), Market.FR))).isEmpty();

        assertThat(ids(vertical.search(PageRequest.of(0, 10), "laptop", null, null, null, Market.FR))).containsExactly(BASE + 7);
    }

    /**
     * The percentile is a {@code range} on {@code ranking}, bounded by {@code absolute.count} of the vertical, which a
     * vertical index does not map: {@code count * from / 100 <= ranking < count * to / 100}.
     */
    @Test
    void percentileIsARangeOnTheRankingOfTheVertical() {
        Map<List<Double>, List<Long>> expected = Map.of(
                // ranking >= 2 and < 4: products 1 and 3, the excluded 3 left out by default
                List.of(50.0, 100.0), List.of(BASE + 1),
                // ranking >= 0 and < 2
                List.of(0.0, 50.0), List.of(BASE + 2, BASE + 5),
                // ranking >= 1 and < 3.2
                List.of(25.0, 80.0), List.of(BASE + 1, BASE + 2));
        expected.forEach((bounds, ids) -> {
            FilterRequestDto filter = percentile(bounds.get(0), bounds.get(1));
            PageRequest page = PageRequest.of(0, 10, Sort.by(Sort.Direction.ASC, "price.minPrice.price"));
            assertThat(ids(vertical.search(page, "tv", null, null, filter, Market.FR))).as("%s", bounds)
                    .containsExactlyElementsOf(ids);
            assertThat(ids(global.search(page, "tv", null, null, filter, Market.FR))).as("%s", bounds)
                    .containsExactlyElementsOf(ids);
        });
        // A bound alone keeps its default for the other one; the vertical comes from the filter as well
        assertThat(ids(vertical.search(PageRequest.of(0, 10, Sort.by("price.minPrice.price")), null, null, null,
                new FilterRequestDto(List.of(verticalFilter("tv"), new Filter(RANKING, FilterOperator.rankingPercentile,
                        null, null, 50.0, null, null)), List.of()), Market.FR))).containsExactly(BASE + 2, BASE + 5);
        // Rankings are per vertical: across two verticals no product is in a percentile
        assertThat(ids(vertical.search(PageRequest.of(0, 10), null, null, null, new FilterRequestDto(
                List.of(verticalFilter("tv", "oven"), new Filter(RANKING, FilterOperator.rankingPercentile, null, 0.0,
                        100.0, null, null)), List.of()), Market.FR))).isEmpty();
    }

    /** GOU-5744: the rank of the reserved places is read on the mapping of the vertical index, as on the global one. */
    @Test
    void reservedPlacesComeFirstOnTheVerticalIndex() {
        PageRequest bestFirst = PageRequest.of(0, 10, Sort.by(Sort.Order.desc(SCORE)));
        assertThat(ids(vertical.search(bestFirst, "oven", null, null, null, Market.FR)))
                .containsExactly(BASE + 8, BASE + 9);

        // The scores of this fixture are version 1, which never reserves places: the rule alone is turned on
        ImpactScoreConfig reserving = spy(verticals.getConfigById("oven").getImpactScoreConfig());
        doReturn(new ImpactScoreReservedPlaces()).when(reserving).reservedPlaces();
        verticals.getConfigById("oven").setImpactScoreConfig(reserving);

        for (SearchService service : List.of(vertical, global)) {
            assertThat(ids(service.search(bestFirst, "oven", null, null, null, Market.FR)))
                    .containsExactly(BASE + 9, BASE + 8);
        }
    }

    /** Rank among the two ranked ovens, the first one holding the only reserved place. */
    private static void ranked(Product product, int position) {
        EcoScoreRanking ranking = new EcoScoreRanking();
        ranking.setGlobalCount(2);
        ranking.setGlobalPosition(position);
        ranking.setReservedCount(1L);
        product.setRanking(ranking);
        product.ecoscore().setRanking(2 - position);
    }

    /**
     * Navigation of several verticals (category hubs, {@code CategoriesController}): a search without vertical and a
     * {@code vertical} filter reads {@code products-verticals} when every vertical has its index, else the global index.
     */
    @Test
    void severalVerticalsReadTheCommonAliasWhenEveryIndexExists() {
        PageRequest page = PageRequest.of(0, 10, Sort.by(Sort.Order.desc(SCORE)));
        FilterRequestDto tvAndOven = filters(verticalFilter("tv", "oven"));
        SearchService.SearchResult expected = global.search(page, null, null, null, tvAndOven, Market.FR);
        SearchService.SearchResult actual = vertical.search(page, null, null, null, tvAndOven, Market.FR);
        assertThat(ids(actual)).isEqualTo(ids(expected)).containsExactly(BASE + 8, BASE + 1, BASE + 2, BASE + 5,
                BASE + 9, BASE + 4);
        assertThat(actual.hits().getTotalHits()).isEqualTo(expected.hits().getTotalHits());

        // products-v-fridge is empty: read on products-verticals, the fridge is missing
        assertThat(ids(vertical.search(page, null, null, null, filters(verticalFilter("tv", "fridge")), Market.FR)))
                .doesNotContain(BASE + 6).contains(BASE + 1);
        // laptop has no index yet: the global index serves the read
        assertThat(ids(vertical.search(page, null, null, null, filters(verticalFilter("tv", "laptop")), Market.FR)))
                .contains(BASE + 7, BASE + 1);
    }

    /** GOU-5127: each count is the total of the search with the same filters, whatever the other counts are. */
    @Test
    void countsAreTheTotalsOfTheSearch() {
        Filter cheap = new Filter("price.minPrice.price", FilterOperator.range, null, null, 299.0, null, true);
        Filter used = new Filter("price.conditions", FilterOperator.term, List.of("OCCASION"), null, null, null, null);
        Filter best = percentile(50.0, 100.0).filters().getFirst();
        Map<String, FilterRequestDto> filters = new LinkedHashMap<>();
        filters.put("all", null);
        filters.put("empty", new FilterRequestDto(null, null));
        filters.put("price", filters(cheap));
        filters.put("price-inclusive", filters(new Filter("price.minPrice.price", FilterOperator.range, null, null,
                299.0, null, null)));
        filters.put("condition", filters(used));
        filters.put("impact-best", filters(best));
        filters.put("impact-worst", percentile(0.0, 50.0));
        filters.put("impact-value", filters(new Filter(SCORE, FilterOperator.range, null, 6.0, null, null, null)));
        filters.put("attribute", filters(new Filter(WEIGHT + ".numericValue", FilterOperator.range, null, 10.0, null,
                null, null)));
        filters.put("attribute-text", filters(new Filter(WEIGHT + ".value", FilterOperator.term, List.of("9.5"), null,
                null, null, null)));
        filters.put("groups", new FilterRequestDto(List.of(), List.of(
                new FilterRequestDto.FilterGroup(List.of(), List.of(best, used)),
                new FilterRequestDto.FilterGroup(List.of(cheap), List.of()))));
        Map<String, Long> expected = Map.ofEntries(Map.entry("all", 4L), Map.entry("empty", 4L),
                Map.entry("price", 1L), Map.entry("price-inclusive", 2L), Map.entry("condition", 1L),
                Map.entry("impact-best", 1L), Map.entry("impact-worst", 2L), Map.entry("impact-value", 2L),
                Map.entry("attribute", 2L), Map.entry("attribute-text", 1L), Map.entry("groups", 1L));
        assertCounts(filters, expected);

        // Admin view: this count reads the excluded products too, the others still leave them out
        filters.put("moderation", new FilterRequestDto(List.of(), List.of(new FilterRequestDto.FilterGroup(List.of(),
                List.of(new Filter("excludedCauses", FilterOperator.term, List.of("test"), null, null, null, null),
                        best)))));
        Map<String, Long> withModeration = new LinkedHashMap<>(expected);
        withModeration.put("moderation", 2L);
        assertCounts(filters, withModeration);
    }

    private void assertCounts(Map<String, FilterRequestDto> filters, Map<String, Long> expected) {
        for (SearchService service : List.of(global, vertical)) {
            Map<String, Long> counts = service.countProducts("tv", Edition.FR_FR, filters, false);
            assertThat(counts).containsExactlyInAnyOrderEntriesOf(expected);
            assertThat(counts.keySet()).containsExactlyElementsOf(filters.keySet());
            filters.forEach((key, filter) -> assertThat(service.search(PageRequest.of(0, 1), "tv", null, null, filter, Market.FR)
                    .hits().getTotalHits()).as(key).isEqualTo(counts.get(key)));
        }
    }

    /**
     * GOU-5127: one Elasticsearch request for 20 counts, without any hit. The first percentile filter of a vertical
     * also reads its number of ranked products, kept in memory for the next calls and for the search.
     */
    @Test
    void twentyCountsAreOneRequest() {
        ElasticsearchOperations spied = spy(operations);
        SearchService service = service(new ProductRepository(spied, List.of("tv")), verticals);
        Map<String, FilterRequestDto> filters = new LinkedHashMap<>();
        for (int i = 0; i < 10; i++) {
            filters.put("price-" + i, filters(new Filter("price.minPrice.price", FilterOperator.range, null,
                    100.0 * i, null, null, null)));
            filters.put("impact-" + i, percentile(10.0 * i, 100.0));
        }

        assertThat(service.countProducts("tv", Edition.FR_FR, filters, false)).hasSize(20);
        verify(spied, times(2)).search(any(Query.class), eq(Product.class), any(IndexCoordinates.class));

        clearInvocations(spied);
        assertThat(service.countProducts("tv", Edition.FR_FR, filters, false)).hasSize(20);
        ArgumentCaptor<Query> request = ArgumentCaptor.forClass(Query.class);
        verify(spied).search(request.capture(), eq(Product.class), eq(IndexCoordinates.of("products-v-tv")));
        verify(spied, times(1)).search(any(Query.class), eq(Product.class), any(IndexCoordinates.class));
        assertThat(request.getValue().getMaxResults()).isZero();

        clearInvocations(spied);
        assertThat(service.countProducts("tv", Edition.FR_FR, Map.of(), false)).isEmpty();
        verifyNoInteractions(spied);
    }

    /**
     * GOU-5238: indexed at 10, 20, 40 and 50 EUR for the TVs 1, 2, 4 and 5 at the French electricity price, the usage
     * cost is filtered, counted and aggregated at the Belgian one, twice as high here.
     */
    @Test
    void usageCostIsSearchedAtTheElectricityPriceOfTheMarket() {
        VerticalConfig tv = verticals.getConfigById("tv");
        tv.setAverageKwhCost(0.2);
        tv.setAverageKwhCostByMarket(Map.of(Market.BE, 0.4));
        AggregationRequestDto aggs = new AggregationRequestDto(List.of(
                new Agg("cost", UsageCostConversion.FIELD, AggType.range, 0.0, null, null, 20.0)));
        FilterRequestDto atLeast40 = filters(new Filter(UsageCostConversion.FIELD, FilterOperator.range, null, 40.0,
                null, null, null));
        PageRequest page = PageRequest.of(0, 10);

        ProductSearchResponseDto french = global.searchProducts(page, Set.of(), aggs, Edition.FR_FR, "tv", null,
                atLeast40, false);
        ProductSearchResponseDto belgian = global.searchProducts(page, Set.of(), aggs, Edition.FR_BE, "tv", null,
                atLeast40, false);

        assertThat(french.products().page().totalElements()).isEqualTo(2);
        assertThat(belgian.products().page().totalElements()).isEqualTo(3);
        Map<String, FilterRequestDto> choice = Map.of("cost", atLeast40);
        assertThat(global.countProducts("tv", Edition.FR_FR, choice, false)).containsExactly(Map.entry("cost", 2L));
        assertThat(global.countProducts("tv", Edition.FR_BE, choice, false)).containsExactly(Map.entry("cost", 3L));
        assertThat(french.aggregations().getFirst().max()).isEqualTo(50.0);
        assertThat(belgian.aggregations().getFirst().max()).isEqualTo(100.0);
        assertThat(belgian.aggregations().getFirst().buckets()).filteredOn(b -> !b.missing() && b.count() > 0)
                .extracting(AggregationBucketDto::key).containsExactly("40.0", "80.0", "100.0");
    }

    /**
     * GOU-4375: each edition lists the products living in France and those offered on its market, and sorts, filters,
     * counts and aggregates the prices of its market only, under the public field names.
     */
    @Test
    void pricesAreSearchedOnTheMarketOfTheEdition() {
        PageRequest byPrice = PageRequest.of(0, 10, Sort.by("price.minPrice.price"));
        AggregationRequestDto aggs = new AggregationRequestDto(List.of(
                new Agg("price", "price.minPrice.price", AggType.range, 0.0, null, null, 100.0),
                new Agg("condition", "price.conditions", AggType.terms, null, null, 10, null)));
        FilterRequestDto atMost70 = filters(new Filter("price.minPrice.price", FilterOperator.range, null, null, 70.0,
                null, null));
        FilterRequestDto offered = filters(new Filter("offersCount", FilterOperator.range, null, 1.0, null, null, null));
        for (SearchService service : List.of(global, vertical)) {
            SearchService.SearchResult french = service.search(byPrice, "dryer", null, aggs, null, Market.FR);
            assertThat(ids(french)).containsExactly(BASE + 20, BASE + 22);
            assertThat(french.aggregations().getFirst().min()).isEqualTo(2099.0);

            // The products without Austrian offer come last, without price
            SearchService.SearchResult austrian = service.search(byPrice, "dryer", null, aggs, null, Market.AT);
            assertThat(ids(austrian)).containsExactly(BASE + 21, BASE + 24, BASE + 22, BASE + 20);
            assertThat(austrian.aggregations()).extracting(AggregationResponseDto::field)
                    .containsExactly("price.minPrice.price", "price.conditions");
            assertThat(austrian.aggregations().getFirst().min()).isEqualTo(50.0);
            assertThat(austrian.aggregations().getFirst().max()).isEqualTo(80.0);
            assertThat(austrian.aggregations().getLast().buckets()).filteredOn(b -> !b.missing())
                    .extracting(AggregationBucketDto::key, AggregationBucketDto::count)
                    .containsExactlyInAnyOrder(tuple("NEW", 2L), tuple("OCCASION", 1L));

            assertThat(ids(service.search(byPrice, "dryer", null, null, atMost70, Market.AT)))
                    .containsExactly(BASE + 21, BASE + 24);
            assertThat(ids(service.search(byPrice, "dryer", null, null, atMost70, Market.FR))).isEmpty();
            assertThat(ids(service.search(byPrice, "dryer", null, null, offered, Market.AT)))
                    .containsExactly(BASE + 21, BASE + 24, BASE + 22);

            // No Belgian offer at all: the French catalogue, and no product at any price
            assertThat(ids(service.search(byPrice, "dryer", null, null, null, Market.BE)))
                    .containsExactlyInAnyOrder(BASE + 20, BASE + 22);
            assertThat(ids(service.search(byPrice, "dryer", null, null, offered, Market.BE))).isEmpty();

            Map<String, FilterRequestDto> choices = new LinkedHashMap<>();
            choices.put("all", null);
            choices.put("cheap", atMost70);
            assertThat(service.countProducts("dryer", Edition.DE_AT, choices, false))
                    .containsExactlyInAnyOrderEntriesOf(Map.of("all", 4L, "cheap", 2L));
            assertThat(service.countProducts("dryer", Edition.FR_FR, choices, false))
                    .containsExactlyInAnyOrderEntriesOf(Map.of("all", 2L, "cheap", 0L));
        }
    }

    /**
     * GOU-5504: the price, the number of offers and the conditions that Elasticsearch filters, sorts and counts are those
     * of the page ({@link OfferFreshnessService#freshPrices(Product, Market, boolean)}), read here for each product.
     */
    @Test
    void theJoinedListAgreesWithThePageOnEveryProduct() {
        for (Edition edition : List.of(Edition.FR_FR, Edition.FR_BE)) {
            Market market = edition.market();
            Map<Long, AggregatedPrices> listed = joinedList(market);
            Map<String, FilterRequestDto> filters = new LinkedHashMap<>();
            Map<String, Predicate<AggregatedPrices>> rules = new LinkedHashMap<>();
            filters.put("all", null);
            rules.put("all", prices -> true);
            for (Double min : Arrays.asList(null, 180.0, 220.0, 250.5)) {
                for (Double max : Arrays.asList(null, 180.0, 220.0, 300.0)) {
                    for (boolean exclusive : List.of(false, true)) {
                        if (min == null && max == null || min != null && max != null && min > max) {
                            continue;
                        }
                        String key = "price " + min + " " + max + " " + exclusive;
                        filters.put(key, filters(new Filter(PRICE, FilterOperator.range, null, min, max, exclusive,
                                exclusive)));
                        rules.put(key, prices -> prices != null && prices.getMinPrice() != null
                                && in(prices.getMinPrice().getPrice(), min, max, exclusive));
                    }
                }
            }
            for (Double min : Arrays.asList(null, 0.0, 1.0, 1.5, 2.0, 3.0, 4.0)) {
                for (Double max : Arrays.asList(null, 1.0, 2.0, 2.5, 3.0)) {
                    for (boolean exclusive : List.of(false, true)) {
                        if (min == null && max == null || min != null && max != null && min > max) {
                            continue;
                        }
                        String key = "count " + min + " " + max + " " + exclusive;
                        filters.put(key, filters(new Filter(COUNT, FilterOperator.range, null, min, max, exclusive,
                                exclusive)));
                        rules.put(key, prices -> hasOffer(prices)
                                && in(prices.getOffers().size(), min, max, exclusive));
                    }
                }
            }
            filters.put("prices", filters(new Filter(PRICE, FilterOperator.term, List.of("220", "300"), null, null, null,
                    null)));
            rules.put("prices", prices -> prices != null && prices.getMinPrice() != null
                    && List.of(220.0, 300.0).contains(prices.getMinPrice().getPrice()));
            for (ProductCondition condition : ProductCondition.values()) {
                filters.put(condition.name(), filters(new Filter(CONDITIONS, FilterOperator.term,
                        List.of(condition.name()), null, null, null, null)));
                rules.put(condition.name(), prices -> prices != null && prices.getConditions().contains(condition));
            }

            Map<String, Long> counts = vertical.countProducts("hood", edition, filters, true);
            filters.forEach((key, filter) -> {
                Set<Long> expected = listed.entrySet().stream().filter(entry -> rules.get(key).test(entry.getValue()))
                        .map(Map.Entry::getKey).collect(Collectors.toSet());
                assertThat(joinedIds(PageRequest.of(0, 50), edition, filter)).as("%s %s", market, key)
                        .containsExactlyInAnyOrderElementsOf(expected);
                assertThat(counts.get(key)).as("%s %s", market, key).isEqualTo(expected.size());
            });

            Map<Long, Double> prices = new HashMap<>();
            Map<Long, Double> offers = new HashMap<>();
            listed.forEach((id, fresh) -> {
                prices.put(id, hasOffer(fresh) ? fresh.getMinPrice().getPrice() : null);
                offers.put(id, hasOffer(fresh) ? (double) fresh.getOffers().size() : null);
            });
            for (Sort.Direction direction : Sort.Direction.values()) {
                Comparator<Double> order = Comparator.nullsLast(direction.isAscending()
                        ? Comparator.<Double>naturalOrder() : Comparator.<Double>reverseOrder());
                assertThat(joinedIds(PageRequest.of(0, 50, Sort.by(direction, PRICE)), edition, null))
                        .as("%s price %s", market, direction).hasSameSizeAs(listed.keySet())
                        .isSortedAccordingTo(Comparator.comparing(prices::get, order));
                assertThat(joinedIds(PageRequest.of(0, 50, Sort.by(direction, COUNT)), edition, null))
                        .as("%s offers %s", market, direction).hasSameSizeAs(listed.keySet())
                        .isSortedAccordingTo(Comparator.comparing(offers::get, order));
            }
        }
    }

    /** GOU-5504: the three cases of the plan, on the filter bar as well. */
    @Test
    void theJoinedListShowsTheBestOfferOfThePageAndItsTwins() {
        AggregationRequestDto aggs = new AggregationRequestDto(List.of(
                new Agg("price", PRICE, AggType.range, null, null, null, 100.0),
                new Agg("conditions", CONDITIONS, AggType.terms, null, null, 10, null),
                new Agg("offers", COUNT, AggType.range, null, null, null, 1.0)));

        ProductSearchResponseDto response = mapped(vertical(operations)).searchProducts(
                PageRequest.of(0, 50, Sort.by(PRICE)), Set.of(), aggs, Edition.FR_FR, "hood", null, null, true);
        assertThat(response.products().data()).extracting(ProductDto::gtin).containsExactly(
                // The head without own offer, at 230 EUR by its twin: neither its dead price of 100 EUR nor its 3 offers
                BASE + 35, BASE + 33, BASE + 34, BASE + 32, BASE + 39, BASE + 31, BASE + 40,
                BASE + 45, BASE + 37);
        // Under the names of the request
        assertThat(response.aggregations()).extracting(AggregationResponseDto::field)
                .containsExactly(PRICE, CONDITIONS, COUNT);
        assertThat(response.aggregations().get(0).min()).isEqualTo(180.0);
        assertThat(response.aggregations().get(0).max()).isEqualTo(900.0);
        assertThat(buckets(response, 0)).containsExactlyInAnyOrder(tuple("100.0", 1L), tuple("200.0", 4L),
                tuple("300.0", 3L), tuple("900.0", 1L));
        assertThat(buckets(response, 1)).containsExactlyInAnyOrder(tuple("NEW", 9L), tuple("OCCASION", 3L));
        assertThat(buckets(response, 2)).containsExactlyInAnyOrder(tuple("1.0", 3L), tuple("2.0", 5L),
                tuple("5.0", 1L));
    }

    /**
     * GOU-5504: without a vertical whose joined view is on, the parameter changes neither the request nor the result; in
     * such a vertical, a search is still one request.
     */
    @Test
    void theRequestIsTheSameWhereTheJoinedViewIsOff() {
        ElasticsearchOperations spied = spy(operations);
        SearchService service = mapped(vertical(spied));
        AggregationRequestDto aggs = new AggregationRequestDto(List.of(
                new Agg("price", PRICE, AggType.range, null, null, null, 100.0),
                new Agg("conditions", CONDITIONS, AggType.terms, null, null, 10, null)));
        FilterRequestDto filter = filters(new Filter(PRICE, FilterOperator.range, null, 1.0, 900.0, null, null));
        for (String id : List.of("tv", "dryer")) {
            for (Edition edition : List.of(Edition.FR_FR, Edition.FR_BE)) {
                List<String> requests = new ArrayList<>();
                List<Object> answers = new ArrayList<>();
                for (boolean joinedOffers : List.of(false, true)) {
                    clearInvocations(spied);
                    answers.add(service.searchProducts(PageRequest.of(0, 5, Sort.by(PRICE)), Set.of(), aggs, edition, id,
                            "offer", filter, joinedOffers));
                    answers.add(service.countProducts(id, edition, Map.of("a", filter), joinedOffers));
                    requests.add(requests(spied, 2));
                }
                assertThat(requests.get(1)).isEqualTo(requests.get(0)).doesNotContain("twins", "joined");
                assertThat(answers.subList(2, 4)).isEqualTo(answers.subList(0, 2));
            }
        }

        clearInvocations(spied);
        service.searchProducts(PageRequest.of(0, 5, Sort.by(PRICE)), Set.of(), aggs, Edition.FR_FR, "hood", null, filter,
                true);
        assertThat(requests(spied, 1)).contains("joinedPrice", "joinedConditions").doesNotContain("joinedOffersCount");
        // The global index has no computed field: a missing vertical index gives the list without joined view
        assertThat(global.searchProducts(PageRequest.of(0, 50), Set.of(), null, Edition.FR_FR, "hood", null, null, true)
                .products().page().totalElements())
                .isEqualTo(ids(global.search(PageRequest.of(0, 50), "hood", null, null, null, Market.FR)).size());
    }

    /** GOU-5504: one page per product, but the GTIN typed as the query still finds its page. */
    @Test
    void theJoinedListLeavesTheTwinsOutAndKeepsTheDuplicatesWithoutProof() {
        assertThat(joinedIds(PageRequest.of(0, 50), Edition.FR_FR, null)).doesNotContain(BASE + 36).contains(BASE + 37);
        assertThat(ids(vertical.search(PageRequest.of(0, 50), "hood", null, null, null, Market.FR)))
                .doesNotContain(BASE + 36, BASE + 37);
        assertThat(mapped(vertical(operations)).searchProducts(PageRequest.of(0, 5), Set.of(), null, Edition.FR_FR,
                "hood", String.valueOf(BASE + 36), null, true).products().data()).extracting(ProductDto::gtin)
                .contains(BASE + 36);
    }

    /**
     * GOU-5504, accepted gap: the best offer of the page itself has expired, another one is fresh, and its twins count.
     * The index only knows the expired one, so the list shows the best offer of the twins while the page shows its own,
     * until {@code PriceExpirySweepService} of the api writes the new best offer (every 30 minutes).
     */
    @Test
    void theListIgnoresTheOtherOffersOfAPageWhoseBestOneHasExpired() {
        long now = System.currentTimeMillis();
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = twins(hood(46, now, offer(100, now - Duration.ofDays(20).toMillis()), offer(200, fresh)), now,
                offer(250, fresh));
        AggregatedPrices page = new OfferFreshnessService(new OfferFreshnessProperties()).freshPrices(product, Market.FR,
                true);
        assertThat(page.getMinPrice().getPrice()).isEqualTo(200);
        assertThat(page.getOffers()).hasSize(2);
        String index = "products-v-hood";
        save(List.of(product), index);
        try {
            assertThat(joinedIds(PageRequest.of(0, 50), Edition.FR_FR, filters(new Filter(PRICE, FilterOperator.range,
                    null, 250.0, 250.0, null, null)))).contains(product.getId());
            for (double price : List.of(100.0, 200.0)) {
                assertThat(joinedIds(PageRequest.of(0, 50), Edition.FR_FR, filters(new Filter(PRICE, FilterOperator.range,
                        null, price, price, null, null)))).doesNotContain(product.getId());
            }
            assertThat(joinedIds(PageRequest.of(0, 50), Edition.FR_FR, filters(new Filter(COUNT, FilterOperator.range,
                    null, 1.0, 1.0, null, null)))).contains(product.getId());
        } finally {
            operations.delete(String.valueOf(product.getId()), IndexCoordinates.of(index));
            operations.indexOps(IndexCoordinates.of(index)).refresh();
        }
    }

    /**
     * GOU-5705: offers seen 5 days ago whose {@code expiresAt} is in the future still give the price and the count of
     * the joined list (runtime fields {@code ownExpires} and {@code twinsExpires}), as the page shows them; a page whose
     * only offer expired an hour ago leaves the list.
     */
    @Test
    void theJoinedListKeepsTheOffersOfAFutureExpiresAt() {
        long now = System.currentTimeMillis();
        long seen = now - Duration.ofDays(5).toMillis();
        long expiresAt = now + Duration.ofDays(3).toMillis();
        Product product = twins(hood(47, seen, expiring(offer(170, seen), expiresAt)), now,
                expiring(offer(160, seen), expiresAt));
        Product expired = hood(48, seen, expiring(offer(150, seen), now - Duration.ofHours(1).toMillis()));
        AggregatedPrices page = new OfferFreshnessService(new OfferFreshnessProperties()).freshPrices(product, Market.FR,
                true);
        assertThat(page.getMinPrice().getPrice()).isEqualTo(160);
        assertThat(page.getOffers()).hasSize(2);
        String index = "products-v-hood";
        save(List.of(product, expired), index);
        try {
            assertThat(joinedIds(PageRequest.of(0, 50), Edition.FR_FR, null)).contains(product.getId())
                    .doesNotContain(expired.getId());
            assertThat(joinedIds(PageRequest.of(0, 50), Edition.FR_FR, filters(new Filter(PRICE, FilterOperator.range,
                    null, 160.0, 160.0, null, null)))).contains(product.getId());
            assertThat(joinedIds(PageRequest.of(0, 50), Edition.FR_FR, filters(new Filter(PRICE, FilterOperator.range,
                    null, 170.0, 170.0, null, null)))).doesNotContain(product.getId());
            assertThat(joinedIds(PageRequest.of(0, 50), Edition.FR_FR, filters(new Filter(COUNT, FilterOperator.range,
                    null, 2.0, 2.0, null, null)))).contains(product.getId());
        } finally {
            for (Product saved : List.of(product, expired)) {
                operations.delete(String.valueOf(saved.getId()), IndexCoordinates.of(index));
            }
            operations.indexOps(IndexCoordinates.of(index)).refresh();
        }
    }

    /**
     * GOU-5504: the head excluded since the last batch leaves the list, and its twin comes back with the next batch only,
     * joined view or not: the duplicates of an excluded master wait for it as well.
     */
    @Test
    void theTwinOfAnExcludedHeadWaitsForTheNextBatchAsToday() {
        SearchService service = mapped(vertical(operations));
        FilterRequestDto price = filters(new Filter(PRICE, FilterOperator.range, null, 184.0, 191.0, null, null));
        for (boolean joinedOffers : List.of(false, true)) {
            assertThat(service.searchProducts(PageRequest.of(0, 50), Set.of(), null, Edition.FR_FR, "hood", null, null,
                    joinedOffers).products().data()).extracting(ProductDto::gtin).isNotEmpty()
                    .doesNotContain(BASE + 42, BASE + 43);
            assertThat(service.countProducts("hood", Edition.FR_FR, Map.of("a", price), joinedOffers))
                    .containsEntry("a", 0L);
        }
    }

    /** ADR 0027, section 4: without canonical to the master, no page leaves the list, and the head has its twins' price. */
    @Test
    void theJoinedListKeepsEveryPageWithoutMasterCanonical() {
        VerticalsConfigService config = onlyVertical("hood");
        config.getConfigById("hood").getMasterCanonical().setEnabled(false);
        ProductMappingService mapping = mock(ProductMappingService.class);
        when(mapping.mapProduct(any(), any(), any(), anyBoolean(), anyBoolean())).thenAnswer(call -> new ProductDto(
                call.<Product>getArgument(0).getId(), null, null, null, null, null, null, null, null, null, null, null,
                null));

        assertThat(service(vertical(operations), config, mapping).searchProducts(PageRequest.of(0, 50, Sort.by(PRICE)),
                Set.of(), null, Edition.FR_FR, "hood", null, null, true).products().data())
                .extracting(ProductDto::gtin).contains(BASE + 32, BASE + 36, BASE + 37, BASE + 43);
    }

    /** GOU-5504: the global search and the suggestions show the price of the page, without computed field. */
    @Test
    void theGlobalSearchAndTheSuggestionsShowTheJoinedPrice() {
        ElasticsearchOperations spied = spy(operations);
        SearchService service = mapped(vertical(spied));
        service.initializeSuggestIndex();
        Map<Long, AggregatedPrices> listed = joinedList(Market.FR);

        SearchService.GlobalSearchResult result = service.globalSearch("zephyr", Edition.FR_FR, null,
                Sort.by(PRICE), null, true);
        assertThat(result.verticalGroups()).singleElement().satisfies(group -> assertThat(group.results())
                .extracting(hit -> hit.product().gtin()).hasSameSizeAs(listed.keySet())
                .containsExactlyInAnyOrderElementsOf(listed.keySet())
                .isSortedAccordingTo(Comparator.comparing(id -> listed.get(id).getMinPrice().getPrice())));
        assertThat(service.globalSearch("zephyr", Edition.FR_FR, filters(new Filter(PRICE, FilterOperator.range, null,
                null, 230.0, null, null)), Sort.unsorted(), null, true).verticalGroups().getFirst().results())
                .extracting(hit -> hit.product().gtin())
                .containsExactlyInAnyOrder(BASE + 32, BASE + 33, BASE + 34, BASE + 35);

        List<SearchService.ProductSuggestHit> suggestions = service.suggest("zephyr h32", Edition.FR_FR, true)
                .productMatches();
        assertThat(suggestions).singleElement().extracting(SearchService.ProductSuggestHit::bestPrice).isEqualTo(230.0);
        assertThat(service.suggest("zephyr h32", Edition.FR_FR, false).productMatches()).isEmpty();
        assertThat(mockingDetails(spied).getInvocations().toString()).doesNotContain("joinedPrice");

        // On nowhere: the same requests with and without the parameter
        SearchService off = service(new ProductRepository(spied, List.of("tv")), onlyVertical("tv"));
        List<String> requests = new ArrayList<>();
        for (boolean joinedOffers : List.of(false, true)) {
            clearInvocations(spied);
            off.globalSearch("offer", Edition.FR_FR, null, Sort.by(PRICE), null, joinedOffers);
            off.suggest("offer", Edition.FR_FR, joinedOffers);
            requests.add(requests(spied, (int) mockingDetails(spied).getInvocations().stream()
                    .filter(call -> call.getMethod().getName().equals("search")).count()));
        }
        assertThat(requests.get(1)).isEqualTo(requests.get(0)).doesNotContain("twins");
    }

    /**
     * GOU-5763: with the lines on, a list holds one entry per line, and its sort, its price, budget, condition and count
     * filters and its counts read the value that the card shows ({@link ProductVariantsService#card}), for every product
     * and every bucket.
     */
    @Test
    void theListOfLinesSortsFiltersAndCountsTheValuesOfItsCards() {
        Map<String, FilterRequestDto> filters = new LinkedHashMap<>();
        Map<String, List<Long>> expected = new LinkedHashMap<>();
        for (List<String> bucket : List.of(List.<String>of(), List.of("NEW"), List.of("OCCASION", "REFURBISHED"))) {
            ProductCondition only = bucket.isEmpty() ? null : ProductCondition.valueOf(bucket.getFirst());
            List<Filter> asked = bucket.isEmpty() ? List.of()
                    : List.of(new Filter(CONDITIONS, FilterOperator.term, bucket, null, null, null, null));
            Map<Long, Double> prices = new LinkedHashMap<>();
            Map<Long, Integer> counts = new HashMap<>();
            for (long id : List.of(50L, 53L, 55L, 56L, 57L, 58L)) {
                ProductLineDto card = card(PHONE_PAGES.get(id), only);
                AggregatedPrices own = PHONE_PAGES.get(id).getPrice();
                boolean matches = only == null || (card == null ? own.getConditions().contains(only)
                        : card.bestPrice() != null);
                if (matches) {
                    prices.put(id, card == null ? own.getMinPrice().getPrice() : card.bestPrice().price());
                    counts.put(id, card == null ? own.getOffers().size() : card.offersCount());
                }
            }
            List<Long> cheapestFirst = prices.entrySet().stream().sorted(Map.Entry.comparingByValue())
                    .map(Map.Entry::getKey).toList();
            FilterRequestDto condition = new FilterRequestDto(asked, List.of());
            assertThat(lineIds(PageRequest.of(0, 50, Sort.by(PRICE)), condition)).as("%s", bucket)
                    .containsExactlyElementsOf(cheapestFirst);
            assertThat(lineIds(PageRequest.of(0, 50, Sort.by(Sort.Direction.DESC, PRICE)), condition))
                    .containsExactlyElementsOf(cheapestFirst.reversed());
            filters.put("all " + bucket, condition);
            expected.put("all " + bucket, cheapestFirst);
            for (double price : Set.copyOf(prices.values())) {
                String key = "to " + price + " " + bucket;
                filters.put(key, new FilterRequestDto(Stream.concat(asked.stream(), Stream.of(
                        new Filter(PRICE, FilterOperator.range, null, null, price, null, null))).toList(), List.of()));
                expected.put(key, cheapestFirst.stream().filter(id -> prices.get(id) <= price).toList());
            }
            for (int count : Set.copyOf(counts.values())) {
                String key = "count " + count + " " + bucket;
                filters.put(key, new FilterRequestDto(Stream.concat(asked.stream(), Stream.of(
                        new Filter(COUNT, FilterOperator.range, null, (double) count, (double) count, null, null)))
                        .toList(), List.of()));
                expected.put(key, cheapestFirst.stream().filter(id -> counts.get(id) == count).toList());
            }
        }
        // The new price of the first line is 450, on another page than its head; its lowest price is second-hand
        assertThat(expected.get("all [NEW]")).containsExactly(57L, 58L, 56L, 50L, 53L);
        assertThat(expected.get("all []")).containsExactly(50L, 55L, 57L, 58L, 56L, 53L);
        assertThat(expected.get("all [OCCASION, REFURBISHED]")).containsExactly(50L, 55L, 56L);

        filters.forEach((key, filter) -> assertThat(lineIds(PageRequest.of(0, 50, Sort.by(PRICE)), filter)).as(key)
                .containsExactlyElementsOf(expected.get(key)));
        // « Affiner votre choix »: each count is the number of lines of its list, whatever the bucket of the others
        Map<String, Long> totals = new LinkedHashMap<>();
        expected.forEach((key, ids) -> totals.put(key, (long) ids.size()));
        assertThat(phoneList(operations, true, new HashMap<>()).countProducts(PHONES, Edition.FR_FR, filters, true))
                .isEqualTo(totals);
    }

    /**
     * GOU-5975: the filter bar announces for each condition the number of products that its filter then lists, a product
     * with both an occasion and a refurbished offer counted once, whatever the view of the list.
     */
    @Test
    void theConditionFacetCountsTheProductsItsFilterLists() {
        Map<String, SearchService> hoods = Map.of("global index", mapped(new ProductRepository(operations)),
                "vertical index", mapped(vertical(operations)));
        hoods.forEach((name, service) -> conditionFacetIsTheFilteredTotal(name, service, "hood", false));
        conditionFacetIsTheFilteredTotal("joined offers", hoods.get("vertical index"), "hood", true);
        conditionFacetIsTheFilteredTotal("without lines", phoneList(operations, false, new HashMap<>()), PHONES, true);
        conditionFacetIsTheFilteredTotal("lines", phoneList(operations, true, new HashMap<>()), PHONES, true);
    }

    private static void conditionFacetIsTheFilteredTotal(String view, SearchService service, String verticalId,
            boolean joinedOffers) {
        // The conditions that the site asks for each choice (offer-condition.ts)
        Map<String, List<String>> choices = Map.of("NEW", List.of("NEW"), "OCCASION", List.of("OCCASION", "REFURBISHED"));
        Map<String, FilterRequestDto> filters = new HashMap<>();
        choices.forEach((choice, conditions) -> filters.put(choice,
                filters(new Filter(CONDITIONS, FilterOperator.term, conditions, null, null, null, null))));
        for (Edition edition : List.of(Edition.FR_FR, Edition.FR_BE)) {
            Map<String, Long> totals = service.countProducts(verticalId, edition, filters, joinedOffers);
            ProductSearchResponseDto response = service.searchProducts(PageRequest.of(0, 50), Set.of(),
                    new AggregationRequestDto(List.of(new Agg("conditions", CONDITIONS, AggType.terms, null, null, 10,
                            null))), edition, verticalId, null, null, joinedOffers);
            Map<String, Long> facet = new HashMap<>(Map.of("NEW", 0L, "OCCASION", 0L));
            response.aggregations().getFirst().buckets().stream().filter(bucket -> !bucket.missing())
                    .forEach(bucket -> facet.put(bucket.key(), bucket.count()));
            assertThat(facet).as("%s %s", view, edition).isEqualTo(totals);
            if (edition == Edition.FR_FR) {
                assertThat(totals).as(view).allSatisfy((choice, total) -> assertThat(total).isPositive());
            }
        }
    }

    /** GOU-5763: a line stays under the colour of any of its pages, and the facet counts what the filter then lists. */
    @Test
    void aLineKeepsTheColoursOfAllItsPages() {
        SearchService service = phoneList(operations, true, new HashMap<>());
        ProductSearchResponseDto response = service.searchProducts(PageRequest.of(0, 50), Set.of(),
                new AggregationRequestDto(List.of(new Agg("colours", COLOUR, AggType.terms, null, null, 10, null),
                        new Agg("conditions", CONDITIONS, AggType.terms, null, null, 10, null),
                        new Agg("price", PRICE, AggType.range, null, null, null, 100.0))),
                Edition.FR_FR, PHONES, null, null, true);
        assertThat(response.products().page().totalElements()).isEqualTo(6);
        assertThat(response.aggregations()).extracting(AggregationResponseDto::field).containsExactly(COLOUR, CONDITIONS,
                PRICE);
        assertThat(response.aggregations().getFirst().buckets().stream()
                .filter(bucket -> !bucket.missing() && bucket.count() > 0)
                .map(bucket -> tuple(bucket.key(), bucket.count()))).containsExactlyInAnyOrder(tuple("BLACK", 3L),
                        tuple("BLUE", 2L), tuple("GREEN", 1L), tuple("RED", 1L), tuple("WHITE", 1L));
        assertThat(buckets(response, 1)).containsExactlyInAnyOrder(tuple("NEW", 5L), tuple("OCCASION", 3L));
        assertThat(response.aggregations().get(2).buckets().stream().mapToLong(AggregationBucketDto::count).sum())
                .isEqualTo(6);

        Map<String, List<Long>> pages = Map.of("BLUE", List.of(50L, 57L), "GREEN", List.of(53L), "RED", List.of(56L));
        pages.forEach((colour, ids) -> {
            FilterRequestDto filter = filters(new Filter(COLOUR, FilterOperator.term, List.of(colour), null, null, null,
                    null));
            assertThat(lineIds(PageRequest.of(0, 50, Sort.by(PRICE)), filter)).as(colour).containsExactlyElementsOf(ids);
            assertThat(service.countProducts(PHONES, Edition.FR_FR, Map.of("a", filter), true))
                    .containsEntry("a", (long) ids.size());
        });
    }

    /**
     * GOU-5763: with the lines off, with a text query, in the admin view and without the parameter, the smartphones are
     * searched and counted by the requests they had, one page per GTIN.
     */
    @Test
    void thePhonesKeepTheirRequestsWithoutLines() {
        ElasticsearchOperations spied = spy(operations);
        AggregationRequestDto aggs = new AggregationRequestDto(List.of(
                new Agg("price", PRICE, AggType.range, null, null, null, 100.0),
                new Agg("colours", COLOUR, AggType.terms, null, null, 10, null)));
        FilterRequestDto filter = filters(new Filter(PRICE, FilterOperator.range, null, 1.0, 900.0, null, null));
        FilterRequestDto admin = filters(new Filter("excludedCauses", FilterOperator.term, List.of("none"), null, null,
                null, null));
        record Search(String query, FilterRequestDto filter, boolean lines, boolean asked) {
        }
        for (Edition edition : List.of(Edition.FR_FR, Edition.FR_BE)) {
            for (Search search : List.of(new Search(null, filter, false, true), new Search("phone", filter, false, true),
                    new Search(null, admin, true, true), new Search(null, filter, true, false))) {
                List<String> requests = new ArrayList<>();
                List<Object> answers = new ArrayList<>();
                for (boolean compared : List.of(false, true)) {
                    clearInvocations(spied);
                    SearchService service = phoneList(spied, compared && search.lines(), new HashMap<>());
                    boolean asked = compared && search.asked();
                    answers.add(service.searchProducts(PageRequest.of(0, 50, Sort.by(PRICE)), Set.of(), aggs, edition,
                            PHONES, search.query(), search.filter(), asked));
                    // A count has no text query
                    answers.add(service.countProducts(PHONES, edition, Map.of("a", search.filter()),
                            asked && search.query() == null));
                    requests.add(requests(spied, 2));
                }
                assertThat(requests.get(1)).as("%s", search).isEqualTo(requests.get(0)).doesNotContain("linePrice",
                        "lineHead");
                assertThat(answers.subList(2, 4)).isEqualTo(answers.subList(0, 2));
            }
        }
        // Off, the global search and the suggestions keep their requests too, whatever the parameter
        SearchService off = phoneList(spied, false, new HashMap<>());
        List<String> requests = new ArrayList<>();
        for (boolean joinedOffers : List.of(false, true)) {
            clearInvocations(spied);
            off.globalSearch("phone", Edition.FR_FR, filter, Sort.by(PRICE), null, joinedOffers);
            off.suggest("phone", Edition.FR_FR, joinedOffers);
            requests.add(requests(spied, (int) mockingDetails(spied).getInvocations().stream()
                    .filter(call -> call.getMethod().getName().equals("search")).count()));
        }
        assertThat(requests.get(1)).isEqualTo(requests.get(0)).doesNotContain("twins", "lineKey");

        ProductSearchResponseDto pages = phoneList(operations, false, new HashMap<>()).searchProducts(
                PageRequest.of(0, 50), Set.of(), null, Edition.FR_FR, PHONES, null, null, true);
        assertThat(pages.products().data()).extracting(product -> product.gtin() - BASE)
                .containsExactlyInAnyOrder(50L, 51L, 52L, 54L, 55L, 56L, 57L, 58L);
    }

    /**
     * GOU-5763: a phone found by its name shows the offers of its exact duplicates, like the page it opens: 480 EUR
     * where the page alone has 500, three offers and not one counted twice.
     */
    @Test
    void theSearchesWithATextShowTheOffersOfTheExactDuplicates() {
        long now = System.currentTimeMillis();
        long seen = now - Duration.ofHours(1).toMillis();
        Product page = phone(70, "BLACK", "quasar", 128, true, seen, offer(500, seen), offer(510, seen));
        Product duplicate = phone(71, "BLACK", "quasar", 128, false, seen, offer(480, seen));
        // Without own offer left, sold by its duplicate
        Product empty = phone(72, "BLUE", "pulsar", 128, true, now - Duration.ofDays(20).toMillis(),
                offer(90, now - Duration.ofDays(20).toMillis()));
        Product seller = phone(73, "BLUE", "pulsar", 128, false, seen, offer(300, seen));
        // Its line belongs to the vertical it left: the offers of that one do not follow it
        Product moved = phone(74, "RED", "magnetar", 128, true, seen, offer(700, seen));
        for (List<Product> same : List.of(List.of(page, duplicate), List.of(empty, seller), List.of(moved, duplicate))) {
            same.getFirst().getModelGroup().setTwins(TwinOffers.of(same.getFirst(), same, now,
                    new OfferFreshnessProperties().getMaxAge()));
        }
        duplicate.getModelGroup().setTwins(TwinOffers.of(duplicate, List.of(page, duplicate), now,
                new OfferFreshnessProperties().getMaxAge()));
        moved.getModelGroup().setVertical("tablets");
        moved.getModelGroup().setLineKey("tablets|SAMSUNG|magnetar|128");
        List<Product> pages = List.of(page, duplicate, empty, seller, moved);
        try {
            save(pages, Product.INDEX_ALIAS);
            save(pages, "products-v-smartphones");
            SearchService service = phoneList(operations, true, new HashMap<>());
            service.initializeSuggestIndex();
            OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties());
            AggregatedPrices shown = freshness.freshPrices(page, Market.FR, true);
            assertThat(shown.getMinPrice().getPrice()).isEqualTo(480.0);
            assertThat(shown.getOffers()).hasSize(3);

            FilterRequestDto budget = filters(new Filter(PRICE, FilterOperator.range, null, null, 490.0, null, null));
            FilterRequestDto three = filters(new Filter(COUNT, FilterOperator.range, null, 3.0, 3.0, null, null));
            FilterRequestDto four = filters(new Filter(COUNT, FilterOperator.range, null, 4.0, null, null, null));
            assertThat(textIds(service, "quasar", budget)).containsExactlyInAnyOrder(70L, 71L);
            assertThat(textIds(service, "quasar", three)).containsExactlyInAnyOrder(70L, 71L);
            assertThat(textIds(service, "quasar", four)).as("no offer counts twice").isEmpty();
            assertThat(textIds(service, "pulsar", null)).containsExactlyInAnyOrder(72L, 73L);
            assertThat(textIds(service, "magnetar", budget)).isEmpty();
            // The price that sorts, computed by Elasticsearch: 300, 300, 480, 480, 700
            assertThat(service.searchProducts(PageRequest.of(0, 50, Sort.by(PRICE)), Set.of(), null, Edition.FR_FR, PHONES,
                    "phone", filters(new Filter(PRICE, FilterOperator.range, null, 210.5, null, null, null)), true)
                    .products().data()).extracting(product -> product.gtin() - BASE)
                    .containsSubsequence(72L, 70L, 74L).containsSubsequence(73L, 71L, 74L);

            assertThat(service.globalSearch("quasar", Edition.FR_FR, budget, Sort.by(PRICE), null, true).verticalGroups())
                    .singleElement().satisfies(group -> assertThat(group.results())
                            .extracting(hit -> hit.product().gtin() - BASE).containsExactlyInAnyOrder(70L, 71L));
            assertThat(service.suggest("phone quasar", Edition.FR_FR, true).productMatches()).hasSize(2)
                    .extracting(SearchService.ProductSuggestHit::bestPrice).containsOnly(480.0);
            assertThat(service.suggest("phone pulsar", Edition.FR_FR, true).productMatches()).hasSize(2);

            // Off: each page alone, as today
            SearchService off = phoneList(operations, false, new HashMap<>());
            off.initializeSuggestIndex();
            assertThat(textIds(off, "quasar", budget)).containsExactly(71L);
            assertThat(textIds(off, "pulsar", null)).containsExactly(73L);
            assertThat(off.suggest("phone quasar", Edition.FR_FR, true).productMatches())
                    .extracting(SearchService.ProductSuggestHit::bestPrice).containsExactlyInAnyOrder(500.0, 480.0);
        } finally {
            for (String index : List.of(Product.INDEX_ALIAS, "products-v-smartphones")) {
                pages.forEach(one -> operations.delete(String.valueOf(one.getId()), IndexCoordinates.of(index)));
                operations.indexOps(IndexCoordinates.of(index)).refresh();
            }
        }
    }

    /**
     * GOU-5763: a full search names no vertical and keeps one entry per page, even when its filters leave the smartphones
     * alone; the exclusion causes of an administrator follow the filters that the lines compute.
     */
    @Test
    void theFullSearchKeepsItsPagesAndTheExclusionCausesFollowTheFiltersOfTheLines() {
        long seen = System.currentTimeMillis() - Duration.ofHours(1).toMillis();
        Product excluded = phone(75, "BLACK", "blazar", 128, true, seen, offer(300, seen));
        excluded.setModelGroup(null);
        excluded.setExcluded(true);
        excluded.setExcludedCauses(new HashSet<>(Set.of("some_cause")));
        AggregationRequestDto causes = new AggregationRequestDto(List.of(new Agg("causes", "excludedCauses",
                AggType.terms, null, null, 20, null)));
        SearchService lines = phoneList(operations, true, new HashMap<>());
        try {
            save(List.of(excluded), "products-v-smartphones");
            for (FilterRequestDto filter : Arrays.asList(null,
                    filters(new Filter(PRICE, FilterOperator.range, null, null, 900.0, null, null)),
                    filters(new Filter(CONDITIONS, FilterOperator.term, List.of("NEW"), null, null, null, null)),
                    filters(new Filter(COLOUR, FilterOperator.term, List.of("BLACK"), null, null, null, null)))) {
                assertThat(buckets(lines.searchProducts(PageRequest.of(0, 50), Set.of(), causes, Edition.FR_FR, PHONES,
                        null, filter, true), 0)).as("%s", filter).contains(tuple("some_cause", 1L));
            }
        } finally {
            operations.delete(String.valueOf(excluded.getId()), IndexCoordinates.of("products-v-smartphones"));
            operations.indexOps(IndexCoordinates.of("products-v-smartphones")).refresh();
        }

        FilterRequestDto phones = filters(new Filter("vertical", FilterOperator.term, List.of(PHONES), null, null, null,
                null));
        Map<Long, ProductCondition> mapped = new HashMap<>();
        List<Long> pages = phoneList(operations, true, mapped).searchProducts(PageRequest.of(0, 50), Set.of(), null,
                Edition.FR_FR, null, null, phones, true).products().data().stream().map(ProductDto::gtin).toList();
        assertThat(mapped).as("no line").isEmpty();
        assertThat(pages).containsExactlyInAnyOrderElementsOf(phoneList(operations, false, new HashMap<>())
                .searchProducts(PageRequest.of(0, 50), Set.of(), null, Edition.FR_FR, null, null, phones, true).products()
                .data().stream().map(ProductDto::gtin).toList());
        assertThat(lineIds(PageRequest.of(0, 50), new FilterRequestDto(List.of(), List.of()))).hasSizeLessThan(pages.size());
    }

    /** Ids, from {@link #BASE}, that a text finds in the category. */
    private static List<Long> textIds(SearchService service, String query, FilterRequestDto filter) {
        return service.searchProducts(PageRequest.of(0, 50), Set.of(), null, Edition.FR_FR, PHONES, query, filter, true)
                .products().data().stream().map(product -> product.gtin() - BASE).toList();
    }

    /** Ids, from {@link #BASE}, of the lines of the smartphones. */
    private static List<Long> lineIds(PageRequest page, FilterRequestDto filter) {
        Map<Long, ProductCondition> buckets = new HashMap<>();
        List<Long> ids = phoneList(operations, true, buckets).searchProducts(page, Set.of(), null, Edition.FR_FR, PHONES,
                null, filter, true).products().data().stream().map(product -> product.gtin() - BASE).toList();
        List<String> asked = filter.filters().stream().filter(one -> one.field().equals(CONDITIONS))
                .flatMap(one -> one.terms().stream()).toList();
        assertThat(buckets.values()).as("the cards are mapped for the bucket of the filter")
                .allMatch(bucket -> bucket == (asked.isEmpty() ? null : ProductCondition.valueOf(asked.getFirst())));
        return ids;
    }

    private static ProductLineDto card(Product page, ProductCondition bucket) {
        return new ProductVariantsService(phoneVerticals, new VariantsProperties(),
                new OfferFreshnessService(new OfferFreshnessProperties()), mock(ProductRepository.class))
                .card(page, phoneVerticals.getConfigById(PHONES), Edition.FR_FR, bucket);
    }

    /** A search on the smartphones whose products are mapped with their id alone; {@code buckets} keeps those of the lines. */
    private static SearchService phoneList(ElasticsearchOperations operations, boolean lines,
            Map<Long, ProductCondition> buckets) {
        ProductMappingService mapping = mock(ProductMappingService.class);
        when(mapping.mapProduct(any(), any(), any(), anyBoolean(), anyBoolean())).thenAnswer(call -> new ProductDto(
                call.<Product>getArgument(0).getId(), null, null, null, null, null, null, null, null, null, null, null,
                null));
        when(mapping.mapLine(any(), any(), any(), any())).thenAnswer(call -> {
            long id = call.<Product>getArgument(0).getId();
            buckets.put(id, call.getArgument(3));
            return new ProductDto(id, null, null, null, null, null, null, null, null, null, null, null, null);
        });
        VariantsProperties variants = new VariantsProperties();
        variants.setEnabledVerticals(lines ? Set.of(PHONES) : Set.of());
        return new SearchService(new ProductRepository(operations, List.of(PHONES)), phoneVerticals, mapping,
                mock(ApiProperties.class), new OfferFreshnessService(new OfferFreshnessProperties()),
                new GlobalSearchProperties(), new MasterCanonicalProperties(),
                new SameProductViewService(phoneVerticals, new SameProductProperties(), variants));
    }

    /** Pages in every state of their line, summarised as the batch does ({@link VariantSummaries}). */
    private static List<Product> phones(long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        long dead = now - Duration.ofDays(20).toMillis();
        List<Product> pages = new ArrayList<>(List.of(
                phone(50, "BLACK", "s25", 128, true, fresh, offer(500, fresh)),
                phone(51, "BLUE", "s25", 128, false, fresh, offer(450, fresh), used(200, fresh)),
                phone(52, "WHITE", "s25", 128, false, fresh, offer(460, fresh)),
                // The offers of the head have expired, another page of its line sells
                phone(53, "BLACK", "s25", 256, true, dead, offer(80, dead)),
                phone(54, "GREEN", "s25", 256, false, fresh, offer(600, fresh)),
                phone(55, "BLACK", "a56", 128, true, fresh, offer(210, fresh), used(250, fresh))));
        // Neither its name nor its capacity is proven: alone on its line
        Product unproven = phone(57, "BLUE", "a17", 128, true, fresh, offer(350, fresh), offer(355, fresh));
        unproven.getModelGroup().setConfidence(ProductModelGroup.Confidence.UNPROVEN);
        unproven.getModelGroup().setLineKey(unproven.gtin());
        pages.add(unproven);
        VariantSummaries.assign(pages, phoneVerticals.getConfigById(PHONES), now,
                new OfferFreshnessProperties().getMaxAge());
        // The best new offer of the summary has expired since the last pass
        ProductModelGroup late = pages.get(5).getModelGroup();
        VariantPrices prices = late.getLine().prices().get(Market.FR);
        late.setLine(new LineSummary(Map.of(Market.FR, new VariantPrices(new VariantPrices.BestPrice(210.0, 1, dead, null),
                prices.usedPrice())), late.getLine().colors()));
        // Not linked yet by the batch
        Product unlinked = phone(56, "RED", "a07", 64, true, fresh, offer(420, fresh), used(430, fresh),
                refurbished(440, fresh));
        unlinked.setModelGroup(null);
        pages.add(unlinked);
        // Moved from another vertical since the batch: the line it followed there no longer holds
        Product moved = phone(58, null, "tab", 128, false, fresh, offer(380, fresh));
        moved.getModelGroup().setVertical("tablets");
        moved.getModelGroup().setLineKey("tablets|SAMSUNG|TAB|128");
        pages.add(moved);
        return pages;
    }

    private static Product phone(long id, String colour, String name, int storage, boolean head, long lastChange,
            AggregatedPrice... offers) {
        Product page = hood(id, lastChange, offers);
        page.setVertical(PHONES);
        page.setDuplicateGroup(null);
        page.setOfferNames(Set.of("phone " + name));
        page.getNames().getUrl().put("fr", page.getId() + "-" + name);
        IndexedAttribute capacity = new IndexedAttribute();
        capacity.setNumericValue((double) storage);
        page.getAttributes().getIndexed().put("STORAGE_CAPACITY", capacity);
        if (colour != null) {
            IndexedAttribute value = new IndexedAttribute();
            value.setValue(colour);
            page.getAttributes().getIndexed().put("COLOR", value);
        }
        ProductModelGroup group = page.getModelGroup();
        group.setVertical(PHONES);
        group.setName(name);
        group.setConfidence(ProductModelGroup.Confidence.CERTAIN);
        group.setHeadId(page.getId());
        group.setCandidateKey(PHONES + "|SAMSUNG|" + name);
        group.setLineKey(PHONES + "|SAMSUNG|" + name + "|" + storage);
        group.setLineHead(head);
        return page;
    }

    private static List<Tuple> buckets(ProductSearchResponseDto response, int aggregation) {
        return response.aggregations().get(aggregation).buckets().stream().filter(bucket -> bucket.count() > 0)
                .map(bucket -> tuple(bucket.key(), bucket.count())).toList();
    }

    /** Requests sent to Elasticsearch, without the instants that change from one call to the next. */
    private static String requests(ElasticsearchOperations spied, int expected) {
        ArgumentCaptor<Query> captor = ArgumentCaptor.forClass(Query.class);
        verify(spied, times(expected)).search(captor.capture(), eq(Product.class), any(IndexCoordinates.class));
        return captor.getAllValues().stream().map(NativeQuery.class::cast)
                .map(query -> query.getQuery() + " " + query.getAggregations() + " " + query.getSort() + " "
                        + query.getSortOptions() + " " + query.getPageable() + " " + (query.getSourceFilter() == null ? null
                                : Arrays.toString(query.getSourceFilter().getIncludes())
                                        + Arrays.toString(query.getSourceFilter().getExcludes())) + " "
                        + query.getRuntimeFields().stream().map(RuntimeField::getName).toList())
                .collect(Collectors.joining("\n")).replaceAll("\\b\\d{13}\\b(?!\\\\)", "<instant>");
    }

    private static List<Long> joinedIds(PageRequest page, Edition edition, FilterRequestDto filter) {
        return mapped(vertical(operations)).searchProducts(page, Set.of(), null, edition, "hood", null, filter, true)
                .products().data().stream().map(ProductDto::gtin).toList();
    }

    /** Fresh prices that the page shows, for each product of the joined list. */
    private static Map<Long, AggregatedPrices> joinedList(Market market) {
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties());
        Map<Long, AggregatedPrices> listed = new HashMap<>();
        HOODS.stream().filter(product -> !product.isExcluded() && product.getModelGroup().isHead()
                && freshness.isListedIn(product, market, true))
                .forEach(product -> listed.put(product.getId(), freshness.freshPrices(product, market, true)));
        return listed;
    }

    private static boolean hasOffer(AggregatedPrices prices) {
        return prices != null && !prices.getOffers().isEmpty();
    }

    private static boolean in(double value, Double min, Double max, boolean exclusive) {
        return (min == null || value > min || !exclusive && value == min)
                && (max == null || value < max || !exclusive && value == max);
    }

    private static ProductRepository vertical(ElasticsearchOperations operations) {
        return new ProductRepository(operations, List.of("tv", "dryer", "hood"));
    }

    private static VerticalsConfigService onlyVertical(String id) {
        VerticalsConfigService service = mock(VerticalsConfigService.class);
        VerticalConfig config = "hood".equals(id) ? hoodVertical() : vertical(id);
        when(service.getConfigsWithoutDefault()).thenReturn(List.of(config));
        when(service.getConfigById(id)).thenReturn(config);
        return service;
    }

    /** A search on the hoods whose products are mapped with their id alone. */
    private static SearchService mapped(ProductRepository repository) {
        ProductMappingService mapping = mock(ProductMappingService.class);
        when(mapping.mapProduct(any(), any(), any(), anyBoolean(), anyBoolean())).thenAnswer(call -> new ProductDto(
                call.<Product>getArgument(0).getId(), null, null, null, null, null, null, null, null, null, null, null,
                null));
        VerticalsConfigService verticals = onlyVertical("hood");
        return service(repository, verticals, mapping);
    }

    private static VerticalConfig hoodVertical() {
        VerticalConfig config = vertical("hood");
        MasterCanonicalConfig masterCanonical = new MasterCanonicalConfig();
        masterCanonical.setEnabled(true);
        config.setMasterCanonical(masterCanonical);
        SameProductConfig sameProduct = new SameProductConfig();
        sameProduct.setEnabled(true);
        config.setSameProduct(sameProduct);
        return config;
    }

    /** Heads of the hoods, with every state of their own offers and of the copy of their twins' ones. */
    private static List<Product> hoods(long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        long dead = now - Duration.ofDays(20).toMillis();
        Product deadHead = hood(32, dead, offer(100, dead), offer(110, dead), offer(120, dead));
        Product deadTwin = hood(33, now, offer(200, fresh));
        Product twin = hood(36, now, offer(250, fresh));
        twin.getModelGroup().setHead(false);
        twin.getDuplicateGroup().setCanonicalised(true);
        Product unproven = hood(37, now, offer(900, fresh));
        unproven.getDuplicateGroup().setCanonicalised(true);
        Product belgian = hood(39, now, offer(300, fresh));
        Product belgianOnly = hood(41, dead, offer(80, dead));
        // Excluded by a feed since the batch, but still the head of its group: not listed, whatever its twins offer
        Product excluded = hood(42, now, offer(190, fresh));
        excluded.setExcluded(true);
        Product twinOfExcluded = hood(43, now, offer(185, fresh));
        twinOfExcluded.getModelGroup().setHead(false);
        twinOfExcluded.getDuplicateGroup().setCanonicalised(true);
        // Moved from another vertical since the batch: the link computed there no longer holds
        Product moved = twins(hood(45, now, offer(330, fresh)), now, offer(60, fresh));
        moved.getModelGroup().setVertical("oven");
        moved.getDuplicateGroup().setVertical("oven");
        AggregatedPrice belgianOffer = belgian(offer(310, fresh));
        return List.of(
                hood(31, now, offer(300, fresh), offer(350, fresh)),
                twins(deadHead, now, offer(230, fresh), used(280, fresh)),
                // The pass that writes the copies has stopped: the best offer of the twins has expired
                twins(deadTwin, dead + Duration.ofHours(1).toMillis(), offer(90, dead), offer(95, dead)),
                twins(hood(34, now, offer(400, fresh)), now, used(220, fresh)),
                twins(hood(35, now, offer(180, fresh), used(500, fresh), refurbished(510, fresh)), now, offer(260, fresh), offer(270, fresh)),
                twin, unproven,
                // Its single offer has expired
                hood(38, now, offer(70, dead)),
                twins(belgian, now, offer(290, fresh), belgianOffer),
                // Its twins have no Belgian offer: listed there without price
                twins(hood(40, now, offer(310, fresh)), now, offer(305, fresh)),
                twins(belgianOnly, now, belgian(offer(210, fresh))),
                twins(excluded, now, offer(185, fresh)), twinOfExcluded, moved);
    }

    private static Product hood(long id, long lastChange, AggregatedPrice... offers) {
        Product product = new Product(BASE + id);
        product.setVertical("hood");
        product.setExcluded(false);
        product.setLastChange(lastChange);
        product.setOfferNames(Set.of("zephyr h" + id));
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(new HashSet<>(List.of(offers)));
        prices.setMinPrice(Arrays.stream(offers).min(AggregatedPrice.DISPLAY_ORDER).orElseThrow());
        prices.setConditions(Arrays.stream(offers).map(AggregatedPrice::getProductState).collect(Collectors.toSet()));
        product.setPrice(prices);
        product.setOffersCount(offers.length);
        ProductModelGroup modelGroup = new ProductModelGroup();
        modelGroup.setHead(true);
        modelGroup.setVertical("hood");
        product.setModelGroup(modelGroup);
        ProductDuplicateGroup duplicateGroup = new ProductDuplicateGroup();
        duplicateGroup.setVertical("hood");
        product.setDuplicateGroup(duplicateGroup);
        return product;
    }

    /** Copies the offers of a twin as the api does ({@link TwinOffers}) at an instant. */
    private static Product twins(Product product, long at, AggregatedPrice... offers) {
        Product twin = new Product(BASE + 90);
        twin.setPrice(new AggregatedPrices());
        List.of(offers).forEach(twin.getPrice()::addOffer);
        product.getModelGroup().setTwins(TwinOffers.of(product, List.of(product, twin), at,
                new OfferFreshnessProperties().getMaxAge()));
        assertThat(product.getModelGroup().getTwins()).isNotEmpty();
        return product;
    }

    private static AggregatedPrice offer(double price, long seen) {
        return OfferFreshnessServiceTest.offer("shop" + (int) price, price, ProductCondition.NEW, seen);
    }

    private static AggregatedPrice expiring(AggregatedPrice offer, long expiresAt) {
        offer.setExpiresAt(expiresAt);
        return offer;
    }

    private static AggregatedPrice used(double price, long seen) {
        return OfferFreshnessServiceTest.offer("shop" + (int) price, price, ProductCondition.OCCASION, seen);
    }

    private static AggregatedPrice refurbished(double price, long seen) {
        return OfferFreshnessServiceTest.offer("shop" + (int) price, price, ProductCondition.REFURBISHED, seen);
    }

    private static AggregatedPrice belgian(AggregatedPrice offer) {
        offer.setMarket(Market.BE);
        return offer;
    }

    private static FilterRequestDto percentile(Double from, Double to) {
        return filters(new Filter(RANKING, FilterOperator.rankingPercentile, null, from, to, null, null));
    }

    private static Filter verticalFilter(String... verticals) {
        return new Filter("vertical", FilterOperator.term, List.of(verticals), null, null, null, null);
    }

    private static SearchService service(ProductRepository repository, VerticalsConfigService verticals) {
        return service(repository, verticals, mock(ProductMappingService.class));
    }

    private static SearchService service(ProductRepository repository, VerticalsConfigService verticals,
            ProductMappingService mapping) {
        return new SearchService(repository, verticals, mapping, mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties(),
                new SameProductViewService(verticals, new SameProductProperties()));
    }

    private static List<Long> ids(SearchService.SearchResult result) {
        return result.hits().getSearchHits().stream().map(SearchHit::getContent).map(Product::getId).toList();
    }

    private static FilterRequestDto filters(Filter filter) {
        return new FilterRequestDto(List.of(filter), List.of());
    }

    /** Creates {@code products-v-<id>-1} behind the alias {@code products-v-<id>}, as the api's manager does. */
    @SuppressWarnings("unchecked")
    private static String verticalIndex(String id) throws IOException {
        Document mapping = Document.parse(resource("/product-mappings.json"));
        mapping.put("dynamic_templates", ((List<Map<String, Map<String, Object>>>) mapping.get("dynamic_templates"))
                .stream().filter(t -> t.values().stream().map(d -> String.valueOf(d.get("path_match")))
                        .noneMatch(p -> p.startsWith("scores.") || p.startsWith("attributes.indexed.")))
                .toList());
        mapping.put("_source", Map.of("excludes", List.of("embedding")));
        Map<String, Object> properties = (Map<String, Object>) mapping.get("properties");
        properties.put("scores", Map.of("dynamic", "false", "properties", Map.of("ECOSCORE", Map.of("properties",
                Map.of("value", Map.of("type", "double"), "ranking", Map.of("type", "integer"))))));
        ((Map<String, Object>) ((Map<String, Object>) properties.get("attributes")).get("properties")).put("indexed",
                Map.of("dynamic", "false", "properties", Map.of("WEIGHT", Map.of("properties", Map.of(
                        "value", Map.of("type", "keyword", "ignore_above", 256),
                        "numericValue", Map.of("type", "double"))), "COLOR", Map.of("properties", Map.of(
                        "value", Map.of("type", "keyword", "ignore_above", 256))))));
        Settings settings = Settings.parse(resource("/product-settings.json"));
        ((Map<String, Object>) settings.get("index")).put("number_of_shards", "1");

        String alias = "products-v-" + id;
        IndexOperations index = operations.indexOps(IndexCoordinates.of(alias + "-1"));
        index.create(settings, mapping);
        index.alias(new AliasActions(new AliasAction.Add(AliasActionParameters.builder().withIndices(alias + "-1")
                .withAliases(alias, ProductIndexWriter.VERTICALS_ALIAS).build())));
        return alias;
    }

    private static String resource(String path) throws IOException {
        try (InputStream in = SearchServiceVerticalIndexIT.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static void save(List<Product> products, String index) {
        operations.save(products, IndexCoordinates.of(index));
        operations.indexOps(IndexCoordinates.of(index)).refresh();
    }

    private static VerticalConfig vertical(String id) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setEnabled(true);
        return config;
    }

    private static Product austrian(Product product, double price, ProductCondition condition, long seen) {
        AggregatedPrice offer = OfferFreshnessServiceTest.offer("shop.at", price, condition, seen);
        offer.setMarket(Market.AT);
        product.getPrice().addOffer(offer);
        AggregatedPrices prices = product.getPrice().forMarketToUpdate(Market.AT);
        prices.setMinPrice(offer);
        prices.setConditions(Set.of(condition));
        product.setOffersCount(Market.AT, 1);
        return product;
    }

    private static Product stale(Product product) {
        long expired = System.currentTimeMillis() - Duration.ofDays(5).toMillis();
        product.getPrice().getOffers().forEach(offer -> offer.setTimeStamp(expired));
        product.getPrice().getMinPrice().setTimeStamp(expired);
        return product;
    }

    private static Product withoutFrenchOffer(Product product) {
        product.setPrice(new AggregatedPrices());
        product.setOffersCount(0);
        return product;
    }

    private static Product product(long id, String vertical, Double impactScore, Double weight, boolean excluded,
            long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = new Product(BASE + id);
        product.setVertical(vertical);
        product.setExcluded(excluded);
        product.setLastChange(now);
        product.setOfferNames(Set.of("offer " + id));
        if (impactScore != null) {
            Score score = new Score(Product.ECOSCORE_NAME, impactScore);
            // One rated product in the other verticals
            score.setRanking(RANKINGS.getOrDefault(id, 0));
            Cardinality absolute = new Cardinality();
            absolute.setCount("tv".equals(vertical) ? RANKINGS.size() : 1);
            score.setAbsolute(absolute);
            product.getScores().put(Product.ECOSCORE_NAME, score);
        }
        if (weight != null) {
            product.getAttributes().getIndexed().put("WEIGHT", new IndexedAttribute("WEIGHT", String.valueOf(weight)));
        }
        if ("tv".equals(vertical)) {
            product.getAttributes().getIndexed().put("USAGE_COST_YEAR",
                    new IndexedAttribute("USAGE_COST_YEAR", String.valueOf(10.0 * id)));
        }
        if (excluded) {
            product.setExcludedCauses(Set.of("test"));
        }
        ProductCondition condition = id == 1 ? ProductCondition.OCCASION : ProductCondition.NEW;
        double price = 100.0 * id + 99.0;
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", price, condition, fresh));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", price, condition, fresh));
        prices.setConditions(Set.of(condition));
        product.setPrice(prices);
        product.setOffersCount(1);
        return product;
    }
}
