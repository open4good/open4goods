package org.open4goods.api.services.aggregation.services.batch.scores.normalization;

/**
 * Raw-value bounds a normalization strategy maps onto the scale: {@code lower} gives the scale minimum and
 * {@code upper} the scale maximum, values outside are clamped. Written to the ImpactScore scale file of each batch
 * (GOU-5818).
 *
 * @param lower raw value mapped to the scale minimum
 * @param upper raw value mapped to the scale maximum
 */
public record ScaleBounds(double lower, double upper) {
}
