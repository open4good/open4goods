package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.InputStream;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/**
 * GOU-5910: the chain the vertical batch runs ({@link StandardAggregator#onProduct(Product)}), with the real
 * {@code oven.yml} of the classpath and the offer titles of production on 01/01/2027, excludes the ovens sold with a
 * hob or a hood and keeps the ovens and cookers sold alone.
 */
class OvenBundleExclusionTest {

	/** A page of {@code exclusion/oven-titles-2027-01-01.json}; no {@code eprelModel}: no EPREL record. */
	record Page(long gtin, String brand, String model, String eprelModel, List<String> offerNames) {
	}

	private static VerticalsConfigService realVerticals;
	private static Map<Long, Page> pages;

	@BeforeAll
	static void load() throws Exception {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		try (InputStream json = OvenBundleExclusionTest.class
				.getResourceAsStream("/exclusion/oven-titles-2027-01-01.json")) {
			pages = JsonMapper.shared().readValue(json, new TypeReference<List<Page>>() {
			}).stream().collect(Collectors.toMap(Page::gtin, Function.identity()));
		}
	}

	@ParameterizedTest
	@ValueSource(longs = { 781274639898L, // oven, hob and hood
			781274640214L, // oven and gas hob, a single title
			781274641594L, // "EH 6306 N R + AT 9455 N Eco": only the added model says it
			781274644427L, 9504133599765L,
			47793385235L, // the product model holds the whole title, the EPREL one is the oven
			759973056018L }) // cooker and hood
	void excludesTheBundles(long gtin) throws Exception {
		Product product = aggregated(gtin, "oven");

		assertThat(product.isExcluded()).isTrue();
		assertThat(product.getExcludedCauses()).containsExactly(ExclusionRules.BUNDLE);
	}

	/** {@code FOUR MULTIF+ PYRO 73L INOX}: the "+" is not after the model. */
	@Test
	void keepsAPlusInTheNameOfAFunction() throws Exception {
		assertKept(3660767999961L);
	}

	/** {@code Falcon Professional + FX 90}: the "+" belongs to the name of the range. */
	@Test
	void keepsAPlusInTheNameOfARange() throws Exception {
		assertKept(5028683091165L);
	}

	/** {@code Cuisinière électrique 4 plaques vitrocéramiques et four 43L}: the top and the oven of one cooker. */
	@Test
	void keepsACookerThatNamesItsOven() throws Exception {
		assertKept(4004470793901L);
	}

	/** {@code Cuisinière encastrable … Plaque vitrocéramique zone ovale}: the top of the cooker. */
	@Test
	void keepsABuiltInCookerThatNamesItsTop() throws Exception {
		assertKept(4004470180251L);
	}

	/** One title out of seven says {@code Electric Stove Avec Plaque De Cuisson En Céramique}. */
	@Test
	void keepsACookerWithOneEnglishTitle() throws Exception {
		assertKept(3838782624964L);
	}

	/** A combined microwave oven is one appliance. Without EPREL record, this one is excluded for another cause. */
	@Test
	void doesNotReadACombinedMicrowaveOvenAsABundle() throws Exception {
		assertThat(aggregated(3838782152849L, "oven").getExcludedCauses()).doesNotContain(ExclusionRules.BUNDLE);
	}

	/** One merchant slipped a bundle into the page: one title out of two, then one out of four. */
	@ParameterizedTest
	@ValueSource(longs = { 735445666039L, 746052588423L })
	void keepsAnOvenWithoutAStrictMajorityOfBundleTitles(long gtin) throws Exception {
		assertKept(gtin);
	}

	@Test
	void changesNothingInAVerticalWithoutTheDeclaration() throws Exception {
		assertThat(aggregated(781274639898L, "dishwasher").getExcludedCauses()).doesNotContain(ExclusionRules.BUNDLE);
	}

	private static void assertKept(long gtin) throws Exception {
		Product product = aggregated(gtin, "oven");

		assertThat(product.getExcludedCauses()).isEmpty();
		assertThat(product.isExcluded()).isFalse();
	}

	private static Product aggregated(long gtin, String vertical) throws Exception {
		Page page = pages.get(gtin);
		Product product = new Product(gtin);
		product.setVertical(vertical);
		product.setOfferNames(new LinkedHashSet<>(page.offerNames()));
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, page.brand());
		product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, page.model());
		if (page.eprelModel() != null) {
			EprelProduct eprel = new EprelProduct();
			eprel.setSupplierOrTrademark(page.brand());
			eprel.setModelIdentifier(page.eprelModel());
			product.setEprelDatas(eprel);
		}
		chain().onProduct(product);
		return product;
	}

	private static StandardAggregator chain() {
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		return new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(OvenBundleExclusionTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER)), realVerticals);
	}
}
