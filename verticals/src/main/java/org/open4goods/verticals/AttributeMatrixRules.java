package org.open4goods.verticals;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalConfig.NumericBoundsConfig;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.model.vertical.matrix.AttributeScope;
import org.open4goods.model.vertical.matrix.AttributeUse;
import org.open4goods.model.vertical.matrix.MatrixAttribute;
import org.open4goods.model.vertical.matrix.MatrixRange;
import org.open4goods.model.vertical.matrix.MatrixSource;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.MatrixValueType;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceConfidence;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.model.vertical.matrix.VariantAxis;

/**
 * Rules of an attribute matrix (ADR 0024). The loader refuses a matrix that breaks one of them, and
 * {@code VerticalYamlValidationTest} checks every matrix of the repository against them.
 */
public final class AttributeMatrixRules {

	private AttributeMatrixRules() {
	}

	/**
	 * Every rule, for the status of the matrix.
	 *
	 * @param matrix      the matrix read from {@code matrices/<id>.yml}
	 * @param expectedId  id of the vertical, from the file name
	 * @param catalogKeys keys of {@code attributes/*.yml}
	 * @return the violations, empty when the matrix is valid
	 */
	public static List<String> violations(AttributeMatrix matrix, String expectedId, Set<String> catalogKeys) {
		List<String> violations = new ArrayList<>(structureViolations(matrix, expectedId, catalogKeys));
		if (matrix.getStatus() == MatrixStatus.GOVERNED) {
			violations.addAll(governedViolations(matrix));
		}
		return violations;
	}

	/**
	 * Rules of every matrix: header, catalogue keys, readable sources, {@code ANY} last and in a {@code legacy}
	 * matrix only (a key added after the migration may leave it out,
	 * GOU-5523), Icecat features on {@code ICECAT} sources only, no {@code range} nor {@code allowedValues} in a
	 * {@code legacy} matrix.
	 */
	static List<String> structureViolations(AttributeMatrix matrix, String expectedId, Set<String> catalogKeys) {
		List<String> violations = new ArrayList<>();
		if (!expectedId.equals(matrix.getVertical())) {
			violations.add("vertical '" + matrix.getVertical() + "' differs from the file name '" + expectedId + "'");
		}
		if (matrix.getMatrixVersion() == null || matrix.getMatrixVersion() < 1) {
			violations.add("matrixVersion must be an integer from 1");
		}
		if (matrix.getStatus() == null) {
			violations.add("status must be governed or legacy");
		}
		Set<String> keys = new HashSet<>();
		for (MatrixAttribute attribute : matrix.getAttributes()) {
			String key = attribute.getKey();
			if (key == null || key.isBlank()) {
				violations.add("an attribute has no key");
				continue;
			}
			if (!keys.add(key)) {
				violations.add(key + ": listed twice");
			}
			if (!catalogKeys.contains(key)) {
				violations.add(key + ": missing attribute definition in attributes/*.yml");
			}
			if (attribute.getRange() != null && attribute.getRange().min() != null && attribute.getRange().max() != null
					&& attribute.getRange().min() > attribute.getRange().max()) {
				violations.add(key + ": range min is above max");
			}
			if (matrix.getStatus() == MatrixStatus.LEGACY && attribute.getRange() != null) {
				violations.add(key + ": range in the legacy matrix of " + matrix.getVertical()
						+ ", admitted in a governed matrix only");
			}
			if (matrix.getStatus() == MatrixStatus.LEGACY && !attribute.getAllowedValues().isEmpty()) {
				violations.add(key + ": allowedValues in the legacy matrix of " + matrix.getVertical()
						+ ", admitted in a governed matrix only");
			}
			violations.addAll(variantAxisViolations(key, attribute));
			violations.addAll(sourceViolations(key, attribute.getSources(), matrix.getStatus()));
		}
		return violations;
	}

