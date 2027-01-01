package org.open4goods.api.config.yml;

import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * Same product rule in one environment (ADR 0027, GOU-5502).
 *
 * @param enabledVerticals vertical ids of {@value SameProductGroups#ENABLED_VERTICALS_PROPERTY}, whose joined pages are
 *                         used whatever their YAML flag; none by default. front-api must receive the same value
 * @param corrections      human corrections of the rule
 * @param variantVerticals vertical ids of {@value VariantLines#ENABLED_VERTICALS_PROPERTY}, whose lines and exact
 *                         duplicates are used whatever their YAML flag {@code variants.enabled} (ADR 0031, section 7);
 *                         none by default. front-api must receive the same value
 * @param modelScoreVerticals vertical ids of {@value #MODEL_SCORE_VERTICALS_PROPERTY}, whose joined pages share one
 *                         ImpactScore in version 3 (GOU-5878), whatever the other lists; none by default. Read by the
 *                         api alone
 */
public record SameProductSettings(Set<String> enabledVerticals, SameProductCorrections corrections,
		Set<String> variantVerticals, Set<String> modelScoreVerticals) {

	/** Spring resource location of the corrections table; blank: no correction. */
	public static final String CORRECTIONS_LOCATION_PROPERTY = "same-product.corrections-location";

	/** Comma-separated verticals in ImpactScore version 3 whose pages of one model share one score. */
	public static final String MODEL_SCORE_VERTICALS_PROPERTY = "impactscore.score-by-model-verticals";

	/** The rule alone, without environment list nor correction. */
	public static final SameProductSettings DEFAULT = new SameProductSettings(Set.of(), SameProductCorrections.NONE);

	public SameProductSettings {
		enabledVerticals = Set.copyOf(enabledVerticals);
		variantVerticals = Set.copyOf(variantVerticals);
		modelScoreVerticals = Set.copyOf(modelScoreVerticals);
	}

	/**
	 * @param enabledVerticals vertical ids of {@value SameProductGroups#ENABLED_VERTICALS_PROPERTY}
	 * @param corrections      human corrections of the rule
	 * @param variantVerticals vertical ids of {@value VariantLines#ENABLED_VERTICALS_PROPERTY}
	 */
	public SameProductSettings(Set<String> enabledVerticals, SameProductCorrections corrections,
			Set<String> variantVerticals) {
		this(enabledVerticals, corrections, variantVerticals, Set.of());
	}

	/**
	 * @param enabledVerticals vertical ids of {@value SameProductGroups#ENABLED_VERTICALS_PROPERTY}
	 * @param corrections      human corrections of the rule
	 */
	public SameProductSettings(Set<String> enabledVerticals, SameProductCorrections corrections) {
		this(enabledVerticals, corrections, Set.of());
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
		return of(enabledVerticals, corrections, Set.of(), knownVertical);
	}

	/**
	 * @param enabledVerticals value of {@value SameProductGroups#ENABLED_VERTICALS_PROPERTY}
	 * @param corrections      human corrections of the rule
	 * @param variantVerticals value of {@value VariantLines#ENABLED_VERTICALS_PROPERTY}
	 * @param knownVertical    true for a vertical id that exists
	 * @return the settings
	 * @throws IllegalStateException when a listed vertical does not exist: the api does not start
	 */
	public static SameProductSettings of(Set<String> enabledVerticals, SameProductCorrections corrections,
			Set<String> variantVerticals, Predicate<String> knownVertical) {
		requireKnown(SameProductGroups.ENABLED_VERTICALS_PROPERTY, enabledVerticals, knownVertical);
		requireKnown(VariantLines.ENABLED_VERTICALS_PROPERTY, variantVerticals, knownVertical);
		return new SameProductSettings(enabledVerticals, corrections, variantVerticals);
	}

	/**
	 * These settings with the verticals scored by model.
	 *
	 * @param verticals value of {@value #MODEL_SCORE_VERTICALS_PROPERTY}
	 * @param byId      the vertical of an id, {@code null} when it does not exist
	 * @return the settings
	 * @throws IllegalStateException when a listed vertical does not exist, is not judged by the same product rule
	 *                               (laptops, a vertical with variants), or has criteria that may not apply to a
	 *                               product: readers tell it from each page alone, and two pages of one model could
	 *                               then count different criteria. The api does not start
	 */
	public SameProductSettings withModelScores(Set<String> verticals, Function<String, VerticalConfig> byId) {
		requireKnown(MODEL_SCORE_VERTICALS_PROPERTY, verticals, id -> byId.apply(id) != null);
		for (String id : verticals) {
			VerticalConfig vertical = byId.apply(id);
			if (!SameProductGroups.isConcerned(vertical) || VariantLines.isConcerned(vertical)) {
				throw new IllegalStateException(MODEL_SCORE_VERTICALS_PROPERTY + ": the same product rule does not judge "
						+ id);
			}
			ImpactScoreConfig config = vertical.getImpactScoreConfig();
			if (config != null && config.getV3() != null && config.getV3().getNotApplicable() != null
					&& !config.getV3().getNotApplicable().isEmpty()) {
				throw new IllegalStateException(MODEL_SCORE_VERTICALS_PROPERTY + ": " + id
						+ " has a v3.notApplicable rule, which is read on each page alone");
			}
		}
		return new SameProductSettings(enabledVerticals, corrections, variantVerticals, verticals);
	}

	/**
	 * Whether the pages of one model share one ImpactScore in a vertical.
	 *
	 * @param vertical the vertical
	 * @return {@code true} for a listed vertical in version 3; a listed vertical back in version 2 is scored page by page
	 */
	public boolean isScoredByModel(VerticalConfig vertical) {
		return modelScoreVerticals.contains(vertical.getId()) && vertical.getImpactScoreConfig() != null
				&& vertical.getImpactScoreConfig().isV3Active();
	}

	private static void requireKnown(String property, Set<String> verticals, Predicate<String> knownVertical) {
		verticals.stream().filter(knownVertical.negate()).findFirst().ifPresent(id -> {
			throw new IllegalStateException(property + ": " + id + " is not a vertical");
		});
	}
}
