package org.open4goods.model.product;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.model.product.SourceAttribution.Scope;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * GOU-3859 (P0-12): the scope of a {@link SourceAttribution}. The fixture is a product document as written before the
 * field existed.
 */
class SourceAttributionTest {

	private static final JsonMapper MAPPER = JsonMapper.builder().build();

	private static final String FIXTURE = "/product/source-attributions-before-scope.json";

	@Test
	void anAttributionWrittenBeforeTheScopeReadsSkuWithItsValuesUnchanged() throws IOException {
		Product read = MAPPER.readValue(fixture(), Product.class);

		assertEquals(Map.of(
				"fr-indice-durabilite", new SourceAttribution("3600000000001",
						"https://www.data.gouv.fr/fr/datasets/indice-de-durabilite/", 1_764_460_800_000L,
						1_764_547_200_000L, "c0ffee"),
				"fr-indice-reparabilite", new SourceAttribution("42", null, null, 1_764_547_200_000L, "beef")),
				read.getSourceAttributions());
		read.getSourceAttributions().values().forEach(attribution -> assertEquals(Scope.SKU, attribution.scope()));
	}

	@Test
	void rewritingAnAttributionWrittenBeforeTheScopeOnlyAddsTheSkuScope() throws IOException {
		JsonNode before = MAPPER.readTree(fixture()).get("sourceAttributions");
		Product read = MAPPER.readValue(fixture(), Product.class);

		JsonNode after = MAPPER.valueToTree(read.getSourceAttributions());

		assertEquals(before.propertyNames(), after.propertyNames());
		for (String source : before.propertyNames()) {
			ObjectNode rewritten = ((ObjectNode) after.get(source)).deepCopy();
			assertEquals("SKU", rewritten.remove("scope").asString());
			assertEquals(before.get(source), rewritten);
		}
	}

	@Test
	void aFamilyAttributionRoundTrips() {
		SourceAttribution family = new SourceAttribution("EPEAT-1234", null, null, 1_764_547_200_000L, "f00d",
				Scope.FAMILY);

		String json = MAPPER.writeValueAsString(family);

		assertTrue(json.contains("\"scope\":\"FAMILY\""), json);
		assertEquals(family, MAPPER.readValue(json, SourceAttribution.class));
	}

	@Test
	void aMissingScopeIsSku() {
		assertEquals(Scope.SKU, new SourceAttribution("42", null, null, 1L, "h", null).scope());
		assertEquals(new SourceAttribution("42", null, null, 1L, "h"),
				new SourceAttribution("42", null, null, 1L, "h", Scope.SKU));
	}

	private static String fixture() throws IOException {
		try (InputStream in = SourceAttributionTest.class.getResourceAsStream(FIXTURE)) {
			return new String(in.readAllBytes(), StandardCharsets.UTF_8);
		}
	}
}
