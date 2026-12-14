package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.services.reference.ModelFamilyResolution.Outcome;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyMatch;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyPopulation;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyRecord;
import org.open4goods.api.services.reference.ReferenceMatcher.FamilyValues;
import org.open4goods.api.services.reference.ReferenceMatcher.ProductFamily;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.product.Product;
import org.open4goods.services.referencedatasets.model.ReferenceImportReport;
import org.open4goods.services.referencedatasets.model.ReferenceRecord;
import org.open4goods.services.referencedatasets.provider.EnergyStarComputersProvider;

/**
 * {@link ReferenceMatcher#matchFamily} and {@link ReferenceMatcher#matchFamilies} (P0-12), on registry names of ENERGY
 * STAR {@code rxdj-2c88} read on 08/12/2026; the values are made up.
 */
class ReferenceMatcherFamilyTest {

	private static final UnaryOperator<String> BRANDS = brand -> brand.toUpperCase(Locale.ROOT);

	private final ReferenceMatcher matcher = new ReferenceMatcher();

	@Test
	void aFamilyRecordLinksEveryProductOfItsFamily() {
		Product va = laptop(1, "ASUS", "X1605VA-MB123W", "ASUS Vivobook 16 X1605VA Core i5");
		Product vap = laptop(2, "Asus", null, "Vivobook 16 X1605VAP-MB024W Core 5");
		Product other = laptop(3, "ASUS", "M1605YA", "ASUS Vivobook 16 M1605YA Ryzen 7");

		FamilyMatch match = matcher.matchFamily(record("ASUS", "X1605V"), population(va, vap, other));

		assertThat(match.status()).isEqualTo(ReferenceMatchStatus.MATCHED_FAMILY);
		assertThat(match.family()).isEqualTo("X1605V");
		assertThat(match.products()).containsExactlyInAnyOrder(va, vap);
	}

	@Test
	void aCodeLinksByPrefixInBothDirectionsWithoutCuttingANumberOrTheProcessorLetter() {
		FamilyPopulation population = population(laptop(1, "ASUS", null, "TUF Gaming A16 FA608UP-RV098W"),
				laptop(2, "ASUS", null, "ASUS Vivobook 16 X1605VA"), laptop(3, "ASUS", null, "ASUS Vivobook S4100VA"),
				laptop(4, "ASUS", null, "ASUS Zenbook A14 UX3407"));

		FamilyMatch series = matcher.matchFamily(record("ASUSTeK Computer Inc.", "ASUS FA608 (Series: FA608UP)"),
				population);

		assertThat(gtins(series)).containsExactly(1L);
		assertThat(gtins(matcher.matchFamily(record("ASUS", "X1605VAP"), population))).containsExactly(2L);
		assertThat(matcher.matchFamily(record("ASUS", "FA608UMI"), population).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchFamily(record("ASUS", "S410"), population).products()).isEmpty();
		// The product code stops at its digits: it does not say which processor the record names
		assertThat(matcher.matchFamily(record("ASUS", "UX3407Q"), population).products()).isEmpty();
		assertThat(gtins(matcher.matchFamily(record("ASUS", "UX3407"), population))).containsExactly(4L);
	}

	/** The declared brands are compared: series names read in the titles of another brand link nothing. */
	@Test
	void aProductOfAnotherBrandIsNotLinked() {
		FamilyPopulation population = population(laptop(1, "ACER", null, "Zenbook 14 UX3405CA Core Ultra 5"),
				laptop(2, "FNAC FR", null, "ASUS Zenbook 14 UX3405CA"));

		assertThat(matcher.matchFamily(record("ASUS", "UX3405C"), population).products()).isEmpty();
	}

	@Test
	void recordsOfDifferentValuesForAProductGiveNoValueAndAreListed() {
		FamilyPopulation population = population(laptop(1, "ASUS", null, "Vivobook 16 X1605VA"),
				laptop(2, "ASUS", null, "Vivobook 17 X1704VAP"), laptop(3, "ASUS", null, "Vivobook 16 M1605YA"));

		FamilyValues<Double> result = matcher.matchFamilies(List.of(
				new FamilyRecord<>("v", record("ASUS", "X1605V"), 13.4),
				new FamilyRecord<>("vap", record("ASUS", "X1605VAP"), 15.4),
				new FamilyRecord<>("x17", record("ASUS", "X1704V"), 12.0),
				new FamilyRecord<>("x17p", record("ASUS", "X1704VAP"), 12.0),
				new FamilyRecord<>("m16", record("ASUS", "M1605Y"), 20.1),
				new FamilyRecord<>("m16-none", record("ASUS", "M1605YA"), null)), population);

		assertThat(result.conflicts()).containsOnly(entry(1L, Map.of("v", 13.4, "vap", 15.4)));
		assertThat(result.values()).containsOnly(entry(2L, 12.0), entry(3L, 20.1));
		assertThatThrownBy(() -> matcher.matchFamilies(List.of(new FamilyRecord<>("v", record("ASUS", "X1605V"), 13.4),
				new FamilyRecord<>("v", record("ASUS", "X1605VAP"), 15.4)), population))
				.isInstanceOf(IllegalArgumentException.class);
	}

