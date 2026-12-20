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
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.vertical.MasterCanonicalConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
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
import org.springframework.data.elasticsearch.core.SearchHits;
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
 * GOU-3326: a duplicate page canonicalised to its master page leaves the product lists of a vertical that enables
 * {@code masterCanonical} (category page, search without vertical, global search, suggest), against a real
 * Elasticsearch with the production {@code product-mappings.json} ({@code dynamic: strict}, so the
 * {@code duplicateGroup.canonicalised} field must be mapped). The master page stays, a vertical without the flag keeps
 * every page, a stale group of another vertical is ignored and a GTIN typed as the query still finds its page. Run by
 * failsafe (profile {@code it}): {@code mvn -Pit verify -pl front-api -Dit.test=SearchServiceDuplicateGroupIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class SearchServiceDuplicateGroupIT {

    /** The QLK-T18 table-top dishwasher of the issue, master page and duplicate page. */
    private static final long MASTER = 7_676_716_856_748L;
    private static final long DUPLICATE = 7_676_716_858_490L;
    private static final long ALONE = 3_000_000_000_201L;
    /** In the dishwasher vertical with a stale group computed in the oven vertical. */
    private static final long STALE_GROUP = 3_000_000_000_202L;
    private static final long OVEN_MASTER = 3_000_000_000_301L;
    private static final long OVEN_DUPLICATE = 3_000_000_000_302L;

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
                grouped(product(MASTER, "dishwasher", "Lave-vaisselle de table QLK-T18", now), "dishwasher", MASTER,
                        false),
                grouped(product(DUPLICATE, "dishwasher", "Lave-vaisselle de table QLK-T18 blanc", now), "dishwasher",
                        MASTER, true),
                product(ALONE, "dishwasher", "Lave-vaisselle Valberg 975370", now),
                grouped(product(STALE_GROUP, "dishwasher", "Lave-vaisselle Valberg 966565", now), "oven", OVEN_MASTER,
                        true),
                grouped(product(OVEN_MASTER, "oven", "Four Valberg 123", now), "oven", OVEN_MASTER, false),
                grouped(product(OVEN_DUPLICATE, "oven", "Four Valberg 123 noir", now), "oven", OVEN_MASTER, true)),
                IndexCoordinates.of(Product.DEFAULT_REPO));
        operations.indexOps(IndexCoordinates.of(Product.DEFAULT_REPO)).refresh();
    }

    @BeforeEach
    void setUp() {
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        VerticalConfig dishwasher = vertical("dishwasher", true);
        VerticalConfig oven = vertical("oven", false);
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(dishwasher, oven));
        when(verticalsConfigService.getConfigById("dishwasher")).thenReturn(dishwasher);
        when(verticalsConfigService.getConfigById("oven")).thenReturn(oven);
        ProductMappingService productMappingService = mock(ProductMappingService.class);
        when(productMappingService.mapProduct(any(), any(), any(), any(), anyBoolean()))
                .thenReturn(mock(ProductDto.class));
        searchService = new SearchService(new ProductRepository(operations), verticalsConfigService,
                productMappingService, mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());
    }

    @Test
    void categoryPageListsTheMasterPageOnly_andCountsWithoutTheDuplicate() {
        SearchHits<Product> hits = searchService.search(PageRequest.of(0, 10), "dishwasher", null, null, null).hits();

        assertThat(ids(hits)).containsExactlyInAnyOrder(MASTER, ALONE, STALE_GROUP);
        assertThat(hits.getTotalHits()).isEqualTo(3);
    }

    @Test
    void verticalWithoutMasterCanonicalKeepsEveryPage() {
        assertThat(ids(searchService.search(PageRequest.of(0, 10), "oven", null, null, null).hits()))
                .containsExactlyInAnyOrder(OVEN_MASTER, OVEN_DUPLICATE);
    }

    @Test
    void searchWithoutVerticalLeavesTheDuplicateOutOfAnEnabledVerticalOnly() {
        assertThat(ids(searchService.search(PageRequest.of(0, 10), null, null, null, null).hits()))
                .containsExactlyInAnyOrder(MASTER, ALONE, STALE_GROUP, OVEN_MASTER, OVEN_DUPLICATE);
    }

    @Test
    void globalSearchAndSuggestListTheMasterPageOnly() {
        SearchService.GlobalSearchResult result = searchService.globalSearch("QLK-T18", DomainLanguage.fr, null,
                Sort.unsorted(), null);
        // Both pages match the text: only the master page is left
        assertThat(result.verticalGroups()).singleElement().satisfies(group -> {
            assertThat(group.verticalId()).isEqualTo("dishwasher");
            assertThat(group.results()).hasSize(1);
        });

        assertThat(searchService.suggest("Lave-vaisselle de table", DomainLanguage.fr).productMatches())
                .extracting(SearchService.ProductSuggestHit::gtin)
                .containsExactly(String.valueOf(MASTER));
    }

    @Test
    void theGtinOfTheDuplicateTypedAsQueryStillFindsItsPage() {
        assertThat(ids(searchService.search(PageRequest.of(0, 10), "dishwasher", String.valueOf(DUPLICATE), null,
                null).hits())).contains(DUPLICATE);
    }

    private static List<Long> ids(SearchHits<Product> hits) {
        return hits.getSearchHits().stream().map(SearchHit::getContent).map(Product::getId).toList();
    }

    private static VerticalConfig vertical(String id, boolean masterCanonical) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setEnabled(true);
        MasterCanonicalConfig masterCanonicalConfig = new MasterCanonicalConfig();
        masterCanonicalConfig.setEnabled(masterCanonical);
        config.setMasterCanonical(masterCanonicalConfig);
        return config;
    }

    private static Product grouped(Product product, String groupVertical, long masterId, boolean canonicalised) {
        ProductDuplicateGroup group = new ProductDuplicateGroup();
        group.setKey(groupVertical + "|BRAND|MODEL");
        group.setVertical(groupVertical);
        group.setMasterId(masterId);
        group.setMasterGtin(String.valueOf(masterId));
        group.setGtins(List.of(String.valueOf(masterId), String.valueOf(product.getId())));
        group.setCanonicalised(canonicalised);
        product.setDuplicateGroup(group);
        return product;
    }

    private static Product product(long id, String vertical, String offerName, long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = new Product(id);
        product.setVertical(vertical);
        product.setExcluded(false);
        product.setLastChange(now);
        product.setOfferNames(Set.of(offerName));
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, String.valueOf(id));
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        prices.getOffers().add(OfferFreshnessServiceTest.offer("darty", 529.0, ProductCondition.NEW, fresh));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        product.setPrice(prices);
        product.setOffersCount(2);
        return product;
    }
}
