package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.testsupport.SharedElasticsearch;
import org.open4goods.testsupport.SharedElasticsearchContainer;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.domain.Sort;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.indices.analyze.AnalyzeToken;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-4403: the language sub-fields of {@code offerNames} ({@code offerNames.de}, {@code offerNames.en}) against a real
 * Elasticsearch with the production {@code product-settings.json} and {@code product-mappings.json}. The French
 * analysis and the French global search do not change; an English query drops its English stop words. Run by failsafe
 * (profile {@code it}):
 * {@code mvn -Pit verify -pl front-api -am -Dit.test=SearchServiceLanguageFieldsIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class SearchServiceLanguageFieldsIT {

    private static final long FRIDGE = 3_000_000_000_201L;

    static ElasticsearchClient client;
    static ElasticsearchOperations operations;

    private SearchService searchService;

    @BeforeAll
    static void connect() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(SharedElasticsearchContainer.httpHostAddress())
                .build();
        client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchCustomConversions conversions = new ElasticsearchCustomConversions(List.of());
        SimpleElasticsearchMappingContext mappingContext = new SimpleElasticsearchMappingContext();
        mappingContext.setSimpleTypeHolder(conversions.getSimpleTypeHolder());
        MappingElasticsearchConverter converter = new MappingElasticsearchConverter(mappingContext);
        converter.setConversions(conversions);
        converter.afterPropertiesSet();
        operations = new ElasticsearchTemplate(client, converter);
        operations.indexOps(Product.class).createWithMapping();

        operations.save(product(FRIDGE, "Samsung fridge freezer RB34", System.currentTimeMillis()),
                IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    @BeforeEach
    void setUp() {
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        VerticalConfig fridge = new VerticalConfig();
        fridge.setId("refrigerator");
        fridge.setEnabled(true);
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(fridge));
        when(verticalsConfigService.getConfigById("refrigerator")).thenReturn(fridge);
        ProductMappingService productMappingService = mock(ProductMappingService.class);
        when(productMappingService.mapProduct(any(), any(), any(), anyBoolean()))
                .thenReturn(mock(ProductDto.class));
        searchService = new SearchService(new ProductRepository(operations), verticalsConfigService,
                productMappingService, mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());
    }

    @Test
    void frenchAnalysisIsUnchanged() throws IOException {
        assertThat(tokens("offerNames", "Réfrigérateur <b>Américain</b> pour la cuisine, 2 portes"))
                .containsExactly("refrigerateur", "americain", "pour", "la", "cuisine", "2", "portes");
    }

    @Test
    void germanSubFieldFoldsUmlautsAndDropsStopWordsWithoutStemming() throws IOException {
        assertThat(tokens("offerNames.de", "Kühlschrank für die Küche, Weiß, Kuehlschränke"))
                .containsExactly("kuhlschrank", "kuche", "weiss", "kuhlschranke");
    }

    @Test
    void englishSubFieldDropsStopWordsWithoutStemming() throws IOException {
        assertThat(tokens("offerNames.en", "The fridges with a freezer")).containsExactly("fridges", "freezer");
    }

    @Test
    void germanQueryDropsItsStopWords_frenchQueryStillNeedsEveryWord() {
        assertThat(verticals("der fridge freezer", Edition.DE_AT)).containsExactly("refrigerator");
        // Before GOU-4403 every word of the query had to be in the offer names: still so in French
        assertThat(verticals("der fridge freezer", Edition.FR_FR)).isEmpty();
        assertThat(verticals("fridge freezer", Edition.FR_FR)).containsExactly("refrigerator");
    }

    /** GOU-5306: a presumed offer written by the api is read back; one written before has no stock state. */
    @Test
    void aPresumedOfferIsReadBack() {
        List<AggregatedPrice> offers = List.copyOf(operations.get(Long.toString(FRIDGE), Product.class).getPrice().getOffers());

        assertThat(offers).extracting(AggregatedPrice::getStockStatus).containsExactlyInAnyOrder(InStock.PRESUMED, null);
    }

    private List<String> verticals(String query, Edition edition) {
        return searchService.globalSearch(query, edition, null, Sort.unsorted(), null).verticalGroups().stream()
                .map(SearchService.GlobalSearchVerticalGroup::verticalId).toList();
    }

    private static List<String> tokens(String field, String text) throws IOException {
        return client.indices().analyze(a -> a.index(Product.INDEX_ALIAS).field(field).text(text)).tokens().stream()
                .map(AnalyzeToken::token).toList();
    }

    private static Product product(long id, String offerName, long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = new Product(id);
        product.setVertical("refrigerator");
        product.setExcluded(false);
        product.setLastChange(now);
        product.setOfferNames(Set.of(offerName));
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        prices.getOffers().add(OfferFreshnessServiceTest.offer("darty", 529.0, ProductCondition.NEW, fresh));
        prices.getOffers().iterator().next().setStockStatus(InStock.PRESUMED);
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        product.setPrice(prices);
        product.setOffersCount(2);
        return product;
    }
}
