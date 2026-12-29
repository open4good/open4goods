package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.vertical.SameProductConfig;
import org.open4goods.model.vertical.VerticalConfig;

import tools.jackson.databind.json.JsonMapper;

/**
 * Same product rule, page by page (ADR 0027, GOU-5502). The pages go through {@link ProductDuplicateGroups#assign}
 * first, as in the batch, except where a test names the group itself.
 */
class SameProductGroupsTest {

	private static final long NOW = 1_795_000_000_000L;
	private static final Duration MAX_AGE = Duration.ofDays(2);
	private static final String PROOF = "https://example.org/proof";

	private static final long A = 4_000_000_000_001L;
	private static final long B = 4_000_000_000_002L;
	private static final long C = 4_000_000_000_003L;

	// Title

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource(delimiter = '|', textBlock = """
			Lave-linge WFQP901418VM Hisense  | true
			Lave-linge wfqp 9014-18 vm       | true
			Hisense WFQP901418VM/FR blanc    | true
			Lave-linge WFQP901418VMFR        | true
			Lave-linge WFQP901418V Hisense   | true
			Lave-linge WFQP90141             | true
			Lave-linge WFQP9014 Hisense      | false
			Lave-linge WFQP901414VM          | false
			Lave-linge Hisense 9 kg          | false
			""")
	void aTitleCitesTheBaseModelWithUpToThreeLastCharactersMissing(String title, boolean cited) {
		assertThat(SameProductProof.cites(title, "WFQP901418VM")).isEqualTo(cited);
	}

	@Test
	void aShortenedModelKeepsAtLeastFiveCharacters() {
		assertThat(SameProductProof.cites("Four ABC12", "ABC1234")).isTrue();
		assertThat(SameProductProof.cites("Four ABC1", "ABC1234")).isFalse();
		assertThat(SameProductProof.cites("Four AB12", "AB12")).as("too short to prove anything").isFalse();
	}

	@Test
	void aTitleTruncatedByThreeCharactersProvesThePage() {
		Product full = sold(A, "WFQP901418VM", 400, "Lave-linge WFQP901418VM");
		Product truncated = sold(B, "WFQP901418VM", 410, "Lave-linge WFQP90141");

		SameProductGroups.Report report = judge(SameProductCorrections.NONE, full, truncated);

		assertJoined(full, truncated);
		assertThat(truncated.getModelGroup().getEvidence())
				.containsExactly(new Evidence(EvidenceKind.TITLE, null, "Lave-linge WFQP90141", null, null));
		assertThat(report).isEqualTo(new SameProductGroups.Report(2, 0, 0, 0, 1, 2));
	}

	// Measures

	@ParameterizedTest(name = "{0} / {1} -> {2}")
	@CsvSource(delimiter = '|', textBlock = """
			TV 55 pouces     | TV 65"            | INCHES
			TV 55,5 pouces   | TV 55 Zoll        |
			Frigo 532 L      | Frigo 592 litres  | LITRES
			Frigo 532 L      | Frigo 530L        |
			Lave-linge 8 kg  | Lave-linge 9KG    | KILOGRAMS
			Lave-linge 8 kg  | Lave-linge 8,5 kg |
			Lave-vaisselle 13 couverts | Spülmaschine 14 Maßgedecke | PLACE_SETTINGS
			Lave-linge 8 kg  | Four 60 L         |
			""")
	void aMeasureThatDiffersContradicts(String title, String otherTitle, String measure) {
		Product first = sold(A, "WFQP901418VM", 400, title + " WFQP901418VM");
		Product second = sold(B, "WFQP901418VM", 410, otherTitle + " WFQP901418VM");

		judge(SameProductCorrections.NONE, first, second);

		if (measure == null) {
			assertJoined(first, second);
		} else {
			assertSeparate(second, Confidence.CONTRADICTED);
			assertThat(second.getModelGroup().getEvidence()).extracting(Evidence::kind)
					.containsExactly(EvidenceKind.TITLE, EvidenceKind.MEASURE);
			assertThat(second.getModelGroup().getEvidence().getLast().name()).isEqualTo(measure);
			assertThat(second.getModelGroup().getEvidence().getLast().otherGtin()).isEqualTo(first.gtin());
		}
	}