	/**
	 * GOU-4169, criterion 2: the two real rows of one family ({@code rxdj-2c88}, 2026-12-12) read by the provider. The
	 * full code of the product settles the conflict when the other row names a wider family; otherwise no value.
	 */
	@Test
	void theFullCodeOfTheProductDecidesBetweenTwoRowsOfOneFamily(@TempDir Path folder) throws IOException {
		Path rows = Files.writeString(folder.resolve("computers.json"), """
				[{"pd_id": "4439213", "brand_name": "ASUS", "model_name": "X1605V", "model_number": "X1605V", "type": "Notebook", "processor_brand": "Intel", "tec_of_model_kwh": "15.4"},
				 {"pd_id": "4517949", "brand_name": "ASUS", "model_name": "X1605VAP", "model_number": "X1605VAP", "type": "Notebook", "processor_brand": "Intel", "tec_of_model_kwh": "13.4"}]
				""");
		List<FamilyRecord<String>> records;
		try (Stream<ReferenceRecord> read = new EnergyStarComputersProvider().read(rows,
				new ReferenceImportReport(EnergyStarComputersProvider.ID))) {
			records = read.map(record -> new FamilyRecord<>(record.sourceRecordId(),
					new ReferenceMatchRequest(Set.of(), record.brand(), record.models(), null),
					record.attributes().get(EnergyStarComputersProvider.TEC))).toList();
		}
		FamilyPopulation population = population(laptop(1, "ASUS", null, "Vivobook 16 X1605VAP-MB024W Core 5"),
				laptop(2, "ASUS", "X1605VA-MB123W", "ASUS Vivobook 16 X1605VA Core i5"),
				laptop(3, "ASUS", null, "ASUS Vivobook 16 X1605V"));

		FamilyValues<String> result = matcher.matchFamilies(records, population);

		assertThat(result.values()).containsOnly(entry(1L, "13.4"));
		assertThat(result.conflicts()).containsOnlyKeys(2L, 3L);
		assertThat(result.conflicts().get(2L)).containsOnly(entry("4439213", "15.4"), entry("4517949", "13.4"));
	}

	@Test
	void decidingRecordsNeedTheProductKeyAndWiderOthers() {
		assertThat(ReferenceMatcher.decidingRecords("X1605VAP", Map.of("v", "X1605V", "vap", "X1605VAP")))
				.containsExactly("vap");
		assertThat(ReferenceMatcher.decidingRecords("X1605V", Map.of("v", "X1605V", "vap", "X1605VAP"))).isEmpty();
		assertThat(ReferenceMatcher.decidingRecords("X1605VA", Map.of("v", "X1605V", "vap", "X1605VAP"))).isEmpty();
		assertThat(ReferenceMatcher.decidingRecords(null, Map.of("v", "X1605V"))).isEmpty();
		// Two rows with the key of the product: both decide, their values may still differ
		assertThat(ReferenceMatcher.decidingRecords("HP ELITEBOOK 840 G11", Map.of("a", "HP ELITEBOOK 840 G11", "b",
				"HP ELITEBOOK 840 G11"))).containsExactlyInAnyOrder("a", "b");
	}

	/** CTO, GOU-3860: a variant the key does not read is read beside it, or nothing is linked. */
	@Test
	void aSingleRecordOfAnotherVariantWritesNothing() {
		FamilyPopulation population = population(laptop(1, "LENOVO", null, "Lenovo ThinkPad L13 Gen 6 Core Ultra 5"),
				laptop(2, "HP", null, "HP EliteBook 8 G1i 14\" Core Ultra 5 16 Go"),
				laptop(3, "HP", null, "HP EliteBook 8 G1i Notebook AI Core Ultra 5"),
				laptop(4, "HP", null, "HP EliteBook 8 G1i 16 pouces Core Ultra 7"));

		FamilyValues<Double> result = matcher.matchFamilies(
				List.of(new FamilyRecord<>("21RB", record("Lenovo", "ThinkPad L13 Gen 6 AMD"), 15.2),
						new FamilyRecord<>("HSN-I62C-6", record("HP", "HP EliteBook 8 G1i 16 inch Notebook AI PC"),
								18.9)),
				population);

		assertThat(result.values()).containsOnly(entry(4L, 18.9));
		assertThat(result.conflicts()).isEmpty();
	}

