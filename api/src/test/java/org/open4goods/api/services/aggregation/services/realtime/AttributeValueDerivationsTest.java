package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.Mockito;
import org.open4goods.api.config.ShippedSourceClasses;
import org.open4goods.api.services.uudc.UUDCRegistry;
import org.open4goods.api.util.SpringContextHolder;
import org.open4goods.brand.model.Brand;
import org.open4goods.brand.service.BrandService;
import org.open4goods.icecat.services.IcecatFeatureResolver;
import org.open4goods.model.attribute.Attribute;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributeNumericRangeConfig;
import org.open4goods.model.vertical.AttributeValueDerivationConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.context.support.StaticApplicationContext;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-4440: routing attributes of the Baromètre SAV families derived from the merchant categories and the offer titles
 * ({@code valueDerivations}), as shipped in the {@code verticals} module (washing machines, freezers, refrigerators,
 * ovens). A single value must remain once the
 * {@code overrides} applied; merchants that disagree give no value, and a datasource value always wins.
 */
class AttributeValueDerivationsTest {

	private static VerticalsConfigService realVerticals;

	private AttributeRealtimeAggregationService service;

	@BeforeAll
	static void loadRealVerticals() {
		realVerticals = new VerticalsConfigService(new SerialisationService(),
				Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		// The width parser (UnitAwareNumericParser) reads the unit registry from the Spring context (GOU-4505)
		UUDCRegistry registry = new UUDCRegistry(new SerialisationService());
		registry.init();
		StaticApplicationContext context = new StaticApplicationContext();
		context.getBeanFactory().registerSingleton("uudcRegistry", registry);
		context.refresh();
		new SpringContextHolder().setApplicationContext(context);
	}

	@AfterAll
	static void clearSpringContext() {
		new SpringContextHolder().setApplicationContext(null);
	}

	@BeforeEach
	void setUp() {
		BrandService brandService = Mockito.mock(BrandService.class);
		Mockito.when(brandService.resolve(Mockito.anyString(), Mockito.anyMap()))
				.thenAnswer(invocation -> new Brand(invocation.getArgument(0, String.class).toUpperCase()));
		service = new AttributeRealtimeAggregationService(brandService,
				LoggerFactory.getLogger(AttributeValueDerivationsTest.class), Mockito.mock(IcecatFeatureResolver.class),
				ShippedSourceClasses.RESOLVER);
	}

	/**
	 * Categories by datasource separated by ";" ({@code datasource=category}), titles separated by ";"; an empty
	 * expected value means the attribute stays absent.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			// Washer-dryer wins over the loading type, which keeps its own value
			"washing-machine|WASHING_MACHINE_TYPE|Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE SECHANT;Boulanger=GROS ELECTROMENAGER>LAVE-LINGE>LAVE-LINGE HUBLOT||WASHER_DRYER",
			"washing-machine|LOADING_TYPE|Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE SECHANT;Boulanger=GROS ELECTROMENAGER>LAVE-LINGE>LAVE-LINGE HUBLOT||FRONT_LOADING",
			"washing-machine|WASHING_MACHINE_TYPE|Cdiscount FR=MACHINES A LAVER AVEC SECHE LINGE||WASHER_DRYER",
			"washing-machine|WASHING_MACHINE_TYPE|Boulanger=GROS ELECTROMENAGER>LAVE-LINGE>LAVE-LINGE HUBLOT||FRONT_LOADING",
			"washing-machine|WASHING_MACHINE_TYPE||Lave-linge top Electrolux EW7T3733BO;Machine à laver Electrolux EW7T3733BO chargement par le dessus|TOP_LOADING",
			// The parent "lave-linge et sèche-linge" is not a washer-dryer
			"washing-machine|WASHING_MACHINE_TYPE|ManoMano FR=MAISON > LAVE-LINGE ET SECHE-LINGE||",
			// Front and top: no value
			"washing-machine|LOADING_TYPE|Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE TOP;Boulanger=GROS ELECTROMENAGER>LAVE-LINGE>LAVE-LINGE HUBLOT||",
			"freezer|FREEZER_TYPE|Darty FR=GROS ELECTROMENAGER / CONGELATEUR / CONGELATEUR COFFRE||CHEST_FREEZER",
			"freezer|FREEZER_TYPE|Cdiscount FR=ELECTROMENAGER > FROID > CONGELATEUR PORTE||UPRIGHT_FREEZER",
			"freezer|FREEZER_TYPE||Congélateur armoire BEKO RFNE448E35W;Beko - Congélateur Armoire Rfne448e35w No Frost|UPRIGHT_FREEZER",
			"freezer|FREEZER_TYPE|Darty FR=CONGELATEUR COFFRE;Boulanger=CONGELATEUR ARMOIRE||",
			"freezer|FREEZER_TYPE|ManoMano FR=ELECTROMENAGER > GROS ELECTROMENAGER > CONGELATEUR||",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=GROS ELECTROMENAGER / REFRIGERATEUR / REFRIGERATEUR 1 PORTE||ONE_DOOR",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=GROS ELECTROMENAGER / REFRIGERATEUR / REFRIGERATEUR CONGELATEUR EN BAS||BOTTOM_FREEZER",
			// Table-top wins over one-door, side-by-side over American
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR TOP;Boulanger=GROS ELECTROMENAGER>FROID>REFRIGERATEUR 1 PORTE||TABLE_TOP",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR AMERICAIN;Boulanger=REFRIGERATEUR SIDE BY SIDE||SIDE_BY_SIDE",
			// A combined fridge-freezer is not one-door, a multi-door one not American
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR 1 PORTE|Réfrigérateur combiné Samsung RB38T602CWW;Samsung RB38T602CWW réfrigérateur-congélateur|",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR MULTI-PORTES;Cdiscount FR=ELECTROMENAGER > FROID > REFRIGERATEUR AMERICAIN||",
			// A freezer on top, a "double porte" title is not American; one side-by-side title wins over it (GOU-4533)
			"refrigerator|REFRIGERATOR_TYPE|Cdiscount FR=ELECTROMENAGER > FROID > REFRIGERATEUR AMERICAIN|Réfrigérateur - HAIER - 34005946 - 480 L - Congélateur haut|",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR AMERICAIN|Réfrigérateur Beko RDNE650E40DZXBRN Double Porte;Beko RDNE650E40DZXBRN réfrigérateur-congélateur|",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR AMERICAIN|Réfrigérateur américain 4 portes LG GML945PZ8F|",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR AMERICAIN|Réfrigérateur américain LG GSLV71PZTF No Frost 635 L|AMERICAN_STYLE",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR AMERICAIN|Samsung RS68A8840S9 Réfrigérateur 609 L|",
			// The American category needs an "américain" title; one "combiné" or "multi-portes" title vetoes it (GOU-4936)
			"refrigerator|REFRIGERATOR_TYPE|RueDuCommerce FR=REFRIGERATEUR AMERICAIN;Cdiscount FR=REFRIGERATEUR COMBINE|Réfrigérateur Combiné Continental Edison CEFC225NFS|",
			"refrigerator|REFRIGERATOR_TYPE|Cdiscount FR=REFRIGERATEUR AMERICAIN|LG GBBSJ10EPY - Réfrigérateur Américain 333 L;Réfrigérateur Combiné LG 333 L Gris - GBBSJ10EPY|",
			"refrigerator|REFRIGERATOR_TYPE|Cdiscount FR=REFRIGERATEUR AMERICAIN|Cecotec Réfrigérateur Américain Combi 456L|",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR AMERICAIN|Haier HCR3818EWMM Frigo Américain 463 L;Réfrigérateur multi portes Haier HCR3818EWMM|",
			"refrigerator|REFRIGERATOR_TYPE||Réfrigérateur américain Haier HFW7819EWMP;Haier HFW7819EWMP|",
			"refrigerator|REFRIGERATOR_TYPE||Réfrigérateur américain Beko GN163241DXBN;Beko GN163241DXBN frigo américain 2 portes|AMERICAN_STYLE",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR AMERICAIN|LG GSS6871MC réfrigérateur side-by-side 634 L|SIDE_BY_SIDE",
			// The Icecat "side-by-side refrigerator" title of a multi-door one gives no side-by-side (GOU-4701)
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR AMERICAIN|LG GML860EPFE side-by-side refrigerator;Réfrigérateur Américain 4 Portes LG GML860EPFE;Réfrigérateur multi-portes LG GML860EPFE|",
			"refrigerator|REFRIGERATOR_TYPE||Hisense RQ760N4IFE side-by-side refrigerator;Réfrigérateur multi portes Hisense RQ760N4IFE|",
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=REFRIGERATEUR MULTI-PORTES|Haier HCW99F18DIMB side-by-side refrigerator|",
			"refrigerator|REFRIGERATOR_TYPE|Boulanger=REFRIGERATEUR FRENCH DOOR|Haier HCR3818DNMM side-by-side refrigerator|FRENCH_DOOR",
			// "Multi-portes" alone is not a value
			"refrigerator|REFRIGERATOR_TYPE|Darty FR=GROS ELECTROMENAGER / REFRIGERATEUR / REFRIGERATEUR MULTI-PORTES||",
			"oven|OVEN_INSTALLATION_TYPE|Darty FR=GROS ELECTROMENAGER / FOUR ENCASTRABLE / FOUR VAPEUR||BUILT_IN",
			"oven|OVEN_INSTALLATION_TYPE|Boulanger=GROS ELECTROMENAGER>CUISSON>CUISINIERE INDUCTION||FREE_STANDING",
			"oven|OVEN_INSTALLATION_TYPE||Gazinière Sauter SCG1060W;Sauter SCG1060W gazinière 4 feux|FREE_STANDING",
			// The parent "fours et cuisinières" is not a cooker
			"oven|OVEN_INSTALLATION_TYPE|ManoMano FR=ELECTROMENAGER > FOURS ET CUISINIERES||",
			// Built-in and free-standing: no value
			"oven|OVEN_INSTALLATION_TYPE|Darty FR=FOUR ENCASTRABLE;Boulanger=GROS ELECTROMENAGER>CUISSON>CUISINIERE||" })
	void derivedValue(String vertical, String key, String categories, String titles, String expected)
			throws Exception {
		Product product = product(categories, titles);

		service.onProduct(product, realVerticals.getConfigById(vertical));

		IndexedAttribute derived = product.getAttributes().getIndexed().get(key);
		assertThat(derived == null ? null : derived.getValue()).as(key).isEqualTo(expected);
	}

	/** The loading type of the sources gives the family of a washing machine, unless a washer-dryer signal is found. */
	@Test
	void theLoadingTypeOfASourceGivesTheFamily() throws Exception {
		Product frontal = product(null, null);
		addSource(frontal, "TYPE DE CHARGEMENT", "Frontal", "darty.com");
		Product washerDryer = product("Darty FR=LAVE-LINGE SECHANT", null);
		addSource(washerDryer, "TYPE DE CHARGEMENT", "Frontal", "darty.com");

		service.onProduct(frontal, realVerticals.getConfigById("washing-machine"));
		service.onProduct(washerDryer, realVerticals.getConfigById("washing-machine"));

		assertThat(frontal.getAttributes().getIndexed().get("LOADING_TYPE").getValue()).isEqualTo("FRONT_LOADING");
		assertThat(frontal.getAttributes().getIndexed().get("WASHING_MACHINE_TYPE").getValue())
				.isEqualTo("FRONT_LOADING");
		assertThat(washerDryer.getAttributes().getIndexed().get("WASHING_MACHINE_TYPE").getValue())
				.isEqualTo("WASHER_DRYER");
	}

	/** Four doors or more are not side-by-side, two doors still are (GOU-4701). */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "4|", "5|", "2|SIDE_BY_SIDE" })
	void fourDoorsAreNotSideBySide(String doors, String expected) throws Exception {
		Product fridge = product(null, "Samsung RF65 side-by-side refrigerator");
		addSource(fridge, "NOMBRE DE PORTES", doors, "icecat.biz");

		service.onProduct(fridge, realVerticals.getConfigById("refrigerator"));

		IndexedAttribute derived = fridge.getAttributes().getIndexed().get("REFRIGERATOR_TYPE");
		assertThat(derived == null ? null : derived.getValue()).isEqualTo(expected);
	}

	/** Four doors or more are not American, two doors still are (GOU-4936). */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "4|", "2|AMERICAN_STYLE" })
	void fourDoorsAreNotAmerican(String doors, String expected) throws Exception {
		Product fridge = product("Darty FR=REFRIGERATEUR AMERICAIN", "Réfrigérateur américain Haier HFR3718ENMD 402 L");
		addSource(fridge, "NOMBRE DE PORTES", doors, "icecat.biz");

		service.onProduct(fridge, realVerticals.getConfigById("refrigerator"));

		IndexedAttribute derived = fridge.getAttributes().getIndexed().get("REFRIGERATOR_TYPE");
		assertThat(derived == null ? null : derived.getValue()).isEqualTo(expected);
	}

	/** The product type of a source gives a free-standing oven. */
	@Test
	void theProductTypeOfASourceGivesAFreeStandingOven() throws Exception {
		Product cooker = product(null, null);
		addSource(cooker, "TYPE DE PRODUIT", "Cuisinière", "darty.com");

		service.onProduct(cooker, realVerticals.getConfigById("oven"));

		assertThat(cooker.getAttributes().getIndexed().get("OVEN_INSTALLATION_TYPE").getValue())
				.isEqualTo("FREE_STANDING");
	}

	/** A datasource value wins over the categories; each signal of the derived value is a source. */
	@Test
	void aSourceValueWinsAndEachSignalIsASource() throws Exception {
		Product sourced = product("Darty FR=LAVE-LINGE HUBLOT", null);
		addSource(sourced, "TYPE DE CHARGEMENT", "Top", "boulanger.com");
		Product derived = product("Darty FR=LAVE-LINGE HUBLOT;Boulanger=GROS ELECTROMENAGER>LAVE-LINGE>LAVE-LINGE HUBLOT",
				"Lave-linge hublot Bosch WGG04409FR;Bosch WGG04409FR lave-linge hublot 9 kg");

		service.onProduct(sourced, realVerticals.getConfigById("washing-machine"));
		service.onProduct(derived, realVerticals.getConfigById("washing-machine"));

		assertThat(sourced.getAttributes().getIndexed().get("LOADING_TYPE").getValue()).isEqualTo("TOP_LOADING");
		assertThat(derived.getAttributes().getIndexed().get("LOADING_TYPE").getSource())
				.extracting(SourcedAttribute::getDataSourcename)
				.containsExactlyInAnyOrder("Darty FR", "Boulanger",
						AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE);
	}

	/**
	 * GOU-4448: a built-in merchant category replaces the "Pose libre" of rakuten.com alone, and a cooker category its
	 * "Intégré" or "Encastrable" (GOU-5911); not a title alone, not a value another datasource also carries, not when
	 * the signals disagree. Legitimate free-standing values stay.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			// Bosch 3HB4841G2, prod 18/12/2026
			"rakuten.com=Pose libre|Rakuten=GROS ELECTROMENAGER > FOUR ENCASTRABLE||BUILT_IN",
			"rakuten.com=Pose libre|Darty FR=GROS ELECTROMENAGER / FOUR ENCASTRABLE / FOUR VAPEUR||BUILT_IN",
			// GOU-5911: "Intégré" is built-in for an oven (Indesit IO 275P X, 8050147705254), with or without a category
			"rakuten.com=Intégré|Darty FR=GROS ELECTROMENAGER / FOUR / FOUR ENCASTRABLE||BUILT_IN",
			"rakuten.com=Intégré|||BUILT_IN",
			"rakuten.com=FULLY_INTEGRATED|||BUILT_IN",
			// GOU-5911: Proline PIC5060 (3615993771041) and Falcon NEX 90 (5028683106258) are cookers
			"rakuten.com=Intégré|Darty FR=GROS ELECTROMENAGER / CUISINIERES / CUISINIERE INDUCTION|Cuisinière Induction Proline Pic5060;Proline PIC5060 - Blanc|FREE_STANDING",
			"rakuten.com=Intégré|MDA Electromenager=PIANO DE CUISSON||FREE_STANDING",
			// Cooker titles alone, or next to a built-in category (Samsung NV7B41403BS, 8806094477504): unchanged
			"rakuten.com=Intégré||Cuisinière Proline PIC5060;Cuisinière induction Proline PIC5060|BUILT_IN",
			"rakuten.com=Intégré|Darty FR=FOUR ENCASTRABLE|Samsung - Four & cuisinière NV7B41403BS;Four et plaque, cuisinière Samsung NV7B41403BS|BUILT_IN",
			"rakuten.com=Intégré|Darty FR=FOUR ENCASTRABLE;Boulanger=GROS ELECTROMENAGER>CUISSON>CUISINIERE||BUILT_IN",
			"rakuten.com=Intégré|Rakuten=ELECTROMENAGER > FOURS ET CUISINIERES||BUILT_IN",
			// Another datasource carries the built-in value
			"rakuten.com=Intégré;darty.com=Encastrable|Boulanger=GROS ELECTROMENAGER>CUISSON>CUISINIERE||BUILT_IN",
			// A title alone does not replace a datasource value
			"rakuten.com=Pose libre||Four encastrable Bosch HBA534BS0;Bosch HBA534BS0 four encastrable multifonction|FREE_STANDING",
			// Another datasource carries the value
			"rakuten.com=Pose libre;darty.com=Pose libre|Rakuten=FOUR ENCASTRABLE||FREE_STANDING",
			// Built-in and cooker signals: no derived value, the source value stays
			"rakuten.com=Pose libre|Rakuten=FOUR ENCASTRABLE;Boulanger=GROS ELECTROMENAGER>CUISSON>CUISINIERE||FREE_STANDING",
			// Legitimate free-standing ovens and built-in values are unchanged
			"rakuten.com=Pose libre|Boulanger=GROS ELECTROMENAGER>CUISSON>CUISINIERE INDUCTION||FREE_STANDING",
			"rakuten.com=Pose libre|Rakuten=ELECTROMENAGER > FOURS ET CUISINIERES||FREE_STANDING",
			"rakuten.com=Encastrable|Rakuten=FOUR ENCASTRABLE||BUILT_IN",
			"rakuten.com=Encastrable|Boulanger=GROS ELECTROMENAGER>CUISSON>CUISINIERE||FREE_STANDING" })
	void aMerchantCategoryOverridesRakuten(String sources, String categories, String titles, String expected)
			throws Exception {
		Product product = product(categories, titles);
		ProductAttribute attribute = new ProductAttribute();
		attribute.setName("TYPE DE POSE");
		for (String entry : sources.split(";")) {
			String[] parts = entry.split("=", 2);
			attribute.addSourceAttribute(new SourcedAttribute(new Attribute("TYPE DE POSE", parts[1]), parts[0]));
		}
		product.getAttributes().getAll().put("TYPE DE POSE", attribute);

		service.onProduct(product, realVerticals.getConfigById("oven"));

		IndexedAttribute indexed = product.getAttributes().getIndexed().get("OVEN_INSTALLATION_TYPE");
		assertThat(indexed.getValue()).isEqualTo(expected);
	}

	/** The replaced value is derived: its provenance is {@code COMPUTED}, its sources the signals. */
	@Test
	void anOverridingValueIsComputed() throws Exception {
		Product product = product("Rakuten=GROS ELECTROMENAGER > FOUR ENCASTRABLE", null);
		addSource(product, "TYPE DE POSE", "Pose libre", "rakuten.com");

		service.onProduct(product, realVerticals.getConfigById("oven"));

		IndexedAttribute indexed = product.getAttributes().getIndexed().get("OVEN_INSTALLATION_TYPE");
		assertThat(indexed.getProvenance().sourceClass()).isEqualTo("COMPUTED");
		assertThat(indexed.getSource()).extracting(SourcedAttribute::getName)
				.containsExactly(AttributeValueDerivation.CATEGORY_SOURCE_NAME);
	}

	/** Without {@code overridesValues}, every value of the listed datasources is replaced (GOU-4448, GOU-4462). */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "|FREE_STANDING|BUILT_IN", "|FULLY_INTEGRATED|BUILT_IN",
			"free_standing|FREE_STANDING|BUILT_IN", "FREE_STANDING|FULLY_INTEGRATED|" })
	void overridesValuesLimitsTheReplacedValues(String overridesValues, String value, String expected) {
		AttributeConfig type = new AttributeConfig();
		type.setKey("OVEN_TYPE");
		type.setValueDerivations(List.of(new AttributeValueDerivationConfig("BUILT_IN", null, null,
				List.of("ENCASTRABLE"), null, null, null, null, List.of("rakuten.com"),
				overridesValues == null ? null : List.of(overridesValues))));
		AttributesConfig attributesConfig = new AttributesConfig();
		attributesConfig.setConfigs(List.of(type));
		Product product = product("rakuten.com=FOUR ENCASTRABLE", null);
		IndexedAttribute indexed = new IndexedAttribute("OVEN_TYPE", value);
		indexed.getSource().add(new SourcedAttribute(new Attribute("TYPE DE POSE", value), "rakuten.com"));

		IndexedAttribute overriding = AttributeValueDerivation.overriding(product, type, attributesConfig,
				Map.of("OVEN_TYPE", indexed), ShippedSourceClasses.RESOLVER);

		assertThat(overriding == null ? null : overriding.getValue()).isEqualTo(expected);
	}

	/** Without {@code overridesSources}, a datasource value always wins over a category. */
	@Test
	void withoutOverriddenSourcesTheDatasourceWins() {
		AttributeConfig type = new AttributeConfig();
		type.setKey("OVEN_TYPE");
		type.setValueDerivations(List.of(derivation("BUILT_IN", "ENCASTRABLE", List.of())));
		AttributesConfig attributesConfig = new AttributesConfig();
		attributesConfig.setConfigs(List.of(type));
		Product product = product("rakuten.com=FOUR ENCASTRABLE", null);
		IndexedAttribute indexed = new IndexedAttribute("OVEN_TYPE", "FREE_STANDING");
		indexed.getSource().add(new SourcedAttribute(new Attribute("TYPE DE POSE", "Pose libre"), "rakuten.com"));

		assertThat(AttributeValueDerivation.hasOverriddenSources(type)).isFalse();
		assertThat(AttributeValueDerivation.overriding(product, type, attributesConfig, Map.of("OVEN_TYPE", indexed),
				ShippedSourceClasses.RESOLVER)).isNull();
	}

	/**
	 * An {@code NC} entry gives no value and drops its {@code overrides} only: "combiné" vetoes "1 porte" but not
	 * "congélateur en bas", and alone gives nothing.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "REFRIGERATEUR 1 PORTE|ONE_DOOR", "REFRIGERATEUR 1 PORTE;REFRIGERATEUR COMBINE|",
			"CONGELATEUR EN BAS;REFRIGERATEUR COMBINE|BOTTOM_FREEZER", "REFRIGERATEUR COMBINE|",
			"CONGELATEUR EN BAS;REFRIGERATEUR 1 PORTE|" })
	void aRejectedEntryOnlyDropsItsOverrides(String categories, String expected) {
		AttributeConfig type = new AttributeConfig();
		type.setKey("FRIDGE_TYPE");
		type.setValueDerivations(List.of(derivation("BOTTOM_FREEZER", "CONGELATEUR EN BAS", List.of()),
				derivation("ONE_DOOR", "1 PORTE", List.of()),
				derivation(AttributeValueDerivation.REJECTED_VALUE, "COMBINE", List.of("ONE_DOOR"))));
		AttributesConfig attributesConfig = new AttributesConfig();
		attributesConfig.setConfigs(List.of(type));
		Product product = product(null, null);
		int i = 0;
		for (String category : categories.split(";")) {
			product.getCategoriesByDatasources().put("merchant" + i++, category);
		}

		IndexedAttribute derived = AttributeValueDerivation.derive(product, type, attributesConfig, Map.of());

		assertThat(derived == null ? null : derived.getValue()).isEqualTo(expected);
	}

	/**
	 * GOU-4505: the EPREL width settles the loading type and the family of a washing machine. At least 55 cm is a
	 * front-loader whatever a "LAVE-LINGE TOP" category or a merchant "Top" says, at most 45 cm a top; a washer-dryer
	 * keeps its family. Categories as in {@link #derivedValue}, then the EPREL width (empty: none) and the merchant
	 * loading type ({@code datasource=value}, empty: none); expected {@code LOADING_TYPE}, then
	 * {@code WASHING_MACHINE_TYPE}.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			// Valberg WF 1214 A W566C2 (3497670034614), bêta 18/12/2026
			"Electro Depot=ELECTRO DEPOT > LAVE-LINGE > LAVE-LINGE TOP||60||FRONT_LOADING|FRONT_LOADING",
			// Bosch WGG244ZMFR (4242005476404): "Top" of rakuten.com
			"||60|rakuten.com=Top|FRONT_LOADING|FRONT_LOADING",
			"Darty FR=LAVE-LINGE TOP||60|rakuten.com=Top|FRONT_LOADING|FRONT_LOADING",
			// Beko TB721: a real top
			"Electro Depot=ELECTRO DEPOT > LAVE-LINGE > LAVE-LINGE TOP||40||TOP_LOADING|TOP_LOADING",
			"Boulanger=GROS ELECTROMENAGER>LAVE-LINGE>LAVE-LINGE HUBLOT||45|darty.com=Frontal|TOP_LOADING|TOP_LOADING",
			// A washer-dryer keeps its family
			"|Lave-linge séchant Samsung WD80T4046CE;Samsung WD80T4046CE lavante-séchante 8 kg|60||FRONT_LOADING|WASHER_DRYER",
			"Darty FR=LAVE-LINGE SECHANT;Electro Depot=LAVE-LINGE TOP||60||FRONT_LOADING|WASHER_DRYER",
			// Between 46 and 54 cm, no signal: front and top disagree
			"Electro Depot=LAVE-LINGE TOP;Boulanger=LAVE-LINGE HUBLOT||51|||",
			// Width alone gives the value
			"||60||FRONT_LOADING|FRONT_LOADING",
			"||42||TOP_LOADING|TOP_LOADING" })
	void theEprelWidthSettlesTheLoadingType(String categories, String titles, String width, String loadingType,
			String expectedLoadingType, String expectedFamily) throws Exception {
		Product product = product(categories, titles);
		if (width != null) {
			addSource(product, "DIMENSIONWIDTH", width, "eprel");
		}
		if (loadingType != null) {
			String[] parts = loadingType.split("=", 2);
			addSource(product, "CHARGEMENT", parts[1], parts[0]);
		}

		service.onProduct(product, realVerticals.getConfigById("washing-machine"));

		Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
		assertThat(indexed.get("LOADING_TYPE") == null ? null : indexed.get("LOADING_TYPE").getValue())
				.as("LOADING_TYPE").isEqualTo(expectedLoadingType);
		assertThat(indexed.get("WASHING_MACHINE_TYPE") == null ? null
				: indexed.get("WASHING_MACHINE_TYPE").getValue()).as("WASHING_MACHINE_TYPE")
				.isEqualTo(expectedFamily);
	}

	/**
	 * GOU-4625: EPREL gives a wash-and-dry energy class or capacity to washer-dryers only, which wins over a "HUBLOT"
	 * category and a width of 60 cm; the loading type stays front. Categories as in {@link #derivedValue}, then the
	 * EPREL width and the EPREL raw attributes ({@code name=value}, empty: none); expected {@code LOADING_TYPE}, then
	 * {@code WASHING_MACHINE_TYPE}.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			// Samsung WD90DG5G34BE (8806095513904), bêta 19/12/2026
			"Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT|60|ENERGYCLASSWASHANDDRY=E|FRONT_LOADING|WASHER_DRYER",
			"Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT||RATEDCAPACITYWASHANDDRY=6|FRONT_LOADING|WASHER_DRYER",
			"|60|ENERGYCLASSWASHANDDRY=D|FRONT_LOADING|WASHER_DRYER",
			// A washing machine of 60 cm without wash-and-dry data stays front, a top of 40 cm stays top
			"Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT|60|ENERGYCLASS=A|FRONT_LOADING|FRONT_LOADING",
			"Electro Depot=ELECTRO DEPOT > LAVE-LINGE > LAVE-LINGE TOP|40||TOP_LOADING|TOP_LOADING",
			// An empty EPREL value is no signal
			"Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT|60|ENERGYCLASSWASHANDDRY= |FRONT_LOADING|FRONT_LOADING" })
	void theEprelWashAndDryDataGivesAWasherDryer(String categories, String width, String eprel,
			String expectedLoadingType, String expectedFamily) throws Exception {
		Product product = product(categories, null);
		if (width != null) {
			addSource(product, "DIMENSIONWIDTH", width, "eprel");
		}
		if (eprel != null) {
			String[] parts = eprel.split("=", 2);
			addSource(product, parts[0], parts[1], "eprel");
		}

		service.onProduct(product, realVerticals.getConfigById("washing-machine"));

		Map<String, IndexedAttribute> indexed = product.getAttributes().getIndexed();
		assertThat(indexed.get("LOADING_TYPE") == null ? null : indexed.get("LOADING_TYPE").getValue())
				.as("LOADING_TYPE").isEqualTo(expectedLoadingType);
		assertThat(indexed.get("WASHING_MACHINE_TYPE") == null ? null
				: indexed.get("WASHING_MACHINE_TYPE").getValue()).as("WASHING_MACHINE_TYPE")
				.isEqualTo(expectedFamily);
	}

	/**
	 * GOU-4939: on a product EPREL registers as a washing machine, a height of at most 100 cm drops the washer-dryer of
	 * a merchant; a washer and dryer tower of the same group keeps it. Categories and titles as in
	 * {@link #derivedValue}, then the EPREL group (empty: no record) and the raw attributes ({@code datasource:name=value},
	 * {@code ;}-separated); expected {@code WASHING_MACHINE_TYPE}.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			// Candy EY 27S7-S (8059019115641), bêta 23/12/2026
			"Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE SECHANT||washingmachines2019|eprel:DIMENSIONHEIGHT=85;eprel:DIMENSIONWIDTH=60|FRONT_LOADING",
			// Washer-dryer titles are dropped too
			"|Lave-linge séchant Whirlpool FFS 9269 SB FR;Whirlpool FFS 9269 SB FR lavante-séchante|washingmachines2019|eprel:DIMENSIONHEIGHT=85;eprel:DIMENSIONWIDTH=60|FRONT_LOADING",
			// 8016361939554: former group, dimensions of Icecat only
			"Darty FR=LAVE-LINGE SECHANT||washingmachines|icecat.biz:HAUTEUR=85;icecat.biz:CHARGEMENT=Frontal|FRONT_LOADING",
			// LG tower (8806084115218): its height is out of the bounds of the vertical, so not indexed
			"Darty FR=LAVE-LINGE SECHANT||washingmachines2019|eprel:DIMENSIONHEIGHT=189;eprel:DIMENSIONWIDTH=60|WASHER_DRYER",
			"Darty FR=LAVE-LINGE SECHANT||washingmachines2019|eprel:DIMENSIONWIDTH=60|WASHER_DRYER",
			// Between the limit and the bounds of the vertical
			"Darty FR=LAVE-LINGE SECHANT||washingmachines2019|eprel:DIMENSIONHEIGHT=110;eprel:DIMENSIONWIDTH=60|WASHER_DRYER",
			// A merchant height does not count
			"Darty FR=LAVE-LINGE SECHANT||washingmachines2019|darty.com:HAUTEUR=85;eprel:DIMENSIONWIDTH=60|WASHER_DRYER",
			// A real washer-dryer, and a product without EPREL record
			"Darty FR=LAVE-LINGE SECHANT||washerdriers2019|eprel:DIMENSIONHEIGHT=85;eprel:DIMENSIONWIDTH=60|WASHER_DRYER",
			"Darty FR=LAVE-LINGE SECHANT|||icecat.biz:HAUTEUR=85;icecat.biz:CHARGEMENT=Frontal|WASHER_DRYER",
			// Former regulation: Samsung 8806090607110, Bosch 4242003828779
			"Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT||washerdriers|eprel:ENERGYANNUALWASHANDDRY=1700|WASHER_DRYER",
			"Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT||washerdriers|eprel:WATERANNUALWASHANDDRY=11400|WASHER_DRYER" })
	void theEprelGroupAndHeightDropAMerchantWasherDryer(String categories, String titles, String eprelGroup,
			String attributes, String expected) throws Exception {
		Product product = product(categories, titles);
		if (eprelGroup != null) {
			EprelProduct eprel = new EprelProduct();
			eprel.setProductGroup(eprelGroup);
			product.setEprelDatas(eprel);
		}
		for (String attribute : attributes.split(";")) {
			String[] parts = attribute.split("[:=]", 3);
			addSource(product, parts[1], parts[2], parts[0]);
		}

		service.onProduct(product, realVerticals.getConfigById("washing-machine"));

		assertThat(product.getAttributes().getIndexed().get("WASHING_MACHINE_TYPE").getValue()).isEqualTo(expected);
	}

	/**
	 * GOU-4625: an Icecat "Top-load" on a front-loader of at least 55 cm is replaced, alone or with a merchant value
	 * (Electrolux LFR62E114S, Samsung WW70K5410UW); on a top of 40 cm it stays.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "60|icecat.biz|FRONT_LOADING", "60|icecat.biz;rakuten.com|FRONT_LOADING",
			"40|icecat.biz|TOP_LOADING" })
	void theEprelWidthOverridesAnIcecatTopLoad(String width, String datasources, String expected) throws Exception {
		Product product = product("Darty FR=GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT", null);
		ProductAttribute loading = new ProductAttribute();
		loading.setName("CHARGEMENT");
		for (String datasource : datasources.split(";")) {
			loading.addSourceAttribute(new SourcedAttribute(new Attribute("CHARGEMENT", "Top-load"), datasource));
		}
		product.getAttributes().getAll().put("CHARGEMENT", loading);
		addSource(product, "DIMENSIONWIDTH", width, "eprel");

		service.onProduct(product, realVerticals.getConfigById("washing-machine"));

		assertThat(product.getAttributes().getIndexed().get("LOADING_TYPE").getValue()).isEqualTo(expected);
	}

	/**
	 * Without EPREL width, the GOU-4440 signals decide; an Icecat width or a value a datasource not listed also gives
	 * stays.
	 */
	@Test
	void onlyTheEprelWidthOverridesAMerchantValue() throws Exception {
		Product icecatWidth = product("Electro Depot=LAVE-LINGE TOP", null);
		addSource(icecatWidth, "LARGEUR", "60", "icecat.biz");
		Product noWidth = product(null, null);
		addSource(noWidth, "CHARGEMENT", "Top", "rakuten.com");
		Product alsoOther = product(null, null);
		ProductAttribute loading = new ProductAttribute();
		loading.setName("CHARGEMENT");
		loading.addSourceAttribute(new SourcedAttribute(new Attribute("CHARGEMENT", "Top"), "rakuten.com"));
		loading.addSourceAttribute(new SourcedAttribute(new Attribute("CHARGEMENT", "Top"), "wikidata.org"));
		alsoOther.getAttributes().getAll().put("CHARGEMENT", loading);
		addSource(alsoOther, "DIMENSIONWIDTH", "60", "eprel");

		service.onProduct(icecatWidth, realVerticals.getConfigById("washing-machine"));
		service.onProduct(noWidth, realVerticals.getConfigById("washing-machine"));
		service.onProduct(alsoOther, realVerticals.getConfigById("washing-machine"));

		assertThat(icecatWidth.getAttributes().getIndexed().get("LOADING_TYPE").getValue()).isEqualTo("TOP_LOADING");
		assertThat(noWidth.getAttributes().getIndexed().get("LOADING_TYPE").getValue()).isEqualTo("TOP_LOADING");
		assertThat(noWidth.getAttributes().getIndexed().get("WASHING_MACHINE_TYPE").getValue())
				.isEqualTo("TOP_LOADING");
		assertThat(alsoOther.getAttributes().getIndexed().get("LOADING_TYPE").getValue()).isEqualTo("TOP_LOADING");
	}

	/** The replaced merchant value is derived from the EPREL width: provenance {@code COMPUTED}, source {@code eprel}. */
	@Test
	void aWidthOverridingValueIsComputed() throws Exception {
		Product product = product(null, null);
		addSource(product, "CHARGEMENT", "Top", "rakuten.com");
		addSource(product, "DIMENSIONWIDTH", "60", "eprel");

		service.onProduct(product, realVerticals.getConfigById("washing-machine"));

		IndexedAttribute indexed = product.getAttributes().getIndexed().get("LOADING_TYPE");
		assertThat(indexed.getProvenance().sourceClass()).isEqualTo("COMPUTED");
		assertThat(indexed.getSource()).extracting(SourcedAttribute::getDataSourcename, SourcedAttribute::getName)
				.containsExactly(tuple("eprel", "WIDTH"));
	}

	/** A range reads the listed datasources only, all in the range, or the elected value without datasource listed. */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = { "eprel=60|eprel|FRONT", "eprel=50|eprel|", "icecat.biz=60|eprel|",
			"icecat.biz=60||FRONT", "eprel=abc|eprel|" })
	void aNumericRangeReadsTheListedSources(String values, String sources, String expected) {
		AttributeConfig type = new AttributeConfig();
		type.setKey("TYPE");
		type.setValueDerivations(List.of(new AttributeValueDerivationConfig("FRONT", null, null, null, null, null,
				null, null, null, null,
				new AttributeNumericRangeConfig("WIDTH", sources == null ? null : List.of(sources), 55.0, null),
				null, null, null)));
		AttributesConfig attributesConfig = new AttributesConfig();
		attributesConfig.setConfigs(List.of(type));
		IndexedAttribute width = new IndexedAttribute("WIDTH", "60");
		width.setNumericValue(60.0);
		for (String entry : values.split(";")) {
			String[] parts = entry.split("=", 2);
			SourcedAttribute source = new SourcedAttribute(new Attribute("WIDTH", parts[1]), parts[0]);
			source.setCleanedValue(parts[1]);
			width.getSource().add(source);
		}

		IndexedAttribute derived = AttributeValueDerivation.derive(product(null, null), type, attributesConfig,
				Map.of("WIDTH", width));

		assertThat(derived == null ? null : derived.getValue()).isEqualTo(expected);
	}

	private static AttributeValueDerivationConfig derivation(String value, String categoryPattern,
			List<String> overrides) {
		return new AttributeValueDerivationConfig(value, null, null, List.of(categoryPattern), null, null, null,
				overrides, null, null);
	}

	private static Product product(String categories, String titles) {
		Product product = new Product(4242003902547L);
		product.getAttributes().setAll(new LinkedHashMap<>());
		product.setOfferNames(new LinkedHashSet<>(titles == null ? List.of() : List.of(titles.split(";"))));
		Map<String, String> byDatasource = new HashMap<>();
		if (categories != null) {
			for (String entry : categories.split(";")) {
				String[] parts = entry.split("=", 2);
				byDatasource.put(parts[0], parts[1]);
			}
		}
		product.setCategoriesByDatasources(byDatasource);
		return product;
	}

	private static void addSource(Product product, String name, String value, String datasourceName) {
		ProductAttribute attribute = new ProductAttribute();
		attribute.setName(name);
		attribute.addSourceAttribute(new SourcedAttribute(new Attribute(name, value), datasourceName));
		product.getAttributes().getAll().put(name, attribute);
	}
}