	@Test
	void aMeasureSharedByOneTitleOfEachPageDoesNotContradict() {
		Product first = sold(A, "WFQP901418VM", 400, "WFQP901418VM 9 kg", "Lave-linge WFQP901418VM 10 kg");
		Product second = sold(B, "WFQP901418VM", 410, "WFQP901418VM 9 kg");

		judge(SameProductCorrections.NONE, first, second);

		assertJoined(first, second);
	}

	@Test
	void theSameEprelNumberDoesNotProveAgainstDifferentMeasures() {
		Product first = labelled(sold(A, "WFQP901418VM", 400, "WFQP901418VM 9 kg"), "1420419", "57");
		Product second = labelled(sold(B, "WFQP901418VM", 410, "WFQP901418VM 12 kg"), "1420419", "57");

		judge(SameProductCorrections.NONE, first, second);

		assertSeparate(second, Confidence.CONTRADICTED);
	}

	// Label values

	@Test
	void aLabelValueSeparatesOnlyTwoDifferentEprelNumbersAndOnlyWhenDeclared() {
		Product first = labelled(sold(A, "WFQP901418VM", 400, "WFQP901418VM"), "1420419", "57");
		Product second = labelled(sold(B, "WFQP901418VM", 410, "WFQP901418VM"), "1420420", "49");

		judge(SameProductCorrections.NONE, first, second);
		assertSeparate(second, Confidence.CONTRADICTED);
		assertThat(second.getModelGroup().getEvidence()).contains(
				new Evidence(EvidenceKind.LABEL, "ENERGY_CONSUMPTION_100_CYCLES", "49", "57", first.gtin()));

		VerticalConfig undeclared = vertical();
		undeclared.getSameProduct().setLabelAttributes(List.of());
		SameProductGroups.assign(List.of(first, second), undeclared, SameProductCorrections.NONE, NOW, MAX_AGE);
		assertJoined(first, second);

		second.getExternalIds().setEprel("1420419");
		judge(SameProductCorrections.NONE, first, second);
		assertJoined(first, second);
	}

	// Group

	@Test
	void aDoubtfulPageLeavesWithoutBreakingTheGroup() {
		Product first = sold(A, "WFQP901418VM", 400, "WFQP901418VM 9 kg");
		Product second = sold(B, "WFQP901418VM", 410, "WFQP901418VM 9 kg");
		Product doubtful = sold(C, "WFQP901418VM", 420, "Lave-linge hublot 9 kg blanc");

		SameProductGroups.Report report = judge(SameProductCorrections.NONE, first, second, doubtful);

		assertJoined(first, second);
		assertSeparate(doubtful, Confidence.UNPROVEN);
		assertThat(doubtful.getModelGroup().getEvidence()).isEmpty();
		assertThat(report).isEqualTo(new SameProductGroups.Report(2, 1, 0, 0, 1, 2));
	}

	@Test
	void aMasterThatIsNotProvenIsNotTheHeadAndIsNoWitness() {
		Product master = sold(A, "WFQP901418VM", 400, "Lave-linge hublot 12 kg");
		addOffer(master, "second-shop", 405);
		Product second = sold(B, "WFQP901418VM", 420, "WFQP901418VM 9 kg");
		Product third = sold(C, "WFQP901418VM", 410, "WFQP901418VM 9 kg");

		judge(SameProductCorrections.NONE, master, second, third);

		assertThat(second.getDuplicateGroup().getMasterId()).isEqualTo(A);
		assertJoined(second, third);
		assertThat(second.getModelGroup().getHeadId()).isNotEqualTo(A);
		assertSeparate(master, Confidence.CONTRADICTED);
	}

