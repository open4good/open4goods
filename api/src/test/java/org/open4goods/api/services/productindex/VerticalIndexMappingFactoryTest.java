package org.open4goods.api.services.productindex;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.SubsetCriteria;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.MatrixValueType;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.data.elasticsearch.core.document.Document;

/**
 * Mapping generated for the real verticals (ADR 0026, section 3).
 */
class VerticalIndexMappingFactoryTest {

	private static final Logger LOGGER = LoggerFactory.getLogger(VerticalIndexMappingFactoryTest.class);

	private static VerticalsConfigService verticals;
	private final VerticalIndexMappingFactory factory = new VerticalIndexMappingFactory();

	@BeforeAll
	static void loadVerticals() {
		if (verticals != null) {
			return;
		}
		verticals = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
				new PathMatchingResourcePatternResolver());
	}

	@ParameterizedTest
	@ValueSource(strings = { "tv", "laptop" })
	void realVerticalMappingStaysFarBelowTheFieldLimit(String id) {
		VerticalConfig vertical = verticals.getConfigById(id);
		Document mapping = factory.mapping(vertical);

		int fields = VerticalIndexMappingFactory.fieldCount(mapping);
		LOGGER.info("Vertical index mapping of {}: {} fields, {} attribute keys, {} score keys", id, fields,
				indexed(mapping).size(), scores(mapping).size());
		assertThat(fields).isLessThan(2_000);

		Set<String> matrixKeys = Set.copyOf(vertical.getAttributesConfig().getConfigs().stream()
				.map(AttributeConfig::getKey).toList());
		assertThat(indexed(mapping).keySet()).containsExactlyInAnyOrderElementsOf(matrixKeys);
		assertThat(scores(mapping).keySet()).contains("ECOSCORE", "DATA_QUALITY", "BRAND_RELIABILITY")
				.containsAll(vertical.getCompositeScores());
		assertThat(scores(mapping).get("ECOSCORE")).isEqualTo(Map.of("properties",
				Map.of("value", Map.of("type", "double"), "ranking", Map.of("type", "integer"))));

		assertThat(object(mapping, "scores").get("dynamic")).isEqualTo("false");
		assertThat(object(object(mapping, "attributes"), "indexed").get("dynamic")).isEqualTo("false");
		assertThat(mapping.get("dynamic")).isEqualTo("strict");
		assertThat(mapping.get("_source")).isEqualTo(Map.of("excludes", List.of("embedding")));
		assertThat(String.valueOf(mapping.get("dynamic_templates"))).doesNotContain("scores.", "attributes.indexed.");
		// The base mapping is kept: a query on a root field keeps its path.
		assertThat(object(mapping, "vertical")).containsEntry("type", "keyword");
	}

	@Test
	void tvMapsItsNumericAndBrandScoreKeys() {
		Document mapping = factory.mapping(verticals.getConfigById("tv"));

		assertThat(attribute(mapping, "DIAGONALE_POUCES")).containsKeys("value", "numericValue");
		assertThat(scores(mapping)).containsKeys("BRAND_CDP_SCORING", "BRAND_BCORP_SCORING");
	}

	/**
	 * GOU-5821: a score key is mapped as soon as the matrix lists its {@code asScore} attribute, weighted or not. The
	 * battery and free-fall criteria of smartphones are mapped already; the panel family of TVs is in no matrix, so
	 * its catalogue entry adds no field, and the display technology stays an attribute only.
	 */
	@Test
	void criteriaWithoutWeightAreMappedOnlyWhenTheMatrixListsThem() {
		assertThat(scores(factory.mapping(verticals.getConfigById("smartphones"))))
				.containsKeys("BATTERY_ENDURANCE_CYCLES", "FREE_FALL_RELIABILITY_CLASS");
		assertThat(verticals.getCatalogAttributeConfig("DISPLAY_PANEL_FAMILY").isAsScore()).isTrue();
		Document tv = factory.mapping(verticals.getConfigById("tv"));
		assertThat(scores(tv)).doesNotContainKeys("DISPLAY_PANEL_FAMILY", "DISPLAY_TECHNOLOGY");
		assertThat(indexed(tv)).containsKey("DISPLAY_TECHNOLOGY").doesNotContainKey("DISPLAY_PANEL_FAMILY");
	}

	/**
	 * Every score and indexed attribute field that the front-api searches in a vertical (filters and aggregations of the
	 * category page, sub-sets, nudge tool) is mapped by its index: once the search is routed there (GOU-4653), an
	 * unmapped field would silently match nothing.
	 */
	@ParameterizedTest
	@MethodSource("verticalIds")
	void everyFieldSearchedInTheVerticalIsMapped(String id) {
		VerticalConfig vertical = verticals.getConfigById(id);
		Document mapping = factory.mapping(vertical);

		List<String> unmapped = searchedFields(vertical).stream().filter(field -> !mapped(mapping, field)).sorted()
				.toList();

		assertThat(unmapped).as("fields of %s searched by the front-api and not mapped by products-v-%s", id, id)
				.isEmpty();
	}

	static Stream<String> verticalIds() {
		loadVerticals();
		return verticals.getConfigsWithoutDefault().stream().map(VerticalConfig::getId).sorted();
	}

	/** Score and indexed attribute paths the front-api searches in a vertical ({@code SearchService}). */
	private static Set<String> searchedFields(VerticalConfig vertical) {
		Set<String> fields = new TreeSet<>();
		Stream.of(vertical.getAggregatedScores(), vertical.getCompositeScores(),
				vertical.getAvailableImpactScoreCriterias())
				.filter(Objects::nonNull).flatMap(Collection::stream).forEach(key -> fields.add("scores." + key + ".value"));
		if (vertical.getAggregationConfiguration() != null) {
			fields.addAll(vertical.getAggregationConfiguration().keySet());
		}
		Stream.of(vertical.getMoneyFilters(), vertical.getEcoFilters(), vertical.getGlobalTechnicalFilters(),
				vertical.getTechnicalFilters()).filter(Objects::nonNull).flatMap(Collection::stream)
				.forEach(key -> fields.add(filterField(vertical, key)));
		List<VerticalSubset> subsets = new ArrayList<>();
		if (vertical.getSubsets() != null) {
			subsets.addAll(vertical.getSubsets());
		}
		if (vertical.getNudgeToolConfig() != null) {
			if (vertical.getNudgeToolConfig().getSubsets() != null) {
				subsets.addAll(vertical.getNudgeToolConfig().getSubsets());
			}
			if (vertical.getNudgeToolConfig().getScores() != null) {
				vertical.getNudgeToolConfig().getScores().forEach(score -> fields.add("scores." + score.getScoreName()
						+ (score.getFromPercent() != null || score.getToPercent() != null ? ".ranking" : ".value")));
			}
		}
		subsets.stream().filter(subset -> subset.getCriterias() != null).flatMap(s -> s.getCriterias().stream())
				.map(SubsetCriteria::getField).filter(Objects::nonNull).forEach(fields::add);
		fields.removeIf(field -> !field.startsWith("scores.") && !field.startsWith("attributes.indexed."));
		// A key without leaf (an attribute the vertical does not configure, e.g. YEAR of laptop) is an object path:
		// it selects nothing on any index
		fields.removeIf(field -> field.startsWith("attributes.indexed.")
				&& field.indexOf('.', "attributes.indexed.".length()) < 0);
		return fields;
	}

	/** Path of a vertical attribute filter, as {@code SearchService.toIndexedAttribute} builds it. */
	private static String filterField(VerticalConfig vertical, String key) {
		AttributeConfig config = vertical.getAttributesConfig() == null ? null
				: vertical.getAttributesConfig().getAttributeConfigByKey(key);
		if (config != null && config.getFilteringType() == AttributeType.NUMERIC) {
			return "attributes.indexed." + key + ".numericValue";
		}
		if (config != null && (config.getFilteringType() == AttributeType.TEXT
				|| config.getFilteringType() == AttributeType.BOOLEAN)) {
			return "attributes.indexed." + key + ".value";
		}
		return "attributes.indexed." + key;
	}

	/** Whether {@code scores.<KEY>[.<leaf>]} or {@code attributes.indexed.<KEY>[.<leaf>]} is a mapped path. */
	private static boolean mapped(Document mapping, String field) {
		boolean score = field.startsWith("scores.");
		String rest = field.substring(score ? "scores.".length() : "attributes.indexed.".length());
		int dot = rest.indexOf('.');
		String key = dot < 0 ? rest : rest.substring(0, dot);
		Object keyMapping = (score ? scores(mapping) : indexed(mapping)).get(key);
		if (keyMapping == null) {
			return false;
		}
		return dot < 0 || object(VerticalIndexMappingFactory.asMap(keyMapping), null).containsKey(rest.substring(dot + 1));
	}

	@Test
	void governedMatrixTypeWinsOverFilteringType() {
		VerticalConfig vertical = new VerticalConfig();
		vertical.setId("test");
		vertical.setCompositeScores(List.of("DURABILITY"));
		vertical.setAttributesConfig(new AttributesConfig(List.of(
				attribute("GOVERNED_NUMERIC", AttributeType.TEXT, MatrixStatus.GOVERNED, MatrixValueType.NUMERIC),
				attribute("GOVERNED_TEXT", AttributeType.NUMERIC, MatrixStatus.GOVERNED, MatrixValueType.TEXT),
				attribute("LEGACY_NUMERIC", AttributeType.NUMERIC, MatrixStatus.LEGACY, MatrixValueType.TEXT),
				attribute("NO_GOVERNANCE", AttributeType.TEXT, null, null))));

		Document mapping = factory.mapping(vertical);

		assertThat(attribute(mapping, "GOVERNED_NUMERIC")).containsOnlyKeys("value", "numericValue");
		assertThat(attribute(mapping, "GOVERNED_TEXT")).containsOnlyKeys("value");
		assertThat(attribute(mapping, "LEGACY_NUMERIC")).containsOnlyKeys("value", "numericValue");
		assertThat(attribute(mapping, "NO_GOVERNANCE")).containsOnlyKeys("value");
		assertThat(attribute(mapping, "NO_GOVERNANCE").get("value"))
				.isEqualTo(Map.of("type", "keyword", "ignore_above", 256));
		assertThat(scores(mapping).keySet()).containsExactlyInAnyOrder("ECOSCORE", "DATA_QUALITY",
				"BRAND_RELIABILITY", "DURABILITY");
	}

	@Test
	void settingsHaveOneShardAndNoReplica() {
		Map<String, Object> index = VerticalIndexMappingFactory.asMap(factory.settings().get("index"));

		assertThat(index).containsEntry("number_of_shards", "1").containsEntry("number_of_replicas", "0");
		assertThat(factory.settings().get("analysis")).isNotNull();
	}

	private static AttributeConfig attribute(String key, AttributeType filteringType, MatrixStatus status,
			MatrixValueType type) {
		AttributeConfig config = new AttributeConfig();
		config.setKey(key);
		config.setFilteringType(filteringType);
		if (status != null) {
			config.setGovernance(new AttributeGovernance(status, List.of(), type, null, Set.of(), List.of(), null));
		}
		return config;
	}

	private static Map<String, Object> attribute(Document mapping, String key) {
		return object(VerticalIndexMappingFactory.asMap(indexed(mapping).get(key)), null);
	}

	private static Map<String, Object> indexed(Document mapping) {
		return object(object(object(mapping, "attributes"), "indexed"), null);
	}

	private static Map<String, Object> scores(Document mapping) {
		return object(object(mapping, "scores"), null);
	}

	/** The {@code properties} of a mapping object, or the named property when {@code name} is given. */
	private static Map<String, Object> object(Map<String, Object> mapping, String name) {
		Map<String, Object> properties = VerticalIndexMappingFactory.asMap(mapping.get("properties"));
		return name == null ? properties : VerticalIndexMappingFactory.asMap(properties.get(name));
	}
}
