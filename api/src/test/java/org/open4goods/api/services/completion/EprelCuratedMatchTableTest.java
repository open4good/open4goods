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

/**
 * Format 1 of the curated EPREL table (GOU-4048): the table shipped with the api, and the entries refused at load.
 */
class EprelCuratedMatchTableTest {

	static final String HEADER = String.join(",", EprelCuratedMatchTable.COLUMNS);
	private static final String GROUP = "smartphonestablets20231669";

	@Test
	void shippedTableHoldsTheVerifiedMatchesOfTheTrial() {
		EprelCuratedMatchTable table = EprelCuratedMatchTable.load(EprelCuratedMatchTable.DEFAULT_LOCATION);

		assertThat(table.rejections()).isEmpty();
		// GOU-4025 §6: 36 verified proposals (verdict GOU-4042), the 4 abstentions left out.
		assertThat(table.entries()).hasSize(36).allSatisfy(entry -> {
			assertThat(entry.gtin()).isNotNull();
			assertThat(entry.productGroup()).isEqualTo(GROUP);
			assertThat(entry.proofUrl()).startsWith("http");
			assertThat(entry.proposer()).isEqualTo("CTO (GOU-4025)");
			assertThat(entry.verifier()).isEqualTo("QA (GOU-4042)");
		});
		assertThat(table.entries().stream().map(Entry::eprelRegistrationNumber).distinct()).hasSize(30);
		for (String abstention : List.of("6934663607549", "6932169393508", "6932169393515", "4894461869049")) {
			assertThat(table.find(abstention, null, List.of())).isEmpty();
		}
		// moto g06 power, two equivalent records: the one the verifier's proof names (XT2535-9, no NFC).
		assertThat(table.find("0840493605302", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2348185");
		assertThat(table.find("3662515086794", null, List.of())).map(Entry::eprelRegistrationNumber)
				.contains("2348185");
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
				"\"test, GOU-4048\"");
	}

	private static EprelCuratedMatchTable read(String... lines) throws IOException {
		return EprelCuratedMatchTable.read(stream(HEADER + "\n" + String.join("\n", lines) + "\n"));
	}

	private static ByteArrayInputStream stream(String csv) {
		return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
	}
}
