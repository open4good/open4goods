package org.open4goods.api.services.aggregation.services.batch.scores;

/**
 * How one score was normalised in a scoring run: the method, the raw-value bounds mapped onto the scale and the
 * raw-value statistics of the batch. Written to the ImpactScore scale file of each batch (GOU-5818); nothing of it
 * is stored on the products.
 *
 * @param method     normalization method name, {@code SIGMA_LEGACY} or {@code PERCENTILE_LEGACY} when the attribute
 *                   declares no method
 * @param lowerBound raw value mapped to the scale minimum, {@code null} without linear bounds
 * @param upperBound raw value mapped to the scale maximum, {@code null} without linear bounds
 * @param betterIs   {@code impactBetterIs} of the attribute ({@code LOWER} inverts the relative value), may be
 *                   {@code null}
 * @param count      number of real raw values in the batch
 * @param mean       mean of the raw values
 * @param stdDev     standard deviation of the raw values
 */
public record AppliedScale(String method, Double lowerBound, Double upperBound, String betterIs, Integer count,
		Double mean, Double stdDev) {
}
