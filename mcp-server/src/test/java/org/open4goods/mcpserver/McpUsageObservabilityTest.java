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
import org.open4goods.mcpserver.service.StubHttpServer;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.util.TestSocketUtils;

import de.codecentric.boot.admin.client.registration.ApplicationRegistrator;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Boots the server as prod (the only profile that sends events) with Plausible pointed at a stub, front-api
 * unreachable and the internal listener on, then speaks MCP over HTTP: the transport decorator records
 * {@code initialize} and every {@code tools/call} with the right outcome, in Micrometer and in Plausible, without any
 * argument of the calls; internal calls stay out of Plausible. The budget of four tool calls per address refuses the
 * fifth.
 */
@ActiveProfiles("prod")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = { "mcp.front-api-url=http://127.0.0.1:1", "mcp.analytics.plausible.enabled=true",
                "mcp.internal-listener.enabled=true", "mcp.rate-limit.tool-calls-per-minute=4",
                "mcp.rate-limit.anthropic-ranges=198.51.100.0/24" })
class McpUsageObservabilityTest {

    private static final StubHttpServer PLAUSIBLE = StubHttpServer.start();
    private static final int INTERNAL_PORT = TestSocketUtils.findAvailableTcpPort();
    private static final String USER_TEXT = "QUERY_TEXT_lave_linge_silencieux";
    private static final String BAD_GTIN = "GTIN_TEXT_123";
    private static final String BAD_TOOL = "TOOL_TEXT_drop";
    private static final String BAD_EDITION = "EDITION_TEXT";

    @LocalServerPort
    private int port;

    @Autowired
    private MeterRegistry registry;

    @Autowired
    private ApplicationContext context;

