package org.open4goods.verticals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScorePositionLabel;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreDerivationConfig;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;

/**
 * Rules of the ImpactScore methodology version of a vertical: parsing of the environment override
 * {@code impactscore.methodology-version-overrides} and validation of the version and of the {@code v2} block
 * (design {@code docs/impactscore/v2-design.md}, sections 1.2 and 5.2). Used at load time by
 * {@link VerticalsConfigService} and by {@code VerticalYamlValidationTest}.
 */
public final class ImpactScoreMethodology {

	/** Value of the override that forces nothing, so that a rendered override can be cleared. */
	public static final String NO_OVERRIDE = "none";

	/** Tolerance on the sum of the V2 matrix. */
	static final double WEIGHT_SUM_TOLERANCE = 1e-6;

	private static final String DATA_QUALITY = "DATA_QUALITY";
	private static final String ECOSCORE = "ECOSCORE";
	private static final String BRAND_PREFIX = "BRAND_";

	private ImpactScoreMethodology() {
	}

	/**
	 * Parses the override: comma-separated {@code <vertical>:<version>} pairs, for example {@code tv:2} or
	 * {@code tv:2,oven:1}. Blank or {@value #NO_OVERRIDE}: no override.
	 *
	 * @param raw the property value, may be {@code null}
	 * @return the forced version per vertical id, in declaration order
	 * @throws IllegalStateException when a pair is malformed, repeated, or forces a version outside {1, 2}
	 */
	public static Map<String, Integer> parseOverrides(String raw) {
		Map<String, Integer> overrides = new LinkedHashMap<>();
		if (StringUtils.isBlank(raw) || NO_OVERRIDE.equalsIgnoreCase(raw.trim())) {
			return overrides;
		}
		for (String pair : raw.split(",")) {
			String[] parts = pair.trim().split(":", -1);
			if (parts.length != 2 || StringUtils.isBlank(parts[0]) || StringUtils.isBlank(parts[1])) {
				throw new IllegalStateException("impactscore.methodology-version-overrides: '" + pair.trim()
						+ "' is not <vertical>:<version>");
			}
			String vertical = parts[0].trim();
			int version;
			try {
				version = Integer.parseInt(parts[1].trim());
			} catch (NumberFormatException e) {
				throw new IllegalStateException("impactscore.methodology-version-overrides: version '" + parts[1].trim()
						+ "' of " + vertical + " is not a number", e);
			}
			if (!ImpactScoreConfig.SUPPORTED_METHODOLOGY_VERSIONS.contains(version)) {
				throw new IllegalStateException("impactscore.methodology-version-overrides: version " + version + " of "
						+ vertical + " is not one of " + ImpactScoreConfig.SUPPORTED_METHODOLOGY_VERSIONS);
			}
			if (overrides.put(vertical, version) != null) {
				throw new IllegalStateException("impactscore.methodology-version-overrides: " + vertical
						+ " is listed twice");
			}
		}
		return overrides;
	}

	/**
	 * Parses {@link VerticalsConfigService#BRAND_CRITERIA_VERTICALS_PROPERTY} or
	 * {@link VerticalsConfigService#RESERVED_PLACES_VERTICALS_PROPERTY}: comma-separated vertical ids. Blank or
	 * {@value #NO_OVERRIDE}: no vertical. The ids are checked at load time by {@link VerticalsConfigService}.
	 *
	 * @param raw the property value, may be {@code null}
	 * @return the vertical ids, in declaration order
	 */
	public static Set<String> parseBrandCriteriaVerticals(String raw) {
		Set<String> verticals = new LinkedHashSet<>();
		if (StringUtils.isBlank(raw) || NO_OVERRIDE.equalsIgnoreCase(raw.trim())) {
			return verticals;
		}
		Arrays.stream(raw.split(",")).map(String::trim).filter(StringUtils::isNotBlank).forEach(verticals::add);
		return verticals;
	}