	@Test
	void aProvenMasterIsTheHead() {
		Product first = sold(A, "WFQP901418VM", 400, "WFQP901418VM");
		Product master = sold(B, "WFQP901418VM", 410, "WFQP901418VM");
		addOffer(master, "second-shop", 405);

		judge(SameProductCorrections.NONE, first, master);

		assertThat(first.getModelGroup().getHeadId()).isEqualTo(B);
		assertThat(first.getModelGroup().isHead()).isFalse();
		assertThat(master.getModelGroup().isHead()).isTrue();
	}

	@Test
	void theResultDependsNeitherOnTheOrderOfThePagesNorOfTheirOffers() {
		List<String> titles = List.of("WFQP901418VM 9 kg", "Hisense WFQP901418VM 10 kg", "WFQP90141 blanc", "Lot blanc");
		List<String> reversed = new ArrayList<>(titles);
		Collections.reverse(reversed);
		Map<Long, String> expected = null;
		for (List<String> order : List.of(titles, reversed)) {
			Product first = sold(A, "WFQP901418VM", 400, order.toArray(String[]::new));
			Product second = sold(B, "WFQP901418VM", 400, "WFQP901418VM 12 kg");
			Product third = sold(C, "WFQP901418VM", 400, "WFQP901418VM 9 kg");
			for (List<Product> pages : List.of(List.of(first, second, third), List.of(third, second, first))) {
				judge(SameProductCorrections.NONE, pages.toArray(Product[]::new));
				Map<Long, String> verdicts = Map.of(A, json(first.getModelGroup()), B, json(second.getModelGroup()), C,
						json(third.getModelGroup()));
				expected = expected == null ? verdicts : expected;
				assertThat(verdicts).isEqualTo(expected);
			}
		}
	}

	// Corrections, both ways

	@Test
	void aSameCorrectionJoinsWhatTheRuleSeparates() {
		Product first = sold(A, "WFQP901418VM", 400, "WFQP901418VM 9 kg");
		Product contradicted = sold(B, "WFQP901418VM", 410, "WFQP901418VM 12 kg");
		Product unproven = sold(C, "WFQP901418VM", 420, "Lave-linge hublot");

		SameProductGroups.Report report = judge(corrections(Decision.SAME, A, B, B, C), first, contradicted, unproven);

		assertJoined(first, contradicted, unproven);
		assertThat(contradicted.getModelGroup().getEvidence())
				.contains(new Evidence(EvidenceKind.CORRECTION, "SAME", PROOF, null, first.gtin()));
		assertThat(unproven.getModelGroup().getEvidence())
				.containsExactly(new Evidence(EvidenceKind.CORRECTION, "SAME", PROOF, null, contradicted.gtin()));
		assertThat(report).isEqualTo(new SameProductGroups.Report(3, 0, 0, 2, 1, 3));
	}

