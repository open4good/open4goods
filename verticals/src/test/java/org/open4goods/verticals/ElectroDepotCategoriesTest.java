package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.Map;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * Categories of the Effinity feed « Référentiel produits Electro Depot » and dead feed keys (GOU-2916): the families of
 * our verticals classify, their accessories and the families of other verticals do not, and the dead feed keys still
 * classify the indexed products that depend on them. Values as indexed on 2026-11-29 (GOU-2930).
 */
class ElectroDepotCategoriesTest {

	private static final String FEED = "Référentiel produits Electro Depot";

	private static VerticalsConfigService service;

	@BeforeAll
	static void setUp() {
		service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	private static String classify(String datasource, String category) {
		Map<String, String> categories = new LinkedHashMap<>();
		categories.put(datasource, category);
		VerticalConfig vertical = service.getVerticalForCategories(categories, null);
		return vertical == null ? null : vertical.getId();
	}

	@Test
	void familiesOfOurVerticalsClassify() {
		assertThat(classify(FEED, "ELECTRO DEPOT | CLIMATISATION, VENTILATION | CLIMATISEUR")).isEqualTo("air-conditioner");
		assertThat(classify(FEED, "ELECTRO DEPOT | LAVE-LINGE | LAVE-LINGE HUBLOT")).isEqualTo("washing-machine");
		assertThat(classify(FEED, "ELECTRO DEPOT | LAVE-LINGE | LAVE-LINGE TOP")).isEqualTo("washing-machine");
		assertThat(classify(FEED, "ELECTRO DEPOT | LAVE-LINGE | LAVE-LINGE SECHANT")).isEqualTo("washing-machine");
		assertThat(classify(FEED, "ELECTRO DEPOT | LAVE-VAISSELLE | LAVE-VAISSELLE POSE LIBRE 45 CM")).isEqualTo("dishwasher");
		assertThat(classify(FEED, "ELECTRO DEPOT | CUISINIERE | CUISINIERE GRANDE LARGEUR")).isEqualTo("oven");
		assertThat(classify(FEED, "ELECTRO DEPOT | CUISINIERE | CUISINIERE INDUCTION")).isEqualTo("oven");
		assertThat(classify(FEED, "ELECTRO DEPOT | CUISINIERE | CUISINIERE MIXTE")).isEqualTo("oven");
		assertThat(classify(FEED, "ELECTRO DEPOT | CUISINIERE | CUISINIERE VITROCERAMIQUE")).isEqualTo("oven");
		// Mini-ovens are outside the oven vertical (GOU-3285)
		assertThat(classify(FEED, "ELECTRO DEPOT | FOUR, MICRO-ONDES | MINI FOUR POSABLE")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | FOUR, MICRO-ONDES | FOUR ENCASTRABLE")).isEqualTo("oven");
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | REFRIGERATEUR 1 PORTE")).isEqualTo("refrigerator");
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | REFRIGERATEUR AMERICAIN")).isEqualTo("refrigerator");
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | REFRIGERATEUR ENCASTRABLE")).isEqualTo("refrigerator");
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | REFRIGERATEUR MULTI-PORTES")).isEqualTo("refrigerator");
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | REFRIGERATEUR TOP")).isEqualTo("refrigerator");
		assertThat(classify(FEED, "ELECTRO DEPOT | TELEVISION | TV DE 108 A 146 CM")).isEqualTo("tv");
		// Added at the opening of wine-cooler (GOU-3690)
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | CAVE A VIN")).isEqualTo("wine-cooler");
	}

	/** Accessories, microwaves and dryers stay out; freezers wait for their own vertical. */
	@Test
	void accessoriesAndOtherFamiliesDoNotClassify() {
		assertThat(classify(FEED, "ELECTRO DEPOT | LAVE-LINGE | KIT DE SUPERPOSITION, RACCORDEMENT LAVE-LINGE")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | FOUR, MICRO-ONDES | MICRO-ONDES")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | SECHE-LINGE | SECHE-LINGE POMPE A CHALEUR")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | CUISINIERE | TUYAU, DETENDEUR GAZ")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | CONGELATEUR | CONGELATEUR ARMOIRE")).isNull();
	}

	/** Dead feed keys stay where they are the only evidence of real indexed products (GOU-2916 replay). */
	@Test
	void deadFeedKeysStillClassifyIndexedProducts() {
		assertThat(classify("Boulanger - R&eacute;f&eacute;rentiel produits",
				"GROS ELECTROMENAGER | LAVE-LINGE | LAVE-LINGE HUBLOT | LAVE-LINGE HUBLOT")).isEqualTo("washing-machine");
		assertThat(classify("alternate FR", "372 | DISHWASHERS | ELECTROMENAGER > LAVAGE, SECHAGE & RINCAGE > LAVE-VAISSELLE"))
				.isEqualTo("dishwasher");
		assertThat(classify("alternate FR", "9 | TELEVISIONS | TV & MONITEUR > TV")).isEqualTo("tv");
		assertThat(classify("Ubaldi", "ELECTROMENAGER > LAVAGE > LAVE VAISSELLE ENCASTRABLE")).isEqualTo("dishwasher");
		assertThat(classify("Inmac - Cashbackeurs", "IT | MONITEURS | TV HOTEL")).isEqualTo("tv");
		assertThat(classify("Darty Pro - Cashback", "GROS ELECTROMENAGER | LAVE-LINGE")).isEqualTo("washing-machine");
		assertThat(classify("Electrodepot - Guides et Comparateurs", "ELECTRO DEPOT | TELEVISION | TV < 108 CM"))
				.isEqualTo("tv");
	}

	/** In oven and dishwasher, « Darty Pro - Cashback » only classified drawers, door panels and a hob (GOU-2916). */
	@Test
	void dartyProNoLongerClassifiesOvenAndDishwasherAccessories() {
		assertThat(classify("Darty Pro - Cashback", "GROS ELECTROMENAGER | FOUR")).isNull();
		assertThat(classify("Darty Pro - Cashback", "GROS ELECTROMENAGER | LAVE-VAISSELLE")).isNull();
	}
}
