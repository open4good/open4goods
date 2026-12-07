package org.open4goods.api.services.reference;

import static java.nio.charset.StandardCharsets.UTF_8;
import static org.assertj.core.api.Assertions.assertThat;
import static org.open4goods.api.services.reference.ModelFamilyResolver.normalize;

import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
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
			// The measured key, read by the same rule as a registry value, is a prefix of the key or the reverse
			String measured = resolver.resolve(sample.brand(), List.of(sample.measured())).family();
			assertThat(measured.startsWith(resolution.family()) || resolution.family().startsWith(measured))
					.as("%s compatible with %s", measured, resolution.family()).isTrue();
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
	}

	@Test
	void eachRuleReadsItsBrandAlone() {
		assertThat(ModelFamilyRules.DELL.family(normalize("Dell E7440 reconditionné"))).contains("LATITUDE 7440");
		assertThat(ModelFamilyRules.LENOVO.family(normalize("Lenovo X230 - i5"))).contains("THINKPAD X230");
		assertThat(ModelFamilyRules.HP.family(normalize("hp 840 g3 - core i5"))).contains("ELITEBOOK 840 G3");
		assertThat(ModelFamilyRules.HP.family(normalize("HP OmniStudio X 32-c1006nf"))).isEmpty();
		assertThat(ModelFamilyRules.ASUS.family(normalize("Zenbook S 16 RK021W"))).isEmpty();
	}
}
