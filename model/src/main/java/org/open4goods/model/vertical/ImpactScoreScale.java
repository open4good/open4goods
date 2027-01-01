package org.open4goods.model.vertical;

import java.util.HashMap;
import java.util.Map;

/**
 * The frozen scale of a vertical in ImpactScore version 3, read from
 * {@code verticals/impactscores/scales/<vertical>.v3.yml}: the bounds and the low value of each criterion. The file is
 * generated from an export of the rated products and committed, so that a note no longer depends on the other products
 * of the batch. Design: {@code docs/impactscore/v3-design.md}.
 */
public class ImpactScoreScale {

	/**
	 * Metadata of the ImpactScore of a product rated in version 3: the {@link ImpactScoreConfig#getScaleRevision()} it was
	 * computed with. Between a deployment that changes the scale and the next batch, it differs from the loaded one.
	 */
	public static final String REVISION_METADATA = "scaleRevision";

	/**
	 * Places a value between two bounds, on an output range: linear, then clamped to the range. The only formula of a
	 * minimum-maximum with fixed bounds, for the frozen scale ({@link ImpactScoreConfig#relative}) and for the
	 * {@code MINMAX_FIXED} normalization of the attributes.
	 *
	 * @param value    the value
	 * @param min      the lowest bound, placed at {@code rangeMin}
	 * @param max      the highest bound, placed at {@code rangeMax}, above {@code min}
	 * @param rangeMin lowest value of the output range
	 * @param rangeMax highest value of the output range
	 * @return the place of the value
	 */
	public static double place(double value, double min, double max, double rangeMin, double rangeMax) {
		double normalized = (value - min) / (max - min);
		return Math.max(rangeMin, Math.min(rangeMax, rangeMin + normalized * (rangeMax - rangeMin)));
	}

	/** Id of the vertical the scale belongs to. */
	private String vertical;

	/**
	 * {@code true} for a scale that is not computed from a production export: a vertical in version 3 refuses it.
	 * Always declared: {@code null} is refused too.
	 */
	private Boolean provisional;

	/** The data the scale comes from, for the reader. */
	private String source;

	/** Date of the data, {@code yyyy-MM-dd}. */
	private String exportDate;

	/** The rule of the low values. For the reader: the batch reads {@link Criterion#getLowValue()}. */
	private ImpactScoreLowValueRule lowValueRule;

	/** Number of rated products the low values are taken from. */
	private Integer ratedCount;

	/** Bounds and low value by criterion. */
	private Map<String, Criterion> criteria = new HashMap<>();

	/** Bounds and low value of one criterion. */
	public static class Criterion {

		/** Lowest value of the scale, in the unit of the criterion; a value below it counts as {@code min}. */
		private Double min;

		/** Highest value of the scale, in the unit of the criterion; a value above it counts as {@code max}. */
		private Double max;

		/** Relative note given to a product whose value is unknown, on the scale of the attribute (0 to 5, 5 best). */
		private Double lowValue;

		/** Number of rated products whose value is known. */
		private Integer knownCount;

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

		public Double getLowValue() {
			return lowValue;
		}

		public void setLowValue(Double lowValue) {
			this.lowValue = lowValue;
		}

		public Integer getKnownCount() {
			return knownCount;
		}

		public void setKnownCount(Integer knownCount) {
			this.knownCount = knownCount;
		}
	}

	public String getVertical() {
		return vertical;
	}

	public void setVertical(String vertical) {
		this.vertical = vertical;
	}

	public Boolean getProvisional() {
		return provisional;
	}

	public void setProvisional(Boolean provisional) {
		this.provisional = provisional;
	}

	public String getSource() {
		return source;
	}

	public void setSource(String source) {
		this.source = source;
	}

	public String getExportDate() {
		return exportDate;
	}

	public void setExportDate(String exportDate) {
		this.exportDate = exportDate;
	}

	public ImpactScoreLowValueRule getLowValueRule() {
		return lowValueRule;
	}

	public void setLowValueRule(ImpactScoreLowValueRule lowValueRule) {
		this.lowValueRule = lowValueRule;
	}

	public Integer getRatedCount() {
		return ratedCount;
	}

	public void setRatedCount(Integer ratedCount) {
		this.ratedCount = ratedCount;
	}

	public Map<String, Criterion> getCriteria() {
		return criteria;
	}

	public void setCriteria(Map<String, Criterion> criteria) {
		this.criteria = criteria == null ? new HashMap<>() : criteria;
	}
}
