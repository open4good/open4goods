package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.completion.EprelCuratedMatchTableTest.HEADER;
import static org.open4goods.api.services.completion.EprelCuratedMatchTableTest.line;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.matching;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.product;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.service;
import static org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.vertical;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.EprelMatchingProperties;
import org.open4goods.api.services.completion.EprelTitleReferenceMatchingTest.FrozenEprelSearchService;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.product.Product;

/**
 * A record found by one code of the product while another code names the record of another model (GOU-4178).
 *
 * <p>Inputs of 6932554490133 (Redmi Note 15 Pro+ 5G 256 Go noir): products-moustik prod and bêta (connector,
 * 12/12/2026). A merchant feed gives it {@code 24115RA8EG}, the code of the Redmi Note 14 Pro+ (EPREL 2305579); its
 * own code is {@code 2510ERA8BG} (EPREL 2470751, curated table line GOU-4065 model 11).
 */
class EprelConflictingCodeMatchingTest {

	private static final String SMARTPHONES = "smartphonestablets20231669";
	private static final String WASHERS = "washingmachines2019";
	private static final String GTIN = "6932554490133";

	private static final List<EprelProduct> RECORDS = List.of(
			record("2305579", "Redmi", "24115RA8EG"),
			record("2470751", "Redmi", "2510ERA8BG"),
			record("2284559", "Samsung", "SM-F966B/DS"),
			// Synthetic: the code of the product registered by another brand.
			record("900902", "Oukitel", "CA8372561X"));

	@TempDir
	Path dir;

