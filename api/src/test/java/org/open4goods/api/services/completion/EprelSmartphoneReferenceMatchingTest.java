package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.product;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.vertical;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;

/**
 * Deterministic smartphone references of the EPREL lever 9 (GOU-4047): the Samsung cases of the GOU-4025 trial (§4).
 *
 * <p>Catalogue inputs (brand, MODEL, alternate models, offer titles) are read in {@code products-moustik} (prod,
 * connector, 09/12/2026). EPREL records are read in {@code eprel-products} (prod, connector, 09/12/2026): the
 * records of the trial and every record of the same code prefix ({@code SM-F966}, {@code SM-S948}, {@code SM-A576});
 * records marked synthetic stand for the variants a rule must tell apart.
 */
class EprelSmartphoneReferenceMatchingTest {

	private static final String SMARTPHONES = "smartphonestablets20231669";
	private static final String DISPLAYS = "electronicdisplays";

	private static final List<EprelProduct> RECORDS = List.of(
			record("2284559", "Samsung", "SM-F966B/DS", SMARTPHONES),
			record("2488593", "Samsung", "SM-S948B/DS", SMARTPHONES),
			record("2526633", "Samsung", "SM-A576B/DS", SMARTPHONES),
			// Synthetic: a single SIM record beside the dual SIM one, and a model registered without /DS only.
			record("900801", "Samsung", "SM-S948B", SMARTPHONES),
			record("900802", "Samsung", "SM-A175B", SMARTPHONES),
			// Synthetic: a code registered in another EPREL group only.
			record("900803", "Samsung", "SM-X999B/DS", DISPLAYS));

