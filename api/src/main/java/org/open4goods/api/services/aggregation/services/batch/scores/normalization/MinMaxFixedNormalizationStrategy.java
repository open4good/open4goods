package org.open4goods.api.services.aggregation.services.batch.scores.normalization;

import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.scoring.ScoreNormalizationParams;

/**
 * Normalization based on fixed min/max bounds declared in YAML config.
 *
 * <p>Maps {@code value} linearly from {@code [fixedMin, fixedMax]} onto
 * {@code [scaleMin, scaleMax]}, clamping to the output range.
 */
public class MinMaxFixedNormalizationStrategy extends AbstractNormalizationStrategy {

    @Override
    public NormalizationResult normalize(Double value, NormalizationContext context, AttributeConfig attributeConfig)
            throws ValidationException {
        if (value == null) {
            throw new ValidationException("Empty value in relativization");
        }

        ScoreNormalizationParams params = resolveParams(attributeConfig);
        Double fixedMin = params.getFixedMin();
        Double fixedMax = params.getFixedMax();
        if (fixedMin == null || fixedMax == null) {
            throw new ValidationException("Missing fixed bounds for min-max normalization");
        }
        if (fixedMax <= fixedMin) {
            throw new ValidationException("Invalid fixed bounds for min-max normalization");
        }

        return new NormalizationResult(ImpactScoreScale.place(value, fixedMin, fixedMax, resolveScaleMin(attributeConfig),
                resolveScaleMax(attributeConfig)), false);
    }

    @Override
    public ScaleBounds bounds(NormalizationContext context, AttributeConfig attributeConfig) {
        ScoreNormalizationParams params = resolveParams(attributeConfig);
        Double fixedMin = params.getFixedMin();
        Double fixedMax = params.getFixedMax();
        if (fixedMin == null || fixedMax == null || fixedMax <= fixedMin) {
            return null;
        }
        return new ScaleBounds(fixedMin, fixedMax);
    }
}
