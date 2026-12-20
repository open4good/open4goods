package org.open4goods.api.services.productindex;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;

import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.product.BrandReliabilityScore;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeGovernance;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.MatrixValueType;
import org.springframework.data.elasticsearch.core.ResourceUtil;
import org.springframework.data.elasticsearch.core.document.Document;
import org.springframework.data.elasticsearch.core.index.Settings;

/**
 * Builds the settings and mapping of a vertical products index (ADR 0026, section 3).
 * <p>
 * The mapping is the global base mapping ({@code product-mappings.json}) where {@code scores} and
 * {@code attributes.indexed} are generated from the {@link VerticalConfig}, {@code dynamic: false}:
 * <ul>
 * <li>attributes: every key of the vertical matrix, {@code value} as {@code keyword} ({@code ignore_above: 256}) and
 * {@code numericValue} as {@code double} when its type is numeric (the matrix type when governed, else
 * {@code filteringType});</li>
 * <li>scores: {@code ECOSCORE}, the {@code asScore} keys, the composite scores, {@code DATA_QUALITY},
 * {@code BRAND_RELIABILITY} and the {@code BRAND_<provider>_SCORING} keys of the matrix, {@code value} as
 * {@code double} and {@code ranking} as {@code integer}.</li>
 * </ul>
 * The dynamic templates of these two objects are dropped (they never apply under {@code dynamic: false}) and
 * {@code embedding} leaves {@code _source}. Settings: those of the global index, 1 shard and 0 replica.
 */
public class VerticalIndexMappingFactory {

	static final String SCORES = "scores";
	static final String ATTRIBUTES = "attributes";
	static final String INDEXED = "indexed";
	static final String PROPERTIES = "properties";
	static final String DATA_QUALITY = "DATA_QUALITY";

	private static final String SETTINGS_PATH = "/product-settings.json";
	private static final String MAPPING_PATH = "/product-mappings.json";

	private final String baseSettings = ResourceUtil.readFileFromClasspath(SETTINGS_PATH);
	private final String baseMapping = ResourceUtil.readFileFromClasspath(MAPPING_PATH);

	/**
	 * @return the settings of a vertical index: the global ones with 1 shard and 0 replica
	 */
	@SuppressWarnings("unchecked")
	public Settings settings() {
		Settings settings = Settings.parse(baseSettings);
		Map<String, Object> index = (Map<String, Object>) settings.get("index");
		index.put("number_of_shards", "1");
		index.put("number_of_replicas", "0");
		return settings;
	}

	/**
	 * @param vertical the loaded configuration of the vertical
	 * @return the mapping of its index
	 */
	@SuppressWarnings("unchecked")
	public Document mapping(VerticalConfig vertical) {
		Document mapping = Document.parse(baseMapping);
		Object templates = mapping.get("dynamic_templates");
		if (templates instanceof List<?> list) {
			List<Object> kept = list.stream().filter(t -> !generatedPathTemplate(t)).map(Object.class::cast).toList();
			if (kept.isEmpty()) {
				mapping.remove("dynamic_templates");
			} else {
				mapping.put("dynamic_templates", kept);
			}
		}
		mapping.put("_source", Map.of("excludes", List.of("embedding")));

		Map<String, Object> properties = (Map<String, Object>) mapping.get(PROPERTIES);
		properties.put(SCORES, generatedObject(scoreKeys(vertical), key -> Map.of("value", type("double"), "ranking",
				type("integer"))));
		Map<String, Object> attributes = (Map<String, Object>) properties.get(ATTRIBUTES);
		Map<String, Object> attributeProperties = (Map<String, Object>) attributes.get(PROPERTIES);
		Map<String, AttributeConfig> configs = attributeConfigs(vertical);
		attributeProperties.put(INDEXED, generatedObject(new TreeSet<>(configs.keySet()), key -> {
			Map<String, Object> fields = new LinkedHashMap<>();
			fields.put("value", Map.of("type", "keyword", "ignore_above", 256));
			if (numeric(configs.get(key))) {
				fields.put("numericValue", type("double"));
			}
			return fields;
		}));
		return mapping;
	}

