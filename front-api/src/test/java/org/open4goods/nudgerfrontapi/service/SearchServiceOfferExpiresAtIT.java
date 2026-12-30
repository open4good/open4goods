package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.SearchHit;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-5705: a product seen 5 days ago and not written since (its feed rows skipped) is listed while the
 * {@code expiresAt} of its offer is in the future: category search, search without vertical, suggestions, counts, and
 * its offer is served. With a past {@code expiresAt}, or none, it is absent everywhere, as before. Against a real
 * Elasticsearch with the production {@code product-mappings.json}. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl front-api -am -Dit.test=SearchServiceOfferExpiresAtIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class SearchServiceOfferExpiresAtIT {

    private static final long NOW = System.currentTimeMillis();
    private static final long FIVE_DAYS_AGO = NOW - Duration.ofDays(5).toMillis();

    /** Seen 5 days ago, expires in 3 days. */
    private static final long FUTURE = 3_000_000_000_201L;
    /** Seen 5 days ago, expired an hour ago. */
    private static final long PAST = 3_000_000_000_202L;
    /** Seen 5 days ago, no expiresAt. */
    private static final long NONE = 3_000_000_000_203L;
    /** Seen 5 days ago, two offers expiring in 3 days: not the single stale offer rule. */
    private static final long FUTURE_TWO_OFFERS = 3_000_000_000_204L;

    private static final List<Product> PRODUCTS = List.of(
            product(FUTURE, NOW + Duration.ofDays(3).toMillis()),
            product(PAST, NOW - Duration.ofHours(1).toMillis()),
            product(NONE, (Long) null),
            product(FUTURE_TWO_OFFERS, NOW + Duration.ofDays(3).toMillis(), NOW + Duration.ofDays(3).toMillis()));

    static ElasticsearchOperations operations;

    private SearchService searchService;
    private OfferFreshnessService freshness;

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
        operations.save(PRODUCTS, IndexCoordinates.of(Product.INDEX_ALIAS));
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
        when(productMappingService.mapProduct(any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenReturn(mock(ProductDto.class));
        freshness = new OfferFreshnessService(new OfferFreshnessProperties());
        searchService = new SearchService(new ProductRepository(operations), verticalsConfigService,
                productMappingService, mock(ApiProperties.class), freshness, new GlobalSearchProperties(),
                new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
    }

    @Test
    void searchListsTheProductsKeptByAFutureExpiresAt() {
        assertThat(ids(searchService.search(PageRequest.of(0, 10), "tv", "televiseur", null, null, Market.FR)
                .hits().getSearchHits())).containsExactlyInAnyOrder(FUTURE, FUTURE_TWO_OFFERS);
        assertThat(ids(searchService.search(PageRequest.of(0, 10), null, "televiseur", null, null, Market.FR)
                .hits().getSearchHits())).containsExactlyInAnyOrder(FUTURE, FUTURE_TWO_OFFERS);
    }

    @Test
    void suggestionsShowTheProductsKeptByAFutureExpiresAt() {
        assertThat(searchService.suggest("televiseur", Edition.FR_FR, false).productMatches())
                .extracting(SearchService.ProductSuggestHit::verticalId).hasSize(2);
    }

    @Test
    void countsTheProductsKeptByAFutureExpiresAt() {
        assertThat(searchService.countProducts("tv", Edition.FR_FR, Collections.singletonMap("all", null), false))
                .containsEntry("all", 2L);
    }

    @Test
    void servesTheOfferKeptByAFutureExpiresAt() {
        for (Product product : PRODUCTS) {
            AggregatedPrices served = freshness.freshPrices(product, Market.FR);
            boolean kept = product.getId() == FUTURE || product.getId() == FUTURE_TWO_OFFERS;
            assertThat(served.getOffers()).as("%s", product.getId()).hasSize(kept ? product.getOffersCount() : 0);
            assertThat(freshness.isListedIn(product, Market.FR)).as("%s", product.getId()).isEqualTo(kept);
        }
    }

    private static List<Long> ids(List<SearchHit<Product>> hits) {
        return hits.stream().map(SearchHit::getContent).map(Product::getId).toList();
    }

    /** A TV seen and written 5 days ago, with one offer per {@code expiresAt}. */
    private static Product product(long id, Long... expiresAt) {
        Product product = new Product(id);
        product.setVertical("tv");
        product.setExcluded(false);
        product.setLastChange(FIVE_DAYS_AGO);
        product.setOfferNames(Set.of("Televiseur OLED " + id));
        AggregatedPrices prices = new AggregatedPrices();
        for (int i = 0; i < expiresAt.length; i++) {
            AggregatedPrice offer = OfferFreshnessServiceTest.offer("shop" + i, 499.0 + i, ProductCondition.NEW,
                    FIVE_DAYS_AGO);
            offer.setExpiresAt(expiresAt[i]);
            prices.getOffers().add(offer);
        }
        prices.setMinPrice(prices.getOffers().stream().min(AggregatedPrice.DISPLAY_ORDER).orElseThrow());
        prices.setConditions(Set.of(ProductCondition.NEW));
        product.setPrice(prices);
        product.setOffersCount(expiresAt.length);
        return product;
    }
}
