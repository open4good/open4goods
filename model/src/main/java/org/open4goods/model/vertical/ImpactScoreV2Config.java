package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.open4goods.model.vertical.scoring.ScoreScoringConfig;

/**
 * The {@code v2} block of an ImpactScore configuration: the ImpactScore V2 methodology of a vertical, kept next to
 * the frozen V1 matrix so that both can coexist (simulation, rollback). It is applied when
 * {@link ImpactScoreConfig#effectiveMethodologyVersion()} is 2; version 3 keeps everything of it but the matrices,
 * {@link #getCriteriaScoring()} and {@link #getReservedPlaces()} ({@link ImpactScoreV3Config}). The excluded EPREL
 * categories and models apply in every version. Design: {@code docs/impactscore/v2-design.md}, section 1.2.
 */
public class ImpactScoreV2Config {

	/** Default of {@link #getMinRatedForPositionLabel()}: below 100 rated products, a position label is not shown. */
	public static final int DEFAULT_MIN_RATED_FOR_POSITION_LABEL = 100;

	/** V2 matrix: sums to 1, without {@code DATA_QUALITY} nor {@code ECOSCORE}. */
	private Map<String, Double> criteriasPonderation = new HashMap<>();

	/**
	 * Brand criteria ({@code BRAND_*}, GOU-4406) and their weight, taken pro rata from {@link #criteriasPonderation}:
	 * out of the coverage and of the criteria count. They enter the active matrix only in the verticals of
	 * {@code impactscore.brand-reliability-verticals} ({@link ImpactScoreConfig#isBrandCriteriaEnabled()}). Empty
	 * by default.
	 */
	private Map<String, Double> brandCriteriasPonderation = new HashMap<>();

	/**
	 * Share of the matrix weight, in ]0, 1], the criteria actually filled in must reach for a product to be rated.
	 * The threshold is inclusive.
	 */
	private Double minRealWeightCoverage;

	/**
	 * Smallest number of criteria actually filled in for a product to be rated, at least 1 and at most the number of
	 * criteria of the matrix; {@code null} for no minimum. Checked before {@link #minRealWeightCoverage}: a single
	 * heavy criterion could reach the coverage alone (decision {@code 4f28d022}, GOU-3059).
	 */
	private Integer minRealCriteriaCount;

	/**
	 * Whether a product without EPREL data is excluded. Defaults to {@code true}. When {@code false}, a product
	 * without EPREL data stays only if its coverage reaches {@link #minRealWeightCoverage} (GOU-2165).
	 */
	private Boolean eprelRequired = Boolean.TRUE;

	/**
	 * EPREL categories ({@code eprelDatas.eprelCategory}, else {@code deviceType}, compared ignoring case) of products
	 * that do not belong to the vertical and are excluded: monitors in the tv vertical (GOU-2165), phones in the tablet
	 * one (GOU-5916). Empty by default.
	 */
	private List<String> excludedEprelCategories = new ArrayList<>();

	/**
	 * Models excluded from the vertical, by brand: hotel televisions, which EPREL files as {@code TELEVISION}
	 * (GOU-5744). Full references, compared with the model of the product and with the EPREL model identifier on
	 * letters and digits only, ignoring case; never a prefix nor a pattern. Empty by default.
	 */
	private Map<String, List<String>> excludedModels = new HashMap<>();

	/**
	 * Smallest rated cohort of the vertical for which a position label is exposed; below it, the score and the
	 * position stay, without label. Defaults to {@value #DEFAULT_MIN_RATED_FOR_POSITION_LABEL} (gate 2, GOU-1877).
	 */
	private Integer minRatedForPositionLabel = DEFAULT_MIN_RATED_FOR_POSITION_LABEL;

	/** Position labels, best first, thresholds strictly decreasing, the last one at 0. */
	private List<ImpactScorePositionLabel> positionLabels = new ArrayList<>();

	/**
	 * First places reserved to the products whose criteria are filled in enough (GOU-5744); {@code null} for none.
	 * Applied only in the verticals of {@code impactscore.reserved-places-verticals}
	 * ({@link ImpactScoreConfig#reservedPlaces()}).
	 */
	private ImpactScoreReservedPlaces reservedPlaces;

