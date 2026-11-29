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
 * Categories of the Effinity feed « Référentiel produits Electro Depot » (GOU-2916): the families of our verticals
 * classify, their accessories and the families outside them do not. Values as indexed on 2026-11-29 (GOU-2930).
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
		assertThat(classify(FEED, "ELECTRO DEPOT | CUISINIERE | CUISINIERE INDUCTION")).isEqualTo("oven");
		assertThat(classify(FEED, "ELECTRO DEPOT | CUISINIERE | CUISINIERE VITROCERAMIQUE")).isEqualTo("oven");
		assertThat(classify(FEED, "ELECTRO DEPOT | FOUR, MICRO-ONDES | MINI FOUR POSABLE")).isEqualTo("oven");
		assertThat(classify(FEED, "ELECTRO DEPOT | FOUR, MICRO-ONDES | FOUR ENCASTRABLE")).isEqualTo("oven");
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | REFRIGERATEUR AMERICAIN")).isEqualTo("refrigerator");
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | REFRIGERATEUR MULTI-PORTES")).isEqualTo("refrigerator");
		assertThat(classify(FEED, "ELECTRO DEPOT | REFRIGERATEUR | REFRIGERATEUR TOP")).isEqualTo("refrigerator");
		assertThat(classify(FEED, "ELECTRO DEPOT | TELEVISION | TV DE 108 A 146 CM")).isEqualTo("tv");
	}

	@Test
	void accessoriesAndOtherFamiliesDoNotClassify() {
		assertThat(classify(FEED, "ELECTRO DEPOT | LAVE-LINGE | KIT DE SUPERPOSITION, RACCORDEMENT LAVE-LINGE")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | FOUR, MICRO-ONDES | MICRO-ONDES")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | SECHE-LINGE | SECHE-LINGE POMPE A CHALEUR")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | CUISINIERE | TUYAU, DETENDEUR GAZ")).isNull();
		assertThat(classify(FEED, "ELECTRO DEPOT | ACCESSOIRES SMARTPHONE | COQUE, VERRE TREMPE, ETUI")).isNull();
	}

	/** Closed feeds stay mapped where they are the only evidence of indexed products (GOU-2916 replay). */
	@Test
	void closedFeedKeysStillClassifyIndexedProducts() {
		assertThat(classify("Boulanger - R&eacute;f&eacute;rentiel produits",
				"GROS ELECTROMENAGER | LAVE-LINGE | LAVE-LINGE HUBLOT | LAVE-LINGE HUBLOT")).isEqualTo("washing-machine");
		assertThat(classify("Electrodepot - Guides et Comparateurs", "ELECTRO DEPOT | TELEVISION | TV < 108 CM"))
				.isEqualTo("tv");
	}
}
