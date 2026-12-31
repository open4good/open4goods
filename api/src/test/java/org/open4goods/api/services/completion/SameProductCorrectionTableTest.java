package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.completion.SameProductCorrectionTable.Entry;
import org.open4goods.api.services.completion.SameProductCorrectionTable.Rejection;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.product.SameProductCorrections.NameCorrection;

/**
 * Corrections table of the same product rule (ADR 0027, GOU-5502): the table shipped with the api, and the entries
 * refused at load.
 */
class SameProductCorrectionTableTest {

	private static final String HEADER = String.join(",", SameProductCorrectionTable.COLUMNS);
	private static final String TAIL = ",https://example.org/a,2026-12-29,Dev (GOU-1),QA (GOU-2),";

	private static final Predicate<String> HAS_VARIANTS = "smartphones"::equals;

	@Test
	void shippedTableHasNoRefusedEntry() throws IOException {
		try (var input = getClass().getResourceAsStream("/same-product/same-product-corrections.csv")) {
			SameProductCorrectionTable table = SameProductCorrectionTable.read(input, HAS_VARIANTS);
			assertThat(table.rejections()).isEmpty();
			// The Frame of 2019 and the one of 2021 (GOU-5746)
			assertThat(table.find(8806092150843L, 3665582647783L)).map(Correction::decision).contains(Decision.SEPARATE);
			// The free-standing Miele G 7210 SC and the built-in G 7210 SCi, in steel and in black (GOU-5854)
			assertThat(table.find(4002516740599L, 4002516740612L)).map(Correction::decision).contains(Decision.SEPARATE);
			assertThat(table.find(4002516740599L, 4002516740605L)).map(Correction::decision).contains(Decision.SEPARATE);
		}
	}

	@Test
	void aPairIsFoundInEitherOrderWhateverItsLeadingZeros() throws IOException {
		SameProductCorrectionTable table = read("0840493605302,6901101831156,SAME,," + TAIL + "\"same sheet, two EAN\"",
				"6901101831156,6901101826190,SEPARATE,," + TAIL);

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
				"6901101831156,6901101826190,SAME,," + TAIL,
				"6901101826190,6901101831156,SEPARATE,," + TAIL,
				"06901101831156,6901101831156,SAME,," + TAIL,
				"123,6901101831156,SAME,," + TAIL,
				"6901101831156,6901101826053,MAYBE,," + TAIL,
				"6901101831156,6901101826053,SAME,,,,2026-12-29,Dev,QA,",
				"6901101831156,6901101826053,SAME,,,ftp://example.org,2026-12-29,Dev,QA,",
				"6901101831156,6901101826053,SAME,,,https://example.org,29/12/2026,Dev,QA,",
				"6901101831156,6901101826053,SAME,,,https://example.org,2026-12-29,Dev (GOU-1),dev gou-1,",
				"6901101831156,6901101826053,SAME,,,https://example.org,2026-12-29,Dev,,");

		assertThat(table.entries()).hasSize(1);
		assertThat(table.find(6901101831156L, 6901101826190L)).map(Correction::decision).contains(Decision.SAME);
		assertThat(table.rejections()).extracting(Rejection::line).containsExactly(3, 4, 5, 6, 7, 8, 9, 10, 11);
		assertThat(table.rejections().getFirst().reason()).contains("duplicate pair");
		assertThat(table.rejections().get(3).reason()).contains("MAYBE");
	}

	/** ADR 0031 (GOU-5769): a name is for one GTIN, in its vertical only, and that vertical has a variant axis. */
	@Test
	void aNameIsSetForOneGtinOfAVerticalWithVariants() throws IOException {
		SameProductCorrectionTable table = read(
				"0840023200001,,NAME,Moto G35 Power,smartphones" + TAIL,
				"840023200001,,NAME,Moto G35,smartphones" + TAIL,
				"6901101831156,,NAME,Lavante 9,washing-machine" + TAIL,
				"6901101831156,,NAME,Galaxy S25," + TAIL,
				"6901101831156,,NAME,,smartphones" + TAIL,
				"6901101831156,,NAME,+,smartphones" + TAIL,
				"6901101831156,6901101826190,NAME,Galaxy S25,smartphones" + TAIL,
				"6901101831156,6901101826190,SAME,Galaxy S25," + TAIL);

		assertThat(table.findName("smartphones", 840023200001L))
				.contains(new NameCorrection("Moto G35 Power", "https://example.org/a"));
		assertThat(table.findName("washing-machine", 840023200001L)).isEmpty();
		assertThat(table.findName("washing-machine", 6901101831156L)).isEmpty();
		assertThat(table.entries()).hasSize(1);
		assertThat(table.rejections()).extracting(Rejection::line).containsExactly(3, 4, 5, 6, 7, 8, 9);
		assertThat(table.rejections()).extracting(Rejection::reason).satisfiesExactly(
				reason -> assertThat(reason).contains("duplicate name"),
				reason -> assertThat(reason).contains("variant axis: washing-machine"),
				reason -> assertThat(reason).contains("vertical is missing"),
				reason -> assertThat(reason).contains("name is missing"),
				reason -> assertThat(reason).contains("no letter nor digit"),
				reason -> assertThat(reason).contains("otherGtin must be empty"),
				reason -> assertThat(reason).contains("name must be empty"));
	}

	@Test
	void aWrongHeaderOrAnUnreadableFileGivesAnEmptyTable() {
		assertThatThrownBy(() -> SameProductCorrectionTable.read(stream("gtinA,gtinB\n1,2\n"), HAS_VARIANTS))
				.isInstanceOf(IllegalArgumentException.class);
		assertThat(SameProductCorrectionTable.load("classpath:same-product/absent.csv", HAS_VARIANTS).entries()).isEmpty();
		assertThat(SameProductCorrectionTable.load(" ", HAS_VARIANTS).entries()).isEmpty();
	}

	private static SameProductCorrectionTable read(String... lines) throws IOException {
		return SameProductCorrectionTable.read(stream(HEADER + "\n" + String.join("\n", lines) + "\n"), HAS_VARIANTS);
	}

	private static ByteArrayInputStream stream(String csv) {
		return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
	}
}
