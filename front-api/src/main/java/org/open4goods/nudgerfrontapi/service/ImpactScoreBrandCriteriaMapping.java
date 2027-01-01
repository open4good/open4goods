package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.open4goods.model.StandardiserService;
import org.open4goods.model.product.BrandReliabilityScore;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreBreakdown;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.nudgerfrontapi.dto.product.ProductImpactScoreBrandCriterionDto;

/**
 * Brand part of the ImpactScore exposed by the product page and the vertical method (GOU-4437, design
 * {@code docs/impactscore/v2-design.md}, section 2.11). Read only from the vertical's active matrix and the scores the
 * api batch stored on the product: never derived from the ImpactScore. Nothing is exposed while no brand criterion is
 * active for the vertical ({@code impactscore.brand-reliability-verticals}, GOU-4408), so that the JSON is unchanged.
 */
final class ImpactScoreBrandCriteriaMapping {

    static final String VALUED = "VALUED";
    static final String NO_VALUE = "NO_VALUE";

    private ImpactScoreBrandCriteriaMapping() {
    }

    /**
     * The active brand criteria of a vertical with their weight.
     *
     * @param impactScoreConfig the vertical's ImpactScore configuration, may be {@code null}
     * @return the weights, {@code null} when no brand criterion is active
     */
    static Map<String, Double> activeWeights(ImpactScoreConfig impactScoreConfig) {
        if (impactScoreConfig == null || !impactScoreConfig.isBrandCriteriaEnabled()) {
            return null;
        }
        Map<String, Double> weights = impactScoreConfig.activeBrandCriteriasPonderation();
        return weights.isEmpty() ? null : weights;
    }

    /**
     * Map the brand part of a product's ImpactScore.
     *
     * <p>The effective weight is the share of the score the brand value carries: with the V2 pro rata over the real
     * criteria, {@code w / (C x T + Σ w)}, where {@code C} is the product's coverage, {@code T} the weight of the
     * criteria in the coverage and {@code Σ w} the weights of the brand criteria the product has a value for (design
     * 2.11). It is computed only for a rated product whose assessment used the vertical's current matrix revision:
     * otherwise the stored score did not weigh the brand that way.
     *
     * <p>In methodology version 3 an unknown criterion keeps its weight in the score, at its low value: the share is
     * the weight over the weights of all the criteria that count for the product
     * ({@link ImpactScoreBreakdown#countedWeight()}, GOU-5825), and is given only with the breakdown of the stored
     * score.
     *
     * @param product           the product
     * @param impactScoreConfig the vertical's ImpactScore configuration
     * @param rated             whether the product holds an ImpactScore of the vertical's current methodology
     * @param stored            the breakdown of the stored score in version 3 ({@link ImpactScoreV3Mapping#stored}),
     *                          {@code null} without one and before version 3
     * @return one entry per active brand criterion, {@code null} when none is active
     */
    static List<ProductImpactScoreBrandCriterionDto> productBrandCriteria(Product product,
            ImpactScoreConfig impactScoreConfig, boolean rated, ImpactScoreBreakdown stored) {
        Map<String, Double> weights = activeWeights(impactScoreConfig);
        if (weights == null) {
            return null;
        }
        Map<String, Score> scores = product.getScores() == null ? Map.of() : product.getScores();
        double valuedBrandWeight = weights.entrySet().stream()
                .filter(entry -> relativeValue(scores.get(entry.getKey())) != null)
                .mapToDouble(Map.Entry::getValue)
                .sum();
        Double productCriteriaWeight = rated ? productCriteriaWeight(product.getImpactScoreMeta(), impactScoreConfig)
                : null;

        List<ProductImpactScoreBrandCriterionDto> criteria = new ArrayList<>();
        weights.forEach((key, weight) -> {
            Score score = scores.get(key);
            Double relative = relativeValue(score);
            if (relative == null) {
                criteria.add(new ProductImpactScoreBrandCriterionDto(key, NO_VALUE, null, null, null, null, null, null,
                        weight, null));
                return;
            }
            Map<String, String> metadatas = score.getMetadatas() == null ? Map.of() : score.getMetadatas();
            Double effectiveWeight;
            if (impactScoreConfig.isV3Active()) {
                effectiveWeight = stored == null ? null : weight / stored.countedWeight();
            } else {
                effectiveWeight = productCriteriaWeight == null ? null
                        : weight / (productCriteriaWeight + valuedBrandWeight);
            }
            criteria.add(new ProductImpactScoreBrandCriterionDto(
                    key,
                    VALUED,
                    score.getAbsolute() == null ? null : score.getAbsolute().getValue(),
                    relative * 20.0 / StandardiserService.DEFAULT_MAX_RATING,
                    metadatas.get(BrandReliabilityScore.FAMILY),
                    metadatas.get(BrandReliabilityScore.EDITION),
                    metadatas.get(BrandReliabilityScore.PUBLISHED_AT),
                    metadatas.get(BrandReliabilityScore.URL),
                    weight,
                    effectiveWeight));
        });
        return List.copyOf(criteria);
    }

    /**
     * Relative value (0-5) of a stored brand score, the one the batch weighs: none for a missing or virtual score.
     */
    private static Double relativeValue(Score score) {
        if (score == null || Boolean.TRUE.equals(score.getVirtual()) || score.getRelativ() == null) {
            return null;
        }
        return score.getRelativ().getValue();
    }

    /**
     * Weight of the product's real criteria in the active matrix, {@code C x T}.
     *
     * @return the weight, {@code null} without coverage or when the assessment used another matrix revision
     */
    private static Double productCriteriaWeight(ImpactScoreMeta meta, ImpactScoreConfig impactScoreConfig) {
        if (meta == null || meta.getRealWeightCoverage() == null
                || !Objects.equals(meta.getMethodologyRevision(), impactScoreConfig.getMethodologyRevision())) {
            return null;
        }
        double coverageWeight = impactScoreConfig.activeCriteriasPonderation().entrySet().stream()
                .filter(entry -> entry.getValue() != null && entry.getValue() > 0.0)
                .filter(entry -> !impactScoreConfig.isOutOfCoverage(entry.getKey()))
                .mapToDouble(Map.Entry::getValue)
                .sum();
        return meta.getRealWeightCoverage() * coverageWeight;
    }
}
