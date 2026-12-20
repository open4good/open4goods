package org.open4goods.services.productrepository.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ScoreRange;
import org.open4goods.model.vertical.SubsetCriteriaOperator;
import org.open4goods.services.productrepository.ElasticsearchTestConverters;
import org.springframework.data.elasticsearch.client.ClientConfiguration;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchClients;
import org.springframework.data.elasticsearch.client.elc.ElasticsearchTemplate;
import org.springframework.data.elasticsearch.client.elc.rest5_client.Rest5Clients;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.IndexOperations;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.index.AliasAction;
import org.springframework.data.elasticsearch.core.index.AliasActionParameters;
import org.springframework.data.elasticsearch.core.index.AliasActions;
import org.springframework.data.elasticsearch.core.index.Settings;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.DockerImageName;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * ADR 0026, lot 4a: the vertical reads of the repository (score counts and ranges of the vertical generation, rated
 * count, ImpactScore statistics, sitemap, random products, open data impact export) are served by
 * {@code products-v-<id>} for a vertical of {@code product-index.vertical-indexes}, by {@code products-verticals} for
 * several, and by the global index otherwise or when the index is not created yet.
 * <p>
 * Lot 5: the rated counts of every vertical read {@code products-verticals}, and the score cleanup reads it with the
 * global index on {@code impactScoreMeta}.
 * <p>
 * To see which index answered, each vertical index holds one rated product more than the global index (id 4 for tv,
 * 12 for oven); the vertical index mapping is the production {@code product-mappings.json} with {@code scores}
 * generated, as the api's manager does. Run by failsafe (profile {@code it}):
 * {@code mvn -Pit verify -pl services/product-repository -Dit.test=ProductRepositoryVerticalIndexReadIT
 * -Dtest=NONE -Dsurefire.failIfNoSpecifiedTests=false} (rootless Docker required).
 */
@Testcontainers
class ProductRepositoryVerticalIndexReadIT {

    @Container
    static final ElasticsearchContainer ELASTICSEARCH = new ElasticsearchContainer(
            DockerImageName.parse("docker.elastic.co/elasticsearch/elasticsearch:9.5.1"))
            .withEnv("xpack.security.enabled", "false")
            .withEnv("discovery.type", "single-node");

    static ElasticsearchOperations operations;
    /** Reads the global index only, as before lot 4 */
    static ProductRepository global;
    /** tv and oven have their index; laptop is listed but its index is missing */
    static ProductRepository routed;
    /** Every listed vertical has its index; old is not batched */
    static ProductRepository indexed;

    @BeforeAll
    static void setUp() throws IOException {
        ClientConfiguration clientConfiguration = ClientConfiguration.builder()
                .connectedTo(ELASTICSEARCH.getHttpHostAddress())
                .build();
        ElasticsearchClient client = ElasticsearchClients.createImperative(Rest5Clients.getRest5Client(clientConfiguration));
        operations = new ElasticsearchTemplate(client, ElasticsearchTestConverters.springBootConverter());
        operations.indexOps(Product.class).createWithMapping();

        List<Product> tv = List.of(rated(1, "tv", 3.0), rated(2, "tv", 4.0), unrated(3, "tv"));
        List<Product> oven = List.of(rated(10, "oven", 2.0), unrated(11, "oven"));
        save(IndexCoordinates.of(Product.INDEX_ALIAS), Stream.of(tv, oven, List.of(rated(20, "laptop", 6.0)))
                .flatMap(List::stream).toList());
        save(verticalIndex("tv"), Stream.concat(tv.stream(), Stream.of(rated(4, "tv", 5.0))).toList());
        save(verticalIndex("oven"), Stream.concat(oven.stream(), Stream.of(rated(12, "oven", 1.0))).toList());
        // Scored outside the batched verticals, excluded so that no rated count sees them
        List<Product> old = List.of(outside(30, "old", false), outside(31, "old", true));
        save(IndexCoordinates.of(Product.INDEX_ALIAS), Stream.concat(old.stream(),
                Stream.of(outside(32, null, true), outside(33, null, false))).toList());
        save(verticalIndex("old"), old);

        global = new ProductRepository(operations);
        routed = new ProductRepository(operations, List.of("tv", "oven", "laptop"));
        indexed = new ProductRepository(operations, List.of("tv", "oven", "old"));
    }