	@Test
	void aSeparateCorrectionSeparatesWhatTheRuleJoins() {
		Product first = sold(A, "WFQP901418VM", 400, "WFQP901418VM 9 kg");
		Product second = sold(B, "WFQP901418VM", 410, "WFQP901418VM 9 kg");

		SameProductGroups.Report report = judge(corrections(Decision.SEPARATE, B, A), first, second);

		assertSeparate(second, Confidence.CONTRADICTED);
		assertThat(second.getModelGroup().getEvidence())
				.contains(new Evidence(EvidenceKind.CORRECTION, "SEPARATE", PROOF, null, first.gtin()));
		assertThat(first.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(first.getModelGroup().getRelation()).isEqualTo(Relation.UNCERTAIN);
		assertThat(report).isEqualTo(new SameProductGroups.Report(1, 0, 1, 1, 0, 0));
	}

	@Test
	void aSameCorrectionLinksTwoPagesThatTheRuleLeavesOut() {
		Product first = sold(A, "WFQP901418VM", 400, "WFQP901418VM");
		Product second = sold(B, "WFQP901418VM", 410, "Lave-linge hublot");
		Product third = sold(C, "WFQP901418VM", 420, "Lave-linge blanc");

		judge(corrections(Decision.SAME, B, C), first, second, third);

		assertJoined(second, third);
		assertThat(second.getModelGroup().getHeadId()).isIn(B, C);
		assertThat(first.getModelGroup().getGtins()).containsExactly(first.gtin());
	}

	// Real cases

	/** Prod, 29/12/2026: one key and one EPREL number (found by the model name) for 8, 9 and 12 kg. */
	@Test
	void theHisenseOf8And12KilogramsAreNotJoined() {
		Product eight = labelled(sold(6_901_101_831_156L, "WFQP901418VM", 299,
				"Lave-linge Hisense 8kg - 1400 tr/min - classe A - WFLE8014EVM",
				"Machine À Laver Frontale Hisense Wfle8014evm 8 Kg 1400 Tr/min Vapeur Classe A",
				"Lave-linge Hisense WFLE8014EVM 8kg"), "1420419", "57");
		Product twelve = labelled(sold(6_901_101_826_190L, "WFQP901418VM", 499,
				"Lave-linge Hublot - HISENSE - 12kg - 1400trs/min - Fonction Vapeur - Écran LED",
				"Lave-linge Frontale 12 kg W1214QE HISENSE", "Hisense W1214QE washing machine", "W1214QE"), "1420419",
				"57");
		Product nine = labelled(sold(6_901_101_826_053L, "WFQP901418VM", 399,
				"Lave-linge frontal 9 kg 1400 tours/min - WFQP901418VM - HISENSE", "Hisense WFQP901418VM washing machine",
				"WFQP901418VM"), "1420419", "57");

		// As stored in prod, the three pages in one group
		group("washing-machine|HISENSE|WFQP901418VM", eight, nine, twelve);
		judgeGroups(eight, nine, twelve);
		assertSeparate(eight, Confidence.CONTRADICTED);
		assertSeparate(twelve, Confidence.CONTRADICTED);
		assertThat(nine.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
		assertThat(nine.getModelGroup().getGtins()).containsExactly("6901101826053");

		// The two named by the issue alone
		group("washing-machine|HISENSE|WFQP901418VM", eight, twelve);
		judgeGroups(eight, twelve);
		assertSeparate(eight, Confidence.UNPROVEN);
		assertSeparate(twelve, Confidence.UNPROVEN);

		// Through the whole batch rule
		judge(SameProductCorrections.NONE, eight, nine, twelve);
		assertThat(List.of(eight, nine, twelve)).allSatisfy(page -> assertThat(page.getModelGroup() == null
				|| page.getModelGroup().getRelation() == Relation.UNCERTAIN).isTrue());
	}

	/** GOU-5381: four Valberg refrigerators with one wrong model, that ends with the finish code of the range. */
	@Test
	void theValbergOfOneFinishCodeAreNotJoined() {
		Map<Long, String> titles = Map.of(3_497_670_037_394L, "Refrigerateur Americain Valberg Sbs 548 E X625c",
				3_497_670_071_510L, "Refrigerateur 4 Portes Valberg 4d 513 D Wd X625c", 3_497_670_151_861L,
				"Refrigerateur Combine Valberg Cnf 443 C X625c", 3_497_679_907_377L,
				"Refrigerateur Americain Valberg Sbs 592 A X625c");
		Product[] pages = titles.entrySet().stream()
				.map(entry -> sold(entry.getKey(), "967847 SBS 532 F X625C", 700, entry.getValue()))
				.toArray(Product[]::new);

		judge(SameProductCorrections.NONE, pages);
		assertThat(pages).allSatisfy(page -> assertThat(page.getModelGroup() == null
				|| page.getModelGroup().getRelation() == Relation.UNCERTAIN).isTrue());

		// Even if the outsiders rule let them in, nothing proves them
		group("refrigerator|VALBERG|967847SBS532FX625C", pages);
		judgeGroups(pages);
		assertThat(pages).allSatisfy(page -> assertSeparate(page, Confidence.UNPROVEN));
	}

	// Scope

	@Test
	void nothingElseThanTheModelGroupChanges() {
		Product first = labelled(sold(A, "WFQP901418VM", 400, "WFQP901418VM"), "1", "57");
		Product second = labelled(sold(B, "WFQP901418VM", 410, "WFQP901418VM"), "2", "49");
		first.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, 3.2));
		judge(SameProductCorrections.NONE, first, second);
		assertThat(first.getModelGroup()).isNotNull();
		List<Product> pages = List.of(first, second);
		pages.forEach(page -> page.setModelGroup(null));
		List<String> before = pages.stream().map(SameProductGroupsTest::json).toList();

		SameProductGroups.assign(pages, vertical(), SameProductCorrections.NONE, NOW, MAX_AGE);

		assertThat(pages).allSatisfy(page -> assertThat(page.getModelGroup()).isNotNull());
		pages.forEach(page -> page.setModelGroup(null));
		assertThat(pages.stream().map(SameProductGroupsTest::json).toList()).isEqualTo(before);
	}

