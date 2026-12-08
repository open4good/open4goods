package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-3349: {@code OVEN_STEAM_COOKING} of the ovens, as shipped in the {@code verticals} module, read from Icecat or
 * derived from the steam values of other attributes, the merchant categories and at least two offer titles, steam
 * cleaning aside.
 */
class AttributeValueDerivationTest {

	private static final String KEY = "OVEN_STEAM_COOKING";

	private static VerticalsConfigService realVerticals;

	private AttributeRealtimeAggregationService service;
	private VerticalConfig ovens;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
	}

	@BeforeEach
	void setUp() {
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		service = new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(AttributeValueDerivationTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
		ovens = realVerticals.getConfigById("oven");
		assertThat(ovens.getAttributesConfig().getAttributeConfigByKey(KEY).getValueDerivation()).isNotNull();
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "CUISSON VAPEUR|Y|OUI", "CUISSON VAPEUR|N|NON",
			"MODE CUISSON VAPEUR|Manual steam|OUI", "MODE CUISSON VAPEUR|Steam assisted|OUI",
			"MODE CUISSON VAPEUR|Not supported|NON" })
	void icecatGivesTheValue(String name, String value, String expected) throws Exception {
		Product product = product();
		addSource(product, name, value, "icecat.biz");

		service.onProduct(product, ovens);

		assertThat(steamCooking(product).getValue()).isEqualTo(expected);
	}

	/** ENERGIE = VAPEUR also shows that steam is no longer an OVEN_ENERGY_TYPE. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "MODES DE CUISSON DU FOUR|Chaleur supérieure + air chaud + vapeur",
			"MODES DE CUISSON DU FOUR|STEAMADD PLUS", "ENERGIE|VAPEUR", "THEME|Four Vapeur",
			"METHODE DE CUISSON AU FOUR|Combi steam", "TECHNOLOGIES WHIRLPOOL (CUISSON)|Cook3,Steamsense",
			"TYPE DE PRODUIT|Four combi-vapeur" })
	void aSteamValueOfAnotherAttributeGivesOui(String name, String value) throws Exception {
		Product product = product();
		addSource(product, name, value, "darty.com");

		service.onProduct(product, ovens);

		assertThat(product.getAttributes().getIndexed()).doesNotContainKey("OVEN_ENERGY_TYPE");
		assertSingleSource(product, "darty.com", name);
	}

	@ParameterizedTest
	@ValueSource(strings = { "ELECTROMENAGER > FOUR ENCASTRABLE > FOUR VAPEUR | FOUR VAPEUR",
			"GROS ELECTROMENAGER > FOUR MIXTE VAPEUR | FOUR MIXTE VAPEUR", "Cuisson > Four à vapeur" })
	void aSteamOvenCategoryGivesOui(String category) throws Exception {
		Product product = product();
		product.getCategoriesByDatasources().put("boulanger.com", category);

		service.onProduct(product, ovens);

		assertSingleSource(product, "boulanger.com", AttributeValueDerivation.CATEGORY_SOURCE_NAME);
	}

	/**
	 * Titles separated by ";". A strict expression is needed in two distinct titles: a single merchant sells a Moulinex
	 * Delicio as "Four Mixte Vapeur" (the last title only differs by case). Steam cleaning does not count, even when
	 * the category or the cooking modes name it, but a steam cooking next to it does.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			"Four Vapeur Siemens Hs736g3b1 Noir 71 Litres;Four Vapeur Encastrable Siemens Hs736g3b1;Siemens Hs736g3b1 Four|OUI",
			"Four encastrable fonction vapeur ELECTROLUX EOD6P46X steambake;AEG BPE556060M SteamBake|OUI",
			"Bosch HRA574BS0 Four intégrable avec ajout de vapeur;Bosch HRA574BS0 Cuisson à la vapeur|OUI",
			"SO4102S3B3 combiné compact vapeur;Samsung NV7B4140VBB Dual Cook Steam+|OUI",
			"LG WS9D7693CM FullSteam;Four combi-vapeur LG WS9D7693CM|OUI",
			"Four cuisson vapeur et nettoyage vapeur Bosch;Bosch nettoyage vapeur, fonction vapeur|OUI",
			"Moulinex Delicio Four Mixte Vapeur 28 L;Moulinex Delicio Four 28 L;MOULINEX DELICIO four mixte vapeur 28 l|",
			"Four pyrolyse et nettoyage vapeur;Four nettoyage par vapeur;Four Whirlpool SteamShine;Four Vapor Clean|",
			"Four Siemens HB578A0S00 pyrolyse 71 L;Siemens iQ500 HB578A0S00|" })
	void titles(String titles, String expected) throws Exception {
		Product product = product(titles.split(";"));
		product.getCategoriesByDatasources().put("fnac.com", "FOUR > FOUR NETTOYAGE VAPEUR");
		addSource(product, "MODES DE CUISSON DU FOUR", "Chaleur tournante, nettoyage vapeur", "darty.com");

		service.onProduct(product, ovens);

		IndexedAttribute steam = product.getAttributes().getIndexed().get(KEY);
		assertThat(steam == null ? null : steam.getValue()).isEqualTo(expected);
		if (steam != null) {
			assertSingleSource(product, AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE, KEY);
		}
	}

	/** A datasource value wins over the derived one. */
	@Test
	void aSourceValueWins() throws Exception {
		Product product = product("Four Vapeur Siemens CS736G1B1", "Siemens CS736G1B1 four vapeur");
		addSource(product, "CUISSON VAPEUR", "N", "icecat.biz");

		service.onProduct(product, ovens);

		assertThat(steamCooking(product).getValue()).isEqualTo("NON");
	}

	private static void assertSingleSource(Product product, String datasource, String name) {
		IndexedAttribute steam = steamCooking(product);
		assertThat(steam.getValue()).isEqualTo("OUI");
		assertThat(steam.getSource()).singleElement().satisfies(source -> {
			assertThat(source.getDataSourcename()).isEqualTo(datasource);
			assertThat(source.getName()).isEqualTo(name);
		});
	}

	private static IndexedAttribute steamCooking(Product product) {
		IndexedAttribute steam = product.getAttributes().getIndexed().get(KEY);
		assertThat(steam).as(KEY).isNotNull();
		return steam;
	}

	private static Product product(String... offerNames) {
		Product product = new Product(4242003902547L);
		product.getAttributes().setAll(new LinkedHashMap<>());
		product.setOfferNames(new LinkedHashSet<>(List.of(offerNames)));
		product.setCategoriesByDatasources(new HashMap<>());
		return product;
	}

	private static void addSource(Product product, String name, String value, String datasourceName) {
		ProductAttribute attribute = new ProductAttribute();
		attribute.setName(name);
		attribute.addSourceAttribute(new SourcedAttribute(new Attribute(name, value), datasourceName));
		product.getAttributes().getAll().put(name, attribute);
	}
}
