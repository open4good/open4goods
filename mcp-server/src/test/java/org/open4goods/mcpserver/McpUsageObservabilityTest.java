package org.open4goods.mcpserver;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.FrontApiMetricsInterceptor;
import org.open4goods.mcpserver.service.McpUsageRecorder;
import org.open4goods.mcpserver.service.StubPlausible;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import de.codecentric.boot.admin.client.registration.ApplicationRegistrator;
import io.micrometer.core.instrument.MeterRegistry;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Boots the server with Plausible events on (towards a stub) and front-api unreachable, then speaks MCP over HTTP:
 * the transport decorator records {@code initialize} and every {@code tools/call} with the right outcome, in
 * Micrometer and in Plausible, without any argument of the calls.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.front-api-url=http://127.0.0.1:1", "mcp.site-base-url=https://nudger.fr",
                "mcp.analytics.plausible.enabled=true", "mcp.analytics.plausible.domain=nudger.fr" })
class McpUsageObservabilityTest {

    private static final StubPlausible PLAUSIBLE = StubPlausible.start();
    private static final String USER_TEXT = "QUERY_TEXT_lave_linge_silencieux";
    private static final String BAD_GTIN = "GTIN_TEXT_123";
    private static final String BAD_TOOL = "TOOL_TEXT_drop";

    @LocalServerPort
    private int port;

    @Autowired
    private MeterRegistry registry;

    @Autowired
    private ApplicationContext context;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @DynamicPropertySource
    static void plausible(DynamicPropertyRegistry properties) {
        properties.add("mcp.analytics.plausible.host", PLAUSIBLE::host);
    }

    @AfterAll
    static void stopPlausible() {
        PLAUSIBLE.close();
    }

    @Test
    void recordsInitAndToolCallsWithTheirOutcomeAndNoArgument() throws Exception {
        JsonNode init = post("""
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",
                 "capabilities":{},"clientInfo":{"name":"claude-ai","version":"0.9.1"}}}
                """).path("result");
        // The decorator delegates the protocol versions: negotiation is unchanged.
        assertThat(init.path("protocolVersion").asString()).isEqualTo("2025-11-25");

        JsonNode ok = post(call(2, "explain_impact_score", "{}"));
        JsonNode frontApiDown = post(call(3, "search_products",
                "{\"query\":\"" + USER_TEXT + "\",\"categoryId\":\"washing-machine\"}"));
        JsonNode badInput = post(call(4, "get_product", "{\"gtin\":\"" + BAD_GTIN + "\"}"));
        JsonNode unknownTool = post(call(5, BAD_TOOL, "{}"));

        assertThat(ok.path("result").path("isError").asBoolean()).isFalse();
        assertThat(frontApiDown.path("result").path("isError").asBoolean()).isTrue();
        assertThat(badInput.path("result").path("isError").asBoolean()).isTrue();
        assertThat(unknownTool.has("error") || unknownTool.path("result").path("isError").asBoolean()).isTrue();

        assertThat(timerCount("explain_impact_score", "ok")).isEqualTo(1);
        assertThat(timerCount("search_products", "frontapi_error")).isEqualTo(1);
        assertThat(timerCount("get_product", "tool_error")).isEqualTo(1);
        assertThat(timerCount("unknown", "tool_error")).isEqualTo(1);
        assertThat(registry.get(FrontApiMetricsInterceptor.METRIC).tag("outcome", "io_error").timers())
                .anySatisfy(timer -> assertThat(timer.count()).isPositive());
        assertThat(registry.get(McpUsageRecorder.INITIALIZE_METRIC).tag("client_name", "claude").counter().count())
                .isEqualTo(1);
        assertThat(registry.get(McpUsageRecorder.TOOL_FRONTAPI_CALLS_METRIC).tag("tool", "search_products")
                .summary().totalAmount()).isPositive();

        await().atMost(Duration.ofSeconds(10)).until(() -> PLAUSIBLE.received().size() == 5);
        List<StubPlausible.Received> requests = PLAUSIBLE.received();
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.headers()).containsEntry("user-agent", "Nudger-MCP-Server/0.1.0")
                    .containsEntry("x-forwarded-for", "127.0.0.1");
            assertThat(request.body()).doesNotContain(USER_TEXT, BAD_GTIN, BAD_TOOL, "Claude-User", "127.0.0.1");
        });
        Map<String, JsonNode> events = requests.stream()
                .map(request -> jsonMapper.readTree(request.body()))
                .collect(Collectors.toMap(event -> event.path("url").asString(), event -> event));
        assertThat(events).containsOnlyKeys("https://nudger.fr/mcp-server/initialize",
                "https://nudger.fr/mcp-server/explain_impact_score", "https://nudger.fr/mcp-server/search_products",
                "https://nudger.fr/mcp-server/get_product", "https://nudger.fr/mcp-server/unknown");

        JsonNode initEvent = events.get("https://nudger.fr/mcp-server/initialize");
        assertThat(initEvent.path("name").asString()).isEqualTo("MCP init");
        assertThat(initEvent.path("props").path("clientName").asString()).isEqualTo("claude");
        assertThat(initEvent.path("props").path("clientVersion").asString()).isEqualTo("0.9.1");
        JsonNode searchEvent = events.get("https://nudger.fr/mcp-server/search_products");
        assertThat(searchEvent.path("name").asString()).isEqualTo("MCP call");
        assertThat(searchEvent.path("domain").asString()).isEqualTo("nudger.fr");
        assertThat(searchEvent.path("interactive").asBoolean(true)).isFalse();
        assertThat(searchEvent.path("props").path("outcome").asString()).isEqualTo("frontapi_error");
        assertThat(searchEvent.path("props").path("client").asString()).isEqualTo("claude");
        assertThat(searchEvent.path("props").path("clientName").asString()).isEqualTo("claude");
        assertThat(searchEvent.path("props").has("category")).isFalse();
        assertThat(events.get("https://nudger.fr/mcp-server/explain_impact_score").path("props").path("outcome")
                .asString()).isEqualTo("ok");
    }

    @Test
    void metricsAreExposedAndSpringBootAdminIsOffByDefault() throws Exception {
        assertThat(context.getBeanNamesForType(ApplicationRegistrator.class)).isEmpty();
        HttpResponse<String> metrics = http.send(HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + port + "/actuator/metrics")).GET().build(),
                HttpResponse.BodyHandlers.ofString());
        assertThat(metrics.statusCode()).isEqualTo(200);
        assertThat(jsonMapper.readTree(metrics.body()).path("names").toString()).contains("mcp.analytics.events");
    }

    private long timerCount(String tool, String outcome) {
        return registry.get(McpUsageRecorder.TOOL_CALLS_METRIC).tag("tool", tool).tag("channel", "claude")
                .tag("outcome", outcome).timer().count();
    }

    private static String call(int id, String tool, String arguments) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
                + "\",\"arguments\":" + arguments + "}}";
    }

    private JsonNode post(String body) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create("http://127.0.0.1:" + port + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("User-Agent", "Claude-User/1.0")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return jsonMapper.readTree(response.body());
    }
}
