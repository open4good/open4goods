package org.open4goods.api.services.aggregation.services.batch.scores;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreModels.Value;
import org.open4goods.api.services.aggregation.services.realtime.AttributeRealtimeAggregationService;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The value of a model for each criterion (GOU-5878), on the shipped matrix of the dishwashers in version 3 and invented
 * values. The batch itself is in {@link ImpactScoreRealVerticalsTest}.
 */
class ImpactScoreModelsTest {

	private static final VerticalConfig DISHWASHER = new VerticalsConfigService(new SerialisationService(),
			mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver(), "dishwasher:3", Set.of(),
			Set.of(), true).getConfigById("dishwasher");

	/** One page per cell, by GTIN: {@code value@datasource+datasource}, or nothing when the page has no value. */
	@ParameterizedTest(name = "{0} {1} -> {2}")
	@CsvSource(delimiter = '|', textBlock = """
			WARRANTY    | 1@eprel ; 2@shop-a                             | 1 | the matrix order, EPREL before a merchant
			WARRANTY    | 2@shop-a ; 1@eprel                             | 1 | whatever the order of the pages
			WARRANTY    | 1@eprel ; 2@shop-a+shop-b+shop-c ; 2@shop-d    | 1 | a better source beats any number of pages
			WARRANTY    | ; 2@shop-a                                     | 2 | a page without value gives nothing
			WARRANTY    | 5@icecat.biz ; 2@shop-a                        | 5 | the matrix order again, unlike on a single page
			NOISE_LEVEL | 40@shop-a ; 40@shop-a ; 44@shop-b+shop-c+shop-d | 40 | the value most pages give
			NOISE_LEVEL | 40@shop-a+shop-b ; 44@shop-c                   | 40 | then the one with the most sources
			NOISE_LEVEL | 40@shop-a ; 44@shop-b                          | 44 | then the least favourable, lower is better
			NOISE_LEVEL | 44@shop-b ; 40@shop-a                          | 44 | whatever the order of the pages
			WARRANTY    | 2@shop-a ; 5@shop-b                            | 2 | then the least favourable, higher is better
			NOISE_LEVEL | 40@ ; 44@                                      | 44 | values written before the sources were kept
			NOISE_LEVEL | ;                                              |   | unknown when no page has a value
			""")
	void theValueOfAModelFollowsTheSourcesThenTheFrequencyThenTheLeastFavourable(String criterion, String cells,
			Double expected, String why) {
		String[] pagesOfModel = cells.split(";", -1);
		Product[] pages = new Product[pagesOfModel.length];
		for (int i = 0; i < pages.length; i++) {
			pages[i] = page(i);
			String[] cell = pagesOfModel[i].trim().split("@", -1);
			if (cell.length == 2) {
				give(pages[i], criterion, cell[0], cell[1].isEmpty() ? new String[0] : cell[1].split("\\+"));
			}
		}

		ImpactScoreModels models = models(pages);

		for (int i = 0; i < pages.length; i++) {
			Value taken = models.taken(pages[i]).get(criterion);
			if (expected == null) {
				assertThat(taken).as(why).isNull();
				continue;
			}
			IndexedAttribute own = pages[i].getAttributes().getIndexed().get(criterion);
			if (own != null && own.getNumericValue().equals(expected)) {
				assertThat(taken).as("page %s already has it: %s", i, why).isNull();
			} else {
				assertThat(taken.raw()).as("page %s: %s", i, why).isEqualTo(expected);
				assertThat(taken.page()).isNotSameAs(pages[i]);
			}
		}
	}

