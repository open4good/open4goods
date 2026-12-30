package org.open4goods.mcpserver.config;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.service.CategoryFilterService;
import org.open4goods.mcpserver.service.EcoProductService;
import org.open4goods.mcpserver.service.InputLimits;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.Tool;

/**
 * Publishes the bounds of the top-level tool arguments in their {@code inputSchema}, where the SDK enforces them
 * before the tool runs and agents read them.
 *
 * <p>Spring AI 2.1.0 generates the schema of a tool method parameter from its type alone: the annotations of a
 * parameter ({@code @Schema(maxLength)}) are ignored, unlike those of a record component ({@code ToolInputs}). So
 * this post-processor rebuilds each annotated tool specification (the {@code toolSpecs} bean) with the same name,
 * description, output schema, annotations and handler, and an input schema completed with JSON Schema keywords
 * per argument. A tool or argument it names that does not exist fails the startup, so a rename cannot silently
 * drop a bound.</p>
 *
 * <p>Both listeners go through the SDK. The services keep their own checks ({@code InputLimits}, the normalisation
 * of {@code sortBy} and {@code condition}) for any other caller, with French messages; the SDK's follow the JVM's
 * language.</p>
 */
@Component
public class ToolInputConstraints implements BeanPostProcessor {

    private final ObjectProvider<McpServerProperties> properties;

    /**
     * @param properties server settings ({@code mcp.max-compared-products}), resolved on first use so that this early
     *                   bean does not initialise them
     */
    public ToolInputConstraints(ObjectProvider<McpServerProperties> properties) {
        this.properties = properties;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (!(bean instanceof List<?> list) || list.isEmpty()
                || !list.stream().allMatch(SyncToolSpecification.class::isInstance)) {
            return bean;
        }
        Map<String, Map<String, Map<String, Object>>> constraints = constraints(properties.getObject());
        Set<String> unmatched = new HashSet<>(constraints.keySet());
        List<SyncToolSpecification> specifications = list.stream()
                .map(SyncToolSpecification.class::cast)
                .map(specification -> {
                    Map<String, Map<String, Object>> arguments = constraints.get(specification.tool().name());
                    if (arguments == null) {
                        return specification;
                    }
                    unmatched.remove(specification.tool().name());
                    return new SyncToolSpecification(constrained(specification.tool(), arguments),
                            specification.callHandler());
                })
                .toList();
        if (unmatched.size() < constraints.size() && !unmatched.isEmpty()) {
            throw new IllegalStateException("Input constraints name unknown MCP tools: " + unmatched);
        }
        return specifications;
    }

    /**
     * @param settings server settings
     * @return per tool name, per argument name, the JSON Schema keywords to add (a map value is merged into the
     *         keyword of the same name, as {@code items})
     */
    static Map<String, Map<String, Map<String, Object>>> constraints(McpServerProperties settings) {
        Map<String, Object> categoryId = Map.of("maxLength", InputLimits.MAX_ID_LENGTH);
        Map<String, Object> gtin = Map.of("pattern", EcoProductService.GTIN_PATTERN);
        Map<String, Map<String, Map<String, Object>>> constraints = new LinkedHashMap<>();
        constraints.put("search_products", Map.of(
                "query", Map.of("maxLength", InputLimits.MAX_QUERY_LENGTH),
                "categoryId", categoryId,
                "subcategoryId", categoryId,
                "maxPrice", Map.of("exclusiveMinimum", 0),
                "condition", Map.of("enum", EcoProductService.CONDITION_VALUES),
                "sortBy", Map.of("enum", EcoProductService.SORT_VALUES),
                // No maximum: the server brings a larger limit down to mcp.max-results and says so in the note.
                "limit", Map.of("minimum", 1),
                "filters", Map.of("maxItems", CategoryFilterService.MAX_FILTERS),
                "minImpactScore", Map.of("minimum", 0, "maximum", 20)));
        constraints.put("get_category_stats", Map.of("categoryId", categoryId, "subcategoryId", categoryId));
        constraints.put("list_category_filters", Map.of("categoryId", categoryId));
        constraints.put("explain_impact_score", Map.of("categoryId", categoryId));
        constraints.put("get_product", Map.of("gtin", gtin));
        constraints.put("find_used_alternatives", Map.of("gtin", gtin));
        constraints.put("price_advice", Map.of("gtin", gtin));
        // No maximum on limit either: brought down to mcp.max-results, with a note.
        constraints.put("find_better_alternatives", Map.of("gtin", gtin, "maxPrice", Map.of("exclusiveMinimum", 0),
                "limit", Map.of("minimum", 1)));
        constraints.put("compare_products", Map.of("gtins", Map.of("minItems", 2,
                "maxItems", settings.getMaxComparedProducts(), "items", gtin)));
        constraints.put("list_categories", Map.of());
        // No enum on edition: opening one would change the schema of ten tools (ADR 0022, amendment of 2026-12-30).
        constraints.replaceAll((tool, arguments) -> {
            Map<String, Map<String, Object>> withEdition = new LinkedHashMap<>(arguments);
            withEdition.put("edition", Map.of("maxLength", InputLimits.MAX_EDITION_LENGTH));
            return withEdition;
        });
        return constraints;
    }

    private static Tool constrained(Tool tool, Map<String, Map<String, Object>> arguments) {
        Map<String, Object> inputSchema = copy(tool.inputSchema());
        if (!(inputSchema.get("properties") instanceof Map<?, ?> properties)) {
            throw new IllegalStateException("MCP tool " + tool.name() + " has no input properties");
        }
        arguments.forEach((argument, keywords) -> {
            if (!(properties.get(argument) instanceof Map<?, ?> schema)) {
                throw new IllegalStateException("MCP tool " + tool.name() + " has no argument " + argument);
            }
            merge(cast(schema), keywords);
        });
        return new Tool(tool.name(), tool.title(), tool.description(), inputSchema, tool.outputSchema(),
                tool.annotations(), tool.meta(), tool.icons());
    }

    private static void merge(Map<String, Object> schema, Map<String, Object> keywords) {
        keywords.forEach((keyword, value) -> {
            if (value instanceof Map<?, ?> nested && schema.get(keyword) instanceof Map<?, ?> existing) {
                merge(cast(existing), cast(nested));
            }
            else {
                schema.put(keyword, value);
            }
        });
    }

    /**
     * @return a deep, mutable copy of a JSON object read as maps and lists
     */
    private static Map<String, Object> copy(Map<String, Object> source) {
        Map<String, Object> copy = new LinkedHashMap<>();
        source.forEach((key, value) -> copy.put(key, value instanceof Map<?, ?> map ? copy(cast(map)) : value));
        return copy;
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> cast(Map<?, ?> map) {
        return (Map<String, Object>) map;
    }
}
