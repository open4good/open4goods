package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The category formats of the Darty FR and Fnac FR feeds (GOU-5179), values as indexed in production and on the beta on
 * 2026-12-25. {@link VerticalsConfigService#matchingKey} reduces the four Darty formats to one; the Fnac ones are listed
 * in {@code smartphones.yml}.
 */
class DartyFnacCategoriesTest {

	private static final String DARTY = "Darty FR";
	private static final String FNAC = "Fnac FR";
	private static final String PHONES = "TELEPHONIE ET MOBILITE / TELEPHONE MOBILE / ";
	private static final String SMARTPHONE = PHONES + "SMARTPHONE | TELEPHONE MOBILE | SMARTPHONE";
	private static final String FNAC_TAXONOMY = " | APPAREILS ELECTRONIQUES > COMMUNICATIONS > TELEPHONIE > TELEPHONES MOBILES > SMARTPHONES";
	private static final String FNAC_PHONES = "GPS & EBOOK & TELEPHONES TELEPHONE MOBILE" + FNAC_TAXONOMY;

	private static VerticalsConfigService service;

	@BeforeAll
	static void setUp() {
		service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	private static String classify(Map<String, String> categories, String... offerNames) {
		VerticalConfig vertical = service.getVerticalForProduct(categories, List.of(offerNames), null);
		return vertical == null ? null : vertical.getId();
	}

	@ParameterizedTest
	@CsvSource(delimiter = ';', value = {
			"smartphones; TELEPHONIE ET MOBILITE; TELEPHONE MOBILE; SMARTPHONE",
			"smartphones; TELEPHONIE ET MOBILITE; TELEPHONE MOBILE; IPHONE",
			"smartphones; TELEPHONIE ET MOBILITE; TELEPHONE MOBILE; TELEPHONE PORTABLE",
			"air-conditioner; GROS ELECTROMENAGER; CLIMATISEUR; CLIMATISEUR FIXE",
			"dishwasher; GROS ELECTROMENAGER; LAVE-VAISSELLE; LAVE-VAISSELLE POSE LIBRE",
			"dishwasher; GROS ELECTROMENAGER; LAVE-VAISSELLE; LAVE-VAISSELLE ENCASTRABLE",
			"dishwasher; GROS ELECTROMENAGER; LAVE-VAISSELLE; LAVE-VAISSELLE",
			"oven; GROS ELECTROMENAGER; FOUR; FOUR ENCASTRABLE",
			"oven; GROS ELECTROMENAGER; CUISINIERES; PIANO DE CUISSON",
			"refrigerator; GROS ELECTROMENAGER; REFRIGERATEUR; REFRIGERATEUR 1 PORTE",
			"refrigerator; GROS ELECTROMENAGER; REFRIGERATEUR; REFRIGERATEUR BAR",
			"refrigerator; GROS ELECTROMENAGER; REFRIGERATEUR; REFRIGERATEUR TOP",
			"refrigerator; GROS ELECTROMENAGER; REFRIGERATEUR CONGELATEUR; REFRIGERATEUR CONGELATEUR EN BAS",
			"refrigerator; GROS ELECTROMENAGER; REFRIGERATEUR CONGELATEUR; REFRIGERATEUR CONGELATEUR EN HAUT",
			"refrigerator; GROS ELECTROMENAGER; REFRIGERATEUR CONGELATEUR; REFRIGERATEUR MULTI-PORTES",
			"refrigerator; GROS ELECTROMENAGER; REFRIGERATEUR CONGELATEUR; REFRIGERATEUR AMERICAIN",
			"washing-machine; GROS ELECTROMENAGER; LAVE-LINGE; LAVE-LINGE HUBLOT",
			"washing-machine; GROS ELECTROMENAGER; LAVE-LINGE; LAVE-LINGE TOP",
			"washing-machine; GROS ELECTROMENAGER; LAVE-LINGE; LAVE-LINGE SECHANT",
			"washing-machine; GROS ELECTROMENAGER; LAVE-LINGE; MINI LAVE-LINGE" })
	void theFourDartyFormatsGiveTheSameVertical(String vertical, String root, String middle, String leaf) {
		String chain = String.join(" / ", root, middle, leaf);
		String arrows = String.join(">", root, middle, leaf);
		for (String category : List.of(String.join(" | ", chain, arrows, middle, leaf),
				String.join(" | ", chain, middle, leaf), chain + " | " + chain,
				String.join(" | ", root, arrows, middle, root), chain)) {
			assertThat(VerticalsConfigService.matchingKey(DARTY, category)).isEqualTo(chain);
			assertThat(classify(Map.of(DARTY, category))).as(category).isEqualTo(vertical);
		}
		// The batch selects by the exact strings of the YAML: the format of the current feed must be one of them
		assertThat(service.getConfigById(vertical).getMatchingCategories().get(DARTY))
				.contains(String.join(" | ", chain, middle, leaf));
	}

	/** A slash inside a segment is kept: the arrow format gives the same chain. */
	@Test
	void slashInsideASegment() {
		String chain = "PETIT ELECTROMENAGER CUISINE / MINI-FOUR / RECHAUD / FOUR POSABLE / MINI FOUR / FOUR POSABLE";
		assertThat(VerticalsConfigService.matchingKey(DARTY,
				"PETIT ELECTROMENAGER CUISINE | PETIT ELECTROMENAGER CUISINE>MINI-FOUR / RECHAUD / FOUR POSABLE>MINI FOUR / FOUR POSABLE | MINI-FOUR / RECHAUD / FOUR POSABLE | PETIT ELECTROMENAGER CUISINE"))
				.isEqualTo(chain);
		assertThat(VerticalsConfigService.matchingKey(DARTY,
				chain + " | MINI-FOUR / RECHAUD / FOUR POSABLE | MINI FOUR / FOUR POSABLE")).isEqualTo(chain);
	}

	@Test
	void otherCategoriesAndDatasourcesAreUnchanged() {
		for (String category : List.of("TELEPHONIE ET MOBILITE | TELEPHONE MOBILE", "SMARTPHONE", "")) {
			assertThat(VerticalsConfigService.matchingKey(DARTY, category)).isEqualTo(category);
		}
		assertThat(VerticalsConfigService.matchingKey(DARTY, null)).isNull();
		for (String datasource : List.of("darty.com", FNAC, "Cdiscount FR", "all")) {
			assertThat(VerticalsConfigService.matchingKey(datasource, SMARTPHONE)).isEqualTo(SMARTPHONE);
		}
	}

	@Test
	void sameDartyCategoryInTwoVerticalsIsRefusedWhateverItsFormat() {
		VerticalConfig smartphones = vertical("smartphones", SMARTPHONE);
		VerticalConfig tv = vertical("tv", PHONES + "SMARTPHONE | " + PHONES + "SMARTPHONE");
		assertThatThrownBy(() -> VerticalsConfigService.categoriesToVertical(List.of(smartphones, tv)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContainingAll(PHONES + "SMARTPHONE", "smartphones", "tv");
	}

	private static VerticalConfig vertical(String id, String category) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(id);
		vertical.setMatchingCategories(Map.of(DARTY, Set.of(category)));
		return vertical;
	}

	/** The four products of the issue, with their beta categories. */
	@Test
	void smartphonesOfTheIssue() {
		String fnacRepeated = "348 | MOBILE PHONES | " + FNAC_PHONES + FNAC_TAXONOMY;
		assertThat(classify(Map.of(DARTY, SMARTPHONE, FNAC, fnacRepeated))).as("2610100041575").isEqualTo("smartphones");
		assertThat(classify(Map.of(DARTY, PHONES + "IPHONE | TELEPHONE MOBILE | IPHONE", FNAC, fnacRepeated)))
				.as("2610100027913").isEqualTo("smartphones");
		assertThat(classify(Map.of(DARTY, SMARTPHONE))).as("3562678495948, 1819726187716").isEqualTo("smartphones");
	}

	@Test
	void theFourFnacFormats() {
		for (String category : List.of(FNAC_PHONES, FNAC_PHONES + FNAC_TAXONOMY, "348 | MOBILE PHONES | " + FNAC_PHONES,
				"348 | MOBILE PHONES | " + FNAC_PHONES + FNAC_TAXONOMY)) {
			assertThat(classify(Map.of(FNAC, category))).as(category).isEqualTo("smartphones");
		}
	}

	/** Basic phones, cases, spare parts, professional and countertop appliances: the exclusions still apply. */
	@Test
	void categoriesLeftOut() {
		for (String category : List.of(
				PHONES + "TELEPHONE PORTABLE BASIQUE | TELEPHONE MOBILE | TELEPHONE PORTABLE BASIQUE",
				PHONES + "COQUE ET ETUI | TELEPHONE MOBILE | COQUE ET ETUI",
				"GROS ELECTROMENAGER / FOUR / TIROIR DE RANGEMENT | FOUR | TIROIR DE RANGEMENT",
				"GROS ELECTROMENAGER / CLIMATISEUR / CLIMATISEUR MOBILE | CLIMATISEUR | CLIMATISEUR MOBILE",
				"GROS ELECTROMENAGER / CLIMATISEUR / PIECES DETACHEES CLIMATISEUR | CLIMATISEUR | PIECES DETACHEES CLIMATISEUR",
				"GROS ELECTROMENAGER / LAVE-VAISSELLE / ACCESSOIRE POUR LAVE-VAISSELLE | LAVE-VAISSELLE | ACCESSOIRE POUR LAVE-VAISSELLE",
				"GROS ELECTROMENAGER / FROID CHR / ARMOIRE REFRIGEREE PRO | FROID CHR | ARMOIRE REFRIGEREE PRO",
				"PETIT ELECTROMENAGER CUISINE / BARBECUE ET PLANCHA / FOUR A PIZZA | BARBECUE ET PLANCHA | FOUR A PIZZA",
				"PETIT ELECTROMENAGER CUISINE / MINI-FOUR / RECHAUD / FOUR POSABLE / MINI FOUR / FOUR POSABLE | MINI-FOUR / RECHAUD / FOUR POSABLE | MINI FOUR / FOUR POSABLE")) {
			assertThat(classify(Map.of(DARTY, category))).as(category).isNull();
		}
		// Fnac files basic phones as smartphones: the Darty row outvotes it
		assertThat(classify(Map.of(FNAC, "348 | MOBILE PHONES | " + FNAC_PHONES, DARTY,
				PHONES + "TELEPHONE PORTABLE BASIQUE | TELEPHONE MOBILE | TELEPHONE PORTABLE BASIQUE"))).isNull();
		// Fnac rows alone: only the titles tell (GOU-4695)
		assertThat(classify(Map.of(FNAC, "348 | MOBILE PHONES | " + FNAC_PHONES),
				"Téléphone à clapet pour senior double écran")).isNull();
	}

	/** Products that Darty files under an open category: only the titles tell (beta, 2026-12-25). */
	@Test
	void foreignTitlesAreLeftOut() {
		String dishwasher = "GROS ELECTROMENAGER / LAVE-VAISSELLE / LAVE-VAISSELLE POSE LIBRE | LAVE-VAISSELLE | LAVE-VAISSELLE POSE LIBRE";
		String oven = "GROS ELECTROMENAGER / FOUR / FOUR ENCASTRABLE | FOUR | FOUR ENCASTRABLE";
		for (String title : List.of("Table de Chef Inox - Vide Ordure - Bac à Gauche - Profondeur 700 mm",
				"Table Inox de Chargement pour Lave Vaisselle à Capot avec Etagère",
				"Panneau de lave-vaisselle Lyon Chêne noir 60x1,5x67 cm", "Bandeau pour lave-vaisselle 480140101245")) {
			assertThat(classify(Map.of(DARTY, dishwasher), title)).as(title).isNull();
		}
		for (String title : List.of("Four A Pizza - 1 Chambre - 12 Pizzas - Gamme Eco Gaz - Italforni",
				"Four à Convection Simple 3 niveaux 430x330 Vesta")) {
			assertThat(classify(Map.of(DARTY, oven), title)).as(title).isNull();
		}
		assertThat(classify(Map.of(DARTY, dishwasher), "Lave-vaisselle pose libre MIELE G6730SC Reconditionné Blanc"))
				.isEqualTo("dishwasher");
		assertThat(classify(Map.of(DARTY, dishwasher), "Lave-vaisselle table top 6 couverts")).isEqualTo("dishwasher");
		assertThat(classify(Map.of(DARTY, oven), "Four encastrable vapeur 40 L pyrolyse fonction pizza")).isEqualTo("oven");
	}

	/**
	 * The batch loads the products without vertical by the exact strings of the YAML (GOU-5251): the old format
	 * {@code X / Y / Z | X / Y / Z} must be declared, the classification alone would pass through
	 * {@code matchingKey}.
	 */
	@ParameterizedTest
	@CsvSource(delimiter = ';', value = {
			"oven; GROS ELECTROMENAGER / CUISINIERES / PIANO DE CUISSON",
			"washing-machine; GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE HUBLOT",
			"washing-machine; GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE SECHANT",
			"washing-machine; GROS ELECTROMENAGER / LAVE-LINGE / LAVE-LINGE TOP",
			"smartphones; TELEPHONIE ET MOBILITE / TELEPHONE MOBILE / IPHONE",
			"dishwasher; GROS ELECTROMENAGER / LAVE-VAISSELLE / LAVE-VAISSELLE POSE LIBRE",
			"refrigerator; GROS ELECTROMENAGER / REFRIGERATEUR CONGELATEUR / REFRIGERATEUR MULTI-PORTES",
			"refrigerator; GROS ELECTROMENAGER / REFRIGERATEUR / REFRIGERATEUR BAR",
			"refrigerator; GROS ELECTROMENAGER / REFRIGERATEUR / REFRIGERATEUR TOP",
			"refrigerator; GROS ELECTROMENAGER / REFRIGERATEUR CONGELATEUR / REFRIGERATEUR AMERICAIN" })
	void oldDartyFormatIsLoadedByTheBatch(String vertical, String chain) {
		String category = chain + " | " + chain;
		assertThat(service.getConfigById(vertical).getMatchingCategories().get(DARTY)).contains(category);
		assertThat(classify(Map.of(DARTY, category))).isEqualTo(vertical);
	}

	/** Maxima stainless steel tables filed as dishwashers (GOU-5251). */
	@Test
	void dishwasherTablesAreLeftOut() {
		String dishwasher = "GROS ELECTROMENAGER / LAVE-VAISSELLE / LAVE-VAISSELLE POSE LIBRE | LAVE-VAISSELLE | LAVE-VAISSELLE POSE LIBRE";
		for (String title : List.of("Table Lave-vaisselle - 120 X 75 Cm", "Table de lave-vaisselle inox avec dosseret",
				"Table De Lave Vaisselle 140 x 70", "Table lavevaisselle 100 cm")) {
			assertThat(classify(Map.of(DARTY, dishwasher), title)).as(title).isNull();
		}
		assertThat(classify(Map.of(DARTY, dishwasher), "Lave-vaisselle pose libre BOSCH 60 cm")).isEqualTo("dishwasher");
	}

	/** Fnac has no reduction: its prefixed refrigeration shelf holds air conditioners too, it must stay neutral. */
	@Test
	void prefixedFnacShelvesStayNeutral() {
		assertThat(classify(Map.of(FNAC, "430 | KITCHEN | PETIT MENAGER & CUISINE - FROID", DARTY,
				"GROS ELECTROMENAGER / CLIMATISEUR / CLIMATISEUR FIXE | CLIMATISEUR | CLIMATISEUR FIXE")))
				.isEqualTo("air-conditioner");
	}
}
