package org.open4goods.verticals;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreCriterionRationale;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScoreNotApplicableRule;
import org.open4goods.model.vertical.ImpactScorePositionLabel;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ImpactScoreV3Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreDerivationConfig;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;
import org.open4goods.model.vertical.scoring.ScoreScaleConfig;
import org.open4goods.model.vertical.scoring.ScoreTransform;

/**
 * Rules of the ImpactScore methodology version of a vertical: parsing of the environment override
 * {@code impactscore.methodology-version-overrides} and validation of the version, of the {@code v2} and {@code v3}
 * blocks and of the frozen scale of version 3 (design {@code docs/impactscore/v2-design.md}, sections 1.2 and 5.2, and
 * {@code docs/impactscore/v3-design.md}). Used at load time by
 * {@link VerticalsConfigService} and by {@code VerticalYamlValidationTest}.
 */
public final class ImpactScoreMethodology {

	/** Value of the override that forces nothing, so that a rendered override can be cleared. */
	public static final String NO_OVERRIDE = "none";

	/** Tolerance on the sum of the V2 and V3 matrices. */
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
	 * @throws IllegalStateException when a pair is malformed, repeated, or forces a version outside {1, 2, 3}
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
	 * Errors that make the effective methodology unusable: a declared or forced version not supported, or a missing or
	 * invalid block of the effective version. The service does not start with any of them. A provisional scale is one of
	 * them.
	 *
	 * @param config   the ImpactScore configuration
	 * @param vertical the vertical, for the criteria check
	 * @return the errors, empty when the effective methodology is usable
	 */
	public static List<String> blockingErrors(ImpactScoreConfig config, VerticalConfig vertical) {
		return blockingErrors(config, vertical, false);
	}

	/**
	 * {@link #blockingErrors(ImpactScoreConfig, VerticalConfig)}, a provisional scale accepted or not.
	 *
	 * @param provisionalScaleAllowed {@code true} in a simulation or a test only: accepts a provisional scale
	 */
	public static List<String> blockingErrors(ImpactScoreConfig config, VerticalConfig vertical,
			boolean provisionalScaleAllowed) {
		List<String> errors = new ArrayList<>(versionErrors(config));
		if (errors.isEmpty()) {
			errors.addAll(activeBlockErrors(config, vertical, provisionalScaleAllowed));
		}
		return errors;
	}

	/**
	 * Errors of what the effective version reads: the {@code v2} block from V2, which V3 requires too, then the
	 * {@code v3} block and the frozen scale in V3.
	 *
	 * @param provisionalScaleAllowed {@code true} in a simulation or a test only: accepts a provisional scale
	 */
	static List<String> activeBlockErrors(ImpactScoreConfig config, VerticalConfig vertical,
			boolean provisionalScaleAllowed) {
		List<String> errors = new ArrayList<>();
		if (!config.isAtLeastV2()) {
			return errors;
		}
		if (config.getV2() == null) {
			errors.add("methodology version " + config.effectiveMethodologyVersion() + " requires a v2 block");
		} else {
			errors.addAll(v2Errors(config.getV2(), vertical));
		}
		if (config.isV3Active()) {
			if (config.getV3() == null) {
				errors.add("methodology version 3 requires a v3 block");
			} else {
				errors.addAll(v3Errors(config, vertical));
				errors.addAll(scaleErrors(config, vertical, provisionalScaleAllowed));
			}
		}
		return errors;
	}

	/**
	 * Every rule of the design, section 1.2: {@link #blockingErrors} plus the validity of a {@code v2} or {@code v3}
	 * block not yet active, so that a block merged dark is valid before the switch, and of the post-batch checks of the
	 * criteria. The scale of a dormant {@code v3} block is not read.
	 *
	 * @param config   the ImpactScore configuration
	 * @param vertical the vertical, for the criteria check
	 * @return the errors, empty when the configuration is valid
	 */
	public static List<String> validate(ImpactScoreConfig config, VerticalConfig vertical) {
		List<String> errors = new ArrayList<>(blockingErrors(config, vertical));
		errors.addAll(dormantV2Errors(config, vertical));
		errors.addAll(dormantV3Errors(config, vertical));
		errors.addAll(criteriaCheckErrors(config));
		return errors;
	}

