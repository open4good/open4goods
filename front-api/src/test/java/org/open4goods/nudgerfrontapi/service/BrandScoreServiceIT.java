package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.config.properties.GlobalSearchProperties;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.BrandScore;
import org.open4goods.nudgerfrontapi.service.BrandScoreService.VerticalBrandScores;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.convert.ElasticsearchCustomConversions;
import org.springframework.data.elasticsearch.core.convert.MappingElasticsearchConverter;
import org.springframework.data.elasticsearch.core.mapping.SimpleElasticsearchMappingContext;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import com.github.benmanes.caffeine.cache.Ticker;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-3473: the brand score aggregation of {@link BrandScoreService} against a real Elasticsearch with the production
 * product mapping. Only the rated products of the vertical's category page count (no excluded product, no product
 * without a fresh offer, no product without ImpactScore, no product of another vertical); case variants of a brand
 * merge; the threshold, the rank and the mean of the vertical come out of the aggregated sums. Run by failsafe
 * (profile {@code it}): {@code mvn -Pit verify -pl front-api -Dit.test=BrandScoreServiceIT -Dtest=NONE
 * -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class BrandScoreServiceIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;

    private BrandScoreService brandScoreService;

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
        List<Product> products = new ArrayList<>();
        long id = 3_000_000_100_000L;
        // Miele: 3 "Miele" + 2 "MIELE", mean (3 * 16 + 2 * 11) / 5 = 14, ranked only once merged
        for (double score : new double[] { 16, 16, 16 }) {
            products.add(product(id++, "dishwasher", "Miele", score, now));
        }
        for (double score : new double[] { 11, 11 }) {
            products.add(product(id++, "dishwasher", "MIELE", score, now));
        }
        // Bosch: 5 products, mean 12
        for (double score : new double[] { 10, 11, 12, 13, 14 }) {
            products.add(product(id++, "dishwasher", "BOSCH", score, now));
        }
        // Beko: 5 products, mean 12 as well, sharing the 2nd rank
        for (double score : new double[] { 12, 12, 12, 12, 12 }) {
            products.add(product(id++, "dishwasher", "BEKO", score, now));
        }
        // Candy: 4 products only, below the threshold, but counted in the mean of the vertical
        for (double score : new double[] { 4, 4, 4, 4 }) {
            products.add(product(id++, "dishwasher", "CANDY", score, now));
        }
        // Left out: not rated, excluded, without a fresh offer, another vertical
        Product notRated = product(id++, "dishwasher", "CANDY", 0, now);
        notRated.getScores().clear();
        products.add(notRated);
        Product excluded = product(id++, "dishwasher", "CANDY", 20, now);
        excluded.setExcluded(true);
        products.add(excluded);
        products.add(staleOffer(product(id++, "dishwasher", "CANDY", 20, now), now));
        products.add(product(id++, "oven", "CANDY", 20, now));

        operations.save(products, ProductRepository.CURRENT_INDEX);
        operations.indexOps(ProductRepository.CURRENT_INDEX).refresh();
    }

    @BeforeEach
    void setUp() throws Exception {
        VerticalsConfigService verticalsConfigService = mock(VerticalsConfigService.class);
        VerticalConfig dishwasher = vertical("dishwasher");
        VerticalConfig oven = vertical("oven");
        VerticalConfig airConditioner = vertical("air-conditioner");
        when(verticalsConfigService.getConfigsWithoutDefault()).thenReturn(List.of(dishwasher, oven, airConditioner));
        when(verticalsConfigService.getConfigById("dishwasher")).thenReturn(dishwasher);
        when(verticalsConfigService.getConfigById("oven")).thenReturn(oven);
        when(verticalsConfigService.getConfigById("air-conditioner")).thenReturn(airConditioner);
        ProductRepository repository = new ProductRepository(operations);
        SearchService searchService = new SearchService(repository, verticalsConfigService,
                mock(ProductMappingService.class), mock(ApiProperties.class),
                new OfferFreshnessService(new OfferFreshnessProperties()), new GlobalSearchProperties(),
                new MasterCanonicalProperties());
        brandScoreService = new BrandScoreService(searchService, repository, BrandScoreServiceTest.brandService(),
                verticalsConfigService, new BrandsProperties(), Ticker.systemTicker());
    }

    @Test
    void ranksTheBrandsOfTheVerticalFromItsRatedListedProducts() {
        VerticalBrandScores scores = brandScoreService.scores("dishwasher").orElseThrow();

        assertThat(scores.brands()).containsExactly(
                new BrandScore("MIELE", 5, 14.0, 1),
                new BrandScore("BEKO", 5, 12.0, 2),
                new BrandScore("BOSCH", 5, 12.0, 2),
                new BrandScore("CANDY", 4, null, null));
        assertThat(scores.rankedBrandCount()).isEqualTo(3);
        assertThat(scores.ratedProductCount()).isEqualTo(19);
        // (70 + 60 + 60 + 16) / 19
        assertThat(scores.verticalAverage()).isEqualTo(10.84);
    }

    @Test
    void findsABrandByAnyOfItsRawValues() {
        assertThat(brandScoreService.brandScore("dishwasher", "miele"))
                .contains(new BrandScore("MIELE", 5, 14.0, 1));
        assertThat(brandScoreService.brandScore("oven", "Candy"))
                .contains(new BrandScore("CANDY", 1, null, null));
        assertThat(brandScoreService.brandScore("oven", "MIELE")).isEmpty();
    }

    @Test
    void verticalWithoutProductHasNoBrandAndNoMean() {
        VerticalBrandScores scores = brandScoreService.scores("air-conditioner").orElseThrow();

        assertThat(scores.brands()).isEmpty();
        assertThat(scores.ratedProductCount()).isZero();
        assertThat(scores.verticalAverage()).isNull();
    }

    private static VerticalConfig vertical(String id) {
        VerticalConfig config = new VerticalConfig();
        config.setId(id);
        config.setEnabled(true);
        return config;
    }

    private static Product staleOffer(Product product, long now) {
        long stale = now - Duration.ofDays(60).toMillis();
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, stale));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, stale));
        product.setPrice(prices);
        product.setOffersCount(1);
        return product;
    }

    private static Product product(long id, String vertical, String brand, double impactScore, long now) {
        long fresh = now - Duration.ofHours(1).toMillis();
        Product product = new Product(id);
        product.setVertical(vertical);
        product.setExcluded(false);
        product.setLastChange(now);
        product.setOfferNames(Set.of(brand + " " + id));
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.GTIN, String.valueOf(id));
        product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
        product.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, impactScore));
        AggregatedPrices prices = new AggregatedPrices();
        prices.getOffers().add(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        prices.getOffers().add(OfferFreshnessServiceTest.offer("darty", 529.0, ProductCondition.NEW, fresh));
        prices.setMinPrice(OfferFreshnessServiceTest.offer("fnac", 499.0, ProductCondition.NEW, fresh));
        product.setPrice(prices);
        product.setOffersCount(2);
        return product;
    }
}
