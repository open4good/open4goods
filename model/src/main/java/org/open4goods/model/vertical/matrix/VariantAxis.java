package org.open4goods.model.vertical.matrix;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Role of a {@link AttributeScope#VARIANT} attribute among the variants of one model (ADR 0031, section 2). A vertical
 * whose matrix declares no axis has no line.
 *
 * @param role            {@link Role#PRIMARY} axes make lines, the {@link Role#SECONDARY} one makes swatches inside a
 *                        line
 * @param order           order of a primary axis in the line key, from 1
 * @param onlyWhenSeveral whether a primary axis splits a line only when one model and the axes before it come with
 *                        several of its values (memory)
 * @param shade           whether the axis also reads its shade in the titles (colour)
 */
public record VariantAxis(Role role, Integer order, boolean onlyWhenSeveral, boolean shade) {

	/**
	 * Axis read from the matrix, where both flags may be left out.
	 *
	 * @param role            role of the axis
	 * @param order           order of a primary axis
	 * @param onlyWhenSeveral {@code null} for {@code false}
	 * @param shade           {@code null} for {@code false}
	 * @return the axis
	 */
	@JsonCreator
	public static VariantAxis of(@JsonProperty("role") Role role, @JsonProperty("order") Integer order,
			@JsonProperty("onlyWhenSeveral") Boolean onlyWhenSeveral, @JsonProperty("shade") Boolean shade) {
		return new VariantAxis(role, order, Boolean.TRUE.equals(onlyWhenSeveral), Boolean.TRUE.equals(shade));
	}

	/** Role of an axis. */
	public enum Role {
		/** Makes lines: storage, memory. */
		PRIMARY,
		/** Makes swatches inside a line: colour. */
		SECONDARY
	}
}
