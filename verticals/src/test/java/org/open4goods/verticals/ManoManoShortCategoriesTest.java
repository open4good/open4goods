package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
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
 * The two category formats of the ManoMano FR feed (GOU-4935), values as indexed in production on 2026-12-23: the long
 * one ({@code id | English name | root | chain | leaf}) and the short one (the chain alone). The YAML declares the
 * chain only, {@link VerticalsConfigService#matchingKey} reduces both formats to it (GOU-4945).
 */
class ManoManoShortCategoriesTest {

	private static final String MANOMANO = "ManoMano FR";
	private static final String REFRIGERATORS = "ELECTROMENAGER > GROS ELECTROMENAGER > REFRIGERATEUR";
	private static final String AIR_CONDITIONERS = "PLOMBERIE CHAUFFAGE > CLIMATISEUR ET VENTILATEUR > ";

	private static VerticalsConfigService service;

	@BeforeAll
	static void setUp() {
		service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	private static String classify(Map<String, String> categories, List<String> offerNames) {
		VerticalConfig vertical = service.getVerticalForProduct(categories, offerNames, null);
		return vertical == null ? null : vertical.getId();
	}

	private static String classify(String category) {
		return classify(Map.of(MANOMANO, category), List.of());
	}

	@ParameterizedTest
	@CsvSource(delimiter = ';', value = {
			"air-conditioner; 464 | HEATING & COOLING; PLOMBERIE CHAUFFAGE > CLIMATISEUR ET VENTILATEUR > CLIMATISEUR > CLIMATISEUR REVERSIBLE",
			"air-conditioner; 464 | HEATING & COOLING; PLOMBERIE CHAUFFAGE > CLIMATISEUR ET VENTILATEUR > CLIMATISEUR > CLIMATISEUR GAINABLE",
			"air-conditioner; 464 | HEATING & COOLING; PLOMBERIE CHAUFFAGE > CLIMATISEUR ET VENTILATEUR > CLIMATISEUR > CLIMATISEUR MONOBLOC",
			"air-conditioner; 464 | HEATING & COOLING; PLOMBERIE CHAUFFAGE > CLIMATISEUR ET VENTILATEUR > CLIMATISEUR MOBILE > CLIMATISEUR MOBILE SILENCIEUX",
			"air-conditioner; 464 | HEATING & COOLING; PLOMBERIE CHAUFFAGE > CLIMATISEUR ET VENTILATEUR > CLIMATISEUR MOBILE > CLIMATISEUR MOBILE REVERSIBLE",
			"dishwasher; 426 | GENERAL HOUSEHOLD; ELECTROMENAGER > GROS ELECTROMENAGER > LAVE-VAISSELLE",
			"refrigerator; 426 | GENERAL HOUSEHOLD; ELECTROMENAGER > GROS ELECTROMENAGER > REFRIGERATEUR",
			"oven; 426 | GENERAL HOUSEHOLD; ELECTROMENAGER > GROS ELECTROMENAGER > FOUR ENCASTRABLE > FOUR CHALEUR TOURNANTE",
			"oven; 426 | GENERAL HOUSEHOLD; ELECTROMENAGER > GROS ELECTROMENAGER > FOUR ENCASTRABLE > FOUR TRADITIONNEL",
			"oven; 426 | GENERAL HOUSEHOLD; ELECTROMENAGER > GROS ELECTROMENAGER > FOUR ENCASTRABLE > FOUR VAPEUR",
			"washing-machine; 426 | GENERAL HOUSEHOLD; ELECTROMENAGER > GROS ELECTROMENAGER > LAVE-LINGE",
			"tv; 426 | GENERAL HOUSEHOLD; ELECTROMENAGER > TV, IMAGE, SON > TELEVISION > TV LED",
			"tv; 426 | GENERAL HOUSEHOLD; ELECTROMENAGER > TV, IMAGE, SON > TELEVISION > TV AMBILIGHT" })
	void bothFormatsGiveTheSameVertical(String vertical, String prefix, String chain) {
		String root = chain.substring(0, chain.indexOf(" > "));
		String leaf = chain.substring(chain.lastIndexOf(" > ") + 3);
		assertThat(classify(chain)).isEqualTo(vertical);
		assertThat(classify(String.join(" | ", prefix, root, chain, leaf))).isEqualTo(vertical);
		assertThat(classify(String.join(" | ", root, chain, leaf))).isEqualTo(vertical);
	}

	@Test
	void yamlDeclaresTheChainOnly() {
		assertThat(service.getConfigsWithoutDefault())
				.flatExtracting(vertical -> vertical.getMatchingCategories().getOrDefault(MANOMANO, Set.of()))
				.isNotEmpty()
				.allSatisfy(category -> assertThat(category).contains(" > ").doesNotContain(" | "));
	}

	@Test
	void categoryWithoutChainIsUnchanged() {
		for (String category : List.of("REFRIGERATEUR", "426 | GENERAL HOUSEHOLD | REFRIGERATEUR", "")) {
			assertThat(VerticalsConfigService.matchingKey(MANOMANO, category)).isEqualTo(category);
			assertThat(service.matchingVertical(MANOMANO, category)).isNull();
		}
		assertThat(VerticalsConfigService.matchingKey(MANOMANO, null)).isNull();
	}

	/** Cdiscount FR and manomano.fr send the same shape: their categories still match as they are. */
	@Test
	void otherDatasourcesAreNotReduced() {
		String longFormat = "426 | GENERAL HOUSEHOLD | ELECTROMENAGER | " + REFRIGERATORS + " | REFRIGERATEUR";
		assertThat(service.matchingVertical(MANOMANO, longFormat).getId()).isEqualTo("refrigerator");
		for (String datasource : List.of("Cdiscount FR", "manomano.fr", "all")) {
			assertThat(VerticalsConfigService.matchingKey(datasource, longFormat)).isEqualTo(longFormat);
			assertThat(service.matchingVertical(datasource, longFormat)).isNull();
		}
	}

	/** One row against one: the historical rule breaks the tie, with the same lookup as the vote. */
	@Test
	void bothFormatsBreakATieTheSameWay() {
		for (String category : List.of(REFRIGERATORS,
				"426 | GENERAL HOUSEHOLD | ELECTROMENAGER | " + REFRIGERATORS + " | REFRIGERATEUR")) {
			Map<String, String> categories = new LinkedHashMap<>();
			categories.put(MANOMANO, category);
			categories.put("RueDuCommerce FR", "LAVE-VAISSELLE");
			assertThat(classify(categories, List.of())).isEqualTo("refrigerator");
		}
	}

	@Test
	void sameCategoryInTwoVerticalsIsRefusedWhateverItsFormat() {
		String longFormat = "426 | GENERAL HOUSEHOLD | ELECTROMENAGER | " + REFRIGERATORS + " | REFRIGERATEUR";
		VerticalConfig refrigerator = vertical("refrigerator", MANOMANO, REFRIGERATORS);
		VerticalConfig freezer = vertical("freezer", MANOMANO, longFormat);

		assertThatThrownBy(() -> VerticalsConfigService.categoriesToVertical(List.of(refrigerator, freezer)))
				.isInstanceOf(IllegalStateException.class)
				.hasMessageContainingAll(REFRIGERATORS, "refrigerator", "freezer");

		VerticalConfig bothFormats = vertical("refrigerator", MANOMANO, REFRIGERATORS, longFormat);
		assertThat(VerticalsConfigService.categoriesToVertical(List.of(bothFormats)).get(MANOMANO))
				.containsOnlyKeys(REFRIGERATORS);
	}

	private static VerticalConfig vertical(String id, String datasource, String... categories) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(id);
		vertical.setMatchingCategories(Map.of(datasource, Set.of(categories)));
		return vertical;
	}

	/** Airwell 3665626075206: only its ManoMano category matches a vertical. */
	@Test
	void airwellMonoblocIsAnAirConditioner() {
		Map<String, String> categories = new LinkedHashMap<>();
		categories.put("Darty FR",
				"BRICOLAGE / VENTILATION ET CLIMATISATION MURAL / CLIMATISEUR MURAL | VENTILATION ET CLIMATISATION MURAL | CLIMATISEUR MURAL");
		categories.put(MANOMANO, AIR_CONDITIONERS + "CLIMATISEUR > CLIMATISEUR MONOBLOC");
		categories.put("Carrefour", "ENTRETIEN DE LA MAISON > VENTILATION ET CLIMATISATION > CLIMATISEURS");
		assertThat(classify(categories, List.of("Climatiseur Console Monobloc WFAE 2,75 kW",
				"Airwell - Climatiseur sans groupe extérieur Monobloc 2,5kW Froid Seul - 7MB050001")))
				.isEqualTo("air-conditioner");
	}

	/** Cecotec 8435484081832: the Cdiscount row (QUINCAILLERIE) votes against, two rows are needed to outvote it. */
	@Test
	void cecotecSplitIsAnAirConditionerInBothFormats() {
		Map<String, String> categories = new LinkedHashMap<>();
		categories.put("Fnac FR", "430 | KITCHEN | PETIT MENAGER & CUISINE - FROID");
		categories.put(MANOMANO, AIR_CONDITIONERS + "CLIMATISEUR > CLIMATISEUR REVERSIBLE");
		categories.put("Cdiscount FR",
				"428 | DIY | BRICOLAGE - OUTILLAGE - QUINCAILLERIE | BRICOLAGE - OUTILLAGE - QUINCAILLERIE > GENIE THERMIQUE - CLIMATIQUE - CHAUFFAGE > CLIMATISEUR FIXE | GENIE THERMIQUE - CLIMATIQUE - CHAUFFAGE | CLIMATISEUR FIXE");
		categories.put("rakuten.com-csv.yml", "BRICOLAGE | CLIMATISATION-VENTILATION | CLIMATISEUR");
		categories.put("RueDuCommerce FR", "CLIMATISEUR");
		List<String> titles = List.of("Climatiseur réversible Split AirClima 18000 Smartfresh Cecotec 18000 BTU R32 A++");
		assertThat(classify(categories, titles)).isEqualTo("air-conditioner");
		categories.put(MANOMANO, "464 | HEATING & COOLING | PLOMBERIE CHAUFFAGE | " + AIR_CONDITIONERS
				+ "CLIMATISEUR > CLIMATISEUR REVERSIBLE | CLIMATISEUR REVERSIBLE");
		assertThat(classify(categories, titles)).isEqualTo("air-conditioner");
	}

	/** Air coolers, mini-ovens and pizza ovens are out of scope (GOU-3285): neither format matches. */
	@Test
	void categoriesLeftOut() {
		for (String chain : List.of(AIR_CONDITIONERS + "CLIMATISEUR MOBILE > RAFRAICHISSEUR D'AIR",
				"ELECTROMENAGER > GROS ELECTROMENAGER > MINI FOUR > MINI FOUR GRILL",
				"ELECTROMENAGER > GROS ELECTROMENAGER > MINI FOUR > MINI FOUR CHALEUR TOURNANTE",
				"ELECTROMENAGER > PETIT ELECTROMENAGER > APPAREIL DE CUISSON > FOUR A PIZZA ELECTRONIQUE")) {
			String leaf = chain.substring(chain.lastIndexOf(" > ") + 3);
			for (String category : List.of(chain, "426 | GENERAL HOUSEHOLD | ELECTROMENAGER | " + chain + " | " + leaf)) {
				assertThat(service.matchingVertical(MANOMANO, category)).as(category).isNull();
				assertThat(classify(category)).as(category).isNull();
			}
		}
	}

	/** Commercial dishwashers (GOU-4944): neither format matches, and the category outvotes another merchant. */
	@Test
	void professionalDishwashersAreNotDishwashers() {
		String chain = "ELECTROMENAGER > MATERIEL PROFESSIONNEL DE CUISINE > EQUIPEMENT DE LAVAGE > LAVE-VAISSELLE PROFESSIONNEL";
		String longFormat = "426 | GENERAL HOUSEHOLD | ELECTROMENAGER | " + chain + " | LAVE-VAISSELLE PROFESSIONNEL";
		for (String category : List.of(chain, longFormat)) {
			assertThat(classify(category)).isNull();
			Map<String, String> categories = new LinkedHashMap<>();
			categories.put(MANOMANO, category);
			categories.put("RueDuCommerce FR", "LAVE-VAISSELLE");
			// Casselin 3611630000918
			List<String> titles = List.of("Lave Vaisselle Professionnel - Panier 500x500 Mm - 3,6 Kw - Casselin");
			assertThat(classify(categories, titles)).isNull();
			assertThat(service.getVerticalForProduct(categories, titles, "dishwashers2019").getId())
					.as("registered in EPREL").isEqualTo("dishwasher");
		}
	}

	/** Commercial glass washers (GOU-5008): Fnac files them as washing machines, Darty as dishwashers. */
	@Test
	void professionalGlassWashersHaveNoVertical() {
		String fnac = "PETIT MENAGER & CUISINE - LAVAGE";
		String darty = "GROS ELECTROMENAGER / LAVE-VAISSELLE / LAVE-VAISSELLE POSE LIBRE | GROS ELECTROMENAGER>LAVE-VAISSELLE>LAVE-VAISSELLE POSE LIBRE | LAVE-VAISSELLE | LAVE-VAISSELLE POSE LIBRE";
		String chain = "ELECTROMENAGER > MATERIEL PROFESSIONNEL DE CUISINE > EQUIPEMENT DE LAVAGE > LAVE-VERRE PROFESSIONNEL";
		String longFormat = "426 | GENERAL HOUSEHOLD | ELECTROMENAGER | " + chain + " | LAVE-VERRE PROFESSIONNEL";
		assertThat(classify(Map.of("Fnac FR", fnac), List.of())).isEqualTo("washing-machine");
		assertThat(classify(Map.of("darty.com", darty), List.of())).isEqualTo("dishwasher");
		for (String category : List.of(chain, longFormat)) {
			assertThat(classify(Map.of("Fnac FR", fnac, MANOMANO, category), List.of())).isNull();
			assertThat(classify(Map.of("darty.com", darty, MANOMANO, category), List.of())).isNull();
			assertThat(classify(Map.of("Fnac FR", fnac, "darty.com", darty, MANOMANO, category), List.of())).isNull();
		}
	}

	/** Professional equipment (GOU-5072): its merchant category votes against each vertical it was filed in. */
	@Test
	void professionalEquipmentCategoriesVoteAgainstTheHouseholdVerticals() {
		String pro = "ELECTROMENAGER > MATERIEL PROFESSIONNEL DE CUISINE > ";
		String fnacWashing = "PETIT MENAGER & CUISINE - LAVAGE";
		assertThat(classify(Map.of("Fnac FR", fnacWashing, MANOMANO,
				pro + "EQUIPEMENT DE LAVAGE > LAVE-VAISSELLE PROFESSIONNEL"), List.of())).isNull();
		String darty = "GROS ELECTROMENAGER / LAVE-VAISSELLE / LAVE-VAISSELLE POSE LIBRE | GROS ELECTROMENAGER>LAVE-VAISSELLE>LAVE-VAISSELLE POSE LIBRE | LAVE-VAISSELLE | LAVE-VAISSELLE POSE LIBRE";
		assertThat(classify(Map.of("darty.com", darty), List.of())).isEqualTo("dishwasher");
		for (String category : List.of(pro + "MOBILIER INOX > TABLE INOX",
				"GROS ELECTROMENAGER / CUISSON CHR / SAUTEUSE | CUISSON CHR | SAUTEUSE")) {
			assertThat(classify(Map.of("darty.com", darty, MANOMANO, category), List.of())).isNull();
		}
		Map<String, String> plainFreezer = Map.of("RueDuCommerce FR", "CONGELATEUR");
		assertThat(classify(plainFreezer, List.of())).isEqualTo("freezer");
		for (String category : List.of("GROS ELECTROMENAGER / FROID CHR / ARMOIRE REFRIGEREE PRO | FROID CHR",
				pro + "MATERIEL FRIGORIFIQUE > CELLULE DE REFROIDISSEMENT", pro + "MATERIEL FRIGORIFIQUE > CHAMBRE FROIDE",
				pro + "MATERIEL FRIGORIFIQUE > TABLE REFRIGEREE", pro + "MATERIEL FRIGORIFIQUE > VITRINE REFRIGEREE")) {
			assertThat(classify(Map.of("RueDuCommerce FR", "CONGELATEUR", MANOMANO, category), List.of())).as(category)
					.isNull();
		}
		String wine = "GROS ELECTROMENAGER / CAVE A VIN / CAVE DE SERVICE | CAVE A VIN | CAVE DE SERVICE";
		assertThat(classify(Map.of("Darty FR", wine), List.of())).isEqualTo("wine-cooler");
		assertThat(classify(Map.of("Darty FR", wine, "darty.com",
				"GROS ELECTROMENAGER / FROID CHR / VITRINE REFRIGEREE | FROID CHR | VITRINE REFRIGEREE"), List.of())).isNull();
		// 8435484019453 (Cecotec TF 97), 4260707286053 (Heinrich's HGB 5088): household freezers in a professional category
		for (String category : List.of("CONGELATEUR COFFRE PROFESSIONNEL", "CONGELATEUR ARMOIRE PROFESSIONNEL")) {
			assertThat(classify(Map.of("RueDuCommerce FR", "CONGELATEUR", MANOMANO,
					pro + "MATERIEL FRIGORIFIQUE > " + category), List.of())).isEqualTo("freezer");
		}
	}
}
