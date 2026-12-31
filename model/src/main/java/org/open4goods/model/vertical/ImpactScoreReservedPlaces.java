package org.open4goods.model.vertical;

/**
 * First places of a vertical reserved to the products whose criteria are filled in enough (GOU-5744): they go to the
 * best scores among the products reaching {@link #getMinRealWeightCoverage()}, then the order of the scores resumes,
 * the products left out included. No score changes.
 */
public class ImpactScoreReservedPlaces {

	/** Number of reserved places, at least 1. */
	private Integer places;

	/** Share of the matrix weight, in ]0, 1], the criteria actually filled in must reach. The threshold is inclusive. */
	private Double minRealWeightCoverage;

	public Integer getPlaces() {
		return places;
	}

	public void setPlaces(Integer places) {
		this.places = places;
	}

	public Double getMinRealWeightCoverage() {
		return minRealWeightCoverage;
	}

	public void setMinRealWeightCoverage(Double minRealWeightCoverage) {
		this.minRealWeightCoverage = minRealWeightCoverage;
	}
}
