package org.open4goods.model.product;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.open4goods.model.product.ProductCondition.NEW;
import static org.open4goods.model.product.ProductCondition.OCCASION;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.open4goods.model.Localisable;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.attribute.ValueProvenance;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.product.ProductModelGroup.Confidence;
import org.open4goods.model.product.ProductModelGroup.Evidence;
import org.open4goods.model.product.ProductModelGroup.EvidenceKind;
import org.open4goods.model.product.ProductModelGroup.Relation;
import org.open4goods.model.product.SameProductCorrections.Correction;
import org.open4goods.model.product.SameProductCorrections.Decision;
import org.open4goods.model.product.TwinOffers.Difference;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributeValueDerivationConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.SameProductConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.AttributeScope;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceConfidence;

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

	/**
	 * GOU-5878: 8 kg, 9 kg and no capacity. The last one joins whichever is judged first, and the report counts the group;
	 * a capacity on every page, or a pair to keep apart, leaves no such choice.
	 */
	@Test
	void aPageThatCouldJoinEitherOfTwoPagesMakesTheGroupAmbiguous() {
		String title = "Lave-linge WFQP901418VM";
		Product first = sold(A, "WFQP901418VM", 400, title + " 8 kg");
		Product second = sold(B, "WFQP901418VM", 400, title + " 9 kg");
		Product silent = sold(C, "WFQP901418VM", 400, title);

		assertThat(judge(SameProductCorrections.NONE, first, second, silent).ambiguous()).isEqualTo(1);
		assertJoined(first, silent);
		assertThat(judge(SameProductCorrections.NONE, first, second).ambiguous()).isZero();
		assertThat(judge(SameProductCorrections.NONE, first, silent).ambiguous()).isZero();
		assertThat(judge(SameProductCorrections.NONE, first, second, sold(C, "WFQP901418VM", 400, title + " 8 kg"))
				.ambiguous()).isZero();
		assertThat(judge(corrections(Decision.SEPARATE, B, C), first, second, silent).ambiguous()).isZero();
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

	/** Real titles of the beta (GOU-5856). */
	@ParameterizedTest(name = "{1} / {2} -> contradicted: {3}")
	@CsvSource(delimiter = '|', textBlock = """
			F964V41WRSA   | Lave linge hublot lg electronics F964V41WRSA 6 kg 1360 tr/min 60 cm;Lave-linge sechant LG F964V41WRSA | Lave-linge LG F964V41WRSA - 9 kg - Reconditionné - État correct | false
			WD90DG5B15BH  | Samsung Lave-linge séchant AI ecobubble™ 9+6kg - WD90DG5B15BH | Lave-linge SAMSUNG WD90DG5B15BH - 9 kg - Reconditionné - État correct | false
			WD80TA046BE   | Lave-linge séchant ecobubble™ 8+5kg - WD80TA046BE | Samsung WD80TA046BE1AH washer dryer;Lave-linge et sèche-linge Samsung 8kg Blanc (WD80TA046BE) | false
			CSW475TWME    | Lavelinge séchant CANDY CSW 475TWME FR 7 5 kg moteur BLDC 1400 trs min Classe A B | SMART Inverter CSW 475TWME/1-47 - Machine à laver séchante - 7 kg - 1400 tours/min | false
			WD90DG5B15BH  | Lave-linge séchant 9+6kg WD90DG5B15BH | Lave-linge séchant 8+5kg WD90DG5B15BH | true
			WD90DG5B15BH  | Lave-linge séchant 9/6 kg WD90DG5B15BH | Lave-linge séchant 8/5 kg WD90DG5B15BH | true
			H5WPB48BC9    | Hoover H-WASH 550 H5WPB 48BC9/1-S machine à laver 8 kg | Machine à laver H-WASH 550 H5WPB 48BC9/1-S 9 kg 1400 tr/min Blanc | true
			1400RPM       | Lave Linge Cecotec Direct Drive Bleu 12 Kg;Cecotec Lave-linge 12Kg Frontal Bolero DressCode 12980 Direct Drive Blue A. 1400RPM | Cecotec Lave-linge 10Kg Frontal Bolero DressCode 10980 Direct Drive Steel A. 1400RPM | true
			""")
	void oneCapacityOfAWasherDryerContradictsNothing(String model, String titles, String otherTitles,
			boolean contradicted) {
		Product first = sold(A, model, 400, titles.split(";"));
		Product second = sold(B, model, 410, otherTitles.split(";"));

		judge(SameProductCorrections.NONE, first, second);

		if (contradicted) {
			assertSeparate(second, Confidence.CONTRADICTED);
		} else {
			assertJoined(first, second);
		}
	}

	@Test
	void theSameEprelNumberDoesNotProveAgainstDifferentMeasures() {
		Product first = labelled(sold(A, "WFQP901418VM", 400, "WFQP901418VM 9 kg"), "1420419", "57");
		Product second = labelled(sold(B, "WFQP901418VM", 410, "WFQP901418VM 12 kg"), "1420419", "57");

		judge(SameProductCorrections.NONE, first, second);

		assertSeparate(second, Confidence.CONTRADICTED);
	}

	// Label values

	/** Real titles of the Samsung WW90T4020EH (GOU-5856), with other values for the cases that still contradict. */
	@ParameterizedTest(name = "class {0}/{1}, consumption {2}/{3}, capacity {4}/{5} -> {6}")
	@CsvSource({
			"A+++, D, 152, 76, 9, 9,",
			"A+++, D, 152, 76, 9, 8, WASHING_CAPACITY",
			"A, D, 49, 49, 9, 9, CLASSE_ENERGY",
			"A+++, A+, 49, 49, 9, 9, CLASSE_ENERGY",
			"A, A, 49, 57, 9, 9, ENERGY_CONSUMPTION_100_CYCLES"
	})
	void twoScalesOfTheEnergyLabelAreNotCompared(String energyClass, String otherClass, String consumption,
			String otherConsumption, String capacity, String otherCapacity, String contradiction) {
		Product first = labelled(sold(A, "WW90T4020EH", 400, "Samsung WW90T4020EH machine à laver 1200 tr/min Blanc"),
				"296264", consumption);
		Product second = labelled(sold(B, "WW90T4020EH", 410, "Lave-linge hublot Samsung WW90T4020EH Blanc Reconditionné"),
				"361068", otherConsumption);
		label(first, "CLASSE_ENERGY", energyClass);
		label(second, "CLASSE_ENERGY", otherClass);
		label(first, "WASHING_CAPACITY", capacity);
		label(second, "WASHING_CAPACITY", otherCapacity);
		VerticalConfig vertical = vertical();
		vertical.getSameProduct()
				.setLabelAttributes(List.of("ENERGY_CONSUMPTION_100_CYCLES", "WASHING_CAPACITY", "CLASSE_ENERGY"));
		vertical.getSameProduct()
				.setRescaledLabelAttributes(List.of("ENERGY_CONSUMPTION_100_CYCLES", "CLASSE_ENERGY"));
		judge(SameProductCorrections.NONE, first, second);

		SameProductGroups.assign(List.of(first, second), vertical, SameProductCorrections.NONE, NOW, MAX_AGE);

		if (contradiction == null) {
			assertJoined(first, second);
		} else {
			assertSeparate(second, Confidence.CONTRADICTED);
			assertThat(second.getModelGroup().getEvidence()).filteredOn(item -> item.kind() == EvidenceKind.LABEL)
					.extracting(Evidence::name).containsExactly(contradiction);
		}

		// A label that keeps one scale, as an oven, still tells A+++ from D
		vertical.getSameProduct().setRescaledLabelAttributes(List.of());
		SameProductGroups.assign(List.of(first, second), vertical, SameProductCorrections.NONE, NOW, MAX_AGE);
		assertSeparate(second, Confidence.CONTRADICTED);
	}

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

	// Colours (GOU-5890)

	/** Real titles; the evidence names the most frequent family of each page, whichever page is judged first. */
	@ParameterizedTest(name = "{0}: {1} / {2} -> {3}")
	@CsvSource(delimiter = '|', textBlock = """
			G 5611       | Miele G 5611 SC Active Lave-vaisselle inox | Lave-vaisselle MIELE G 5611 Active Blanc | GREY/WHITE
			TSG 7405     | Bomann TSG 7405 noir;Lave-vaisselle TSG 7405 Schwarz | Bomann TSG7405 Blanche | BLACK/WHITE
			FK244.4      | Amica FK244.4X Réfrigérateur INOX | Amica FK244.4 Réfrigérateur blanc | GREY/WHITE
			EBO 7911     | Four EBO 7911 anthracite | Four EBO 7911 noir |
			EBO 7911     | Four EBO 7911 anthracite | Four EBO 7911 gris |
			EBO 7911     | Four EBO 7911 gris anthracite | Four EBO 7911 noir |
			EBO 7911     | Four EBO 7911 anthracite | Four EBO 7911 blanc | GREY/WHITE
			EBO 7911     | Four EBO 7911 noir | Four EBO 7911 |
			EBO 7911     | Four EBO 7911 inox et noir | Four EBO 7911 blanc |
			EBO 7911     | Four EBO 7911 noir;Four EBO 7911 inox;Four EBO 7911 inox 60 L | Four EBO 7911 blanc | GREY/WHITE
			EBO 7911     | Four EBO 7911 noir;Four EBO 7911 inox | Four EBO 7911 noir |
			EBO 7911     | Four EBO 7911 noirmont | Four EBO 7911 blanc |
			""")
	void twoPagesWithoutACommonColourAreNotJoined(String model, String titles, String otherTitles, String colors) {
		assertColors(model, titles.split(";"), otherTitles.split(";"), colors);
	}

	/**
	 * One wrong title does not make two colours agree; a tie agrees with each of its families (GOU-5894). Number of
	 * titles by colour word.
	 */
	@ParameterizedTest(name = "{0} / {1} -> {2}")
	@CsvSource(delimiter = '|', textBlock = """
			blanc 5, gris 1       | gris 5          | WHITE/GREY
			blanc 4, noir 2       | noir 5          | WHITE/BLACK
			blanc 3, noir 1       | noir 1, gris 2  | WHITE/GREY
			blanc 1, noir 1       | noir 1          |
			blanc 1, noir 1       | gris 2          | WHITE/GREY
			anthracite 2, blanc 1 | noir 3          |
			anthracite 2, blanc 1 | gris 3          |
			anthracite 2, noir 1  | gris 3          | BLACK/GREY
			blanc 5, gris 1       | hublot 2        |
			""")
	void theMostFrequentColourOfEachPageIsCompared(String titles, String otherTitles, String colors) {
		assertColors("KB 7346", titlesByColor("KB 7346", titles), titlesByColor("KB 7346", otherTitles), colors);
	}

	/** {@code blanc 2, gris 1}: two distinct titles in white, one in grey. */
	private static String[] titlesByColor(String model, String counts) {
		return Stream.of(counts.split(", ")).map(count -> count.split(" "))
				.flatMap(count -> IntStream.rangeClosed(1, Integer.parseInt(count[1]))
						.mapToObj(shop -> "Bomann " + model + " " + count[0] + " boutique" + shop))
				.toArray(String[]::new);
	}

	/** Judge the two pages in both orders; {@code colors} is null when they are joined. */
	private static void assertColors(String model, String[] titles, String[] otherTitles, String colors) {
		for (boolean swapped : List.of(false, true)) {
			Product first = sold(A, model, 400, swapped ? otherTitles : titles);
			Product second = sold(B, model, 410, swapped ? titles : otherTitles);
			group("washing-machine|HISENSE|" + model.replaceAll("\\W", ""), first, second);

			SameProductGroups.assign(List.of(first, second), colored(), SameProductCorrections.NONE, NOW, MAX_AGE);

			if (colors == null) {
				assertJoined(first, second);
				continue;
			}
			assertThat(first.getModelGroup().getConfidence()).isEqualTo(Confidence.CERTAIN);
			assertSeparate(second, Confidence.CONTRADICTED);
			String[] read = colors.split("/");
			assertThat(second.getModelGroup().getEvidence()).extracting(Evidence::kind)
					.containsExactly(EvidenceKind.TITLE, EvidenceKind.MEASURE);
			assertThat(second.getModelGroup().getEvidence().getLast()).isEqualTo(new Evidence(EvidenceKind.MEASURE,
					"COLOR", read[swapped ? 0 : 1], read[swapped ? 1 : 0], first.gtin()));
			assertThat(second.getModelGroup().sameModelInAnotherColor()).hasValue(first.gtin());
			assertThat(json(second.getModelGroup())).as("computed, never stored").doesNotContain("nother");
			assertThat(first.getModelGroup().sameModelInAnotherColor()).isEmpty();

			SameProductGroups.assign(List.of(first, second), vertical(), SameProductCorrections.NONE, NOW, MAX_AGE);
			assertJoined(first, second);
		}
	}

	/** Televisions: merchants say grey, black or blue of the same one, so its vertical only lists white and black. */
	@Test
	void aColourThatTheVerticalDoesNotListIsNotRead() {
		Product grey = sold(A, "WFQP901418VM", 400, "TV WFQP901418VM gris");
		Product black = sold(B, "WFQP901418VM", 410, "TV WFQP901418VM noir");
		VerticalConfig tv = vertical();
		tv.getSameProduct().setColors(Map.of("WHITE", List.of("blanc"), "BLACK", List.of("noir")));

		judge(SameProductCorrections.NONE, grey, black);
		SameProductGroups.assign(List.of(grey, black), tv, SameProductCorrections.NONE, NOW, MAX_AGE);

		assertJoined(grey, black);
	}

	/** "Same model, another colour" is only said when nothing else separates the page and a title cites the model. */
	@Test
	void theColourIsTheLastDifferenceAndNeedsTheProofOfTheModel() {
		Product white = sold(A, "WFQP901418VM", 400, "WFQP901418VM blanc");
		addOffer(white, "second-shop", 405);
		Product heavier = sold(B, "WFQP901418VM", 410, "WFQP901418VM noir 12 kg");
		Product whiteOf9 = sold(C, "WFQP901418VM", 420, "WFQP901418VM blanc 9 kg");
		judge(SameProductCorrections.NONE, white, heavier, whiteOf9);
		SameProductGroups.assign(List.of(white, heavier, whiteOf9), colored(), SameProductCorrections.NONE, NOW,
				MAX_AGE);
		assertJoined(white, whiteOf9);
		assertSeparate(heavier, Confidence.CONTRADICTED);
		assertThat(heavier.getModelGroup().getEvidence()).extracting(Evidence::name)
				.containsSubsequence("KILOGRAMS", "COLOR");
		assertThat(heavier.getModelGroup().sameModelInAnotherColor()).as("another capacity too").isEmpty();

		Product unproven = sold(B, "WFQP901418VM", 410, "Lave-linge hublot noir");
		judge(SameProductCorrections.NONE, white, unproven);
		SameProductGroups.assign(List.of(white, unproven), colored(), SameProductCorrections.NONE, NOW, MAX_AGE);
		assertSeparate(unproven, Confidence.UNPROVEN);
		assertThat(unproven.getModelGroup().sameModelInAnotherColor()).isEmpty();

		Product corrected = sold(B, "WFQP901418VM", 410, "WFQP901418VM noir");
		SameProductCorrections separate = corrections(Decision.SEPARATE, A, B);
		judge(separate, white, corrected);
		SameProductGroups.assign(List.of(white, corrected), colored(), separate, NOW, MAX_AGE);
		assertSeparate(corrected, Confidence.CONTRADICTED);
		assertThat(corrected.getModelGroup().sameModelInAnotherColor()).as("two models for the table").isEmpty();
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

	/** The master is judged first: a page set apart from it is no witness for the next ones (GOU-5876). */
	@Test
	void pagesSeparatedFromTheMasterStayApartFromEachOtherWithoutASameLine() {
		Product master = sold(A, "WFQP901418VM", 400, "WFQP901418VM");
		addOffer(master, "second-shop", 405);
		Product second = sold(B, "WFQP901418VM", 410, "WFQP901418VM");
		Product third = sold(C, "WFQP901418VM", 420, "WFQP901418VM");
		SameProductCorrections separate = corrections(Decision.SEPARATE, A, B, A, C);

		judge(separate, master, second, third);
		assertSeparate(second, Confidence.CONTRADICTED);
		assertSeparate(third, Confidence.CONTRADICTED);

		judge((id, otherId) -> separate.find(id, otherId)
				.or(() -> corrections(Decision.SAME, B, C).find(id, otherId)), master, second, third);
		assertJoined(second, third);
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
	void laptopsKeepTheirDuplicateGroupButAreNeverJudgedNorEnabled() {
		VerticalConfig laptop = vertical();
		laptop.setId("laptop");
		laptop.getSameProduct().setEnabled(true);
		assertThat(SameProductGroups.isEnabled(laptop, Set.of("laptop"))).isFalse();
		Product first = sold(A, "WFQP901418VM", 400, "WFQP901418VM");
		Product second = sold(B, "WFQP901418VM", 400, "WFQP901418VM");
		List<Product> pages = List.of(first, second);
		pages.forEach(page -> page.setVertical("laptop"));
		second.setModelGroup(new ProductModelGroup());

		ProductDuplicateGroups.assign(pages, laptop, NOW, MAX_AGE);

		assertThat(SameProductGroups.assign(pages, laptop, SameProductCorrections.NONE, NOW, MAX_AGE))
				.isEqualTo(SameProductGroups.Report.EMPTY);
		assertThat(pages).allSatisfy(page -> {
			assertThat(page.getModelGroup()).isNull();
			assertThat(page.getDuplicateGroup().getGtins()).containsExactly(first.gtin(), second.gtin());
		});
	}

	@Test
	void smartphonesAreNeverConcernedAndTheProofIgnoresTheFlag() {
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

	// Offers of the twins (GOU-5504)

	@Test
	void aPageCarriesTheActiveOffersOfItsTwinsByMarketAndNeverItsOwn() {
		Product page = joinedPage(A, offer(500, NEW, Market.FR, 1));
		Product second = joinedPage(B, offer(479, NEW, Market.FR, 3), offer(520, NEW, Market.FR, 1),
				offer(300, OCCASION, Market.FR, 5), offer(450, NEW, Market.BE, 2), offer(10, NEW, Market.FR, 49));
		Product third = joinedPage(C, offer(479, NEW, Market.FR, 2));
		// Expires within the margin: already left out
		third.getPrice().addOffer(offer(20, NEW, Market.FR, 47.6));

		Map<Market, TwinPrices> twins = TwinOffers.of(page, List.of(page, second, third), NOW, MAX_AGE);

		assertThat(twins).containsOnlyKeys(Market.FR, Market.BE);
		TwinPrices french = twins.get(Market.FR);
		assertThat(french.offers()).extracting(AggregatedPrice::getPrice, AggregatedPrice::getGtin).containsExactly(
				tuple(300.0, second.gtin()), tuple(479.0, second.gtin()), tuple(479.0, third.gtin()),
				tuple(520.0, second.gtin()));
		assertThat(french.offersCount()).isEqualTo(4);
		assertThat(french.minPrice()).isEqualTo(new TwinPrices.MinPrice(300.0, NOW - hours(5), OCCASION, null));
		assertThat(french.conditions()).containsExactlyInAnyOrder(NEW, OCCASION);
		assertThat(twins.get(Market.BE).minPrice()).isEqualTo(new TwinPrices.MinPrice(450.0, NOW - hours(2), NEW, null));

		assertThat(TwinOffers.of(third, List.of(third), NOW, MAX_AGE)).isNull();
		// The same page read twice is not its own twin
		assertThat(TwinOffers.of(page, List.of(joinedPage(A, offer(499, NEW, Market.FR, 1))), NOW, MAX_AGE)).isNull();
		assertThat(TwinOffers.of(page, List.of(page, joinedPage(B)), NOW, MAX_AGE)).isNull();
	}

	@Test
	void aTwinOfferSeenLongAgoIsCopiedWhileItsExpiresAtIsBeyondTheMargin() {
		Product page = joinedPage(A, offer(500, NEW, Market.FR, 1));
		AggregatedPrice kept = offer(470, NEW, Market.FR, 120);
		kept.setExpiresAt(NOW + hours(24));
		// Expires within the margin: left out, as an offer read 2 days ago
		AggregatedPrice expiring = offer(400, NEW, Market.FR, 120);
		expiring.setExpiresAt(NOW + hours(0.1));
		Product second = joinedPage(B, kept, expiring, offer(450, NEW, Market.FR, 120));

		TwinPrices french = TwinOffers.of(page, List.of(page, second), NOW, MAX_AGE).get(Market.FR);

		assertThat(french.offers()).extracting(AggregatedPrice::getPrice).containsExactly(470.0);
		assertThat(french.minPrice()).isEqualTo(new TwinPrices.MinPrice(470.0, NOW - hours(120), NEW, NOW + hours(24)));
	}

	/** GOU-5853: the quantity of 0 of the feed gives the status, as {@code AggregatedPrice} reads it. */
	@Test
	void aTwinOfferOutOfStockIsNotCopiedAndTheSummaryFollows() {
		Product page = joinedPage(A, inStock(offer(500, NEW, Market.FR, 1), InStock.OUTOFSTOCK));
		DataFragment row = DataFragment.newOffer("https://fnac.example/219", "fnac.com");
		row.setPrice(new Price(219.99, Currency.EUR));
		row.setProductState(OCCASION);
		row.setQuantityInStock(0);
		row.setInStock(InStock.INSTOCK);
		row.setLastIndexationDate(NOW - hours(1));
		row.setMarket(Market.FR);
		AggregatedPrice outOfStock = new AggregatedPrice(row);
		assertThat(outOfStock.getStockStatus()).isEqualTo(InStock.OUTOFSTOCK);
		Product twin = joinedPage(B, outOfStock, inStock(offer(349, NEW, Market.FR, 2), InStock.INSTOCK),
				inStock(offer(300, NEW, Market.BE, 1), InStock.OUTOFSTOCK));

		Map<Market, TwinPrices> twins = TwinOffers.of(page, List.of(page, twin), NOW, MAX_AGE);

		assertThat(twins).as("no copy on a market whose only offer is out of stock").containsOnlyKeys(Market.FR);
		TwinPrices french = twins.get(Market.FR);
		assertThat(french.offers()).extracting(AggregatedPrice::getPrice).containsExactly(349.0);
		assertThat(french.minPrice()).isEqualTo(new TwinPrices.MinPrice(349.0, NOW - hours(2), NEW, null));
		assertThat(french.offersCount()).isEqualTo(1);
		assertThat(french.conditions()).containsExactly(NEW);

		// The own offers do not change, and an own offer out of stock still counts as one
		assertThat(page.getPrice().getOffers()).hasSize(1);
		assertThat(TwinOffers.hasOwnOffer(page, NOW, MAX_AGE)).isTrue();
		assertThat(TwinOffers.of(twin, List.of(page, twin), NOW, MAX_AGE)).as("nothing left").isNull();
	}

	@ParameterizedTest
	@NullSource
	@EnumSource(value = InStock.class, mode = EnumSource.Mode.EXCLUDE, names = "OUTOFSTOCK")
	void aTwinOfferNotSaidOutOfStockIsCopied(InStock status) {
		Product page = joinedPage(A);
		Product twin = joinedPage(B, inStock(offer(349, NEW, Market.FR, 1), status));

		assertThat(TwinOffers.of(page, List.of(page, twin), NOW, MAX_AGE).get(Market.FR).offers()).singleElement()
				.satisfies(offer -> assertThat(offer.getStockStatus()).isEqualTo(status));
	}

	@Test
	void aCopyLosesWhatServesTheAggregationAndTheSourceNeverHasAGtin() {
		AggregatedPrice source = offer(479, NEW, Market.FR, 3);
		source.setFeedKey("feed");
		source.setLastPassSeenAt(NOW);

		AggregatedPrice copy = source.forTwin("4000000000002");

		assertThat(copy).usingRecursiveComparison().ignoringFields("feedKey", "lastPassSeenAt", "gtin")
				.isEqualTo(source);
		assertThat(json(copy)).contains("\"gtin\":\"4000000000002\"").doesNotContain("\"feed\"", "lastPassSeenAt");
		Product page = joinedPage(A, source);
		page.getPrice().setMinPrice(source);
		assertThat(json(page.getPrice())).contains("479").doesNotContain("\"gtin\"");
		assertThat(json(joinedPage(A).getModelGroup())).doesNotContain("twins");
	}

	@Test
	void onlyADifferenceOfContentOrAnOldDateIsWritten() {
		Product page = joinedPage(A);
		Product twin = joinedPage(B, offer(479, NEW, Market.FR, 3));
		Map<Market, TwinPrices> stored = TwinOffers.of(page, List.of(page, twin), NOW, MAX_AGE);
		AggregatedPrice source = twin.getPrice().getOffers().iterator().next();

		assertThat(difference(stored, page, twin, NOW)).isEqualTo(Difference.NONE);
		assertThat(TwinOffers.difference(null, null, NOW)).isEqualTo(Difference.NONE);
		assertThat(TwinOffers.difference(null, stored, NOW)).isEqualTo(Difference.CHANGED);
		assertThat(TwinOffers.difference(stored, null, NOW)).isEqualTo(Difference.CHANGED);

		// Seen again: only once the copy is old
		source.setTimeStamp(NOW + hours(8));
		source.setImportedAt(NOW + hours(8));
		assertThat(difference(stored, page, twin, NOW + hours(8))).isEqualTo(Difference.NONE);
		assertThat(difference(stored, page, twin, NOW + hours(9))).isEqualTo(Difference.NONE);
		assertThat(difference(stored, page, twin, NOW + hours(10))).isEqualTo(Difference.RENEWED);

		source.setPrice(478.0);
		assertThat(difference(stored, page, twin, NOW + hours(8))).isEqualTo(Difference.CHANGED);
		source.setPrice(479.0);
		source.setStockStatus(InStock.OUTOFSTOCK);
		assertThat(difference(stored, page, twin, NOW + hours(8))).isEqualTo(Difference.CHANGED);
		source.setStockStatus(null);
		// The source went back to an older offer: the copy must not outlive it
		source.setTimeStamp(NOW - hours(6));
		assertThat(difference(stored, page, twin, NOW)).isEqualTo(Difference.CHANGED);
	}

	/**
	 * Five days of passes every 10 minutes on an offer that never changes but is seen again every {@code readEvery}
	 * hours: after each pass, the copy and its source give the same answer to both age limits of the readers.
	 */
	@ParameterizedTest(name = "seen every {0} h -> {1} writes")
	@CsvSource({ "1, 10", "6, 10", "24, 5", "47, 3" })
	void anActiveOfferNeverExpiresInTheCopyAndIsNotWrittenAtEachRead(int readEvery, int expectedWrites) {
		Product page = joinedPage(A);
		Product twin = joinedPage(B, offer(479, NEW, Market.FR, 0));
		AggregatedPrice source = twin.getPrice().getOffers().iterator().next();
		Map<Market, TwinPrices> stored = null;
		int writes = 0;
		for (long now = NOW; now < NOW + hours(120); now += Duration.ofMinutes(10).toMillis()) {
			if ((now - NOW) % hours(readEvery) == 0) {
				source.setTimeStamp(now);
			}
			if (difference(stored, page, twin, now) != Difference.NONE) {
				stored = TwinOffers.of(page, List.of(page, twin), now, MAX_AGE);
				writes++;
			}
			long copyAge = now - stored.get(Market.FR).minPrice().timeStamp();
			long sourceAge = now - source.getTimeStamp();
			assertThat(copyAge).isLessThanOrEqualTo(hours(48));
			assertThat(copyAge <= hours(24)).as("24 h limit, source %d ms old", sourceAge)
					.isEqualTo(sourceAge <= hours(24));
		}
		assertThat(writes).isEqualTo(expectedWrites);
	}

	private static Difference difference(Map<Market, TwinPrices> stored, Product page, Product twin, long now) {
		return TwinOffers.difference(stored, TwinOffers.of(page, List.of(page, twin), now, MAX_AGE), now);
	}

	private static Product joinedPage(long id, AggregatedPrice... offers) {
		Product product = new Product(id);
		ProductModelGroup group = new ProductModelGroup();
		group.setGtins(List.of(String.valueOf(A), String.valueOf(B)));
		product.setModelGroup(group);
		for (AggregatedPrice offer : offers) {
			product.getPrice().addOffer(offer);
		}
		return product;
	}

	private static AggregatedPrice offer(double price, ProductCondition condition, Market market, double ageInHours) {
		AggregatedPrice offer = new AggregatedPrice(price, Currency.EUR);
		offer.setDatasourceName("shop");
		offer.setUrl("https://shop.example/" + price);
		offer.setProductState(condition);
		offer.setMarket(market);
		offer.setTimeStamp(NOW - hours(ageInHours));
		return offer;
	}

	private static AggregatedPrice inStock(AggregatedPrice offer, InStock status) {
		offer.setStockStatus(status);
		return offer;
	}

	private static long hours(double hours) {
		return (long) (hours * Duration.ofHours(1).toMillis());
	}

	// Helpers

	/** The two steps of the batch: the duplicate groups, then the verdicts. */
	private static SameProductGroups.Report judge(SameProductCorrections corrections, Product... pages) {
		ProductDuplicateGroups.assign(List.of(pages), vertical(), NOW, MAX_AGE);
		return SameProductGroups.assign(List.of(pages), vertical(), corrections, NOW, MAX_AGE);
	}

	// Attributes of the twins (GOU-5506)

	private static final long D = 4_000_000_000_004L;

	@Test
	void aMissingAttributeTakesTheValueOfTheBestRankedSourceThenOfTheHighestConfidence() {
		Product page = joinedPage(A);
		Product merchant = with(joinedPage(B), "WEIGHT", "70", "MERCHANT", "shop", null);
		Product icecat = with(joinedPage(C), "WEIGHT", "71", "ICECAT", "icecat.biz", SourceConfidence.LOW);
		Product eprel = with(joinedPage(D), "WEIGHT", "72", "EPREL", "eprel", null);

		assertThat(twinAttributes(page, merchant, icecat, eprel).get("WEIGHT")).isEqualTo(
				new TwinAttribute(eprel.gtin(), "72", 72.0, new ValueProvenance("EPREL", "eprel", "path", null, NOW, null)));
		assertThat(twinAttributes(page, merchant, icecat).get("WEIGHT").value()).isEqualTo("71");
		with(eprel, "WEIGHT", "72", "ICECAT", "icecat.biz", SourceConfidence.HIGH);
		assertThat(twinAttributes(page, merchant, icecat, eprel).get("WEIGHT").value()).isEqualTo("72");
		with(eprel, "WEIGHT", "72", "ICECAT", "icecat.biz", null);
		assertThat(twinAttributes(page, icecat, eprel).get("WEIGHT").value()).as("no declared confidence comes last")
				.isEqualTo("71");
		assertThat(json(page.getAttributes().getIndexed())).as("never written on the page itself").isEqualTo("{}");
	}

	/** The titles and the derivations fill a gap that no other source fills. */
	@Test
	void aValueOfTheTitlesComesAfterEveryOtherSourceWhateverItsRank() {
		AttributesConfig attributes = attributes();
		attributes.getAttributeConfigByKey("WEIGHT").setPreferredSources(List.of("offerNames", "CATEGORY", "eprel"));
		Product titles = with(joinedPage(B), "WEIGHT", "70", "TITLE_RULES", "offerNames", null);
		Product derived = with(joinedPage(C), "WEIGHT", "70", "COMPUTED", "CATEGORY", null);
		Product merchant = with(joinedPage(D), "WEIGHT", "72", "MERCHANT", "shop", null);
		Product page = joinedPage(A);

		assertThat(TwinAttributes.of(page, List.of(page, titles, derived, merchant), attributes).get("WEIGHT").value())
				.isEqualTo("72");
		assertThat(TwinAttributes.of(page, List.of(page, titles, derived), attributes).get("WEIGHT").value())
				.isEqualTo("70");
	}

	/**
	 * Unlike on one page, where a derivation of LOADING_TYPE or OVEN_INSTALLATION_TYPE replaces the merchant value it is
	 * configured to correct: a page takes the merchant value of a twin, not the corrected one of the other.
	 */
	@Test
	void betweenTwinsAMerchantValueWinsOverADerivationThatOverridesTheMerchants() {
		AttributeConfig loading = attribute("LOADING_TYPE", AttributeScope.MODEL);
		loading.setValueDerivations(List.of(new AttributeValueDerivationConfig("FRONT_LOADING", null, null,
				List.of("HUBLOT"), null, null, null, null, null, null, null, List.of("MERCHANT"), null, null)));
		Product page = joinedPage(A);
		Product corrected = with(joinedPage(B), "LOADING_TYPE", "FRONT_LOADING", "COMPUTED", "shop", null);
		Product merchant = with(joinedPage(C), "LOADING_TYPE", "TOP_LOADING", "MERCHANT", "shop", null);

		assertThat(TwinAttributes.of(page, List.of(page, corrected, merchant), new AttributesConfig(List.of(loading)))
				.get("LOADING_TYPE")).extracting(TwinAttribute::gtin, TwinAttribute::value)
				.containsExactly(merchant.gtin(), "TOP_LOADING");
	}

	/** WEIGHT has the unit kg, SPIN the suffix tr/min. */
	@ParameterizedTest(name = "{0}: {1} and {2} agree: {3}")
	@CsvSource({ "WEIGHT, 1400, 1400.0, true", "WEIGHT, '59,5', 59.50, true", "WEIGHT, 72 kg, 72, true",
			"WEIGHT, 72 KG, 72.0kg, true", "WEIGHT, 72, 73, false", "WEIGHT, 72 kg, 72 g, false",
			"SPIN, 1400 tr/min, 1400, true", "SPIN, 1400 TR/MIN, 1200 tr/min, false",
			"TYPE, Pose  libre, POSE LIBRE, true", "TYPE, FREE_STANDING, BUILT_IN, false", "TYPE, 0, 0.0, true" })
	void twinsOfTheSameRankGiveAValueOnlyWhenTheyAgree(String key, String value, String other, boolean agree) {
		Product page = joinedPage(A);
		Product second = with(joinedPage(B), key, value, "MERCHANT", "shop", null);
		Product third = with(joinedPage(C), key, other, "MERCHANT", "other-shop", null);

		Map<String, TwinAttribute> values = twinAttributes(page, second, third);

		assertThat(twinAttributes(page, third, second)).as("whatever the order of the pages").isEqualTo(values);
		if (agree) {
			assertThat(values.get(key).gtin()).isEqualTo(second.gtin());
		} else {
			assertThat(values).isNull();
		}
	}

	/** Even without provenance, of the lowest confidence, or with sources that disagree. */
	@Test
	void theValueOfThePageAlwaysWins() {
		Product twin = with(joinedPage(B), "WEIGHT", "72", "EPREL", "eprel", SourceConfidence.VERIFIED);
		Product unknown = joinedPage(A);
		unknown.getAttributes().getIndexed().put("WEIGHT", new IndexedAttribute("WEIGHT", "70"));
		Product low = with(joinedPage(A), "WEIGHT", "70", "ICECAT", "icecat.biz", SourceConfidence.LOW);
		Product contested = with(joinedPage(A), "WEIGHT", "70", "MERCHANT", "shop", null);
		contested.getAttributes().getIndexed().get("WEIGHT").getSource().addAll(List.of(sourced("shop", "70"),
				sourced("other-shop", "75")));
		assertThat(contested.getAttributes().getIndexed().get("WEIGHT").hasConflicts()).isTrue();

		for (Product page : List.of(unknown, low, contested)) {
			assertThat(twinAttributes(page, twin)).isNull();
		}
		Product blank = joinedPage(A);
		blank.getAttributes().getIndexed().put("WEIGHT", new IndexedAttribute("WEIGHT", " "));
		assertThat(twinAttributes(blank, twin)).containsOnlyKeys("WEIGHT");
	}

	@Test
	void aVariantAttributeAnUnknownOneAndAValueWithoutProvenanceAreNotTaken() {
		Product twin = with(joinedPage(B), "COLOR", "BLACK", "ICECAT", "icecat.biz", null);
		with(twin, "NOT_IN_THE_MATRIX", "1", "ICECAT", "icecat.biz", null);
		with(twin, "UNGOVERNED", "1", "ICECAT", "icecat.biz", null);
		twin.getAttributes().getIndexed().put("WEIGHT", new IndexedAttribute("WEIGHT", "72"));

		assertThat(twinAttributes(joinedPage(A), twin)).isNull();
		assertThat(TwinAttributes.of(joinedPage(A), List.of(twin), null)).isNull();
	}

	/** Between two batches: what the page may still show of the values the last one stored. */
	@Test
	void aStoredValueIsShownOnlyWhileItsPageIsJoinedAndThePageLacksIt() {
		Product page = joinedPage(A);
		Product twin = with(with(joinedPage(B), "WEIGHT", "72", "EPREL", "eprel", null), "TYPE", "BUILT_IN", "EPREL",
				"eprel", null);
		page.getModelGroup().setVertical("washing-machine");
		page.setVertical("washing-machine");
		page.getModelGroup().setGtins(List.of(page.gtin(), twin.gtin()));
		assertThat(TwinAttributes.shown(page)).isEmpty();
		page.getModelGroup().setTwinAttributes(twinAttributes(page, twin));
		assertThat(TwinAttributes.shown(page)).containsOnlyKeys("WEIGHT", "TYPE");

		// A feed gives the page a value of its own
		with(page, "WEIGHT", "70", "MERCHANT", "shop", SourceConfidence.LOW);
		assertThat(TwinAttributes.shown(page)).containsOnlyKeys("TYPE");

		// The page of the value is no longer joined
		page.getModelGroup().setGtins(List.of(page.gtin(), "4000000000003"));
		assertThat(TwinAttributes.shown(page)).isEmpty();
		page.getModelGroup().setGtins(null);
		assertThat(TwinAttributes.shown(page)).isEmpty();

		// The page has changed vertical
		page.getModelGroup().setGtins(List.of(page.gtin(), twin.gtin()));
		page.setVertical("dishwasher");
		assertThat(TwinAttributes.shown(page)).isEmpty();
		page.setModelGroup(null);
		assertThat(TwinAttributes.shown(page)).isEmpty();
	}

	private static Map<String, TwinAttribute> twinAttributes(Product page, Product... twins) {
		List<Product> group = new ArrayList<>(List.of(twins));
		group.add(page);
		return TwinAttributes.of(page, group, attributes());
	}

	/** A legacy matrix: EPREL, then Icecat, the merchants sharing the last rank. */
	private static AttributesConfig attributes() {
		AttributeConfig weight = attribute("WEIGHT", AttributeScope.MODEL);
		weight.setUnit(localised("kg"));
		AttributeConfig spin = attribute("SPIN", AttributeScope.MODEL);
		spin.setSuffix(localised("tr/min"));
		AttributeConfig ungoverned = attribute("UNGOVERNED", AttributeScope.MODEL);
		ungoverned.setGovernance(null);
		return new AttributesConfig(List.of(attribute("COLOR", AttributeScope.VARIANT), weight, spin,
				attribute("TYPE", AttributeScope.MODEL), ungoverned));
	}

	private static AttributeConfig attribute(String key, AttributeScope scope) {
		AttributeConfig attribute = new AttributeConfig();
		attribute.setKey(key);
		attribute.setGovernance(new AttributeGovernance(MatrixStatus.LEGACY, List.of(), null, null, Set.of(), List.of(),
				null, List.of(), scope));
		return attribute;
	}

	private static Localisable<String, String> localised(String text) {
		Localisable<String, String> localised = new Localisable<>();
		localised.put("default", text);
		return localised;
	}

	private static Product with(Product page, String key, String value, String sourceClass, String datasource,
			SourceConfidence confidence) {
		IndexedAttribute attribute = new IndexedAttribute(key, value);
		attribute.setProvenance(new ValueProvenance(sourceClass, datasource, "path", null, NOW, confidence));
		page.getAttributes().getIndexed().put(key, attribute);
		return page;
	}

	private static SourcedAttribute sourced(String datasource, String value) {
		SourcedAttribute source = new SourcedAttribute();
		source.setDataSourcename(datasource);
		source.setValue(value);
		return source;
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

	private static void label(Product product, String key, String value) {
		product.getAttributes().getIndexed().put(key, new IndexedAttribute(key, value));
	}

	private static VerticalConfig vertical() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("washing-machine");
		SameProductConfig sameProduct = new SameProductConfig();
		sameProduct.setLabelAttributes(List.of("ENERGY_CONSUMPTION_100_CYCLES"));
		vertical.setSameProduct(sameProduct);
		return vertical;
	}

	/** The same vertical, which reads three colours. */
	private static VerticalConfig colored() {
		VerticalConfig vertical = vertical();
		Map<String, List<String>> colors = new LinkedHashMap<>();
		colors.put("WHITE", List.of("blanc", "blanche"));
		colors.put("GREY", List.of("gris", "inox", "anthracite"));
		colors.put("BLACK", List.of("noir", "schwarz", "anthracite"));
		vertical.getSameProduct().setColors(colors);
		return vertical;
	}

	private static String json(Object value) {
		return JsonMapper.shared().writeValueAsString(value);
	}
}
