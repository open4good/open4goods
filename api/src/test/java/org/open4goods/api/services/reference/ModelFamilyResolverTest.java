package org.open4goods.api.services.reference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.reference.ModelFamilyResolver.normalize;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.open4goods.api.services.reference.ModelFamilyResolution.Outcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** {@link ModelFamilyResolver} on the laptop samples of GOU-3273 and GOU-3827 ({@code model-family/README.md}). */
class ModelFamilyResolverTest {

	private static final Logger LOGGER = LoggerFactory.getLogger(ModelFamilyResolverTest.class);

	/**
	 * Records whose title contradicts the measure: the merchant wrote "Latitude E7310 2in1" for a 2020 Latitude 7310
	 * 2-in-1, and the Dell rule keeps the {@code E} written (README), so the key links to nothing rather than to a wrong
	 * family.
	 */
	private static final Set<String> TITLE_CONTRADICTS_MEASURE = Set.of("RANDOM 39");

	private final ModelFamilyResolver resolver = new ModelFamilyResolver();

	/** A sampled record: expected key or category without key, key of the measure, catalogue model then titles. */
	record Sample(String stratum, String n, String category, String brand, String expected, String measured,
			List<String> texts) {

		@Override
		public String toString() {
			return stratum + " " + n + " " + brand + " " + category;
		}
	}

	static List<Sample> samples() throws IOException {
		try (InputStream in = ModelFamilyResolverTest.class.getResourceAsStream("/model-family/laptop-samples.tsv")) {
			return new String(in.readAllBytes(), UTF_8).lines().skip(1).map(line -> line.split("\t", -1))
					.map(f -> new Sample(f[0], f[1], f[3], f[4], f[6], f[7],
							Stream.concat(Stream.of(f[5]), Arrays.stream(f[8].split(" \\|\\| "))).toList()))
					.toList();
		}
	}

	@ParameterizedTest(name = "{0}")
	@MethodSource("samples")
	void sampleGetsItsKeyOrTheOutcomeOfItsCategory(Sample sample) {
		ModelFamilyResolution resolution = resolver.resolve(sample.brand(), sample.texts());

		assertThat(resolution.hasFamily()).isEqualTo("LAPTOP".equals(sample.category()));
		switch (sample.category()) {
		case "LAPTOP" -> {
			assertThat(resolution.family()).isEqualTo(sample.expected());
			// The measured key, read by the same rule as a registry value, is compatible with the key
			String measured = resolver.resolve(sample.brand(), List.of(sample.measured())).family();
			assertThat(ModelFamilyResolver.compatible(measured, resolution.family()))
					.as("%s compatible with %s", measured, resolution.family())
					.isNotEqualTo(TITLE_CONTRADICTS_MEASURE.contains(sample.stratum() + " " + sample.n()));
		}
		case "APPLE" -> assertThat(resolution.outcome()).isEqualTo(Outcome.APPLE);
		case "NO_TITLE" -> assertThat(resolution.outcome()).isEqualTo(Outcome.NO_INPUT);
		case "GENERIC" -> assertThat(resolution.outcome()).isEqualTo(Outcome.UNSUPPORTED_BRAND);
		case "NOT_A_LAPTOP" -> assertThat(resolution.outcome()).isIn(Outcome.UNSUPPORTED_BRAND, Outcome.NO_FAMILY_TOKEN);
		default -> throw new IllegalStateException("Unknown category " + sample.category());
		}
	}

	@Test
	void samplesReachTheCoverageOfTheMeasure() throws IOException {
		Map<String, Long> keyed = samples().stream()
				.filter(sample -> resolver.resolve(sample.brand(), sample.texts()).hasFamily())
				.collect(Collectors.groupingBy(Sample::stratum, Collectors.counting()));
		LOGGER.info("Family keys on the laptop samples, per stratum of 50: {}", keyed);

		assertThat(keyed.get("FR")).isEqualTo(50);
		assertThat(keyed.get("RANDOM")).isGreaterThanOrEqualTo(32);
	}

