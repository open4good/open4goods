package org.open4goods.verticals;

import static org.mockito.Mockito.mock;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * Writes the compiled {@code AttributesConfig} of every vertical, and of the default config, to
 * {@code src/test/resources/matrix-equivalence/<id>.json} (GOU-3833). Run once on the code before the ADR 0024
 * migration, so that {@code AttributeMatrixEquivalenceTest} compares the migrated loader with the former one, not
 * two outputs of the new code:
 *
 * <pre>mvn --offline -pl verticals test -Dtest=AttributesConfigSnapshotWriter -Dmatrix.snapshot.write=true</pre>
 */
@EnabledIfSystemProperty(named = "matrix.snapshot.write", matches = "true")
class AttributesConfigSnapshotWriter {

	static final Path SNAPSHOT_DIR = Path.of("src/test/resources/matrix-equivalence");

	@Test
	void writeSnapshots() throws Exception {
		SerialisationService serialisationService = new SerialisationService();
		VerticalsConfigService service = new VerticalsConfigService(serialisationService,
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		ObjectMapper writer = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT)
				.enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS).build();

		Files.createDirectories(SNAPSHOT_DIR);
		List<VerticalConfig> verticals = new ArrayList<>(service.getConfigsWithoutDefault());
		verticals.add(service.getDefaultConfig());
		for (VerticalConfig vertical : verticals) {
			String id = vertical.getId() == null ? "_default" : vertical.getId();
			ObjectNode snapshot = writer.createObjectNode();
			snapshot.put("vertical", id);
			if (vertical.getIcecatTaxonomyId() != null) {
				snapshot.put("icecatTaxonomyId", vertical.getIcecatTaxonomyId());
			}
			JsonNode attributes = serialisationService.getYamlMapper().valueToTree(vertical.getAttributesConfig());
			snapshot.set("attributesConfig", attributes);
			Files.writeString(SNAPSHOT_DIR.resolve(id + ".json"),
					writer.writeValueAsString(writer.treeToValue(snapshot, Object.class)) + "\n");
		}
	}
}
