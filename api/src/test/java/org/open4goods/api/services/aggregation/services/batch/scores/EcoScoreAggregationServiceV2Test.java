package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.aggregation.services.batch.scores.EcoScoreAggregationService.Coverage;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.LoggerFactory;

/**
 * GOU-1879: ImpactScore methodology V2 on a synthetic matrix (design {@code docs/impactscore/v2-design.md}, 2.2 and
 * 2.4). Weights A 0.5, B 0.3, C 0.2, D 0 and a coverage threshold of 0.5.
 */
class EcoScoreAggregationServiceV2Test {

    private static final double THRESHOLD = 0.5;

    @Test
    void weightsAreRedistributedOverTheRealCriteria() {
        Product complete = product(1L, Map.of("A", 4.0, "B", 2.0, "C", 1.0));
        Product heavyOnly = product(2L, Map.of("A", 3.0));

        score(List.of(complete, heavyOnly));

        // 4 x (0.5 x 4 + 0.3 x 2 + 0.2 x 1) / 1
        assertRated(complete, 11.2, 1.0, 3);
        assertThat(complete.getImpactScoreMeta().getRealCriteria()).as("matrix order").containsExactly("A", "B", "C");
        // A alone: its weight is the whole real weight
        assertRated(heavyOnly, 12.0, 0.5, 1);
        assertThat(heavyOnly.getImpactScoreMeta().getRealCriteria()).containsExactly("A");
    }

    @Test
    void singleCriterionAboveTheThresholdIsNotRatedBelowTheMinimumCount() {
        VerticalConfig vertical = vertical();
        vertical.getImpactScoreConfig().getV2().setMinRealCriteriaCount(2);
        Product heavyOnly = product(1L, Map.of("A", 3.0));
        Product two = product(2L, Map.of("A", 3.0, "C", 1.0));

        score(List.of(heavyOnly, two), vertical);

        // GOU-3467: A alone covers 0.5, the threshold, but one criterion is not enough
        assertThat(heavyOnly.ecoscore()).isNull();
        ImpactScoreMeta meta = heavyOnly.getImpactScoreMeta();
        assertThat(meta.getStatus()).isEqualTo(ImpactScoreMeta.Status.NOT_RATED.name());
        assertThat(meta.getNotRatedReason()).isEqualTo(ImpactScoreMeta.NotRatedReason.FEW_CRITERIA.name());
        assertThat(meta.getRealCriteriaCount()).isEqualTo(1);
        // 4 x (0.5 x 3 + 0.2 x 1) / 0.7
        assertRated(two, 4.0 * 1.7 / 0.7, 0.7, 2);
    }

    @Test
    void coverageThresholdIsInclusive() {
        Product atThreshold = product(1L, Map.of("B", 5.0, "C", 5.0));

        score(List.of(atThreshold));

        assertRated(atThreshold, 20.0, 0.5, 2);
    }

    @Test
    void productBelowTheThresholdIsNotRated() {
        Product below = product(1L, Map.of("B", 5.0));
        EcoScoreRanking stale = new EcoScoreRanking();
        stale.setGlobalPosition(7);
        stale.setGlobalCount(10);
        below.setRanking(stale);
        Product rated = product(2L, Map.of("A", 2.0));

        score(List.of(below, rated));

        assertThat(below.ecoscore()).as("no ImpactScore, not even virtual").isNull();
        assertThat(below.getScores()).as("real sub-scores are kept").containsKey("B");
        assertThat(below.getRanking().getGlobalPosition()).isZero();
        assertThat(below.getRanking().getGlobalCount()).isZero();
        assertThat(below.getRanking().getGlobalBest()).isNull();
        ImpactScoreMeta meta = below.getImpactScoreMeta();
        assertThat(meta.getStatus()).isEqualTo(ImpactScoreMeta.Status.NOT_RATED.name());
        assertThat(meta.getNotRatedReason()).isEqualTo(ImpactScoreMeta.NotRatedReason.LOW_COVERAGE.name());
        assertThat(meta.getRealWeightCoverage()).isCloseTo(0.3, within(1e-9));
        assertThat(meta.getRealCriteriaCount()).isEqualTo(1);
        assertThat(meta.getRealCriteria()).as("real criteria, even not rated").containsExactly("B");
        assertThat(meta.getTotalCriteriaCount()).isEqualTo(3);
        assertThat(rated.getRanking().getGlobalCount()).isEqualTo(1);
    }

