package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.completion.SameProductCorrectionTable.Entry;
import org.open4goods.api.services.completion.SameProductCorrectionTable.Rejection;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;

/**
 * Corrections table of the same product rule (ADR 0027, GOU-5502): the table shipped with the api, and the entries
 * refused at load.
 */
class SameProductCorrectionTableTest {

	private static final String HEADER = String.join(",", SameProductCorrectionTable.COLUMNS);
	private static final String TAIL = ",https://example.org/a,2026-12-29,Dev (GOU-1),QA (GOU-2),";

	@Test
	void shippedTableHasNoRefusedEntry() throws IOException {
		try (var input = getClass().getResourceAsStream("/same-product/same-product-corrections.csv")) {
			SameProductCorrectionTable table = SameProductCorrectionTable.read(input);
			assertThat(table.rejections()).isEmpty();
			// The Frame of 2019 and the one of 2021 (GOU-5746)
			assertThat(table.find(8806092150843L, 3665582647783L)).map(Correction::decision).contains(Decision.SEPARATE);
		}
	}

	@Test
	void aPairIsFoundInEitherOrderWhateverItsLeadingZeros() throws IOException {
		SameProductCorrectionTable table = read("0840493605302,6901101831156,SAME" + TAIL + "\"same sheet, two EAN\"",
				"6901101831156,6901101826190,SEPARATE" + TAIL);

		assertThat(table.rejections()).isEmpty();
		assertThat(table.entries()).extracting(Entry::comment).containsExactlyInAnyOrder("same sheet, two EAN", null);
		Correction same = new Correction(Decision.SAME, "https://example.org/a");
		assertThat(table.find(840493605302L, 6901101831156L)).contains(same);
		assertThat(table.find(6901101831156L, 840493605302L)).contains(same);
		assertThat(table.find(6901101826190L, 6901101831156L)).map(Correction::decision).contains(Decision.SEPARATE);
		assertThat(table.find(6901101826190L, 840493605302L)).isEmpty();
	}

	@Test
	void entriesThatBreakARuleAreRefusedAndTheOthersKept() throws IOException {
		SameProductCorrectionTable table = read(
				"6901101831156,6901101826190,SAME" + TAIL,
				"6901101826190,6901101831156,SEPARATE" + TAIL,
				"06901101831156,6901101831156,SAME" + TAIL,
				"123,6901101831156,SAME" + TAIL,
				"6901101831156,6901101826053,MAYBE" + TAIL,
				"6901101831156,6901101826053,SAME,,2026-12-29,Dev,QA,",
				"6901101831156,6901101826053,SAME,ftp://example.org,2026-12-29,Dev,QA,",
				"6901101831156,6901101826053,SAME,https://example.org,29/12/2026,Dev,QA,",
				"6901101831156,6901101826053,SAME,https://example.org,2026-12-29,Dev (GOU-1),dev gou-1,",
				"6901101831156,6901101826053,SAME,https://example.org,2026-12-29,Dev,,");

		assertThat(table.entries()).hasSize(1);
		assertThat(table.find(6901101831156L, 6901101826190L)).map(Correction::decision).contains(Decision.SAME);
		assertThat(table.rejections()).extracting(Rejection::line).containsExactly(3, 4, 5, 6, 7, 8, 9, 10, 11);
		assertThat(table.rejections().getFirst().reason()).contains("duplicate pair");
		assertThat(table.rejections().get(3).reason()).contains("MAYBE");
	}

	@Test
	void aWrongHeaderOrAnUnreadableFileGivesAnEmptyTable() {
		assertThatThrownBy(() -> SameProductCorrectionTable.read(stream("gtinA,gtinB\n1,2\n")))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(SameProductCorrectionTable.load("classpath:same-product/absent.csv").entries()).isEmpty();
		assertThat(SameProductCorrectionTable.load(" ").entries()).isEmpty();
	}

	private static SameProductCorrectionTable read(String... lines) throws IOException {
		return SameProductCorrectionTable.read(stream(HEADER + "\n" + String.join("\n", lines) + "\n"));
	}

	private static ByteArrayInputStream stream(String csv) {
		return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
	}
}
