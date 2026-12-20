package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.IndexedAttribute;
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
import org.open4goods.services.productrepository.services.ProductRepository;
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
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * ADR 0026, lot 3: the TV category search served by {@code products-v-tv} gives the page of the global index (hits,
 * order, totals, aggregations, filters, excluded products), against a real Elasticsearch. The vertical index uses the
 * production {@code product-mappings.json} with {@code scores} and {@code attributes.indexed} generated as the api's
 * {@code VerticalIndexMappingFactory} does ({@code dynamic: false}, declared keys only). Run by failsafe:
 * {@code mvn -Pit verify -pl front-api -Dit.test=SearchServiceVerticalIndexIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class SearchServiceVerticalIndexIT {

    private static final long BASE = 3_000_000_400_000L;
    private static final String SCORE = "scores.ECOSCORE.value";
    private static final String WEIGHT = "attributes.indexed.WEIGHT";

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;

    private SearchService global;
    private SearchService vertical;

    @BeforeAll
    static void connect() throws IOException {
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(
                ClientConfiguration.builder().connectedTo(ELASTICSEARCH.getHttpHostAddress()).build()));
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
        save(tv, Product.DEFAULT_REPO);
        save(List.of(product(6, "fridge", 10.0, 40.0, false, now), product(7, "laptop", 5.0, 2.0, false, now)),
                Product.DEFAULT_REPO);
        // products-v-tv holds every TV product, excluded ones included; products-v-fridge is still empty
        save(tv, verticalIndex("tv"));
        verticalIndex("fridge");
    }

    @BeforeEach
    void setUp() {
        VerticalsConfigService verticals = mock(VerticalsConfigService.class);
        List<VerticalConfig> configs = List.of(vertical("tv"), vertical("fridge"), vertical("laptop"));
        when(verticals.getConfigsWithoutDefault()).thenReturn(configs);
        configs.forEach(config -> when(verticals.getConfigById(config.getId())).thenReturn(config));
        global = service(new ProductRepository(operations), verticals);
        // laptop is listed but its index is missing
        vertical = service(new ProductRepository(operations, List.of("tv", "fridge", "laptop")), verticals);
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
                    SearchService.SearchResult expected = global.search(page, "tv", null, aggs, filter);
                    SearchService.SearchResult actual = vertical.search(page, "tv", null, aggs, filter);

                    assertThat(ids(actual)).as("%s %s %s", filter, direction, field).isEqualTo(ids(expected))
                            .isNotEmpty();
                    assertThat(actual.hits().getTotalHits()).isEqualTo(expected.hits().getTotalHits());
                    assertThat(actual.aggregations()).isEqualTo(expected.aggregations());
                }
            }
        }
    }

    @Test
    void listedVerticalReadsItsIndex_percentileAndMissingIndexReadTheGlobalIndex() {
        assertThat(ids(vertical.search(PageRequest.of(0, 10), "fridge", null, null, null))).isEmpty();
        assertThat(ids(global.search(PageRequest.of(0, 10), "fridge", null, null, null))).containsExactly(BASE + 6);

        // scores.<KEY>.absolute.count is not mapped in a vertical index: the percentile filter stays global
        FilterRequestDto percentile = filters(
                new Filter("scores.ECOSCORE.ranking", FilterOperator.rankingPercentile, null, 0.0, 100.0, null, null));
        assertThat(ids(vertical.search(PageRequest.of(0, 10), "fridge", null, null, percentile)))
                .containsExactly(BASE + 6);

        assertThat(ids(vertical.search(PageRequest.of(0, 10), "laptop", null, null, null))).containsExactly(BASE + 7);
    }

    private static SearchService service(ProductRepository repository, VerticalsConfigService verticals) {
        return new SearchService(repository, verticals, mock(ProductMappingService.class), mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());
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
        index.alias(new AliasActions(new AliasAction.Add(
                AliasActionParameters.builder().withIndices(alias + "-1").withAliases(alias).build())));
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
            score.setRanking(0);
            Cardinality absolute = new Cardinality();
            absolute.setCount(1);
            score.setAbsolute(absolute);
            product.getScores().put(Product.ECOSCORE_NAME, score);
        }
        if (weight != null) {
            product.getAttributes().getIndexed().put("WEIGHT", new IndexedAttribute("WEIGHT", String.valueOf(weight)));
        }
        double price = 100.0 * id + 99.0;
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", price, ProductCondition.NEW, fresh));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", price, ProductCondition.NEW, fresh));
        product.setPrice(prices);
        product.setOffersCount(1);
        return product;
    }
}