    @Test
    void scoreCountsAndRangeOfTheVerticalGenerationReadTheVerticalIndex() {
        assertThat(global.countMainIndexHavingScore("ECOSCORE", "tv")).isEqualTo(2L);
        assertThat(routed.countMainIndexHavingScore("ECOSCORE", "tv")).isEqualTo(3L);
        assertThat(routed.countMainIndexHavingScoreWithFilters("ECOSCORE", "tv")).isEqualTo(3L);
        assertThat(global.countMainIndexHavingScoreThreshold("ECOSCORE", "tv", SubsetCriteriaOperator.GREATER_THAN, 4.5))
                .isZero();
        assertThat(routed.countMainIndexHavingScoreThreshold("ECOSCORE", "tv", SubsetCriteriaOperator.GREATER_THAN, 4.5))
                .isEqualTo(1L);
        assertThat(global.getScoreRange("ECOSCORE", "tv", 100)).isEqualTo(new ScoreRange(3.0, 4.0));
        assertThat(routed.getScoreRange("ECOSCORE", "tv", 100)).isEqualTo(new ScoreRange(3.0, 5.0));
        assertThat(routed.countMainIndexValidAndRated("tv", null)).isEqualTo(3L);
    }

    @Test
    void impactScoreStatisticsSitemapAndRandomProductsReadTheVerticalIndex() {
        assertThat(global.impactScoreVerticalStats("tv", 1).ratedCount()).isEqualTo(2L);
        assertThat(routed.impactScoreVerticalStats("tv", 1).ratedCount()).isEqualTo(3L);

        assertThat(sitemap(global, "tv")).containsExactly(2L, 1L, 3L);
        assertThat(sitemap(routed, "tv")).containsExactly(4L, 2L, 1L, 3L);

        assertThat(routed.getRandomProducts("tv", null, 10)).extracting(Product::getId)
                .containsExactlyInAnyOrder(1L, 2L, 4L);
    }

    @Test
    void anExportOfSeveralVerticalsReadsTheCommonAliasWhenEveryIndexExists() {
        assertThat(routed.verticalsSearchIndex(List.of("tv", "oven"))).isEqualTo(ProductIndexWriter.VERTICALS_ALIAS);
        assertThat(export(routed, List.of("tv"))).containsExactlyInAnyOrder(1L, 2L, 3L, 4L);
        assertThat(export(routed, List.of("tv", "oven"))).containsExactlyInAnyOrder(1L, 2L, 3L, 4L, 10L, 11L, 12L);
        assertThat(export(global, List.of("tv", "oven"))).containsExactlyInAnyOrder(1L, 2L, 3L, 10L, 11L);
        // a vertical outside the list: the global index
        assertThat(export(routed, List.of("tv", "fridge"))).containsExactlyInAnyOrder(1L, 2L, 3L);
    }

    @Test
    void aListedVerticalWithoutIndexIsReadFromTheGlobalIndex() {
        assertThat(routed.countMainIndexHavingScore("ECOSCORE", "laptop")).isEqualTo(1L);
        assertThat(routed.impactScoreVerticalStats("laptop", 1).ratedCount()).isEqualTo(1L);
        assertThat(sitemap(routed, "laptop")).containsExactly(20L);
        assertThat(export(routed, List.of("laptop"))).containsExactly(20L);
        // the common alias would miss laptop
        assertThat(routed.verticalsSearchIndex(List.of("tv", "laptop"))).isNull();
        assertThat(export(routed, List.of("tv", "laptop"))).containsExactlyInAnyOrder(1L, 2L, 3L, 20L);
    }

    @Test
    void ratedCountsOfEveryVerticalReadTheCommonAliasWhenEveryListedIndexExists() {
        assertThat(global.countMainIndexHavingImpactScore(Map.of())).isEqualTo(4L);
        assertThat(global.countMainIndexValidAndRated(Map.of())).isEqualTo(4L);
        assertThat(indexed.countMainIndexHavingImpactScore(Map.of())).as("1, 2, 4, 10, 12").isEqualTo(5L);
        assertThat(indexed.countMainIndexValidAndRated(Map.of())).isEqualTo(5L);
        // laptop has no index: the common alias would miss it
        assertThat(routed.countMainIndexHavingImpactScore(Map.of())).isEqualTo(4L);
    }

    @Test
    @SuppressWarnings("unchecked")
    void scoreCleanupReadsTheGlobalIndexOnTheAssessmentAndTheVerticalIndexesOnScores() {
        Set<String> batched = Set.of("tv", "oven", "laptop");
        assertThat(global.countScoredOutsideVerticals(batched)).isEqualTo(4L);
        // 33, scored without assessment nor vertical, is no longer searched on the global index (ADR 0026, section 4)
        assertThat(indexed.countScoredOutsideVerticals(batched)).isEqualTo(3L);
        List<Long> ids;
        try (Stream<Long> stream = indexed.exportIdsScoredOutsideVerticals(batched)) {
            ids = stream.toList();
        }
        assertThat(ids).containsExactlyInAnyOrder(30L, 31L, 32L);

        indexed.clearScores(ids, batched);
        operations.indexOps(IndexCoordinates.of(Product.INDEX_ALIAS)).refresh();
        operations.indexOps(IndexCoordinates.of(ProductIndexWriter.VERTICALS_ALIAS)).refresh();

        assertThat(indexed.countScoredOutsideVerticals(batched)).isZero();
        Map<String, Object> cleared = operations.get("30", Map.class, IndexCoordinates.of(ProductIndexWriter.verticalIndex("old")));
        assertThat((Map<String, Object>) cleared.get("scores")).isEmpty();
        Map<String, Object> batchedProduct = operations.get("1", Map.class,
                IndexCoordinates.of(ProductIndexWriter.verticalIndex("tv")));
        assertThat((Map<String, Object>) batchedProduct.get("scores")).containsKey("ECOSCORE");
    }

