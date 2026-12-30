package org.open4goods.model.vertical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.Product;
import org.open4goods.model.price.MarketPrices;
import org.open4goods.model.localization.Market;
import java.util.Set;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;

/**
 * GOU-1882: accessors of the active ImpactScore methodology (design {@code docs/impactscore/v2-design.md}, 1.2).
 */
class ImpactScoreConfigTest {

    private static ImpactScoreConfig config() {
        ImpactScoreConfig config = new ImpactScoreConfig();
        config.setCriteriasPonderation(new HashMap<>(Map.of("A", 0.5, "B", 0.3, "DATA_QUALITY", 0.2)));
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(new HashMap<>(Map.of("A", 0.6, "B", 0.4)));
        v2.setMinRealWeightCoverage(0.6);
        v2.setEprelRequired(false);
        v2.setPositionLabels(List.of(new ImpactScorePositionLabel("excellent", 0.9),
                new ImpactScorePositionLabel("poor", 0.0)));
        v2.setCriteriaScoring(Map.of("A", new ScoreScoringConfig()));
        config.setV2(v2);
        return config;
    }

    @Test
    void versionOneIsTheDefaultAndExposesTheV1Methodology() {
        ImpactScoreConfig config = config();
        config.setMethodologyVersion(null);

        assertThat(new ImpactScoreConfig().effectiveMethodologyVersion()).isEqualTo(1);
        assertThat(config.effectiveMethodologyVersion()).isEqualTo(1);
        assertThat(config.isV2Active()).isFalse();
        assertThat(config.activeCriteriasPonderation()).containsOnlyKeys("A", "B", "DATA_QUALITY");
        assertThat(config.isEprelRequired()).as("always true in V1").isTrue();
        assertThat(config.minRealWeightCoverage()).isNull();
        assertThat(config.positionLabels()).isEmpty();
        assertThat(config.criteriaScoring("A")).isNull();
    }

