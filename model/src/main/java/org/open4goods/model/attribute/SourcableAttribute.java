package org.open4goods.model.attribute;

import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

/**
 * Base class for attributes that track multiple sourced values.
 */
public abstract class SourcableAttribute {

	private static final List<String> DEFAULT_TRUSTED_SOURCE_PRIORITY = List.of("eprel", "icecat.biz");

	/**
	 * Entry of an explicit trusted order that stands for every datasource the order does not name, a missing name
	 * included: written where a governed matrix lists {@code MERCHANT}, so that {@code [MERCHANT, ICECAT]} compiles
	 * to {@code ["*", "icecat.biz"]} and the merchants outrank Icecat (ADR 0024).
	 */
	public static final String OTHER_SOURCES = "*";

	protected Set<SourcedAttribute> source = new HashSet<>();

	public boolean hasConflicts() {
		return distinctValues() > 1;
	}

	/**
	 * Returns the most reliable value based on datasource priority, vote count and
	 * lexical order. Values are normalized (trimmed, whitespace condensed and
	 * lowercased) before counting so that variations such as "Noir" and "noir" are
	 * considered equivalent. Tie-breaking is deterministic: datasource priority
	 * wins first, then highest vote count, then lexical order of the normalized
	 * value.
	 *
	 * @return the elected value, or {@code null} when no source provided a
	 *         non-blank value
	 */
	public String bestValue() {
		return bestValue(DEFAULT_TRUSTED_SOURCE_PRIORITY);
	}

	/**
	 * Same election as {@link #bestValue()}, with an explicit ordered list of trusted datasources.
	 * Callers without the attribute configuration (for instance {@code Product.removeDatasourceData}
	 * and {@code ProductAttribute}) use {@link #bestValue()} and so keep the
	 * default order.
	 *
	 * @param priority ordered datasource names, most trusted first; {@code null} or empty falls back to the default
	 * @return the elected value, or {@code null} when no source provided a non-blank value
	 */
	public String bestValue(List<String> priority) {

		if (source.isEmpty()) {
			return null;
		}

		Map<String, ValueStats> valueCounter = new HashMap<>();

		for (SourcedAttribute sourcedAttribute : source) {
			String valueToUse = sourcedAttribute.getCleanedValue() != null ? sourcedAttribute.getCleanedValue() : sourcedAttribute.getValue();
			if (StringUtils.isBlank(valueToUse)) {
				continue;
			}

			String normalizedValue = normalizeValue(valueToUse);
			int priorityIndex = trustedSourcePriority(sourcedAttribute.getDataSourcename(), priority);

			valueCounter.computeIfAbsent(normalizedValue, ignored -> new ValueStats()).accept(priorityIndex, valueToUse);
		}

		if (valueCounter.isEmpty()) {
			return null;
		}

		Comparator<Map.Entry<String, ValueStats>> comparator = Comparator.<Map.Entry<String, ValueStats>>comparingInt(entry -> entry.getValue().bestPriority).thenComparing(entry -> entry.getValue().count, Comparator.reverseOrder()).thenComparing(Map.Entry::getKey);

		return valueCounter.entrySet().stream().min(comparator).map(entry -> entry.getValue().bestOriginalValue).orElse(null);
	}

	/**
	 * Return the number of distinct values
	 *
	 * @return
	 */
	public long ponderedvalues() {
		return source.stream().map(e -> e.getCleanedValue() != null ? e.getCleanedValue() : e.getValue()).distinct().count();
	}

	/**
	 * Number of sources for this attribute
	 *
	 * @return
	 */
	public int sourcesCount() {
		return source.size();
	}

	/**
	 * The number of different values for this item
	 *
	 * @return
	 */
	public long distinctValues() {
		return source.stream().map(e -> e.getCleanedValue() != null ? e.getCleanedValue() : e.getValue()).distinct().count();
	}

	/**
	 * For UI, a String representation of all providers names
	 *
	 * @return
	 */
	public String providersToString() {
		return StringUtils.join(source.stream().map(e -> e.getDataSourcename()).toArray(), ", ");
	}

