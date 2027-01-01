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
	private static final String FRIDGES = "refrigeratingappliances2019";
	private static final String TVS = "electronicdisplays";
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
	void titlesThatNameBothModelsEquallyOrNoneLeaveTheConflict() {
		Product both = essentielB("ESSENTIEL B ELF814-4B", "ESSENTIEL B ELF814-2b 7158448000");
		Product none = essentielB("Lave-linge hublot ESSENTIEL B 8 kg");

		for (Product product : List.of(both, none)) {
			service(matching(p -> {}), washerSearch()).processProduct(vertical(WASHERS), product);
			assertThat(product.getEprelDatas()).as("%s", product.getOfferNames()).isNull();
		}
	}

	/** GOU-5939: a title that names no model does not count against the only one named. */
	@Test
	void oneTitleIsEnoughWhenNoOtherModelIsNamed() {
		Product product = essentielB("ESSENTIEL B ELF814-4B", "Lave-linge hublot ESSENTIEL B 8 kg");

		service(matching(p -> {}), washerSearch()).processProduct(vertical(WASHERS), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("1643734");
	}

	/** GOU-5939: 8806096053553, F84B15WHS with the alternate model F84B15MBS, which no title names. */
	@Test
	void theRecordFoundStaysWhenTheTitlesNameItsModel() {
		Product product = product("8806096053553", "LG", "F84B15WHS", "LG F84B15WHS machine à laver Charge avant 8 kg",
				"Lave-linge 8 kg F84B15WHS LG", "Lave-linge hublot blanc connecté - LG - 8 kg - 1400 tr/min");
		product.getAkaModels().addAll(List.of("F84B15MBS", "F84B15WHS MOTEUR INVERTER DIRECT DRIVE"));
		product.getExternalIds().getMpn().addAll(List.of("F84B15MBS", "F84B15WHS"));

		service(matching(p -> {}), titledSearch()).processProduct(vertical(WASHERS), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2009223");
		assertThat(product.model()).isEqualTo("F84B15WHS");
	}

	/** GOU-5939: 6921727056016, 15 titles of 17 name the white fridge, the catalogue model is the black one. */
	@Test
	void theRecordOfTheModelMoreTitlesNameReplacesTheOneFound() {
		Product product = product("6921727056016", "HISENSE", "RB440N4BCE",
				"Réfrigérateur Combiné Hisense RB440N4BWE Blanc", "RB440N4BWE",
				"refrigerateur HISENSE RB440N4BCE pose libre combiné à froid statique");
		product.getAkaModels().addAll(List.of("RB440N4BWE", "S0438436"));

		for (int search = 1; search <= 2; search++) {
			service(matching(p -> {}), titledSearch()).processProduct(vertical(FRIDGES), product);

			assertThat(product.getExternalIds().getEprel()).as("search %s", search).isEqualTo("336775");
			assertThat(product.model()).as("search %s", search).isEqualTo("RB440N4BWE");
		}
	}

	/** GOU-5939: 3701335302865 (prod), a few titles name the other model. */
	@Test
	void aMinorityOfTitlesNamingTheOtherModelDoesNotRemoveTheRecord() {
		Product product = product("3701335302865", "LES PETITS CHAMPS", "CAVCD91",
				"CAVCD91 - Cave de conservation dual zone 91 bouteilles pose libre",
				"Cave à vin - LES PETITS CHAMPS - CAVCD91 - 91 bouteilles", "Les Petits Champs CAVV140");
		product.getAkaModels().add("CAVV140");

		service(matching(p -> {}), titledSearch()).processProduct(vertical(FRIDGES), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("940900");
	}

	/** GOU-5939: 5901292526580, two titles for each record, and titles naming only what both models share. */
	@Test
	void aTieBetweenTheModelsLeavesNoMatch() {
		Product product = product("5901292526580", "TCL", "85Q8C-UKX1",
				"Smart TV tcl 85Q8C-UKX1 85 pouces 4K QLEDLCD", "TCL 85Q8C 85\" (215 cm) 4K QD-Mini LED",
				"Smart TV 85Q8C-UKX1 85 pouces 4K QLEDLCD", "TCL 85Q8C", "Tcl 85Q8CX1 QLED 4K UHD 85 \" Noir",
				"85Q8CX1 QLED 4K UHD 85 \" Noir");
		product.getAkaModels().addAll(List.of("85Q8CX1", "85Q8C"));

		service(matching(p -> {}), titledSearch()).processProduct(vertical(TVS), product);

		assertThat(product.getExternalIds().getEprel()).isNull();
		assertThat(product.getEprelDatas()).isNull();
	}

	/** GOU-5939, synthetic models: a title naming the longer model does not name the one it contains. */
	@Test
	void aModelContainedInAnotherIsNotCountedTwice() {
		Product product = product("8806096053553", "LG", "B15WHS", "LG F84B15WHS lave-linge", "LG B15WHS lave-linge",
				"Lave-linge F84B15WHS");
		product.getAkaModels().add("F84B15WHS");

		service(matching(p -> {}), titledSearch()).processProduct(vertical(WASHERS), product);

		assertThat(product.getExternalIds().getEprel()).isEqualTo("2009223");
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

	/** The EPREL records of the GOU-5939 cases (prod, connector, 01/01/2027), {@code B15WHS} excepted. */
	private static FrozenEprelSearchService titledSearch() {
		return new FrozenEprelSearchService(List.of(
				EprelTitleReferenceMatchingTest.record("2009223", "LG Electronics", "F84B15WHS", WASHERS, 2011384L),
				EprelTitleReferenceMatchingTest.record("2017652", "LG Electronics", "F84B15MBS", WASHERS, 2019823L),
				EprelTitleReferenceMatchingTest.record("900903", "LG Electronics", "B15WHS", WASHERS, 900903L),
				EprelTitleReferenceMatchingTest.record("336776", "HISENSE", "RB440N4BCE", FRIDGES, 336959L),
				EprelTitleReferenceMatchingTest.record("336775", "HISENSE", "RB440N4BWE", FRIDGES, 336958L),
				EprelTitleReferenceMatchingTest.record("940900", "LES PETITS CHAMPS", "CAVCD91", FRIDGES, 942285L),
				EprelTitleReferenceMatchingTest.record("941179", "LES PETITS CHAMPS", "CAVV140", FRIDGES, 942564L),
				EprelTitleReferenceMatchingTest.record("2326094", "TCL", "85Q8C-UKX1", TVS, 2328488L),
				EprelTitleReferenceMatchingTest.record("2179824", "TCL", "85Q8CX1", TVS, 2182056L)));
	}

	private static FrozenEprelSearchService search() {
		return new FrozenEprelSearchService(RECORDS);
	}

	private static EprelProduct record(String number, String supplier, String model) {
		return EprelTitleReferenceMatchingTest.record(number, supplier, model, SMARTPHONES, Long.valueOf(number));
	}
}
