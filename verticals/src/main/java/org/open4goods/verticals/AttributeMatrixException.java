package org.open4goods.verticals;

/**
 * An attribute matrix is missing, unreadable or invalid, or a vertical YAML still declares a field moved to the
 * matrices (ADR 0024). Thrown out of the loading, so that the application does not start with a vertical without its
 * attributes.
 */
public class AttributeMatrixException extends IllegalStateException {

	private static final long serialVersionUID = 1L;

	public AttributeMatrixException(String message) {
		super(message);
	}

	public AttributeMatrixException(String message, Throwable cause) {
		super(message, cause);
	}
}
