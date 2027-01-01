package org.open4goods.model.vertical;

/**
 * How the low value of a criterion is taken from the known values of the rated products, as relative notes (5 is the
 * best). The scale file names the rule it was generated with ({@link ImpactScoreScale#getLowValueRule()}).
 */
public enum ImpactScoreLowValueRule {

	/** The first quartile: a quarter of the known values are at or below it. */
	P25,

	/** The mean of the lowest quarter of the known values. */
	WORST_QUARTER_MEAN,

	/** The first quartile, or the mean of the lowest quarter when the first quartile equals the best known value. */
	P25_ELSE_MEAN
}
