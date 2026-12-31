package org.open4goods.model.vertical;

/**
 * Post-batch check of an ImpactScore criterion from V2 ({@code v2.criteriaChecks.<criterion>}, GOU-4773; V3 reads the
 * same block, for the criteria of its own matrix), read by the api {@code ImpactScoreBatchGuard} only. It is passive: neither the aggregation nor the scoring reads it, and
 * {@link ImpactScoreConfig#getMethodologyRevision()} does not hash it, so declaring a check changes no score. A
 * failed check is a warning of the guard, never a dropped value (unlike {@code parsers.bounds} of the vertical).
 */
public class ImpactScoreCriterionCheck {

	/** Lowest plausible raw value of the criterion, in the unit of its score value; {@code null} for no floor. */
	private Double min;

	/** Highest plausible raw value of the criterion, in the unit of its score value; {@code null} for no ceiling. */
	private Double max;

	/**
	 * The criterion is expected from an official source: EPREL or a reference dataset ({@code REGISTRY:<id>}). The
	 * guard warns when its score was read from another source while the product holds an official value for it.
	 */
	private boolean officialSource;

	/**
	 * @param value a raw value of the criterion
	 * @return {@code true} when the value is below {@link #min} or above {@link #max}, bounds included in the range
	 */
	public boolean isOutOfRange(double value) {
		return (min != null && value < min) || (max != null && value > max);
	}

	public Double getMin() {
		return min;
	}

	public void setMin(Double min) {
		this.min = min;
	}

	public Double getMax() {
		return max;
	}

	public void setMax(Double max) {
		this.max = max;
	}

	public boolean isOfficialSource() {
		return officialSource;
	}

	public void setOfficialSource(boolean officialSource) {
		this.officialSource = officialSource;
	}
}