	@Test
	void aPageWithoutCandidateLosesItsLink() {
		Product alone = sold(A, "WFQP901418VM", 400, "WFQP901418VM");
		alone.setModelGroup(new ProductModelGroup());
		Product moved = sold(B, "WFQP901418VM", 400, "WFQP901418VM");
		Product other = sold(C, "WFQP901418VM", 400, "WFQP901418VM");
		group("dishwasher|HISENSE|WFQP901418VM", moved, other);
		moved.getDuplicateGroup().setVertical("dishwasher");
		other.getDuplicateGroup().setVertical("dishwasher");

		assertThat(judgeGroups(alone, moved, other)).isEqualTo(SameProductGroups.Report.EMPTY);

		assertThat(List.of(alone, moved, other)).allSatisfy(page -> assertThat(page.getModelGroup()).isNull());
	}

	@Test
	void smartphonesAreNeverConcernedAndTheFlagOnlyDrivesTheReaders() {
		VerticalConfig washingMachine = vertical();
		assertThat(SameProductGroups.isEnabled(washingMachine, Set.of())).isFalse();
		assertThat(SameProductGroups.isEnabled(washingMachine, null)).isFalse();
		assertThat(SameProductGroups.isEnabled(washingMachine, Set.of("washing-machine"))).isTrue();
		washingMachine.getSameProduct().setEnabled(true);
		assertThat(SameProductGroups.isEnabled(washingMachine, Set.of())).isTrue();

		VerticalConfig smartphones = vertical();
		smartphones.setId("smartphones");
		smartphones.getSameProduct().setEnabled(true);
		assertThat(SameProductGroups.isEnabled(smartphones, Set.of("smartphones"))).isFalse();
		Product first = sold(A, "WFQP901418VM", 400, "WFQP901418VM");
		Product second = sold(B, "WFQP901418VM", 400, "WFQP901418VM");
		group("smartphones|HISENSE|WFQP901418VM", first, second);
		assertThat(SameProductGroups.assign(List.of(first, second), smartphones, SameProductCorrections.NONE, NOW,
				MAX_AGE)).isEqualTo(SameProductGroups.Report.EMPTY);
		assertThat(first.getModelGroup()).isNull();
	}

	// Helpers

	/** The two steps of the batch: the duplicate groups, then the verdicts. */
	private static SameProductGroups.Report judge(SameProductCorrections corrections, Product... pages) {
		ProductDuplicateGroups.assign(List.of(pages), vertical(), NOW, MAX_AGE);
		return SameProductGroups.assign(List.of(pages), vertical(), corrections, NOW, MAX_AGE);
	}