    @Test
    void productWithoutRealCriterionIsNotRated() {
        Product none = product(1L, Map.of("D", 4.0));
        Score imputed = score("A", 4.0);
        imputed.setVirtual(true);
        none.getScores().put("A", imputed);
        Score unreadable = new Score("B", null);
        none.getScores().put("B", unreadable);

        score(List.of(none));

        assertThat(none.ecoscore()).isNull();
        ImpactScoreMeta meta = none.getImpactScoreMeta();
        assertThat(meta.getStatus()).isEqualTo(ImpactScoreMeta.Status.NOT_RATED.name());
        assertThat(meta.getNotRatedReason()).isEqualTo(ImpactScoreMeta.NotRatedReason.NO_REAL_CRITERIA.name());
        assertThat(meta.getRealWeightCoverage()).isZero();
        assertThat(meta.getRealCriteriaCount()).isZero();
        assertThat(meta.getRealCriteria()).isEmpty();
        // D, weighted 0, is not a criterion
        assertThat(meta.getTotalCriteriaCount()).isEqualTo(3);
    }

    @Test
    void onlyRatedProductsAreRankedAndTiesShareARank() {
        Product worst = product(1L, Map.of("A", 4.0, "B", 2.0, "C", 1.0));
        Product tiedLow = product(2L, Map.of("A", 3.0));
        Product best = product(3L, Map.of("B", 5.0, "C", 5.0));
        Product notRated = product(4L, Map.of("C", 5.0));
        Product tiedHigh = product(6L, Map.of("A", 3.0));

        score(List.of(tiedHigh, best, notRated, worst, tiedLow));

        // Rated: worst 11.2, tiedLow and tiedHigh 12, best 20
        assertRanking(worst, 0, 4, tiedLow.getId());
        assertRanking(tiedLow, 1, 2, best.getId());
        assertRanking(tiedHigh, 1, 2, best.getId());
        assertRanking(best, 3, 1, null);
        for (Product product : List.of(worst, tiedLow, tiedHigh, best)) {
            assertThat(product.getRanking().getGlobalCount()).isEqualTo(4);
            assertThat(product.getRanking().getGlobalBest()).isEqualTo(best.getId());
            assertThat(product.ecoscore().getAbsolute().getCount()).isEqualTo(4);
            assertThat(product.ecoscore().getRelativ().getCount()).isEqualTo(4);
        }
        assertThat(notRated.ecoscore()).isNull();
        assertThat(notRated.getRanking().getGlobalPosition()).isZero();
    }

    @Test
    void reservedPlacesGoToTheBestFilledProductsThenTheScoreOrderResumes() {
        // GOU-5744: 0.8 of the weight is A and B; A alone (0.5) and A with C (0.7) are left out
        Product first = product(1L, Map.of("A", 4.0, "B", 4.0));
        Product tiedLow = product(2L, Map.of("A", 3.0, "B", 3.0));
        Product tiedHigh = product(3L, Map.of("A", 3.0, "B", 3.0));
        Product third = product(4L, Map.of("A", 2.0, "B", 2.0));
        Product heldBack = product(5L, Map.of("A", 5.0));
        Product partial = product(6L, Map.of("A", 2.5, "C", 2.5));

        List<Product> products = List.of(first, tiedLow, tiedHigh, third, heldBack, partial);
        score(products, reserving(2, 0.8));

        // Two places, three holders: the second place is shared
        assertRanking(first, 5, 1, null);
        assertRanking(tiedLow, 3, 2, first.getId());
        assertRanking(tiedHigh, 3, 2, first.getId());
        // Then the scores, the best one of the vertical included
        assertRanking(heldBack, 2, 4, tiedLow.getId());
        assertRanking(partial, 1, 5, heldBack.getId());
        assertRanking(third, 0, 6, partial.getId());
        // No score changes
        assertThat(heldBack.ecoscore().getValue()).isCloseTo(20.0, within(1e-9));
        assertThat(first.ecoscore().getValue()).isCloseTo(16.0, within(1e-9));
        assertThat(products).allSatisfy(product -> {
            assertThat(product.getRanking().getReservedCount()).isEqualTo(3);
            assertThat(product.getRanking().getGlobalBest()).isEqualTo(first.getId());
        });
        assertThat(products).filteredOn(product -> product.getRanking().holdsReservedPlace())
                .containsExactly(first, tiedLow, tiedHigh);
        // The place by the score alone stays readable
        assertThat(heldBack.getRanking().getScorePosition()).isEqualTo(1);
        assertThat(heldBack.getRanking().getScoreWorse()).isEqualTo(5);
        assertThat(first.getRanking().getScorePosition()).isEqualTo(2);
        assertThat(partial.getRanking().getScorePosition()).isEqualTo(5);
        assertThat(partial.getRanking().getScoreWorse()).isEqualTo(1);
    }