	@ParameterizedTest(name = "{0} | {1}")
	@CsvSource(delimiter = '|', nullValues = "-", textBlock = """
			ASUS                  | 90NB16T1-M005Z0                                | NO_FAMILY_TOKEN       | -                   | -
			ASUS                  | 90NB0ZR2-M02MM0                                | NO_FAMILY_TOKEN       | -                   | -
			ASUS                  | FA608UMI                                       | FAMILY                | FA608UMI            | -
			ASUS                  | TUF Gaming A16 TUF608UP-RV098W                 | FAMILY                | FA608UP             | -
			ASUSTeK Computer Inc. | ASUS FA608 (Series: FA608UP, FA608UM, FA608UH) | FAMILY                | FA608               | -
			ASUS                  | X1605VAP                                       | FAMILY                | X1605VAP            | -
			HP Inc.               | ' HP EliteBook 840 G6 Notebook PC '            | FAMILY                | ELITEBOOK 840 G6    | -
			HP                    | HP ProBook 4 G1iR 14 inch Notebook PC          | FAMILY                | PROBOOK 4 G1IR      | -
			HP                    | HSN-Q38C-4                                     | REGULATORY_MODEL_ONLY | -                   | HSN-Q38C-4
			Dell Technologies     | MC16250                                        | FAMILY                | MC16250             | -
			Dell                  | P192G                                          | REGULATORY_MODEL_ONLY | -                   | P192G
			Dell                  | Latitude E7440                                 | FAMILY                | LATITUDE E7440      | -
			Dell                  | Latitude 7440                                  | FAMILY                | LATITUDE 7440       | -
			Lenovo                | ThinkBook 16 G8 IRL                            | FAMILY                | THINKBOOK 16 G8 IRL | -
			Apple                 | MacBook Pro 14 (2023)                          | APPLE                 | -                   | -
			MASNIESKI             | PC portable 15 pouces                          | UNSUPPORTED_BRAND     | -                   | -
			ASUS                  | ''                                             | NO_INPUT              | -                   | -
			""")
	void registryValuesAndNegativeCases(String brand, String text, Outcome outcome, String family, String regulatory) {
		ModelFamilyResolution resolution = resolver.resolve(brand, List.of(text));

		assertThat(resolution.outcome()).isEqualTo(outcome);
		assertThat(resolution.family()).isEqualTo(family);
		assertThat(resolution.regulatoryModel()).isEqualTo(regulatory);
	}

	@Test
	void otherGraphicsGiveDistinctKeysAndTextsCitingBothAreAmbiguous() {
		assertThat(resolver.resolve("ASUS", List.of("FA608UMI")).family())
				.isNotEqualTo(resolver.resolve("ASUS", List.of("TUF608UP")).family());
		assertThat(resolver.resolve("ASUS", List.of("FA608UMI", "FA608UP")).outcome()).isEqualTo(Outcome.AMBIGUOUS);
		// One group (FA608U starts both), but its two most cited keys are two graphics
		assertThat(resolver.resolve("ASUS", List.of("FA608U", "FA608UMI", "FA608UMI", "FA608UP", "FA608UP")).outcome())
				.isEqualTo(Outcome.AMBIGUOUS);
		// Compatible most cited keys: the shortest
		assertThat(resolver.resolve("ASUS", List.of("X1605V", "X1605VA", "X1605V", "X1605VA")).family()).isEqualTo("X1605V");
	}

	@ParameterizedTest(name = "{0} ~ {1}: {2}")
	@CsvSource(delimiter = '|', nullValues = "-", textBlock = """
			FA608               | FA608UP             | true
			FA608UP             | FA608               | true
			X1605VA             | X1605VA             | true
			FA608UMI            | FA608UP             | false
			S410                | S4100VA             | false
			THINKPAD T14        | THINKPAD T14 GEN 3  | false
			THINKPAD T14 GEN 3  | THINKPAD T14        | false
			ELITEBOOK 840       | ELITEBOOK 840 G6    | false
			THINKPAD T14        | THINKPAD T14S       | false
			ELITEBOOK 840 G1    | ELITEBOOK 840 G10   | false
			ELITEBOOK 840 G1    | ELITEBOOK 840 G1    | true
			LATITUDE 7440       | LATITUDE E7440      | false
			LATITUDE 7310       | LATITUDE 7310 2IN1  | false
			X1605VA             | -                   | false
			""")
	void compatibleKeysArePrefixesOfACodeOrEqual(String a, String b, boolean compatible) {
		assertThat(ModelFamilyResolver.compatible(a, b)).isEqualTo(compatible);
	}

