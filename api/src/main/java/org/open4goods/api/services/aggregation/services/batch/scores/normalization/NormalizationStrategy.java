package org.open4goods.api.services.aggregation.services.batch.scores.normalization;

import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.vertical.AttributeConfig;

/**
 * Strategy for normalising a raw attribute value into a [0, MAX_RATING] score scale.
 *
 * <p>Eight implementations cover the following algorithms:
 * {@code SIGMA}, {@code PERCENTILE}, {@code MINMAX_FIXED}, {@code MINMAX_OBSERVED},
 * {@code MINMAX_QUANTILE}, {@code FIXED_MAPPING}, {@code BINARY}, {@code CONSTANT}.
 * The correct implementation is selected by
 * {@link NormalizationStrategyFactory#strategyFor(org.open4goods.model.vertical.scoring.ScoreNormalizationMethod)}.
 */
public interface NormalizationStrategy {

    /**
     * Normalises {@code value} using batch statistics from {@code context} and
     * scale / mapping configuration from {@code attributeConfig}.
     *
     * @param value           raw numeric value to normalise; may be {@code null}
     *                        for some strategies (e.g. CONSTANT) but most throw
     *                        {@link ValidationException} when {@code null}
     * @param context         batch-wide statistics (cardinality, value frequencies)
     * @param attributeConfig vertical attribute configuration providing scale bounds,
     *                        mapping tables, and normalization parameters
     * @return normalised value in [0, MAX_RATING] plus a legacy-fallback flag
     * @throws ValidationException if the value cannot be normalised (e.g. null input,
     *                             missing configuration, zero-range bounds)
     */
    NormalizationResult normalize(Double value, NormalizationContext context, AttributeConfig attributeConfig)
            throws ValidationException;

    /**
     * Raw-value bounds this strategy applies for the batch described by {@code context}, with the same formulas as
     * {@link #normalize}. Recorded in the ImpactScore scale file of each batch (GOU-5818).
     *
     * @param context         batch-wide statistics
     * @param attributeConfig vertical attribute configuration
     * @return the applied bounds, or {@code null} when the strategy has no linear bounds (mapping, binary,
     *         percentile, constant) or the distribution is degenerate
     */
    default ScaleBounds bounds(NormalizationContext context, AttributeConfig attributeConfig) {
        return null;
    }
}
