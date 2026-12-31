package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.offset;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeComparisonRule;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ImpactScoreV3Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreMissingValuePolicy;
import org.open4goods.model.vertical.scoring.ScoreScaleConfig;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.slf4j.LoggerFactory;

/**
 * Tests for {@link Attribute2ScoreAggregationService}.
 */
class Attribute2ScoreAggregationServiceTest {

    private Attribute2ScoreAggregationService service;

    @BeforeEach
    void setUp() {
        service = new Attribute2ScoreAggregationService(LoggerFactory.getLogger(Attribute2ScoreAggregationServiceTest.class));
    }

    @Test
    void lowerScoresUseRecomputedCardinality() {
        VerticalConfig verticalConfig = buildVerticalConfig(true);

        Product better = productWithAttribute(1L, "REPAIR", "4.0");
        Product worse = productWithAttribute(2L, "REPAIR", "9.0");
        List<Product> products = List.of(better, worse);

        aggregate(products, verticalConfig);

        Score betterScore = better.getScores().get("REPAIR");
        Score worseScore = worse.getScores().get("REPAIR");

        assertThat(betterScore.getAbsolute().getMax()).isEqualTo(9.0);
        assertThat(betterScore.getAbsolute().getMin()).isEqualTo(4.0);
        assertThat(betterScore.getAbsolute().getValue()).isEqualTo(4.0);
        assertThat(worseScore.getAbsolute().getValue()).isEqualTo(9.0);
        assertThat(betterScore.getValue()).isEqualTo(4.0);
        assertThat(worseScore.getValue()).isEqualTo(9.0);
        assertThat(betterScore.getRelativ().getValue()).isEqualTo(3.75);
        assertThat(worseScore.getRelativ().getValue()).isEqualTo(1.25);
        assertThat(betterScore.on20()).isEqualTo(15L);
        assertThat(worseScore.on20()).isEqualTo(5L);
    }

    @Test
    void virtualScoresExposeAbsoluteValue() {
        VerticalConfig verticalConfig = buildVerticalConfig(false);

        Product real = productWithAttribute(1L, "REPAIR", "8.0");
        Product missing = new Product(2L);
        List<Product> products = List.of(real, missing);

        aggregate(products, verticalConfig);

        Score missingScore = missing.getScores().get("REPAIR");
        assertThat(missingScore.getValue()).isEqualTo(8.0);
        assertThat(missingScore.getAbsolute().getValue()).isEqualTo(8.0);
        assertThat(missingScore.getAbsolute().getMax()).isEqualTo(8.0);
        assertThat(missingScore.getAbsolute().getMin()).isEqualTo(8.0);
    }

    @Test
    void onlyRealScoresAreRankedAgainstTheRealValueCount() {
        VerticalConfig verticalConfig = buildVerticalConfig(false);

        Product low = productWithAttribute(1L, "REPAIR", "4.0");
        Product high = productWithAttribute(2L, "REPAIR", "8.0");
        Product missing = new Product(3L);
        List<Product> products = List.of(low, high, missing);

        aggregate(products, verticalConfig);

        Score highScore = high.getScores().get("REPAIR");
        Score missingScore = missing.getScores().get("REPAIR");
        assertThat(highScore.getAbsolute().getCount()).isEqualTo(2);
        assertThat(highScore.getRanking()).isEqualTo(1);
        assertThat(low.getScores().get("REPAIR").getRanking()).isZero();
        assertThat(highScore.getHighestScoreId()).isEqualTo(2L);
        assertThat(missingScore.getVirtual()).isTrue();
        assertThat(missingScore.getRanking()).isNull();
        assertThat(missingScore.getHighestScoreId()).isNull();
    }

