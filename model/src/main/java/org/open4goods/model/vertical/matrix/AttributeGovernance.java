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
 * @param confidences        confidences declared by the sources of the matrix, in their order (GOU-3941)
 * @param scope              whether the values hold for every GTIN of the model (ADR 0027, section 5)
 * @param variantAxis        role among the variants of a model (ADR 0031, section 2), {@code null} for none
 */
public record AttributeGovernance(MatrixStatus status, List<SourceClass> sources, MatrixValueType type,
		MatrixRange range, Set<String> allowedValues, List<AttributeUse> uses, SourceConfidence scoreMinConfidence,
		List<DeclaredConfidence> confidences, AttributeScope scope, VariantAxis variantAxis) {

	/**
	 * The confidence one source of the matrix declares.
	 *
	 * @param sourceClass     class of the source
	 * @param icecatFeatureId Icecat feature of an {@code ICECAT} source, or {@code null}
	 * @param confidence      the declared confidence
	 */
	public record DeclaredConfidence(SourceClass sourceClass, Integer icecatFeatureId, SourceConfidence confidence) {
	}

	public AttributeGovernance {
		sources = sources == null ? List.of() : List.copyOf(sources);
		allowedValues = allowedValues == null ? Set.of()
				: allowedValues.stream().map(AttributeGovernance::normalize).collect(Collectors.toUnmodifiableSet());
		uses = uses == null ? List.of() : List.copyOf(uses);
		confidences = confidences == null ? List.of()
				: confidences.stream().filter(c -> c.sourceClass() != null && c.confidence() != null).toList();
	}

	/**
	 * A governance without variant axis.
	 */
	public AttributeGovernance(MatrixStatus status, List<SourceClass> sources, MatrixValueType type,
			MatrixRange range, Set<String> allowedValues, List<AttributeUse> uses, SourceConfidence scoreMinConfidence,
			List<DeclaredConfidence> confidences, AttributeScope scope) {
		this(status, sources, type, range, allowedValues, uses, scoreMinConfidence, confidences, scope, null);
	}

	/**
	 * A governance whose sources declare no confidence, of an attribute common to the model.
	 */
	public AttributeGovernance(MatrixStatus status, List<SourceClass> sources, MatrixValueType type,
			MatrixRange range, Set<String> allowedValues, List<AttributeUse> uses,
			SourceConfidence scoreMinConfidence) {
		this(status, sources, type, range, allowedValues, uses, scoreMinConfidence, List.of(), AttributeScope.MODEL);
	}

	/**
	 * The confidence the matrix declares for a source of the attribute. Only a source listed with its own class
	 * counts: a source admitted through {@link SourceKind#ANY}, or not listed, has none.
	 *
	 * @param sourceClass     class of the source that gave the value
	 * @param icecatFeatureId Icecat feature that gave the value, or {@code null} when unknown or not Icecat
	 * @return the declared confidence: the one of the same feature, else of the class without feature; with an
	 *         unknown feature, the confidence shared by every source of the class. {@code null} otherwise
	 */
	public SourceConfidence confidenceOf(SourceClass sourceClass, Integer icecatFeatureId) {
		List<DeclaredConfidence> ofClass = confidences.stream().filter(c -> c.sourceClass().equals(sourceClass))
				.toList();
		if (icecatFeatureId == null) {
			Set<SourceConfidence> distinct = ofClass.stream().map(DeclaredConfidence::confidence)
					.collect(Collectors.toSet());
			return distinct.size() == 1 ? distinct.iterator().next() : null;
		}
		return ofClass.stream().filter(c -> icecatFeatureId.equals(c.icecatFeatureId())).findFirst()
				.or(() -> ofClass.stream().filter(c -> c.icecatFeatureId() == null).findFirst())
				.map(DeclaredConfidence::confidence).orElse(null);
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
