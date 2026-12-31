package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreScaleGenerator.CriterionReport;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreScaleGenerator.Generated;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreScaleGenerator.Origin;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeComparisonRule;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreLowValueRule;
import org.open4goods.model.vertical.ImpactScorePositionLabel;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ImpactScoreV3Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationMethod;
import org.open4goods.model.vertical.scoring.ScoreNormalizationParams;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.ImpactScoreMethodology;

/**
 * GOU-5820: the frozen scale of a vertical (design {@code docs/impactscore/v3-design.md}, section 3) on two criteria:
 * A, weighted 0.7, higher is better, between its observed values; B, weighted 0.3, lower is better, between 0 and 10.
 */
class ImpactScoreScaleGeneratorTest {

	@Test
	void theScaleIsReadFromTheCohortAndTheLowValuesFromTheRatedProducts() {
		Generated generated = generate(cohort(), ImpactScoreLowValueRule.P25);

		ImpactScoreScale scale = generated.scale();
		assertThat(scale.getRatedCount()).as("the product with B alone is not rated").isEqualTo(6);
		assertThat(scale.getCriteria().get("A").getMin()).isEqualTo(0.0);
		assertThat(scale.getCriteria().get("A").getMax()).isEqualTo(4.0);
		assertThat(scale.getCriteria().get("B").getMax()).isEqualTo(10.0);
		CriterionReport a = generated.criteria().getFirst();
		assertThat(a.criterion()).isEqualTo("A");
		assertThat(a.known()).isEqualTo(6);
		assertThat(a.unknown()).isZero();
		assertThat(a.p25IsBest()).isFalse();
		CriterionReport b = generated.criteria().getLast();
		assertThat(b.known()).as("rated products only").isEqualTo(5);
		assertThat(b.unknown()).isEqualTo(1);
		assertThat(b.bestKnown()).isEqualTo(5.0);
		assertThat(b.p25IsBest()).as("reported: not giving B is worth its best value").isTrue();
		assertThat(scale.getCriteria().get("B").getKnownCount()).isEqualTo(5);
	}

	/** Notes of A: 0, 1.25, 2.5, 3.75, 5, 5. Notes of B: 0, 5, 5, 5, 5, whose first quartile is the best note. */
	@ParameterizedTest
	@CsvSource({"P25, 1.5625, 5.0", "WORST_QUARTER_MEAN, 0.625, 2.5", "P25_ELSE_MEAN, 1.5625, 2.5"})
	void theLowValueFollowsTheRule(ImpactScoreLowValueRule rule, double a, double b) {
		ImpactScoreScale scale = generate(cohort(), rule).scale();

		assertThat(scale.getLowValueRule()).isEqualTo(rule);
		assertThat(scale.getCriteria().get("A").getLowValue()).isEqualTo(a);
		// Not 4, the mean of all the known notes
		assertThat(scale.getCriteria().get("B").getLowValue()).isEqualTo(b);
	}

	@Test
	void theSameProductsGiveTheSameFileWhateverTheirOrder() {
		List<Product> shuffled = new ArrayList<>(cohort());
		Collections.shuffle(shuffled, new Random(5820));

		String expected = file(cohort());
		assertThat(file(cohort())).isEqualTo(expected);
		assertThat(file(shuffled)).isEqualTo(expected);
		assertThat(expected).contains("# Provisional", "# the command", "  A: {min: 0.0, max: 4.0, lowValue: 1.5625, knownCount: 6}");
	}

	@Test
	void theFileReadBackIsAValidScale() throws Exception {
		VerticalConfig vertical = vertical();
		ImpactScoreConfig config = vertical.getImpactScoreConfig();
		ImpactScoreScaleGenerator.generate(cohort(), vertical, origin(ImpactScoreLowValueRule.P25));
		String revision = config.getScaleRevision();

		ImpactScoreScale read = new SerialisationService().fromYaml(file(cohort()), ImpactScoreScale.class);
		assertThat(read).usingRecursiveComparison().isEqualTo(config.getScale());
		config.setScale(read);
		config.refreshScaleRevision(vertical.getAttributesConfig());
		assertThat(config.getScaleRevision()).isEqualTo(revision);
		assertThat(ImpactScoreMethodology.blockingErrors(config, vertical, true)).isEmpty();
		assertThat(ImpactScoreMethodology.blockingErrors(config, vertical)).singleElement().asString()
				.contains("provisional");
	}

