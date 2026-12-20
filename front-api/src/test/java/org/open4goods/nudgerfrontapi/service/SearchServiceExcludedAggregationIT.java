package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationBucketDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.Agg;
import org.open4goods.nudgerfrontapi.dto.search.AggregationRequestDto.AggType;
import org.open4goods.nudgerfrontapi.dto.search.AggregationResponseDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.SearchHits;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.springframework.data.elasticsearch.core.query.Query;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-4751: the admin aggregation of the exclusion causes asks Elasticsearch for no hit ({@code size: 0}), while
 * still counting the excluded products; the page and its other aggregations are unchanged. Against a real
 * Elasticsearch with the production {@code product-mappings.json}. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl front-api -Dit.test=SearchServiceExcludedAggregationIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class SearchServiceExcludedAggregationIT {

    private static final long LISTED_1 = 3_000_000_000_201L;
    private static final long LISTED_2 = 3_000_000_000_202L;
    private static final long EXCLUDED = 3_000_000_000_203L;

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;

    private SearchService searchService;
    private final List<Query> queries = new ArrayList<>();
    private final List<SearchHits<?>> responses = new ArrayList<>();

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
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
        operations.save(List.of(
                product(LISTED_1, false, Set.of(), now),
                product(LISTED_2, false, Set.of(), now),
                product(EXCLUDED, true, Set.of("MISSING_BRAND"), now)),
                IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    @BeforeEach
    void setUp() {
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        VerticalConfig tv = new VerticalConfig();
        tv.setId("tv");
        tv.setEnabled(true);
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(tv));
        when(verticalsConfigService.getConfigById("tv")).thenReturn(tv);
        ProductMappingService productMappingService = mock(ProductMappingService.class);
        when(productMappingService.mapProduct(any(), any(), any(), any(), anyBoolean()))
                .thenReturn(mock(ProductDto.class));

        // Records every query sent and its response, as Elasticsearch returned it
        ProductRepository repository = spy(new ProductRepository(operations));
        doAnswer(invocation -> {
            queries.add(invocation.getArgument(0));
            SearchHits<?> response = (SearchHits<?>) invocation.callRealMethod();
            responses.add(response);
            return response;
        }).when(repository).search(any(Query.class));

        searchService = new SearchService(repository, verticalsConfigService, productMappingService,
                mock(ApiProperties.class), new OfferFreshnessService(new OfferFreshnessProperties()),
                new GlobalSearchProperties(), new MasterCanonicalProperties());
    }

    @Test
    void excludedAggregationAsksForNoHitAndCountsTheExcludedProducts() {
        AggregationRequestDto aggregations = new AggregationRequestDto(List.of(
                new Agg("excluded", "excludedCauses", AggType.terms, null, null, 10, null),
                new Agg("conditions", "price.conditions", AggType.terms, null, null, 10, null)));

        SearchService.SearchResult result = searchService.search(PageRequest.of(0, 10), "tv", null, aggregations,
                null);

        // The page keeps its listed products only, and its other aggregations
        assertThat(result.hits().getTotalHits()).isEqualTo(2);
        assertThat(result.hits().getSearchHits()).extracting(SearchHit::getContent).extracting(Product::getId)
                .containsExactlyInAnyOrder(LISTED_1, LISTED_2);
        assertThat(aggregation(result, "conditions").buckets()).extracting(AggregationBucketDto::key,
                AggregationBucketDto::count).containsExactly(org.assertj.core.groups.Tuple.tuple("NEW", 2L));

        // The exclusion causes count the excluded product
        assertThat(aggregation(result, "excluded").buckets()).extracting(AggregationBucketDto::key,
                AggregationBucketDto::count).contains(org.assertj.core.groups.Tuple.tuple("MISSING_BRAND", 1L));

        // Second query: the excluded aggregation, size 0, so Elasticsearch returns no hit at all
        assertThat(queries).hasSize(2);
        assertThat(queries.get(1).getMaxResults()).isZero();
        assertThat(responses.get(1).getTotalHits()).isEqualTo(3);
        assertThat(responses.get(1).getSearchHits()).isEmpty();
    }

    private static AggregationResponseDto aggregation(SearchService.SearchResult result, String name) {
        return result.aggregations().stream().filter(a -> a.name().equals(name)).findFirst().orElseThrow();
    }

    private static Product product(long id, boolean excluded, Set<String> causes, long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = new Product(id);
        product.setVertical("tv");
        product.setExcluded(excluded);
        product.setExcludedCauses(causes);
        product.setLastChange(now);
        product.setOfferNames(Set.of("Téléviseur " + id));
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        prices.getOffers().add(OfferFreshnessServiceTest.offer("darty", 529.0, ProductCondition.NEW, fresh));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        prices.setConditions(Set.of(ProductCondition.NEW));
        product.setPrice(prices);
        product.setOffersCount(2);
        return product;
    }
}
