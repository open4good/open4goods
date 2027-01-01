package org.open4goods.api.services.aggregation.services.batch.scores;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreLowValueRule;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Generates the frozen scale of a vertical in ImpactScore version 3 ({@code docs/impactscore/v3-design.md}, section 3)
 * with the real scoring services, called by {@link ImpactScoreSimulationTest} on an export.
 *
 * <p>Two scoring runs of the same products, in version 3:
 * <ol>
 * <li>the bounds: each criterion is normalised as {@code v3.criteriaScoring}, else its attribute, says, and the bounds the
 * strategy applied are kept, rounded;</li>
 * <li>the low values: the products are scored between these bounds, and the rule reads the known notes of the rated
 * products only. The low value of a criterion changes neither these notes nor which products are rated.</li>
 * </ol>
 */
final class ImpactScoreScaleGenerator {

	private static final Logger LOGGER = LoggerFactory.getLogger(ImpactScoreScaleGenerator.class);

	/** Decimals kept in the file: bounds in the unit of the criterion, low values on the 0 to 5 scale. */
	private static final int BOUND_DECIMALS = 6;
	private static final int LOW_VALUE_DECIMALS = 4;

	private ImpactScoreScaleGenerator() {
	}

	/**
	 * What the file says of its origin.
	 *
	 * @param rule        rule of the low values
	 * @param source      the data, for the reader
	 * @param exportDate  date of the data, {@code yyyy-MM-dd}
	 * @param provisional {@code false} for a production export only
	 */
	record Origin(ImpactScoreLowValueRule rule, String source, String exportDate, boolean provisional) {
	}

	/**
	 * What the generation found on a criterion, for the report.
	 *
	 * @param bestKnown     best known note of the rated products
	 * @param unknown       rated products whose value is unknown: they take the low value
	 * @param notApplicable rated products the criterion does not apply to
	 * @param p25IsBest     whether the first quartile equals the best known note: with {@code P25}, not saying is then
	 *                      worth the best value
	 */
	record CriterionReport(String criterion, double weight, double min, double max, double p25, double lowValue,
			double bestKnown, int known, int unknown, int notApplicable, boolean p25IsBest) {
	}

	/** The scale and what was found on each criterion, in the order of the file. */
	record Generated(ImpactScoreScale scale, List<CriterionReport> criteria) {
	}

	/**
	 * Generates the scale of a vertical. The scores of the products are overwritten.
	 *
	 * @param cohort   products the batch would score: with offers, not excluded in version 3
	 * @param vertical the vertical, in version 3; its scale is replaced by the generated one
	 * @param origin   what the file says of its origin
	 * @return the scale and its report
	 * @throws IllegalStateException when a weighted criterion has no known value among the rated products, or no bounds
	 */
	static Generated generate(Collection<Product> cohort, VerticalConfig vertical, Origin origin) {
		return generate(cohort, ImpactScoreModels.NONE, vertical, origin);
	}

	/**
	 * Generates the scale of a vertical scored by model (GOU-5878): the pages of one model give one value per criterion
	 * and count once in the bounds, the low values and the counts, as in the batch.
	 *
	 * @param models the models of the vertical, built with the pages without offers, which the cohort leaves out
	 */
	static Generated generate(Collection<Product> cohort, ImpactScoreModels models, VerticalConfig vertical,
			Origin origin) {
		ImpactScoreConfig config = vertical.getImpactScoreConfig();
		if (!config.isV3Active()) {
			throw new IllegalStateException(vertical.getId() + " is not in version 3");
		}
		Map<String, Double> weights = new TreeMap<>();
		config.getV3().getCriteriasPonderation().forEach((criterion, weight) -> {
			if (weight != null && weight > 0.0) {
				weights.put(criterion, weight);
			}
		});

		Map<String, AppliedScale> applied = new ScoringBatchedAggregator(
				List.of(new CleanScoreAggregationService(LOGGER), new ChosenBounds(models)), models).score(cohort, vertical);
		ImpactScoreScale scale = new ImpactScoreScale();
		Map<String, ImpactScoreScale.Criterion> criteria = new TreeMap<>();
		weights.keySet().forEach(criterion -> criteria.put(criterion, bounds(vertical.getId(), criterion,
				applied.get(criterion))));
		scale.setVertical(vertical.getId());
		scale.setProvisional(origin.provisional());
		scale.setSource(origin.source());
		scale.setExportDate(origin.exportDate());
		scale.setLowValueRule(origin.rule());
		scale.setCriteria(new LinkedHashMap<>(criteria));
		config.setScale(scale);

		new ScoringBatchedAggregator(List.of(new CleanScoreAggregationService(LOGGER),
				new Attribute2ScoreAggregationService(LOGGER, models), new EcoScoreAggregationService(LOGGER)), models)
				.score(cohort, vertical);
		List<Product> rated = models.counted(cohort).stream()
				.filter(p -> ImpactScoreMeta.Status.RATED.name().equals(p.getImpactScoreMeta().getStatus())).toList();
		scale.setRatedCount(rated.size());

		List<CriterionReport> reports = new ArrayList<>();
		weights.forEach((criterion, weight) -> {
			List<Double> known = rated.stream().map(p -> p.getScores().get(criterion)).filter(score -> score != null)
					.map(Score::getRelativ).map(relativ -> relativ.getValue()).sorted().toList();
			if (known.isEmpty()) {
				throw new IllegalStateException(vertical.getId() + ": no known value of " + criterion + " among the "
						+ rated.size() + " rated products, no scale can be generated");
			}
			int notApplicable = (int) rated.stream().filter(p -> config.isNotApplicable(criterion, p)).count();
			double p25 = quantile(known, 0.25);
			boolean p25IsBest = p25 == known.getLast();
			ImpactScoreScale.Criterion entry = criteria.get(criterion);
			entry.setLowValue(rounded(lowValue(origin.rule(), known), LOW_VALUE_DECIMALS));
			entry.setKnownCount(known.size());
			reports.add(new CriterionReport(criterion, weight, entry.getMin(), entry.getMax(), p25, entry.getLowValue(),
					known.getLast(), known.size(), rated.size() - known.size() - notApplicable, notApplicable, p25IsBest));
		});
		config.refreshScaleRevision(vertical.getAttributesConfig());
		return new Generated(scale, reports);
	}