	/**
	 * Rule between a matrix and the attribute catalogue: the {@code unit} of a key is the {@code parser.targetUnit} of
	 * its {@code attributes/{KEY}.yml}, when the catalogue sets one. The parser stores the value in that unit and the
	 * page shows it with the catalogue unit, so a matrix written in another unit checks its {@code range} against
	 * values it does not describe (GOU-4167: laptop dimensions in mm, stored and shown in cm).
	 *
	 * @param matrix  a matrix
	 * @param catalog the attribute catalogue by key
	 * @return the violations, empty when the units agree
	 */
	public static List<String> catalogUnitViolations(AttributeMatrix matrix, Map<String, AttributeConfig> catalog) {
		List<String> violations = new ArrayList<>();
		for (MatrixAttribute attribute : matrix.getAttributes()) {
			AttributeConfig definition = attribute.getKey() == null ? null : catalog.get(attribute.getKey());
			String targetUnit = definition == null || definition.getParser() == null ? null
					: definition.getParser().getTargetUnit();
			if (attribute.getUnit() != null && targetUnit != null && !targetUnit.isBlank()
					&& !attribute.getUnit().trim().equals(targetUnit.trim())) {
				violations.add(attribute.getKey() + ": unit " + attribute.getUnit() + " of the matrix differs from"
						+ " the stored unit " + targetUnit + " (parser.targetUnit of attributes/" + attribute.getKey()
						+ ".yml)");
			}
		}
		return violations;
	}

	/**
	 * Rules between a matrix and the YAML of its vertical, both loaded:
	 * <ul>
	 * <li>the {@code range} of an attribute and {@code parsers.bounds} of the vertical, when both are set, are
	 * equal: {@code range} is the plausible range, a different bound would filter the values twice, with two
	 * ranges;</li>
	 * <li>{@code icecatCategoryId} of the matrix is one of the {@code referentials.icecat[].categoryId} of the
	 * vertical, when both are set. A missing or negative id ({@code -1}) means no Icecat category.</li>
	 * <li>a vertical with {@code icecatCategoryRequired} has an Icecat category: without one, the rule would let
	 * every product found in Icecat out (GOU-3919).</li>
	 * </ul>
	 *
	 * @param matrix   the matrix of the vertical
	 * @param vertical the vertical, its YAML merged with the default config
	 * @return the violations, empty when they agree
	 */
	public static List<String> verticalViolations(AttributeMatrix matrix, VerticalConfig vertical) {
		List<String> violations = new ArrayList<>();
		for (MatrixAttribute attribute : matrix.getAttributes()) {
			MatrixRange range = attribute.getRange();
			NumericBoundsConfig bounds = vertical.getParsers() == null ? null
					: vertical.getParsers().boundsFor(attribute.getKey());
			if (range != null && bounds != null
					&& (!Objects.equals(range.min(), bounds.getMin()) || !Objects.equals(range.max(), bounds.getMax()))) {
				violations.add(attribute.getKey() + ": range [" + range.min() + ", " + range.max()
						+ "] of the matrix differs from parsers.bounds [" + bounds.getMin() + ", " + bounds.getMax()
						+ "] of the vertical " + vertical.getId() + " (the range prevails: remove or align the bounds)");
			}
		}
		Integer categoryId = matrix.getIcecatCategoryId();
		List<Integer> referentialIds = vertical.getReferentials().getIcecat().stream()
				.map(referential -> referential.getCategoryId()).filter(id -> id != null && id >= 0).toList();
		if (categoryId != null && categoryId >= 0 && !referentialIds.isEmpty() && !referentialIds.contains(categoryId)) {
			violations.add("icecatCategoryId " + categoryId + " of the matrix differs from referentials.icecat "
					+ referentialIds + " of the vertical " + vertical.getId());
		}
		if (vertical.isIcecatCategoryRequired() && (categoryId == null || categoryId < 0)) {
			violations.add("icecatCategoryRequired without an icecatCategoryId in the matrix of the vertical "
					+ vertical.getId());
		}
		return violations;
	}

