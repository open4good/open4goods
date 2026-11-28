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

/**
 * The internal listener serves the MCP endpoint only: the actuator, metrics included, answers on the public loopback
 * port and 404 on the internal one, encoded path included.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "mcp.internal-listener.enabled=true")
class InternalListenerActuatorTest {

    private static final int INTERNAL_PORT = TestSocketUtils.findAvailableTcpPort();

    @LocalServerPort
    private int publicPort;

    private final HttpClient http = HttpClient.newHttpClient();

    @DynamicPropertySource
    static void internalListener(DynamicPropertyRegistry registry) {
        registry.add("mcp.internal-listener.port", () -> INTERNAL_PORT);
    }

    @Test
    void actuatorAnswersOnThePublicPortOnly() throws Exception {
        assertThat(get(publicPort, "/actuator/metrics")).isEqualTo(200);
        assertThat(get(publicPort, "/actuator/health")).isEqualTo(200);

        assertThat(get(INTERNAL_PORT, "/actuator/metrics")).isEqualTo(404);
        assertThat(get(INTERNAL_PORT, "/actuator/health")).isEqualTo(404);
        assertThat(get(INTERNAL_PORT, "/actuator")).isEqualTo(404);
        assertThat(get(INTERNAL_PORT, "/%61ctuator/metrics")).isEqualTo(404);
    }

    @Test
    void mcpEndpointStillAnswersOnTheInternalPort() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + INTERNAL_PORT + "/mcp"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/list\"}"))
                .build();

        assertThat(http.send(request, HttpResponse.BodyHandlers.ofString()).statusCode()).isEqualTo(200);
    }

    private int get(int port, String path) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + path)).GET().build();
        return http.send(request, HttpResponse.BodyHandlers.discarding()).statusCode();
    }
}