	/**
	 * Errors that make the effective methodology unusable: a declared or forced version outside {1, 2}, version 2
	 * without a {@code v2} block, or an invalid {@code v2} block while V2 is active. The service does not start with
	 * any of them.
	 *
	 * @param config   the ImpactScore configuration
	 * @param vertical the vertical, for the criteria check
	 * @return the errors, empty when the effective methodology is usable
	 */
	public static List<String> blockingErrors(ImpactScoreConfig config, VerticalConfig vertical) {
		List<String> errors = new ArrayList<>(versionErrors(config));
		if (errors.isEmpty() && config.isV2Active()) {
			if (config.getV2() == null) {
				errors.add("methodology version 2 requires a v2 block");
			} else {
				errors.addAll(v2Errors(config.getV2(), vertical));
			}
		}
		return errors;
	}

	/**
	 * Every rule of the design, section 1.2: {@link #blockingErrors} plus the validity of a {@code v2} block not yet
	 * active, so that a block merged dark is valid before the switch, and of the post-batch checks of the criteria.
	 *
	 * @param config   the ImpactScore configuration
	 * @param vertical the vertical, for the criteria check
	 * @return the errors, empty when the configuration is valid
	 */
	public static List<String> validate(ImpactScoreConfig config, VerticalConfig vertical) {
		List<String> errors = new ArrayList<>(blockingErrors(config, vertical));
		errors.addAll(dormantV2Errors(config, vertical));
		errors.addAll(criteriaCheckErrors(config.getV2()));
		return errors;
	}

	/** Errors of a {@code v2} block not yet active, empty when the block is active or missing. */
	static List<String> dormantV2Errors(ImpactScoreConfig config, VerticalConfig vertical) {
		return !config.isV2Active() && config.getV2() != null ? v2Errors(config.getV2(), vertical) : List.of();
	}

	/**
	 * Errors of the post-batch checks (GOU-4773): each check belongs to a criterion weighted by the V2 matrix, checks
	 * something, and its {@code min} is not above its {@code max}. Never blocking: the checks feed the guard only.
	 */
	static List<String> criteriaCheckErrors(ImpactScoreV2Config v2) {
		List<String> errors = new ArrayList<>();
		if (v2 == null || v2.getCriteriaChecks() == null) {
			return errors;
		}
		Map<String, Double> weights = v2.getCriteriasPonderation() == null ? Map.of() : v2.getCriteriasPonderation();
		v2.getCriteriaChecks().forEach((criterion, check) -> {
			if (!weights.containsKey(criterion)) {
				errors.add("v2.criteriaChecks " + criterion + " is not weighted by v2.criteriasPonderation");
			}
			if (check == null || (check.getMin() == null && check.getMax() == null && !check.isOfficialSource())) {
				errors.add("v2.criteriaChecks " + criterion + " checks nothing");
			} else if (check.getMin() != null && check.getMax() != null && check.getMin() > check.getMax()) {
				errors.add("v2.criteriaChecks " + criterion + ": min " + check.getMin() + " is above max " + check.getMax());
			}
		});
		return errors;
	}

	private static List<String> versionErrors(ImpactScoreConfig config) {
		List<String> errors = new ArrayList<>();
		Integer declared = config.getMethodologyVersion();
		if (declared != null && !ImpactScoreConfig.SUPPORTED_METHODOLOGY_VERSIONS.contains(declared)) {
			errors.add("methodologyVersion " + declared + " is not one of "
					+ ImpactScoreConfig.SUPPORTED_METHODOLOGY_VERSIONS);
		}
		Integer forced = config.getMethodologyVersionOverride();
		if (forced != null && !ImpactScoreConfig.SUPPORTED_METHODOLOGY_VERSIONS.contains(forced)) {
			errors.add("forced methodology version " + forced + " is not one of "
					+ ImpactScoreConfig.SUPPORTED_METHODOLOGY_VERSIONS);
		}
		return errors;
	}

