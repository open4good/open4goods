package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.aggregator.ScoringBatchedAggregator;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4622: the oven V2 matrix rates the consumption of a gas oven on the electric reference of its volume
 * ({@code OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT}), not its gas kWh against the electric kWh of the others. Runs
 * the real scoring chain on the real oven configuration (V2 is the active version of oven).
 */
class OvenElectricEquivalentCriterionTest {

	private static final String CRITERION = "OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT";
	private static final String CONSUMPTION = "OVEN_ENERGY_CONSUMPTION_CYCLE";

	/** AIRLUX CC902GTBK3 (EPREL 208898): gas, 109 L, 2.18 kWh per cycle, efficiency index 94.4. */
	private static final long GAS = 8054383965083L;
	private static final long GAS_WITHOUT_VOLUME = 2L;
	private static final long WITHOUT_ENERGY_TYPE = 3L;
	/** An electric oven of the same volume and the same index: 0.944 x (0.0042 x 109 + 0.55) = 0.951 kWh. */
	private static final long ELECTRIC_SAME_INDEX = 4L;

	private static VerticalConfig oven;

	@BeforeAll
	static void loadOven() {
		oven = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver()).getConfigById("oven");
		assertThat(oven.getImpactScoreConfig().isAtLeastV2()).isTrue();
	}

	@Test
	void aGasOvenIsRatedOnTheElectricReferenceOfItsVolume() {
		List<Product> products = new ArrayList<>();
		products.add(oven(GAS, "2.18", "109", "GAS"));
		products.add(oven(GAS_WITHOUT_VOLUME, "2.18", null, "GAS"));
		products.add(oven(WITHOUT_ENERGY_TYPE, "0.8", "70", null));
		products.add(oven(ELECTRIC_SAME_INDEX, "0.951", "109", "ELECTRIC"));
		// Electric ovens spreading the bounds of the criterion
		for (int i = 0; i < 20; i++) {
			products.add(oven(100 + i, String.valueOf(0.5 + i * 0.03), "70", "ELECTRIC"));
		}

		score(products);

		// 2.18 x (0.0042 x 109 + 0.55) / ((0.044 x 109 + 3.53) / 3.6)
		Score gas = product(products, GAS).getScores().get(CRITERION);
		assertThat(gas.getAbsolute().getValue()).isCloseTo(2.18 * 1.0078 / (8.326 / 3.6), within(1e-9));
		assertThat(gas.getMetadatas()).containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA,
				CONSUMPTION + ",OVEN_CAPACITY,OVEN_ENERGY_TYPE");
		// Same note as the electric oven of the same volume and index, and no longer the worst of the cohort
		Score electric = product(products, ELECTRIC_SAME_INDEX).getScores().get(CRITERION);
		assertThat(electric.getAbsolute().getValue()).isEqualTo(0.951);
		assertThat(electric.getMetadatas()).containsEntry(Attribute2ScoreAggregationService.SCORE_SOURCE_METADATA,
				CONSUMPTION);
		assertThat(gas.getRelativ().getValue()).isCloseTo(electric.getRelativ().getValue(), within(0.02))
				.isGreaterThan(0.0);
		assertThat(product(products, GAS).getImpactScoreMeta().getRealCriteria()).contains(CRITERION)
				.doesNotContain(CONSUMPTION);

		// Without the volume of a gas oven, or without an energy type: absent, never the raw kWh
		for (long id : List.of(GAS_WITHOUT_VOLUME, WITHOUT_ENERGY_TYPE)) {
			assertThat(product(products, id).getScores()).as("scores of %s", id).doesNotContainKey(CRITERION);
		}
	}

	private static Product oven(long id, String kwh, String litres, String energy) {
		Product product = new Product(id);
		index(product, CONSUMPTION, kwh);
		index(product, "OVEN_CAPACITY", litres);
		index(product, "OVEN_ENERGY_TYPE", energy);
		index(product, "CLASSE_ENERGY", "A");
		return product;
	}

	private static void index(Product product, String key, String value) {
		if (value != null) {
			product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value));
		}
	}

	private static void score(List<Product> products) {
		var logger = LoggerFactory.getLogger(OvenElectricEquivalentCriterionTest.class);
		List<AbstractAggregationService> services = new ArrayList<>();
		services.add(new CleanScoreAggregationService(logger));
		services.add(new Attribute2ScoreAggregationService(logger));
		services.add(new BrandScoresAggregationService(logger, mock(BrandService.class)));
		services.add(new DataCompletion2ScoreAggregationService(logger));
		services.add(new EcoScoreAggregationService(logger));
		services.add(new ParticipatingScoresAggregationService(logger));
		new ScoringBatchedAggregator(services).score(products, oven);
	}

	private static Product product(List<Product> products, long id) {
		return products.stream().filter(product -> product.getId() == id).findFirst().orElseThrow();
	}
}
