package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.attribute.SourcableAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

/**
 * ADR 0024, migration point 4 (GOU-3833): for every vertical and for the default config, the {@code AttributesConfig}
 * compiled from the matrix and the catalogue equals the one the former loader built from {@code attributesConfig},
 * key by key: order of the attributes, every field of each attribute (sources, Icecat features, parser, mappings,
 * scoring...), featured values and exclusions, and the Icecat category of the vertical.
 * <p>
 * The former side is the snapshot {@code matrix-equivalence/<id>.json}, written on {@code main} at d7625391e, before
 * the migration, by commit 7a1236ad86 (its writer was removed with the former loader). A {@code preferredSources}
 * left unset there means the default order {@code eprel}, {@code icecat.biz} ({@code SourcableAttribute}), which the
 * legacy matrices write out explicitly.
 */
class AttributeMatrixEquivalenceTest {

	private static final List<String> DEFAULT_PRIORITY = List.of("eprel", "icecat.biz");

	/** Texts by language: the German ones came after the snapshot and change no mechanics (GOU-5198). */
	private static final List<String> TEXTS = List.of("name", "suffix", "unit", "scoreTitle", "scoreDescription",
			"scoreUtility");

	private static final ObjectMapper JSON = JsonMapper.builder().build();

	private static SerialisationService serialisationService;

	private static VerticalsConfigService service;

