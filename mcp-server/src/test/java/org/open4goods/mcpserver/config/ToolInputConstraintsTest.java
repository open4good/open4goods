package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.beans.factory.support.StaticListableBeanFactory;

import io.modelcontextprotocol.server.McpStatelessServerFeatures.SyncToolSpecification;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Tool;

/**
 * The bounds of the top-level arguments are added to the tool specifications, without touching anything else, and a
 * renamed argument fails the startup instead of dropping its bound.
 */
class ToolInputConstraintsTest {

    private final ToolInputConstraints constraints = new ToolInputConstraints(
            new StaticListableBeanFactory(Map.of("properties", new McpServerProperties()))
                    .getBeanProvider(McpServerProperties.class));

    @Test
    void addsTheBoundsAndKeepsTheRestOfTheSpecification() {
        Map<String, Object> output = Map.of("type", "object");
        SyncToolSpecification original = new SyncToolSpecification(new Tool("get_product", "Fiche produit", "desc",
                Map.of("type", "object", "properties", Map.of("gtin", Map.of("type", "string"), "edition",
                        Map.of("type", "string"))), output, null,
                null, null), (context, request) -> CallToolResult.builder().build());

        List<SyncToolSpecification> specifications = new ArrayList<>(otherTools());
        specifications.add(original);

        Object processed = constraints.postProcessAfterInitialization(specifications, "toolSpecs");

        assertThat(processed).asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST).last()
                .satisfies(element -> {
                    SyncToolSpecification specification = (SyncToolSpecification) element;
                    assertThat(specification.callHandler()).isSameAs(original.callHandler());
                    assertThat(specification.tool().outputSchema()).isSameAs(output);
                    assertThat(specification.tool().title()).isEqualTo("Fiche produit");
                    assertThat(specification.tool().inputSchema().toString())
                            .contains("pattern=^\\s*\\d{8,14}\\s*$").contains("type=string", "maxLength=35");
                });
        // The SDK's own map is not modified.
        assertThat(original.tool().inputSchema().toString()).doesNotContain("pattern");
    }

    @Test
    void aRenamedArgumentFailsTheStartup() {
        SyncToolSpecification renamed = new SyncToolSpecification(new Tool("get_product", null, null,
                Map.of("type", "object", "properties", Map.of("ean", Map.of("type", "string"))), null, null, null,
                null), (context, request) -> CallToolResult.builder().build());

        assertThatThrownBy(() -> constraints.postProcessAfterInitialization(List.of(renamed), "toolSpecs"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("MCP tool get_product has no argument gtin");
        // A tool renamed away from its bounds: the others are found, this one is not.
        assertThatThrownBy(() -> constraints.postProcessAfterInitialization(otherTools(), "toolSpecs"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("Input constraints name unknown MCP tools: [get_product]");
    }

    /**
     * @return the tools with bounds but get_product, each with the arguments its bounds name
     */
    private static List<SyncToolSpecification> otherTools() {
        return ToolInputConstraints.constraints(new McpServerProperties()).entrySet().stream()
                .filter(entry -> !"get_product".equals(entry.getKey()))
                .map(entry -> {
                    Map<String, Object> properties = new HashMap<>();
                    entry.getValue().keySet().forEach(argument -> properties.put(argument, Map.of("type", "string")));
                    return new SyncToolSpecification(new Tool(entry.getKey(), null, null,
                            Map.of("type", "object", "properties", properties), null, null, null, null),
                            (context, request) -> CallToolResult.builder().build());
                })
                .toList();
    }

    @Test
    void otherBeansPassUntouched() {
        List<String> names = List.of("a");

        assertThat(constraints.postProcessAfterInitialization(names, "names")).isSameAs(names);
        assertThat(constraints.postProcessAfterInitialization(List.of(), "empty")).isEqualTo(List.of());
    }
}