	/**
	 * Same name, several processors: each side states its processor, in its titles or in the processor column given
	 * beside the registry names (ENERGY STAR leaves "AMD" out of 25 AMD ThinkPads out of 31), or nothing is linked.
	 */
	@Test
	void theProcessorOfAThinkPadChoosesItsRecord() {
		FamilyPopulation population = population(
				laptop(1, "Lenovo", null, "Lenovo ThinkPad P14s Gen 6 21QL Ryzen 7 PRO 8840HS"),
				laptop(2, "Lenovo", "21QT0001FR", "ThinkPad P14s Gen 6 Core Ultra 7 255H"),
				laptop(3, "Lenovo", null, "Lenovo ThinkPad P14s Gen 6 21QL 14 WUXGA 32 Go"),
				laptop(4, "Lenovo", null, "ThinkPad T14s Gen 6 X Elite X1E-78-100"),
				laptop(5, "Lenovo", null, "ThinkPad T14s Gen 6 Core Ultra 5 125U"),
				laptop(6, "Lenovo", null, "ThinkPad L14 Gen 5 16 Go"),
				laptop(7, "Lenovo", null, "ThinkPad E14 Gen 7 Core i5-1335U"),
				laptop(8, "Lenovo", null, "ThinkPad E14 Gen 7 16 Go"));

		FamilyValues<Double> result = matcher.matchFamilies(List.of(
				new FamilyRecord<>("21QT", record("Lenovo", "ThinkPad P14s Gen 6", "Intel"), 21.0),
				new FamilyRecord<>("21QL", record("Lenovo", "ThinkPad P14s Gen 6 AMD", "AMD"), 17.5),
				new FamilyRecord<>("21QX", record("Lenovo", "ThinkPad T14s Gen 6", "Intel"), 12.0),
				new FamilyRecord<>("21N1", record("Lenovo", "ThinkPad T14s Gen 6", "Qualcomm"), 9.5),
				new FamilyRecord<>("21L1", record("Lenovo", "ThinkPad L14 Gen 5", "Intel"), 16.0),
				// No processor column: the name alone does not tell Intel
				new FamilyRecord<>("21SX", record("Lenovo", "ThinkPad E14 Gen 7"), 14.0)), population);

		assertThat(result.values()).containsOnly(entry(1L, 17.5), entry(2L, 21.0), entry(4L, 9.5), entry(5L, 12.0));
		assertThat(result.conflicts()).isEmpty();
	}

	/** A ZBook names its AMD "G11 A" in the registry, "AMD Ryzen" in titles. */
	@Test
	void theAmdOfAZBookIsReadInItsMarkAndInTitles() {
		FamilyPopulation population = population(laptop(1, "HP", null, "HP ZBook Power 16 G11 AMD Ryzen 7 8845HS"),
				laptop(2, "HP", null, "HP ZBook Power 16 G11 Core Ultra 7 155H"),
				laptop(3, "HP", null, "HP ZBook Power 16 G11 32 Go"));

		FamilyValues<Double> result = matcher.matchFamilies(List.of(
				new FamilyRecord<>("Q40C", record("HP", "HP ZBook Power 16 inch G11 (ENERGY STAR)", "Intel"), 30.0),
				new FamilyRecord<>("Q41C", record("HP", "HP ZBook Power 16 inch G11 A (ENERGY STAR)"), 25.0)),
				population);

		assertThat(result.values()).containsOnly(entry(1L, 25.0), entry(2L, 30.0));
		assertThat(result.conflicts()).isEmpty();
	}

	/** ENERGY STAR writes the Dell regulatory model in model_name and the commercial name in model_number. */
	@Test
	void theRecordKeyIsReadFromAllItsModelValues() {
		FamilyPopulation population = population(laptop(1, "DELL", null, "Dell 14S DS14260 Core Ultra 5 16 Go"));

		assertThat(gtins(matcher.matchFamily(record("DELL", "P206G", "Dell 14S DS14260"), population)))
				.containsExactly(1L);
		assertThat(matcher.matchFamily(record("DELL", "P206G"), population).status())
				.isEqualTo(ReferenceMatchStatus.NO_MATCH);
		assertThat(matcher.matchFamily(record("ASUS", "M3607H", "M3607K"), population).status())
				.isEqualTo(ReferenceMatchStatus.AMBIGUOUS);
	}

