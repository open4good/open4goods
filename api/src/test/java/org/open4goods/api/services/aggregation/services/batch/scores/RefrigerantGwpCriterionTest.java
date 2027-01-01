package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3096: in V2, the air-conditioner {@code REFRIGERANT_GWP} criterion is the reference GWP of the refrigerant
 * ({@code v2.criteriaValueTables}), not the GWP declared in EPREL; an unknown refrigerant gives no GWP, nothing is
 * imputed; V1 keeps the declared GWP. Runs the real scoring chain, in production order, on the real configuration.
 */
class RefrigerantGwpCriterionTest {

    private static final String GWP = "REFRIGERANT_GWP";
    private static final String REFRIGERANT = "REFRIGERANT_NAME";

    private static final long R32_DECLARED_550 = 1L;
    private static final long R32_HYPHEN = 2L;
    private static final long R290 = 3L;
    private static final long R410A = 4L;
    private static final long UNKNOWN_REFRIGERANT = 5L;
    private static final long NO_REFRIGERANT = 6L;

    private static VerticalConfig airConditioner;

    @BeforeAll
    static void loadVertical() {
        VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        airConditioner = service.getConfigById("air-conditioner");
        assertThat(airConditioner.getImpactScoreConfig().isAtLeastV2()).as("air conditioners in V2").isTrue();
    }

    @Test
    void v2ReadsTheReferenceGwpOfTheRefrigerant() {
        List<Product> products = cohort();

        score(products);

        assertGwp(product(products, R32_DECLARED_550), 675.0);
        assertGwp(product(products, R32_HYPHEN), 675.0);
        assertGwp(product(products, R290), 3.0);
        assertGwp(product(products, R410A), 2088.0);
        // Same refrigerant, same GWP score, whatever the declared GWP
        assertThat(product(products, R32_DECLARED_550).getScores().get(GWP).getRelativ().getValue())
                .isEqualTo(product(products, R32_HYPHEN).getScores().get(GWP).getRelativ().getValue());

        for (long id : List.of(UNKNOWN_REFRIGERANT, NO_REFRIGERANT)) {
            Product product = product(products, id);
            assertThat(product.getScores()).as("scores of %s", id).doesNotContainKey(GWP);
            assertThat(product.getImpactScoreMeta().getRealCriteria()).as("criteria of %s", id).doesNotContain(GWP);
            assertThat(ImpactScoreCoverage.criteriaWithValue(product, airConditioner)).doesNotContain(GWP);
            assertThat(product.getImpactScoreMeta().getStatus()).isEqualTo(ImpactScoreMeta.Status.RATED.name());
        }
        Product known = product(products, R32_DECLARED_550);
        assertThat(known.getImpactScoreMeta().getRealCriteria()).contains(GWP);
        assertThat(ImpactScoreCoverage.criteriaWithValue(known, airConditioner)).contains(GWP);
    }

    @Test
    void v1KeepsTheDeclaredGwp() {
        List<Product> products = cohort();
        ImpactScoreConfig config = airConditioner.getImpactScoreConfig();
        try {
            config.setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V1);
            score(products);
        } finally {
            config.setMethodologyVersionOverride(null);
        }

        Score declared = product(products, R32_DECLARED_550).getScores().get(GWP);
        assertThat(declared.getAbsolute().getValue()).isEqualTo(550.0);
        assertThat(declared.getMetadatas().get(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA))
                .isNotEqualTo(REFRIGERANT);
        assertThat(product(products, UNKNOWN_REFRIGERANT).getScores().get(GWP).getAbsolute().getValue()).isEqualTo(3.0);
    }

    @Test
    void theValueTableEntersTheMethodologyRevision() {
        ImpactScoreConfig config = airConditioner.getImpactScoreConfig();
        String revision = config.getMethodologyRevision();
        Double r32 = config.getV2().getCriteriaValueTables().get(GWP).getValues().put("R32", 550.0);
        try {
            config.refreshMethodologyRevision();
            assertThat(config.getMethodologyRevision()).isNotEqualTo(revision);
        } finally {
            config.getV2().getCriteriaValueTables().get(GWP).getValues().put("R32", r32);
            config.refreshMethodologyRevision();
        }
        assertThat(config.getMethodologyRevision()).isEqualTo(revision);
    }

    private static void assertGwp(Product product, double raw) {
        Score score = product.getScores().get(GWP);
        assertThat(score).as("GWP of %s", product.getId()).isNotNull();
        assertThat(score.getVirtual()).isNotEqualTo(Boolean.TRUE);
        assertThat(score.getAbsolute().getValue()).as("raw GWP of %s", product.getId()).isEqualTo(raw);
        assertThat(score.getMetadatas()).containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA,
                REFRIGERANT);
    }

    /** Air conditioners with the same energy data and a designed refrigerant and declared GWP. */
    private static List<Product> cohort() {
        List<Product> products = new ArrayList<>();
        products.add(airConditioner(R32_DECLARED_550, "A+++", "R32", "550"));
        products.add(airConditioner(R32_HYPHEN, "A+++", "R-32", "675"));
        products.add(airConditioner(R290, "A++", "R290", "3"));
        products.add(airConditioner(R410A, "A", "R410A", "2088"));
        products.add(airConditioner(UNKNOWN_REFRIGERANT, "A+", "R290/90", "3"));
        products.add(airConditioner(NO_REFRIGERANT, "A+", null, "675"));
        return products;
    }

    private static Product airConditioner(long id, String energyClass, String refrigerant, String declaredGwp) {
        Product product = new Product(id);
        put(product, "CLASSE_ENERGY", energyClass);
        put(product, "POWER_CONSUMPTION_TYPICAL", String.valueOf(700 + id * 10));
        put(product, "WARRANTY", "2");
        put(product, GWP, declaredGwp);
        if (refrigerant != null) {
            put(product, REFRIGERANT, refrigerant);
        }
        return product;
    }

    private static void put(Product product, String key, String value) {
        product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value));
    }

    private static void score(List<Product> products) {
        Logger logger = LoggerFactory.getLogger(RefrigerantGwpCriterionTest.class);
        List<AbstractAggregationService> services = new ArrayList<>();
        services.add(new CleanScoreAggregationService(logger));
        services.add(new Attribute2ScoreAggregationService(logger));
        services.add(new BrandScoresAggregationService(logger, mock(BrandService.class)));
        services.add(new DataCompletion2ScoreAggregationService(logger));
        services.add(new EcoScoreAggregationService(logger));
        services.add(new ParticipatingScoresAggregationService(logger));
        new ScoringBatchedAggregator(services).score(products, airConditioner);
    }

    private static Product product(List<Product> products, long id) {
        return products.stream().filter(product -> product.getId() == id).findFirst().orElseThrow();
    }
}