	/** The verdicts on groups already stored. */
	private static SameProductGroups.Report judgeGroups(Product... pages) {
		return SameProductGroups.assign(List.of(pages), vertical(), SameProductCorrections.NONE, NOW, MAX_AGE);
	}

	private static void group(String key, Product... pages) {
		for (Product page : pages) {
			ProductDuplicateGroup group = new ProductDuplicateGroup();
			group.setKey(key);
			group.setVertical("washing-machine");
			group.setMasterId(pages[0].getId());
			page.setDuplicateGroup(group);
		}
	}

	private static void assertJoined(Product... pages) {
		String[] gtins = List.of(pages).stream().map(Product::gtin).toArray(String[]::new);
		assertThat(pages).allSatisfy(page -> {
			assertThat(page.getModelGroup().getRelation()).isEqualTo(Relation.SAME_PRODUCT);
			assertThat(page.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
			assertThat(page.getModelGroup().getGtins()).containsExactlyInAnyOrder(gtins);
			assertThat(page.getModelGroup().isHead()).isEqualTo(page.getId().equals(page.getModelGroup().getHeadId()));
		});
		assertThat(pages).filteredOn(page -> page.getModelGroup().isHead()).hasSize(1);
	}

	private static void assertSeparate(Product page, Confidence confidence) {
		assertThat(page.getModelGroup().getRelation()).isEqualTo(Relation.UNCERTAIN);
		assertThat(page.getModelGroup().getConfidence()).isEqualTo(confidence);
		assertThat(page.getModelGroup().getGtins()).containsExactly(page.gtin());
		assertThat(page.getModelGroup().getHeadId()).isEqualTo(page.getId());
		assertThat(page.getModelGroup().isHead()).isTrue();
	}

	/** Corrections of one decision, for the pairs (ids[0], ids[1]), (ids[2], ids[3])... in either order. */
	private static SameProductCorrections corrections(Decision decision, long... ids) {
		return (id, otherId) -> {
			for (int i = 0; i < ids.length; i += 2) {
				if (id == ids[i] && otherId == ids[i + 1] || id == ids[i + 1] && otherId == ids[i]) {
					return Optional.of(new Correction(decision, PROOF));
				}
			}
			return Optional.empty();
		};
	}

	private static Product sold(long id, String model, double price, String... titles) {
		Product product = new Product(id);
		product.setVertical("washing-machine");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.BRAND, "HISENSE");
		product.getAttributes().getReferentielAttributes().put(ReferentielKey.MODEL, model);
		addOffer(product, "shop", price);
		product.getPrice().setMinPrice(product.getPrice().getOffers().iterator().next());
		product.setOfferNames(new LinkedHashSet<>(List.of(titles)));
		return product;
	}

	private static void addOffer(Product product, String datasource, double price) {
		AggregatedPrice offer = new AggregatedPrice();
		offer.setPrice(price);
		offer.setDatasourceName(datasource);
		offer.setTimeStamp(NOW - Duration.ofHours(3).toMillis());
		product.getPrice().getOffers().add(offer);
		product.setOffersCount(product.getPrice().getOffers().size());
	}

	private static Product labelled(Product product, String eprel, String consumption) {
		product.getExternalIds().setEprel(eprel);
		product.getAttributes().getIndexed().put("ENERGY_CONSUMPTION_100_CYCLES",
				new IndexedAttribute("ENERGY_CONSUMPTION_100_CYCLES", consumption));
		return product;
	}

	private static VerticalConfig vertical() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("washing-machine");
		SameProductConfig sameProduct = new SameProductConfig();
		sameProduct.setLabelAttributes(List.of("ENERGY_CONSUMPTION_100_CYCLES"));
		vertical.setSameProduct(sameProduct);
		return vertical;
	}

	private static String json(Object value) {
		return JsonMapper.shared().writeValueAsString(value);
	}
}
