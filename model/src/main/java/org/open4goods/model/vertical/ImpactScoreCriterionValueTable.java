package org.open4goods.model.vertical;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

/**
 * A value table of an ImpactScore V2 criterion ({@code v2.criteriaValueTables.<criterion>}): the raw value of the
 * criterion is read from the table, by the value of another attribute, instead of the value declared for the
 * criterion itself. Example: the GWP of an air conditioner is the reference GWP of its refrigerant (R32 675), not
 * the GWP declared in EPREL (GOU-3096).
 *
 * <p>A source value missing from the table gives no value: the criterion is then not real, nothing is imputed.
 */
public class ImpactScoreCriterionValueTable {

	/** Key of the attribute whose value is looked up in {@link #values}, for example {@code REFRIGERANT_NAME}. */
	private String source;

	/**
	 * Raw value of the criterion by value of the source attribute. Keys are compared after the normalisation of
	 * {@link #normalise(String)}, then the {@code mappings} of the source attribute.
	 */
	private Map<String, Double> values = new LinkedHashMap<>();

	/**
	 * The normalised form of a source value or table key: trimmed, upper-cased, inner whitespace collapsed to one
	 * space, as the attribute aggregation writes the value before its {@code mappings}.
	 *
	 * @param value the value, may be {@code null}
	 * @return the normalised value, {@code null} for {@code null}
	 */
	public static String normalise(String value) {
		if (value == null) {
			return null;
		}
		return value.trim().replaceAll("\\s+", " ").toUpperCase(Locale.ROOT);
	}

	/**
	 * The raw value of the criterion for a value of the source attribute: the value is normalised, mapped by the
	 * source attribute's {@code mappings} ({@code R-32} gives {@code R32}, GOU-2999), then looked up among the
	 * normalised keys of {@link #values}.
	 *
	 * @param sourceValue    the indexed value of the source attribute, may be {@code null}
	 * @param sourceMappings the {@code mappings} of the source attribute, may be {@code null}
	 * @return the value, {@code null} when the source value is missing or not in the table
	 */
	public Double valueFor(String sourceValue, Map<String, String> sourceMappings) {
		String key = keyFor(sourceValue, sourceMappings);
		return key == null ? null : values.get(key);
	}

	/**
	 * The key of {@link #values} a value of the source attribute is read at, by the reading of
	 * {@link #valueFor(String, Map)}: what an API names the value with (GOU-5825).
	 *
	 * @param sourceValue    the indexed value of the source attribute, may be {@code null}
	 * @param sourceMappings the {@code mappings} of the source attribute, may be {@code null}
	 * @return the key as the table writes it, {@code null} when the source value is missing or not in the table
	 */
	public String keyFor(String sourceValue, Map<String, String> sourceMappings) {
		String key = normalise(sourceValue);
		if (key == null || key.isEmpty() || values == null) {
			return null;
		}
		if (sourceMappings != null && sourceMappings.containsKey(key)) {
			key = normalise(sourceMappings.get(key));
		}
		for (String candidate : values.keySet()) {
			if (key.equals(normalise(candidate))) {
				return candidate;
			}
		}
		return null;
	}

	public String getSource() {
		return source;
	}

	public void setSource(String source) {
		this.source = source;
	}

	public Map<String, Double> getValues() {
		return values;
	}

	public void setValues(Map<String, Double> values) {
		this.values = values;
	}
}
