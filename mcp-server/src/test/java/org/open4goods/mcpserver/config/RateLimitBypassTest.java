package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Encoded or decorated paths of the MCP endpoint are throttled like {@code /mcp}: the router decodes {@code /%6Dcp}
 * and drops {@code ;x=1}, so the filter must not compare the raw URI. Own limit, so its counters are not shared with
 * another test context.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.rate-limit.requests-per-minute=2", "mcp.front-api-url=http://127.0.0.1:1" })
class RateLimitBypassTest {

    private static final String TOOLS_LIST = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";

    @LocalServerPort
    private int port;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @Test
    void encodedAndDecoratedPathsAreThrottledLikeTheEndpoint() throws Exception {
        // The encoded path does reach the MCP endpoint...
        HttpResponse<String> encoded = post("/%6Dcp");
        assertThat(encoded.statusCode()).isEqualTo(200);
        assertThat(jsonMapper.readTree(encoded.body()).path("result").path("tools").isEmpty()).isFalse();
        assertThat(post("/mcp").statusCode()).isEqualTo(200);

        // ...so once the limit is reached, none of its spellings gets through.
        for (String path : new String[] { "/%6Dcp", "/mc%70", "/mcp;x=1", "/mcp" }) {
            HttpResponse<String> throttled = post(path);
            assertThat(throttled.statusCode()).as(path).isEqualTo(429);
            assertThat(Integer.parseInt(throttled.headers().firstValue("Retry-After").orElseThrow())).isBetween(1, 60);
            JsonNode error = jsonMapper.readTree(throttled.body());
            assertThat(error.path("jsonrpc").asString()).isEqualTo("2.0");
            assertThat(error.path("id").isNull()).isTrue();
            assertThat(error.path("error").path("message").asString()).startsWith("Trop de requêtes vers Nudger");
        }

        // Health probes on the loopback keep answering.
        HttpResponse<String> health = http.send(HttpRequest.newBuilder(uri("/actuator/health")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(health.statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> post(String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(uri(path + "?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(TOOLS_LIST))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }

    private URI uri(String pathAndQuery) {
        return URI.create("http://localhost:" + port + pathAndQuery);
    }
}
