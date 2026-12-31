package org.open4goods.api.services.aggregation.services.batch.scores.normalization;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationMethod;
import org.open4goods.model.vertical.scoring.ScoreNormalizationParams;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;

/**
 * The bounds a strategy reports for the ImpactScore scale file (GOU-5818) are the ones {@code normalize} applies: the
 * lower bound gives the scale minimum, the upper bound the scale maximum.
 */
class NormalizationStrategyBoundsTest {

	private static final List<Double> VALUES = List.of(1.0, 2.0, 2.0, 3.0, 5.0, 8.0, 13.0, 21.0, 34.0, 55.0);

	@Test
	void reportedBoundsAreTheAppliedOnes() throws ValidationException {
		NormalizationContext context = context();
		for (ScoreNormalizationMethod method : List.of(ScoreNormalizationMethod.SIGMA,
				ScoreNormalizationMethod.MINMAX_FIXED, ScoreNormalizationMethod.MINMAX_OBSERVED,
				ScoreNormalizationMethod.MINMAX_QUANTILE)) {
			NormalizationStrategy strategy = NormalizationStrategyFactory.strategyFor(method);
			AttributeConfig config = config(method);

			ScaleBounds bounds = strategy.bounds(context, config);

			assertThat(bounds).as("%s", method).isNotNull();
			assertThat(bounds.upper()).as("%s", method).isGreaterThan(bounds.lower());
			assertThat(strategy.normalize(bounds.lower(), context, config).value()).as("%s at lower", method)
					.isCloseTo(0.0, within(1e-9));
			assertThat(strategy.normalize(bounds.upper(), context, config).value()).as("%s at upper", method)
					.isCloseTo(5.0, within(1e-9));
			double middle = (bounds.lower() + bounds.upper()) / 2.0;
			assertThat(strategy.normalize(middle, context, config).value()).as("%s at middle", method)
					.isCloseTo(2.5, within(1e-9));
		}
	}

	@Test
	void quantileBoundsFollowTheConfiguredQuantiles() {
		ScaleBounds bounds = NormalizationStrategyFactory.strategyFor(ScoreNormalizationMethod.MINMAX_QUANTILE)
				.bounds(context(), config(ScoreNormalizationMethod.MINMAX_QUANTILE));

		// 10 values, rounded index: q 0.1 -> index 1 (2.0), q 0.9 -> index 8 (34.0)
		assertThat(bounds).isEqualTo(new ScaleBounds(2.0, 34.0));
	}

	@Test
	void noBoundsWithoutLinearScaleOrOnADegenerateDistribution() {
		Cardinality flat = new Cardinality();
		flat.increment(4.0);
		flat.increment(4.0);
		NormalizationContext degenerate = new NormalizationContext(flat, Map.of(4.0, 2));

		assertThat(NormalizationStrategyFactory.strategyFor(ScoreNormalizationMethod.SIGMA).bounds(degenerate, null))
				.isNull();
		assertThat(NormalizationStrategyFactory.strategyFor(ScoreNormalizationMethod.MINMAX_OBSERVED)
				.bounds(degenerate, null)).isNull();
		assertThat(NormalizationStrategyFactory.strategyFor(ScoreNormalizationMethod.MINMAX_QUANTILE)
				.bounds(degenerate, config(ScoreNormalizationMethod.MINMAX_QUANTILE))).isNull();
		assertThat(NormalizationStrategyFactory.strategyFor(ScoreNormalizationMethod.MINMAX_FIXED)
				.bounds(context(), null)).as("no fixed bounds configured").isNull();
		assertThat(NormalizationStrategyFactory.strategyFor(ScoreNormalizationMethod.PERCENTILE)
				.bounds(context(), null)).isNull();
	}

	private static NormalizationContext context() {
		Cardinality cardinality = new Cardinality();
		Map<Double, Integer> frequencies = new HashMap<>();
		VALUES.forEach(value -> {
			cardinality.increment(value);
			frequencies.merge(value, 1, Integer::sum);
		});
		return new NormalizationContext(cardinality, frequencies);
	}

	private static AttributeConfig config(ScoreNormalizationMethod method) {
		ScoreNormalizationParams params = new ScoreNormalizationParams();
		params.setFixedMin(0.0);
		params.setFixedMax(40.0);
		params.setQuantileLow(0.1);
		params.setQuantileHigh(0.9);
		params.setSigmaK(1.5);
		ScoreNormalizationConfig normalization = new ScoreNormalizationConfig();
		normalization.setMethod(method);
		normalization.setParams(params);
		ScoreScoringConfig scoring = new ScoreScoringConfig();
		scoring.setNormalization(normalization);
		AttributeConfig config = new AttributeConfig();
		config.setScoring(scoring);
		return config;
	}
}
