package org.open4goods.model.vertical;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.price.MarketPrices;
import org.open4goods.model.localization.Market;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.scoring.ScoreDerivationConfig;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;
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
        assertThat(config.isAtLeastV2()).isFalse();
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

    /**
     * GOU-5820 and GOU-5967: between the deployment of version 3 and its batch, a score of version 2 stays current, with
     * offers or not, whether or not the batch also scores the products without offers that hold none. No other pair of
     * versions. In version 3 no revision is asked for, in versions 1 and 2 the current one is without offers.
     */
    @Test
    void versionThreeKeepsAScoreOfVersionTwoUntilTheBatch() {
        Map<Integer, List<Integer>> accepted = Map.of(1, List.of(1), 2, List.of(2), 3, List.of(2, 3));
        for (int configured : List.of(1, 2, 3)) {
            ImpactScoreConfig config = configWithV3();
            config.setMethodologyVersion(configured);
            for (int stored : List.of(1, 2, 3)) {
                ImpactScoreConfig former = configWithV3();
                former.setMethodologyVersion(stored);
                Product product = new Product(1L);
                ImpactScoreMeta meta = new ImpactScoreMeta();
                meta.setMethodologyVersion(stored);
                meta.setMethodologyRevision(former.getMethodologyRevision());
                product.setImpactScoreMeta(meta);

                product.setOffersCount(2);
                assertThat(ImpactScoreConfig.isCurrentMethodology(config, product))
                        .as("version %s, score of version %s", configured, stored)
                        .isEqualTo(accepted.get(configured).contains(stored));
                product.setOffersCount(0);
                assertThat(ImpactScoreConfig.isCurrentMethodology(config, product))
                        .as("version %s, score of version %s, without offers", configured, stored)
                        .isEqualTo(accepted.get(configured).contains(stored));
                meta.setMethodologyRevision("0123abcd");
                assertThat(ImpactScoreConfig.isCurrentMethodology(config, product))
                        .as("version %s, score of version %s of an older matrix, without offers", configured, stored)
                        .isEqualTo(configured == 3 && stored >= 2);
                meta.setMethodologyRevision(former.getMethodologyRevision());

                config.setScoredWithoutOffers(true);
                assertThat(config.isScoredWithoutOffers()).isEqualTo(configured == 3);
                assertThat(ImpactScoreConfig.isCurrentMethodology(config, product))
                        .as("version %s, score of version %s, without offers but scored", configured, stored)
                        .isEqualTo(accepted.get(configured).contains(stored));
                config.setScoredWithoutOffers(false);
            }
        }
    }

    /** V3 block next to {@link #config()}: criterion B replaced by C, a table of its own on A, one kept from v2 on C. */
    private static ImpactScoreConfig configWithV3() {
        ImpactScoreConfig config = config();
        config.getV2().setMinRealCriteriaCount(2);
        config.getV2().setReservedPlaces(new ImpactScoreReservedPlaces());
        config.getV2().setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_OLD", 0.05)));
        config.getV2().setCriteriaValueTables(new HashMap<>(Map.of("A", table("S", 1.0), "B", table("S", 2.0),
                "C", table("S", 3.0))));
        config.getV2().setCriteriaChecks(new HashMap<>(Map.of("A", new ImpactScoreCriterionCheck(),
                "B", new ImpactScoreCriterionCheck())));
        config.setReservedPlacesEnabled(true);
        ImpactScoreV3Config v3 = new ImpactScoreV3Config();
        v3.setCriteriasPonderation(new HashMap<>(Map.of("A", 0.7, "C", 0.3)));
        v3.setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.1)));
        v3.setCriteriaValueTables(new HashMap<>(Map.of("A", table("S", 10.0))));
        v3.setNotApplicable(List.of(notApplicable("C", "TYPE", "OTHER")));
        config.setV3(v3);
        return config;
    }

    private static ImpactScoreCriterionValueTable table(String source, double value) {
        ImpactScoreCriterionValueTable table = new ImpactScoreCriterionValueTable();
        table.setSource(source);
        table.setValues(new HashMap<>(Map.of("X", value)));
        return table;
    }

    private static ImpactScoreNotApplicableRule notApplicable(String criterion, String attribute, String value) {
        ImpactScoreNotApplicableRule rule = new ImpactScoreNotApplicableRule();
        rule.setCriterion(criterion);
        rule.setAttribute(attribute);
        rule.setValues(List.of(value));
        return rule;
    }

    @Test
    void versionThreeReadsItsBlockAndKeepsTheThresholdsOfV2() {
        ImpactScoreConfig config = configWithV3();
        config.setBrandCriteriaEnabled(true);
        config.setMethodologyVersion(3);

        assertThat(config.isAtLeastV2()).as("a rule kept from V2 applies").isTrue();
        assertThat(config.isV3Active()).isTrue();
        assertThat(config.activeCriteriasPonderation()).containsOnlyKeys("A", "C", "BRAND_RELIABILITY");
        assertThat(config.activeCriteriasPonderation().get("A")).isCloseTo(0.63, within(1e-12));
        assertThat(config.isOutOfCoverage("BRAND_RELIABILITY")).isTrue();
        assertThat(config.isOutOfCoverage("BRAND_OLD")).as("brand criterion of the v2 block only").isFalse();
        assertThat(config.minRealWeightCoverage()).isEqualTo(0.6);
        assertThat(config.minRealCriteriaCount()).isEqualTo(2);
        assertThat(config.isEprelRequired()).isFalse();
        assertThat(config.positionLabels()).hasSize(2);
        assertThat(config.minRatedForPositionLabel()).isEqualTo(100);
        assertThat(config.criteriaChecks()).as("the checks of its own criteria").containsOnlyKeys("A");
        assertThat(config.criteriaScoring("A")).as("the bounds come from the frozen scale").isNull();
        assertThat(config.reservedPlaces()).as("no reserved place").isNull();

        config.setV3(null);
        assertThat(config.activeCriteriasPonderation()).as("no fallback to the v2 matrix").isEmpty();
    }

    @Test
    void versionThreeTakesItsOwnValueTableElseTheOneOfV2() {
        ImpactScoreConfig config = configWithV3();
        config.setMethodologyVersion(3);

        assertThat(config.criterionValueTable("A").getValues()).as("own table").containsEntry("X", 10.0);
        assertThat(config.criterionValueTable("C").getValues()).as("table of the v2 block").containsEntry("X", 3.0);
        assertThat(config.criterionValueTable("B")).as("not in the V3 matrix").isNull();
    }

    @Test
    void revisionOfVersionThreeFollowsTheTablesItApplies() {
        ImpactScoreConfig config = configWithV3();
        config.setMethodologyVersion(3);
        String revision = config.getMethodologyRevision();

        config.getV2().getCriteriaValueTables().put("A", table("S", 1.5));
        config.getV2().getCriteriaValueTables().put("B", table("S", 2.5));
        config.refreshMethodologyRevision();
        assertThat(config.getMethodologyRevision()).as("a replaced table and one of a dropped criterion").isEqualTo(revision);

        config.getV2().getCriteriaValueTables().put("C", table("S", 3.5));
        config.refreshMethodologyRevision();
        String inherited = config.getMethodologyRevision();
        assertThat(inherited).as("a table V3 keeps from v2").isNotEqualTo(revision);

        config.getV3().getCriteriaValueTables().put("A", table("S", 11.0));
        config.refreshMethodologyRevision();
        assertThat(config.getMethodologyRevision()).as("its own table").isNotEqualTo(inherited);
    }

    /** GOU-5820: A is known at 4, then C, the brand and the version change. */
    @Test
    void theBreakdownTellsWhatEachCriterionGives() {
        ImpactScoreConfig config = configWithV3();
        config.setBrandCriteriaEnabled(true);
        config.setMethodologyVersion(3);
        config.setScale(scale());
        Product product = new Product(1L);
        product.getScores().put("A", score("A", 4.0));
        product.getScores().put("C", score("C", 3.0));
        product.getScores().get("C").setVirtual(true);

        ImpactScoreBreakdown breakdown = ImpactScoreBreakdown.of(product, config);
        assertCriterion(breakdown, "A", ImpactScoreBreakdown.Status.KNOWN, 4.0);
        assertCriterion(breakdown, "C", ImpactScoreBreakdown.Status.UNKNOWN, 2.0);
        assertCriterion(breakdown, "BRAND_RELIABILITY", ImpactScoreBreakdown.Status.BRAND_UNKNOWN, null);
        assertThat(breakdown.realCriteria()).containsExactly("A");
        assertThat(breakdown.realCount()).isEqualTo(1);
        assertThat(breakdown.totalCount()).isEqualTo(2);
        assertThat(breakdown.realWeight()).isCloseTo(0.63, within(1e-9));
        assertThat(breakdown.totalWeight()).isCloseTo(0.9, within(1e-9));
        assertThat(breakdown.countedWeight()).isCloseTo(0.9, within(1e-9));
        assertThat(breakdown.coverage()).isCloseTo(0.7, within(1e-9));
        assertThat(breakdown.score()).isCloseTo(4 * (0.7 * 4 + 0.3 * 2), within(1e-9));

        ProductAttribute type = new ProductAttribute();
        type.setValue("OTHER");
        product.getAttributes().getAll().put("TYPE", type);
        product.getScores().put("C", score("C", 3.0));
        product.getScores().put("BRAND_RELIABILITY", score("BRAND_RELIABILITY", 5.0));
        breakdown = ImpactScoreBreakdown.of(product, config);
        assertCriterion(breakdown, "C", ImpactScoreBreakdown.Status.NOT_APPLICABLE, null);
        assertCriterion(breakdown, "BRAND_RELIABILITY", ImpactScoreBreakdown.Status.BRAND_KNOWN, 5.0);
        assertThat(breakdown.coverage()).as("neither the brand nor C is in it").isEqualTo(1.0);
        assertThat(breakdown.score()).isCloseTo(4 * (0.63 * 4 + 0.1 * 5) / 0.73, within(1e-9));

        config.setMethodologyVersion(2);
        breakdown = ImpactScoreBreakdown.of(product, config);
        assertCriterion(breakdown, "B", ImpactScoreBreakdown.Status.UNKNOWN, null);
        assertThat(breakdown.score()).as("no low value before V3").isCloseTo(16.0, within(1e-9));
        assertThat(ImpactScoreBreakdown.of(new Product(2L), config).score()).as("nothing counts").isNull();
        config.setMethodologyVersion(1);
        assertThat(ImpactScoreBreakdown.of(product, config).score()).as("V1 imputes").isNull();
    }

    /**
     * GOU-5820: a reader gets the breakdown of the stored score, or nothing. The stored product has a criterion that
     * does not apply (C, from TYPE), so that its attributes count.
     */
    @Test
    void aReaderGetsTheBreakdownOfTheStoredScoreOnly() {
        assertThat(ImpactScoreBreakdown.ofStored(storedProduct(), storedConfig())).hasValueSatisfying(breakdown -> {
            assertThat(breakdown.score()).isCloseTo(16.0, within(1e-9));
            assertCriterion(breakdown, "C", ImpactScoreBreakdown.Status.NOT_APPLICABLE, null);
        });

        Map<String, Consumer<Product>> stale = new java.util.LinkedHashMap<>();
        stale.put("not rated", p -> p.getImpactScoreMeta().setStatus(ImpactScoreMeta.Status.NOT_RATED.name()));
        stale.put("no status", p -> p.getImpactScoreMeta().setStatus(null));
        stale.put("never assessed", p -> p.setImpactScoreMeta(null));
        stale.put("other matrix", p -> p.getImpactScoreMeta().setMethodologyRevision("0123abcd"));
        stale.put("no matrix", p -> p.getImpactScoreMeta().setMethodologyRevision(null));
        stale.put("other scale", p -> p.ecoscore().getMetadatas().put("scaleRevision", "0123abcd"));
        stale.put("no scale", p -> p.ecoscore().getMetadatas().clear());
        stale.put("no list of known criteria", p -> p.getImpactScoreMeta().setRealCriteria(null));
        stale.put("other known criteria", p -> p.getImpactScoreMeta().setRealCriteria(List.of("A", "C")));
        stale.put("no metadata", p -> p.ecoscore().setMetadatas(null));
        stale.put("attribute changed after the batch", p -> rawAttribute(p, "TYPE", "SINGLE_DUCT"));
        stale.put("attribute not loaded", p -> p.getAttributes().getAll().clear());
        stale.put("attributes not loaded", p -> p.setAttributes(null));
        stale.put("criterion not loaded", p -> p.getScores().remove("A"));
        stale.put("other score", p -> p.ecoscore().setValue(16.0 + 1e-6));
        stale.put("score without value", p -> p.ecoscore().setValue(null));
        stale.put("no score", p -> p.getScores().remove("ECOSCORE"));
        stale.put("scores not loaded", p -> p.setScores(null));
        stale.forEach((reason, change) -> {
            Product product = storedProduct();
            change.accept(product);
            assertThat(ImpactScoreBreakdown.ofStored(product, storedConfig())).as(reason).isEmpty();
        });

        // C applies and is known at 2, its low value: without its score, the sum stays the same
        Product atLowValue = storedProduct();
        rawAttribute(atLowValue, "TYPE", "SINGLE_DUCT");
        atLowValue.getScores().put("C", score("C", 2.0));
        atLowValue.ecoscore().setValue(4 * (0.7 * 4 + 0.3 * 2));
        atLowValue.getImpactScoreMeta().setRealCriteria(List.of("C", "A"));
        assertThat(ImpactScoreBreakdown.ofStored(atLowValue, storedConfig())).as("known criteria in another order")
                .hasValueSatisfying(breakdown -> assertCriterion(breakdown, "C", ImpactScoreBreakdown.Status.KNOWN, 2.0));
        atLowValue.getScores().remove("C");
        assertThat(ImpactScoreBreakdown.of(atLowValue, storedConfig()).score())
                .isCloseTo(atLowValue.ecoscore().getValue(), within(1e-9));
        assertThat(ImpactScoreBreakdown.ofStored(atLowValue, storedConfig())).as("criterion at its low value not loaded")
                .isEmpty();

        assertThat(ImpactScoreBreakdown.ofStored(null, storedConfig())).isEmpty();
        assertThat(ImpactScoreBreakdown.ofStored(storedProduct(), null)).as("vertical without ImpactScore").isEmpty();
        for (int version : List.of(1, 2)) {
            ImpactScoreConfig config = storedConfig();
            config.setMethodologyVersion(version);
            config.refreshMethodologyRevision();
            Product product = storedProduct();
            product.getImpactScoreMeta().setMethodologyRevision(config.getMethodologyRevision());
            assertThat(ImpactScoreBreakdown.ofStored(product, config)).as("version %s", version).isEmpty();
        }
        ImpactScoreConfig withoutScale = storedConfig();
        withoutScale.setScale(null);
        withoutScale.refreshScaleRevision(null);
        Product product = storedProduct();
        product.ecoscore().getMetadatas().put("scaleRevision", null);
        assertThat(ImpactScoreBreakdown.ofStored(product, withoutScale)).as("two missing revisions are not equal").isEmpty();
    }

    /** {@link #configWithV3()} in version 3, with its scale, as loaded. */
    private static ImpactScoreConfig storedConfig() {
        ImpactScoreConfig config = configWithV3();
        config.setMethodologyVersion(3);
        config.setScale(scale());
        config.refreshScaleRevision(null);
        return config;
    }

    /** A product as the batch stores it with {@link #storedConfig()}: A at 4, C not applicable, so 16 out of 20. */
    private static Product storedProduct() {
        ImpactScoreConfig config = storedConfig();
        Product product = new Product(1L);
        rawAttribute(product, "TYPE", "OTHER");
        product.getScores().put("A", score("A", 4.0));
        Score impactScore = new Score("ECOSCORE", 16.0);
        impactScore.getMetadatas().put("scaleRevision", config.getScaleRevision());
        product.getScores().put("ECOSCORE", impactScore);
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setStatus(ImpactScoreMeta.Status.RATED.name());
        meta.setMethodologyRevision(config.getMethodologyRevision());
        meta.setRealCriteria(List.of("A"));
        product.setImpactScoreMeta(meta);
        return product;
    }

    @Test
    void aValueIsPlacedBetweenTheFrozenBoundsInTheDirectionOfTheCriterion() {
        ImpactScoreConfig config = configWithV3();
        config.setMethodologyVersion(3);
        config.setScale(scale());
        AttributeConfig criterion = new AttributeConfig();
        criterion.setKey("A");
        criterion.setImpactBetterIs(AttributeComparisonRule.GREATER);
        assertThat(config.relative(criterion, 2.0)).isEqualTo(1.0);
        assertThat(config.relative(criterion, -3.0)).as("below the bounds").isEqualTo(0.0);
        assertThat(config.relative(criterion, 25.0)).as("above the bounds").isEqualTo(5.0);
        criterion.setImpactBetterIs(AttributeComparisonRule.LOWER);
        assertThat(config.relative(criterion, 2.0)).isEqualTo(4.0);
        assertThat(config.relative(criterion, 25.0)).isEqualTo(0.0);

        criterion.setKey("B");
        assertThatThrownBy(() -> config.relative(criterion, 2.0)).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no frozen scale for B");
    }

    private static void assertCriterion(ImpactScoreBreakdown breakdown, String key, ImpactScoreBreakdown.Status status,
            Double value) {
        ImpactScoreBreakdown.Criterion criterion = breakdown.criteria().stream().filter(c -> c.key().equals(key))
                .findFirst().orElseThrow();
        assertThat(criterion.status()).as(key).isEqualTo(status);
        assertThat(criterion.value()).as(key).isEqualTo(value);
    }

    private static Score score(String key, double relative) {
        Score score = new Score(key, relative);
        score.setRelativ(new Cardinality());
        score.getRelativ().setValue(relative);
        return score;
    }

    @Test
    void dormantV3BlockChangesNothingInV1AndV2() {
        Product other = new Product(1L);
        rawAttribute(other, "TYPE", "OTHER");
        for (int version : List.of(1, 2)) {
            ImpactScoreConfig with = configWithV3();
            with.setMethodologyVersion(version);
            with.setScale(scale());
            with.refreshScaleRevision(null);
            ImpactScoreConfig without = configWithV3();
            without.setMethodologyVersion(version);
            without.setV3(null);

            assertThat(with.getMethodologyRevision()).as("version %s", version).isEqualTo(without.getMethodologyRevision());
            assertThat(with.activeCriteriasPonderation()).isEqualTo(without.activeCriteriasPonderation());
            assertThat(with.criterionValueTable("A")).usingRecursiveComparison().isEqualTo(without.criterionValueTable("A"));
            assertThat(with.criteriaChecks().keySet()).isEqualTo(without.criteriaChecks().keySet());
            assertThat(with.isNotApplicable("C", other)).as("counts as unknown before V3").isFalse();
            assertThat(with.getScaleRevision()).isNull();
        }
    }

    @Test
    void criterionIsNotApplicableOnlyWhenTheProductSaysSo() {
        ImpactScoreConfig config = configWithV3();
        config.setMethodologyVersion(3);
        Product product = new Product(1L);
        assertThat(config.isNotApplicable("C", product)).as("attribute missing: unknown").isFalse();

        rawAttribute(product, "TYPE", "SINGLE_DUCT");
        assertThat(config.isNotApplicable("C", product)).isFalse();
        rawAttribute(product, "TYPE", " other ");
        assertThat(config.isNotApplicable("C", product)).isTrue();
        assertThat(config.isNotApplicable("A", product)).as("no rule for this criterion").isFalse();
    }

    private static void rawAttribute(Product product, String name, String value) {
        ProductAttribute attribute = new ProductAttribute();
        attribute.setName(name);
        attribute.setValue(value);
        product.getAttributes().getAll().put(name, attribute);
    }

    private static ImpactScoreScale scale() {
        ImpactScoreScale scale = new ImpactScoreScale();
        scale.setExportDate("2026-12-27");
        scale.setLowValueRule(ImpactScoreLowValueRule.P25);
        scale.setRatedCount(10);
        scale.getCriteria().put("A", bounds(0.0, 10.0, 1.0));
        scale.getCriteria().put("C", bounds(5.0, 50.0, 2.0));
        scale.getCriteria().put("BRAND_RELIABILITY", bounds(0.0, 200.0, 2.0));
        return scale;
    }

    private static ImpactScoreScale.Criterion bounds(double min, double max, double lowValue) {
        ImpactScoreScale.Criterion bounds = new ImpactScoreScale.Criterion();
        bounds.setMin(min);
        bounds.setMax(max);
        bounds.setLowValue(lowValue);
        return bounds;
    }

    /**
     * Scale revision of {@link #configWithV3()}, changed: A is read from its own value, C from its table on S, B is not in
     * the matrix.
     */
    private static String scaleRevision(Consumer<ImpactScoreConfig> config, Consumer<ImpactScoreScale> scale,
            Consumer<Map<String, AttributeConfig>> attributes) {
        ImpactScoreConfig changed = configWithV3();
        changed.getV2().getCriteriaValueTables().remove("A");
        changed.getV3().getCriteriaValueTables().remove("A");
        changed.setBrandCriteriaEnabled(true);
        changed.setMethodologyVersion(3);
        config.accept(changed);
        ImpactScoreScale changedScale = scale();
        scale.accept(changedScale);
        Map<String, AttributeConfig> byKey = new HashMap<>();
        for (String key : List.of("A", "B", "C", "S", "T")) {
            AttributeConfig attribute = new AttributeConfig();
            attribute.setKey(key);
            attribute.setNumericMapping(new HashMap<>(Map.of("G", 0.0)));
            byKey.put(key, attribute);
        }
        attributes.accept(byKey);
        changed.setScale(changedScale);
        changed.refreshScaleRevision(new AttributesConfig(List.copyOf(byKey.values())));
        return changed.getScaleRevision();
    }

    private static String scaleRevisionOf(Consumer<Map<String, AttributeConfig>> attributes) {
        return scaleRevision(config -> { }, scale -> { }, attributes);
    }

    private static void screenDensity(AttributeConfig attribute, double width, double height) {
        ScoreDerivationConfig derivation = new ScoreDerivationConfig();
        derivation.setMethod(ScoreDerivationMethod.SCREEN_AREA_DENSITY);
        derivation.setAspectRatioWidth(width);
        derivation.setAspectRatioHeight(height);
        attribute.setScoreSources(List.of("S", "T"));
        attribute.setScoreDerivation(derivation);
    }

    @Test
    void scaleRevisionFollowsWhatChangesANoteAndNothingElse() {
        String reference = scaleRevisionOf(attributes -> { });
        assertThat(reference).matches("[0-9a-f]{8}");

        assertThat(List.of(
                scaleRevision(config -> { }, scale -> scale.getCriteria().get("A").setMin(0.5), attributes -> { }),
                scaleRevision(config -> { }, scale -> scale.getCriteria().get("C").setMax(51.0), attributes -> { }),
                scaleRevision(config -> { }, scale -> scale.getCriteria().get("A").setLowValue(1.1), attributes -> { }),
                scaleRevision(config -> config.getV2().setMinRealWeightCoverage(0.5), scale -> { }, attributes -> { }),
                scaleRevision(config -> config.getV2().setMinRealCriteriaCount(1), scale -> { }, attributes -> { }),
                scaleRevision(config -> config.getV3().setNotApplicable(List.of()), scale -> { }, attributes -> { }),
                scaleRevisionOf(attributes -> attributes.get("A").getNumericMapping().put("F", 1.0)),
                scaleRevisionOf(attributes -> attributes.get("A").setFilteringType(AttributeType.NUMERIC)),
                scaleRevisionOf(attributes -> attributes.get("A").setImpactBetterIs(AttributeComparisonRule.LOWER)),
                // Derived: the sources, their order, how each is read, the method and the format of the screen
                scaleRevisionOf(attributes -> attributes.get("A").setScoreSources(List.of("S"))),
                scaleRevisionOf(attributes -> attributes.get("A").setScoreSources(List.of("S", "T"))),
                scaleRevisionOf(attributes -> attributes.get("A").setScoreSources(List.of("T", "S"))),
                scaleRevisionOf(attributes -> {
                    attributes.get("A").setScoreSources(List.of("S"));
                    attributes.get("S").getNumericMapping().put("F", 1.0);
                }),
                scaleRevisionOf(attributes -> screenDensity(attributes.get("A"), 16, 9)),
                scaleRevisionOf(attributes -> screenDensity(attributes.get("A"), 21, 9)),
                // The table of C reads S after its mappings
                scaleRevisionOf(attributes -> attributes.get("S").setMappings(Map.of("R-32", "R32")))))
                .doesNotContain(reference).doesNotHaveDuplicates();

        assertThat(scaleRevision(config -> { }, scale -> {
            scale.setExportDate("2027-01-01");
            scale.setRatedCount(20);
            scale.setLowValueRule(ImpactScoreLowValueRule.P25_ELSE_MEAN);
            scale.getCriteria().put("BRAND_RELIABILITY", bounds(0.0, 100.0, 1.0));
        }, attributes -> {
            attributes.get("A").setFaIcon("fa-leaf");
            attributes.get("A").setMappings(Map.of("g", "G"));
            attributes.get("B").getNumericMapping().put("F", 1.0);
            attributes.get("C").getNumericMapping().put("F", 1.0);
        })).as("date, counts, rule name, brand criterion, and settings no note reads").isEqualTo(reference);
    }

    @Test
    void scaleRevisionTellsAListFromOneTextWithCommas() {
        List<String> revisions = new ArrayList<>();
        for (List<String> values : List.of(List.of("a", "b"), List.of("a,b"), List.of("b", "a"))) {
            revisions.add(scaleRevision(config -> config.getV3().getNotApplicable().getFirst().setValues(values),
                    scale -> { }, attributes -> { }));
        }
        assertThat(revisions.get(0)).isNotEqualTo(revisions.get(1));
        assertThat(revisions.get(0)).as("the order of the values changes nothing").isEqualTo(revisions.get(2));
    }

    @Test
    void criteriaRationalesChangeNeitherRevision() {
        // GOU-5825: the sentence and the sources of a weight are shown, no score reads them
        ImpactScoreCriterionRationale.Source source = new ImpactScoreCriterionRationale.Source();
        source.setTitle("Directive (EU) 2019/771");
        source.setUrl("https://eur-lex.europa.eu/eli/dir/2019/771/oj");
        ImpactScoreCriterionRationale rationale = new ImpactScoreCriterionRationale();
        rationale.setSentence(new HashMap<>(Map.of("fr", "Le fabricant s'engage plus longtemps.")));
        rationale.setSources(List.of(source));
        Consumer<ImpactScoreConfig> written = config -> config.getV3()
                .setCriteriaRationales(new HashMap<>(Map.of("A", rationale)));

        assertThat(scaleRevision(written, scale -> { }, attributes -> { })).isEqualTo(scaleRevisionOf(attributes -> { }));

        ImpactScoreConfig without = configWithV3();
        without.setMethodologyVersion(3);
        ImpactScoreConfig with = configWithV3();
        with.setMethodologyVersion(3);
        written.accept(with);
        with.refreshMethodologyRevision();
        assertThat(with.getMethodologyRevision()).isEqualTo(without.getMethodologyRevision());
        assertThat(with.criterionRationale("A")).isSameAs(rationale);
        assertThat(with.criterionRationale("C")).as("nothing written").isNull();

        with.setMethodologyVersion(2);
        assertThat(with.criterionRationale("A")).as("before version 3, the block is not read").isNull();
        with.getV3().setCriteriaRationales(null);
        assertThat(with.getV3().getCriteriaRationales()).as("an empty YAML key").isEmpty();
    }
}
