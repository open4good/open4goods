package org.open4goods.api.config.yml;

import java.util.Set;
import java.util.function.Predicate;

import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.SameProductGroups;

/**
 * Same product rule in one environment (ADR 0027, GOU-5502).
 *
 * @param enabledVerticals vertical ids of {@value SameProductGroups#ENABLED_VERTICALS_PROPERTY}, whose joined pages are
 *                         used whatever their YAML flag; none by default. front-api must receive the same value
 * @param corrections      human corrections of the rule
 */
public record SameProductSettings(Set<String> enabledVerticals, SameProductCorrections corrections) {

	/** Spring resource location of the corrections table; blank: no correction. */
	public static final String CORRECTIONS_LOCATION_PROPERTY = "same-product.corrections-location";

	/** The rule alone, without environment list nor correction. */
	public static final SameProductSettings DEFAULT = new SameProductSettings(Set.of(), SameProductCorrections.NONE);

	public SameProductSettings {
		enabledVerticals = Set.copyOf(enabledVerticals);
	}

	/**
	 * @param enabledVerticals value of {@value SameProductGroups#ENABLED_VERTICALS_PROPERTY}
	 * @param corrections      human corrections of the rule
	 * @param knownVertical    true for a vertical id that exists
	 * @return the settings
	 * @throws IllegalStateException when a listed vertical does not exist: the api does not start
	 */
	public static SameProductSettings of(Set<String> enabledVerticals, SameProductCorrections corrections,
			Predicate<String> knownVertical) {
		enabledVerticals.stream().filter(knownVertical.negate()).findFirst().ifPresent(id -> {
			throw new IllegalStateException(
					SameProductGroups.ENABLED_VERTICALS_PROPERTY + ": " + id + " is not a vertical");
		});
		return new SameProductSettings(enabledVerticals, corrections);
	}
}