	/** Errors of a {@code v2} block not yet active, empty when the block is active or missing. */
	static List<String> dormantV2Errors(ImpactScoreConfig config, VerticalConfig vertical) {
		return !config.isAtLeastV2() && config.getV2() != null ? v2Errors(config.getV2(), vertical) : List.of();
	}

	/** Errors of a {@code v3} block not yet active, empty when the block is active or missing. */
	static List<String> dormantV3Errors(ImpactScoreConfig config, VerticalConfig vertical) {
		return !config.isV3Active() && config.getV3() != null ? v3Errors(config, vertical) : List.of();
	}

	/**
	 * Errors of the post-batch checks (GOU-4773): each check belongs to a criterion weighted by the V2 or the V3 matrix,
	 * checks something, and its {@code min} is not above its {@code max}. Never blocking: the checks feed the guard only.
	 */
	static List<String> criteriaCheckErrors(ImpactScoreConfig config) {
		List<String> errors = new ArrayList<>();
		ImpactScoreV2Config v2 = config.getV2();
		if (v2 == null || v2.getCriteriaChecks() == null) {
			return errors;
		}
		Map<String, Double> weights = orEmpty(v2.getCriteriasPonderation());
		Map<String, Double> v3Weights = orEmpty(config.getV3() == null ? null : config.getV3().getCriteriasPonderation());
		v2.getCriteriaChecks().forEach((criterion, check) -> {
			if (!weights.containsKey(criterion) && !v3Weights.containsKey(criterion)) {
				errors.add("v2.criteriaChecks " + criterion + " is not weighted by v2.criteriasPonderation nor by"
						+ " v3.criteriasPonderation");
			}
			if (check == null || (check.getMin() == null && check.getMax() == null && !check.isOfficialSource())) {
				errors.add("v2.criteriaChecks " + criterion + " checks nothing");
			} else if (check.getMin() != null && check.getMax() != null && check.getMin() > check.getMax()) {
				errors.add("v2.criteriaChecks " + criterion + ": min " + check.getMin() + " is above max " + check.getMax());
			}
		});
		return errors;
	}

