package org.open4goods.api.services.reference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.entry;
import static org.assertj.core.api.Assertions.tuple;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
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

	/**
	 * GOU-4312: the TCO or ENERGY STAR links of the registry measure of GOU-4297 ({@code mesure-registres}, rows 1, 4, 5,
	 * 6, 11, 12, 17, 20, 28 and 30), on the registry rows read on 17/12/2026 and the titles of the beta catalogue. TCO
	 * lists the codes of a certificate in one value: Samsung and Acer link by each of them. GOU-4326: row 12 (HP
	 * EliteBook 6 G1q, the registry names write "14 inch", the titles write {@code 14"}) and row 17 (OMEN Transcend 14,
	 * key {@code 14 FB}) link too, nine rows in all; row 6 does not: it has as many "ProBook 6 G2i" titles as
	 * "EliteBook 6 G2i" ones (ambiguous key, a data conflict).
	 */
	@Test
	void theRegistryLinksOfTheMeasureAreFound() throws Exception {
		Product[] measured = measured();
		FamilyPopulation population = population(measured);

		FamilyValues<String> tco = matcher.matchFamilies(registry(LaptopRegistry.TCO_CERTIFIED), population);
		FamilyValues<String> energyStar = matcher.matchFamilies(registry(LaptopRegistry.ENERGY_STAR), population);

		assertThat(tco.conflicts()).isEmpty();
		assertThat(energyStar.conflicts()).isEmpty();
		assertThat(tco.values()).containsOnly(entry(4711474754042L, "G9"), entry(8806099119676L, "G10"),
				entry(8806099145699L, "G10"), entry(8806099118747L, "G10"), entry(8806094936988L, "G9"),
				entry(199251854040L, "G10"));
		assertThat(energyStar.values()).containsOnly(entry(8806099119676L, "9.2"), entry(8806099145699L, "11.4"),
				entry(4711474440235L, "13.5"), entry(199272181576L, "11.0"), entry(199251854040L, "18.1"),
				entry(198415893567L, "18.5"));
		assertThat(tco.values()).doesNotContainKey(881767069086L);
		assertThat(Stream.of(measured[3], measured[5], measured[6])
				.map(product -> matcher.productFamily(product, BRANDS).resolution()))
				.extracting(ModelFamilyResolution::outcome, ModelFamilyResolution::family)
				.containsExactly(tuple(Outcome.AMBIGUOUS, null), tuple(Outcome.FAMILY, "ELITEBOOK 6 G1Q"),
						tuple(Outcome.FAMILY, "14 FB"));
	}

	/**
	 * GOU-4312: neighbour families link nothing. The other codes of a TCO list ({@code NP760XJG} beside
	 * {@code NP764BJG}) are other models for ENERGY STAR; the Book3 Pro 16 ({@code NP960XFG}) and the Book3 Ultra
	 * ({@code NP960XFH}) each take their own certificate; the Galaxy Book6 {@code NP744VJK} is on its own certificate,
	 * not on the Book6 14 one of {@code NP744BJG}; {@code TMP614-51T} is neither {@code TMP614-51} nor
	 * {@code TMP614-55T}; a TravelMate without its TCO edition does not take the certificate of the TCO edition.
	 */
	@Test
	void neighbourFamiliesOfSamsungAndAcerLinkNothing() throws Exception {
		Product[] measured = measured();
		Product travelMateP6 = laptop(4711121388903L, "ACER", "TRAVELMATE P6 TMP614",
				"Acer TravelMate P6 TMP614-51T-G2-53V4", "TMP614-51T-G2-53V4");
		Product travelMate51 = laptop(1, "ACER", null, "Acer TravelMate P6 TMP614-51-G2");
		Product book3Pro = laptop(2, "SAMSUNG", "NP960XFG-KA1FR", "Samsung Galaxy Book3 Pro 16 NP960XFG-KA1FR");
		Product book6Vjk = laptop(3, "SAMSUNG", "NP744VJK-KG1FR", "Samsung Galaxy Book6 14 NP744VJK-KG1FR");
		Product nonTco = laptop(4, "ACER", "TMP216-71-G3-58PE", "Acer TravelMate P2 TMP216-71-G3-58PE");
		FamilyPopulation population = population(travelMateP6, travelMate51, book3Pro, book6Vjk, nonTco, measured[1],
				measured[8], measured[9]);
		Map<String, List<Long>> links = new HashMap<>();

		matcher.matchFamilies(registry(LaptopRegistry.TCO_CERTIFIED), population,
				(record, match) -> links.put(record.id(), gtins(match)));
		FamilyValues<String> energyStar = matcher.matchFamilies(registry(LaptopRegistry.ENERGY_STAR), population,
				(record, match) -> links.put(record.id(), gtins(match)));

		assertThat(links).containsOnly(entry("N924020395", List.of()), entry("N1026040300", List.of(8806099119676L)),
				entry("N1026050322", List.of()), entry("N1026020228", List.of()), entry("N1025030096", List.of()),
				entry("N1025050152", List.of()), entry("N1026040302", List.of(8806099118747L)),
				entry("N923060333", List.of(8806094936988L)), entry("N923020216", List.of(2L)),
				entry("N1026060382", List.of(3L)), entry("4529290", List.of(8806099119676L)), entry("4517255", List.of()),
				entry("4511279", List.of()), entry("4497516", List.of()), entry("4480883", List.of()),
				entry("4005529", List.of()), entry("4613114", List.of()), entry("4497639", List.of()),
				entry("4519406", List.of()));
		assertThat(energyStar.values()).containsOnly(entry(8806099119676L, "9.2"));
		assertThat(matcher.productFamily(travelMateP6, BRANDS).entry().family()).isEqualTo("TMP614 51T G2");
		assertThat(matcher.matchFamily(record("Acer", "TMP614-55"), population).products()).isEmpty();
	}

	/**
	 * GOU-4312: Samsung and Acer TCO certificates carry no brand, their sales names start with a series
	 * ({@code Galaxy Book6 - 16}, {@code TravelMate P2 16}); a listed value links by each model, other rules keep
	 * their first code.
	 */
	@Test
	void listedModelsAreReadForSamsungAndAcerOnly() {
		ModelFamilyResolver resolver = new ModelFamilyResolver();

		assertThat(resolver.resolve("Galaxy", List.of("Galaxy Book6 - 16", "NP760XJG, NP764BJG")).brand())
				.isEqualTo("SAMSUNG");
		assertThat(resolver.resolve("TravelMate", List.of("TravelMate P2 16", "N24Q6, TMP216-71-G3-TCO")))
				.extracting(ModelFamilyResolution::brand, ModelFamilyResolution::family, ModelFamilyResolution::regulatoryModel)
				.containsExactly("ACER", "TMP216 71 G3 TCO", "N24Q6");
		assertThat(resolver.listedModels("SAMSUNG", List.of("Galaxy Book6 - 16", "NP760XJG, NP764BJG")))
				.containsExactly("Galaxy Book6 - 16", "NP760XJG", "NP764BJG");
		assertThat(resolver.listedModels("SAMSUNG", List.of("NP764BJG", "Intel"))).isEmpty();
		assertThat(resolver.listedModels("ASUS", List.of("CX3402CB, CB3402CB"))).isEmpty();
		assertThat(resolver.listedModels(null, List.of("NP760XJG, NP764BJG"))).isEmpty();
	}

	/**
	 * GOU-4326: a registry size ("EliteBook 6 G1q 14 inch") links the product whose titles write that size elsewhere
	 * ({@code 14"}), never a product that writes none, another size, or several; the size is never deduced.
	 */
	@Test
	void aRegistrySizeLinksTheProductsThatWriteItElsewhere() {
		Product written = laptop(1, "HP", null, "HP EliteBook 6 G1q Notebook Next Gen AI - 14\" Snapdragon X 16 Go");
		Product none = laptop(2, "HP", null, "HP EliteBook 6 G1q Notebook Next Gen AI Snapdragon X 16 Go");
		Product other = laptop(3, "HP", null, "HP EliteBook 6 G1q Notebook Next Gen AI - 16\" Snapdragon X");
		Product both = laptop(4, "HP", null, "HP EliteBook 6 G1q 14\" Snapdragon", "HP EliteBook 6 G1q 16 pouces");
		Product memory = laptop(5, "HP", null, "HP EliteBook 6 G1q Snapdragon X 16 Go RAM");
		Product afterGeneration = laptop(6, "HP", null, "HP EliteBook 6 G1q 14 inch Snapdragon");
		FamilyPopulation population = population(written, none, other, both, memory, afterGeneration);

		assertThat(gtins(matcher.matchFamily(record("HP", "HP EliteBook 6 G1q 14 inch Notebook Next Gen AI PC"),
				population))).containsExactlyInAnyOrder(1L, 6L);
		assertThat(gtins(matcher.matchFamily(record("HP", "HP EliteBook 6 G1q 16 inch Notebook Next Gen AI PC"),
				population))).containsExactly(3L);
		// A record without size keeps linking the products that write none, as before
		assertThat(gtins(matcher.matchFamily(record("HP", "HP EliteBook 6 G1q Notebook Next Gen AI PC"), population)))
				.containsExactlyInAnyOrder(1L, 2L, 3L, 5L);
	}

	/**
	 * GOU-4326: a product that a size-less record and the record of the size it writes both link takes the value of
	 * the record of its size; a product that writes no size keeps the size-less record only, as on main.
	 */
	@Test
	void theRecordOfTheWrittenSizeDecidesOverTheSizeLessOne() {
		FamilyPopulation population = population(laptop(1, "HP", null, "HP EliteBook 6 G1q Next Gen AI - 14\" Snapdragon"),
				laptop(2, "HP", null, "HP EliteBook 6 G1q Next Gen AI Snapdragon"),
				laptop(3, "HP", null, "HP EliteBook 8 G1i Core Ultra 5 - 16\" 16 Go"),
				laptop(4, "HP", null, "HP EliteBook 8 G1i Core Ultra 5 16 Go"));

		FamilyValues<Double> result = matcher.matchFamilies(List.of(
				new FamilyRecord<>("g1q", record("HP", "HP EliteBook 6 G1q Notebook"), 17.0),
				new FamilyRecord<>("g1q14", record("HP", "HP EliteBook 6 G1q 14 inch Notebook"), 18.1),
				new FamilyRecord<>("g1i", record("HP", "HP EliteBook 8 G1i Notebook"), 12.0),
				new FamilyRecord<>("g1i16", record("HP", "HP EliteBook 8 G1i 16 inch Notebook"), 15.0)), population);

		assertThat(result.values()).containsOnly(entry(1L, 18.1), entry(2L, 17.0), entry(3L, 15.0), entry(4L, 12.0));
		assertThat(result.conflicts()).isEmpty();
	}

	/** GOU-4326: records of the written size that contradict each other decide nothing; the size-less one stays. */
	@Test
	void contradictingRecordsOfTheWrittenSizeLeaveTheSizeLessRecord() {
		FamilyPopulation population = population(
				laptop(1, "HP", null, "HP EliteBook 6 G1q Next Gen AI - 14\" Snapdragon"));

		FamilyValues<Double> result = matcher.matchFamilies(List.of(
				new FamilyRecord<>("a", record("HP", "HP EliteBook 6 G1q Notebook"), 17.0),
				new FamilyRecord<>("b", record("HP", "HP EliteBook 6 G1q 14 inch Notebook"), 18.1),
				new FamilyRecord<>("c", record("HP", "HP EliteBook 6 G1q 14 inch Notebook PC"), 19.0)), population);

		assertThat(result.values()).containsOnly(entry(1L, 17.0));
		assertThat(result.conflicts()).isEmpty();
	}

	/** GOU-4326: accessories (plural, backpack, privacy filter...) tell no size; a trailing .0 is no decimal. */
	@Test
	void accessoryTitlesAndTrailingZeroDecimals() {
		assertThat(ModelFamilyResolver.writtenScreenSizes(List.of("HP Prelude Backpack 14\" + HP EliteBook 8 G1i")))
				.isEmpty();
		assertThat(ModelFamilyResolver.writtenScreenSizes(List.of("Filtre de confidentialite 14\" pour HP EliteBook 8 G1i")))
				.isEmpty();
		assertThat(ModelFamilyResolver.writtenScreenSizes(List.of("2 housses 14\"", "Sacs \u00e0 dos 14\"",
				"Privacy filter 14\"", "Protège-écran 14\"", "Screen protector 14\""))).isEmpty();
		assertThat(ModelFamilyResolver.writtenScreenSizes(List.of("HP EliteBook 8 G1i 14\" Core Ultra 5 16 Go")))
				.containsExactly("14");
		assertThat(ModelFamilyResolver.writtenScreenSizes(List.of("PC 16.0\"", "PC 14,0 pouces", "PC 14\"")))
				.containsExactlyInAnyOrder("14", "16");
		assertThat(ModelFamilyResolver.writtenScreenSizes(List.of("PC 14\"", "PC 14.0\""))).containsExactly("14");
	}

	/**
	 * GOU-4326: a size is read exactly (14.5" is not 14) and not in the title of an accessory: "Sacoche HP Prelude
	 * 14\"" does not tell the size of the laptop.
	 */
	@Test
	void anAccessoryOrADifferentDecimalSizeIsNotASizeOfTheLaptop() {
		FamilyPopulation population = population(
				laptop(1, "HP", null, "HP EliteBook 8 G1i Core Ultra 5 16 Go",
						"HP EliteBook 8 G1i + Sacoche HP Prelude 14\""),
				laptop(2, "HP", null, "HP EliteBook 8 G1i Core Ultra 5 - 14.5\""),
				laptop(3, "HP", null, "HP EliteBook 8 G1i Core Ultra 5 - 14\" Housse"));

		FamilyValues<Double> result = matcher.matchFamilies(
				List.of(new FamilyRecord<>("14", record("HP", "HP EliteBook 8 G1i 14 inch Notebook"), 15.6),
						new FamilyRecord<>("16", record("HP", "HP EliteBook 8 G1i 16 inch Notebook"), 19.8)),
				population);

		assertThat(result.values()).isEmpty();
		assertThat(ModelFamilyResolver.writtenScreenSizes(List.of("PC 13,3\" i5", "PC 14 pouces", "14p", "Sac 15\"")))
				.containsExactlyInAnyOrder("13.3", "14");
	}

	/**
	 * GOU-4326: two sizes in the registry for one generation link each the product that writes its size, a product
	 * without size none of them. The 14 and 16 inch products of the existing HP tests keep their links.
	 */
	@Test
	void twoRegistrySizesOfOneGenerationDoNotLinkAProductWithoutSize() {
		FamilyPopulation population = population(laptop(1, "HP", null, "HP EliteBook 6 G1q - 14\" Snapdragon X"),
				laptop(2, "HP", null, "HP EliteBook 6 G1q - 16\" Snapdragon X"),
				laptop(3, "HP", null, "HP EliteBook 6 G1q Snapdragon X"));

		FamilyValues<Double> result = matcher.matchFamilies(
				List.of(new FamilyRecord<>("14", record("HP", "HP EliteBook 6 G1q 14 inch Notebook"), 18.1),
						new FamilyRecord<>("16", record("HP", "HP EliteBook 6 G1q 16 inch Notebook"), 20.2)),
				population);

		assertThat(result.values()).containsOnly(entry(1L, 18.1), entry(2L, 20.2));
		assertThat(result.conflicts()).isEmpty();
	}

	/**
	 * GOU-4326: the OMEN Transcend 14 ({@code 14-fb0162nf}, ENERGY STAR model number {@code 14t-fb}) links by its
	 * platform name {@code 14 FB}; other platforms, other OMEN sizes and bare units do not.
	 */
	@Test
	void theOmenTranscendLinksByItsPlatformNameOnly() {
		ModelFamilyResolver resolver = new ModelFamilyResolver();
		Product omen = laptop(198415893567L, "HP", "A94XBEA#ABF",
				"PC Gamer HP OMEN Transcend 14-fb0162nf - 14\" OLED 120 Hz - Core Ultra 7 155H - GeForce RTX 4060",
				"HP OMEN 14-fb0162nf", "OMEN 14-fb0162nf");
		Product omen16 = laptop(2, "HP", null, "HP OMEN 16-wf0000nf RTX 4070", "OMEN 16-wf0000nf");
		Product victus = laptop(3, "HP", null, "HP Victus 15-fb0000nf RTX 3050");
		FamilyPopulation population = population(omen, omen16, victus);

		assertThat(gtins(matcher.matchFamily(record("HP", "OMEN Transcend 14 Gaming Laptop ENERGY STAR", "14t-fb"),
				population))).containsExactly(198415893567L);
		// Every other platform keeps the behaviour of main: no key, no link
		assertThat(gtins(matcher.matchFamily(record("HP", "OMEN 16 Gaming Laptop", "16-wf"), population))).isEmpty();
		assertThat(matcher.productFamily(omen16, BRANDS).entry()).isNull();
		assertThat(matcher.productFamily(victus, BRANDS).entry()).isNull();
		assertThat(gtins(matcher.matchFamily(record("HP", "OMEN Transcend 14 Gaming Laptop", "14t-fc"), population)))
				.isEmpty();
		assertThat(gtins(matcher.matchFamily(record("HP", "HP Pavilion 14 Laptop", "14-ep"), population))).isEmpty();
		assertThat(resolver.resolveDeclared("HP", List.of("14t-fb")).family()).isEqualTo("14 FB");
		assertThat(resolver.resolveDeclared("HP", List.of("OMEN 14-fb0162nf")).family()).isEqualTo("14 FB");
		assertThat(resolver.resolveDeclared("HP", List.of("HP OMEN 16 Go RAM 1 To SSD")).family()).isNull();
		// The 2025 wave is another platform (ENERGY STAR 14-ga): a 14-fb1xxx would take the 2024 value
		assertThat(resolver.resolveDeclared("HP", List.of("OMEN Transcend 14-fb1023nf")).family()).isNull();
		assertThat(matcher.productFamily(laptop(7, "HP", null, "HP OMEN Transcend 14-fb1023nf"), BRANDS).entry())
				.isNull();
		for (String text : List.of("16 GB", "14 HD", "15 IN", "16 MO", "13 TH", "14 FC", "16 WF")) {
			assertThat(resolver.resolveDeclared("HP", List.of(text)).family()).as(text).isNull();
		}
		assertThat(resolver.resolveDeclared("HP", List.of("14 HD", "HP EliteBook 840 G6")))
				.extracting(ModelFamilyResolution::outcome, ModelFamilyResolution::family)
				.containsExactly(Outcome.FAMILY, "ELITEBOOK 840 G6");
		assertThat(resolver.resolveDeclared("HP", List.of("HP 14 FB laptop")).family()).isNull();
	}

	/**
	 * GOU-4326, row 6 of the measure: "ProBook 6 G2i" and "EliteBook 6 G2i" titles in equal number are a data
	 * conflict, the key stays {@code AMBIGUOUS} and no record links the product, with or without a size in the titles.
	 */
	@Test
	void aProductWithAsManyProBookAsEliteBookTitlesStaysAmbiguous() throws Exception {
		Product row6 = measured()[3];

		ModelFamilyResolution resolution = matcher.productFamily(row6, BRANDS).resolution();
		FamilyValues<String> tco = matcher.matchFamilies(registry(LaptopRegistry.TCO_CERTIFIED), population(row6));

		assertThat(resolution.outcome()).isEqualTo(Outcome.AMBIGUOUS);
		assertThat(resolution.family()).isNull();
		assertThat(tco.values()).doesNotContainKey(881767069086L);
		assertThat(tco.conflicts()).isEmpty();
	}

	/** The records of a registry fixture of GOU-4312, read as the coverage report reads them. */
	private static List<FamilyRecord<String>> registry(LaptopRegistry registry) throws Exception {
		String file = registry == LaptopRegistry.TCO_CERTIFIED ? "gou-4312-tco.json" : "gou-4312-energy-star.json";
		return registry.read(Path.of(ReferenceMatcherFamilyTest.class.getResource("/model-family/" + file).toURI()))
				.records();
	}

	/**
	 * The 10 laptops of the measure with a TCO or ENERGY STAR link, in the order of its rows: brand, model and titles
	 * of the beta catalogue (17/12/2026), part of the titles.
	 */
	private static Product[] measured() {
		return new Product[] {
			laptop(4711474754042L, "ACER", "TMP216-71-G3-TCO-58PE", "TMP216-71-G3-TCO-58PE",
					"Acer TravelMate P2 TMP216-71-G3-TCO-58PE",
					"Ordinateur portable Acer TravelMate P2 TMP216-71-G3-TCO-58PE 16 WUXGA"),
			laptop(8806099119676L, "SAMSUNG", "NP764BJG-KG1FR",
					"Samsung Galaxy Book6 - 16\" Core Ultra 7 16 Go RAM 512 Go SSD Intel Graphics - Gris AZERTY",
					"Samsung Galaxy Book6 NP764BJG-KG1FR laptop",
					"Samsung Galaxy Book6 Entreprise Edition 16\" Anthracite (NP764BJG-KG1FR)"),
			laptop(8806099145699L, "SAMSUNG", "NP960XJG-KG2FR", "Samsung Galaxy Book6 Pro NP960XJGD-EXP",
					"Samsung Galaxy Book6 Pro - 16\" Core Ultra X7 358H 32 Go RAM 1 To SSD Intel Arc B390 - Gris AZERTY"),
			laptop(881767069086L, "HP", "LPDDR5X",
					"EliteBook 6 G2i Notebook AI - AI PC - conception de charnière à 177 degrés - Intel Core 7 - 350",
					"PC portable - HP - ProBook 6 G2i 14 - Intel Core 7 350 - 16 Go LPDDR5X - 512 Go SSD", "HP E0EZ8ET laptop",
					"EliteBook 6 G2i Notebook - AI PC - conception de charnière à 177 degrés - Intel Core 7 - 350",
					"HP ProBook 6 G2i 14 Intel Core 7 350 14p WUXGA 16Go LPDDR5X 512Go SSD"),
			laptop(4711474440235L, "ACER", "NX.JFVEF.00F",
					"Acer Aspire 14 AI A14-52M - 14\" Core Ultra 5 226V 16 Go RAM 512 Go SSD Intel Arc Graphics 130V - Gris AZERTY",
					"Acer Aspire 14 AI A14-52M-59SX", "A14-52M-59SX"),
			laptop(199251854040L, "HP", "AD4K3ET#ABF",
					"HP EliteBook 6 G1q Notebook Next Gen AI - 14\" Snapdragon X X1-26-100 16 Go RAM 512 Go SSD Qualcomm Adreno - Argent AZERTY",
					"HP ELITEBOOK 6 G1 QUALCOMM", "HP EliteBook 6 G1q Next Gen AI PC Wolf Pro Security Edition",
					"Hp Elitebook 6 Elitebook 6 G1q Next Gen Ai Pc Wolf Pro Security Edition 14\" Snapdragon 16 Go Argent 512 Go"),
			laptop(198415893567L, "HP", "A94XBEA#ABF",
					"PC Gamer HP OMEN Transcend 14-fb0162nf - 14\" OLED 120 Hz - Core Ultra 7 155H - GeForce RTX 4060",
					"HP OMEN 14-fb0162nf", "OMEN 14-fb0162nf"),
			laptop(199272181576L, "LENOVO", "21U2002SFR",
					"Lenovo ThinkPad E14 Gen 7 21U2 - 14\" Core Ultra 5 226V 16 Go RAM 512 Go SSD Intel Arc Graphics 130V - Noir AZERTY",
					"Lenovo THINKPAD E14 G7 U5-226V", "Lenovo ThinkPad E14 Gen 7 (21U2002SFR)",
					"Lenovo ThinkPad E14 Gen 7 (Intel) Copilot+ PC"),
			laptop(8806099118747L, "SAMSUNG", "NP744BJG-KG4FR", "Samsung GB6 EE 14 U7 32G 1TB W11P",
					"Samsung Galaxy Book6 Entreprise Edition 14\" Anthracite (NP744BJG-KG4FR)"),
			laptop(8806094936988L, "SAMSUNG", "NP960XFH-XA2FR", "Samsung Galaxy Book3 Ultra NP960XFH-XA2FR laptop",
					"NP960XFH-XA2FR") };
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

	private static Product laptop(long gtin, String brand, String model, String... titles) {
		Product product = new Product(gtin);
		product.getAttributes().addReferentielAttribute(ReferentielKey.BRAND, brand);
		if (model != null) {
			product.getAttributes().addReferentielAttribute(ReferentielKey.MODEL, model);
		}
		product.setOfferNames(Set.of(titles));
		return product;
	}
}