	@ParameterizedTest
	@CsvSource(delimiter = '|', textBlock = """
			LENOVO | THINKPAD T14 GEN 3        | ThinkPad T14 Gen 3
			LENOVO | THINKPAD X1 CARBON GEN 9  | ThinkPad X1 Carbon Gen 9
			LENOVO | THINKBOOK 14 G4PLUS IAP   | ThinkBook 14 G4+ IAP
			HP     | ELITEBOOK X360 1040 G9    | EliteBook X360 1040 G9
			HP     | ZBOOK POWER 16 G11        | ZBook Power 16 G11
			DELL   | LATITUDE 7310 2IN1        | Latitude 7310 2-in-1
			DELL   | PB14250 2IN1              | PB14250 2-in-1
			LENOVO | IDEAPAD SLIM 5 14IRL8     | IdeaPad Slim 5 14IRL8
			LENOVO | LOQ 15IRX10               | LOQ 15IRX10
			DELL   | XPS 9310                  | XPS 9310
			MSI    | P65 CREATOR 9SD           | P65 Creator 9SD
			ACER   | TMP216 71 G3 TCO          | TMP216 71 G3 TCO
			ASUS   | X1605VA                   | X1605VA
			""")
	void displayNameIsReadableAndGivesTheKeyBack(String brand, String family, String displayed) {
		// GOU-4688: the model of a laptop without reference
		assertThat(ModelFamilyResolver.displayName(family)).isEqualTo(displayed);
		assertThat(normalize(displayed).replace("2 IN 1", "2IN1")).isEqualTo(family);
		assertThat(new ModelFamilyResolver().resolveDeclared(brand, List.of(displayed)).family()).isEqualTo(family);
	}

	/**
	 * Words a key leaves out: processor of a ThinkPad or a ZBook, from titles or a registry column, size of a one-digit
	 * HP series; none for codes. A processor unknown or contradictory is not known.
	 */
	@ParameterizedTest(name = "{0} | {1}")
	@CsvSource(delimiter = '|', nullValues = "-", textBlock = """
			THINKPAD P14S GEN 6 | Lenovo ThinkPad P14s Gen 6 21QL Ryzen 7 PRO 8840HS | AMD        | true
			THINKPAD P14S GEN 6 | ThinkPad P14s Gen 6 Core Ultra 7 255H              | INTEL      | true
			THINKPAD P14S GEN 6 | Lenovo ThinkPad P14s Gen 6 21QL 14 WUXGA 32 Go     | -          | false
			THINKPAD P14S GEN 6 | ThinkPad P14s Gen 6 AMD Ryzen 7 8-core            | AMD        | true
			THINKPAD L14 GEN 5  | ThinkPad L14 Gen 5 Intel Core i5 AMD Radeon        | AMD INTEL  | false
			THINKPAD T14S GEN 6 | ThinkPad T14s Gen 6 Snapdragon                     | SNAPDRAGON | true
			THINKPAD T14S GEN 6 | ThinkPad T14s Gen 6 X Elite X1E-78-100             | SNAPDRAGON | true
			THINKPAD T14S GEN 6 | Lenovo ThinkPad T14s Gen 6 X Plus X1P-42-100      | SNAPDRAGON | true
			THINKPAD E14 GEN 7  | ThinkPad E14 Gen 7 Core i5                         | INTEL      | true
			THINKPAD T14 GEN 6  | Intel                                              | INTEL      | true
			THINKPAD T14 GEN 6  | AMD                                                | AMD        | true
			THINKPAD T14S GEN 7 | Qualcomm                                           | SNAPDRAGON | true
			THINKPAD T14 GEN 4  | Lenovo ThinkPad T14 G4 A+ reconditionné 16 Go      | -          | false
			ZBOOK POWER 16 G11  | HP ZBook Power 16 inch G11 A (ENERGY STAR)         | AMD        | true
			ZBOOK POWER 16 G11  | HP ZBook Power 16 G11 AMD Ryzen 7 8845HS           | AMD        | true
			ZBOOK POWER 16 G11  | HP ZBook Power 16 inch G11 (ENERGY STAR)           | -          | false
			ELITEBOOK 8 G1I     | HP EliteBook 8 G1i 14 inch Notebook AI PC          | 14         | true
			ELITEBOOK 8 G1I     | HP EliteBook 8 G1i 16 Go Core Ultra 5              | -          | true
			ELITEBOOK 8 G1I     | HP EliteBook 8 G1i 16 RAM                          | -          | true
			ELITEBOOK 840 G11   | HP EliteBook 840 14 inch G11 Notebook PC           | -          | true
			ELITEBOOK 845 G9    | HP EliteBook 845 G9 AMD Ryzen 5                    | -          | true
			M1605YA             | ASUS Vivobook 16 M1605YA AMD Ryzen 7               | -          | true
			""")
	void variantsAreTheWordsTheKeyLeavesOut(String family, String text, String variants, boolean processorKnown) {
		Set<String> read = ModelFamilyResolver.variants(family, List.of(text));
		assertThat(read).isEqualTo(variants == null ? Set.of() : Set.of(variants.split(" ")));
		assertThat(ModelFamilyResolver.processorKnown(family, read)).isEqualTo(processorKnown);
	}