    @Test
    void aProductLeftOutIsNeverTiedWithAHolderOfTheSameScore() {
        Product leftOut = product(1L, Map.of("A", 5.0));
        Product holder = product(2L, Map.of("A", 5.0, "B", 5.0));

        score(List.of(leftOut, holder), reserving(10, 0.8));

        assertThat(leftOut.ecoscore().getValue()).isEqualTo(holder.ecoscore().getValue());
        assertRanking(holder, 1, 1, null);
        assertRanking(leftOut, 0, 2, holder.getId());
        assertThat(leftOut.getRanking().getScorePosition()).isEqualTo(1);
        assertThat(heldBack(leftOut)).as("no lower score comes before it").isFalse();
        assertThat(holder.getRanking().passesBetterScores()).isFalse();

        // Ten holders, the tenth tied with the one left out: still nobody with a lower score before it
        List<Product> tied = new ArrayList<>(List.of(leftOut, holder));
        for (long id = 3; id <= 11; id++) {
            tied.add(product(id, Map.of("A", 5.0, "B", 6.0)));
        }
        score(tied, reserving(10, 0.8));
        assertThat(holder.getRanking().getGlobalPosition()).isEqualTo(10);
        assertThat(leftOut.getRanking().getGlobalPosition()).isEqualTo(11);
        assertThat(heldBack(leftOut)).isFalse();

        // A holder with a lower score: the one left out is held back, that holder comes before a better score
        Product lower = product(12L, Map.of("A", 1.0, "B", 1.0));
        score(List.of(leftOut, holder, lower), reserving(10, 0.8));
        assertThat(leftOut.getRanking().getGlobalPosition()).isEqualTo(3);
        assertThat(heldBack(leftOut)).isTrue();
        assertThat(lower.getRanking().passesBetterScores()).isTrue();
        assertThat(heldBack(lower)).isFalse();
    }

    private static boolean heldBack(Product product) {
        return product.getRanking().passedByLowerScores(product.ecoscore().getRanking());
    }

    @Test
    void fewerEligibleProductsThanPlacesLeaveNoHole() {
        Product eligible = product(1L, Map.of("A", 1.0, "B", 1.0));
        Product better = product(2L, Map.of("A", 5.0));
        Product good = product(3L, Map.of("A", 4.0));

        score(List.of(eligible, better, good), reserving(10, 0.8));

        assertRanking(eligible, 2, 1, null);
        assertRanking(better, 1, 2, eligible.getId());
        assertRanking(good, 0, 3, better.getId());

        // None at all: the order of the scores
        score(List.of(better, good), reserving(10, 0.8));
        assertRanking(better, 1, 1, null);
        assertThat(better.getRanking().getReservedCount()).isZero();
        assertThat(better.getRanking().holdsReservedPlace()).isFalse();
    }

    @Test
    void theExactCoverageIsComparedNotItsRounding() {
        VerticalConfig vertical = reserving(1, 0.8);
        Map<String, Double> weights = new LinkedHashMap<>();
        weights.put("A", 0.795);
        weights.put("B", 0.005);
        weights.put("C", 0.2);
        vertical.getImpactScoreConfig().getV2().setCriteriasPonderation(weights);
        Product almost = product(1L, Map.of("A", 5.0));
        Product exactly = product(2L, Map.of("A", 2.0, "B", 2.0));

        score(List.of(almost, exactly), vertical);

        // 79.5 % would read "80 %"
        assertRanking(exactly, 1, 1, null);
        assertRanking(almost, 0, 2, exactly.getId());
    }

