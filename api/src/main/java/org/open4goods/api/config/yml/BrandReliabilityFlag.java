package org.open4goods.api.config.yml;

import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.verticals.ImpactScoreMethodology;
import org.open4goods.verticals.VerticalsConfigService;

/**
 * Flag of the {@code BRAND_RELIABILITY} criterion (GOU-4405).
 *
 * @param verticals      vertical ids of {@value #VERTICALS_PROPERTY}, where the batch sets the criterion; none by
 *                       default
 * @param excludedBrands own brands of Fnac Darty of {@value #EXCLUDED_BRANDS_PROPERTY}, never given a value
 */
public record BrandReliabilityFlag(Set<String> verticals, Set<String> excludedBrands) {

	/**
	 * Comma-separated vertical ids; blank or {@code none}: no vertical. Shared with front-api, which must receive the
	 * same value (GOU-4408).
	 */
	public static final String VERTICALS_PROPERTY = VerticalsConfigService.BRAND_CRITERIA_VERTICALS_PROPERTY;

	/** Comma-separated brand names, resolved through the brand referential synonyms. */
	public static final String EXCLUDED_BRANDS_PROPERTY = "impactscore.brand-reliability-excluded-brands";

	/** No vertical: the criterion is set nowhere. */
	public static final BrandReliabilityFlag DISABLED = new BrandReliabilityFlag(Set.of(), Set.of());

	public BrandReliabilityFlag {
		verticals = Set.copyOf(verticals);
		excludedBrands = Set.copyOf(excludedBrands);
	}

	/**
	 * @param verticals      value of {@value #VERTICALS_PROPERTY}, may be {@code null}
	 * @param excludedBrands value of {@value #EXCLUDED_BRANDS_PROPERTY}, may be {@code null}
	 * @param knownVertical  true for a vertical id that exists
	 * @return the flag
	 * @throws IllegalStateException when a listed vertical does not exist: the api does not start
	 */
	public static BrandReliabilityFlag parse(String verticals, String excludedBrands, Predicate<String> knownVertical) {
		Set<String> ids = ImpactScoreMethodology.parseBrandCriteriaVerticals(verticals);
		ids.stream().filter(knownVertical.negate()).findFirst().ifPresent(id -> {
			throw new IllegalStateException(VERTICALS_PROPERTY + ": " + id + " is not a vertical");
		});
		return new BrandReliabilityFlag(ids, new LinkedHashSet<>(split(excludedBrands)));
	}

	/**
	 * @param verticalId a vertical id, may be {@code null}
	 * @return true when the criterion is set in this vertical
	 */
	public boolean isActive(String verticalId) {
		return verticalId != null && verticals.contains(verticalId);
	}

	private static List<String> split(String raw) {
		if (StringUtils.isBlank(raw) || "none".equalsIgnoreCase(raw.trim())) {
			return List.of();
		}
		return Arrays.stream(raw.split(",")).map(String::trim).filter(StringUtils::isNotBlank).toList();
	}
}
