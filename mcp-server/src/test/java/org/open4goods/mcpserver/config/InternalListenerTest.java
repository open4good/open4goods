package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;

import tools.jackson.databind.json.JsonMapper;

/**
 * Boots the server with the internal listener on a free port: the same MCP endpoint answers there without
 * throttling, while the public port keeps its per client limit.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.rate-limit.requests-per-minute=3", "mcp.internal-listener.enabled=true" })
class InternalListenerTest {

    private static final int INTERNAL_PORT = TestSocketUtils.findAvailableTcpPort();
    private static final String TOOLS_LIST = "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}";

    @LocalServerPort
    private int publicPort;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @DynamicPropertySource
    static void internalListener(DynamicPropertyRegistry registry) {
        registry.add("mcp.internal-listener.port", () -> INTERNAL_PORT);
    }

    @Test
    void internalListenerIsNotThrottledWhileThePublicPortStillIs() throws Exception {
        assertThat(INTERNAL_PORT).isNotEqualTo(publicPort);
        // Both ports see the same client address (127.0.0.1): the internal calls must not be counted either.
        for (int call = 0; call < 5; call++) {
            HttpResponse<String> internal = post(INTERNAL_PORT);
            assertThat(internal.statusCode()).isEqualTo(200);
            assertThat(jsonMapper.readTree(internal.body()).path("result").path("tools").isEmpty()).isFalse();
        }

        assertThat(post(publicPort).statusCode()).isEqualTo(200);
        assertThat(post(publicPort).statusCode()).isEqualTo(200);
        assertThat(post(publicPort).statusCode()).isEqualTo(200);
        HttpResponse<String> throttled = post(publicPort);
        assertThat(throttled.statusCode()).isEqualTo(429);
        assertThat(Integer.parseInt(throttled.headers().firstValue("Retry-After").orElseThrow())).isBetween(1, 60);

        assertThat(post(INTERNAL_PORT).statusCode()).isEqualTo(200);
    }

    private HttpResponse<String> post(int port) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(TOOLS_LIST))
                .build();
        return http.send(request, HttpResponse.BodyHandlers.ofString());
    }
}