	/**
	 * A variant axis (ADR 0031, section 2) belongs to a {@code VARIANT} attribute and declares its role; a primary axis
	 * declares its order, from 1.
	 */
	private static List<String> variantAxisViolations(String key, MatrixAttribute attribute) {
		VariantAxis axis = attribute.getVariantAxis();
		if (axis == null) {
			return List.of();
		}
		List<String> violations = new ArrayList<>();
		if (attribute.getScope() != AttributeScope.VARIANT) {
			violations.add(key + ": variantAxis on an attribute of scope " + attribute.getScope() + ", VARIANT only");
		}
		if (axis.role() == null) {
			violations.add(key + ": variantAxis without role");
		} else if (axis.role() == VariantAxis.Role.PRIMARY && (axis.order() == null || axis.order() < 1)) {
			violations.add(key + ": primary variantAxis without an order from 1");
		}
		return violations;
	}

	private static List<String> sourceViolations(String key, List<MatrixSource> sources, MatrixStatus status) {
		List<String> violations = new ArrayList<>();
		if (sources.isEmpty()) {
			violations.add(key + ": no source");
		}
		for (int i = 0; i < sources.size(); i++) {
			MatrixSource source = sources.get(i);
			SourceClass sourceClass;
			try {
				sourceClass = source.sourceClass();
			} catch (IllegalArgumentException e) {
				violations.add(key + ": " + e.getMessage());
				continue;
			}
			if (sourceClass.kind() == SourceKind.ANY) {
				if (status != MatrixStatus.LEGACY) {
					violations.add(key + ": ANY is only admitted in a legacy matrix");
				}
				if (i != sources.size() - 1) {
					violations.add(key + ": ANY must be the last source");
				}
			}
			if (source.getIcecatFeatureId() != null && sourceClass.kind() != SourceKind.ICECAT) {
				violations.add(key + ": icecatFeatureId on a " + sourceClass + " source");
			}
		}
		return violations;
	}

	/**
	 * Rules of a {@code governed} matrix (ADR 0024, section 4): a definition, a type, a unit when numeric, the uses,
	 * explicit sources each with a confidence, and {@code scoreMinConfidence} for a score use. A {@code HIGH}
	 * confidence cites its measurement in {@code evidence}; {@code VERIFIED} is for an official registry only.
	 *
	 * @param matrix a matrix
	 * @return the violations
	 */
	public static List<String> governedViolations(AttributeMatrix matrix) {
		List<String> violations = new ArrayList<>();
		for (MatrixAttribute attribute : matrix.getAttributes()) {
			String key = attribute.getKey();
			if (attribute.getDefinition().values().stream().allMatch(value -> value == null || value.isBlank())) {
				violations.add(key + ": no definition");
			}
			if (attribute.getType() == null) {
				violations.add(key + ": no type");
			}
			if (attribute.getType() == MatrixValueType.NUMERIC
					&& (attribute.getUnit() == null || attribute.getUnit().isBlank())) {
				violations.add(key + ": NUMERIC without unit");
			}
			if (attribute.getUses().isEmpty()) {
				violations.add(key + ": no uses");
			}
			if (attribute.getUses().contains(AttributeUse.SCORE) && attribute.getScoreMinConfidence() == null) {
				violations.add(key + ": SCORE use without scoreMinConfidence");
			}
			for (MatrixSource source : attribute.getSources()) {
				if (source.getConfidence() == null) {
					violations.add(key + ": source " + source.getSource() + " without confidence");
				}
				if (source.getConfidence() == SourceConfidence.HIGH
						&& (source.getEvidence() == null || source.getEvidence().isBlank())) {
					violations.add(key + ": HIGH confidence of " + source.getSource() + " without evidence");
				}
				if (source.getConfidence() == SourceConfidence.VERIFIED && !isOfficialRegistry(source)) {
					violations.add(key + ": VERIFIED confidence on " + source.getSource()
							+ ", which is not an official registry");
				}
			}
		}
		return violations;
	}

	private static boolean isOfficialRegistry(MatrixSource source) {
		try {
			SourceKind kind = source.sourceClass().kind();
			return kind == SourceKind.REGISTRY || kind == SourceKind.EPREL;
		} catch (IllegalArgumentException e) {
			return false;
		}
	}
}
