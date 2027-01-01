package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;

/**
 * GOU-4405: the scoring service writes {@code BRAND_RELIABILITY} only in the verticals of the flag, with its source,
 * and never imputes it. The value rules are those of {@link BrandReliabilityResolverTest}.
 */
class BrandReliabilityAggregationServiceTest {

	private static final String REFERENTIAL = """
			{ "version": 3,
			  "serviceBarometerEditions": [ { "edition": "2026", "publishedAt": "%s",
			    "families": [ { "family": "lave-vaisselle", "verticalIds": ["dishwasher"] } ] } ],
			  "brands": [ { "canonicalName": "ACME", "serviceBarometer": [ { "edition": "2026",
			    "family": "lave-vaisselle", "reliability": 160, "url": "https://example.org/acme",
			    "retrievedAt": "2026-12-16" } ] } ] }
			""";

	/** Published a month ago: in force whenever the test runs. */
	private static final String PUBLISHED_AT = LocalDate.now().minusMonths(1).toString();

	private final BrandService brandService;

	BrandReliabilityAggregationServiceTest() throws Exception {
		brandService = new BrandService(null, new SerialisationService(), () -> REFERENTIAL.formatted(PUBLISHED_AT),
				id -> "{}");
	}

	@Test
	void theScoreCarriesTheValueAndItsSource() {
		Product product = product(1L, "ACME");

		score(new BrandReliabilityFlag(Set.of("dishwasher"), Set.of()), product);

		Score score = product.getScores().get(BrandReliabilityAggregationService.SCORE_NAME);
		assertThat(score.getValue()).isEqualTo(160.0);
		assertThat(score.getAbsolute().getValue()).isEqualTo(160.0);
		assertThat(score.getMetadatas()).containsEntry("edition", "2026").containsEntry("publishedAt", PUBLISHED_AT)
				.containsEntry("family", "lave-vaisselle").containsEntry("url", "https://example.org/acme")
				.containsEntry("retrievedAt", "2026-12-16");
	}

	/** GOU-5878: a page whose brand is not in the referential takes the value of the other page of its model. */
	@Test
	void thePagesOfAModelShareTheValue() {
		Product known = product(1L, "ACME");
		Product unknown = product(2L, "NOT A REFERENTIAL BRAND");
		Product alone = product(3L, "NOT A REFERENTIAL BRAND");
		VerticalConfig vertical = vertical();
		vertical.setImpactScoreConfig(new ImpactScoreConfig());
		List.of(known, unknown).forEach(page -> {
			ProductModelGroup group = new ProductModelGroup();
			group.setVertical("dishwasher");
			group.setRelation(ProductModelGroup.Relation.SAME_PRODUCT);
			group.setConfidence(ProductModelGroup.Confidence.CERTAIN);
			group.setHeadId(1L);
			page.setVertical("dishwasher");
			page.setModelGroup(group);
		});

		score(new BrandReliabilityFlag(Set.of("dishwasher"), Set.of()),
				ImpactScoreModels.of(List.of(known, unknown, alone), vertical), known, unknown, alone);

		Score shared = unknown.getScores().get(BrandReliabilityAggregationService.SCORE_NAME);
		assertThat(shared.getValue()).isEqualTo(160.0);
		assertThat(shared.getMetadatas()).containsEntry("edition", "2026")
				.containsEntry(Score.TWIN_GTIN_METADATA, known.gtin()).doesNotContainKey(Score.TWIN_SOURCE_METADATA);
		assertThat(known.getScores().get(BrandReliabilityAggregationService.SCORE_NAME).getMetadatas())
				.doesNotContainKey(Score.TWIN_GTIN_METADATA);
		assertThat(alone.getScores()).isEmpty();
	}

	@Test
	void outsideTheFlagNothingIsWritten() {
		Product disabled = product(1L, "ACME");
		Product otherVertical = product(2L, "ACME");

		score(BrandReliabilityFlag.DISABLED, disabled);
		score(new BrandReliabilityFlag(Set.of("tv"), Set.of()), otherVertical);

		assertThat(disabled.getScores()).isEmpty();
		assertThat(otherVertical.getScores()).isEmpty();
	}

	@Test
	void aProductWithoutValueIsNotImputedEvenInMethodologyV1() {
		Product valued = product(1L, "ACME");
		Product unknown = product(2L, "NOT A REFERENTIAL BRAND");

		// No ImpactScore configuration: methodology V1, where the other scores are imputed
		score(new BrandReliabilityFlag(Set.of("dishwasher"), Set.of()), valued, unknown);

		assertThat(unknown.getScores()).isEmpty();
		Score score = valued.getScores().get(BrandReliabilityAggregationService.SCORE_NAME);
		assertThat(score.getVirtual()).isFalse();
		assertThat(score.getRelativ().getValue()).isNotNull();
		assertThat(score.getRanking()).isZero();
	}

	@Test
	void flagParsesTheVerticalsAndRefusesAnUnknownOne() {
		BrandReliabilityFlag flag = BrandReliabilityFlag.parse(" dishwasher , tv ", "PROLINE, House Brand Darty",
				id -> !id.equals("unknown"));

		assertThat(flag.verticals()).containsExactlyInAnyOrder("dishwasher", "tv");
		assertThat(flag.excludedBrands()).containsExactlyInAnyOrder("PROLINE", "House Brand Darty");
		assertThat(BrandReliabilityFlag.parse("", null, id -> true).verticals()).isEmpty();
		assertThat(BrandReliabilityFlag.parse(" None ", null, id -> true).verticals()).isEmpty();
		assertThatThrownBy(() -> BrandReliabilityFlag.parse("dishwasher,unknown", "", id -> !id.equals("unknown")))
				.isInstanceOf(IllegalStateException.class).hasMessageContaining("unknown");
	}

	private void score(BrandReliabilityFlag flag, Product... products) {
		score(flag, ImpactScoreModels.NONE, products);
	}

	private static VerticalConfig vertical() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("dishwasher");
		return vertical;
	}

	private void score(BrandReliabilityFlag flag, ImpactScoreModels models, Product... products) {
		BrandReliabilityAggregationService service = new BrandReliabilityAggregationService(
				LoggerFactory.getLogger(BrandReliabilityAggregationServiceTest.class), brandService, flag, models);
		VerticalConfig vertical = vertical();
		List<Product> batch = List.of(products);
		service.init(batch);
		batch.forEach(product -> service.onProduct(product, vertical));
		service.done(batch, vertical);
	}

	private static Product product(long id, String brand) {
		Product product = new Product(id);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
		return product;
	}
}