	@Test
	void keysOfOtherGenerationsOrModelsStayApart() {
		assertThat(resolver.resolve("HP", List.of("EliteBook 840 G1", "EliteBook 840 G10")).outcome())
				.isEqualTo(Outcome.AMBIGUOUS);
		assertThat(resolver.resolve("Lenovo", List.of("ThinkPad T14", "ThinkPad T14s")).outcome())
				.isEqualTo(Outcome.AMBIGUOUS);
	}

	/** The texts of one product name one model: a key completed word by word gives its votes to the precise key. */
	@ParameterizedTest(name = "{0}: {1}")
	@CsvSource(delimiter = '|', nullValues = "-", textBlock = """
			Lenovo | ThinkBook 16 G8 IRL 21SH - Core 5 ; ThinkBook 16 G8 - 16 pouces | THINKBOOK 16 G8 IRL
			HP     | EliteBook 840 G6 i5-8265U ; HP EliteBook 840 reconditionné     | ELITEBOOK 840 G6
			Lenovo | ThinkPad T14 ; ThinkPad T14 Gen 3                            | THINKPAD T14 GEN 3
			HP     | EliteBook 840 G6 ; EliteBook 840 G8 ; EliteBook 840         | -
			""")
	void aKeyCompletedByAnotherTitleOfTheProductIsNotElected(String brand, String titles, String family) {
		assertThat(resolver.resolve(brand, List.of(titles.split(" ; "))).family()).isEqualTo(family);
	}

	@Test
	void tufReadsFaForAmdAndFxForIntel() {
		assertThat(resolver.resolve("ASUS", List.of("ASUS TUF Gaming F16 TUF608JMR-RV048W")).family()).isEqualTo("FX608JMR");
		assertThat(resolver.resolve("ASUS", List.of("ASUS TUF Gaming F15 TUF506HC-HN002W")).family()).isEqualTo("FX506HC");
		assertThat(ModelFamilyResolver.compatible("FX608JMR", "FA608")).isFalse();
		assertThat(resolver.resolve("ASUS", List.of("ASUS TUF Gaming F16 TUF607 i7")).outcome())
				.isEqualTo(Outcome.NO_FAMILY_TOKEN);
		assertThat(resolver.resolve("ASUS", List.of("FX507ZC4")).family()).isEqualTo("FX507ZC");
	}

	/** A generic product title does not link to the only registry record of one platform (Snapdragon QOY). */
	@Test
	void aTitleWithoutPlatformIsNotCompatibleWithAPlatformRecord() {
		String title = resolver.resolve("Lenovo", List.of("LENOVO - ThinkBook 16 G7 - Ryzen 7 7735HS")).family();

		assertThat(title).isEqualTo("THINKBOOK 16 G7");
		assertThat(ModelFamilyResolver.compatible(title, "THINKBOOK 16 G7 QOY")).isFalse();
	}