    @Test
    void placesAreNotReservedInAnEnvironmentThatDoesNotListTheVertical() {
        VerticalConfig vertical = reserving(10, 0.8);
        vertical.getImpactScoreConfig().setReservedPlacesEnabled(false);
        Product eligible = product(1L, Map.of("A", 1.0, "B", 1.0));
        Product better = product(2L, Map.of("A", 5.0));

        score(List.of(eligible, better), vertical);

        assertRanking(better, 1, 1, null);
        assertRanking(eligible, 0, 2, better.getId());
        assertThat(better.getRanking().getReservedCount()).isNull();
        assertThat(better.getRanking().getScorePosition()).isNull();
        assertThat(better.getRanking().getScoreWorse()).isNull();
    }

    @Test
    void turningTheRuleOffLeavesNothingOfIt() {
        for (int version : new int[] { ImpactScoreConfig.METHODOLOGY_V2, ImpactScoreConfig.METHODOLOGY_V1 }) {
            Product eligible = product(1L, Map.of("A", 1.0, "B", 1.0));
            Product better = product(2L, Map.of("A", 5.0));
            List<Product> products = List.of(eligible, better);
            score(products, reserving(1, 0.8));
            assertThat(better.getRanking().getGlobalPosition()).isEqualTo(2);

            VerticalConfig off = vertical();
            off.getImpactScoreConfig().setMethodologyVersion(version);
            score(products, off);

            assertThat(products).as("V%s", version).allSatisfy(product -> {
                assertThat(product.getRanking().getReservedCount()).isNull();
                assertThat(product.getRanking().getScorePosition()).isNull();
                assertThat(product.getRanking().getScoreWorse()).isNull();
            });
            assertThat(better.getRanking().getGlobalPosition()).isEqualTo(1);
        }
    }

    @Test
    void storedSubScoresAreNotRecomputedInV2() {
        Product product = product(1L, Map.of("A", 4.0));

        assertThat(service().recomputeFromStoredSubScores(product, vertical())).isNull();
    }