    @Test
    void lowerScoresUseCanonicalKeyForSynonyms() {
        String canonicalKey = "POWER_CONSUMPTION_TYPICAL";
        String synonymKey = "CONSO_PLEINE_PUISSANCE";
        VerticalConfig verticalConfig = buildVerticalConfig(canonicalKey, synonymKey, true);

        Product efficient = productWithAttribute(1L, synonymKey, "50.0");
        Product inefficient = productWithAttribute(2L, synonymKey, "100.0");
        List<Product> products = List.of(efficient, inefficient);

        aggregate(products, verticalConfig);

        Score efficientScore = efficient.getScores().get(canonicalKey);
        Score inefficientScore = inefficient.getScores().get(canonicalKey);

        assertThat(efficient.getScores()).doesNotContainKey(synonymKey);
        assertThat(efficientScore.getAbsolute().getValue()).isEqualTo(50.0);
        assertThat(inefficientScore.getAbsolute().getValue()).isEqualTo(100.0);
        assertThat(efficientScore.getValue()).isEqualTo(50.0);
        assertThat(inefficientScore.getValue()).isEqualTo(100.0);
        assertThat(efficientScore.getValue()).isLessThan(inefficientScore.getValue());
    }

    @Test
    void lowerScoresKeepAbsoluteValuesWithNonZeroMinimum() {
        VerticalConfig verticalConfig = buildVerticalConfig(true);

        Product lighter = productWithAttribute(1L, "REPAIR", "3.1");
        Product heavier = productWithAttribute(2L, "REPAIR", "10.0");
        List<Product> products = List.of(lighter, heavier);

        aggregate(products, verticalConfig);

        Score lighterScore = lighter.getScores().get("REPAIR");
        Score heavierScore = heavier.getScores().get("REPAIR");

        assertThat(lighterScore.getAbsolute().getMin()).isCloseTo(3.1, offset(1e-9));
        assertThat(lighterScore.getAbsolute().getMax()).isCloseTo(10.0, offset(1e-9));
        assertThat(lighterScore.getAbsolute().getValue()).isCloseTo(3.1, offset(1e-9));
        assertThat(heavierScore.getAbsolute().getValue()).isCloseTo(10.0, offset(1e-9));
        assertThat(lighterScore.getValue()).isCloseTo(3.1, offset(1e-9));
        assertThat(heavierScore.getValue()).isCloseTo(10.0, offset(1e-9));
        assertThat(lighterScore.getRelativ().getValue()).isCloseTo(3.75, offset(1e-9));
        assertThat(heavierScore.getRelativ().getValue()).isCloseTo(1.25, offset(1e-9));
    }

