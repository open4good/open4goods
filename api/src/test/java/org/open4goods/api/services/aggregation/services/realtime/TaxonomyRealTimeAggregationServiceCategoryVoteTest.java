package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductNature;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * {@link TaxonomyRealTimeAggregationService#onProduct} with the vote between datasources switched on (GOU-2256),
 * against the real vertical configurations. The flag is set on a dedicated {@link VerticalsConfigService}: the
 * other tests keep {@code _default.yml} as shipped. Categories are reconstructed from the card, except the Zalman P10
 * case, copied from {@code products-moustik} (the real categories of the card are replayed in {@code CategoryVoteTest}
 * of the verticals module).
 */
class TaxonomyRealTimeAggregationServiceCategoryVoteTest {

	private static final String RAKUTEN_WASHING_MACHINE = "ELECTROMENAGER | LAVE-LINGE";
	private static final String DARTY_SPARE_PART = "PIECES DETACHEES LAVE-LINGE > BAC PRODUIT LAVE LINGE";
	private static final String AOSOM_SHOE_CARE = "MAISON ET JARDIN > PRODUITS MENAGERS > ENTRETIEN ET ACCESSOIRES "
			+ "POUR CHAUSSURES > KITS D'ENTRETIEN DE CHAUSSURES";

	private static TaxonomyRealTimeAggregationService service;

	@BeforeAll
	static void setUp() {
		VerticalsConfigService verticalService = new VerticalsConfigService(new SerialisationService(),
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		verticalService.getDefaultConfig().setCategoryVoteEnabled(true);
		service = new TaxonomyRealTimeAggregationService(
				LoggerFactory.getLogger(TaxonomyRealTimeAggregationServiceCategoryVoteTest.class), verticalService);
	}

	/** Builds a product from raw feed categories, normalised as {@code DataFragment} does. */
	private static Product product(final String vertical, final String... datasourceAndCategory) {
		final Product p = new Product();
		p.setVertical(vertical);
		for (int i = 0; i < datasourceAndCategory.length; i += 2) {
			p.getCategoriesByDatasources().put(datasourceAndCategory[i],
					IdHelper.getCategoryName(datasourceAndCategory[i + 1]));
		}
		return p;
	}

	private static void aggregate(final Product p) throws Exception {
		service.onProduct(p, mock(VerticalConfig.class));
	}

	/**
	 * G.Skill RAM 4713294230263, in dishwasher from one marketplace row: the PC component row outvotes it. The nature
	 * of 4e is unchanged: {@code COMPOSANT - PIECE DETACHEE} is a neutral fragment there, so no nature.
	 */
	@Test
	void falsePositiveLosesItsVerticalAndKeepsTheNatureOf4e() throws Exception {
		final Product p = product("dishwasher",
				"rakuten.com-csv.yml", "ELECTROMENAGER | LAVE-VAISSELLE",
				"alternate FR", "INFORMATIQUE > COMPOSANT - PIECE DETACHEE > MEMOIRE PC");
		p.setGoogleTaxonomyId(1);

		aggregate(p);

		assertThat(p.getVertical()).isNull();
		assertThat(p.getGoogleTaxonomyId()).isNull();
		assertThat(p.getNature()).isNull();
	}

	/**
	 * Zalman P10 8800263650385 (GOU-2317), real categories: one refrigerator row for, two PC component rows without
	 * {@code PIECE DETACHEE} against since GOU-2317. It loses refrigerator, and gets no nature: the PC component markers
	 * are neutral fragments of the nature.
	 */
	@Test
	void pcCaseFiledAsAFridgeLosesItsVerticalWithoutNature() throws Exception {
		final Product p = product("refrigerator",
				"RueDuCommerce FR", "BOITIER PC",
				"rakuten.com-csv.yml", "INFORMATIQUE | COMPOSANTS | BOITIER",
				"Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > FROID > ARMOIRE A BOISSON - ARRIERE-BAR - DESSOUS DE "
						+ "COMPTOIR | FROID | ARMOIRE A BOISSON - ARRIERE-BAR - DESSOUS DE COMPTOIR");
		p.setGoogleTaxonomyId(1);

		aggregate(p);

		assertThat(p.getVertical()).isNull();
		assertThat(p.getGoogleTaxonomyId()).isNull();
		assertThat(p.getNature()).isNull();
	}

	@Test
	void sparePartLeftWithoutVerticalGetsItsNature() throws Exception {
		final Product p = product(null,
				"rakuten.com-csv.yml", RAKUTEN_WASHING_MACHINE,
				"Darty FR", DARTY_SPARE_PART);

		aggregate(p);

		assertThat(p.getVertical()).isNull();
		assertThat(p.getNature()).isEqualTo(ProductNature.SPARE_PART);
	}

	@Test
	void realPhoneWithOneComponentRowKeepsItsVertical() throws Exception {
		final Product p = product(null,
				"Cdiscount FR", "TELEPHONIE ET MOBILITE / TELEPHONE MOBILE / SMARTPHONE | TELEPHONIE ET MOBILITE>"
						+ "TELEPHONE MOBILE>SMARTPHONE | TELEPHONE MOBILE | SMARTPHONE",
				"Fnac FR", "348 | MOBILE PHONES | SYSTEME PC & APPAREIL PORTABLE > APPAREIL MOBILE > TELEPHONE MOBILE",
				"rakuten.com-csv.yml", "INFORMATIQUE > COMPOSANT - PIECE DETACHEE > PROCESSEUR");

		aggregate(p);

		assertThat(p.getVertical()).isEqualTo("smartphones");
		assertThat(p.getNature()).isNull();
	}

	/** The EPREL group of the vertical wins over the votes, in the vote and in the fallback of the service. */
	@Test
	void eprelConfirmedProductKeepsItsVertical() throws Exception {
		final EprelProduct eprel = new EprelProduct();
		eprel.setProductGroup("washingmachines2019");

		final Product outvoted = product(null,
				"rakuten.com-csv.yml", RAKUTEN_WASHING_MACHINE,
				"Darty FR", DARTY_SPARE_PART,
				"aosom.fr", AOSOM_SHOE_CARE);
		outvoted.setEprelDatas(eprel);
		aggregate(outvoted);
		assertThat(outvoted.getVertical()).isEqualTo("washing-machine");
		assertThat(outvoted.getNature()).isNull();

		// No row matches the vertical any more: the vote gives nothing, the service keeps the current one
		final Product unmatched = product("washing-machine",
				"Darty FR", DARTY_SPARE_PART,
				"aosom.fr", AOSOM_SHOE_CARE);
		unmatched.setEprelDatas(eprel);
		aggregate(unmatched);
		assertThat(unmatched.getVertical()).isEqualTo("washing-machine");
		assertThat(unmatched.getNature()).isNull();

		// Two rows vote for dishwasher: the EPREL group of washing-machine stops the vote from moving the product
		final Product contradicted = product("washing-machine",
				"Cdiscount FR", "ELECTROMENAGER | ELECTROMENAGER > LAVAGE-SECHAGE > LAVE-VAISSELLE | LAVAGE-SECHAGE | "
						+ "LAVE-VAISSELLE",
				"rakuten.com-csv.yml", "ELECTROMENAGER | LAVE-VAISSELLE",
				"aosom.fr", AOSOM_SHOE_CARE);
		contradicted.setEprelDatas(eprel);
		aggregate(contradicted);
		assertThat(contradicted.getVertical()).isEqualTo("washing-machine");
		assertThat(contradicted.getNature()).isNull();
	}

	/**
	 * GOU-5623: a TV that EPREL keeps in tv without any tv category stays there, although monitor claims its rows. The
	 * same product without vertical becomes a monitor, and a monitor is refreshed as any product of its vertical.
	 */
	@Test
	void monitorDoesNotTakeATvKeptByEprel() throws Exception {
		final Product tv = display("tv");
		aggregate(tv);
		assertThat(tv.getVertical()).isEqualTo("tv");

		final Product unclassified = display(null);
		aggregate(unclassified);
		assertThat(unclassified.getVertical()).isEqualTo("monitor");

		aggregate(unclassified);
		assertThat(unclassified.getVertical()).isEqualTo("monitor");

		// One tv row is enough to leave the tv vertical in charge, whatever the monitor rows
		final Product withTvRow = display(null);
		withTvRow.getCategoriesByDatasources().put("Carrefour", "IMAGE ET SON > TELEVISEURS");
		aggregate(withTvRow);
		assertThat(withTvRow.getVertical()).isEqualTo("tv");
	}

	/**
	 * GOU-5623: a monitor with a minority of tv rows is classified without EPREL record, then the batch of its vertical
	 * finds the record, in the group shared with tv. It stays a monitor at this batch and at the next one, unless EPREL
	 * says it is a television. The same product already in tv does not move.
	 */
	@Test
	void aMonitorStaysAMonitorOnceItsEprelRecordIsFound() throws Exception {
		final String[] carrefour = { "Carrefour", "IMAGE ET SON > TELEVISEURS", "GrosBill FR", "ECRAN PC > DELL",
				"RueDuCommerce FR", "ECRAN PC" };
		// Samsung S32CM703UU 8806094916119, rows of category-vote/excluding-tokens-2026-11-23.json
		final String[] samsung = {
				"Cdiscount FR", "TV - VIDEO - SON | TV - VIDEO - SON > TELEVISEUR > TELEVISEUR LED | TELEVISEUR | "
						+ "TELEVISEUR LED",
				"ManoMano FR", "426 | GENERAL HOUSEHOLD | ELECTROMENAGER | ELECTROMENAGER > TV, IMAGE, SON > TELEVISION "
						+ "> TV LED | TV LED",
				"Darty FR", "INFORMATIQUE / ECRAN / ECRAN PC | INFORMATIQUE>ECRAN>ECRAN PC | ECRAN | ECRAN PC",
				"RueDuCommerce FR", "ECRAN PC", "GrosBill FR", "ECRAN PC > SAMSUNG",
				"rakuten.com-csv.yml", "INFORMATIQUE | ECRAN", "icecat.biz.yml", "ECRANS PLATS DE PC" };

		for (final String[] rows : List.of(carrefour, samsung)) {
			for (final String category : Arrays.asList("MONITOR", "PROFESSIONAL_DISPLAY", "SIGNAGE", null, "TELEVISION")) {
				final Product p = product(null, rows);
				aggregate(p);
				assertThat(p.getVertical()).as("without EPREL record").isEqualTo("monitor");

				p.setEprelDatas(displayRecord(category));
				final String expected = "TELEVISION".equals(category) ? "tv" : "monitor";
				for (int batch = 1; batch <= 2; batch++) {
					aggregate(p);
					assertThat(p.getVertical()).as("EPREL %s, batch %s", category, batch).isEqualTo(expected);
				}

				final Product tv = product("tv", rows);
				tv.setEprelDatas(displayRecord(category));
				aggregate(tv);
				assertThat(tv.getVertical()).as("already in tv, EPREL %s", category).isEqualTo("tv");
			}
		}
	}

	/**
	 * GOU-5916: the phones and the tablets share one EPREL group. A tablet found by its rows stays one with a TABLET
	 * record, at this batch and at the next one; a phone record takes it out of the vertical.
	 */
	@Test
	void onlyATabletRecordKeepsATablet() throws Exception {
		for (final String deviceType : List.of("TABLET", "SMARTPHONE")) {
			final Product p = product(null, TABLET_ROWS);
			aggregate(p);
			assertThat(p.getVertical()).as("without EPREL record").isEqualTo("tablet");

			p.setEprelDatas(deviceRecord(deviceType));
			for (int batch = 1; batch <= 2; batch++) {
				aggregate(p);
				assertThat(p.getVertical()).as("EPREL %s, batch %s", deviceType, batch)
						.isEqualTo("TABLET".equals(deviceType) ? "tablet" : null);
			}
		}
	}

	/** GOU-5916, criterion 1: tablet rows move no product of another vertical, whatever its EPREL device type. */
	@Test
	void tabletTakesNoProductFromAnotherVertical() throws Exception {
		final Map<String, String> rows = Map.of(
				"smartphones", "TELEPHONIE ET MOBILITE / TELEPHONE MOBILE / SMARTPHONE | TELEPHONIE ET MOBILITE>"
						+ "TELEPHONE MOBILE>SMARTPHONE | TELEPHONE MOBILE | SMARTPHONE",
				"laptop", "INFORMATIQUE / ORDINATEUR PORTABLE / PC PORTABLE | ORDINATEUR PORTABLE | PC PORTABLE",
				"tv", "TV - VIDEO - SON | TV - VIDEO - SON > TELEVISEUR > TELEVISEUR LED | TELEVISEUR | TELEVISEUR LED");
		for (final Map.Entry<String, String> row : rows.entrySet()) {
			for (final String deviceType : Arrays.asList(null, "TABLET", "SMARTPHONE")) {
				for (final String current : Arrays.asList(row.getKey(), null)) {
					final Product p = product(current, TABLET_ROWS);
					p.getCategoriesByDatasources().put("Cdiscount FR", IdHelper.getCategoryName(row.getValue()));
					if (deviceType != null && "smartphones".equals(row.getKey())) {
						p.setEprelDatas(deviceRecord(deviceType));
					}
					aggregate(p);
					assertThat(p.getVertical()).as("%s, EPREL %s, before %s", row.getKey(), deviceType, current)
							.isEqualTo(row.getKey());
				}
			}
		}

		// A phone kept by its EPREL group alone: every row it has left is a tablet one
		final Product phone = product("smartphones", TABLET_ROWS);
		phone.setEprelDatas(deviceRecord("SMARTPHONE"));
		aggregate(phone);
		assertThat(phone.getVertical()).isEqualTo("smartphones");
	}

	/** Two of the 29 categories of the tablets (GOU-5902). */
	private static final String[] TABLET_ROWS = { "rakuten.com-csv.yml", "INFORMATIQUE | TABLETTE", "icecat.biz.yml",
			"TABLETTE" };

	private static EprelProduct deviceRecord(final String deviceType) {
		final EprelProduct eprel = new EprelProduct();
		eprel.setProductGroup("smartphonestablets20231669");
		eprel.getCategorySpecificAttributes().put("deviceType", deviceType);
		return eprel;
	}

	private static EprelProduct displayRecord(final String category) {
		final EprelProduct eprel = new EprelProduct();
		eprel.setProductGroup("electronicdisplays");
		eprel.setEprelCategories(category == null ? null : List.of(category));
		return eprel;
	}

	/** A product of the EPREL group of the displays, with two monitor rows and no tv row. */
	private static Product display(final String vertical) {
		final Product p = product(vertical, "RueDuCommerce FR", "ECRAN PC", "icecat.biz.yml", "ECRANS PLATS DE PC");
		p.setEprelDatas(displayRecord(null));
		return p;
	}
}
