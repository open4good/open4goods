package org.open4goods.model.product;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.DoublePredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;

/**
 * What proves or contradicts that two pages are the same product (ADR 0027, section 1): the base model cited by an
 * offer title, the measures read in the titles, and the energy label values between two different EPREL numbers. A
 * shared EPREL number proves nothing, since it is often found through the model name.
 */
final class SameProductProof {

	/** Last characters of the base model that a title may leave out. */
	private static final int MISSING_CHARACTERS = 3;

	/** Characters of the base model that a title always keeps. A shorter base model is never cited. */
	private static final int KEPT_CHARACTERS = 5;

	private static final Pattern NO_BREAK_SPACE = Pattern.compile("[\\u00A0\\u202F]");

	/**
	 * Measures read in the titles, with the gap from which two values are two products: the titles round the values, so
	 * a small gap says nothing.
	 */
	private enum Measure {
		INCHES("(?<![\\d.,])(\\d{2,3}(?:[.,]\\d+)?)\\s*(?:POUCES?\\b|PO\\b|INCH(?:ES)?\\b|ZOLL\\b|\"|''|\u201D|\u2033)",
				value -> value >= 19 && value <= 120, 0.05, 0),
		LITRES("(?<![\\d.,])(\\d{2,3}(?:[.,]\\d+)?)\\s*(?:L|LITRES?|LITERS?)\\b", value -> true, 0.05, 0),
		KILOGRAMS("(?<![\\d.,])(\\d{1,2}(?:[.,]\\d+)?)\\s*KG\\b", value -> true, 0, 0.5),
		PLACE_SETTINGS("(?<![\\d.,])(\\d{1,2})\\s*(?:COUVERTS?|CVTS|(?:MASS)?GEDECKE)\\b", value -> true, 0.05, 0);

		private final Pattern pattern;
		private final DoublePredicate plausible;
		private final double relativeGap;
		private final double absoluteGap;

		Measure(String pattern, DoublePredicate plausible, double relativeGap, double absoluteGap) {
			this.pattern = Pattern.compile(pattern);
			this.plausible = plausible;
			this.relativeGap = relativeGap;
			this.absoluteGap = absoluteGap;
		}

		private Set<Double> read(String upperTitle) {
			Set<Double> values = new TreeSet<>();
			Matcher matcher = pattern.matcher(upperTitle);
			while (matcher.find()) {
				double value = Double.parseDouble(matcher.group(1).replace(',', '.'));
				if (plausible.test(value)) {
					values.add(value);
				}
			}
			return values;
		}

		private boolean differ(double value, double other) {
			return Math.abs(value - other) > Math.max(absoluteGap, relativeGap * Math.max(value, other));
		}
	}

	/**
	 * What the proof reads of a page, independent of the order of its offers.
	 *
	 * @param product     the page
	 * @param citingTitle first title, in alphabetical order, that cites the base model; {@code null} when none does
	 * @param measures    per measure, the values of the titles with their number of titles
	 * @param eprel       EPREL registration number, {@code null} when unknown
	 * @param labels      label values declared by the vertical that the page has, per attribute key
	 */
	record Page(Product product, String citingTitle, Map<Measure, Map<Double, Integer>> measures, String eprel,
			Map<String, IndexedAttribute> labels) {
	}

	private SameProductProof() {
	}

	/**
	 * Read a page.
	 *
	 * @param product         the page
	 * @param baseModel       base model of the candidate key
	 * @param labelAttributes label attribute keys declared by the vertical
	 * @return what the proof needs of it
	 */
	static Page read(Product product, String baseModel, Collection<String> labelAttributes) {
		List<String> titles = product.getOfferNames() == null ? List.of()
				: product.getOfferNames().stream().filter(StringUtils::isNotBlank).sorted().toList();
		Map<Measure, Map<Double, Integer>> measures = new EnumMap<>(Measure.class);
		for (String title : titles) {
			String upper = NO_BREAK_SPACE.matcher(title).replaceAll(" ").toUpperCase(Locale.ROOT);
			for (Measure measure : Measure.values()) {
				measure.read(upper).forEach(value -> measures.computeIfAbsent(measure, m -> new TreeMap<>())
						.merge(value, 1, Integer::sum));
			}
		}
		Map<String, IndexedAttribute> labels = new LinkedHashMap<>();
		if (product.getAttributes() != null && product.getAttributes().getIndexed() != null) {
			for (String key : labelAttributes) {
				IndexedAttribute attribute = product.getAttributes().getIndexed().get(key);
				if (attribute != null && StringUtils.isNotBlank(attribute.getValue())) {
					labels.put(key, attribute);
				}
			}
		}
		return new Page(product, titles.stream().filter(title -> cites(title, baseModel)).findFirst().orElse(null),
				measures, product.getExternalIds() == null ? null
						: StringUtils.trimToNull(product.getExternalIds().getEprel()),
				labels);
	}