	/**
	 * What the {@code v3.criteriaRationales} block lacks (GOU-5825): a sentence in French for each criterion weighted
	 * above 0 by the V3 matrix or by its brand criteria, a title and an {@code https} address for each source, and no
	 * entry for a criterion without weight. Never blocking: the block is shown, no score reads it.
	 *
	 * @param config the ImpactScore configuration of a vertical
	 * @return the warnings, empty without {@code v3} block
	 */
	static List<String> rationaleWarnings(ImpactScoreConfig config) {
		List<String> warnings = new ArrayList<>();
		ImpactScoreV3Config v3 = config.getV3();
		if (v3 == null) {
			return warnings;
		}
		Map<String, Double> weights = new LinkedHashMap<>(orEmpty(v3.getCriteriasPonderation()));
		weights.putAll(orEmpty(v3.getBrandCriteriasPonderation()));
		Map<String, ImpactScoreCriterionRationale> rationales = v3.getCriteriaRationales();
		for (String criterion : weightedCriteria(weights)) {
			ImpactScoreCriterionRationale rationale = rationales.get(criterion);
			if (rationale == null || StringUtils.isBlank(Edition.DEFAULT.localise(rationale.getSentence()))) {
				warnings.add("v3.criteriaRationales " + criterion + " has no sentence in French");
			}
		}
		rationales.forEach((criterion, rationale) -> {
			if (!weightedCriteria(weights).contains(criterion)) {
				warnings.add("v3.criteriaRationales " + criterion + " is not weighted above 0 by the v3 block");
			}
			if (rationale != null && rationale.getSources().stream().anyMatch(source -> source == null
					|| StringUtils.isBlank(source.getTitle()) || !StringUtils.startsWith(source.getUrl(), "https://"))) {
				warnings.add("v3.criteriaRationales " + criterion + " has a source without title or https address");
			}
		});
		return warnings;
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
		errors.addAll(matrixErrors("v2", weights, vertical));
		errors.addAll(brandCriteriaErrors("v2", v2.getBrandCriteriasPonderation(), weights));
		errors.addAll(valueTableErrors("v2", v2.getCriteriaValueTables(), weights, vertical));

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
	 * Errors of the {@code v3} block: its matrix, brand criteria and value tables follow the rules of {@code v2}; its
	 * criteria are rated from 0 to 5 on their own value ({@link #publishableScaleErrors}); the
	 * scoring choices and the "not applicable" rules name criteria of its matrix; the minimal criteria count of the
	 * {@code v2} block, which V3 keeps, fits its matrix.
	 */
	private static List<String> v3Errors(ImpactScoreConfig config, VerticalConfig vertical) {
		ImpactScoreV3Config v3 = config.getV3();
		Map<String, Double> weights = orEmpty(v3.getCriteriasPonderation());
		List<String> errors = new ArrayList<>(matrixErrors("v3", weights, vertical));
		errors.addAll(brandCriteriaErrors("v3", v3.getBrandCriteriasPonderation(), weights));
		errors.addAll(valueTableErrors("v3", v3.getCriteriaValueTables(), weights, vertical));
		errors.addAll(publishableScaleErrors(weights, vertical));
		Integer minCount = config.getV2() == null ? null : config.getV2().getMinRealCriteriaCount();
		long criteria = weightedCriteria(weights).size();
		if (minCount != null && minCount > criteria) {
			errors.add("v2.minRealCriteriaCount " + minCount + " is above the " + criteria
					+ " criteria weighted by v3.criteriasPonderation");
		}
		if (v3.getCriteriaScoring() != null) {
			v3.getCriteriaScoring().forEach((criterion, scoring) -> {
				if (!weights.containsKey(criterion)) {
					errors.add("v3.criteriaScoring " + criterion + " is not weighted by v3.criteriasPonderation");
				}
				if (scoring == null || scoring.getNormalization() == null
						|| scoring.getNormalization().getMethod() == null) {
					errors.add("v3.criteriaScoring " + criterion + " has no normalization method");
				}
			});
		}
		if (v3.getNotApplicable() != null) {
			for (ImpactScoreNotApplicableRule rule : v3.getNotApplicable()) {
				if (rule == null) {
					errors.add("v3.notApplicable has an empty rule");
					continue;
				}
				if (StringUtils.isBlank(rule.getCriterion())) {
					errors.add("v3.notApplicable has a rule without criterion");
				} else if (!weights.containsKey(rule.getCriterion())) {
					errors.add("v3.notApplicable " + rule.getCriterion() + " is not weighted by v3.criteriasPonderation");
				}
				if (StringUtils.isBlank(rule.getAttribute())
						|| !rule.getAttribute().equals(IdHelper.normalizeAttributeName(rule.getAttribute()))) {
					errors.add("v3.notApplicable " + rule.getCriterion() + " reads " + rule.getAttribute()
							+ ", which is not a raw attribute name (upper case, without accent)");
				}
				if (rule.getValues().isEmpty() || rule.getValues().stream().anyMatch(StringUtils::isBlank)) {
					errors.add("v3.notApplicable " + rule.getCriterion() + " has no value or a blank value");
				}
			}
		}
		return errors;
	}

	/**
	 * Errors of the frozen scale of a vertical in V3: present, of this vertical, not provisional, with finite bounds
	 * {@code min < max} and a low value within the output range for every criterion weighted above 0. The brand criteria
	 * have no frozen scale: their source gives one.
	 */
	private static List<String> scaleErrors(ImpactScoreConfig config, VerticalConfig vertical,
			boolean provisionalScaleAllowed) {
		List<String> errors = new ArrayList<>();
		ScoreScaleConfig range = new ScoreScaleConfig();
		String id = vertical == null ? null : vertical.getId();
		ImpactScoreScale scale = config.getScale();
		if (scale == null) {
			errors.add("methodology version 3 requires the scale file scales/" + id + ".v3.yml");
			return errors;
		}
		if (!Objects.equals(scale.getVertical(), id)) {
			errors.add("the scale belongs to vertical " + scale.getVertical() + ", not " + id);
		}
		if (scale.getProvisional() == null) {
			errors.add("the scale does not say whether it is provisional");
		} else if (scale.getProvisional() && !provisionalScaleAllowed) {
			errors.add("the scale is provisional: generate it from a production export");
		}
		if (scale.getLowValueRule() == null) {
			errors.add("the scale has no lowValueRule");
		}
		for (String criterion : weightedCriteria(config.getV3().getCriteriasPonderation())) {
			ImpactScoreScale.Criterion bounds = scale.getCriteria().get(criterion);
			if (bounds == null) {
				errors.add("the scale has no criterion " + criterion + ", weighted by v3.criteriasPonderation");
				continue;
			}
			if (!isFinite(bounds.getMin()) || !isFinite(bounds.getMax()) || bounds.getMin() >= bounds.getMax()) {
				errors.add("the scale of " + criterion + " needs min below max, got " + bounds.getMin() + " and "
						+ bounds.getMax());
			}
			if (!isFinite(bounds.getLowValue()) || bounds.getLowValue() < range.getMin()
					|| bounds.getLowValue() > range.getMax()) {
				errors.add("the scale of " + criterion + " needs a lowValue in [" + range.getMin() + ", " + range.getMax()
						+ "], got " + bounds.getLowValue());
			}
		}
		return errors;
	}

	/**
	 * Errors of the criteria whose frozen bounds could not be published as they are: V3 refuses an attribute with a
	 * {@code transform}, whose bounds would not be in the unit of the value, or with an output range other than 0 to 5.
	 */
	private static List<String> publishableScaleErrors(Map<String, Double> weights, VerticalConfig vertical) {
		List<String> errors = new ArrayList<>();
		ScoreScaleConfig published = new ScoreScaleConfig();
		for (String criterion : weightedCriteria(weights)) {
			AttributeConfig attribute = vertical == null || vertical.getAttributesConfig() == null ? null
					: vertical.getAttributesConfig().getAttributeConfigByKey(criterion);
			if (attribute == null || attribute.getScoring() == null) {
				continue;
			}
			if (attribute.getScoring().getTransform() != ScoreTransform.NONE) {
				errors.add("v3.criteriasPonderation " + criterion + " has a transform, " + attribute.getScoring().getTransform()
						+ ": its frozen bounds would not be in the unit of its value");
			}
			ScoreScaleConfig range = attribute.getScoring().getScale();
			if (!Objects.equals(range.getMin(), published.getMin()) || !Objects.equals(range.getMax(), published.getMax())) {
				errors.add("v3.criteriasPonderation " + criterion + " is rated from " + range.getMin() + " to " + range.getMax()
						+ ", version 3 only publishes notes from " + published.getMin() + " to " + published.getMax());
			}
		}
		return errors;
	}

	/** The matrix, empty when it is missing: unlike {@code Map.of()}, it can be asked for a missing criterion. */
	private static Map<String, Double> orEmpty(Map<String, Double> weights) {
		return weights == null ? Collections.emptyMap() : weights;
	}

	private static List<String> weightedCriteria(Map<String, Double> weights) {
		return weights == null ? List.of() : weights.entrySet().stream()
				.filter(entry -> entry.getValue() != null && entry.getValue() > 0.0).map(Map.Entry::getKey).sorted().toList();
	}

	private static boolean isFinite(Double value) {
		return value != null && Double.isFinite(value);
	}

	/**
	 * Errors of the matrix of a block: weights summing to 1, on {@code asScore} attributes only, without
	 * {@code DATA_QUALITY} nor {@code ECOSCORE}, and valid derived criteria.
	 *
	 * @param block {@code v2} or {@code v3}, for the messages
	 */
	private static List<String> matrixErrors(String block, Map<String, Double> weights, VerticalConfig vertical) {
		List<String> errors = new ArrayList<>();
		if (weights == null || weights.isEmpty()) {
			errors.add(block + ".criteriasPonderation is empty");
		} else {
			if (weights.values().stream().anyMatch(Objects::isNull)) {
				errors.add(block + ".criteriasPonderation has a criterion without weight");
			}
			double sum = weights.values().stream().filter(Objects::nonNull).mapToDouble(Double::doubleValue).sum();
			if (Math.abs(sum - 1.0) > WEIGHT_SUM_TOLERANCE) {
				errors.add(block + ".criteriasPonderation sums to " + sum + ", not 1");
			}
			if (weights.containsKey(DATA_QUALITY)) {
				errors.add(block + ".criteriasPonderation cannot weight " + DATA_QUALITY);
			}
			if (weights.containsKey(ECOSCORE)) {
				errors.add(block + ".criteriasPonderation cannot weight " + ECOSCORE);
			}
			for (String key : weights.keySet()) {
				if (DATA_QUALITY.equals(key) || ECOSCORE.equals(key)) {
					continue;
				}
				AttributeConfig attribute = vertical == null || vertical.getAttributesConfig() == null ? null
						: vertical.getAttributesConfig().getAttributeConfigByKey(key);
				if (attribute == null || !attribute.isAsScore()) {
					errors.add(block + ".criteriasPonderation weights " + key + ", which is not an asScore attribute");
				} else if (attribute.isDerivedScore()) {
					errors.addAll(derivedCriterionErrors(block, attribute, weights.keySet(), vertical));
				}
			}
		}
		return errors;
	}

	/**
	 * Errors of the brand criteria (GOU-4406): {@code BRAND_*} keys, not in the matrix, each weight in [0, 1[ and
	 * their sum below 1, so that the matrix keeps a share.
	 */
	private static List<String> brandCriteriaErrors(String block, Map<String, Double> brand,
			Map<String, Double> weights) {
		List<String> errors = new ArrayList<>();
		if (brand == null) {
			return errors;
		}
		double sum = 0.0;
		for (Map.Entry<String, Double> entry : brand.entrySet()) {
			if (!entry.getKey().startsWith(BRAND_PREFIX)) {
				errors.add(block + ".brandCriteriasPonderation " + entry.getKey() + " is not a " + BRAND_PREFIX + "* criterion");
			}
			if (weights != null && weights.containsKey(entry.getKey())) {
				errors.add(block + ".brandCriteriasPonderation " + entry.getKey() + " is also in " + block + ".criteriasPonderation");
			}
			if (entry.getValue() == null || entry.getValue() < 0.0 || entry.getValue() >= 1.0) {
				errors.add(block + ".brandCriteriasPonderation " + entry.getKey() + " must be in [0, 1[, got " + entry.getValue());
			} else {
				sum += entry.getValue();
			}
		}
		if (sum >= 1.0) {
			errors.add(block + ".brandCriteriasPonderation sums to " + sum + ", not below 1");
		}
		return errors;
	}

	/**
	 * Errors of the value tables of a block (GOU-3096): each table belongs to a criterion weighted by the matrix of
	 * the block, an {@code asScore} attribute not derived; it reads another attribute of the vertical and holds at least
	 * one value, every key non-blank and every value finite.
	 */
	private static List<String> valueTableErrors(String block, Map<String, ImpactScoreCriterionValueTable> tables,
			Map<String, Double> matrix, VerticalConfig vertical) {
		List<String> errors = new ArrayList<>();
		if (tables == null) {
			return errors;
		}
		Map<String, Double> weights = orEmpty(matrix);
		for (Map.Entry<String, ImpactScoreCriterionValueTable> entry : tables.entrySet()) {
			String criterion = entry.getKey();
			ImpactScoreCriterionValueTable table = entry.getValue();
			if (!weights.containsKey(criterion)) {
				errors.add(block + ".criteriaValueTables " + criterion + " is not weighted by " + block + ".criteriasPonderation");
			}
			AttributeConfig attribute = vertical == null || vertical.getAttributesConfig() == null ? null
					: vertical.getAttributesConfig().getAttributeConfigByKey(criterion);
			if (attribute != null && attribute.isDerivedScore()) {
				errors.add(block + ".criteriaValueTables " + criterion + " is a derived attribute");
			}
			if (table == null || StringUtils.isBlank(table.getSource())) {
				errors.add(block + ".criteriaValueTables " + criterion + " has no source");
				continue;
			}
			if (table.getSource().equals(criterion)) {
				errors.add(block + ".criteriaValueTables " + criterion + " reads itself");
			} else if (vertical == null || vertical.getAttributesConfig() == null
					|| vertical.getAttributesConfig().getAttributeConfigByKey(table.getSource()) == null) {
				errors.add(block + ".criteriaValueTables " + criterion + " reads " + table.getSource()
						+ ", which is not an attribute");
			}
			Map<String, Double> values = table.getValues();
			if (values == null || values.isEmpty()) {
				errors.add(block + ".criteriaValueTables " + criterion + " has no value");
				continue;
			}
			for (Map.Entry<String, Double> value : values.entrySet()) {
				if (StringUtils.isBlank(value.getKey())) {
					errors.add(block + ".criteriaValueTables " + criterion + " has a blank key");
				}
				if (value.getValue() == null || value.getValue().isNaN() || value.getValue().isInfinite()) {
					errors.add(block + ".criteriaValueTables " + criterion + ": " + value.getKey() + " has no finite value");
				}
			}
		}
		return errors;
	}

	/**
	 * Errors of a derived criterion of the matrix of a block (GOU-2041): each source is an attribute of the vertical, not
	 * itself derived, and not weighted next to the criterion, which would count it twice. A screen area density
	 * (GOU-1884) reads exactly a value and a diagonal, with a positive aspect ratio; it measures watts per unit of
	 * area, a different quantity from its watts source, so both may be weighted (gate no. 3, GOU-2186). An oven
	 * electric equivalent (GOU-4622) reads a consumption, a volume and an energy type.
	 */
	private static List<String> derivedCriterionErrors(String block, AttributeConfig derived, Set<String> weighted,
			VerticalConfig vertical) {
		List<String> errors = new ArrayList<>();
		if (derived.scoreDerivationMethod() == ScoreDerivationMethod.SCREEN_AREA_DENSITY) {
			ScoreDerivationConfig derivation = derived.getScoreDerivation();
			if (derived.getScoreSources().size() != 2) {
				errors.add(block + " criterion " + derived.getKey() + " is a screen area density and must read a value and a"
						+ " diagonal, got " + derived.getScoreSources());
			}
			if (derivation.getAspectRatioWidth() <= 0.0 || derivation.getAspectRatioHeight() <= 0.0) {
				errors.add(block + " criterion " + derived.getKey() + " needs a positive aspect ratio, got "
						+ derivation.getAspectRatioWidth() + ":" + derivation.getAspectRatioHeight());
			}
		}
		if (derived.scoreDerivationMethod() == ScoreDerivationMethod.OVEN_ELECTRIC_EQUIVALENT
				&& derived.getScoreSources().size() != 3) {
			errors.add(block + " criterion " + derived.getKey() + " is an oven electric equivalent and must read a consumption,"
					+ " a volume and an energy type, got " + derived.getScoreSources());
		}
		for (String source : derived.getScoreSources()) {
			AttributeConfig attribute = vertical.getAttributesConfig().getAttributeConfigByKey(source);
			if (attribute == null) {
				errors.add(block + " criterion " + derived.getKey() + " reads " + source + ", which is not an attribute");
			} else if (attribute.isDerivedScore()) {
				errors.add(block + " criterion " + derived.getKey() + " reads " + source + ", which is itself derived");
			}
			if (weighted.contains(source) && derived.scoreDerivationMethod() != ScoreDerivationMethod.SCREEN_AREA_DENSITY) {
				errors.add(block + ".criteriasPonderation weights both " + derived.getKey() + " and its source " + source);
			}
		}
		return errors;
	}
}