	private static List<String> v2Errors(ImpactScoreV2Config v2, VerticalConfig vertical) {
		List<String> errors = new ArrayList<>();
		Map<String, Double> weights = v2.getCriteriasPonderation();
		if (weights == null || weights.isEmpty()) {
			errors.add("v2.criteriasPonderation is empty");
		} else {
			if (weights.values().stream().anyMatch(Objects::isNull)) {
				errors.add("v2.criteriasPonderation has a criterion without weight");
			}
			double sum = weights.values().stream().filter(Objects::nonNull).mapToDouble(Double::doubleValue).sum();
			if (Math.abs(sum - 1.0) > WEIGHT_SUM_TOLERANCE) {
				errors.add("v2.criteriasPonderation sums to " + sum + ", not 1");
			}
			if (weights.containsKey(DATA_QUALITY)) {
				errors.add("v2.criteriasPonderation cannot weight " + DATA_QUALITY);
			}
			if (weights.containsKey(ECOSCORE)) {
				errors.add("v2.criteriasPonderation cannot weight " + ECOSCORE);
			}
			for (String key : weights.keySet()) {
				if (DATA_QUALITY.equals(key) || ECOSCORE.equals(key)) {
					continue;
				}
				AttributeConfig attribute = vertical == null || vertical.getAttributesConfig() == null ? null
						: vertical.getAttributesConfig().getAttributeConfigByKey(key);
				if (attribute == null || !attribute.isAsScore()) {
					errors.add("v2.criteriasPonderation weights " + key + ", which is not an asScore attribute");
				} else if (attribute.isDerivedScore()) {
					errors.addAll(derivedCriterionErrors(attribute, weights.keySet(), vertical));
				}
			}
		}

		errors.addAll(brandCriteriaErrors(v2));
		errors.addAll(valueTableErrors(v2, vertical));

		Double threshold = v2.getMinRealWeightCoverage();
		if (threshold == null || threshold <= 0.0 || threshold > 1.0) {
			errors.add("v2.minRealWeightCoverage must be in ]0, 1], got " + threshold);
		}

		Integer minCount = v2.getMinRealCriteriaCount();
		if (minCount != null) {
			long criteria = weights == null ? 0
					: weights.values().stream().filter(weight -> weight != null && weight > 0.0).count();
			if (minCount < 1 || minCount > criteria) {
				errors.add("v2.minRealCriteriaCount must be in [1, " + criteria + "] (criteria weighted above 0), got "
						+ minCount);
			}
		}

		ImpactScoreReservedPlaces reserved = v2.getReservedPlaces();
		if (reserved != null) {
			if (reserved.getPlaces() == null || reserved.getPlaces() < 1) {
				errors.add("v2.reservedPlaces.places must be at least 1, got " + reserved.getPlaces());
			}
			Double share = reserved.getMinRealWeightCoverage();
			if (share == null || !(share > 0.0 && share <= 1.0)) {
				errors.add("v2.reservedPlaces.minRealWeightCoverage must be in ]0, 1], got " + share);
			}
		}

		List<String> excludedCategories = v2.getExcludedEprelCategories();
		if (excludedCategories != null && excludedCategories.stream().anyMatch(StringUtils::isBlank)) {
			errors.add("v2.excludedEprelCategories has a blank category");
		}

		if (v2.getExcludedModels() != null) {
			v2.getExcludedModels().forEach((brand, models) -> {
				if (StringUtils.isBlank(brand) || models == null || models.isEmpty()
						|| models.stream().anyMatch(StringUtils::isBlank)) {
					errors.add("v2.excludedModels has a blank brand, a brand without model or a blank model: " + brand);
				}
			});
		}

		Integer minRated = v2.getMinRatedForPositionLabel();
		if (minRated != null && minRated < 1) {
			errors.add("v2.minRatedForPositionLabel must be at least 1, got " + minRated);
		}

		List<ImpactScorePositionLabel> labels = v2.getPositionLabels();
		if (labels == null || labels.isEmpty()) {
			errors.add("v2.positionLabels is empty");
		} else {
			Double previous = null;
			for (ImpactScorePositionLabel label : labels) {
				if (label == null || StringUtils.isBlank(label.getLevel()) || label.getMinBetterThan() == null) {
					errors.add("v2.positionLabels has a label without level or minBetterThan");
					previous = null;
					continue;
				}
				double min = label.getMinBetterThan();
				if (min < 0.0 || min > 1.0) {
					errors.add("v2.positionLabels " + label.getLevel() + ": minBetterThan must be in [0, 1], got " + min);
				}
				if (previous != null && min >= previous) {
					errors.add("v2.positionLabels thresholds must strictly decrease, " + label.getLevel() + " has "
							+ min + " after " + previous);
				}
				previous = min;
			}
			ImpactScorePositionLabel last = labels.get(labels.size() - 1);
			if (last == null || last.getMinBetterThan() == null || last.getMinBetterThan() != 0.0) {
				errors.add("v2.positionLabels: the last threshold must be 0");
			}
		}
		return errors;
	}

