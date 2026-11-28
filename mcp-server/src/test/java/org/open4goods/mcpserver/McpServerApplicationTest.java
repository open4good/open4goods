package org.open4goods.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiClient;
import org.open4goods.mcpserver.service.CategoryFilterService;
import org.open4goods.mcpserver.service.CategoryStatsService;
import org.open4goods.mcpserver.service.InputLimits;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Boots the server offline (no front-api, no token) and talks MCP over HTTP.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.rate-limit.requests-per-minute=3", "mcp.front-api-url=http://127.0.0.1:1" })
class McpServerApplicationTest {

    private static final String TOOLS_LIST = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";

    @LocalServerPort
    private int port;

    @Autowired
    private CacheManager cacheManager;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void exposesReadOnlyToolsAndThrottlesEachClient() throws Exception {
        HttpResponse<String> first = post(TOOLS_LIST);

        assertThat(first.statusCode()).isEqualTo(200);
        JsonNode tools = jsonMapper.readTree(first.body()).path("result").path("tools");
        List<String> names = new ArrayList<>();
        tools.forEach(tool -> {
            names.add(tool.path("name").asString());
            assertThat(tool.path("annotations").path("readOnlyHint").asBoolean()).isTrue();
            assertThat(tool.path("annotations").path("title").asString()).isNotBlank();
        });
        assertThat(names).containsExactlyInAnyOrder("list_categories", "search_products", "get_product",
                "compare_products", "find_used_alternatives", "price_advice", "explain_impact_score",
                "get_category_stats", "list_category_filters");
        JsonNode searchProperties = null;
        for (JsonNode tool : tools) {
            if ("search_products".equals(tool.path("name").asString())) {
                searchProperties = tool.path("inputSchema").path("properties");
            }
        }
        assertThat(searchProperties).isNotNull();
        JsonNode filterItem = searchProperties.path("filters").path("items");
        List<String> filterFields = new ArrayList<>();
        filterItem.path("properties").propertyNames().forEach(filterFields::add);
        assertThat(filterFields).containsExactlyInAnyOrder("key", "min", "max", "values");
        assertThat(filterItem.path("required").toString()).isEqualTo("[\"key\"]");
        // Record components carry their bounds into the schema, enforced by the SDK; the services check the same ones
        // (25 values: CategoryFilterService.MAX_VALUES).
        JsonNode filterProperties = filterItem.path("properties");
        assertThat(filterProperties.path("key").path("maxLength").asInt()).isEqualTo(InputLimits.MAX_FILTER_KEY_LENGTH);
        assertThat(filterProperties.path("values").path("maxItems").asInt()).isEqualTo(25);
        assertThat(filterProperties.path("values").path("items").path("maxLength").asInt())
                .isEqualTo(InputLimits.MAX_FILTER_VALUE_LENGTH);

        // Structured filters are read into their record and the new caches exist: the call only fails on front-api.
        assertThat(toolError(post("""
                {"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"search_products","arguments":
                 {"categoryId":"washing-machine","filters":[{"key":"WIDTH","max":60}],"includeLinks":false}}}
                """))).contains("momentanément indisponible");
        assertThat(toolError(post("""
                {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"get_category_stats","arguments":
                 {"categoryId":"washing-machine"}}}
                """))).contains("momentanément indisponible");
        HttpResponse<String> throttled = post(TOOLS_LIST);
        assertThat(throttled.statusCode()).isEqualTo(429);
        assertThat(Integer.parseInt(throttled.headers().firstValue("Retry-After").orElseThrow())).isBetween(1, 60);
    }

    @Test
    void declaresEveryCacheTheToolsUse() {
        // spring.cache.cache-names is a fixed list: a missing name only fails when the tool is called.
        List<String> used = Stream.of(FrontApiClient.class, CategoryStatsService.class, CategoryFilterService.class)
                .flatMap(type -> Arrays.stream(type.getMethods()))
                .map(method -> method.getAnnotation(Cacheable.class))
                .filter(Objects::nonNull)
                .flatMap(cacheable -> Arrays.stream(cacheable.value()))
                .toList();

        assertThat(used).contains("categoryStats", "categoryFilters", "filterFields", "categoriesStats");
        assertThat(cacheManager.getCacheNames()).containsAll(used);
    }

    private String toolError(HttpResponse<String> response) {
        assertThat(response.statusCode()).isEqualTo(200);
        JsonNode result = jsonMapper.readTree(response.body()).path("result");
        assertThat(result.path("isError").asBoolean()).isTrue();
        return result.path("content").path(0).path("text").asString();
    }

    private HttpResponse<String> post(String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
