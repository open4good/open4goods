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
 * Chains of the Carrefour, ManoMano FR and Back Market FR feeds (GOU-2990), values as indexed on 2026-11-29.
 */
class CarrefourManoManoBackMarketCategoriesTest {

	private static final String HUBLOT = "GROS ELECTROMENAGER > LAVE-LINGE > LAVE-LINGE HUBLOT";
	private static final String MANOMANO = "ELECTROMENAGER > GROS ELECTROMENAGER > LAVE-LINGE";
	private static final String BACK_MARKET_IPHONE_15 = "IPHONE > APPLE > IPHONE 15 | ELECTRONICS > COMMUNICATIONS > TELEPHONY > MOBILE PHONES";

	private static VerticalsConfigService service;

	@BeforeAll
	static void setUp() {
		service = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	private static String classify(Map<String, String> categories) {
		VerticalConfig vertical = service.getVerticalForCategories(categories, null);
		return vertical == null ? null : vertical.getId();
	}

	@Test
	void washingMachinesOfTheTwoFeeds() {
		assertThat(classify(Map.of("Carrefour", HUBLOT))).isEqualTo("washing-machine");
		assertThat(classify(Map.of("Carrefour", "GROS ELECTROMENAGER > LAVE-LINGE > LAVE-LINGE TOP : OUVERTURE DESSUS")))
				.isEqualTo("washing-machine");
		Map<String, String> both = new LinkedHashMap<>();
		both.put("ManoMano FR", MANOMANO);
		both.put("Carrefour", HUBLOT);
		assertThat(classify(both)).isEqualTo("washing-machine");
		assertThat(classify(Map.of("ManoMano FR", MANOMANO))).isEqualTo("washing-machine");
		assertThat(classify(Map.of("Carrefour", "GROS ELECTROMENAGER > LAVE-LINGE > LAVE-LINGE SECHANT"))).isNull();
	}

	@Test
	void iphone15OfBackMarketAndCarrefour() {
		Map<String, String> categories = new LinkedHashMap<>();
		categories.put("Back Market FR", BACK_MARKET_IPHONE_15);
		categories.put("Carrefour", "SMARTPHONES ET OBJETS CONNECTES > TELEPHONES > IPHONE");
		assertThat(classify(categories)).isEqualTo("smartphones");
		assertThat(classify(Map.of("Back Market FR", BACK_MARKET_IPHONE_15))).isEqualTo("smartphones");
	}

	@Test
	void refurbishedBackMarketChainsAreNotAddedForBackMarket() {
		assertThat(classify(Map.of("Back Market FR",
				"IPHONE > APPLE > IPHONE 15 REFURBISHED | ELECTRONICS > REFURBISHED DEVICES > REFURBISHED SMARTPHONES > REFURBISHED IPHONES"))).isNull();
	}
}