    @Test
    void versionTwoExposesTheV2Block() {
        ImpactScoreConfig config = config();
        config.setMethodologyVersion(2);

        assertThat(config.effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(config.activeCriteriasPonderation()).containsOnlyKeys("A", "B");
        assertThat(config.isEprelRequired()).isFalse();
        assertThat(config.minRealWeightCoverage()).isEqualTo(0.6);
        assertThat(config.positionLabels()).extracting(ImpactScorePositionLabel::getLevel)
                .containsExactly("excellent", "poor");
        assertThat(config.criteriaScoring("A")).isNotNull();
        assertThat(config.criteriaScoring("B")).isNull();
    }

    @Test
    void eprelIsRequiredByDefaultInV2() {
        ImpactScoreConfig config = config();
        config.getV2().setEprelRequired(null);
        config.setMethodologyVersion(2);
        assertThat(config.isEprelRequired()).isTrue();
        assertThat(new ImpactScoreV2Config().getEprelRequired()).isTrue();
    }

    @Test
    void excludedEprelCategoriesApplyInV1AndV2() {
        ImpactScoreConfig config = config();
        config.getV2().setExcludedEprelCategories(List.of("MONITOR"));
        assertThat(config.excludedEprelCategories()).as("scope rule, also in V1 (GOU-3490)").containsExactly("MONITOR");
        config.setMethodologyVersion(2);
        assertThat(config.excludedEprelCategories()).containsExactly("MONITOR");
        config.getV2().setExcludedEprelCategories(null);
        assertThat(config.excludedEprelCategories()).isEmpty();
        assertThat(new ImpactScoreV2Config().getExcludedEprelCategories()).isEmpty();
    }

    @Test
    void excludedModelsApplyInV1AndV2() {
        ImpactScoreConfig config = config();
        config.getV2().setExcludedModels(Map.of("LG", List.of("55AM960H0LD")));
        assertThat(config.excludedModels()).as("scope rule, also in V1 (GOU-5744)").containsOnlyKeys("LG");
        config.setMethodologyVersion(2);
        assertThat(config.excludedModels()).containsOnlyKeys("LG");
        config.getV2().setExcludedModels(null);
        assertThat(config.excludedModels()).isEmpty();
        assertThat(new ImpactScoreV2Config().getExcludedModels()).isEmpty();
    }

    @Test
    void environmentOverrideWinsOverTheFile() {
        ImpactScoreConfig config = config();
        config.setMethodologyVersion(2);
        config.setMethodologyVersionOverride(1);
        assertThat(config.effectiveMethodologyVersion()).isEqualTo(1);
        assertThat(config.activeCriteriasPonderation()).containsKey("DATA_QUALITY");

        config.setMethodologyVersion(1);
        config.setMethodologyVersionOverride(2);
        assertThat(config.effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(config.activeCriteriasPonderation()).containsOnlyKeys("A", "B");
    }

    @Test
    void versionTwoWithoutV2BlockHasNoMatrix() {
        ImpactScoreConfig config = config();
        config.setV2(null);
        config.setMethodologyVersion(2);
        assertThat(config.activeCriteriasPonderation()).isEmpty();
        assertThat(config.isEprelRequired()).isTrue();
    }

    /** GOU-4773: the post-batch checks feed the guard only, the revision of the scores does not move with them. */
    @Test
    void criteriaChecksLeaveTheRevisionUnchanged() {
        ImpactScoreConfig config = config();
        config.setMethodologyVersion(2);
        String before = config.getMethodologyRevision();
        ImpactScoreCriterionCheck check = new ImpactScoreCriterionCheck();
        check.setMin(0.2);
        check.setMax(3.0);
        check.setOfficialSource(true);
        config.getV2().getCriteriaChecks().put("A", check);
        config.refreshMethodologyRevision();
        assertThat(config.getMethodologyRevision()).isEqualTo(before);
        assertThat(config.criteriaChecks()).containsEntry("A", check);
        assertThat(check.isOutOfRange(0.01)).isTrue();
        assertThat(check.isOutOfRange(0.2)).isFalse();
        assertThat(check.isOutOfRange(3.1)).isTrue();
    }

    @Test
    void revisionIsStableAndFollowsTheActiveMatrix() {
        ImpactScoreConfig config = config();
        String v1 = config.getMethodologyRevision();
        assertThat(v1).matches("[0-9a-f]{8}");

        // Same matrix, other insertion order and number notation: same revision
        ImpactScoreConfig same = config();
        Map<String, Double> reordered = new java.util.LinkedHashMap<>();
        reordered.put("DATA_QUALITY", 0.20);
        reordered.put("B", 0.3);
        reordered.put("A", 0.5);
        same.setCriteriasPonderation(reordered);
        assertThat(same.getMethodologyRevision()).isEqualTo(v1);

        // The v2 block does not change the revision while V1 is active
        config.getV2().getCriteriasPonderation().put("A", 0.7);
        config.refreshMethodologyRevision();
        assertThat(config.getMethodologyRevision()).isEqualTo(v1);

        // A weight change or the switch to V2 does
        same.getCriteriasPonderation().put("A", 0.4);
        same.refreshMethodologyRevision();
        assertThat(same.getMethodologyRevision()).isNotEqualTo(v1);
        config.setMethodologyVersionOverride(2);
        assertThat(config.getMethodologyRevision()).isNotEqualTo(v1);
    }

    /** Gate 2 (GOU-1877) position labels: 0.90 / 0.50 / 0.10 / 0, no label below 100 rated products. */
    private static ImpactScoreConfig gateTwoLabels() {
        ImpactScoreConfig config = config();
        config.getV2().setPositionLabels(List.of(new ImpactScorePositionLabel("excellent", 0.90),
                new ImpactScorePositionLabel("good", 0.50), new ImpactScorePositionLabel("fair", 0.10),
                new ImpactScorePositionLabel("poor", 0.0)));
        config.setMethodologyVersion(2);
        return config;
    }

    @Test
    void positionLevelFollowsTheGateTwoThresholds() {
        ImpactScoreConfig config = gateTwoLabels();

        assertThat(config.minRatedForPositionLabel()).isEqualTo(100);
        assertThat(config.positionLevel(0.60, 100)).as("better than 60 percent: above the median").isEqualTo("good");
        assertThat(config.positionLevel(0.50, 100)).as("threshold inclusive").isEqualTo("good");
        assertThat(config.positionLevel(0.95, 2_151)).isEqualTo("excellent");
        assertThat(config.positionLevel(0.30, 2_151)).isEqualTo("fair");
        assertThat(config.positionLevel(0.05, 2_151)).isEqualTo("poor");
    }

    @Test
    void noPositionLevelBelowTheMinimumRatedCohort() {
        ImpactScoreConfig config = gateTwoLabels();

        assertThat(config.positionLevel(0.60, 99)).as("99 rated products").isNull();
        assertThat(config.positionLevel(0.95, 81)).as("air conditioners, 81 rated products").isNull();

        config.getV2().setMinRatedForPositionLabel(null);
        assertThat(config.positionLevel(0.60, 99)).as("default threshold").isNull();
        assertThat(config.positionLevel(0.60, 100)).isEqualTo("good");

        config.getV2().setMinRatedForPositionLabel(50);
        assertThat(config.positionLevel(0.95, 81)).isEqualTo("excellent");
    }

    @Test
    void positionLevelInV1UsesTheThresholdsOfTheV2Block() {
        // GOU-3883: the level reads the rank only, so V1 verticals (TVs) get it too
        ImpactScoreConfig config = gateTwoLabels();
        config.setMethodologyVersion(1);

        assertThat(config.minRatedForPositionLabel()).as("the V1 methodology itself is unchanged").isNull();
        assertThat(config.positionLabels()).isEmpty();
        assertThat(config.positionLevel(0.95, 2_151)).isEqualTo("excellent");
        assertThat(config.positionLevel(0.30, 2_151)).isEqualTo("fair");
        assertThat(config.positionLevel(0.95, 99)).as("same minimum cohort as V2").isNull();
    }

    @Test
    void brandCriteriaEnterTheV2MatrixOnlyWhenEnabled() {
        // GOU-4406: BRAND_RELIABILITY at 0.05, the matrix taken pro rata (x 0.95), a weight of 0 never enters
        ImpactScoreConfig config = config();
        config.setMethodologyVersion(2);
        config.getV2().setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.05, "BRAND_OTHER", 0.0)));
        String fileRevision = config.getMethodologyRevision();
        assertThat(config.activeCriteriasPonderation()).as("disabled: the file's matrix")
                .isSameAs(config.getV2().getCriteriasPonderation());
        assertThat(config.activeBrandCriteriasPonderation()).as("disabled: no active brand criterion").isEmpty();

