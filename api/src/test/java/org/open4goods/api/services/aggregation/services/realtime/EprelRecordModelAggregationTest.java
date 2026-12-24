package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.AfterEach;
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

/**
 * GOU-4248: the chain the vertical batch runs ({@link StandardAggregator#onProduct(Product)}), with the real
 * {@code smartphones} vertical of the classpath, on products attached to an EPREL record whose model the storage rules
 * reject (prod, 14/12/2026, GOU-4247). Flag {@code eprelRecordModelAsIs} off: {@code missing_model} as on
 * {@code main}. On: the record model is taken, before the titles, and never replaces a model.
 */
class EprelRecordModelAggregationTest {

	private static final String MISSING_MODEL = "missing_model";

	private static VerticalsConfigService realVerticals;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
	}

	@AfterEach
	void turnOff() {
		realVerticals.getConfigById("smartphones").setEprelRecordModelAsIs(false);
	}

	@ParameterizedTest
	@ValueSource(strings = { "C69", "G6", "T8", "CONSTRUCTION 3 5G", "02428" })
	void flagOffKeepsMissingModel(String model) throws Exception {
		Product product = attached(6941749896902L, "OUKITEL", model);

		chain().onProduct(product);

		assertThat(product.model()).isNull();
		assertThat(product.getAkaModels()).isEmpty();
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
	}

	@ParameterizedTest
	@ValueSource(strings = { "C69", "G6", "T8", "CONSTRUCTION 3 5G", "02428" })
	void flagOnTakesTheRecordModel(String model) throws Exception {
		turnOn();
		Product product = attached(6941749896902L, "OUKITEL", model);

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo(model);
		assertThat(product.getExcludedCauses()).doesNotContain(MISSING_MODEL);
	}

	@Test
	void flagOnTakesTheRecordModelBeforeTheTitles() throws Exception {
		turnOn();
		Product product = attached(5902983648017L, "HAMMER", "CONSTRUCTION 3 5G");
		product.getOfferNames().addAll(Set.of("Hammer Construction 3 5G HMRCON35G 128 Go noir",
				"Smartphone Hammer Construction 3 5G HMRCON35G"));

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("CONSTRUCTION 3 5G");
		assertThat(product.getAkaModels()).contains("HMRCON35G");
	}

	@Test
	void flagOnNeverReplacesAModel() throws Exception {
		turnOn();
		Product product = attached(6941749896902L, "OUKITEL", "C69");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, "OUKITEL-C69-EU");

		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("OUKITEL-C69-EU");
		assertThat(product.getAkaModels()).doesNotContain("C69");
	}

	@Test
	void flagOnIgnoresARecordOfAnotherGtin() throws Exception {
		turnOn();
		Product product = attached(6941749896902L, "OUKITEL", "C69");
		product.getEprelDatas().setGtinIdentifier("6941749874283");

		chain().onProduct(product);

		assertThat(product.model()).isNull();
		assertThat(product.getExcludedCauses()).contains(MISSING_MODEL);
	}

	@Test
	void flagOnKeepsTheStorageRulesForAnAcceptedModel() throws Exception {
		turnOn();
		Product on = attached(8806097123456L, "SAMSUNG", "SM-A566B/DS");
		chain().onProduct(on);
		turnOff();
		Product off = attached(8806097123456L, "SAMSUNG", "SM-A566B/DS");
		chain().onProduct(off);

		assertThat(on.model()).isEqualTo(off.model()).isEqualTo("SM-A566B/DS");
		assertThat(on.getAkaModels()).isEqualTo(off.getAkaModels());
	}

	/** GOU-5071: the completion wrote the model, the batches after it keep it with the flag of the vertical off. */
	@Test
	void theModelGivenByTheGtinReferenceSurvivesTheBatches() throws Exception {
		Product product = attached(8435484021425L, "CECOTEC", "02142");
		product.setVertical("refrigerator");
		product.getEprelDatas().setProductGroup("refrigeratingappliances2019");
		assertThat(product.adoptEprelRecordModel()).isTrue();

		chain().onProduct(product);
		chain().onProduct(product);

		assertThat(product.model()).isEqualTo("02142");
		assertThat(product.getExcludedCauses()).doesNotContain(MISSING_MODEL);
	}

	private static void turnOn() {
		realVerticals.getConfigById("smartphones").setEprelRecordModelAsIs(true);
	}

	private static StandardAggregator chain() {
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		return new StandardAggregator(List.of(new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(EprelRecordModelAggregationTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER)),
				realVerticals);
	}

	/** A smartphone attached to the EPREL record registered for its own GTIN. */
	private static Product attached(long gtin, String supplier, String modelIdentifier) {
		Product product = new Product(gtin);
		product.setVertical("smartphones");
		EprelProduct eprel = new EprelProduct();
		eprel.setSupplierOrTrademark(supplier);
		eprel.setModelIdentifier(modelIdentifier);
		eprel.setGtinIdentifier(String.valueOf(gtin));
		eprel.setProductGroup("smartphonestablets20231669");
		product.setEprelDatas(eprel);
		return product;
	}
}