	/**
	 * Whether a title cites the base model, comparing letters and digits only. The last characters may be
	 * <em>missing</em>, not different: a shortened model only counts when the title goes on with something else than a
	 * letter or a digit, so that the next model of the range does not prove this one.
	 *
	 * @param title     offer title
	 * @param baseModel base model, letters and digits only
	 * @return {@code true} when the model is cited
	 */
	static boolean cites(String title, String baseModel) {
		if (title == null || baseModel == null || baseModel.length() < KEPT_CHARACTERS) {
			return false;
		}
		String raw = Normalizer.normalize(title, Normalizer.Form.NFD).toUpperCase(Locale.ROOT);
		StringBuilder kept = new StringBuilder(raw.length());
		// Positions in kept after which a word of the title ends
		Set<Integer> wordEnds = new TreeSet<>();
		for (int i = 0; i < raw.length(); i++) {
			char character = raw.charAt(i);
			if (character >= 'A' && character <= 'Z' || character >= '0' && character <= '9') {
				kept.append(character);
			} else if (Character.getType(character) != Character.NON_SPACING_MARK) {
				wordEnds.add(kept.length());
			}
		}
		wordEnds.add(kept.length());
		if (kept.indexOf(baseModel) >= 0) {
			return true;
		}
		int shortest = Math.max(KEPT_CHARACTERS, baseModel.length() - MISSING_CHARACTERS);
		for (int length = baseModel.length() - 1; length >= shortest; length--) {
			String shortened = baseModel.substring(0, length);
			for (int at = kept.indexOf(shortened); at >= 0; at = kept.indexOf(shortened, at + 1)) {
				if (wordEnds.contains(at + length)) {
					return true;
				}
			}
		}
		return false;
	}

	/**
	 * What contradicts that two pages are the same product.
	 *
	 * @param page  the page judged
	 * @param other a page already joined
	 * @return the contradictions, empty when nothing separates the pages
	 */
	static List<Evidence> contradictions(Page page, Page other) {
		List<Evidence> evidence = new ArrayList<>();
		String otherGtin = other.product().gtin();
		page.measures().forEach((measure, values) -> {
			Map<Double, Integer> otherValues = other.measures().get(measure);
			if (otherValues == null || !Collections.disjoint(values.keySet(), otherValues.keySet())) {
				return;
			}
			double value = mostFrequent(values);
			double otherValue = mostFrequent(otherValues);
			if (measure.differ(value, otherValue)) {
				evidence.add(new Evidence(EvidenceKind.MEASURE, measure.name(), String.valueOf(value),
						String.valueOf(otherValue), otherGtin));
			}
		});
		if (page.eprel() != null && other.eprel() != null && !page.eprel().equals(other.eprel())) {
			page.labels().forEach((key, label) -> {
				IndexedAttribute otherLabel = other.labels().get(key);
				if (otherLabel != null && !sameValue(label, otherLabel)) {
					evidence.add(new Evidence(EvidenceKind.LABEL, key, label.getValue(), otherLabel.getValue(),
							otherGtin));
				}
			});
		}
		return evidence;
	}

	/** Value of the most titles, the smallest on a tie. */
	private static double mostFrequent(Map<Double, Integer> values) {
		return values.entrySet().stream()
				.min(Map.Entry.<Double, Integer>comparingByValue(Comparator.reverseOrder())
						.thenComparing(Map.Entry.comparingByKey()))
				.orElseThrow().getKey();
	}

	private static boolean sameValue(IndexedAttribute label, IndexedAttribute other) {
		if (label.getNumericValue() != null && other.getNumericValue() != null) {
			return Objects.equals(label.getNumericValue(), other.getNumericValue());
		}
		return label.getValue().trim().equalsIgnoreCase(other.getValue().trim());
	}
}