	/** GOU-3861: the key of one product, or why it has none, as the population reads it. */
	@Test
	void productFamilyGivesTheKeyOrTheOutcomeOfOneProduct() {
		Product noBrand = new Product(3L);
		noBrand.setOfferNames(Set.of("Ordinateur portable 15 pouces"));

		ProductFamily keyed = matcher.productFamily(laptop(1, "ASUS", null, "ASUS Vivobook 16 X1605VA"), BRANDS);
		ProductFamily apple = matcher.productFamily(laptop(2, "Apple", null, "Apple MacBook Pro 14 M3"), BRANDS);

		assertThat(keyed.resolution().brand()).isEqualTo("ASUS");
		assertThat(keyed.entry().family()).isEqualTo("X1605VA");
		assertThat(apple.resolution().outcome()).isEqualTo(Outcome.APPLE);
		assertThat(apple.entry()).isNull();
		assertThat(matcher.productFamily(noBrand, BRANDS)).isEqualTo(new ProductFamily(null, null));
	}

	/**
	 * GOU-4170: the two TCO Certified records of the ExpertBook B1 name its series "(B1503)" beside their codes; each
	 * links the products of its codes only, not the other code of the series.
	 */
	@Test
	void aSeriesNamedBesideTheCodesOfARecordLinksTheseCodesOnly() {
		Product cva = laptop(4711636570213L, "ASUS", "B1503CVA", "ASUS ExpertBook B1 B1503CVA-S70388X");
		Product cta = laptop(2, "ASUS", "B1503CTA", "ASUS ExpertBook B1 B1503CTA-S70123X");
		Product series = laptop(3, "ASUS", null, "ASUS ExpertBook B1 B1503C");
		FamilyPopulation population = population(cva, cta, series);

		FamilyMatch ctaRecord = matcher.matchFamily(record("ASUS", "ASUS ExpertBook B1 (B1503)", "B1503CTA", "P1503CTA"),
				population);
		FamilyMatch cvaRecord = matcher.matchFamily(record("ASUS", "ASUS ExpertBook B1 (B1503)", "B1503CVA"), population);

		assertThat(ctaRecord.family()).isEqualTo("B1503");
		assertThat(ctaRecord.products()).containsExactlyInAnyOrder(cta, series);
		assertThat(cvaRecord.products()).containsExactlyInAnyOrder(cva, series);
	}

	/** GOU-4170: the "Elite x360 1040 G9" and the "ThinkBook 14 G4 IAP" do not link the EliteBook nor the G4+. */
	@Test
	void theX360AndThePlusAreOtherModels() {
		Product eliteBook = laptop(8785340304958L, "HP", null, "HP EliteBook 1040 G9 Core i7 16 Go");
		Product x360 = laptop(2, "HP", null, "HP Elite x360 1040 G9 2-in-1 i5");
		Product g4Plus = laptop(196379784679L, "LENOVO", "21CX000FPG", "Lenovo ThinkBook 14 G4+ IAP 21CX000FPG");
		Product g4 = laptop(4, "LENOVO", null, "Lenovo ThinkBook 14 G4 IAP 21DH00AFFR");
		FamilyPopulation population = population(eliteBook, x360, g4Plus, g4);

		assertThat(matcher.matchFamily(record("HP", "HSN-I45C", "HP Elite x360 1040 G9 2-in-1"), population).products())
				.containsExactly(x360);
		assertThat(matcher.matchFamily(record("Lenovo", "21DH", "ThinkBook 14 G4 IAP"), population).products())
				.containsExactly(g4);
	}

	/** GOU-3861: the coverage report reads the match of each record with a value, in order. */
	@Test
	void theObserverSeesEachRecordWithAValueAndItsMatch() {
		List<String> seen = new ArrayList<>();

		matcher.matchFamilies(List.of(new FamilyRecord<>("v", record("ASUS", "X1605V"), 13.4),
				new FamilyRecord<>("none", record("ASUS", "X1605VAP"), null),
				new FamilyRecord<>("ambiguous", record("ASUS", "M3607H", "M3607K"), 14.7),
				new FamilyRecord<>("other", record("ASUS", "M1605Y"), 20.1)),
				population(laptop(1, "ASUS", null, "ASUS Vivobook 16 X1605VA")),
				(record, match) -> seen.add(record.id() + " " + match.status()));

		assertThat(seen).containsExactly("v MATCHED_FAMILY", "ambiguous AMBIGUOUS", "other NO_MATCH");
	}

	private FamilyPopulation population(Product... products) {
		return matcher.familyPopulation(List.of(products), BRANDS);
	}

	private static ReferenceMatchRequest record(String brand, String... models) {
		return new ReferenceMatchRequest(Set.of(), brand, Set.of(models), null);
	}

	private static List<Long> gtins(FamilyMatch match) {
		return match.products().stream().map(Product::getId).toList();
	}

	private static Product laptop(long gtin, String brand, String model, String title) {
		Product product = new Product(gtin);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		if (model != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		}
		product.setOfferNames(Set.of(title));
		return product;
	}
}