	@Test
	void prodInputsReproduceTheWrongMatchWithTheGuardOff() {
		Product product = noteFifteenAsInProd();

		service(matching(p -> p.setConflictingCodeGuard(false)), search())
				.processProduct(vertical(SMARTPHONES), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2305579");
		assertThat(product.model()).as("the wrong code is promoted, then searched first").isEqualTo("24115RA8EG");
	}

	@Test
	void anotherExactCodeOfTheProductLeavesNoMatch() {
		Product fromProd = noteFifteenAsInProd();
		Product fromBeta = noteFifteenAsInBeta();

		service(matching(p -> {}), search()).processProduct(vertical(SMARTPHONES), fromProd);
		service(matching(p -> {}), search()).processProduct(vertical(SMARTPHONES), fromBeta);

		assertThat(fromProd.getExternalIds().getEprel()).isNull();
		assertThat(fromProd.getEprelDatas()).isNull();
		assertThat(fromBeta.getExternalIds().getEprel()).as("the earlier wrong match is removed").isNull();
		assertThat(fromBeta.getEprelDatas()).isNull();
	}

	@Test
	void curatedTableSettlesTheConflict() throws IOException {
		Path table = Files.writeString(dir.resolve("table.csv"), String.join("\n", HEADER,
				line(GTIN, "", "", "2470751", "https://example.org/note15", "2026-12-12", "CTO", "QA")) + "\n");
		EprelMatchingProperties withTable = matching(p -> {
			p.setCuratedMatchesLocation(table.toUri().toString());
			p.setCuratedMatches(true);
		});
		Product product = noteFifteenAsInBeta();

		service(withTable, search()).processProduct(vertical(SMARTPHONES), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2470751");
		assertThat(product.getDatasourceCodes()).containsEntry(EprelCompletionService.CURATED_MATCH_CODE, 2470751L);
	}

	@Test
	void codesOfOneModelOrWithoutOtherRecordKeepTheMatch() {
		// Sibling of 6932554490133 (6932554490126 in bêta): its codes name 2470751 only.
		Product blue = product("6932554490126", "REDMI", "2510ERA8BG", "Redmi Note 15 Pro+ 5G 256 Go Bleu");
		blue.getAkaModels().addAll(List.of("MZB0MI3EU", "REDMINOTE15PRO", "2510ERA8BG, MZB0MI4EU",
				"RN15PROPLUS5G8256B", "CA8372561X"));
		// The suffixed record and the code without suffix are one model.
		Product fold = product("8806097424413", "SAMSUNG", "SM-F966B/DS", "Samsung Galaxy Z Fold7 5G");
		fold.getAkaModels().add("SM-F966B");

		service(matching(p -> {}), search()).processProduct(vertical(SMARTPHONES), blue);
		service(matching(p -> {}), search()).processProduct(vertical(SMARTPHONES), fold);

		assertThat(blue.getExternalIds().getEprel()).as("a record of another brand does not conflict")
				.isEqualTo("2470751");
		assertThat(fold.getExternalIds().getEprel()).isEqualTo("2284559");
	}

	/**
	 * GOU-4964, 3497674189563 (bêta, connector, 25/12/2026): the feeds give the previous generation beside the model,
	 * and an earlier match taught the product its EPREL model.
	 */
	@Test
	void theModelAllTitlesNameSettlesTheConflict() {
		Product product = essentielB("Lave-linge hublot ESSENTIEL B ELF814-4b", "ESSENTIEL B ELF814-4B");

		// The model of the other record stays an alternate model: the next search meets the same conflict.
		for (int search = 1; search <= 2; search++) {
			service(matching(p -> {}), washerSearch()).processProduct(vertical(WASHERS), product);

			assertThat(product.getExternalIds().getEprel()).as("search %s", search).isEqualTo("1643734");
			assertThat(product.model()).as("search %s", search).isEqualTo("ELF814-4B");
		}
	}

	@Test
	void titlesThatNameBothModelsOrNoneLeaveTheConflict() {
		Product both = essentielB("ESSENTIEL B ELF814-4B", "ESSENTIEL B ELF814-2b 7158448000");
		Product partly = essentielB("ESSENTIEL B ELF814-4B", "Lave-linge hublot ESSENTIEL B 8 kg");
		Product none = essentielB("Lave-linge hublot ESSENTIEL B 8 kg");

		for (Product product : List.of(both, partly, none)) {
			service(matching(p -> {}), washerSearch()).processProduct(vertical(WASHERS), product);
			assertThat(product.getEprelDatas()).as("%s", product.getOfferNames()).isNull();
		}
	}

	/** GOU-4694: under XIAOMI too, the record of another Redmi model conflicts (Xiaomi, Redmi, POCO brand group). */
	@Test
	void anotherExactCodeUnderAnEquivalentBrandLeavesNoMatch() {
		Product product = product(GTIN, "XIAOMI", "24115RA8EG", "Xiaomi Redmi Note 15 Pro+ 5G - 256 Go - Noir");
		product.getAkaModels().add("2510ERA8BG");

		service(matching(p -> {}), search()).processProduct(vertical(SMARTPHONES), product);

		assertThat(product.getEprelDatas()).isNull();
	}

	/** Prod: the catalogue model is a marketplace code, the merchant code comes before the product code. */
	private static Product noteFifteenAsInProd() {
		Product product = product(GTIN, "REDMI", "MZB0MI4EU", "Xiaomi Redmi Note 15 Pro+ 5G - 256 Go - Noir");
		product.getAkaModels().addAll(List.of("RN15PROPLUS5G8256N", "72809 / MZB0MI4EU", "TECHCARRE4",
				"REDMINOTE15PRO", "24115RA8EG", "CA8372561", "REDMINOTE15PRO+256NR", "2510ERA8BG, MZB0MI4EU",
				"MS2 DIGITAL"));
		product.getExternalIds().getMpn().addAll(List.of(GTIN, "CA8372561"));
		return product;
	}

	/** Bêta: the wrong code promoted as model by the earlier match, the product code among the alternate models. */
	private static Product noteFifteenAsInBeta() {
		Product product = product(GTIN, "REDMI", "24115RA8EG", "Xiaomi Redmi Note 15 Pro+ 5G - 256 Go - Noir");
		product.getAkaModels().addAll(List.of("RN15PROPLUS5G8256N", "72809 / MZB0MI4EU", "REDMINOTE15PRO",
				"TECHCARRE4", "REDMINOTE15PRO+256NR", "CA8372561", "2510ERA8BG, MZB0MI4EU", "MS2 DIGITAL",
				"2510ERA8BG", "MZB0MI4EU"));
		product.getExternalIds().getMpn().addAll(List.of(GTIN, "CA8372561"));
		EprelProduct earlier = RECORDS.getFirst();
		product.setEprelDatas(earlier);
		product.getExternalIds().setEprel(earlier.getEprelRegistrationNumber());
		return product;
	}

	private static Product essentielB(String... offerNames) {
		Product product = product("3497674189563", "ESSENTIEL B", "ELF814-2B 7158448000", offerNames);
		product.getAkaBrands().put("Boulanger", "ESSENTIEL B");
		product.getAkaModels().addAll(List.of("ELF814-2B", "ELF814-4B"));
		product.getExternalIds().getMpn().add("ELF814-4b");
		return product;
	}

	private static FrozenEprelSearchService washerSearch() {
		return new FrozenEprelSearchService(List.of(
				EprelTitleReferenceMatchingTest.record("297246", "ESSENTIELB", "ELF814-2b 7158448000", WASHERS, 297429L),
				EprelTitleReferenceMatchingTest.record("1347212", "ESSENTIEL B", "ELF814-3b", WASHERS, 1349138L),
				EprelTitleReferenceMatchingTest.record("1643734", "Essentiel b", "ELF814-4b", WASHERS, 1645716L)));
	}

	private static FrozenEprelSearchService search() {
		return new FrozenEprelSearchService(RECORDS);
	}

	private static EprelProduct record(String number, String supplier, String model) {
		return EprelTitleReferenceMatchingTest.record(number, supplier, model, SMARTPHONES, Long.valueOf(number));
	}
}
