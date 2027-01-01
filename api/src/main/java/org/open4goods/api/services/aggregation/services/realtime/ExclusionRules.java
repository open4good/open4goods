package org.open4goods.api.services.aggregation.services.realtime;

import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreCoverage;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductBundles;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * Pure rule deciding whether a product is excluded from the catalogue scoring.
 *
 * <p>Brand and model are always required. The EPREL association is required only when the vertical's
 * {@link ImpactScoreConfig#isEprelRequired()} says so (always {@code true} in V1). When it is not, a product without
 * EPREL data stays only if its coverage C, read from its attributes by {@link ImpactScoreCoverage}, reaches the
 * threshold of the vertical: entry only when the product can be rated (GOU-2165). A product whose EPREL category is
 * one of {@link ImpactScoreConfig#excludedEprelCategories()} is excluded, in V1 as in V2: a scope rule of the
 * vertical (GOU-3490). So is a product whose model is one of {@link ImpactScoreConfig#excludedModels()}: the hotel
 * televisions, which EPREL files as ordinary ones (GOU-5744). A vertical without EPREL label declares
 * {@code eprelRequired: false} in its YAML
 * ({@link VerticalConfig#getEprelRequired()}), read even without ImpactScore configuration; without ImpactScore
 * criterion no coverage is checked either (GOU-4202, laptops). A vertical declaring {@code lowCoverageExclusion: false}
 * ({@link VerticalConfig#getLowCoverageExclusion()}) lifts the coverage rule: its products without EPREL data stay,
 * not rated by the batch below the thresholds (for a hidden vertical, GOU-4532). A vertical declaring
 * {@link VerticalConfig#getBundleExclusionTerms()} excludes the bundles (oven with a hob or a hood, GOU-5910): their
 * price covers several appliances while their rating is the one of the oven. The rule holds whatever the EPREL group,
 * unlike {@code excludingPatternsFromTitles}, and needs strictly more than half of the distinct titles
 * ({@link ProductBundles}). Required vertical attributes are checked as before.
 * Without vertical configuration the default one applies: the EPREL filter is kept.
 *
 * <p>The rule reads the product's attributes and EPREL data, never its scores: the batch clears the scores of an
 * excluded product, so a rule on them would keep it excluded, or switch it at every realtime and batch pass.
 * Design: {@code docs/impactscore/v2-design.md}, section 3.
 */
public final class ExclusionRules {

	/** Cause: no brand. */
	public static final String MISSING_BRAND = "missing_brand";
	/** Cause: no model. */
	public static final String MISSING_MODEL = "missing_model";
	/** Cause: no EPREL association. */
	public static final String MISSING_EPREL = "missing_eprel";
	/** Cause: no EPREL association, and a coverage below the V2 threshold (GOU-2165). */
	public static final String MISSING_EPREL_LOW_COVERAGE = "missing_eprel_low_coverage";
	/** Prefix of the cause for an EPREL category excluded from the vertical, followed by the category (GOU-2165). */
	public static final String EPREL_CATEGORY_PREFIX = "eprel_category_";
	/** Cause: model excluded from the vertical, a hotel television (GOU-5744). */
	public static final String EXCLUDED_MODEL = "excluded_model";
	/** Cause: most offer titles sell the appliance with another one (GOU-5910). */
	public static final String BUNDLE = "bundle";
	/** Prefix of the cause for a missing required attribute. */
	public static final String MISSING_ATTR_PREFIX = "missing_attr_";

	private static final Pattern NOT_ALPHANUMERIC = Pattern.compile("[^A-Z0-9]");

	private ExclusionRules() {
	}

	/**
	 * Result of the evaluation.
	 *
	 * @param excluded       {@code true} when at least one cause applies
	 * @param excludedCauses the causes, in a stable order
	 */
	public record Result(boolean excluded, Set<String> excludedCauses) {
	}

	/**
	 * Evaluates the exclusion rules. Does not modify the product.
	 *
	 * @param product the product
	 * @param vConf   the vertical configuration, may be {@code null} (default configuration)
	 * @return the exclusion state and its causes
	 */
	public static Result evaluate(Product product, VerticalConfig vConf) {
		Set<String> causes = new LinkedHashSet<>();

		if (StringUtils.isEmpty(product.brand())) {
			causes.add(MISSING_BRAND);
		}
		if (StringUtils.isEmpty(product.model())) {
			causes.add(MISSING_MODEL);
		}

		ImpactScoreConfig impactScoreConfig = vConf == null ? null : vConf.getImpactScoreConfig();
		if (product.getEprelDatas() == null) {
			if (isEprelRequired(vConf, impactScoreConfig)) {
				causes.add(MISSING_EPREL);
			} else if (isLowCoverageExcluded(vConf) && hasCriteria(impactScoreConfig)
					&& ImpactScoreCoverage.notRatedReasonFromAttributes(product, vConf) != null) {
				causes.add(MISSING_EPREL_LOW_COVERAGE);
			}
		} else if (impactScoreConfig != null) {
			String category = excludedEprelCategory(product.getEprelDatas(), impactScoreConfig);
			if (category != null) {
				causes.add(EPREL_CATEGORY_PREFIX + category);
			}
		}

		if (impactScoreConfig != null && isExcludedModel(product, impactScoreConfig)) {
			causes.add(EXCLUDED_MODEL);
		}

		if (vConf != null && ProductBundles.isBundle(product, vConf.getBundleExclusionTerms())) {
			causes.add(BUNDLE);
		}

		if (vConf != null && vConf.getRequiredAttributes() != null) {
			Set<String> missing = new HashSet<>(vConf.getRequiredAttributes());
			missing.removeAll(product.getAttributes().getattributesAsStringKeys());
			missing.stream().sorted().forEach(e -> causes.add(MISSING_ATTR_PREFIX + e));
		}

		return new Result(!causes.isEmpty(), causes);
	}

	/**
	 * Whether a product without EPREL data is excluded: {@link VerticalConfig#getEprelRequired()} when the vertical
	 * declares it, else {@link ImpactScoreConfig#isEprelRequired()}, else {@code true}.
	 */
	private static boolean isEprelRequired(VerticalConfig vConf, ImpactScoreConfig impactScoreConfig) {
		if (vConf != null && vConf.getEprelRequired() != null) {
			return vConf.getEprelRequired();
		}
		return impactScoreConfig == null || impactScoreConfig.isEprelRequired();
	}

	/**
	 * Whether the coverage rule applies to a product without EPREL data: unless the vertical declares
	 * {@code lowCoverageExclusion: false}.
	 */
	private static boolean isLowCoverageExcluded(VerticalConfig vConf) {
		return vConf == null || !Boolean.FALSE.equals(vConf.getLowCoverageExclusion());
	}

	/** Whether the active matrix weights at least one criterion: without one, there is no coverage to reach. */
	private static boolean hasCriteria(ImpactScoreConfig impactScoreConfig) {
		return impactScoreConfig != null && impactScoreConfig.activeCriteriasPonderation().values().stream()
				.anyMatch(weight -> weight != null && weight > 0.0);
	}

	/**
	 * Whether the vertical excludes the model of the product, read from the product or from its EPREL record: a
	 * merchant may shorten it, or add the regional suffix EPREL leaves out.
	 */
	private static boolean isExcludedModel(Product product, ImpactScoreConfig impactScoreConfig) {
		String brand = product.brand();
		if (StringUtils.isBlank(brand)) {
			return false;
		}
		String model = reference(product.model());
		String eprelModel = product.getEprelDatas() == null ? ""
				: reference(product.getEprelDatas().getModelIdentifier());
		return impactScoreConfig.excludedModels().entrySet().stream()
				.filter(entry -> brand.equalsIgnoreCase(entry.getKey()))
				.flatMap(entry -> entry.getValue().stream()).map(ExclusionRules::reference)
				.anyMatch(excluded -> excluded.equals(model) || excluded.equals(eprelModel));
	}

	/** Letters and digits of a reference, upper case: {@code 43HFL3014/12} gives {@code 43HFL301412}. */
	private static String reference(String model) {
		return model == null ? "" : NOT_ALPHANUMERIC.matcher(model.toUpperCase(Locale.ROOT)).replaceAll("");
	}

	/**
	 * The EPREL category of a product when the vertical excludes it, compared ignoring case. The phones and tablets have
	 * no category: their {@code deviceType} stands in for it (GOU-5916).
	 *
	 * @return the category, upper case, {@code null} when it is blank or not excluded
	 */
	@SuppressWarnings("deprecation")
	static String excludedEprelCategory(EprelProduct eprel, ImpactScoreConfig impactScoreConfig) {
		String category = StringUtils.trimToNull(eprel.getEprelCategory());
		if (category == null) {
			category = TaxonomyRealTimeAggregationService.eprelDeviceType(eprel);
		}
		if (category == null) {
			return null;
		}
		for (String excluded : impactScoreConfig.excludedEprelCategories()) {
			if (category.equalsIgnoreCase(StringUtils.trim(excluded))) {
				return category.toUpperCase(Locale.ROOT);
			}
		}
		return null;
	}
}