        config.setBrandCriteriaEnabled(true);
        assertThat(config.activeCriteriasPonderation()).containsOnlyKeys("A", "B", "BRAND_RELIABILITY")
                .containsEntry("BRAND_RELIABILITY", 0.05);
        assertThat(config.activeCriteriasPonderation().get("A")).isCloseTo(0.57, within(1e-12));
        assertThat(config.activeCriteriasPonderation().get("B")).isCloseTo(0.38, within(1e-12));
        assertThat(config.getMethodologyRevision()).isNotEqualTo(fileRevision);
        assertThat(config.isOutOfCoverage("BRAND_RELIABILITY")).isTrue();
        assertThat(config.isOutOfCoverage("A")).isFalse();
        assertThat(config.activeBrandCriteriasPonderation()).as("GOU-4437: weighted above 0 only")
                .containsExactly(Map.entry("BRAND_RELIABILITY", 0.05));

        config.setMethodologyVersion(1);
        assertThat(config.activeCriteriasPonderation()).as("V1 never takes them").containsOnlyKeys("A", "B", "DATA_QUALITY");
        assertThat(config.isOutOfCoverage("BRAND_RELIABILITY")).isFalse();
        assertThat(config.activeBrandCriteriasPonderation()).isEmpty();

        config.setMethodologyVersion(2);
        config.setBrandCriteriaEnabled(false);
        assertThat(config.getMethodologyRevision()).isEqualTo(fileRevision);
    }

    @Test
    void noPositionLevelWithoutV2Block() {
        ImpactScoreConfig config = new ImpactScoreConfig();

        assertThat(config.positionLevel(0.95, 2_151)).isNull();
    }

    @Test
    void onlyTheOffersOfAMarketOfTheCohortKeepAScoreOfAnOlderRevision() {
        ImpactScoreConfig config = new ImpactScoreConfig();
        String revision = config.getMethodologyRevision();
        Product austrian = new Product(1L);
        ((MarketPrices) austrian.getPrice().forMarketToUpdate(Market.AT)).setOffersCount(2);
        austrian.setOffersCount(0);

        assertThat(config.getCohortMarkets()).containsExactly(Market.FR);
        assertThat(config.isInCohort(austrian)).isFalse();
        assertThat(ImpactScoreConfig.isCurrentMethodology(config, austrian)).isFalse();

        config.setCohortMarkets(Set.of(Market.FR, Market.AT));
        assertThat(config.isInCohort(austrian)).isTrue();
        assertThat(ImpactScoreConfig.isCurrentMethodology(config, austrian)).isTrue();
        assertThat(config.getMethodologyRevision()).as("the cohort is not part of the matrix").isEqualTo(revision);
    }
}
