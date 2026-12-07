package org.open4goods.model.vertical.matrix;

import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * What the matrix of a vertical admits for one attribute, compiled into its {@code AttributeConfig} (ADR 0024,
 * section 5): the admitted source classes, by rank, and the admitted values.
 *
 * @param status             status of the matrix the attribute comes from
 * @param sources            admitted source classes, by rank; {@link SourceKind#ANY} admits every other source
 * @param type               type of the values, {@code null} when the matrix does not declare it
 * @param range              plausible bounds of a numeric value, or {@code null}
 * @param allowedValues      admitted normalized values (uppercase), empty for no limit
 * @param uses               uses of the attribute in the category
 * @param scoreMinConfidence lowest source confidence a score may use, or {@code null}
 */
public record AttributeGovernance(MatrixStatus status, List<SourceClass> sources, MatrixValueType type,
		MatrixRange range, Set<String> allowedValues, List<AttributeUse> uses, SourceConfidence scoreMinConfidence) {

	public AttributeGovernance {
		sources = sources == null ? List.of() : List.copyOf(sources);
		allowedValues = allowedValues == null ? Set.of()
				: allowedValues.stream().map(AttributeGovernance::normalize).collect(Collectors.toUnmodifiableSet());
		uses = uses == null ? List.of() : List.copyOf(uses);
	}

	/**
	 * @param sourceClass class of a contributing datasource
	 * @return {@code true} when the class is listed for the attribute, or when {@link SourceKind#ANY} is
	 */
	public boolean admits(SourceClass sourceClass) {
		return sources.contains(SourceClass.of(SourceKind.ANY)) || sources.contains(sourceClass);
	}

	/**
	 * Checks a parsed value against the admitted values: a number outside {@link #range()}, or a value missing from
	 * {@link #allowedValues()}. A value that is not a number is left to the parser of the attribute.
	 *
	 * @param value a parsed value, in the canonical unit
	 * @return why the value is rejected, or {@code null} when it is admitted
	 */
	public String rejectionOf(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		if (range != null) {
			try {
				double number = Double.parseDouble(value.trim().replace(',', '.'));
				if (!range.contains(number)) {
					return "outside range [" + range.min() + ", " + range.max() + "]";
				}
			} catch (NumberFormatException e) {
				// Not a number: the parser of the attribute decides
			}
		}
		if (!allowedValues.isEmpty() && !allowedValues.contains(normalize(value))) {
			return "not in allowedValues";
		}
		return null;
	}

	private static String normalize(String value) {
		return value.trim().toUpperCase(Locale.ROOT);
	}
}
