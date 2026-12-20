package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4688: the chain the vertical batch runs ({@link StandardAggregator#onProduct(Product)}), with the real
 * {@code laptop} vertical of the classpath ({@code modelFamilyAsModelFallback: true}), on laptops whose titles name a
 * series but no reference. The family takes the empty model only, and gives way to a reference at the next pass.
 */
class ModelFamilyModelAggregationTest {

	private static final String MISSING_MODEL = "missing_model";

	private static final List<String> T14_GEN_3 = List.of("Lenovo ThinkPad T14 Gen 3 Core i5 16 Go 512 Go SSD",
			"PC portable Lenovo ThinkPad T14 G3 14 pouces Windows 11 Pro");

	private static VerticalsConfigService realVerticals;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		assertThat(realVerticals.getConfigById("laptop").isModelFamilyAsModelFallback()).isTrue();
	}

	@AfterEach
	void turnOn() {
		realVerticals.getConfigById("laptop").setModelFamilyAsModelFallback(true);
	}

	@Test
	void aSingleFamilyBecomesTheModel() throws Exception {
		Product product = laptop(1001L, "LENOVO", T14_GEN_3);

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("ThinkPad T14 Gen 3");
		assertThat(product.getAkaModels()).doesNotContain("ThinkPad T14 Gen 3");
		assertThat(product.getDatasourceCodes()).containsKey(Product.MODEL_FAMILY_CODE);
		assertThat(product.getExcludedCauses()).doesNotContain(MISSING_MODEL);
	}

	@Test
	void anAmbiguousFamilyGivesNoModel() throws Exception {
		Product product = laptop(1002L, "LENOVO", List.of("Lenovo ThinkPad T14 Gen 3 Core i5 16 Go",
				"Lenovo ThinkPad T14 Gen 4 Core i5 16 Go"));

		chain().onProduct(product);

		assertThat(product.model()).isNull();
		assertThat(product.getDatasourceCodes()).doesNotContainKey(Product.MODEL_FAMILY_CODE);
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
	}

	@Test
	void aReferenceIsNeverReplaced() throws Exception {
		Product product = laptop(1003L, "LENOVO", T14_GEN_3);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "21AH00FHFR");

		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("21AH00FHFR");
		assertThat(product.getAkaModels()).doesNotContain("ThinkPad T14 Gen 3");
		assertThat(product.getDatasourceCodes()).doesNotContainKey(Product.MODEL_FAMILY_CODE);
	}

	@Test
	void aReferenceFoundLaterTakesThePlaceOfTheFamily() throws Exception {
		Product product = laptop(1004L, "LENOVO", T14_GEN_3);
		chain().onProduct(product);
		assertThat(product.model()).isEqualTo("ThinkPad T14 Gen 3");

		// a datasource gives a reference between two batches: kept as alternate model behind the family
		product.addModel("21AH00FHFR");
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("21AH00FHFR");
		assertThat(product.getAkaModels()).doesNotContain("ThinkPad T14 Gen 3");
		assertThat(product.getDatasourceCodes()).doesNotContainKey(Product.MODEL_FAMILY_CODE);
	}

	@Test
	void flagOffGivesNoModelAndRemovesTheFamily() throws Exception {
		Product product = laptop(1005L, "LENOVO", T14_GEN_3);
		chain().onProduct(product);
		assertThat(product.model()).isEqualTo("ThinkPad T14 Gen 3");

		realVerticals.getConfigById("laptop").setModelFamilyAsModelFallback(false);
		chain().onProduct(product);
		Product neverOn = laptop(1006L, "LENOVO", T14_GEN_3);
		chain().onProduct(neverOn);

		assertThat(product.model()).isNull();
		assertThat(product.getDatasourceCodes()).doesNotContainKey(Product.MODEL_FAMILY_CODE);
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
		assertThat(neverOn.model()).isNull();
		assertThat(neverOn.getExcludedCauses()).contains(MISSING_MODEL);
	}

	@Test
	void aVerticalWithoutTheFlagIsUnchanged() throws Exception {
		Product product = laptop(1007L, "LENOVO", T14_GEN_3);
		product.setVertical("smartphones");

		chain().onProduct(product);

		assertThat(product.model()).isNull();
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
	}

	@Test
	void theFamilyOfAnotherBrandIsNotTaken() throws Exception {
		// a merchant name as brand: the series names of the titles do not choose the rule
		Product product = laptop(1008L, "BACKMARKET", T14_GEN_3);

		chain().onProduct(product);

		assertThat(product.model()).isNull();
	}

	private static StandardAggregator chain() {
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		return new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(ModelFamilyModelAggregationTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER)),
				realVerticals);
	}

	/** A laptop with a brand and offer titles, without model. */
	private static Product laptop(long gtin, String brand, List<String> titles) {
		Product product = new Product(gtin);
		product.setVertical("laptop");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
		product.getOfferNames().addAll(titles);
		return product;
	}
}