	/** Per-criterion overrides of the attribute's {@code scoring} block, keyed by criterion. */
	private Map<String, ScoreScoringConfig> criteriaScoring = new HashMap<>();

	/**
	 * Criteria whose raw value is read from a table, by the value of another attribute, instead of their own
	 * declared value, keyed by criterion (GOU-3096). Empty by default.
	 */
	private Map<String, ImpactScoreCriterionValueTable> criteriaValueTables = new HashMap<>();

	/**
	 * Post-batch checks of the criteria, keyed by criterion (GOU-4773): plausible range of the raw value and expected
	 * official source. A criterion of the {@code v3} matrix only has its check here too, read once version 3 is active.
	 * Read by the api guard only, never by the scoring nor the methodology revision. Empty by default.
	 */
	private Map<String, ImpactScoreCriterionCheck> criteriaChecks = new HashMap<>();

	public Map<String, Double> getCriteriasPonderation() {
		return criteriasPonderation;
	}

	public void setCriteriasPonderation(Map<String, Double> criteriasPonderation) {
		this.criteriasPonderation = criteriasPonderation;
	}

	public Map<String, Double> getBrandCriteriasPonderation() {
		return brandCriteriasPonderation;
	}

	public void setBrandCriteriasPonderation(Map<String, Double> brandCriteriasPonderation) {
		this.brandCriteriasPonderation = brandCriteriasPonderation;
	}

	public Double getMinRealWeightCoverage() {
		return minRealWeightCoverage;
	}

	public void setMinRealWeightCoverage(Double minRealWeightCoverage) {
		this.minRealWeightCoverage = minRealWeightCoverage;
	}

	public Integer getMinRealCriteriaCount() {
		return minRealCriteriaCount;
	}

	public void setMinRealCriteriaCount(Integer minRealCriteriaCount) {
		this.minRealCriteriaCount = minRealCriteriaCount;
	}

	public Boolean getEprelRequired() {
		return eprelRequired;
	}

	public void setEprelRequired(Boolean eprelRequired) {
		this.eprelRequired = eprelRequired;
	}

	public List<String> getExcludedEprelCategories() {
		return excludedEprelCategories;
	}

	public void setExcludedEprelCategories(List<String> excludedEprelCategories) {
		this.excludedEprelCategories = excludedEprelCategories;
	}

	public Map<String, List<String>> getExcludedModels() {
		return excludedModels;
	}

	public void setExcludedModels(Map<String, List<String>> excludedModels) {
		this.excludedModels = excludedModels;
	}

	public Integer getMinRatedForPositionLabel() {
		return minRatedForPositionLabel;
	}

	public void setMinRatedForPositionLabel(Integer minRatedForPositionLabel) {
		this.minRatedForPositionLabel = minRatedForPositionLabel;
	}

	public List<ImpactScorePositionLabel> getPositionLabels() {
		return positionLabels;
	}

	public void setPositionLabels(List<ImpactScorePositionLabel> positionLabels) {
		this.positionLabels = positionLabels;
	}

	public ImpactScoreReservedPlaces getReservedPlaces() {
		return reservedPlaces;
	}

	public void setReservedPlaces(ImpactScoreReservedPlaces reservedPlaces) {
		this.reservedPlaces = reservedPlaces;
	}

	public Map<String, ScoreScoringConfig> getCriteriaScoring() {
		return criteriaScoring;
	}

	public void setCriteriaScoring(Map<String, ScoreScoringConfig> criteriaScoring) {
		this.criteriaScoring = criteriaScoring;
	}

	public Map<String, ImpactScoreCriterionValueTable> getCriteriaValueTables() {
		return criteriaValueTables;
	}

	public void setCriteriaValueTables(Map<String, ImpactScoreCriterionValueTable> criteriaValueTables) {
		this.criteriaValueTables = criteriaValueTables;
	}

	public Map<String, ImpactScoreCriterionCheck> getCriteriaChecks() {
		return criteriaChecks;
	}

	public void setCriteriaChecks(Map<String, ImpactScoreCriterionCheck> criteriaChecks) {
		this.criteriaChecks = criteriaChecks;
	}
}
