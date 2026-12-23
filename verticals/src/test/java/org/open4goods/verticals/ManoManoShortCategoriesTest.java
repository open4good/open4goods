package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * The two category formats of the ManoMano FR feed (GOU-4935), values as indexed in production on 2026-12-23: the long
 * one ({@code id | English name | root | chain | leaf}) and the short one (the chain alone).
 */
class ManoManoShortCategoriesTest {

	private static final String MANOMANO = "ManoMano FR";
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

	/** Air coolers, mini-ovens and pizza ovens are out of scope (GOU-3285). */
	@Test
	void shortCategoriesLeftOut() {
		assertThat(classify(AIR_CONDITIONERS + "RAFRAICHISSEUR D'AIR")).isNull();
		assertThat(classify("ELECTROMENAGER > GROS ELECTROMENAGER > MINI FOUR > MINI FOUR GRILL")).isNull();
		assertThat(classify("ELECTROMENAGER > GROS ELECTROMENAGER > MINI FOUR > MINI FOUR CHALEUR TOURNANTE")).isNull();
		assertThat(classify("ELECTROMENAGER > PETIT ELECTROMENAGER > APPAREIL DE CUISSON > FOUR A PIZZA ELECTRONIQUE"))
				.isNull();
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
}
