package org.open4goods.model.vertical.matrix;

/**
 * Plausible bounds of a NUMERIC matrix attribute, inclusive, in the canonical unit. A missing bound does not limit.
 *
 * @param min lowest plausible value, or {@code null}
 * @param max highest plausible value, or {@code null}
 */
public record MatrixRange(Double min, Double max) {

	/**
	 * @param value a value in the canonical unit
	 * @return {@code true} when the value lies within the bounds
	 */
	public boolean contains(double value) {
		return (min == null || value >= min) && (max == null || value <= max);
	}
}