	/** Registry names and their variant, generation or platform; no key when a platform is written but not read. */
	@ParameterizedTest(name = "{0} | {1}")
	@CsvSource(delimiter = '|', nullValues = "-", textBlock = """
			# ENERGY STAR laptops (rxdj-2c88, read on 07/12/2026)
			HP     | HP EliteBook 840 14 inch G11 Notebook PC (ENERGY STAR) | ELITEBOOK 840 G11
			HP     | HP EliteBook 630 13.3 inch G11 Notebook PC (ENERGY STAR) | ELITEBOOK 630 G11
			HP     | HP ProBook 445 14 inch G9 Notebook PC ENERGY STAR      | PROBOOK 445 G9
			HP     | HP ZBook Studio 16 inch G11 Mobile Workstation PC      | ZBOOK STUDIO 16 G11
			Lenovo | ThinkPad X1 2-in-1 Gen 9                               | THINKPAD X1 2IN1 GEN 9
			Lenovo | ThinkPad T14s 2-in-1 Gen 1                             | THINKPAD T14S 2IN1 GEN 1
			Lenovo | ThinkPad X13 Detachable Gen 1                          | THINKPAD X13 DETACHABLE GEN 1
			Lenovo | ThinkPad X9-14 Gen 1                                   | THINKPAD X9 14 GEN 1
			Lenovo | ThinkPad X9-15p Gen 1                                  | THINKPAD X9 15P GEN 1
			Lenovo | ThinkBook 14 2-in-1 G5 IAU                             | THINKBOOK 14 2IN1 G5 IAU
			Lenovo | IdeaPad 5 2-in-1 14AHP9                                | IDEAPAD 5 2IN1 14AHP9
			Lenovo | ThinkBook 16 G7 QOY                                    | THINKBOOK 16 G7 QOY
			Lenovo | ThinkBook 14 G9 Q8Y                                    | THINKBOOK 14 G9 Q8Y
			Lenovo | Lenovo V15 G7 Q7X                                      | V15 G7 Q7X
			Lenovo | Lenovo P16v IAX                                        | -
			Dell   | Inspiron 14 7445 2-in-1                                | INSPIRON 7445 2IN1
			Dell   | PB13250 2-in-1                                         | PB13250 2IN1
			Dell   | Dell Pro Rugged 14 PR514260                            | PR514260
			Dell   | Dell Pro Precision 7 16 PW716260                       | PW716260
			Dell   | Dell Pro 7 13 P713265                                  | P713265
			Dell   | Dell 15 D15261                                         | D15261
			# EPEAT Latitudes (measure of GOU-3827)
			Dell   | Latitude 7310 2-in-1                                   | LATITUDE 7310 2IN1
			Dell   | Latitude 5430 Chromebook                               | LATITUDE 5430 CHROMEBOOK
			Dell   | Latitude 5430 Rugged                                   | LATITUDE 5430 RUGGED
			# TCO Certified (certificates.json, read on 14/12/2026): the x360 and the G4+ are other models (GOU-4170)
			HP     | HP Elite x360 1040 G9 2-in-1                           | ELITEBOOK X360 1040 G9
			HP     | HP EliteBook x360 830 G8 Notebook PC                   | ELITEBOOK X360 830 G8
			HP     | HP x360 1040 G9                                        | -
			HP     | HP EliteBook 1040 G9                                   | ELITEBOOK 1040 G9
			Lenovo | ThinkBook 14 G4 IAP                                    | THINKBOOK 14 G4 IAP
			Lenovo | ThinkBook 14 G4+ IAP                                   | THINKBOOK 14 G4PLUS IAP
			Lenovo | ThinkBook 14+ G4 IAP                                   | THINKBOOK 14PLUS G4 IAP
			Lenovo | ThinkPad T14 G4 A+ Intel Core i5                       | THINKPAD T14 GEN 4
			# Offer titles
			Lenovo | ThinkPad X1 Carbon 9th Gen                             | THINKPAD X1 CARBON GEN 9
			Dell   | Pro 14 Plus 2-in-1 PB14250                             | PB14250 2IN1
			""")
	void registryNamesKeepTheirVariantAndGeneration(String brand, String name, String family) {
		assertThat(resolver.resolve(brand, List.of(name)).family()).isEqualTo(family);
	}

	@Test
	void graphicsProcessorAndRadioNamesAreNotAsusCodes() {
		assertThat(resolver.resolve("ASUS", List.of("ASUS Vivobook 16 Intel Arc A370M X1605VA")).family()).isEqualTo("X1605VA");
		assertThat(resolver.resolve("ASUS", List.of("ASUS Chromebook MT8183 Wi-Fi AC9560 CX1500CKA")).family())
				.isEqualTo("CX1500CKA");
	}

	@Test
	void aLongTextGivesAnOutcome() {
		String text = "Lenovo IdeaPad" + " Slim".repeat(5_000) + " 15IRX10";

		assertThat(resolver.resolve("Lenovo", List.of(text)).outcome()).isEqualTo(Outcome.NO_FAMILY_TOKEN);
	}

	@Test
	void eachRuleReadsItsBrandAlone() {
		assertThat(ModelFamilyRules.DELL.family(normalize("Dell E7440 reconditionné"))).contains("LATITUDE E7440");
		assertThat(ModelFamilyRules.DELL.family(normalize("Dell Latitude 7440 i5-1345U"))).contains("LATITUDE 7440");
		assertThat(ModelFamilyRules.LENOVO.family(normalize("Lenovo X230 - i5"))).contains("THINKPAD X230");
		assertThat(ModelFamilyRules.HP.family(normalize("hp 840 g3 - core i5"))).contains("ELITEBOOK 840 G3");
		assertThat(ModelFamilyRules.HP.family(normalize("HP OmniStudio X 32-c1006nf"))).isEmpty();
		assertThat(ModelFamilyRules.ASUS.family(normalize("Zenbook S 16 RK021W"))).isEmpty();
		assertThat(ModelFamilyRules.DELL.recognises(normalize("Acer Swift 3 SF314-71 i5-1240P"))).isFalse();
	}
}