    @Test
    void scoreRecordsTheDatasourcesOfTheRetainedValue() {
        VerticalConfig verticalConfig = buildVerticalConfig(false);
        Product product = productWithAttribute(1L, "REPAIR", "8.0");
        org.open4goods.model.attribute.SourcedAttribute eprel = new org.open4goods.model.attribute.SourcedAttribute();
        eprel.setDataSourcename("eprel");
        eprel.setValue("8.0");
        org.open4goods.model.attribute.SourcedAttribute other = new org.open4goods.model.attribute.SourcedAttribute();
        other.setDataSourcename("rakuten.com");
        other.setValue("3.0");
        product.getAttributes().getIndexed().get("REPAIR").setSource(new java.util.HashSet<>(List.of(eprel, other)));

        aggregate(List.of(product), verticalConfig);

        assertThat(product.getScores().get("REPAIR").getMetadatas())
                .containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA, "eprel");
    }

    @Test
    void scoreRecordsTheSourceUpdateOfTheAttributedRecord() {
        VerticalConfig verticalConfig = buildVerticalConfig(false);
        Product product = productWithAttribute(1L, "REPAIR", "8.0");
        org.open4goods.model.attribute.SourcedAttribute official = new org.open4goods.model.attribute.SourcedAttribute();
        official.setDataSourcename("fr-indice-reparabilite");
        official.setValue("8.0");
        org.open4goods.model.attribute.SourcedAttribute other = new org.open4goods.model.attribute.SourcedAttribute();
        other.setDataSourcename("rakuten.com");
        other.setValue("3.0");
        product.getAttributes().getIndexed().get("REPAIR").setSource(new java.util.HashSet<>(List.of(official, other)));
        product.getSourceAttributions().put("fr-indice-reparabilite", new org.open4goods.model.product.SourceAttribution(
                "42", "https://www.data.gouv.fr/fr/datasets/indice/", 1_764_460_800_000L, 1_764_547_200_000L, "h"));
        // Attributed, but its value lost: its date must not be reported.
        product.getSourceAttributions().put("rakuten.com", new org.open4goods.model.product.SourceAttribution(
                "r", null, 1_764_633_600_000L, 1_764_633_600_000L, "h"));

        aggregate(List.of(product), verticalConfig);

        assertThat(product.getScores().get("REPAIR").getMetadatas())
                .containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA, "fr-indice-reparabilite")
                .containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_UPDATED_AT_METADATA,
                        "2025-11-30T00:00:00Z");
    }

    @Test
    void scoreHasNoSourceUpdateWithoutAttribution() {
        VerticalConfig verticalConfig = buildVerticalConfig(false);
        Product product = productWithAttribute(1L, "REPAIR", "8.0");
        org.open4goods.model.attribute.SourcedAttribute eprel = new org.open4goods.model.attribute.SourcedAttribute();
        eprel.setDataSourcename("eprel");
        eprel.setValue("8.0");
        product.getAttributes().getIndexed().get("REPAIR").setSource(new java.util.HashSet<>(List.of(eprel)));

        aggregate(List.of(product), verticalConfig);

        assertThat(product.getScores().get("REPAIR").getMetadatas())
                .doesNotContainKey(Attribute2ScoreAggregationService.SCORE_SOURCE_UPDATED_AT_METADATA);
    }

    private void aggregate(List<Product> products, VerticalConfig verticalConfig) {
        service.init(products);
        products.forEach(product -> service.onProduct(product, verticalConfig));
        service.done(products, verticalConfig);
    }

    private static Product productWithAttribute(long id, String key, String value) {
        Product product = new Product(id);
        product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value));
        return product;
    }

    private static VerticalConfig buildVerticalConfig(boolean lowerIsBetter) {
        return buildVerticalConfig("REPAIR", null, lowerIsBetter);
    }

    private static VerticalConfig buildVerticalConfig(String key, String synonym, boolean lowerIsBetter) {
        AttributeConfig attributeConfig = new AttributeConfig();
        attributeConfig.setKey(key);
        attributeConfig.setAsScore(true);
        attributeConfig.setImpactBetterIs(lowerIsBetter ? AttributeComparisonRule.LOWER : AttributeComparisonRule.GREATER);
        attributeConfig.setUserBetterIs(lowerIsBetter ? AttributeComparisonRule.LOWER : AttributeComparisonRule.GREATER);
        attributeConfig.setFilteringType(AttributeType.NUMERIC);
        if (synonym != null) {
            Map<String, Set<String>> synonyms = new HashMap<>();
            synonyms.put("all", Set.of(synonym));
            attributeConfig.setSynonyms(synonyms);
        }

        AttributesConfig attributesConfig = new AttributesConfig();
        attributesConfig.setConfigs(List.of(attributeConfig));

        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setAttributesConfig(attributesConfig);
        return verticalConfig;
    }

    @ParameterizedTest
    @EnumSource(ScoreMissingValuePolicy.class)
    void anUnreadableValueIsUnknownInV3WhateverThePolicy(ScoreMissingValuePolicy policy) {
        // GOU-5820: neither a virtual score nor the bound of the policy, so the criterion counts at its low value
        VerticalConfig vertical = buildVerticalConfig(false);
        ScoreScoringConfig scoring = new ScoreScoringConfig();
        scoring.setMissingValuePolicy(policy);
        ScoreScaleConfig scale = new ScoreScaleConfig();
        scale.setMin(0.0);
        scale.setMax(5.0);
        scoring.setScale(scale);
        vertical.getAttributesConfig().getAttributeConfigByKey("REPAIR").setScoring(scoring);
        vertical.setImpactScoreConfig(repairInV3());
        // 20 is above the frozen maximum
        Product low = productWithAttribute(1L, "REPAIR", "4.0");
        Product high = productWithAttribute(2L, "REPAIR", "20.0");
        Product unreadable = productWithAttribute(3L, "REPAIR", "invalid");
        Product missing = new Product(4L);

        new ScoringBatchedAggregator(List.of(service)).score(List.of(low, high, unreadable, missing), vertical);

        assertThat(low.getScores().get("REPAIR").getRelativ().getValue()).as("4 between 0 and 10").isEqualTo(2.0);
        assertThat(high.getScores().get("REPAIR").getRelativ().getValue()).as("clamped").isEqualTo(5.0);
        assertThat(unreadable.getScores()).doesNotContainKey("REPAIR");
        assertThat(missing.getScores()).doesNotContainKey("REPAIR");
    }

    /** Version 3 on the criterion {@code REPAIR} alone, frozen between 0 and 10. */
    private static ImpactScoreConfig repairInV3() {
        ImpactScoreConfig config = new ImpactScoreConfig();
        config.setV2(new ImpactScoreV2Config());
        ImpactScoreV3Config v3 = new ImpactScoreV3Config();
        v3.setCriteriasPonderation(Map.of("REPAIR", 1.0));
        config.setV3(v3);
        config.setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V3);
        ImpactScoreScale.Criterion criterion = new ImpactScoreScale.Criterion();
        criterion.setMin(0.0);
        criterion.setMax(10.0);
        criterion.setLowValue(1.0);
        ImpactScoreScale scale = new ImpactScoreScale();
        scale.getCriteria().put("REPAIR", criterion);
        config.setScale(scale);
        return config;
    }

    @Test
    void aWeightedCriterionWithoutFrozenBoundsStopsTheScoringInV3() {
        VerticalConfig vertical = buildVerticalConfig(false);
        vertical.setImpactScoreConfig(repairInV3());
        vertical.getImpactScoreConfig().getScale().getCriteria().clear();
        List<Product> products = List.of(productWithAttribute(1L, "REPAIR", "4.0"));

        // The attribute is logged and skipped, then the ImpactScore needs its low value: the run stops there
        ScoringBatchedAggregator chain = new ScoringBatchedAggregator(List.of(service,
                new EcoScoreAggregationService(LoggerFactory.getLogger(Attribute2ScoreAggregationServiceTest.class))));
        assertThatThrownBy(() -> chain.score(products, vertical)).as("never the bounds of the batch instead")
                .hasStackTraceContaining("no frozen scale for REPAIR");
    }

    @Test
    void neutralFallbackUsesPopulationAverage() {
        AttributeConfig attributeConfig = new AttributeConfig();
        attributeConfig.setKey("TEST_SCORE");
        attributeConfig.setAsScore(true);
        attributeConfig.setFilteringType(AttributeType.NUMERIC);
        
        org.open4goods.model.vertical.scoring.ScoreScoringConfig scoring = new org.open4goods.model.vertical.scoring.ScoreScoringConfig();
        scoring.setMissingValuePolicy(org.open4goods.model.vertical.scoring.ScoreMissingValuePolicy.NEUTRAL);
        org.open4goods.model.vertical.scoring.ScoreScaleConfig scale = new org.open4goods.model.vertical.scoring.ScoreScaleConfig();
        scale.setMin(0.0);
        scale.setMax(10.0);
        scoring.setScale(scale);
        attributeConfig.setScoring(scoring);

        AttributesConfig attributesConfig = new AttributesConfig();
        attributesConfig.setConfigs(List.of(attributeConfig));

        VerticalConfig verticalConfig = new VerticalConfig();
        verticalConfig.setAttributesConfig(attributesConfig);

        Product p1 = productWithAttribute(1L, "TEST_SCORE", "0.0");
        Product p2 = productWithAttribute(2L, "TEST_SCORE", "2.0");
        Product pMalformed = productWithAttribute(3L, "TEST_SCORE", "invalid");
        
        // P1 (0) + P2 (2) -> Avg 1.0. 
        // Malformed triggers handleMissingScore.
        // If neutral=midpoint (0-10) -> 5.0. 
        // If implementation is fixed to skip fallback -> it should get Avg (1.0) eventually via done().

        List<Product> products = List.of(p1, p2, pMalformed);

        aggregate(products, verticalConfig);

        Score missingScore = pMalformed.getScores().get("TEST_SCORE");
        assertThat(missingScore).isNotNull();
        // We expect the absolute value to be the average of existing values (1.0)
        // Current implementation gives 5.0 (midpoint), so this assertion SHOULD FAIL.
        assertThat(missingScore.getAbsolute().getValue()).isEqualTo(1.0);
    }
}