	/**
	 * @param vertical the loaded configuration of the vertical
	 * @return the score keys mapped in its index, sorted
	 */
	public Set<String> scoreKeys(VerticalConfig vertical) {
		Set<String> keys = new TreeSet<>();
		keys.add(Product.ECOSCORE_NAME);
		keys.add(DATA_QUALITY);
		keys.add(BrandReliabilityScore.SCORE_NAME);
		if (vertical.getCompositeScores() != null) {
			keys.addAll(vertical.getCompositeScores());
		}
		for (AttributeConfig config : attributeConfigs(vertical).values()) {
			if (config.isAsScore() || isBrandScoring(config.getKey())) {
				keys.add(config.getKey());
			}
		}
		keys.removeIf(key -> key == null || key.isBlank());
		return keys;
	}

	/**
	 * Counts the fields of a mapping as Elasticsearch does for {@code index.mapping.total_fields.limit}: every
	 * property, object or leaf, and every multi-field.
	 *
	 * @param mapping a mapping, with its {@code properties} at the root
	 * @return the number of fields
	 */
	public static int fieldCount(Map<String, Object> mapping) {
		int count = 0;
		if (mapping.get(PROPERTIES) instanceof Map<?, ?> properties) {
			for (Object field : properties.values()) {
				count += 1 + fieldCount(asMap(field));
			}
		}
		if (mapping.get("fields") instanceof Map<?, ?> multiFields) {
			count += multiFields.size();
		}
		return count;
	}

	private static boolean isBrandScoring(String key) {
		return key != null && key.startsWith("BRAND_") && key.endsWith("_SCORING");
	}

	/** Numeric type of an attribute: the matrix type when the matrix is governed, else {@code filteringType}. */
	private static boolean numeric(AttributeConfig config) {
		AttributeGovernance governance = config.getGovernance();
		if (governance != null && governance.status() == MatrixStatus.GOVERNED && governance.type() != null) {
			return governance.type() == MatrixValueType.NUMERIC;
		}
		return config.getFilteringType() == AttributeType.NUMERIC;
	}

	private static Map<String, AttributeConfig> attributeConfigs(VerticalConfig vertical) {
		Map<String, AttributeConfig> configs = new LinkedHashMap<>();
		if (vertical.getAttributesConfig() != null && vertical.getAttributesConfig().getConfigs() != null) {
			for (AttributeConfig config : vertical.getAttributesConfig().getConfigs()) {
				if (config != null && config.getKey() != null && !config.getKey().isBlank()) {
					configs.put(config.getKey(), config);
				}
			}
		}
		return configs;
	}

	private static Map<String, Object> generatedObject(Set<String> keys,
			Function<String, Map<String, Object>> fields) {
		Map<String, Object> properties = new LinkedHashMap<>();
		for (String key : keys) {
			properties.put(key, Map.of(PROPERTIES, fields.apply(key)));
		}
		Map<String, Object> object = new LinkedHashMap<>();
		object.put("dynamic", "false");
		object.put(PROPERTIES, properties);
		return object;
	}

	private static Map<String, Object> type(String type) {
		return Map.of("type", type);
	}

	/** A dynamic template of {@code scores.*} or {@code attributes.indexed.*}, replaced by generated fields. */
	private static boolean generatedPathTemplate(Object template) {
		return asMap(template).values().stream().map(VerticalIndexMappingFactory::asMap)
				.map(definition -> String.valueOf(definition.get("path_match")))
				.anyMatch(path -> path.startsWith(SCORES + ".") || path.startsWith(ATTRIBUTES + "." + INDEXED + "."));
	}

	@SuppressWarnings("unchecked")
	static Map<String, Object> asMap(Object value) {
		return value instanceof Map<?, ?> map ? (Map<String, Object>) map : Map.of();
	}
}
