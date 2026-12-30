package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * ADR 0024: what the loader refuses in {@code attributes/*.yml}, {@code matrices/*.yml} and the vertical YAML. Each
 * case adds one file to the real ones; the service does not start.
 */
class AttributeMatrixLoaderTest {

	private static final String ATTRIBUTES = "classpath*:attributes/*.yml";

	private static final String MATRICES = "classpath*:matrices/*.yml";

	private static final String VERTICALS = "classpath:/verticals/*.yml";

	@Test
	void aCatalogueEntryDeclaringPreferredSourcesIsRefused() {
		assertThatThrownBy(() -> load(ATTRIBUTES, "TEST_RANKED.yml", """
				key: "TEST_RANKED"
				preferredSources: ["eprel"]
				""")).hasMessageContaining("TEST_RANKED.yml").rootCause()
				.hasMessageContaining("declares preferredSources or referentials.icecat");
	}

	@Test
	void aCatalogueEntryDeclaringIcecatFeaturesIsRefused() {
		assertThatThrownBy(() -> load(ATTRIBUTES, "TEST_ICECAT.yml", """
				key: "TEST_ICECAT"
				referentials:
				  icecat:
				    - featureId: 94
				""")).hasMessageContaining("TEST_ICECAT.yml").rootCause()
				.hasMessageContaining("declares preferredSources or referentials.icecat");
	}

	@Test
	void aScaleForAnUnknownVerticalIsRefused() {
		assertThatThrownBy(() -> load(ATTRIBUTES, "TEST_SCALE.yml", """
				key: "TEST_SCALE"
				numericMappingByVertical:
				  air-conditionner:
				    A: 100.0
				""")).isInstanceOf(AttributeMatrixException.class)
				.hasMessageContaining("TEST_SCALE declares numericMappingByVertical for unknown vertical air-conditionner");
	}

	@Test
	void aSourceExcludedInAnUnknownVerticalIsRefused() {
		assertThatThrownBy(() -> load(ATTRIBUTES, "TEST_EXCLUSION.yml", """
				key: "TEST_EXCLUSION"
				excludedSourcesByVertical:
				  smartphone: ["Boulanger"]
				""")).isInstanceOf(AttributeMatrixException.class).hasMessageContaining(
						"TEST_EXCLUSION declares excludedSourcesByVertical for unknown vertical smartphone:");
	}

	@Test
	void aMisspeltMatrixFieldIsRefused() {
		assertThatThrownBy(() -> load(MATRICES, "test_typo.yml", """
				vertical: "test_typo"
				matrixVersion: 1
				status: legacy
				attributes:
				  - key: "WEIGHT"
				    allowedValue: ["1"]
				    sources:
				      - source: "ANY"
				""")).isInstanceOf(AttributeMatrixException.class)
				.hasMessageContaining("Cannot read attribute matrix matrices/test_typo.yml").rootCause()
				.hasMessageContaining("allowedValue");
	}

	@Test
	void aRetiredVerticalFieldIsRefusedWithItsFileName() {
		assertThatThrownBy(() -> load(VERTICALS, "retired.yml", """
				id: "tv"
				icecatTaxonomyId: 1584
				""")).isInstanceOf(AttributeMatrixException.class)
				.hasMessageContaining("[retired.yml] (tv) declares icecatTaxonomyId");
	}

	/** Loads the verticals with one more file for {@code pattern}. */
	private static VerticalsConfigService load(String pattern, String filename, String content) {
		return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new ExtraResourceResolver(Map.of(pattern, yaml(filename, content))));
	}

	private static Resource yaml(String filename, String content) {
		return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8), filename) {
			@Override
			public String getFilename() {
				return filename;
			}
		};
	}

	/** The real resources, plus one per pattern. */
	private static final class ExtraResourceResolver extends PathMatchingResourcePatternResolver {

		private final Map<String, Resource> extras;

		ExtraResourceResolver(Map<String, Resource> extras) {
			this.extras = extras;
		}

		@Override
		public Resource[] getResources(String locationPattern) throws IOException {
			Resource[] found = super.getResources(locationPattern);
			Resource extra = extras.get(locationPattern);
			return extra == null ? found : Stream.concat(Stream.of(found), Stream.of(extra)).toArray(Resource[]::new);
		}
	}
}
