package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Decision 1 of 2026-11-29 (GOU-3039, GOU-3095): in V2, the dishwasher and washing-machine energy block is the EU energy
 * efficiency index, lower is better, and the kWh per 100 cycles no longer counts. A compact appliance that uses few kWh
 * but has a poor EEI no longer ranks above a large efficient one. Without EEI the criterion is absent, never replaced
 * by the kWh. Runs the real scoring chain, in production order, on the real configurations.
 */
class EnergyEfficiencyIndexCriterionTest {

    private static final String EEI = "ENERGY_EFFICIENCY_INDEX";
    private static final String KWH = "ENERGY_CONSUMPTION_100_CYCLES";

    /** EEI of products 1 to 5, the kWh per 100 cycles goes the other way (the compact one is product 5). */
    private static final double[] EEI_VALUES = { 30, 40, 50, 60, 70 };
    private static final double[] KWH_VALUES = { 90, 80, 70, 60, 50 };
    private static final long WITHOUT_EEI = 6L;

    static Stream<Arguments> verticals() {
        VerticalsConfigService service = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        Map<String, String> common = new LinkedHashMap<>();
        common.put("WATER_CONSUMPTION", "10");
        common.put("WARRANTY", "2");
        common.put("NOISE_LEVEL", "44");
        common.put("REPAIRABILITY_INDEX", "8");
        common.put("WEIGHT", "45");
        common.put("POWER_CONSUMPTION_OFF", "0.5");
        common.put("CLASSE_ENERGY", "C");
        Map<String, String> dishwasher = new LinkedHashMap<>(common);
        dishwasher.put("POWER_CONSUMPTION_STANDBY", "0.5");
        return Stream.of(Arguments.of("dishwasher", service.getConfigById("dishwasher"), dishwasher),
                Arguments.of("washing-machine", service.getConfigById("washing-machine"), common));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("verticals")
    void v2RatesEnergyOnTheEfficiencyIndexWithoutFallbackOnTheKwh(String id, VerticalConfig vertical,
            Map<String, String> common) {
        List<Product> products = new ArrayList<>();
        for (int i = 0; i < EEI_VALUES.length; i++) {
            Product product = product(i + 1L, common);
            put(product, EEI, EEI_VALUES[i]);
            put(product, KWH, KWH_VALUES[i]);
            products.add(product);
        }
        Product withoutEei = product(WITHOUT_EEI, common);
        put(withoutEei, KWH, 40);
        products.add(withoutEei);

        withVersion(vertical, ImpactScoreConfig.METHODOLOGY_V2, () -> score(vertical, products));

        // Lower EEI, better score, whatever the kWh
        for (int i = 1; i < EEI_VALUES.length; i++) {
            assertThat(product(products, i).ecoscore().getValue()).as("ImpactScore of %s against %s", i, i + 1)
                    .isGreaterThan(product(products, i + 1).ecoscore().getValue());
        }
        assertThat(product(products, 1).getScores().get(EEI).getRelativ().getValue()).isCloseTo(5.0, within(1e-9));
        for (Product product : products) {
            assertThat(product.getImpactScoreMeta().getRealCriteria()).as("criteria of %s", product.getId())
                    .doesNotContain(KWH);
        }

        // Without EEI: the criterion is absent and its weight is redistributed, the kWh is not a fallback
        Map<String, Double> matrix = vertical.getImpactScoreConfig().getV2().getCriteriasPonderation();
        double share = matrix.get(EEI) / matrix.values().stream().mapToDouble(Double::doubleValue).sum();
        ImpactScoreMeta meta = withoutEei.getImpactScoreMeta();
        assertThat(meta.getRealCriteria()).doesNotContain(EEI, KWH);
        assertThat(meta.getRealWeightCoverage())
                .isCloseTo(product(products, 1).getImpactScoreMeta().getRealWeightCoverage() - share, within(1e-9));
        // Every other criterion is real here, so it stays rated (dishwasher: 0.614 against 0.60)
        assertThat(meta.getStatus()).isEqualTo(ImpactScoreMeta.Status.RATED.name());
    }

    /**
     * GOU-5611: the kWh per 100 cycles of a washing machine is information. Missing, plausible or absurd, it changes
     * neither the ImpactScore, nor the DATA_QUALITY, nor the status of any product of the cohort.
     */
    @Test
    void kwhOfAWashingMachineChangesNoScore() {
        Arguments washer = verticals().filter(arguments -> "washing-machine".equals(arguments.get()[0])).findFirst()
                .orElseThrow();
        VerticalConfig vertical = (VerticalConfig) washer.get()[1];
        @SuppressWarnings("unchecked")
        Map<String, String> common = (Map<String, String>) washer.get()[2];
        List<List<String>> outcomes = new ArrayList<>();
        for (double[] kwh : new double[][] { {}, KWH_VALUES, { 377, 54, 0.49, 338, 47 } }) {
            List<Product> products = new ArrayList<>();
            for (int i = 0; i < EEI_VALUES.length; i++) {
                Product product = product(i + 1L, common);
                put(product, EEI, EEI_VALUES[i]);
                if (kwh.length > 0) {
                    put(product, KWH, kwh[i]);
                }
                products.add(product);
            }
            score(vertical, products);
            outcomes.add(products.stream().map(product -> product.ecoscore().getValue() + " "
                    + product.getScores().get("DATA_QUALITY").getValue() + " " + product.getImpactScoreMeta().getStatus()
                    + " " + product.getImpactScoreMeta().getRealWeightCoverage()).toList());
        }
        assertThat(outcomes.get(1)).as("plausible kWh against none").isEqualTo(outcomes.get(0));
        assertThat(outcomes.get(2)).as("absurd kWh against none").isEqualTo(outcomes.get(0));
    }

    private static Product product(long id, Map<String, String> attributes) {
        Product product = new Product(id);
        attributes.forEach((key, value) -> product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value)));
        return product;
    }

    private static void put(Product product, String key, double value) {
        product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, String.valueOf(value)));
    }

    private static void score(VerticalConfig vertical, List<Product> products) {
        Logger logger = LoggerFactory.getLogger(EnergyEfficiencyIndexCriterionTest.class);
        List<AbstractAggregationService> services = new ArrayList<>();
        services.add(new CleanScoreAggregationService(logger));
        services.add(new Attribute2ScoreAggregationService(logger));
        services.add(new BrandScoresAggregationService(logger, mock(BrandService.class)));
        services.add(new DataCompletion2ScoreAggregationService(logger));
        services.add(new EcoScoreAggregationService(logger));
        services.add(new ParticipatingScoresAggregationService(logger));
        new ScoringBatchedAggregator(services).score(products, vertical);
    }

    private static void withVersion(VerticalConfig vertical, int version, Runnable body) {
        ImpactScoreConfig config = vertical.getImpactScoreConfig();
        try {
            config.setMethodologyVersionOverride(version);
            body.run();
        } finally {
            config.setMethodologyVersionOverride(null);
        }
    }

    private static Product product(List<Product> products, long id) {
        return products.stream().filter(product -> product.getId() == id).findFirst().orElseThrow();
    }
}
