package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.open4goods.model.StandardiserService;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;

/**
 * How the ImpactScore of a product adds up, criterion by criterion (GOU-5820, {@code docs/impactscore/v3-design.md},
 * section 7). The batch computes the ImpactScore with it from version 2; a reader explains a stored one with it.
 *
 * <p><b>Before explaining a stored product</b>, a reader checks that both revisions of the product are those of the
 * configuration, else the breakdown is not the one of the stored score:
 * <ul>
 * <li>{@code impactScoreMeta.methodologyRevision} equals {@link ImpactScoreConfig#getMethodologyRevision()}: same
 * version, weights and value tables. The version alone does not tell that a weight changed since the batch;</li>
 * <li>{@code scores.ECOSCORE.metadatas.scaleRevision} ({@link ImpactScoreScale#REVISION_METADATA}) equals
 * {@link ImpactScoreConfig#getScaleRevision()}: same bounds and low values. Both are absent before version 3.</li>
 * </ul>
 * The product must be loaded with its {@code scores} and its {@code attributes.all}: without the attributes, a
 * criterion that does not apply reads as unknown.
 *
 * @param criteria      the criteria weighted above 0, in the order of the matrix
 * @param realWeight    sum of the weights of the {@link Status#KNOWN} criteria
 * @param totalWeight   sum of the weights of the {@link Status#KNOWN} and {@link Status#UNKNOWN} criteria
 * @param realCount     number of {@link Status#KNOWN} criteria
 * @param totalCount    number of {@link Status#KNOWN} and {@link Status#UNKNOWN} criteria
 * @param countedWeight sum of the weights of the criteria with a {@link Criterion#value()}: a criterion gives
 *                      {@code 4 x weight x value / countedWeight} points out of 20
 * @param score         the ImpactScore these criteria give, 0 to 20, not rounded; {@code null} in version 1, which
 *                      imputes the missing scores, and when no criterion counts. It does not tell that the product is
 *                      rated: {@code impactScoreMeta.status} does
 */
public record ImpactScoreBreakdown(List<Criterion> criteria, double realWeight, double totalWeight, int realCount,
		int totalCount, double countedWeight, Double score) {

	private static final double TARGET_SCALE = 20.0;

	/** What the product says of a criterion. */
	public enum Status {
		/** The value is known. */
		KNOWN,
		/** The value is missing or unreadable: counted at its published low value in version 3, not counted before. */
		UNKNOWN,
		/** The criterion does not apply to the product, whatever it holds: not counted. Never before version 3. */
		NOT_APPLICABLE,
		/** Brand criterion with a score: counted, but out of the coverage. */
		BRAND_KNOWN,
		/** Brand criterion without a score: not counted. */
		BRAND_UNKNOWN
	}

	/**
	 * One criterion of the matrix.
	 *
	 * @param key    the criterion
	 * @param weight its weight in the matrix, above 0
	 * @param status what the product says of it
	 * @param value  the note from 0 to 5 that enters the score, 5 for the best: {@code scores.<KEY>.relativ.value}, or
	 *               the low value of the scale; {@code null} when the criterion does not count
	 */
	public record Criterion(String key, double weight, Status status, Double value) {
	}

	/**
	 * Breaks down the ImpactScore of a product, from the scores it holds. Pure: neither the other products nor the
	 * logs are involved.
	 *
	 * @param product the product, with its scores and its attributes
	 * @param config  the ImpactScore configuration of its vertical
	 * @return the breakdown
	 * @throws IllegalStateException in version 3, when the scale does not hold a weighted criterion
	 */
	public static ImpactScoreBreakdown of(Product product, ImpactScoreConfig config) {
		List<Criterion> criteria = new ArrayList<>();
		double realWeight = 0.0;
		double totalWeight = 0.0;
		int realCount = 0;
		int totalCount = 0;
		// Known values and low values are added apart: another order of the additions changes the last bits of a score
		double knownSum = 0.0;
		double brandWeight = 0.0;
		double lowValueWeight = 0.0;
		double lowValueSum = 0.0;
		for (Map.Entry<String, Double> entry : config.activeCriteriasPonderation().entrySet()) {
			if (entry.getValue() == null || entry.getValue() <= 0.0) {
				continue;
			}
			String key = entry.getKey();
			double weight = entry.getValue();
			Double value = realValue(product.getScores().get(key));
			Status status;
			if (config.isOutOfCoverage(key)) {
				status = value == null ? Status.BRAND_UNKNOWN : Status.BRAND_KNOWN;
				if (value != null) {
					brandWeight += weight;
					knownSum += weight * value;
				}
			} else if (config.isNotApplicable(key, product)) {
				status = Status.NOT_APPLICABLE;
				value = null;
			} else {
				totalWeight += weight;
				totalCount++;
				if (value != null) {
					status = Status.KNOWN;
					realWeight += weight;
					realCount++;
					knownSum += weight * value;
				} else {
					status = Status.UNKNOWN;
					if (config.isV3Active()) {
						value = config.frozenCriterion(key).getLowValue();
						lowValueWeight += weight;
						lowValueSum += weight * value;
					}
				}
			}
			criteria.add(new Criterion(key, weight, status, value));
		}
		double countedWeight = realWeight + brandWeight + lowValueWeight;
		Double score = config.isAtLeastV2() && countedWeight > 0.0
				? (TARGET_SCALE / StandardiserService.DEFAULT_MAX_RATING) * (knownSum + lowValueSum) / countedWeight
				: null;
		return new ImpactScoreBreakdown(List.copyOf(criteria), realWeight, totalWeight, realCount, totalCount,
				countedWeight, score);
	}

	/** The relative value of a score, {@code null} without score, when it is virtual, or when it is not relativised. */
	private static Double realValue(Score score) {
		return score == null || Boolean.TRUE.equals(score.getVirtual()) || score.getRelativ() == null ? null
				: score.getRelativ().getValue();
	}

	/**
	 * The coverage C of the matrix.
	 *
	 * @return {@code realWeight / totalWeight}, {@code null} when no criterion is weighted
	 */
	public Double coverage() {
		return totalWeight > 0.0 ? realWeight / totalWeight : null;
	}

	/**
	 * @return the keys of the {@link Status#KNOWN} criteria, in the order of the matrix
	 */
	public List<String> realCriteria() {
		return criteria.stream().filter(criterion -> criterion.status() == Status.KNOWN).map(Criterion::key).toList();
	}
}
