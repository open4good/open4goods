package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.ProductNature;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * German excluding tokens, nature markers, title patterns and attribute synonyms (GOU-4402), on the real vertical
 * configuration. German products reach their vertical by their Icecat category id (GOU-4372); the German forms take
 * out their accessories and spare parts, and never touch a French category.
 */
class GermanClassificationTest {

	private static final String ICECAT = VerticalsConfigService.ICECAT_CATEGORIES_DATASOURCE;
	private static final String MERCHANT = "Merchant AT";
	private static final int TELEVISIONS = 1584;
	private static final int DISHWASHERS = 1324;
	private static final int REFRIGERATORS = 1873;

	/** Every German category form added by GOU-4402, as written in the YAML. */
	private static final Set<String> GERMAN_CATEGORY_FORMS = Set.of("ZUBEHOR", "ZUBEHOER", "EISENWAREN", "KABEL ",
			"-KABEL", "MOBEL", "MOEBEL", "ERSATZTEIL", "SCHUTZHULLE", "SCHUTZHUELLE", "HANDYHULLE", "HANDYHUELLE",
			"PFLEGEMITTEL", "REINIGUNGSMITTEL", "& ZUBEHOR", "UND ZUBEHOR", "& ZUBEHOER", "UND ZUBEHOER", "DUNSTABZUG",
			"KOCHFELD", "MIKROWELLE", "FRITTEUSE", "MINIBACKOFEN", "MINI-BACKOFEN", "PIZZAOFEN", "TOASTER", "KAMINOFEN",
			"HOLZHERD", "GASTRONOMIE", "KUHLVITRINE", "KUEHLVITRINE", "KUHLBOX", "KUEHLBOX", "AUTOKUHLSCHRANK",
			"AUTOKUEHLSCHRANK", "EISWURFELBEREITER", "EISWUERFELBEREITER", "PC-MONITOR", "POWERBANK", "TASTENHANDY",
			"FESTNETZ", "SCHNURLOS", "LUFTKUHLER", "LUFTKUEHLER", "LUFTREINIGER", "HAARTROCKNER", "HANDTUCHTROCKNER",
			"HEIZKORPER", "HEIZKOERPER", "NOTEBOOKTASCHE", "LAPTOPTASCHE", "NETZTEIL", "LADEGERAT", "LADEGERAET", "FILTER",
			"ZIGARRE");

	private static VerticalsConfigService service;

