package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-4665: the rated counters ({@link ProductRepository#countMainIndexValidAndRated(Map)},
 * {@link ProductRepository#countMainIndexHavingImpactScore(Map)},
 * {@link ProductRepository#countMainIndexValidAndRated(String, ImpactScoreConfig)}) and the random sample
 * ({@link ProductRepository#getRandomProducts(String, ImpactScoreConfig, int)}) only take a score of the vertical's
 * current methodology, against a real Elasticsearch with the production {@code product-mappings.json}.
 * Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl services/product-repository -Dit.test=ProductRepositoryCurrentImpactScoreCountIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductRepositoryCurrentImpactScoreCountIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ProductRepository repository;

    /** tv: version 2 */
    static final ImpactScoreConfig TV = v2();
    /** oven: version 1 */
    static final ImpactScoreConfig OVEN = new ImpactScoreConfig();
    static final Map<String, ImpactScoreConfig> CONFIGS = Map.of("tv", TV, "oven", OVEN);

    @BeforeAll
    static void setUp() {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        ElasticsearchOperations operations = new ElasticsearchTemplate(client, ElasticsearchTestConverters.springBootConverter());
        operations.indexOps(Product.class).createWithMapping();
        repository = new ProductRepository(operations);

        operations.save(List.of(
                scored(product(1, "tv", 3.0), 2),        // V2 score in a V2 vertical: counted
                scored(product(2, "tv", 4.0), 1),        // V1 score in a V2 vertical: stale
                product(3, "tv", 5.0),                   // score without meta in a V2 vertical: stale
                product(4, "tv", null),                  // no score
                scored(product(10, "oven", 2.0), 1),     // V1 score in a V1 vertical: counted
                product(11, "oven", 6.0),                // score without meta in a V1 vertical: counted
                scored(product(12, "oven", 7.0), 2),     // V2 score in a V1 vertical: stale
                product(20, "phone", 8.0)),              // vertical without configuration: any score counts
                IndexCoordinates.of(Product.INDEX_ALIAS));
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
    }

    @Test
    void theRatedCountersOnlyCountAScoreOfTheVerticalsCurrentMethodology() {
        assertThat(repository.countMainIndexValidAndRated(CONFIGS)).as("1, 10, 11, 20").isEqualTo(4L);
        assertThat(repository.countMainIndexHavingImpactScore(CONFIGS)).isEqualTo(4L);
        // no configuration: every score counts, as before
        assertThat(repository.countMainIndexValidAndRated(Map.of())).isEqualTo(7L);
    }

    @Test
    void theRatedCountOfAVerticalOnlyCountsAScoreOfItsCurrentMethodology() {
        assertThat(repository.countMainIndexValidAndRated("tv", TV)).isEqualTo(1L);
        assertThat(repository.countMainIndexValidAndRated("oven", OVEN)).as("V1 and without meta").isEqualTo(2L);
        assertThat(repository.countMainIndexValidAndRated("phone", null)).isEqualTo(1L);
    }

    @Test
    void theRandomSampleOnlyTakesAScoreOfTheVerticalsCurrentMethodology() {
        assertThat(repository.getRandomProducts("tv", TV, 10)).extracting(Product::getId).containsExactly(1L);
        assertThat(repository.getRandomProducts("oven", OVEN, 10)).extracting(Product::getId)
                .containsExactlyInAnyOrder(10L, 11L);
        assertThat(repository.getRandomProducts("tv", null, 10)).extracting(Product::getId)
                .containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    private static ImpactScoreConfig v2() {
        ImpactScoreConfig config = new ImpactScoreConfig();
        config.setMethodologyVersionOverride(2);
        return config;
    }

    /** Not excluded, with offers and a recent price */
    private static Product product(long id, String vertical, Double score) {
        Product p = new Product(id);
        p.setVertical(vertical);
        p.setExcluded(false);
        p.setLastChange(System.currentTimeMillis());
        p.setOffersCount(2);
        if (score != null) {
            p.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", score)));
        }
        return p;
    }

    private static Product scored(Product product, int methodologyVersion) {
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(methodologyVersion);
        meta.setMethodologyRevision("0123abcd");
        meta.setScoredAt(System.currentTimeMillis());
        meta.setStatus(ImpactScoreMeta.Status.RATED.name());
        product.setImpactScoreMeta(meta);
        return product;
    }
}