    @Test
    void coverageReasonOnTheThresholdBounds() {
        // Rounding below an inclusive threshold stays rated
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.3 - 1e-12, 1.0, 1, 3, 1.0, List.of()), 0.3, null))
                .isNull();
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.3 - 1e-6, 1.0, 1, 3, 1.0, List.of()), 0.3, null))
                .isEqualTo(ImpactScoreMeta.NotRatedReason.LOW_COVERAGE);
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(1.0, 1.0, 3, 3, 1.0, List.of()), 1.0, null)).isNull();
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.0, 1.0, 0, 3, 0.0, List.of()), 0.3, null))
                .isEqualTo(ImpactScoreMeta.NotRatedReason.NO_REAL_CRITERIA);
        // No threshold: only C = 0 is not rated
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.01, 1.0, 1, 3, 1.0, List.of()), null, null)).isNull();
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.0, 1.0, 0, 3, 0.0, List.of()), null, null))
                .isEqualTo(ImpactScoreMeta.NotRatedReason.NO_REAL_CRITERIA);
    }

    @Test
    void minRealCriteriaCountIsCheckedAfterNoCriteriaAndBeforeCoverage() {
        // GOU-3467: one real criterion holding the whole coverage is not enough with a minimum of 2
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.8, 1.0, 1, 3, 1.0, List.of()), 0.5, 2))
                .isEqualTo(ImpactScoreMeta.NotRatedReason.FEW_CRITERIA);
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.8, 1.0, 2, 3, 1.0, List.of()), 0.5, 2))
                .isNull();
        // C = 0 stays NO_REAL_CRITERIA, and the count comes before the coverage
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.0, 1.0, 0, 3, 0.0, List.of()), 0.5, 2))
                .isEqualTo(ImpactScoreMeta.NotRatedReason.NO_REAL_CRITERIA);
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.1, 1.0, 1, 3, 1.0, List.of()), 0.5, 2))
                .isEqualTo(ImpactScoreMeta.NotRatedReason.FEW_CRITERIA);
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.3, 1.0, 2, 3, 1.0, List.of()), 0.5, 2))
                .isEqualTo(ImpactScoreMeta.NotRatedReason.LOW_COVERAGE);
        // No minimum: the current rule, one criterion above the threshold is rated
        assertThat(EcoScoreAggregationService.v2NotRatedReason(new Coverage(0.8, 1.0, 1, 3, 1.0, List.of()), 0.5, null))
                .isNull();
    }

    private static void assertRated(Product product, double expected, double coverage, int realCount) {
        Score impactScore = product.ecoscore();
        assertThat(impactScore).as("ImpactScore of %s", product.getId()).isNotNull();
        assertThat(impactScore.getVirtual()).isFalse();
        assertThat(impactScore.getValue()).isCloseTo(expected, within(1e-9));
        assertThat(impactScore.getAbsolute().getValue()).isEqualTo(impactScore.getValue());
        assertThat(impactScore.getRelativ().getValue()).isCloseTo(expected / 4.0, within(1e-9));

        ImpactScoreMeta meta = product.getImpactScoreMeta();
        assertThat(meta.getMethodologyVersion()).isEqualTo(2);
        assertThat(meta.getStatus()).isEqualTo(ImpactScoreMeta.Status.RATED.name());
        assertThat(meta.getNotRatedReason()).isNull();
        assertThat(meta.getRealWeightCoverage()).isCloseTo(coverage, within(1e-9));
        assertThat(meta.getRealCriteriaCount()).isEqualTo(realCount);
        assertThat(meta.getRealCriteria()).hasSize(realCount);
        assertThat(meta.getTotalCriteriaCount()).isEqualTo(3);
    }

    private static void assertRanking(Product product, int ranking, long position, Long better) {
        assertThat(product.ecoscore().getRanking()).as("ranking of %s", product.getId()).isEqualTo(ranking);
        assertThat(product.getRanking().getGlobalPosition()).as("position of %s", product.getId()).isEqualTo(position);
        assertThat(product.getRanking().getGlobalBetter()).as("better than %s", product.getId()).isEqualTo(better);
    }

    private static void score(List<Product> products) {
        score(products, vertical());
    }

    private static void score(List<Product> products, VerticalConfig vertical) {
        EcoScoreAggregationService service = service();
        service.init(products);
        products.forEach(product -> service.onProduct(product, vertical));
        service.done(products, vertical);
    }

    private static EcoScoreAggregationService service() {
        return new EcoScoreAggregationService(LoggerFactory.getLogger(EcoScoreAggregationServiceV2Test.class));
    }

    private static VerticalConfig reserving(int places, double minCoverage) {
        ImpactScoreReservedPlaces reserved = new ImpactScoreReservedPlaces();
        reserved.setPlaces(places);
        reserved.setMinRealWeightCoverage(minCoverage);
        VerticalConfig vertical = vertical();
        vertical.getImpactScoreConfig().getV2().setReservedPlaces(reserved);
        vertical.getImpactScoreConfig().setReservedPlacesEnabled(true);
        return vertical;
    }

    private static VerticalConfig vertical() {
        Map<String, Double> weights = new LinkedHashMap<>();
        weights.put("A", 0.5);
        weights.put("B", 0.3);
        weights.put("C", 0.2);
        weights.put("D", 0.0);
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(weights);
        v2.setMinRealWeightCoverage(THRESHOLD);

        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(Map.of("A", 0.4, "B", 0.4, "C", 0.2));
        impactScoreConfig.setV2(v2);
        impactScoreConfig.setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V2);

        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("v2-test");
        vertical.setImpactScoreConfig(impactScoreConfig);
        return vertical;
    }

    private static Product product(long id, Map<String, Double> relativeValues) {
        Product product = new Product(id);
        relativeValues.forEach((name, value) -> product.getScores().put(name, score(name, value)));
        return product;
    }

    private static Score score(String name, double relativeValue) {
        Score score = new Score(name, relativeValue);
        Cardinality relativ = new Cardinality();
        relativ.setValue(relativeValue);
        score.setRelativ(relativ);
        return score;
    }
}