	/**
	 * Errors of the brand criteria (GOU-4406): {@code BRAND_*} keys, not in the matrix, each weight in [0, 1[ and
	 * their sum below 1, so that the matrix keeps a share.
	 */
	private static List<String> brandCriteriaErrors(ImpactScoreV2Config v2) {
		List<String> errors = new ArrayList<>();
		Map<String, Double> brand = v2.getBrandCriteriasPonderation();
		if (brand == null) {
			return errors;
		}
		double sum = 0.0;
		for (Map.Entry<String, Double> entry : brand.entrySet()) {
			if (!entry.getKey().startsWith(BRAND_PREFIX)) {
				errors.add("v2.brandCriteriasPonderation " + entry.getKey() + " is not a " + BRAND_PREFIX + "* criterion");
			}
			if (v2.getCriteriasPonderation() != null && v2.getCriteriasPonderation().containsKey(entry.getKey())) {
				errors.add("v2.brandCriteriasPonderation " + entry.getKey() + " is also in v2.criteriasPonderation");
			}
			if (entry.getValue() == null || entry.getValue() < 0.0 || entry.getValue() >= 1.0) {
				errors.add("v2.brandCriteriasPonderation " + entry.getKey() + " must be in [0, 1[, got " + entry.getValue());
			} else {
				sum += entry.getValue();
			}
		}
		if (sum >= 1.0) {
			errors.add("v2.brandCriteriasPonderation sums to " + sum + ", not below 1");
		}
		return errors;
	}