    private final HttpClient http = HttpClient.newHttpClient();
    private final JsonMapper jsonMapper = JsonMapper.builder().build();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry properties) {
        properties.add("mcp.analytics.plausible.host", PLAUSIBLE::host);
        properties.add("mcp.internal-listener.port", () -> INTERNAL_PORT);
    }

    @AfterAll
    static void stopPlausible() {
        PLAUSIBLE.close();
    }

    @Test
    void recordsInitAndToolCallsWithTheirOutcomeAndNoArgument() throws Exception {
        JsonNode init = post(port, """
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-11-25",
                 "capabilities":{},"clientInfo":{"name":"claude-ai","version":"0.9.1"}}}
                """).path("result");
        // The decorator delegates the protocol versions: negotiation is unchanged.
        assertThat(init.path("protocolVersion").asString()).isEqualTo("2025-11-25");

        JsonNode ok = post(port, call(2, "explain_impact_score", "{}"));
        JsonNode frontApiDown = post(port, call(3, "search_products",
                "{\"query\":\"" + USER_TEXT + "\",\"categoryId\":\"washing-machine\"}"));
        // Refused by the SDK against the gtin pattern of the inputSchema, before the tool runs.
        JsonNode badInput = post(port, call(4, "get_product", "{\"gtin\":\"" + BAD_GTIN + "\"}"));
        JsonNode unknownTool = post(port, call(5, BAD_TOOL, "{}"));
        // The Question pages agent, through the internal listener: metrics only.
        JsonNode internal = post(INTERNAL_PORT, call(6, "explain_impact_score", "{}"));

        // The budget of 4 calls is spent: initialize and tools/list do not use it and still pass, the fifth call is
        // refused before front-api, an exempt address (given by Caddy) is served.
        long frontApiCalls = frontApiCalls();
        assertThat(post(port, "{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/list\"}").path("result").path("tools")
                .isEmpty()).isFalse();
        JsonNode refused = post(port, call(8, "list_categories",
                "{\"edition\":\"" + BAD_EDITION + "\"}"));
        assertThat(refused.path("id").asInt()).isEqualTo(8);
        assertThat(refused.has("error")).isFalse();
        assertThat(refused.path("result").path("isError").asBoolean()).isTrue();
        assertThat(refused.path("result").path("content").path(0).path("text").asString())
                .startsWith("Limite atteinte : 4 appels d'outils par minute et par adresse. Prochain appel possible dans ")
                .endsWith(" s. Données ouvertes de Nudger : https://nudger.fr/opendata ; contact pour un usage plus "
                        + "important : https://nudger.fr/contact");
        assertThat(frontApiCalls()).isEqualTo(frontApiCalls);
        assertThat(timerCount("list_categories", "claude", "rate_limited")).isEqualTo(1);
        assertThat(registry.get(McpUsageRecorder.REFUSALS_METRIC).tag("period", "minute").counter().count())
                .isEqualTo(1);
        post(port, call(9, "compare_products", "{\"gtins\":[\"4242005321452\",\"4242005999999\"]}"),
                "X-Real-Ip", "198.51.100.9");
        assertThat(timerCount("compare_products", "claude", "unavailable")).isEqualTo(1);
        // A closed edition and a value that is not a tag, refused by the tool, and a value over the bound of the schema, refused by the SDK.
        post(port, call(10, "price_advice", "{\"gtin\":\"4242005321452\",\"edition\":\"de-AT\"}"),
                "X-Real-Ip", "198.51.100.9");
        post(port, call(12, "list_category_filters", "{\"categoryId\":\"tv\",\"edition\":\"fr_FR\"}"),
                "X-Real-Ip", "198.51.100.9");
        post(port, call(11, "find_used_alternatives", "{\"gtin\":\"4242005321452\",\"edition\":\"" + BAD_EDITION
                + "x".repeat(40) + "\"}"), "X-Real-Ip", "198.51.100.9");

        assertThat(ok.path("result").path("isError").asBoolean()).isFalse();
        assertThat(internal.path("result").path("isError").asBoolean()).isFalse();
        assertThat(frontApiDown.path("result").path("isError").asBoolean()).isTrue();
        assertThat(badInput.path("result").path("isError").asBoolean()).isTrue();
        assertThat(unknownTool.has("error") || unknownTool.path("result").path("isError").asBoolean()).isTrue();

        assertThat(timerCount("explain_impact_score", "claude", "ok")).isEqualTo(1);
        assertThat(timerCount("explain_impact_score", "internal", "ok")).isEqualTo(1);
        assertThat(timerCount("search_products", "claude", "unavailable")).isEqualTo(1);
        assertThat(timerCount("get_product", "claude", "input_error")).isEqualTo(1);
        assertThat(timerCount("unknown", "claude", "input_error")).isEqualTo(1);
        assertThat(registry.get(FrontApiMetricsInterceptor.METRIC).tag("outcome", "io_error").timers())
                .anySatisfy(timer -> assertThat(timer.count()).isPositive());
        assertThat(registry.get(McpUsageRecorder.INITIALIZE_METRIC).tag("client_name", "claude")
                .tag("channel", "claude").counter().count()).isEqualTo(1);

        await().atMost(Duration.ofSeconds(10)).until(() -> PLAUSIBLE.received().size() == 10);
        List<StubHttpServer.Received> requests = PLAUSIBLE.received();
        assertThat(requests).allSatisfy(request -> {
            assertThat(request.headers()).containsEntry("user-agent", "Nudger-MCP-Server/0.1.0")
                    .containsEntry("x-forwarded-for", "127.0.0.1");
            assertThat(request.body()).doesNotContain(USER_TEXT, BAD_GTIN, BAD_TOOL, BAD_EDITION, "de-AT", "fr_FR",
                    "Claude-User", "127.0.0.1", "198.51.100", "internal");
        });
        Map<String, JsonNode> events = requests.stream()
                .map(request -> jsonMapper.readTree(request.body()))
                .collect(Collectors.toMap(event -> event.path("url").asString(), event -> event));
        assertThat(events).containsOnlyKeys("https://mcp.nudger.fr/initialize",
                "https://mcp.nudger.fr/explain_impact_score", "https://mcp.nudger.fr/search_products",
                "https://mcp.nudger.fr/get_product", "https://mcp.nudger.fr/unknown",
                "https://mcp.nudger.fr/list_categories", "https://mcp.nudger.fr/compare_products",
                "https://mcp.nudger.fr/price_advice", "https://mcp.nudger.fr/find_used_alternatives",
                "https://mcp.nudger.fr/list_category_filters");
        assertThat(events.get("https://mcp.nudger.fr/compare_products").path("props").path("edition").asString())
                .isEqualTo("fr-FR");
        for (String refusedEdition : List.of("price_advice", "find_used_alternatives", "list_categories",
                "list_category_filters")) {
            assertThat(events.get("https://mcp.nudger.fr/" + refusedEdition).path("props").path("edition").asString())
                    .as(refusedEdition).isEqualTo("uncovered");
        }

        JsonNode initEvent = events.get("https://mcp.nudger.fr/initialize");
        assertThat(initEvent.path("name").asString()).isEqualTo("MCP init");
        assertThat(initEvent.path("props").path("clientName").asString()).isEqualTo("claude");
        assertThat(initEvent.path("props").path("clientVersion").asString()).isEqualTo("0.9.1");
        JsonNode searchEvent = events.get("https://mcp.nudger.fr/search_products");
        assertThat(searchEvent.path("name").asString()).isEqualTo("MCP call");
        assertThat(searchEvent.path("domain").asString()).isEqualTo("mcp.nudger.fr");
        assertThat(searchEvent.path("interactive").asBoolean(true)).isFalse();
        assertThat(searchEvent.path("props").path("outcome").asString()).isEqualTo("unavailable");
        assertThat(searchEvent.path("props").path("client").asString()).isEqualTo("claude");
        assertThat(searchEvent.path("props").path("clientName").asString()).isEqualTo("claude");
        assertThat(searchEvent.path("props").has("category")).isFalse();
        JsonNode explainEvent = events.get("https://mcp.nudger.fr/explain_impact_score");
        assertThat(explainEvent.path("props").path("outcome").asString()).isEqualTo("ok");
        // Read from the structuredContent of the answer, as the tools publish an outputSchema.
        assertThat(explainEvent.path("props").path("results").asString()).isEqualTo("1");
        assertThat(explainEvent.path("props").path("links").asString()).isEqualTo("false");
        assertThat(events.get("https://mcp.nudger.fr/get_product").path("props").path("outcome").asString())
                .isEqualTo("input_error");
        assertThat(events.get("https://mcp.nudger.fr/list_categories").path("props").path("outcome").asString())
                .isEqualTo("rate_limited");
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

    private long frontApiCalls() {
        return registry.get(FrontApiMetricsInterceptor.METRIC).timers().stream().mapToLong(Timer::count).sum();
    }

    private long timerCount(String tool, String channel, String outcome) {
        return registry.get(McpUsageRecorder.TOOL_CALLS_METRIC).tag("tool", tool).tag("channel", channel)
                .tag("outcome", outcome).timer().count();
    }

    private static String call(int id, String tool, String arguments) {
        return "{\"jsonrpc\":\"2.0\",\"id\":" + id + ",\"method\":\"tools/call\",\"params\":{\"name\":\"" + tool
                + "\",\"arguments\":" + arguments + "}}";
    }

    private JsonNode post(int targetPort, String body, String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                URI.create("http://127.0.0.1:" + targetPort + "/mcp?client=claude"))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, text/event-stream")
                .header("User-Agent", "Claude-User/1.0")
                .POST(HttpRequest.BodyPublishers.ofString(body));
        if (headers.length > 0) {
            builder.headers(headers);
        }
        HttpRequest request = builder.build();
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
        assertThat(response.statusCode()).isEqualTo(200);
        return jsonMapper.readTree(response.body());
    }
}
