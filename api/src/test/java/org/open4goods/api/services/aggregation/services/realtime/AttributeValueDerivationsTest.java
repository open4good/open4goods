package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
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
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributeValueDerivationConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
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
	 * GOU-4448: a built-in merchant category replaces the "Pose libre" of rakuten.com alone; not a title alone, not a
	 * value another datasource also carries, not when the signals disagree, not another value (GOU-4462). Legitimate
	 * free-standing values stay.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = '|', value = {
			// Bosch 3HB4841G2, prod 18/12/2026
			"rakuten.com=Pose libre|Rakuten=GROS ELECTROMENAGER > FOUR ENCASTRABLE||BUILT_IN",
			"rakuten.com=Pose libre|Darty FR=GROS ELECTROMENAGER / FOUR ENCASTRABLE / FOUR VAPEUR||BUILT_IN",
			// GOU-4462: only the free-standing value is replaced, fully integrated is a more precise built-in
			"rakuten.com=Intégré|Rakuten=GROS ELECTROMENAGER > FOUR ENCASTRABLE||FULLY_INTEGRATED",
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
			// No overridesSources on the free-standing entry
			"rakuten.com=Encastrable|Boulanger=GROS ELECTROMENAGER>CUISSON>CUISINIERE||BUILT_IN" })
	void aBuiltInCategoryOverridesRakuten(String sources, String categories, String titles, String expected)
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

		IndexedAttribute overriding = AttributeValueDerivation.overriding(product, type, attributesConfig, indexed);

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
		assertThat(AttributeValueDerivation.overriding(product, type, attributesConfig, indexed)).isNull();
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

		IndexedAttribute derived = AttributeValueDerivation.derive(product, type, attributesConfig);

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
