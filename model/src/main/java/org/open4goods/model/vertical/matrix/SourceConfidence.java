package org.open4goods.model.vertical.matrix;

/**
 * Confidence declared for a source of a matrix attribute, from a measurement cited in its evidence (ADR 0024,
 * section 3). Declared from the most to the least trusted level.
 */
public enum SourceConfidence {

	/** Official registry matched by GTIN. */
	VERIFIED,

	/** Measured at least 95 % right and at most 2 % on the wrong product. */
	HIGH,

	/** Not measured yet, or 80 to 95 %. */
	MEDIUM,

	/** Measured below 80 %, or absence not meaningful: never used by a score. */
	LOW
}
