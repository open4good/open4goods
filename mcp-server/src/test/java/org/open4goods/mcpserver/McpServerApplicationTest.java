package org.open4goods.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Boots the server offline (no front-api, no token) and talks MCP over HTTP.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "mcp.rate-limit.requests-per-minute=3")
class McpServerApplicationTest {

    private static final String TOOLS_LIST = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";

    @LocalServerPort
    private int port;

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
                "compare_products", "find_used_alternatives", "price_advice", "explain_impact_score");

        assertThat(post(TOOLS_LIST).statusCode()).isEqualTo(200);
        assertThat(post(TOOLS_LIST).statusCode()).isEqualTo(200);
        HttpResponse<String> throttled = post(TOOLS_LIST);
        assertThat(throttled.statusCode()).isEqualTo(429);
        assertThat(throttled.headers().firstValue("Retry-After")).hasValue("60");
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