	/**
	 * For UI, a String representation of all providers names and values
	 *
	 * @return
	 */
	public String sourcesToString() {
		return StringUtils.join(source.stream().map(e -> e.getDataSourcename() + ":" + e.getValue()).toArray(), ", ");

	}

	public Set<SourcedAttribute> getSource() {
		return source;
	}

	public void setSource(Set<SourcedAttribute> source) {
		this.source = source;
	}



	/**
	 * Rank of a datasource in the legacy trusted-source order, lowest first.
	 *
	 * <p>This is the single legacy ranking used to elect between conflicting
	 * contributions. Parsers electing a value across sources use it so that one
	 * product does not end up with two different notions of which source wins.
	 *
	 * @param datasource contributing datasource name, possibly {@code null}
	 * @return its index in the trusted order, or {@link Integer#MAX_VALUE} when the
	 *         datasource is unknown or absent
	 */
	public static int trustedSourcePriority(String datasource) {
		return trustedSourcePriority(datasource, DEFAULT_TRUSTED_SOURCE_PRIORITY);
	}

	/**
	 * Rank of a datasource in an explicit trusted order, lowest first.
	 *
	 * @param datasource contributing datasource name, possibly {@code null}
	 * @param priority   ordered datasource names, most trusted first; {@code null} or empty falls back to the default;
	 *                   {@link #OTHER_SOURCES} gives its rank to every datasource the order does not name
	 * @return its index in the order, else the index of {@link #OTHER_SOURCES} (a missing name included, classed as a
	 *         merchant), else {@link Integer#MAX_VALUE} (the datasource is unknown or absent)
	 */
	public static int trustedSourcePriority(String datasource, List<String> priority) {
		List<String> order = (priority == null || priority.isEmpty()) ? DEFAULT_TRUSTED_SOURCE_PRIORITY : priority;
		if (datasource == null) {
			int others = order.indexOf(OTHER_SOURCES);
			return others < 0 ? Integer.MAX_VALUE : others;
		}
		Optional<Integer> index = java.util.stream.IntStream.range(0, order.size()).filter(i -> datasource.equalsIgnoreCase(order.get(i))).boxed().findFirst();
		if (index.isPresent()) {
			return index.get();
		}
		int others = order.indexOf(OTHER_SOURCES);
		return others < 0 ? Integer.MAX_VALUE : others;
	}

	/**
	 * The datasources that provided the given value, compared as {@link #bestValue()} does (trimmed, whitespace
	 * condensed, lowercased). Used to record the source of the value an attribute score was computed from.
	 *
	 * @param value the retained value
	 * @return the distinct datasource names, sorted; empty when the value is blank or no source holds it
	 */
	public List<String> sourcesOfValue(String value) {
		if (StringUtils.isBlank(value)) {
			return List.of();
		}
		String expected = normalizeValue(value);
		return source.stream().filter(s -> s.getDataSourcename() != null).filter(s -> {
			String candidate = s.getCleanedValue() != null ? s.getCleanedValue() : s.getValue();
			return StringUtils.isNotBlank(candidate) && normalizeValue(candidate).equals(expected);
		}).map(SourcedAttribute::getDataSourcename).distinct().sorted().toList();
	}

	private String normalizeValue(String value) {
		return StringUtils.normalizeSpace(value).trim().toLowerCase(Locale.ROOT);
	}

	private static final class ValueStats {
		private int count = 0;
		private int bestPriority = Integer.MAX_VALUE;
		private String bestOriginalValue = null;

		private void accept(int priority, String originalValue) {
			count++;
			String cleanedOriginal = StringUtils.normalizeSpace(originalValue);
			if (bestOriginalValue == null || priority < bestPriority || (priority == bestPriority && cleanedOriginal.compareTo(bestOriginalValue) < 0)) {
				bestPriority = priority;
				bestOriginalValue = cleanedOriginal;
			}
		}
	}
}
