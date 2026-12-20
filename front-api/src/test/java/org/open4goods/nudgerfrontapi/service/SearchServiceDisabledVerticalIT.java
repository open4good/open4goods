package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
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
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.services.productrepository.services.ProductRepository;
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
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-3170: the products of a disabled vertical ({@code enabled: false}) stay out of the suggest, the global search
 * and the search without vertical, against a real Elasticsearch with the production {@code product-mappings.json};
 * the products of an enabled vertical are still there, and the search scoped to the disabled vertical (its category
 * page, kept for QA) still lists its products. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl front-api -Dit.test=SearchServiceDisabledVerticalIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class SearchServiceDisabledVerticalIT {

    private static final long WINE_COOLER = 3_000_000_000_101L;
    private static final long FRIDGE = 3_000_000_000_102L;

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;

    private SearchService searchService;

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
                product(WINE_COOLER, "wine-cooler", "Cave à vin Haier WS120GA", now),
                product(FRIDGE, "refrigerator", "Cave à vin réfrigérateur Liebherr", now)),
                IndexCoordinates.of(Product.DEFAULT_REPO));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();
    }

    @BeforeEach
    void setUp() {
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        VerticalConfig wineCooler = vertical("wine-cooler", false);
        VerticalConfig fridge = vertical("refrigerator", true);
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(wineCooler, fridge));
        when(verticalsConfigService.getConfigById("wine-cooler")).thenReturn(wineCooler);
        when(verticalsConfigService.getConfigById("refrigerator")).thenReturn(fridge);
        ProductMappingService productMappingService = mock(ProductMappingService.class);
        when(productMappingService.mapProduct(any(), any(), any(), any(), anyBoolean()))
                .thenReturn(mock(ProductDto.class));
        searchService = new SearchService(new ProductRepository(operations), verticalsConfigService,
                productMappingService, mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());
    }

    @Test
    void suggestHidesDisabledVertical() {
        assertThat(searchService.suggest("cave à vin", DomainLanguage.fr).productMatches())
                .extracting(SearchService.ProductSuggestHit::verticalId)
                .containsExactly("refrigerator");
        assertThat(searchService.suggest("Haier WS120GA", DomainLanguage.fr).productMatches()).isEmpty();
    }

    @Test
    void globalSearchHidesDisabledVertical() {
        SearchService.GlobalSearchResult result = searchService.globalSearch("cave à vin", DomainLanguage.fr, null,
                Sort.unsorted(), null);

        assertThat(result.verticalGroups()).extracting(SearchService.GlobalSearchVerticalGroup::verticalId)
                .containsExactly("refrigerator");
    }

    @Test
    void searchWithoutVerticalHidesDisabledVertical_scopedSearchKeepsIt() {
        assertThat(searchService.search(PageRequest.of(0, 10), null, "cave à vin", null, null).hits()
                .getSearchHits()).extracting(SearchHit::getContent).extracting(Product::getId)
                .containsExactly(FRIDGE);

        // Category page of the hidden vertical, served with noindex for QA until its opening
        assertThat(searchService.search(PageRequest.of(0, 10), "wine-cooler", "cave à vin", null, null).hits()
                .getSearchHits()).extracting(SearchHit::getContent).extracting(Product::getId)
                .containsExactly(WINE_COOLER);
    }

    private static VerticalConfig vertical(String id, boolean enabled) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setEnabled(enabled);
        return config;
    }

    private static Product product(long id, String vertical, String offerName, long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = new Product(id);
        product.setVertical(vertical);
        product.setExcluded(false);
        product.setLastChange(now);
        product.setOfferNames(Set.of(offerName));
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        prices.getOffers().add(OfferFreshnessServiceTest.offer("darty", 529.0, ProductCondition.NEW, fresh));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        product.setPrice(prices);
        product.setOffersCount(2);
        return product;
    }
}
