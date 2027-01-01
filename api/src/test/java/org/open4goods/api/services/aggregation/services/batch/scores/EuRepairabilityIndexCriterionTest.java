package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3098: the smartphones V2 matrix weights the EU repairability index (1 to 5, Reg. (EU) 2023/1669) with the
 * weight the EU class had, on a fixed 1-5 scale. Two GTIN of the same class no longer tie, the declared class no
 * longer decides, and a product without index gets no repairability score, never one read from its class. Runs the
 * real scoring chain, in production order, on the real smartphones configuration.
 */
class EuRepairabilityIndexCriterionTest {

    private static final String INDEX = "EU_REPAIRABILITY_INDEX";
    private static final String CLASS = "EU_REPAIRABILITY_CLASS";

    /** Class B, index 3.16: as declared in EPREL for the Samsung SM-S918B (registration 2887824). */
    private static final long B_316 = 1L;
    private static final long B_390 = 2L;
    /** Class C, index 3.35: as declared in EPREL for an iPhone 15 (registration 2704402); Table 4 gives B. */
    private static final long C_335 = 3L;
    private static final long A_500 = 4L;
    private static final long CLASS_ONLY = 5L;

    private static VerticalConfig smartphones;

    @BeforeAll
    static void loadVertical() {
        VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        smartphones = service.getConfigById("smartphones");
        assertThat(smartphones).isNotNull();
    }

    @Test
    void theV2MatrixWeightsTheIndexWithTheWeightOfTheClass() {
        Map<String, Double> matrix = smartphones.getImpactScoreConfig().getV2().getCriteriasPonderation();
        assertThat(matrix).doesNotContainKey(CLASS).containsEntry(INDEX, 0.5);
        assertThat(smartphones.getImpactScoreConfig().isAtLeastV2()).isTrue();
    }

    @Test
    void theIndexIsScoredOnTheFixedScaleOfTheRegulation() {
        List<Product> products = new ArrayList<>();
        products.add(phone(B_316, "B", "3.16"));
        products.add(phone(B_390, "B", "3.90"));
        products.add(phone(C_335, "C", "3.35"));
        products.add(phone(A_500, "A", "5.00"));
        products.add(phone(CLASS_ONLY, "A", null));

        score(products);

        // 1 gives 0, 5 gives 5, linear in between, whatever the cohort
        assertIndexScore(product(products, B_316), 3.16, 2.70);
        assertIndexScore(product(products, B_390), 3.90, 3.625);
        assertIndexScore(product(products, C_335), 3.35, 2.9375);
        assertIndexScore(product(products, A_500), 5.00, 5.0);

        // Same class, same other criteria: the index separates them
        assertThat(product(products, B_390).ecoscore().getValue())
                .isGreaterThan(product(products, B_316).ecoscore().getValue());
        // The declared class no longer decides: C at 3.35 is above B at 3.16
        assertThat(product(products, C_335).ecoscore().getValue())
                .isGreaterThan(product(products, B_316).ecoscore().getValue());

        // No index: no repairability criterion, never read from the class, its weight redistributed
        Product classOnly = product(products, CLASS_ONLY);
        Product rated = product(products, B_316);
        assertThat(classOnly.getScores()).doesNotContainKey(INDEX);
        assertThat(classOnly.getImpactScoreMeta().getRealCriteria()).doesNotContain(INDEX, CLASS);
        assertThat(classOnly.getImpactScoreMeta().getRealWeightCoverage())
                .isCloseTo(rated.getImpactScoreMeta().getRealWeightCoverage() - 0.5, within(1e-6));

        Map<String, Double> weights = smartphones.getImpactScoreConfig().getV2().getCriteriasPonderation();
        for (Product product : products) {
            ImpactScoreMeta meta = product.getImpactScoreMeta();
            assertThat(meta.getMethodologyVersion()).isEqualTo(2);
            assertThat(meta.getRealCriteria()).as("criteria of %s", product.getId()).doesNotContain(CLASS);
            double realWeight = 0;
            double weightedSum = 0;
            for (String criterion : meta.getRealCriteria()) {
                realWeight += weights.get(criterion);
                weightedSum += weights.get(criterion) * product.getScores().get(criterion).getRelativ().getValue();
            }
            assertThat(product.ecoscore().getValue()).as("ImpactScore of %s", product.getId())
                    .isCloseTo(4.0 * weightedSum / realWeight, within(1e-9));
        }
    }

    private static void assertIndexScore(Product product, double raw, double expected) {
        Score score = product.getScores().get(INDEX);
        assertThat(score).as("index score of %s", product.getId()).isNotNull();
        assertThat(score.getVirtual()).as("virtual index of %s", product.getId()).isNotEqualTo(Boolean.TRUE);
        assertThat(score.getAbsolute().getValue()).as("raw index of %s", product.getId()).isEqualTo(raw);
        assertThat(score.getRelativ().getValue()).as("0-5 index of %s", product.getId())
                .isCloseTo(expected, within(1e-9));
        assertThat(product.getImpactScoreMeta().getRealCriteria()).contains(INDEX);
    }

    /** A smartphone with the same warranty, energy class and weight, and the given EU repairability data. */
    private static Product phone(long id, String repairabilityClass, String repairabilityIndex) {
        Product product = new Product(id);
        Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
        indexed.put("WARRANTY", new IndexedAttribute("WARRANTY", "2"));
        indexed.put("CLASSE_ENERGY", new IndexedAttribute("CLASSE_ENERGY", "B"));
        indexed.put("WEIGHT", new IndexedAttribute("WEIGHT", "0.2"));
        indexed.put(CLASS, new IndexedAttribute(CLASS, repairabilityClass));
        if (repairabilityIndex != null) {
            indexed.put(INDEX, new IndexedAttribute(INDEX, repairabilityIndex));
        }
        return product;
    }

    private static void score(List<Product> products) {
        Logger logger = LoggerFactory.getLogger(EuRepairabilityIndexCriterionTest.class);
        List<AbstractAggregationService> services = new ArrayList<>();
        services.add(new CleanScoreAggregationService(logger));
        services.add(new Attribute2ScoreAggregationService(logger));
        services.add(new BrandScoresAggregationService(logger, mock(BrandService.class)));
        services.add(new DataCompletion2ScoreAggregationService(logger));
        services.add(new EcoScoreAggregationService(logger));
        services.add(new ParticipatingScoresAggregationService(logger));
        new ScoringBatchedAggregator(services).score(products, smartphones);
    }

    private static Product product(List<Product> products, long id) {
        return products.stream().filter(product -> product.getId() == id).findFirst().orElseThrow();
    }
}
