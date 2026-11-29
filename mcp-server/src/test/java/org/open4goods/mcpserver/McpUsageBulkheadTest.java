package org.open4goods.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.concurrent.CompletableFuture;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.service.McpUsageRecorder;
import org.open4goods.mcpserver.service.StubHttpServer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.json.JsonMapper;

/**
 * A call refused by the front-api bulkhead, before any HTTP call, is {@code unavailable}, not an input error: one
 * permit, held by a call that a slow front-api keeps waiting.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.bulkhead.max-concurrent-calls=1", "mcp.bulkhead.acquire-timeout=100ms",
                "mcp.read-timeout=30s" })
class McpUsageBulkheadTest {

    private static final StubHttpServer FRONT_API = StubHttpServer.start();

    @LocalServerPort
    private int port;

    @Autowired
    private MeterRegistry registry;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @DynamicPropertySource
    static void frontApi(DynamicPropertyRegistry properties) {
        properties.add("mcp.front-api-url", FRONT_API::host);
    }

    @AfterAll
    static void stopFrontApi() {
        FRONT_API.close();
    }

    @Test
    void bulkheadRefusalIsUnavailable() throws Exception {
        FRONT_API.hold();
        CompletableFuture<HttpResponse<String>> holder = http.sendAsync(
                request("{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"tools/call\",\"params\":{\"name\":\"get_product\","
                        + "\"arguments\":{\"gtin\":\"4242005321452\"}}}"),
                HttpResponse.BodyHandlers.ofString());
        await().atMost(Duration.ofSeconds(10)).until(() -> FRONT_API.arrivals() == 1);

        HttpResponse<String> refused = http.send(request("{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"tools/call\","
                + "\"params\":{\"name\":\"get_product\",\"arguments\":{\"gtin\":\"4242005999999\"}}}"),
                HttpResponse.BodyHandlers.ofString());

        assertThat(jsonMapper.readTree(refused.body()).path("result").path("isError").asBoolean()).isTrue();
        assertThat(FRONT_API.arrivals()).isEqualTo(1);
        assertThat(registry.get(McpUsageRecorder.TOOL_CALLS_METRIC).tag("tool", "get_product")
                .tag("outcome", "unavailable").timer().count()).isEqualTo(1);
        FRONT_API.release();
        holder.get();
    }

    private HttpRequest request(String body) {
        return HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
    }
}