	@Test
	void aCriterionWithoutKnownValuesOrSpreadHasNoScale() {
		assertRefused(List.of(product(1, 1.0, null), product(2, 2.0, null)), "test: no known value of B");
		assertRefused(List.of(product(1, 1.0, null), product(2, 2.0, null), product(3, null, 5.0)),
				"no known value of B among the 2 rated products");
		assertRefused(List.of(product(1, 1.0, 5.0), product(2, 1.0, 6.0)), "for A (one distinct value");
	}

	private static void assertRefused(List<Product> cohort, String expected) {
		assertThatThrownBy(() -> generate(cohort, ImpactScoreLowValueRule.P25)).isInstanceOf(IllegalStateException.class)
				.hasMessageContaining(expected);
	}

	private static Generated generate(List<Product> cohort, ImpactScoreLowValueRule rule) {
		return ImpactScoreScaleGenerator.generate(cohort, vertical(), origin(rule));
	}

	private static String file(List<Product> cohort) {
		return ImpactScoreScaleGenerator.yaml(generate(cohort, ImpactScoreLowValueRule.P25).scale(), List.of("the command"));
	}

	private static Origin origin(ImpactScoreLowValueRule rule) {
		return new Origin(rule, "a \"test\"", "2026-12-27", true);
	}

	/** Five products with both criteria, one without B, one with B alone (below the coverage threshold). */
	private static List<Product> cohort() {
		return List.of(product(1, 0.0, 10.0), product(2, 1.0, 0.0), product(3, 2.0, 0.0), product(4, 3.0, 0.0),
				product(5, 4.0, 0.0), product(6, 4.0, null), product(7, null, 10.0));
	}

	private static Product product(long id, Double a, Double b) {
		Product product = new Product(id);
		if (a != null) {
			product.getAttributes().getIndexed().put("A", new IndexedAttribute("A", a.toString()));
		}
		if (b != null) {
			product.getAttributes().getIndexed().put("B", new IndexedAttribute("B", b.toString()));
		}
		return product;
	}

	private static VerticalConfig vertical() {
		ImpactScoreV2Config v2 = new ImpactScoreV2Config();
		v2.setCriteriasPonderation(Map.of("A", 0.7, "B", 0.3));
		v2.setMinRealWeightCoverage(0.5);
		v2.setPositionLabels(List.of(new ImpactScorePositionLabel("best", 0.0)));
		ScoreNormalizationParams zeroToTen = new ScoreNormalizationParams();
		zeroToTen.setFixedMin(0.0);
		zeroToTen.setFixedMax(10.0);
		ImpactScoreV3Config v3 = new ImpactScoreV3Config();
		v3.setCriteriasPonderation(Map.of("A", 0.7, "B", 0.3));
		v3.setCriteriaScoring(Map.of("A", scoring(ScoreNormalizationMethod.MINMAX_OBSERVED, null),
				"B", scoring(ScoreNormalizationMethod.MINMAX_FIXED, zeroToTen)));
		ImpactScoreConfig config = new ImpactScoreConfig();
		config.setCriteriasPonderation(Map.of("A", 0.7, "B", 0.3));
		config.setV2(v2);
		config.setV3(v3);
		config.setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V3);

		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("test");
		vertical.setAttributesConfig(new AttributesConfig(List.of(attribute("A", AttributeComparisonRule.GREATER),
				attribute("B", AttributeComparisonRule.LOWER))));
		vertical.setImpactScoreConfig(config);
		return vertical;
	}

	private static ScoreScoringConfig scoring(ScoreNormalizationMethod method, ScoreNormalizationParams params) {
		ScoreNormalizationConfig normalization = new ScoreNormalizationConfig();
		normalization.setMethod(method);
		normalization.setParams(params);
		ScoreScoringConfig scoring = new ScoreScoringConfig();
		scoring.setNormalization(normalization);
		return scoring;
	}

	private static AttributeConfig attribute(String key, AttributeComparisonRule better) {
		AttributeConfig attribute = new AttributeConfig();
		attribute.setKey(key);
		attribute.setAsScore(true);
		attribute.setFilteringType(AttributeType.NUMERIC);
		attribute.setImpactBetterIs(better);
		attribute.setUserBetterIs(better);
		return attribute;
	}
}