	@BeforeAll
	static void setUp() throws Exception {
		service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	private static String vertical(Map<String, String> categories, List<String> titles, Integer icecatCategoryId) {
		VerticalConfig vertical = service.getVerticalForProduct(categories, titles, null, null, null,
				icecatCategoryId);
		return vertical == null ? null : vertical.getId();
	}

	@Test
	void germanProductsReachTheirVertical() {
		assertThat(vertical(Map.of(ICECAT, "FERNSEHER"),
				List.of("Samsung GQ55Q80D 55 Zoll QLED Fernseher", "Samsung QLED 4K Smart TV 138 cm"), TELEVISIONS))
				.isEqualTo("tv");
		assertThat(vertical(Map.of(ICECAT, "KUHLSCHRANKE"),
				List.of("Liebherr Kühlschrank 300 Liter EEK D", "Liebherr Kühl-Gefrierkombination"), REFRIGERATORS))
				.isEqualTo("refrigerator");
	}

	@Test
	void germanAccessoriesAndSparePartsAreExcluded() {
		assertThat(vertical(Map.of(ICECAT, "FERNSEHER", MERCHANT, "TV & VIDEO > TV-ZUBEHOR > WANDHALTERUNGEN"),
				List.of("Wandhalterung für Fernseher"), TELEVISIONS)).isNull();
		assertThat(vertical(Map.of(ICECAT, "GESCHIRRSPUELER", MERCHANT, "HAUSHALT > GESCHIRRSPULER ERSATZTEILE"),
				List.of("Bosch Besteckkorb Ersatzteil"), DISHWASHERS)).isNull();
		assertThat(vertical(Map.of(ICECAT, "KUHLSCHRANKE", MERCHANT, "CAMPING > KUHLBOXEN"),
				List.of("Kühlbox 12V"), REFRIGERATORS)).isNull();
	}

	@Test
	void germanTitlesTakeTheProductOutOfItsVertical() {
		assertThat(vertical(Map.of(ICECAT, "KUHLSCHRANKE"),
				List.of("Thermoelektrische Kühlbox 25 L", "Mini Kühlschrank 12V Auto"), REFRIGERATORS)).isNull();
		assertThat(vertical(Map.of(ICECAT, "KUHLSCHRANKE"),
				List.of("Kosmetik Kühlschrank 4 L", "Kosmetik Mini-Kühlschrank"), REFRIGERATORS)).isNull();

		VerticalConfig airConditioner = service.getConfigById("air-conditioner");
		assertThat(service.isExcludedByTitles(airConditioner, List.of("Daikin Innengerät FTXM35A"))).isTrue();
		assertThat(service.isExcludedByTitles(airConditioner, List.of("Mitsubishi Außengerät MUZ-LN35"))).isTrue();
		assertThat(service.isExcludedByTitles(airConditioner, List.of("Abdeckung für Klimagerät"))).isTrue();
		assertThat(service.isExcludedByTitles(airConditioner,
				List.of("Split-Klimaanlage mit Innengerät und Außengerät"))).isFalse();
		assertThat(service.isExcludedByTitles(airConditioner, List.of("Multisplit 1 Außengerät + 2 Innengeräte")))
				.isFalse();
		assertThat(service.isExcludedByTitles(airConditioner, List.of("Klimaanlage Komplettset 3,5 kW"))).isFalse();

		VerticalConfig wineCooler = service.getConfigById("wine-cooler");
		assertThat(service.isExcludedByTitles(wineCooler, List.of("Kühlbox mit Flaschenhalter"))).isTrue();
		assertThat(service.isExcludedByTitles(wineCooler, List.of("Weinkühlschrank 46 Flaschen"))).isFalse();
	}

	@Test
	void germanNatureMarkers() {
		assertThat(service.getNatureForCategories(List.of("Haushalt > Waschmaschinen Ersatzteile")))
				.isEqualTo(ProductNature.SPARE_PART);
		assertThat(service.getNatureForCategories(List.of("Handy > Schutzhüllen"))).isEqualTo(ProductNature.ACCESSORY);
		assertThat(service.getNatureForCategories(List.of("Fernseher > TV-Zubehör")))
				.isEqualTo(ProductNature.ACCESSORY);
		assertThat(service.getNatureForCategories(List.of("Fernseher & Zubehör > Fernseher"))).isNull();
	}

	@Test
	void germanMerchantAttributeNamesResolveToTheirKey() {
		VerticalConfig washingMachine = service.getConfigById("washing-machine");
		assertThat(washingMachine.getAttributesConfig().getKeyForValue("Gewicht")).isEqualTo("WEIGHT");
		assertThat(washingMachine.getAttributesConfig().getKeyForValue("Energieeffizienzklasse"))
				.isEqualTo("CLASSE_ENERGY");
		assertThat(washingMachine.getAttributesConfig().getKeyForValue("Schleuderdrehzahl")).isEqualTo("SPIN_SPEED");
		VerticalConfig refrigerator = service.getConfigById("refrigerator");
		assertThat(refrigerator.getAttributesConfig().getKeyForValue("Geräuschpegel")).isEqualTo("NOISE_LEVEL");
		assertThat(refrigerator.getAttributesConfig().getKeyForValue("Nutzinhalt Kühlteil"))
				.isEqualTo("FRIDGE_NET_CAPACITY");
	}

	@Test
	void everyGermanFormIsConfigured() {
		VerticalConfig defaults = service.getDefaultConfig();
		List<String> configured = new ArrayList<>();
		configured.addAll(defaults.getSparePartCategoryMarkers());
		configured.addAll(defaults.getAccessoryCategoryMarkers());
		configured.addAll(defaults.getNatureNeutralCategoryFragments());
		service.getConfigsWithoutDefault().forEach(v -> configured.addAll(v.getExcludingTokensFromCategoriesMatching()));
		assertThat(configured).containsAll(GERMAN_CATEGORY_FORMS);
	}

	/**
	 * The French classification is unchanged: no German form is found in a French category, neither in the
	 * {@code matchingCategories} of a vertical nor in the real categories of the replay exports.
	 */
	@Test
	void noGermanFormIsFoundInAFrenchCategory() throws IOException {
		List<String> frenchCategories = new ArrayList<>();
		service.getConfigsWithoutDefault().forEach(v -> v.getMatchingCategories().values()
				.forEach(categories -> categories.forEach(c -> frenchCategories.add(IdHelper.getCategoryName(c)))));
		ObjectMapper mapper = new ObjectMapper();
		Resource[] exports = new PathMatchingResourcePatternResolver().getResources("classpath:/category-vote/*.json");
		Resource[] wineExports = new PathMatchingResourcePatternResolver().getResources("classpath:/wine-cooler/*.json");
		for (Resource export : concat(exports, wineExports)) {
			try (InputStream in = export.getInputStream()) {
				collectTexts(mapper.readTree(in), frenchCategories);
			}
		}
		assertThat(frenchCategories).hasSizeGreaterThan(1000);

		for (String category : frenchCategories) {
			for (String form : GERMAN_CATEGORY_FORMS) {
				assertThat(category).as("German form « %s »", form).doesNotContain(form);
			}
		}
	}

	private static Resource[] concat(Resource[] a, Resource[] b) {
		Resource[] all = new Resource[a.length + b.length];
		System.arraycopy(a, 0, all, 0, a.length);
		System.arraycopy(b, 0, all, a.length, b.length);
		return all;
	}

	private static void collectTexts(JsonNode node, List<String> texts) {
		if (node.isString()) {
			String category = IdHelper.getCategoryName(node.asString());
			if (category != null) {
				texts.add(category);
			}
		} else {
			node.forEach(child -> collectTexts(child, texts));
		}
	}
}