	/**
	 * The same warranties through the real aggregation, in the words of the sources: one year in the EPREL register, two
	 * on a merchant site.
	 */
	@Test
	void theWarrantyOfEprelWinsOverTheOneOfAMerchantOnceAggregated() throws Exception {
		AttributeRealtimeAggregationService aggregation = new AttributeRealtimeAggregationService(mock(BrandService.class),
				LoggerFactory.getLogger(ImpactScoreModelsTest.class), mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
		Product merchant = page(0);
		Product official = page(1);
		raw(merchant, "Garantie", "2 ans", "shop-a");
		raw(official, "MINGUARANTEEDGUARANTEE", "1", "eprel");
		aggregation.onProduct(merchant, DISHWASHER);
		aggregation.onProduct(official, DISHWASHER);
		// The aggregation excludes these pages, which have no brand: an excluded page would give nothing
		List.of(merchant, official).forEach(page -> page.setExcluded(false));
		assertThat(merchant.getAttributes().getIndexed().get("WARRANTY").getNumericValue()).isEqualTo(2.0);
		assertThat(official.getAttributes().getIndexed().get("WARRANTY").getNumericValue()).isEqualTo(1.0);

		ImpactScoreModels models = models(merchant, official);

		Value taken = models.taken(merchant).get("WARRANTY");
		assertThat(taken.raw()).isEqualTo(1.0);
		assertThat(taken.electedFrom()).isEqualTo("eprel");
		assertThat(models.taken(official)).isEmpty();
	}

	/** A merchant gives the same warranty as EPREL: the merchant page is no longer its own source. */
	@Test
	void thePageThatHoldsTheValueFromTheBestSourceGivesItToTheOthers() {
		Product merchant = page(0);
		Product registry = page(1);
		Product later = page(2);
		give(merchant, "WARRANTY", "2", "shop-a");
		give(registry, "WARRANTY", "2", "eprel", "shop-b");
		give(later, "WARRANTY", "2", "eprel");

		ImpactScoreModels models = models(merchant, registry, later);

		Value taken = models.taken(merchant).get("WARRANTY");
		assertThat(taken.page()).as("the lowest GTIN among the pages of the best source").isSameAs(registry);
		assertThat(taken.electedFrom()).isEqualTo("eprel");
		assertThat(taken.datasources()).containsExactlyInAnyOrder("eprel", "shop-b");
		assertThat(models.taken(registry)).isEmpty();
		assertThat(models.taken(later)).isEmpty();
	}

	/** The provenance written by the aggregation wins over the list of datasources, and a value read from a title is last. */
	@Test
	void aValueReadFromATitleComesAfterAnyOther() {
		Product title = page(0);
		Product merchant = page(1);
		give(title, "NOISE_LEVEL", "40", "eprel").setProvenance(
				new ValueProvenance("TITLE_RULES", "eprel", null, null, null, null));
		give(merchant, "NOISE_LEVEL", "44", "shop-a");

		assertThat(models(title, merchant).taken(title).get("NOISE_LEVEL").raw()).isEqualTo(44.0);
	}

	/** Two pages only: what makes one of them leave the model leaves the other alone. */
	@Test
	void onlyThePagesProvenToBeTheSameProductShareAnything() {
		assertThat(shared(page -> { })).isTrue();
		assertThat(shared(page -> page.getModelGroup().setRelation(Relation.UNCERTAIN))).isFalse();
		assertThat(shared(page -> page.getModelGroup().setRelation(Relation.VARIANT))).isFalse();
		assertThat(shared(page -> page.getModelGroup().setConfidence(Confidence.UNPROVEN))).isFalse();
		assertThat(shared(page -> page.getModelGroup().setConfidence(Confidence.CONTRADICTED))).isFalse();
		assertThat(shared(page -> page.setExcluded(true))).as("an excluded page gives nothing").isFalse();
		assertThat(shared(page -> page.setVertical("oven"))).isFalse();
		assertThat(shared(page -> page.getModelGroup().setVertical("oven"))).as("a stale link").isFalse();
		assertThat(shared(page -> page.getModelGroup().setHeadId(5L))).as("another group").isFalse();
		assertThat(shared(page -> page.setModelGroup(null))).isFalse();
	}

	/** GOU-5976: the other colours join the page they were compared with, joined with a twin or alone in its colour. */
	@Test
	void theOtherColoursOfAModelJoinIt() {
		Product steel = page(0);
		Product steelTwin = page(1);
		Product white = page(2);
		Product whiteTwin = page(3);
		give(whiteTwin, "NOISE_LEVEL", "44", "shop-a");

		for (List<Product> sameColor : List.of(List.of(white), List.of(white, whiteTwin))) {
			link(sameColor.toArray(Product[]::new));
			if (sameColor.size() == 1) {
				white.getModelGroup().setRelation(Relation.UNCERTAIN);
				otherColor(whiteTwin, white);
			}
			otherColor(steel, white);
			otherColor(steelTwin, white);
			// The other colours come first: the order of the pages does not matter
			ImpactScoreModels models = ImpactScoreModels.of(List.of(steel, steelTwin, whiteTwin, white), DISHWASHER);

			assertThat(models.size()).isEqualTo(1);
			assertThat(models.pageCount()).isEqualTo(4);
			assertThat(models.pages(white)).containsExactly(steel, steelTwin, white, whiteTwin);
			assertThat(List.of(steel, steelTwin, white)).allSatisfy(page -> {
				assertThat(models.id(page)).isEqualTo(steel.gtin());
				assertThat(models.taken(page).get("NOISE_LEVEL").raw()).isEqualTo(44.0);
			});
			assertThat(models.counted(List.of(white, steelTwin, steel))).as("lowest GTIN of the heads")
					.containsExactly(steel);
		}
	}

	/** GOU-5976: what keeps a page in another colour out of the model. */
	@Test
	void onlyAPageThatDiffersByItsColourAloneJoinsAnotherColour() {
		assertThat(colorShared((white, steel) -> { })).isTrue();
		assertThat(colorShared((white, steel) -> steel.getModelGroup().setConfidence(Confidence.UNPROVEN))).isFalse();
		assertThat(colorShared((white, steel) -> steel.getModelGroup().setEvidence(List.of(
				new Evidence(EvidenceKind.MEASURE, "LITRES", "300", "250", white.gtin()),
				steel.getModelGroup().getEvidence().getLast())))).as("another volume too").isFalse();
		assertThat(colorShared((white, steel) -> steel.getModelGroup().setEvidence(List.of(
				new Evidence(EvidenceKind.CORRECTION, "SEPARATE", "proof", null, white.gtin()))))).isFalse();
		assertThat(colorShared((white, steel) -> steel.setExcluded(true))).isFalse();
		assertThat(colorShared((white, steel) -> white.setExcluded(true))).as("nothing left to join").isFalse();
		assertThat(colorShared((white, steel) -> white.setModelGroup(null))).isFalse();
		assertThat(colorShared((white, steel) -> white.getModelGroup().setConfidence(Confidence.UNPROVEN))).isFalse();
		assertThat(colorShared((white, steel) -> steel.getModelGroup().setVertical("oven"))).isFalse();
	}

	private static boolean colorShared(BiConsumer<Product, Product> change) {
		Product white = page(0);
		Product steel = page(1);
		link(white);
		white.getModelGroup().setRelation(Relation.UNCERTAIN);
		otherColor(steel, white);
		change.accept(white, steel);
		return ImpactScoreModels.of(List.of(white, steel), DISHWASHER).size() == 1;
	}

	/** What the proof writes on a page separated from another one by its colour alone. */
	private static void otherColor(Product page, Product other) {
		link(page);
		page.getModelGroup().setRelation(Relation.UNCERTAIN);
		page.getModelGroup().setConfidence(Confidence.CONTRADICTED);
		page.getModelGroup().setEvidence(List.of(new Evidence(EvidenceKind.TITLE, null, "title", null, null),
				new Evidence(EvidenceKind.MEASURE, "COLOR", "GREY", "WHITE", other.gtin())));
	}

	private static boolean shared(Consumer<Product> change) {
		Product without = page(0);
		Product with = page(1);
		give(with, "NOISE_LEVEL", "44", "shop-a");
		link(without, with);
		change.accept(with);
		ImpactScoreModels models = ImpactScoreModels.of(List.of(without, with), DISHWASHER);
		boolean taken = models.taken(without).containsKey("NOISE_LEVEL");
		assertThat(models.size()).isEqualTo(taken ? 1 : 0);
		assertThat(models.pageCount()).isEqualTo(taken ? 2 : 0);
		List<Product> both = List.of(without, with);
		if (taken) {
			assertThat(models.counted(both)).as("one page per model").containsExactly(without);
			assertThat(models.counted(List.of(with))).as("the head is not among them").containsExactly(with);
		} else {
			assertThat(models.counted(both)).isSameAs(both);
		}
		return taken;
	}

	private static ImpactScoreModels models(Product... pages) {
		link(pages);
		return ImpactScoreModels.of(List.of(pages), DISHWASHER);
	}

	private static void link(Product... pages) {
		for (Product page : pages) {
			ProductModelGroup group = new ProductModelGroup();
			group.setVertical("dishwasher");
			group.setRelation(Relation.SAME_PRODUCT);
			group.setConfidence(Confidence.CERTAIN);
			group.setHeadId(pages[0].getId());
			group.setHead(page == pages[0]);
			page.setModelGroup(group);
		}
	}

	/** GTINs of 12 and 13 digits: the twelve-digit one, stored without its leading zero, comes first. */
	private static Product page(int index) {
		Product product = new Product(index == 0 ? 400_000_000_001L : 4_000_000_000_000L + index);
		product.setVertical("dishwasher");
		return product;
	}

	private static void raw(Product page, String name, String value, String datasource) {
		ProductAttribute attribute = new ProductAttribute();
		attribute.setName(name);
		attribute.addSourceAttribute(new SourcedAttribute(new Attribute(name, value), datasource));
		page.getAttributes().getAll().put(name, attribute);
	}

	private static IndexedAttribute give(Product page, String key, String value, String... datasources) {
		IndexedAttribute attribute = new IndexedAttribute(key, value);
		Arrays.stream(datasources).forEach(datasource -> {
			SourcedAttribute source = new SourcedAttribute();
			source.setDataSourcename(datasource);
			source.setValue(value);
			attribute.getSource().add(source);
		});
		page.getAttributes().getIndexed().put(key, attribute);
		return attribute;
	}
}
