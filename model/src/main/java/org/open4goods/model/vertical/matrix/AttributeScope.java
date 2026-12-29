package org.open4goods.model.vertical.matrix;

/**
 * Whether the values of a matrix attribute hold for every GTIN of a model (ADR 0027, section 5, and ADR 0028,
 * section 6). The only place that says so: every reader that takes a value from another GTIN of the model asks it.
 */
public enum AttributeScope {

	/** The same value for every GTIN of the model. */
	MODEL,

	/** The value may differ between two GTINs of the model (colour, warranty): never taken from another one. */
	VARIANT
}