    @Test
    void theCopyOfAVerticalReadsTheGlobalIndexAdaptively() {
        ExportReadReport report = new ExportReadReport();
        try (Stream<Product> stream = routed.exportGlobalVerticalAdaptive("tv", null, 2, report)) {
            // not 4, which only the vertical index holds
            assertThat(stream.map(Product::getId)).containsExactlyInAnyOrder(1L, 2L, 3L);
        }
        assertThat(report.pageReductions()).isZero();
        try (Stream<Product> stream = routed.exportGlobalVerticalAdaptive("tv", System.currentTimeMillis() + 60_000,
                2, report)) {
            assertThat(stream).as("nothing changed after it").isEmpty();
        }
    }

    private static List<Long> sitemap(ProductRepository repository, String vertical) {
        try (Stream<Product> stream = repository.exportVerticalForSitemap(vertical, 1, null)) {
            return stream.map(Product::getId).collect(Collectors.toList());
        }
    }

    private static List<Long> export(ProductRepository repository, Collection<String> verticals) {
        try (Stream<Product> stream = repository.exportAllInVerticalsAdaptive(verticals, new String[] { "id" }, 2,
                new ExportReadReport())) {
            return stream.map(Product::getId).collect(Collectors.toList());
        }
    }

    private static Product unrated(long id, String vertical) {
        Product p = new Product(id);
        p.setVertical(vertical);
        p.setExcluded(false);
        p.setLastChange(System.currentTimeMillis());
        p.setOffersCount(2);
        return p;
    }

    private static Product rated(long id, String vertical, double score) {
        Product p = unrated(id, vertical);
        p.setScores(Map.of("ECOSCORE", new Score("ECOSCORE", score)));
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(1);
        meta.setStatus(ImpactScoreMeta.Status.RATED.name());
        meta.setScoredAt(System.currentTimeMillis());
        p.setImpactScoreMeta(meta);
        return p;
    }

    private static Product outside(long id, String vertical, boolean assessed) {
        Product p = rated(id, vertical, 1.0);
        p.setExcluded(true);
        if (!assessed) {
            p.setImpactScoreMeta(null);
        }
        return p;
    }

    private static void save(IndexCoordinates index, List<Product> products) {
        operations.save(products, index);
        operations.indexOps(index).refresh();
    }

    /**
     * Creates {@code products-v-<id>-1} behind the aliases {@code products-v-<id>} and {@code products-verticals}, as
     * the api's manager does.
     */
    @SuppressWarnings("unchecked")
    private static IndexCoordinates verticalIndex(String id) throws IOException {
        Document mapping = Document.parse(resource("/product-mappings.json"));
        mapping.put("dynamic_templates", ((List<Map<String, Map<String, Object>>>) mapping.get("dynamic_templates"))
                .stream().filter(t -> t.values().stream().map(d -> String.valueOf(d.get("path_match")))
                        .noneMatch(p -> p.startsWith("scores.") || p.startsWith("attributes.indexed.")))
                .toList());
        mapping.put("_source", Map.of("excludes", List.of("embedding")));
        Map<String, Object> properties = (Map<String, Object>) mapping.get("properties");
        properties.put("scores", Map.of("dynamic", "false", "properties", Map.of("ECOSCORE", Map.of("properties",
                Map.of("value", Map.of("type", "double"), "ranking", Map.of("type", "integer"))))));
        Settings settings = Settings.parse(resource("/product-settings.json"));
        ((Map<String, Object>) settings.get("index")).put("number_of_shards", "1");

        String alias = ProductIndexWriter.verticalIndex(id);
        IndexOperations index = operations.indexOps(IndexCoordinates.of(alias + "-1"));
        index.create(settings, mapping);
        index.alias(new AliasActions(new AliasAction.Add(AliasActionParameters.builder().withIndices(alias + "-1")
                .withAliases(alias, ProductIndexWriter.VERTICALS_ALIAS).build())));
        return IndexCoordinates.of(alias);
    }

    private static String resource(String path) throws IOException {
        try (InputStream in = ProductRepositoryVerticalIndexReadIT.class.getResourceAsStream(path)) {
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
