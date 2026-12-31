package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.open4goods.model.vertical.scoring.ScoreScoringConfig;

/**
 * The {@code v3} block of an ImpactScore configuration: what version 3 changes from the {@code v2} block, applied only
 * when {@link ImpactScoreConfig#effectiveMethodologyVersion()} is 3. The thresholds, position labels, checks and
 * exclusions stay those of the {@code v2} block, which version 3 requires. Design:
 * {@code docs/impactscore/v3-design.md}.
 */
public class ImpactScoreV3Config {

	/** V3 matrix: sums to 1, without {@code DATA_QUALITY} nor {@code ECOSCORE}. */
	private Map<String, Double> criteriasPonderation = new HashMap<>();

	/** Brand criteria and their weight, as {@link ImpactScoreV2Config#getBrandCriteriasPonderation()}. */
	private Map<String, Double> brandCriteriasPonderation = new HashMap<>();

	/**
	 * How the bounds of the frozen scale are chosen, per criterion, instead of the {@code scoring} block of the
	 * attribute. Read when the scale file is generated, never by the batch: it applies {@link ImpactScoreScale}.
	 */
	private Map<String, ScoreScoringConfig> criteriaScoring = new HashMap<>();

	/**
	 * Value tables of the criteria of the V3 matrix. A criterion without table here keeps the one of
	 * {@link ImpactScoreV2Config#getCriteriaValueTables()} ({@link ImpactScoreConfig#criterionValueTable(String)}).
	 */
	private Map<String, ImpactScoreCriterionValueTable> criteriaValueTables = new HashMap<>();

	/** Criteria that do not apply to some products of the vertical. Empty by default. */
	private List<ImpactScoreNotApplicableRule> notApplicable = new ArrayList<>();

	/**
	 * Why each criterion has its weight: a sentence and its sources, for the pages and the API (GOU-5825). Optional, and
	 * part of neither revision: no score reads it. A weighted criterion without sentence only gives a warning.
	 */
	private Map<String, ImpactScoreCriterionRationale> criteriaRationales = new HashMap<>();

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

	public List<ImpactScoreNotApplicableRule> getNotApplicable() {
		return notApplicable;
	}

	public void setNotApplicable(List<ImpactScoreNotApplicableRule> notApplicable) {
		this.notApplicable = notApplicable;
	}

	public Map<String, ImpactScoreCriterionRationale> getCriteriaRationales() {
		return criteriaRationales;
	}

	public void setCriteriaRationales(Map<String, ImpactScoreCriterionRationale> criteriaRationales) {
		this.criteriaRationales = criteriaRationales == null ? new HashMap<>() : criteriaRationales;
	}
}
