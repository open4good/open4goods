package org.open4goods.model.product;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.math.NumberUtils;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.matrix.AttributeScope;
import org.open4goods.model.vertical.matrix.SourceConfidence;
import org.open4goods.model.vertical.matrix.SourceKind;

/**
 * Values that a joined page shows for the attributes it lacks (ADR 0027, section 5): chosen by the batch
 * ({@link #of}), read through {@link #shown}. They are never written in {@code attributes.indexed}: scores, exclusion
 * causes, filters and open data do not see them.
 */
public final class TwinAttributes {

	private TwinAttributes() {
	}

	/**
	 * Values that a page takes from its twins. For each attribute that the matrix declares common to the model
	 * ({@link AttributeScope#MODEL}) and that the page lacks, the value of the best ranked source wins, then of the
	 * highest confidence. Twins that disagree at the same rank and confidence give nothing. A value without provenance
	 * is not a candidate, since the page shows where a value comes from.
	 *
	 * @param page       a page of the group
	 * @param group      the pages of the group, {@code page} included
	 * @param attributes attributes of the vertical, compiled from its matrix, may be {@code null}
	 * @return the values by attribute key, in matrix order; {@code null} without any
	 */
	public static Map<String, TwinAttribute> of(Product page, List<Product> group, AttributesConfig attributes) {
		if (attributes == null || attributes.getConfigs() == null) {
			return null;
		}
		Map<String, TwinAttribute> values = new LinkedHashMap<>();
		for (AttributeConfig attribute : attributes.getConfigs()) {
			String key = attribute.getKey();
			// Without governance, nothing says that the attribute is common to the model
			if (attribute.getGovernance() == null || attribute.getGovernance().scope() != AttributeScope.MODEL
					|| ownValue(page, key) != null) {
				continue;
			}
			TwinAttribute chosen = choose(group.stream()
					.filter(twin -> !Objects.equals(twin.getId(), page.getId()))
					.map(twin -> candidate(twin, key)).filter(Objects::nonNull).toList(), attribute);
			if (chosen != null) {
				values.put(key, chosen);
			}
		}
		return values.isEmpty() ? null : values;
	}

	/**
	 * Stored values that the page may show now. Left out: every value once the page has changed vertical, a value whose
	 * page is not among the joined ones, and an attribute for which the page got a value of its own since the batch. The
	 * value of the page always wins, whatever its confidence, its sources and their conflicts; a raw value that the
	 * matrix refused is not a value.
	 *
	 * @param page a page
	 * @return the values by attribute key, empty without any
	 */
	public static Map<String, TwinAttribute> shown(Product page) {
		ProductModelGroup group = page.getModelGroup();
		if (group == null || group.getTwinAttributes() == null || group.getGtins() == null
				|| !Objects.equals(page.getVertical(), group.getVertical())) {
			return Map.of();
		}
		Map<String, TwinAttribute> shown = new LinkedHashMap<>();
		group.getTwinAttributes().forEach((key, value) -> {
			if (group.getGtins().contains(value.gtin()) && ownValue(page, key) == null) {
				shown.put(key, value);
			}
		});
		return shown;
	}

	private static TwinAttribute choose(List<TwinAttribute> candidates, AttributeConfig attribute) {
		Comparator<TwinAttribute> trust = trust(attribute);
		TwinAttribute best = candidates.stream().min(trust.thenComparing(TwinAttribute::gtin)).orElse(null);
		return candidates.stream().filter(other -> trust.compare(best, other) == 0)
				.map(other -> comparable(other.value(), attribute)).distinct().count() > 1 ? null : best;
	}

	/**
	 * Order of the sources in the matrix, then declared confidence. A value read from the titles or derived comes after
	 * every other one whatever its rank. On one page, a derivation may instead replace a merchant or Icecat value
	 * ({@code overridesSources} and {@code overridesSourceClasses} of {@code LOADING_TYPE} and
	 * {@code OVEN_INSTALLATION_TYPE}): not between twins, since the provenance does not say whether a derived value had
	 * the signals to do so.
	 */
	private static Comparator<TwinAttribute> trust(AttributeConfig attribute) {
		return Comparator.<TwinAttribute, Boolean>comparing(candidate -> isFallback(candidate.provenance().sourceClass()))
				.thenComparing(candidate -> SourcableAttribute.trustedSourcePriority(candidate.provenance().datasource(),
						attribute.getPreferredSources()))
				.thenComparing(candidate -> candidate.provenance().confidence(),
						Comparator.nullsLast(Comparator.<SourceConfidence>naturalOrder()));
	}

	/**
	 * Whether a value was read from the titles or derived, so that it comes after the one of any other source.
	 *
	 * @param sourceClass {@link org.open4goods.model.attribute.ValueProvenance#sourceClass()}, may be {@code null}
	 * @return {@code true} for {@link SourceKind#TITLE_RULES} and {@link SourceKind#COMPUTED}
	 */
	public static boolean isFallback(String sourceClass) {
		return SourceKind.TITLE_RULES.name().equals(sourceClass) || SourceKind.COMPUTED.name().equals(sourceClass);
	}

	/** Two twins agree on {@code 1400}, {@code 1400.0} and {@code 1400 tr/min}, on {@code 59,5} and {@code 59.5}. */
	private static String comparable(String value, AttributeConfig attribute) {
		String text = StringUtils.normalizeSpace(value).toLowerCase(Locale.ROOT);
		return Stream.concat(Stream.of(""), Stream.of(attribute.getUnit(), attribute.getSuffix())
				.filter(Objects::nonNull).map(Localisable::values).flatMap(units -> units.stream())
				.filter(Objects::nonNull).map(unit -> unit.trim().toLowerCase(Locale.ROOT)))
				.filter(text::endsWith)
				.map(unit -> StringUtils.removeEnd(text, unit).trim().replace(',', '.'))
				.filter(NumberUtils::isParsable)
				.map(number -> new BigDecimal(number).stripTrailingZeros().toPlainString())
				.findFirst().orElse(text);
	}

	private static TwinAttribute candidate(Product twin, String key) {
		IndexedAttribute attribute = ownValue(twin, key);
		return attribute == null || attribute.getProvenance() == null ? null
				: new TwinAttribute(twin.gtin(), attribute.getValue(), attribute.getNumericValue(),
						attribute.getProvenance());
	}

	private static IndexedAttribute ownValue(Product page, String key) {
		if (page.getAttributes() == null || page.getAttributes().getIndexed() == null) {
			return null;
		}
		IndexedAttribute attribute = page.getAttributes().getIndexed().get(key);
		return attribute == null || StringUtils.isBlank(attribute.getValue()) ? null : attribute;
	}
}