	/**
	 * Errors of the value tables of the V2 criteria (GOU-3096): each table belongs to a criterion weighted by the V2
	 * matrix, an {@code asScore} attribute not derived; it reads another attribute of the vertical and holds at least
	 * one value, every key non-blank and every value finite.
	 */
	private static List<String> valueTableErrors(ImpactScoreV2Config v2, VerticalConfig vertical) {
		List<String> errors = new ArrayList<>();
		Map<String, ImpactScoreCriterionValueTable> tables = v2.getCriteriaValueTables();
		if (tables == null) {
			return errors;
		}
		Map<String, Double> weights = v2.getCriteriasPonderation() == null ? Map.of() : v2.getCriteriasPonderation();
		for (Map.Entry<String, ImpactScoreCriterionValueTable> entry : tables.entrySet()) {
			String criterion = entry.getKey();
			ImpactScoreCriterionValueTable table = entry.getValue();
			if (!weights.containsKey(criterion)) {
				errors.add("v2.criteriaValueTables " + criterion + " is not weighted by v2.criteriasPonderation");
			}
			AttributeConfig attribute = vertical == null || vertical.getAttributesConfig() == null ? null
					: vertical.getAttributesConfig().getAttributeConfigByKey(criterion);
			if (attribute != null && attribute.isDerivedScore()) {
				errors.add("v2.criteriaValueTables " + criterion + " is a derived attribute");
			}
			if (table == null || StringUtils.isBlank(table.getSource())) {
				errors.add("v2.criteriaValueTables " + criterion + " has no source");
				continue;
			}
			if (table.getSource().equals(criterion)) {
				errors.add("v2.criteriaValueTables " + criterion + " reads itself");
			} else if (vertical == null || vertical.getAttributesConfig() == null
					|| vertical.getAttributesConfig().getAttributeConfigByKey(table.getSource()) == null) {
				errors.add("v2.criteriaValueTables " + criterion + " reads " + table.getSource()
						+ ", which is not an attribute");
			}
			Map<String, Double> values = table.getValues();
			if (values == null || values.isEmpty()) {
				errors.add("v2.criteriaValueTables " + criterion + " has no value");
				continue;
			}
			for (Map.Entry<String, Double> value : values.entrySet()) {
				if (StringUtils.isBlank(value.getKey())) {
					errors.add("v2.criteriaValueTables " + criterion + " has a blank key");
				}
				if (value.getValue() == null || value.getValue().isNaN() || value.getValue().isInfinite()) {
					errors.add("v2.criteriaValueTables " + criterion + ": " + value.getKey() + " has no finite value");
				}
			}
		}
		return errors;
	}

	/**
	 * Errors of a derived criterion of the V2 matrix (GOU-2041): each source is an attribute of the vertical, not
	 * itself derived, and not weighted next to the criterion, which would count it twice. A screen area density
	 * (GOU-1884) reads exactly a value and a diagonal, with a positive aspect ratio; it measures watts per unit of
	 * area, a different quantity from its watts source, so both may be weighted (gate no. 3, GOU-2186). An oven
	 * electric equivalent (GOU-4622) reads a consumption, a volume and an energy type.
	 */
	private static List<String> derivedCriterionErrors(AttributeConfig derived, Set<String> weighted,
			VerticalConfig vertical) {
		List<String> errors = new ArrayList<>();
		if (derived.scoreDerivationMethod() == ScoreDerivationMethod.SCREEN_AREA_DENSITY) {
			ScoreDerivationConfig derivation = derived.getScoreDerivation();
			if (derived.getScoreSources().size() != 2) {
				errors.add("v2 criterion " + derived.getKey() + " is a screen area density and must read a value and a"
						+ " diagonal, got " + derived.getScoreSources());
			}
			if (derivation.getAspectRatioWidth() <= 0.0 || derivation.getAspectRatioHeight() <= 0.0) {
				errors.add("v2 criterion " + derived.getKey() + " needs a positive aspect ratio, got "
						+ derivation.getAspectRatioWidth() + ":" + derivation.getAspectRatioHeight());
			}
		}
		if (derived.scoreDerivationMethod() == ScoreDerivationMethod.OVEN_ELECTRIC_EQUIVALENT
				&& derived.getScoreSources().size() != 3) {
			errors.add("v2 criterion " + derived.getKey() + " is an oven electric equivalent and must read a consumption,"
					+ " a volume and an energy type, got " + derived.getScoreSources());
		}
		for (String source : derived.getScoreSources()) {
			AttributeConfig attribute = vertical.getAttributesConfig().getAttributeConfigByKey(source);
			if (attribute == null) {
				errors.add("v2 criterion " + derived.getKey() + " reads " + source + ", which is not an attribute");
			} else if (attribute.isDerivedScore()) {
				errors.add("v2 criterion " + derived.getKey() + " reads " + source + ", which is itself derived");
			}
			if (weighted.contains(source) && derived.scoreDerivationMethod() != ScoreDerivationMethod.SCREEN_AREA_DENSITY) {
				errors.add("v2.criteriasPonderation weights both " + derived.getKey() + " and its source " + source);
			}
		}
		return errors;
	}
}
