package org.open4goods.model.vertical.matrix;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Status of an attribute matrix (ADR 0024, section 4).
 */
public enum MatrixStatus {

	/**
	 * Every attribute has a definition, a type, a unit when numeric, its uses, explicit sources and a minimum
	 * confidence for score uses.
	 */
	@JsonProperty("governed")
	GOVERNED,

	/**
	 * Output of the migration of {@code attributesConfig}: definitions may be empty and the sources end with
	 * {@code ANY}, so that the former behaviour is kept. A key added after the migration has no former behaviour to
	 * keep and may leave {@code ANY} out.
	 */
	@JsonProperty("legacy")
	LEGACY
}
