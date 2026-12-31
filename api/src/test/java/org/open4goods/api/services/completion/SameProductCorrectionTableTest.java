package org.open4goods.api.services.completion;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;
import org.open4goods.api.services.completion.SameProductCorrectionTable.Entry;
import org.open4goods.api.services.completion.SameProductCorrectionTable.Rejection;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductDuplicateGroups;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.product.SameProductCorrections.NameCorrection;
import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * Corrections table of the same product rule (ADR 0027, GOU-5502): the table shipped with the api, and the entries
 * refused at load.
 */
class SameProductCorrectionTableTest {

	private static final String HEADER = String.join(",", SameProductCorrectionTable.COLUMNS);
	private static final String TAIL = ",https://example.org/a,2026-12-29,Dev (GOU-1),QA (GOU-2),";

	private static final long NOW = 1_798_675_200_000L;
	private static final Duration MAX_AGE = Duration.ofDays(2);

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
			// The same appliance, set apart by a volume or a capacity of a title (GOU-5882)
			assertThat(table.find(3666749552476L, 8059019069609L)).map(Correction::decision).contains(Decision.SAME);
			assertThat(table.find(3701693517055L, 8806086664561L)).map(Correction::decision).contains(Decision.SAME);
			assertThat(table.find(3701693521724L, 3838782659409L)).map(Correction::decision).contains(Decision.SAME);
			// The same Amica in steel and in white: two articles, two prices (GOU-5890)
			assertThat(table.find(5906006943363L, 5906006943370L)).map(Correction::decision).contains(Decision.SEPARATE);
			// Two references of the manufacturer (GOU-5882)
			assertThat(table.find(8806090608575L, 8806090605161L)).map(Correction::decision).contains(Decision.SEPARATE);
			assertThat(table.find(3838782043383L, 3838782469565L)).map(Correction::decision).contains(Decision.SEPARATE);
		}
	}

	/** GOU-5876: the old Candy reference leaves, the two pages of the new one stay joined (real pages and titles). */
	@Test
	void shippedTableSeparatesTheOldCandyReferenceAndKeepsTheTwoPagesOfTheNewOneJoined() throws IOException {
		Product refurbished = candy(658606288195L, "CS1410TXME/FR", "Lave-linge hublot Candy cs1410txme/fr reconditionne",
				3);
		Product current = candy(8059019095486L, "CS1410TXME/FR", "Lave-linge hublot CANDY CS1410TXME/FR", 1);
		Product old = candy(8059019006918L, "CS1410TXME/1-47", "Lave-Linge Hublot CANDY CS1410TXME/1-47", 0);
		List<Product> pages = List.of(old, current, refurbished);

		assign("washing-machine", pages, SameProductCorrections.NONE);
		assertThat(old.getModelGroup().getGtins()).as("joined by the rule alone").hasSize(3);

		try (var input = getClass().getResourceAsStream("/same-product/same-product-corrections.csv")) {
			assign("washing-machine", pages, SameProductCorrectionTable.read(input, HAS_VARIANTS));
		}
		assertThat(List.of(current, refurbished)).allSatisfy(page -> {
			assertThat(page.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
			assertThat(page.getModelGroup().getGtins()).containsExactlyInAnyOrder(current.gtin(), refurbished.gtin());
		});
		assertThat(old.getModelGroup().getRelation()).isEqualTo(Relation.UNCERTAIN);
		assertThat(old.getModelGroup().getConfidence()).isEqualTo(Confidence.CONTRADICTED);
		assertThat(old.getModelGroup().getGtins()).containsExactly(old.gtin());
	}

	/** GOU-5880: one line is enough to set the UK reference apart from three joined pages (real pages and titles). */
	@Test
	void shippedTableSeparatesTheHaierUkFreezerAndKeepsTheThreeOthersJoined() throws IOException {
		Product head = haier(6930265323214L, 9, "Haier HCE301E Congélateur coffre Pose libre 300 L Blanc");
		Product marketplace = haier(3666749606889L, 2,
				"Congelateur Coffre HAIER Series 5 HCE301E Classe E 300 L 89 5 111 62 cm Bl");
		Product other = haier(8059019045283L, 0, "Haier Hce301e Congélateur Coffre Pose Libre 300 L E Blanc");
		Product uk = haier(8059019048932L, 0, "Congélateur Coffre 300 Litres HAIER HCE301E",
				"Haier HCE301E UK Congélateur coffre Pose libre 300 L Blanc", "HCE301E UK");
		List<Product> pages = List.of(uk, other, marketplace, head);

		assign("freezer", pages, SameProductCorrections.NONE);
		assertThat(uk.getModelGroup().getGtins()).as("joined by the rule alone").hasSize(4);

		try (var input = getClass().getResourceAsStream("/same-product/same-product-corrections.csv")) {
			assign("freezer", pages, SameProductCorrectionTable.read(input, HAS_VARIANTS));
		}
		assertThat(List.of(head, marketplace, other)).allSatisfy(page -> {
			assertThat(page.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
			assertThat(page.getModelGroup().getGtins()).containsExactlyInAnyOrder(head.gtin(), marketplace.gtin(),
					other.gtin());
		});
		assertThat(uk.getModelGroup().getRelation()).isEqualTo(Relation.UNCERTAIN);
		assertThat(uk.getModelGroup().getConfidence()).isEqualTo(Confidence.CONTRADICTED);
		assertThat(uk.getModelGroup().getGtins()).containsExactly(uk.gtin());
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

	/** The two steps of the batch: the duplicate groups, then the verdicts. */
	private static void assign(String verticalId, List<Product> pages, SameProductCorrections corrections) {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId(verticalId);
		ProductDuplicateGroups.assign(pages, vertical, NOW, MAX_AGE);
		SameProductGroups.assign(pages, vertical, corrections, NOW, MAX_AGE);
	}

	private static Product candy(long id, String model, String title, int offers) {
		return page("washing-machine", "CANDY", id, model, offers, title);
	}

	private static Product haier(long id, int offers, String... titles) {
		return page("freezer", "HAIER", id, "HCE301E", offers, titles);
	}

	private static Product page(String vertical, String brand, long id, String model, int offers, String... titles) {
		Product product = new Product(id);
		product.setVertical(vertical);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, brand);
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
		product.setOfferNames(new LinkedHashSet<>(List.of(titles)));
		for (int i = 0; i < offers; i++) {
			AggregatedPrice offer = new AggregatedPrice();
			offer.setPrice(400.0 + i);
			offer.setDatasourceName("shop-" + i);
			offer.setTimeStamp(NOW);
			product.getPrice().getOffers().add(offer);
			if (i == 0) {
				product.getPrice().setMinPrice(offer);
			}
		}
		product.setOffersCount(offers);
		return product;
	}

	private static SameProductCorrectionTable read(String... lines) throws IOException {
		return SameProductCorrectionTable.read(stream(HEADER + "\n" + String.join("\n", lines) + "\n"), HAS_VARIANTS);
	}

	private static ByteArrayInputStream stream(String csv) {
		return new ByteArrayInputStream(csv.getBytes(StandardCharsets.UTF_8));
	}
}