	@BeforeAll
	static void setUp() {
		serialisationService = new SerialisationService();
		service = new VerticalsConfigService(serialisationService, mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	static Stream<String> snapshotIds() throws IOException {
		Resource[] snapshots = new PathMatchingResourcePatternResolver()
				.getResources("classpath:matrix-equivalence/*.json");
		return Stream.of(snapshots).map(Resource::getFilename).map(name -> name.substring(0, name.length() - 5))
				.sorted();
	}

	/** A snapshot proves a migrated matrix: every legacy one has its snapshot, a governed one has none. */
	@Test
	void everyLoadedLegacyVerticalHasASnapshot() throws IOException {
		assertThat(snapshotIds()).contains(VerticalsConfigService.DEFAULT_MATRIX_ID);
		assertThat(legacyVerticalsWithoutSnapshot(service)).isEmpty();
	}

	@Test
	void aGovernedVerticalIsLoadedWithoutSnapshot() throws IOException {
		VerticalsConfigService withGoverned = new VerticalsConfigService(serialisationService,
				mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
		withGoverned.addConfigPath("classpath:/verticals_governed/*.yml");
		withGoverned.loadConfigs();

		assertThat(withGoverned.getConfigById("test_governed")).isNotNull();
		assertThat(withGoverned.getMatrixStatus("test_governed")).isEqualTo(MatrixStatus.GOVERNED);
		assertThat(snapshotIds()).doesNotContain("test_governed");
		assertThat(legacyVerticalsWithoutSnapshot(withGoverned)).isEmpty();
	}

	private static List<String> legacyVerticalsWithoutSnapshot(VerticalsConfigService verticals) throws IOException {
		Set<String> snapshotIds = new HashSet<>(snapshotIds().toList());
		return verticals.getConfigsWithoutDefault().stream().map(VerticalConfig::getId)
				.filter(id -> verticals.getMatrixStatus(id) == MatrixStatus.LEGACY)
				.filter(id -> !snapshotIds.contains(id)).sorted().toList();
	}

	@ParameterizedTest
	@MethodSource("snapshotIds")
	void compiledAttributesEqualTheFormerOnesKeyByKey(String id) throws IOException {
		JsonNode before;
		try (InputStream inputStream = getClass().getResourceAsStream("/matrix-equivalence/" + id + ".json")) {
			before = JSON.readTree(inputStream);
		}
		VerticalConfig vertical = VerticalsConfigService.DEFAULT_MATRIX_ID.equals(id) ? service.getDefaultConfig()
				: service.getConfigById(id);
		assertThat(vertical).as("vertical %s", id).isNotNull();
		JsonNode after = JSON.readTree(JSON.writeValueAsString(
				serialisationService.getYamlMapper().valueToTree(vertical.getAttributesConfig())));
		JsonNode former = before.path("attributesConfig");

		assertThat(vertical.getIcecatTaxonomyId()).as("icecatTaxonomyId of %s", id)
				.isEqualTo(before.has("icecatTaxonomyId") ? before.get("icecatTaxonomyId").asInt() : null);
		assertThat(strings(after.path("featuredValues"))).as("featuredValues of %s", id)
				.containsExactlyInAnyOrderElementsOf(strings(former.path("featuredValues")));
		assertThat(strings(after.path("exclusions"))).as("exclusions of %s", id)
				.containsExactlyInAnyOrderElementsOf(strings(former.path("exclusions")));

		Map<String, JsonNode> formerByKey = byKey(former.path("configs"));
		Map<String, JsonNode> compiledByKey = byKey(after.path("configs"));
		assertThat(compiledByKey.keySet()).as("attribute order of %s", id)
				.containsExactlyElementsOf(formerByKey.keySet());
		formerByKey.forEach((key, formerConfig) -> assertThat(withEffectiveSources(compiledByKey.get(key)))
				.as("%s of %s", key, id).isEqualTo(withEffectiveSources(formerConfig)));
	}

	/**
	 * ADR 0028, section 6 (GOU-5535): {@code MANUFACTURER} in the nine open matrices changes no elected value of a
	 * product without brand value. For each key, the value elected by the former order and by the compiled one is the
	 * same for every set of the other sources, a vote and a tie of merchants included, and so is the rank of each
	 * source against each other one, which the parsers of the lengths, weights and warranties compare.
	 */
	@ParameterizedTest
	@ValueSource(strings = { "air-conditioner", "dishwasher", "freezer", "oven", "refrigerator", "smartphones", "tv",
			"washing-machine", "wine-cooler" })
	void withoutABrandValueEveryElectionIsUnchanged(String id) throws IOException {
		JsonNode former;
		try (InputStream inputStream = getClass().getResourceAsStream("/matrix-equivalence/" + id + ".json")) {
			former = JSON.readTree(inputStream).path("attributesConfig");
		}
		List<String> sources = List.of("fr-indice-durabilite", "fr-indice-reparabilite", "eprel", "icecat.biz",
				"wikidata.org", "darty.com", "rakuten.com", "amazon.fr");
		byKey(former.path("configs")).forEach((key, formerConfig) -> {
			AttributeConfig compiled = service.getConfigById(id).getAttributesConfig().getAttributeConfigByKey(key);
			List<String> before = strings(withEffectiveSources(formerConfig).get("preferredSources"));
			List<String> after = compiled.getPreferredSources();
			assertThat(compiled.getGovernance().sources()).as("sources of %s", key)
					.contains(SourceClass.of(SourceKind.MANUFACTURER));
			assertThat(after).as("order of %s", key).contains("manufacturer");
			for (int set = 1; set < 1 << sources.size(); set++) {
				// Merchants 5 and 7 agree, so that 5, 6 and 7 vote and 5 and 6 tie
				ProductAttribute attribute = new ProductAttribute();
				for (int i = 0; i < sources.size(); i++) {
					if ((set & 1 << i) != 0) {
						SourcedAttribute value = new SourcedAttribute();
						value.setName(key);
						value.setDataSourcename(sources.get(i));
						value.setValue(String.valueOf(i == 7 ? 5 : i));
						attribute.getSource().add(value);
					}
				}
				assertThat(attribute.bestValue(after)).as("%s of %s among %s", key, id, attribute.getSource())
						.isEqualTo(attribute.bestValue(before));
			}
			for (String one : sources) {
				for (String other : sources) {
					assertThat(Integer.compare(SourcableAttribute.trustedSourcePriority(one, after),
							SourcableAttribute.trustedSourcePriority(other, after))).as("%s and %s for %s", one, other, key)
							.isEqualTo(Integer.compare(SourcableAttribute.trustedSourcePriority(one, before),
									SourcableAttribute.trustedSourcePriority(other, before)));
				}
			}
		});
	}

	/** ADR 0028, section 6: a brand value gives way to EPREL and wins over Icecat and the merchants. */
	@Test
	void aBrandValueRanksBetweenEprelAndIcecat() {
		for (VerticalConfig vertical : service.getConfigsWithoutDefault()) {
			if (service.getMatrixStatus(vertical.getId()) != MatrixStatus.LEGACY) {
				continue;
			}
			for (AttributeConfig attribute : vertical.getAttributesConfig().getConfigs()) {
				List<String> order = attribute.getPreferredSources();
				int brand = SourcableAttribute.trustedSourcePriority("manufacturer", order);
				assertThat(brand).as("%s of %s: %s", attribute.getKey(), vertical.getId(), order)
						.isLessThan(SourcableAttribute.trustedSourcePriority("icecat.biz", order))
						.isLessThan(SourcableAttribute.trustedSourcePriority("darty.com", order));
				// The French durability index is not in EPREL: these keys never ranked it
				if (!attribute.getKey().startsWith("DURABILITY_INDEX")) {
					assertThat(brand).as("%s of %s: %s", attribute.getKey(), vertical.getId(), order)
							.isGreaterThan(SourcableAttribute.trustedSourcePriority("eprel", order));
				}
			}
		}
	}

	@Test
	void airConditionersKeepTheirEnergyScaleThroughTheCatalogue() {
		// The former inline entry of air-conditioner differed from the catalogue by its numericMapping only: the scale
		// moved to numericMappingByVertical of attributes/CLASSE_ENERGY.yml, which the compiled entries never expose
		AttributeConfig airConditioner = service.getConfigById("air-conditioner").getAttributesConfig()
				.getAttributeConfigByKey("CLASSE_ENERGY");
		AttributeConfig tv = service.getConfigById("tv").getAttributesConfig().getAttributeConfigByKey("CLASSE_ENERGY");

		assertThat(airConditioner.getNumericMapping()).containsEntry("A+++", 100.0).containsEntry("D", 10.0);
		assertThat(tv.getNumericMapping()).containsEntry("A", 100.0).doesNotContainKey("A+++");
		assertThat(airConditioner.getNumericMappingByVertical()).isEmpty();
		assertThat(tv.getNumericMappingByVertical()).isEmpty();
		assertThat(service.getCatalogAttributeConfig("CLASSE_ENERGY").getNumericMappingByVertical())
				.containsOnlyKeys("air-conditioner", "oven");
	}

	/** GOU-5666: packaged weights on smartphones; no other vertical refuses the source, none exposes the map. */
	@Test
	void theBoulangerWeightIsExcludedInSmartphonesOnly() {
		AttributeConfig weight = service.getCatalogAttributeConfig("WEIGHT");
		assertThat(weight.getExcludedSourcesByVertical()).containsOnlyKeys("smartphones");
		service.getConfigsWithoutDefault().forEach(vertical -> {
			AttributeConfig compiled = vertical.getAttributesConfig().getAttributeConfigByKey("WEIGHT");
			if (compiled != null) {
				assertThat(compiled.isExcludedSource("Boulanger")).as(vertical.getId())
						.isEqualTo("smartphones".equals(vertical.getId()));
				assertThat(compiled.getExcludedSourcesByVertical()).as(vertical.getId()).isEmpty();
			}
		});
	}

	private static Map<String, JsonNode> byKey(JsonNode configs) {
		Map<String, JsonNode> byKey = new LinkedHashMap<>();
		configs.forEach(config -> byKey.put(config.path("key").asString(), config));
		return byKey;
	}

	private static List<String> strings(JsonNode values) {
		List<String> strings = new ArrayList<>();
		values.forEach(value -> strings.add(value.asString()));
		return strings;
	}

	/**
	 * A copy whose {@code preferredSources} is the effective order, the default one when it is unset, and without the
	 * German texts nor the brand sites, both added after the snapshot (GOU-5198, GOU-5535).
	 */
	private static JsonNode withEffectiveSources(JsonNode config) {
		ObjectNode copy = (ObjectNode) config.deepCopy();
		TEXTS.forEach(field -> {
			if (copy.get(field) instanceof ObjectNode texts) {
				texts.remove("de");
			}
		});
		List<String> sources = strings(copy.path("preferredSources"));
		sources.remove("manufacturer");
		ArrayNode order = copy.putArray("preferredSources");
		(sources.isEmpty() ? DEFAULT_PRIORITY : sources).forEach(order::add);
		return copy;
	}
}
