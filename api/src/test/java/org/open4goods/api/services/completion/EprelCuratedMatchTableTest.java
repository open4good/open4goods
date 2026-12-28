package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.completion.EprelCuratedMatchTable.Entry;
import org.open4goods.api.services.completion.EprelCuratedMatchTable.Rejection;
import org.open4goods.model.product.Product;

/**
 * Format 2 of the curated EPREL table (GOU-4048, GOU-5429): the table shipped with the api, and the entries refused at load.
 */
class EprelCuratedMatchTableTest {

	static final String HEADER = String.join(",", EprelCuratedMatchTable.COLUMNS);
	private static final String GROUP = "smartphonestablets20231669";
	private static final String AIR_CONDITIONERS = "airconditioners";

	@Test
	void shippedTableHoldsTheVerifiedMatchesOfTheTrial() {
		EprelCuratedMatchTable table = EprelCuratedMatchTable.load(EprelCuratedMatchTable.DEFAULT_LOCATION);

		assertThat(table.rejections()).isEmpty();
		// GOU-4025 §6: 36 verified proposals (verdict GOU-4042), the 4 abstentions left out. Campaign lot 1 (GOU-4067):
		// the 136 GTINs of the 14 proposals judged right (verdict GOU-4050), the 2 abstentions left out. Models 11 to 20
		// (GOU-4076): the 73 GTINs of the 11 proposals judged right (verdict GOU-4066), POCO C81 Pro (#20) left out.
		// Models 21 to 30 (GOU-4196): the 82 GTINs of the 9 proposals judged right (verdict GOU-4096). Models 31 to 40
		// (GOU-4624): the 53 GTINs of the 12 proposals judged right (verdict GOU-4198), the 3 abstentions left out.
		List<Entry> smartphones = entriesOf(table, GROUP);
		assertThat(table.entries()).hasSize(380 + 74);
		assertThat(smartphones).hasSize(36 + 136 + 73 + 82 + 53).allSatisfy(entry -> {
			assertThat(entry.gtin()).isNotNull();
			assertThat(entry.displayModel()).as("the smartphones keep format 1 values").isNull();
			assertThat(entry.proofUrl()).startsWith("http");
			assertThat(entry.verifier()).isEqualTo(switch (entry.proposer()) {
				case "CTO (GOU-4025)" -> "QA (GOU-4042)";
				case "Dev (GOU-4049)" -> "QA (GOU-4050)";
				case "Dev (GOU-4065)" -> "QA (GOU-4066)";
				case "Dev (GOU-4095)" -> "QA (GOU-4096)";
				case "Dev (GOU-4197)" -> "QA (GOU-4198)";
				default -> "unexpected proposer " + entry.proposer();
			});
		});
		assertThat(table.entries().stream().filter(entry -> entry.proposer().equals("Dev (GOU-4049)"))).hasSize(136);
		assertThat(table.entries().stream().filter(entry -> entry.proposer().equals("Dev (GOU-4065)"))).hasSize(73);
		assertThat(table.entries().stream().filter(entry -> entry.proposer().equals("Dev (GOU-4095)"))).hasSize(82);
		assertThat(table.entries().stream().filter(entry -> entry.proposer().equals("Dev (GOU-4197)"))).hasSize(53);
		// 30 numbers of the trial, 13 new ones: the g06 power of lot 1 takes the trial's 2348185; 11 for models 11 to 20;
		// 10 for models 21 to 30 (realme C100x and C100 5G share model 27, the C100 5G is left out); 12 for models 31
		// to 40 (Oppo A6x and A6 split by GTIN into 4G and 5G).
		assertThat(smartphones.stream().map(Entry::eprelRegistrationNumber).distinct())
				.hasSize(43 + 11 + 10 + 12);
		// Abstentions, and POCO C81 Pro (25128PC17Y, suffix not attested, GOU-4066) left out.
		for (String abstention : List.of("6934663607549", "6932169393508", "6932169393515", "4894461869049",
				"5025813559533", "3662515087227", "6932204539328", "6932204539311", "6932554435646",
				// Models 21 to 30: Honor 400 Smart with titles saying 5G (GOU-4096), realme C100 5G (two equal records).
				"6936520876358", "6936520876365", "6941764486218",
				// Models 31 to 40: Redmi Note 17 without network in the titles, 4G and 5G records alike (GOU-4198).
				"6932554420321", "6932554420307", "6939093003756")) {
			assertThat(table.find(abstention, null, List.of())).isEmpty();
		}
		// moto g06 power, two equivalent records: the one the verifier's proof names (XT2535-9, no NFC).
		assertThat(table.find("0840493605302", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2348185");
		assertThat(table.find("3662515086794", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2348185");
		assertThat(table.find("0840493601885", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2348185");
		// moto g06, two equivalent records named by the same proofs: the lowest number (XT2535-3).
		assertThat(table.find("840493605258", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2348184");
		// edge 70 fusion, two records told apart by the battery: PBBE 7 000 mAh, PBBD 5 200 mAh.
		assertThat(table.find("0840493611037", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2582967");
		assertThat(table.find("0840493611174", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2578740");
		// vivo V70, one name for three records told apart by the title: V2538 6 500 mAh, V2540 5 400 mAh, V70 FE V2550.
		assertThat(table.find("6932204525703", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2571050");
		assertThat(table.find("6932204518514", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2571065");
		assertThat(table.find("6932204524188", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2480936");
		// Honor 400 Smart 4G: the verifier's addition (titles say 4G), LGN-LX1.
		assertThat(table.find("6936520876334", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2444035");
		// realme C100x within the C100 group: RMX5366.
		assertThat(table.find("6941764489844", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2644061");
		// Oppo A6x and A6, groups split by the network of the titles: CPH2819 and CPH2783, CPH2817 and CPH2831.
		assertThat(table.find("6932169386845", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2511896");
		assertThat(table.find("6932169392501", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2522993");
		assertThat(table.find("6932169390187", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2529641");
		assertThat(table.find("6932169382571", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2552365");
		// Redmi Note 17 titled 4G: 26012RN62Y, not the 5G record of models 11 to 20 (26081RA18G, 2759229).
		assertThat(table.find("6939093006566", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2735085");
	}

	/** GOU-5429: the 74 proposals of GOU-5427 accepted by the verdict GOU-5428, each with the model to show. */
	@Test
	void shippedTableHoldsTheVerifiedAirConditioners() {
		EprelCuratedMatchTable table = EprelCuratedMatchTable.load(EprelCuratedMatchTable.DEFAULT_LOCATION);

		assertThat(entriesOf(table, AIR_CONDITIONERS)).hasSize(74).allSatisfy(entry -> {
			assertThat(entry.gtin()).isNotNull();
			assertThat(entry.proposer()).isEqualTo("Dev (GOU-5427)");
			assertThat(entry.verifier()).isEqualTo("QA (GOU-5428)");
			Product product = new Product(1L);
			assertThat(product.adoptCuratedModel(entry.displayModel())).isTrue();
			assertThat(product.model()).as("stored as written in the entry").isEqualTo(entry.displayModel());
		});
		// Refused by the verdict.
		for (String refused : List.of("3760424110699", "3760424112464")) {
			assertThat(table.find(refused, null, List.of())).isEmpty();
		}
		assertThat(table.find("8000001592230", null, List.of())).get()
				.extracting(Entry::eprelRegistrationNumber, Entry::displayModel).containsExactly("1339769", "7733701735");
		assertThat(table.find("3701621742900", null, List.of())).get()
				.extracting(Entry::eprelRegistrationNumber, Entry::displayModel)
				.containsExactly("2577611", "ALYS NET 50 MUA1");
	}

	@Test
	void refusesADisplayModelThatAProductCannotStore() throws IOException {
		EprelCuratedMatchTable table = read(
				airConditionerLine("8000001592230", "1339769", "7733701735"),
				airConditionerLine("8000001592231", "1339769", ""),
				airConditionerLine("8000001592232", "1339769", "-"),
				airConditionerLine("8000001592233", "1339769", "X".repeat(200)));

		assertThat(table.entries()).extracting(Entry::displayModel).containsExactly("7733701735", null);
		assertThat(table.rejections()).extracting(Rejection::line).containsExactly(4, 5);
		assertThat(table.rejections()).extracting(Rejection::reason)
				.allMatch(reason -> reason.startsWith("displayModel cannot be stored as a model"));
	}

	@Test
	void refusesAnEntryWithoutVerifierOrProofAndKeepsTheOthers() throws IOException {
		EprelCuratedMatchTable table = read(
				line("8806097424413", "", "", "2284559", "https://example.org/a", "2026-12-08", "CTO", "QA"),
				line("8806097424414", "", "", "2284559", "https://example.org/a", "2026-12-08", "CTO", ""),
				line("8806097424415", "", "", "2284559", "", "2026-12-08", "CTO", "QA"),
				line("8806097424416", "", "", "2284559", "example.org/a", "2026-12-08", "CTO", "QA"),
				line("8806097424417", "", "", "2284559", "https://example.org/a", "2026-12-08", "QA", "qa"),
				line("8806097424418", "Samsung", "SM-F966B", "2284559", "https://example.org/a", "2026-12-08", "CTO",
						"QA"),
				line("", "Samsung", "", "2284559", "https://example.org/a", "2026-12-08", "CTO", "QA"),
				line("8806097424419", "", "", "EPREL-1", "https://example.org/a", "2026-12-08", "CTO", "QA"),
				line("8806097424420", "", "", "2284559", "https://example.org/a", "08/12/2026", "CTO", "QA"),
				line("08806097424413", "", "", "2284560", "https://example.org/a", "2026-12-08", "CTO", "QA"),
				line("ABC", "", "", "2284559", "https://example.org/a", "2026-12-08", "CTO", "QA"));

		assertThat(table.entries()).extracting(Entry::gtin).containsExactly("8806097424413");
		assertThat(table.rejections()).extracting(Rejection::line).containsExactly(3, 4, 5, 6, 7, 8, 9, 10, 11, 12);
		assertThat(table.rejections()).extracting(Rejection::reason).contains("verifier is missing",
				"proofUrl is missing", "proofUrl is not an http(s) URL: example.org/a",
				"the verifier must not be the proposer", "duplicate key gtin:8806097424413");
	}

	@Test
	void refusesATableWithAnotherHeader(@TempDir Path dir) throws IOException {
		String csv = "gtin,eprelRegistrationNumber\n8806097424413,2284559\n";
		Path file = Files.writeString(dir.resolve("table.csv"), csv);

		assertThatThrownBy(() -> EprelCuratedMatchTable.read(stream(csv)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(EprelCuratedMatchTable.load(file.toUri().toString()).entries()).isEmpty();
		assertThat(EprelCuratedMatchTable.load("classpath:eprel/absent.csv").entries()).isEmpty();
	}

	@Test
	void findsByGtinThenByBrandAndModelInCompactForm() throws IOException {
		EprelCuratedMatchTable table = read(
				line("0840493605302", "", "", "2348185", "https://example.org/a", "2026-12-08", "CTO", "QA"),
				line("", "HONOR", "600 Smart", "2725484", "https://example.org/b", "2026-12-08", "CTO", "QA"),
				line("", "HONOR", "Magic V6", "2689028", "https://example.org/c", "2026-12-08", "CTO", "QA"));

		assertThat(table.find("840493605302", "HONOR", List.of("600 Smart"))).map(Entry::eprelRegistrationNumber)
				.contains("2348185");
		assertThat(table.find("6942785104648", "Honor", List.of("X", "600-SMART"))).map(Entry::eprelRegistrationNumber)
				.contains("2725484");
		assertThat(table.find("6942785104648", "Huawei", List.of("600 Smart"))).isEmpty();
		assertThat(table.find("6942785104648", "Honor", List.of("600 Smart", "Magic V6"))).as("two entries").isEmpty();
	}

	static String line(String gtin, String brand, String model, String number, String proofUrl, String date,
			String proposer, String verifier) {
		return String.join(",", gtin, brand, model, "label", number, GROUP, proofUrl, date, proposer, verifier,
				"\"test, GOU-4048\"", "");
	}

	static String airConditionerLine(String gtin, String number, String displayModel) {
		return String.join(",", gtin, "", "", "label", number, AIR_CONDITIONERS, "https://example.org/ac", "2026-12-28",
				"Dev", "QA", "\"test, GOU-5429\"", displayModel);
	}

	private static List<Entry> entriesOf(EprelCuratedMatchTable table, String productGroup) {
		return table.entries().stream().filter(entry -> entry.productGroup().equals(productGroup)).toList();
	}

	private static EprelCuratedMatchTable read(String... lines) throws IOException {
		return EprelCuratedMatchTable.read(stream(HEADER + "\n" + String.join("\n", lines) + "\n"));
	}

	private static ByteArrayInputStream stream(String csv) {
		return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
	}
}