	private static ImpactScoreScale.Criterion bounds(String verticalId, String criterion, AppliedScale applied) {
		if (applied == null) {
			throw new IllegalStateException(verticalId + ": no known value of " + criterion
					+ " in the export, no scale can be generated");
		}
		if (applied.lowerBound() == null || applied.upperBound() == null) {
			throw new IllegalStateException(verticalId + ": " + applied.method() + " gives no bounds to freeze for "
					+ criterion + " (one distinct value, or a method without linear bounds)");
		}
		ImpactScoreScale.Criterion ret = new ImpactScoreScale.Criterion();
		ret.setMin(rounded(applied.lowerBound(), BOUND_DECIMALS));
		ret.setMax(rounded(applied.upperBound(), BOUND_DECIMALS));
		ret.setLowValue(0.0);
		if (ret.getMin() >= ret.getMax()) {
			throw new IllegalStateException(verticalId + ": " + criterion + " has one distinct value, " + ret.getMin()
					+ ", no scale can be generated");
		}
		return ret;
	}

	/**
	 * The low value of a criterion.
	 *
	 * @param known the known notes of the rated products, ascending, at least one
	 */
	static double lowValue(ImpactScoreLowValueRule rule, List<Double> known) {
		double p25 = quantile(known, 0.25);
		return switch (rule) {
			case P25 -> p25;
			case WORST_QUARTER_MEAN -> worstQuarterMean(known);
			case P25_ELSE_MEAN -> p25 == known.getLast() ? worstQuarterMean(known) : p25;
		};
	}

	/** Mean of the lowest quarter, its size rounded up: one value at least. */
	private static double worstQuarterMean(List<Double> known) {
		return known.subList(0, (known.size() + 3) / 4).stream().mapToDouble(Double::doubleValue).average().orElseThrow();
	}

	/** Same linear interpolation as {@code p25Relative} in the daily scale file ({@code ImpactScoreHistoryWriter}). */
	private static double quantile(List<Double> sorted, double q) {
		double rank = q * (sorted.size() - 1);
		int low = (int) Math.floor(rank);
		int high = (int) Math.ceil(rank);
		return sorted.get(low) + (sorted.get(high) - sorted.get(low)) * (rank - low);
	}

	private static double rounded(double value, int decimals) {
		return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP).doubleValue();
	}

	/**
	 * The text of a scale file: same scale, same text. Neither the instant nor the machine is written.
	 *
	 * @param scale   the scale
	 * @param command the command that generates the file, without any local path, one line of the comment per line
	 */
	static String yaml(ImpactScoreScale scale, List<String> command) {
		StringBuilder yaml = new StringBuilder();
		yaml.append("# Frozen scale of ImpactScore version 3, generated: never edited by hand (docs/impactscore/v3-design.md).\n");
		if (scale.getProvisional()) {
			yaml.append("# Provisional: not a production export. No vertical can be in version 3 with it.\n");
		}
		command.forEach(line -> yaml.append("# ").append(line).append('\n'));
		yaml.append("vertical: ").append(scale.getVertical()).append('\n');
		yaml.append("provisional: ").append(scale.getProvisional()).append('\n');
		yaml.append("source: \"").append(scale.getSource().replace("\\", "\\\\").replace("\"", "\\\"")).append("\"\n");
		yaml.append("exportDate: ").append(scale.getExportDate()).append('\n');
		yaml.append("lowValueRule: ").append(scale.getLowValueRule()).append('\n');
		yaml.append("ratedCount: ").append(scale.getRatedCount()).append('\n');
		yaml.append("criteria:\n");
		new TreeMap<>(scale.getCriteria()).forEach((criterion, entry) -> yaml.append("  ").append(criterion).append(": {min: ")
				.append(plain(entry.getMin())).append(", max: ").append(plain(entry.getMax())).append(", lowValue: ")
				.append(plain(entry.getLowValue())).append(", knownCount: ").append(entry.getKnownCount()).append("}\n"));
		return yaml.toString();
	}

	private static String plain(double value) {
		String text = BigDecimal.valueOf(value).stripTrailingZeros().toPlainString();
		return text.contains(".") ? text : text + ".0";
	}

	/** The scoring of the attributes in version 3, normalised as the configuration chooses instead of the frozen scale. */
	private static final class ChosenBounds extends Attribute2ScoreAggregationService {

		private final Map<String, AttributeConfig> chosen = new HashMap<>();

		private ChosenBounds(ImpactScoreModels models) {
			super(LOGGER, models);
		}

		@Override
		protected AttributeConfig effectiveScoring(String scoreName, VerticalConfig vConf) {
			return chosen.computeIfAbsent(scoreName, key -> {
				AttributeConfig attribute = vConf.getAttributesConfig().getAttributeConfigByKey(key);
				ScoreScoringConfig scoring = vConf.getImpactScoreConfig().getV3().getCriteriaScoring().get(key);
				return attribute == null || scoring == null ? attribute
						: withNormalization(attribute, scoring.getNormalization());
			});
		}

		@Override
		protected boolean hasFrozenScale(String scoreName, VerticalConfig vConf) {
			return false;
		}
	}
}
