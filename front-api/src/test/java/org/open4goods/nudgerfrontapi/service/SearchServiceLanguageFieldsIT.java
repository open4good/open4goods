package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.config.properties.SameProductProperties;
import org.open4goods.nudgerfrontapi.dto.PageDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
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
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;

import co.elastic.clients.elasticsearch.ElasticsearchClient;
import co.elastic.clients.elasticsearch.indices.analyze.AnalyzeToken;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;

/**
 * GOU-4403: the language sub-fields of {@code offerNames} ({@code offerNames.de}, {@code offerNames.en}) against a real
 * Elasticsearch with the production {@code product-settings.json} and {@code product-mappings.json}. The French
 * analysis and the French global search do not change; an English query drops its English stop words. A German category
 * name lists the products of that category, although their offer names are French (GOU-5361). Run by failsafe
 * (profile {@code it}):
 * {@code mvn -Pit verify -pl front-api -am -Dit.test=SearchServiceLanguageFieldsIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false -Dfailsafe.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@SharedElasticsearch
class SearchServiceLanguageFieldsIT {

    private static final long FRIDGE = 3_000_000_000_201L;
    /** Products per category: more than the 20 products the global search reads. */
    private static final int PER_CATEGORY = 22;

    /** Category names of the vertical YAML files, French product name last. {@code freezer} is disabled. */
    private static final List<Category> CATEGORIES = List.of(
            new Category("refrigerator", "Kühlschrank", "Kühlschränke", "réfrigérateur", "Réfrigérateur combiné"),
            new Category("washing-machine", "Waschmaschine", "Waschmaschinen", "lave-linge", "Lave-linge hublot"),
            new Category("dishwasher", "Geschirrspüler", "Geschirrspüler", "lave-vaisselle", "Lave-vaisselle pose libre"),
            new Category("tv", "Fernseher", "Fernseher", "TV", "Téléviseur OLED"),
            new Category("oven", "Backofen", "Backöfen", "four", "Four encastrable"),
            new Category("wine-cooler", "Weinkühlschrank", "Weinkühlschränke", "cave à vin", "Cave de service"),
            new Category("freezer", "Gefriergerät", "Gefriergeräte", "congélateur", "Congélateur coffre"));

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
        List<Product> french = new ArrayList<>();
        for (int c = 0; c < CATEGORIES.size(); c++) {
            for (int i = 0; i < PER_CATEGORY; i++) {
                Product product = product(gtin(c, i), CATEGORIES.get(c).frenchName() + " X" + i, System.currentTimeMillis());
                product.setVertical(CATEGORIES.get(c).id());
                // Not in the order of the identifiers, so that an arbitrary order does not pass
                product.setOffersCount(2 + (i * 7) % PER_CATEGORY);
                french.add(product);
            }
        }
        operations.save(french, IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    @BeforeEach
    void setUp() {
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        List<VerticalConfig> configs = CATEGORIES.stream().map(Category::config).toList();
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(configs);
        when(verticalsConfigService.getConfigsWithoutDefault(true))
                .thenReturn(configs.stream().filter(VerticalConfig::isEnabled).toList());
        configs.forEach(config -> when(verticalsConfigService.getConfigById(config.getId())).thenReturn(config));
        ProductMappingService productMappingService = mock(ProductMappingService.class);
        when(productMappingService.mapProduct(any(), any(), any(), anyBoolean(), anyBoolean()))
                .thenAnswer(invocation -> {
                    ProductDto dto = mock(ProductDto.class);
                    when(dto.gtin()).thenReturn(invocation.<Product>getArgument(0).getId());
                    return dto;
                });
        searchService = new SearchService(new ProductRepository(operations), verticalsConfigService,
                productMappingService, mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties(),
                new SameProductViewService(verticalsConfigService, new SameProductProperties()));
        searchService.initializeSuggestIndex();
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

    /** GOU-5361: French offer names, no Austrian offer. The German name of a category lists its products. */
    @ParameterizedTest
    @CsvSource({ "kühlschrank,refrigerator", "Kühlschränke,refrigerator", "waschmaschine,washing-machine",
            "Waschmaschinen,washing-machine", "geschirrspüler,dishwasher", "fernseher,tv", "backofen,oven",
            "Backöfen,oven" })
    void germanCategoryNameListsTheProductsOfThatCategoryOnly(String query, String vertical) {
        List<SearchService.GlobalSearchVerticalGroup> groups = searchService
                .globalSearch(query, Edition.DE_AT, null, Sort.unsorted(), null, false).verticalGroups();

        // 20 products are read at most: the page then says "over 20" and links to the category
        assertThat(groups).singleElement().satisfies(group -> {
            assertThat(group.verticalId()).isEqualTo(vertical);
            assertThat(group.results()).hasSize(20);
        });
        assertThat(verticals(query, Edition.FR_FR)).isEmpty();
        assertThat(verticals(query, Edition.FR_BE)).isEmpty();
    }

    @Test
    void productsOfTheNamedCategoryAreOrderedByOffersOfAllMarkets() {
        List<Long> byOffers = IntStream.range(0, PER_CATEGORY).boxed()
                .sorted(Comparator.comparing((Integer i) -> (i * 7) % PER_CATEGORY).reversed())
                .map(i -> gtin(1, i)).toList();

        assertThat(searchService.globalSearch("Waschmaschine", Edition.DE_AT, null, Sort.unsorted(), null, false)
                .verticalGroups().getFirst().results()).extracting(hit -> hit.product().gtin())
                .containsExactlyElementsOf(byOffers.subList(0, 20));
        // Filtered search and filter counts of the same page
        PageDto<ProductDto> filtered = searchService.searchProducts(PageRequest.of(0, 5), Set.of(), null, Edition.DE_AT,
                null, "Waschmaschine", null, false).products();
        assertThat(filtered.page().totalElements()).isEqualTo(PER_CATEGORY);
        assertThat(filtered.data()).extracting(ProductDto::gtin).containsExactlyElementsOf(byOffers.subList(0, 5));
        assertThat(searchService.searchProducts(PageRequest.of(0, 5), Set.of(), null, Edition.FR_FR, null,
                "Waschmaschine", null, false).products().page().totalElements()).isZero();
    }

    @Test
    void aDisabledCategoryOrAPartOfANameNamesNoCategory() {
        assertThat(verticals("Gefriergerät", Edition.DE_AT)).isEmpty();
        assertThat(searchService.searchProducts(PageRequest.of(0, 5), Set.of(), null, Edition.DE_AT, null,
                "Gefriergerät", null, false).products().page().totalElements()).isZero();
        assertThat(verticals("Bosch Waschmaschine", Edition.DE_AT)).isEmpty();
        assertThat(verticals("schrank", Edition.DE_AT)).isEmpty();
    }

    /** GOU-5306: a presumed offer written by the api is read back; one written before has no stock state. */
    @Test
    void aPresumedOfferIsReadBack() {
        List<AggregatedPrice> offers = List.copyOf(operations.get(Long.toString(FRIDGE), Product.class).getPrice().getOffers());

        assertThat(offers).extracting(AggregatedPrice::getStockStatus).containsExactlyInAnyOrder(InStock.PRESUMED, null);
    }

    private List<String> verticals(String query, Edition edition) {
        return searchService.globalSearch(query, edition, null, Sort.unsorted(), null, false).verticalGroups().stream()
                .map(SearchService.GlobalSearchVerticalGroup::verticalId).toList();
    }

    private static List<String> tokens(String field, String text) throws IOException {
        return client.indices().analyze(a -> a.index(Product.INDEX_ALIAS).field(field).text(text)).tokens().stream()
                .map(AnalyzeToken::token).toList();
    }

    private static long gtin(int category, int index) {
        return 3_000_000_001_000L + category * 100L + index;
    }

    private record Category(String id, String german, String germanPlural, String french, String frenchName) {

        VerticalConfig config() {
            VerticalConfig config = new VerticalConfig();
            config.setId(id);
            config.setEnabled(!"freezer".equals(id));
            config.setI18n(Map.of("de", names(german, germanPlural), "fr", names(french, french + "s")));
            return config;
        }

        private static ProductI18nElements names(String singular, String plural) {
            ProductI18nElements names = new ProductI18nElements();
            names.setProductType(singular);
            names.setVerticalHomeTitle(plural);
            names.setVerticalHomeUrl(plural);
            return names;
        }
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
