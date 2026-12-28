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
import org.open4goods.mcpserver.config.ClientIpResolver;
import org.open4goods.mcpserver.config.ExemptRanges;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.service.CategoryFilterService;
import org.open4goods.mcpserver.service.CategoryStatsService;
import org.open4goods.mcpserver.service.InputLimits;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.cache.CacheManager;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.mock.web.MockHttpServletRequest;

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

    @Autowired
    private McpServerProperties properties;

    @Autowired
    private ClientIpResolver clientIpResolver;

    @Autowired
    private ExemptRanges exemptRanges;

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
                "get_category_stats", "list_category_filters", "find_better_alternatives");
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
    void listsTheAssistantsBeforeTheDirectories() {
        // The list is also the client families matched in clientInfo.name, first match wins.
        assertThat(properties.getKnownClients()).startsWith("claude", "chatgpt", "mistral", "gemini", "copilot",
                "cursor", "vscode", "codex");
        assertThat(properties.getKnownClients()).endsWith("registry", "mcpso", "mcpservers", "lobehub", "awesome",
                "docker", "raycast", "cline");
    }

    @Test
    void bindsTheCloudflareRangesAndTrustsTheirHeaderBehindCaddy() {
        // A misplaced YAML block once bound the ranges elsewhere: the limit then keyed on the Cloudflare edge.
        assertThat(properties.getRateLimit().getCloudflareRanges()).contains("173.245.48.0/20", "2606:4700::/32");
        assertThat(properties.getBulkhead().getMaxConcurrentCalls()).isEqualTo(32);
        assertThat(properties.getAllowedOrigins()).contains("https://claude.ai");

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setRemoteAddr("127.0.0.1");
        request.addHeader("X-Real-Ip", "173.245.48.1");
        request.addHeader("CF-Connecting-IP", "203.0.113.9");
        assertThat(clientIpResolver.clientIp(request)).isEqualTo("203.0.113.9");
    }

    @Test
    void bindsTheToolCallBudgetAndExemptsThePublishedRangesOfClaude() {
        McpServerProperties.RateLimit rateLimit = properties.getRateLimit();
        assertThat(rateLimit.getToolCallsPerMinute()).isEqualTo(30);
        assertThat(rateLimit.getToolCallsPerDay()).isEqualTo(300);
        assertThat(rateLimit.getGlobalNonExemptRequestsPerMinute()).isEqualTo(900);
        assertThat(rateLimit.getAnthropicRanges()).hasSize(2).allSatisfy(range ->
                assertThat(exemptRanges.contains(range.substring(0, range.indexOf('/')))).isTrue());
        assertThat(exemptRanges.contains("203.0.113.7")).isFalse();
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