	@Test
	void samsungFold7CodeGivesTheDualSimRecordButNotUnderAnotherBrand() {
		String[] titles = { "Samsung Galaxy Z Fold7 5g 12 Go/256 Go Bleu (blue Shadow) Double Sim Sm-f966b",
				"Samsung Galaxy Z Fold7 20,3 cm (8\") Android 16.0 5G 12 Go 256 Go 4400 mAh Bleu" };
		// Catalogue brand of 8806097424413: a marketplace seller (axis 5.2), the brand check is kept.
		Product wrongBrand = product("8806097424413", "MULAN COSMETIC", "SM-F966BDBBEUE", titles);
		Product samsung = product("8806097424413", "SAMSUNG", "SM-F966BDBBEUE", titles);
		samsung.getAkaModels().addAll(List.of("TECHCARRE4", "GO/256", "SM-F966B"));

		assertThat(complete(wrongBrand, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
		assertThat(complete(samsung, SMARTPHONES, matching(p -> p.setReferenceSuffixes(false)))
				.getExternalIds().getEprel()).isEqualTo("2284559");
	}

	@Test
	void samsungS948WithoutRegionLetterIsTheEuropeanDualSimRecord() {
		Product product = product("8033779085673", "SAMSUNG", "SM-S948",
				"Samsung Galaxy S26 Ultra SM-S948 Smartphone 6.9 12/256GB 5G Sky Blue TIM");

		complete(product, SMARTPHONES, matching(p -> {
		}));

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2488593");
		assertThat(product.model()).isEqualTo("SM-S948");
	}

	@Test
	void samsungA57CodeGivesItsRecordButNotUnderAMarketplaceBrand() {
		String[] titles = { "Samsung galaxy a57 sm-a576 5g 8/256 Go bleu marine", "Samsung Galaxy A57 5G" };
		Product wrongBrand = product("8806099028244", "SUPERMERCHANTPL", "SM-A576BDBDEUE", titles);
		Product samsung = product("8806099028244", "SAMSUNG", "SM-A576BDBDEUE", titles);
		samsung.getAkaModels().add("SM-A576");

		assertThat(complete(wrongBrand, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
		assertThat(complete(samsung, SMARTPHONES, matching(p -> p.setReferenceSuffixes(false)))
				.getExternalIds().getEprel()).isEqualTo("2526633");
	}

	@Test
	void samsungModelRegisteredWithoutDualSimSuffixIsFound() {
		Product product = product("8806095000001", "SAMSUNG", "SM-A175BZKUEUB", "Samsung Galaxy A17 SM-A175B");

		// The title rule (GOU-3283) reads SM-A175B too: turned off, the match is the Samsung code's.
		assertThat(complete(product, SMARTPHONES, matching(p -> {
			p.setReferenceSuffixes(false);
			p.setTitleReferences(false);
		})).getExternalIds().getEprel()).isEqualTo("900802");
	}

	@Test
	void otherSamsungRegionIsNotTheEuropeanRecord() {
		Product product = product("8806095000002", "SAMSUNG", "SM-A576UZKAXAA", "Samsung Galaxy A57 SM-A576U");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void severalSamsungCodesGiveNoMatch() {
		Product product = product("8806095000003", "SAMSUNG", "SM-S948", "Samsung Galaxy S26 Ultra SM-S948",
				"Samsung Galaxy A57 SM-A576B");

		assertThat(complete(product, SMARTPHONES, matching(p -> {
		})).getExternalIds().getEprel()).isNull();
	}

	@Test
	void otherEprelGroupIsLeftToTheOtherRules() {
		Product inDisplays = product("8806095000004", "SAMSUNG", "SM-X999BZKAEUB", "Samsung SM-X999B");
		Product inSmartphones = product("8806095000004", "SAMSUNG", "SM-X999BZKAEUB", "Samsung SM-X999B");

		// The suffix rule (GOU-3282) reads Samsung codes in every group: off, this rule alone is read.
		assertThat(complete(inDisplays, DISPLAYS, matching(p -> p.setReferenceSuffixes(false))).getExternalIds()
				.getEprel()).isNull();
		assertThat(complete(inSmartphones, SMARTPHONES, matching(p -> p.setReferenceSuffixes(false)))
				.getExternalIds().getEprel()).isNull();
	}

	@Test
	void switchOffLeavesTheReferencesUnread() {
		Product product = product("8033779085673", "SAMSUNG", "SM-S948", "Samsung Galaxy S26 Ultra SM-S948");

		assertThat(complete(product, SMARTPHONES, matching(p -> p.setSmartphoneReferences(false))).getExternalIds()
				.getEprel()).isNull();
	}

	@Test
	void switchChangesTheSignatureOfSmartphonesOnly() {
		Product product = product("8033779085673", "SAMSUNG", "SM-S948", "Samsung Galaxy S26 Ultra SM-S948");
		EprelCompletionService on = service(matching(p -> {
		}));
		EprelCompletionService off = service(matching(p -> p.setSmartphoneReferences(false)));

		assertThat(on.searchSignature(vertical(SMARTPHONES), product))
				.isNotEqualTo(off.searchSignature(vertical(SMARTPHONES), product));
		assertThat(on.searchSignature(vertical(DISPLAYS), product))
				.isEqualTo(off.searchSignature(vertical(DISPLAYS), product));
	}

	@Test
	void samsungCodeIsSeriesDigitsAndRegion() {
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("SM-F966BDBBEUE")).model()).isEqualTo("SM-F966B");
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("Double Sim Sm-f966b")).model())
				.isEqualTo("SM-F966B");
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("Galaxy S26 Ultra SM-S948 Smartphone")).model())
				.isEqualTo("SM-S948B");
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("SM-S9480 Chine")).matched())
				.as("four digits are no European code").isFalse();
		assertThat(SmartphoneReferenceMatcher.samsungCode(List.of("SM-A576", "SM-A576BDBDEUE")).model())
				.isEqualTo("SM-A576B");
	}

	private static Product complete(Product product, String eprelGroup, EprelMatchingProperties matching) {
		// The GTINs of the trial are in the curated table (GOU-4048): off, this rule is read alone.
		matching.setCuratedMatches(false);
		service(matching).processProduct(vertical(eprelGroup), product);
		return product;
	}

	private static EprelCompletionService service(EprelMatchingProperties matching) {
		return EprelTitleReferenceMatchingTest.service(matching, new FrozenEprelSearchService(RECORDS));
	}

	private static EprelProduct record(String number, String supplier, String model, String group) {
		return EprelTitleReferenceMatchingTest.record(number, supplier, model, group, Long.valueOf(number));
	}
}
