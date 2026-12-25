package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.aggregation.aggregator.StandardAggregator;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.util.ProductModelCandidateHelper.ModelCandidateSource;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4688: the chain the vertical batch runs ({@link StandardAggregator#onProduct(Product)}), with the real
 * {@code laptop} vertical of the classpath ({@code modelFamilyAsModelFallback: true}), on laptops whose titles name a
 * series but no reference. The family takes the empty model only, and gives way to a reference at the next pass. GOU-5187: the brands of
 * {@code brandsWithoutModelReference} get no other model than the EPREL one or the family.
 */
class ModelFamilyModelAggregationTest {

	private static final String MISSING_MODEL = "missing_model";

	private static final List<String> T14_GEN_3 = List.of("Lenovo ThinkPad T14 Gen 3 Core i5 16 Go 512 Go SSD",
			"PC portable Lenovo ThinkPad T14 G3 14 pouces Windows 11 Pro");

	private static final List<String> CORES_AND_THREADS = List.of(
			"PC Portable 15,6 pouces 8 C\u0153urs/16 Threads 16 Go 512 Go SSD",
			"Ordinateur Portable 8 Cours/16 Threads 16 Go RAM 512 Go");

	private static VerticalsConfigService realVerticals;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		assertThat(realVerticals.getConfigById("laptop").isModelFamilyAsModelFallback()).isTrue();
	}

	@AfterEach
	void restoreLaptop() {
		realVerticals.getConfigById("laptop").setModelFamilyAsModelFallback(true);
		realVerticals.getConfigById("laptop").setBrandsWithoutModelReference(Set.of("VANWIN", "MICREAR"));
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

	/** GOU-5187: 4507368449053 in beta, where refusing URS/16 elected COURS/16, read in the same titles. */
	@ParameterizedTest
	@ValueSource(strings = { "VANWIN", "MICREAR" })
	void aBrandWithoutReferenceLosesItsStoredModels(String brand) throws Exception {
		Product product = withFragments(laptop(4507368449053L, brand, CORES_AND_THREADS));

		chain().onProduct(product);
		assertNoModel(product);

		chain().onProduct(product);
		assertNoModel(product);
	}

	@Test
	void aBrandWithoutReferenceLosesTheModelAMerchantDeclares() throws Exception {
		Product product = laptop(4507368449053L, "VANWIN", CORES_AND_THREADS);
		DataFragment fragment = new DataFragment();
		fragment.setDatasourceName("merchant");
		fragment.addReferentielAttribute(ReferentielKey.MODEL, "VW156PRO", ModelCandidateSource.DATASOURCE_REFERENTIAL);
		assertThat(fragment.getReferentielAttributes()).containsEntry(ReferentielKey.MODEL, "VW156PRO");

		chain().onDatafragment(fragment, product);

		assertNoModel(product);
	}

	@Test
	void aBrandWithoutReferenceKeepsTheModelOfItsEprelRecord() throws Exception {
		Product product = withFragments(laptop(4507368449053L, "VANWIN", CORES_AND_THREADS));
		EprelProduct eprel = new EprelProduct();
		eprel.setSupplierOrTrademark("VANWIN");
		eprel.setModelIdentifier("VW156PRO");
		product.setEprelDatas(eprel);

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("VW156PRO");
		assertThat(product.getAkaModels()).isEmpty();
	}

	@Test
	void aBrandWithoutReferenceStillTakesItsFamily() throws Exception {
		// Neither real brand has a family rule: Lenovo is listed here, in another case than the elected brand
		realVerticals.getConfigById("laptop").setBrandsWithoutModelReference(Set.of("Lenovo"));
		Product product = withFragments(laptop(1009L, "LENOVO", T14_GEN_3));

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("ThinkPad T14 Gen 3");
		assertThat(product.getAkaModels()).isEmpty();
		assertThat(product.getDatasourceCodes()).containsKey(Product.MODEL_FAMILY_CODE);
	}

	@ParameterizedTest
	@CsvSource({ "LENOVO, laptop", "HP, laptop", "VANWIN, smartphones" })
	void anotherBrandOrVerticalKeepsItsModels(String brand, String vertical) throws Exception {
		Product stored = laptop(1010L, brand, List.of(brand + " 82XB005NFR 8 Go 256 Go"));
		stored.setVertical(vertical);
		stored.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "21AH00FHFR");
		stored.getAkaModels().add("21AH00FHGE");
		Product fromTitle = laptop(1011L, brand, List.of(brand + " 82XB005NFR 8 Go 256 Go"));
		fromTitle.setVertical(vertical);

		chain().onProduct(stored);
		chain().onProduct(fromTitle);

		assertThat(stored.model()).isEqualTo("21AH00FHFR");
		assertThat(stored.getAkaModels()).contains("82XB005NFR");
		assertThat(fromTitle.model()).isEqualTo("82XB005NFR");
	}

	/** The fragments stored in beta: a model read in the titles, and the previous one as alternate model. */
	private static Product withFragments(Product product) {
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "COURS/16");
		product.getAkaModels().add("URS/16");
		return product;
	}

	private static void assertNoModel(Product product) {
		assertThat(product.model()).isNull();
		assertThat(product.getAkaModels()).isEmpty();
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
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
