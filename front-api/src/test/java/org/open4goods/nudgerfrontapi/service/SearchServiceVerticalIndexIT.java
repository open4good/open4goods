package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.AggType;
import org.open4goods.nudgerfrontapi.dto.search.AggregationResponseDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.Filter;
import org.open4goods.nudgerfrontapi.dto.search.FilterRequestDto.FilterOperator;
import org.open4goods.services.productrepository.services.ProductIndexWriter;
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
    }

    @BeforeEach
    void setUp() {
        verticals = mock(VerticalsConfigService.class);
        List<VerticalConfig> configs = List.of(vertical("tv"), vertical("fridge"), vertical("laptop"),
                vertical("oven"), vertical("dryer"));
        when(verticals.getConfigsWithoutDefault()).thenReturn(configs);
        configs.forEach(config -> when(verticals.getConfigById(config.getId())).thenReturn(config));
        global = service(new ProductRepository(operations), verticals);
        // laptop is listed but its index is missing
        vertical = service(new ProductRepository(operations, List.of("tv", "fridge", "laptop", "oven", "dryer")),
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

    private static FilterRequestDto percentile(Double from, Double to) {
        return filters(new Filter(RANKING, FilterOperator.rankingPercentile, null, from, to, null, null));
    }

    private static Filter verticalFilter(String... verticals) {
        return new Filter("vertical", FilterOperator.term, List.of(verticals), null, null, null, null);
    }

    private static SearchService service(ProductRepository repository, VerticalsConfigService verticals) {
        return new SearchService(repository, verticals, mock(ProductMappingService.class), mock(ApiProperties.class),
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
                        "numericValue", Map.of("type", "double"))))));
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
