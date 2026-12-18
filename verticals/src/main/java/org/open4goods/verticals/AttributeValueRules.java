package org.open4goods.verticals;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.SubsetCriteria;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.VerticalSubset;

/**
 * Rules of the neutral value codes of the attribute catalogue (ADR 0025 &#167;10). The labels of a code live in the
 * {@code values} block of {@code attributes/<KEY>.yml}; every place that names a canonical value (the targets of
 * {@code mappings}, the keys of {@code numericMapping}, the {@code value} and {@code overrides} of the derivations
 * ({@code NC} aside), {@code allowedValues} of the
 * governed matrix, the criteria of subsets and sub-categories) names a code of that block.
 * {@code VerticalYamlValidationTest} checks every vertical of the repository against them. A numeric attribute is left
 * out: its values are numbers, already neutral ({@code DIAGONALE_POUCES} 55, GOU-4417).
 */
public final class AttributeValueRules {

	/**
	 * Form of a code: upper case English, digits and underscores, no space, accent nor apostrophe. A {@code +} is
	 * admitted for the energy classes of the EU label, technical tokens kept unchanged ({@code A+++}, GOU-4417).
	 */
	public static final Pattern CODE = Pattern.compile("^[A-Z0-9_+]+$");

	/** Languages every code is labelled in, French and German first. */
	public static final List<String> LABEL_LANGUAGES = List.of("fr", "de");

	/**
	 * Mapping target that rejects a raw value: an empty placeholder that the aggregation drops, never indexed, so not a
	 * code ({@code DISPOSITIF_DE_SECURITE}, GOU-4417). An empty target cannot be used, the loader drops it.
	 */
	static final String REJECTED_TARGET = "NC";

	private static final String INDEXED_PREFIX = "attributes.indexed.";

	private static final String VALUE_SUFFIX = ".value";

	private AttributeValueRules() {
	}

	/**
	 * Rules of the attributes that declare {@code values}: each code has the form {@link #CODE} and a label in each
	 * of {@link #LABEL_LANGUAGES}, and each canonical value the vertical names for that attribute is one of its codes.
	 * An attribute without {@code values} is left to {@link #unlabelledAttributes(VerticalConfig)}.
	 *
	 * @param vertical a vertical, its matrix compiled with the catalogue
	 * @return the violations, empty when the codes are consistent
	 */
	public static List<String> violations(VerticalConfig vertical) {
		List<String> violations = new ArrayList<>();
		for (AttributeConfig attribute : vertical.getAttributesConfig().getConfigs()) {
			Map<String, Localisable<String, String>> values = attribute.getValues();
			if (values.isEmpty() || isNumeric(attribute)) {
				continue;
			}
			String key = attribute.getKey();
			values.forEach((code, labels) -> {
				if (!CODE.matcher(code).matches()) {
					violations.add(key + ": code '" + code + "' does not match " + CODE.pattern());
				}
				for (String language : LABEL_LANGUAGES) {
					if (labels == null || StringUtils.isBlank(labels.get(language))) {
						violations.add(key + ": code " + code + " has no " + language + " label");
					}
				}
			});
			for (String value : namedValues(vertical, attribute)) {
				if (!values.containsKey(value)) {
					violations.add(key + ": value '" + value + "' of " + vertical.getId()
							+ " has no entry in values of attributes/" + key + ".yml");
				}
			}
		}
		return violations;
	}

	/**
	 * Attributes for which the vertical names a canonical value (criterion, admitted value, mapping target) while
	 * their catalogue entry declares no {@code values}: their values are not codes yet.
	 *
	 * @param vertical a vertical, its matrix compiled with the catalogue
	 * @return the keys of these attributes, in the order of the matrix
	 */
	public static Set<String> unlabelledAttributes(VerticalConfig vertical) {
		Set<String> keys = new LinkedHashSet<>();
		for (AttributeConfig attribute : vertical.getAttributesConfig().getConfigs()) {
			if (attribute.getValues().isEmpty() && !isNumeric(attribute) && !namedValues(vertical, attribute).isEmpty()) {
				keys.add(attribute.getKey());
			}
		}
		return keys;
	}

	private static boolean isNumeric(AttributeConfig attribute) {
		return AttributeType.NUMERIC.equals(attribute.getFilteringType());
	}

	/**
	 * Canonical values of an attribute named by the catalogue, the matrix and the vertical.
	 */
	static Set<String> namedValues(VerticalConfig vertical, AttributeConfig attribute) {
		Set<String> named = new LinkedHashSet<>();
		attribute.getMappings().values().stream().filter(StringUtils::isNotBlank)
				.filter(target -> !REJECTED_TARGET.equals(target)).forEach(named::add);
		named.addAll(attribute.getNumericMapping().keySet());
		attribute.valueDerivationEntries().stream().map(derivation -> derivation.value())
				.filter(StringUtils::isNotBlank).filter(value -> !REJECTED_TARGET.equals(value)).forEach(named::add);
		attribute.valueDerivationEntries().forEach(derivation -> named.addAll(derivation.overrides()));
		if (attribute.getGovernance() != null) {
			named.addAll(attribute.getGovernance().allowedValues());
		}
		String field = INDEXED_PREFIX + attribute.getKey() + VALUE_SUFFIX;
		for (SubsetCriteria criteria : criterias(vertical)) {
			if (field.equals(criteria.getField()) && StringUtils.isNotBlank(criteria.getValue())) {
				named.add(criteria.getValue());
			}
		}
		return named;
	}

	private static List<SubsetCriteria> criterias(VerticalConfig vertical) {
		List<SubsetCriteria> criterias = new ArrayList<>();
		addSubsets(criterias, vertical.getSubsets());
		if (vertical.getNudgeToolConfig() != null) {
			addSubsets(criterias, vertical.getNudgeToolConfig().getSubsets());
		}
		if (vertical.getSubCategories() != null) {
			for (VerticalSubCategory subCategory : vertical.getSubCategories()) {
				if (subCategory.getActivatedFilters() != null) {
					criterias.addAll(subCategory.getActivatedFilters());
				}
			}
		}
		return criterias;
	}

	private static void addSubsets(List<SubsetCriteria> criterias, List<VerticalSubset> subsets) {
		if (subsets == null) {
			return;
		}
		for (VerticalSubset subset : subsets) {
			if (subset.getCriterias() != null) {
				criterias.addAll(subset.getCriterias());
			}
		}
	}
}
