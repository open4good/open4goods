package org.open4goods.mcpserver.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.edition.Editions;
import org.open4goods.mcpserver.service.LinkService;
import org.open4goods.mcpserver.service.McpUsageRecorder;
import org.open4goods.mcpserver.service.ToolCallBudget;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCNotification;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCRequest;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import reactor.core.publisher.Mono;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * The budget of tool calls with its default figures, from the HTTP request to the MCP server's handler: the real
 * filter identifies the client, the real transport decorator applies the budget. Only the time and the MCP server
 * behind them are replaced; the wiring over HTTP is tested by {@code McpUsageObservabilityTest}.
 */
class ToolCallBudgetTest {

    private static final ZoneId PARIS = ZoneId.of("Europe/Paris");
    private static final String SCRIPT = "203.0.113.7";
    private static final String ANTHROPIC = "198.51.100.9";
    private static final String CLOUDFLARE_EDGE = "192.0.2.1";

    private final AtomicReference<Instant> now = new AtomicReference<>(paris("2026-12-28T10:00:00"));
    private final AtomicInteger served = new AtomicInteger();
    private RateLimitFilter filter;
    private McpStatelessServerHandler handler;

    @BeforeEach
    void setUp() {
        McpServerProperties properties = new McpServerProperties();
        properties.getRateLimit().setAnthropicRanges(List.of("198.51.100.0/24"));
        properties.getRateLimit().setCloudflareRanges(List.of(CLOUDFLARE_EDGE + "/32"));
        // The test clock drives both the minute and the day.
        Clock clock = Mockito.mock(Clock.class);
        Mockito.when(clock.instant()).thenAnswer(call -> now.get());
        Mockito.when(clock.getZone()).thenReturn(PARIS);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        filter = new RateLimitFilter(properties, new ClientIpResolver(properties),
                new ExemptRanges(properties, JsonMapper.builder().build(), clock, registry), this::nanos);
        AtomicReference<McpStatelessServerHandler> decorated = new AtomicReference<>();
        McpStatelessServerTransport delegate = new McpStatelessServerTransport() {

            @Override
            public void setMcpHandler(McpStatelessServerHandler mcpHandler) {
                decorated.set(mcpHandler);
            }

            @Override
            public Mono<Void> closeGracefully() {
                return Mono.empty();
            }
        };
        new ObservedServerTransport(delegate, Mockito.mock(McpUsageRecorder.class),
                new ToolCallBudget(properties, clock, this::nanos), new LinkService(new Editions(properties)),
                new Editions(properties))
                .setMcpHandler(new CountingServer());
        handler = decorated.get();
    }

    @Test
    void the31stCallOfAMinuteIsRefusedUntilTheNextOne() throws Exception {
        assertThat(accepted(SCRIPT, 30)).isEqualTo(30);
        forward(18);

        assertThat(call(SCRIPT)).isEqualTo("Limite atteinte : 30 appels d'outils par minute et par adresse. "
                + "Prochain appel possible dans 42 s. Données ouvertes de Nudger : https://nudger.fr/opendata ; "
                + "contact pour un usage plus important : https://nudger.fr/contact");
        assertThat(served).hasValue(30);
        assertThat(call("203.0.113.8")).as("another address").isNull();

        forward(42);
        assertThat(accepted(SCRIPT, 31)).isEqualTo(30);
    }

    @Test
    void the301stCallOfADayIsRefusedUntilMidnightInParis() throws Exception {
        now.set(paris("2026-12-28T00:00:30"));
        for (int minute = 0; minute < 10; minute++) {
            // The refused calls of each minute do not use the day's budget.
            assertThat(accepted(SCRIPT, 35)).isEqualTo(30);
            forward(60);
        }

        assertThat(call(SCRIPT)).isEqualTo("Limite atteinte : 300 appels d'outils par jour et par adresse. "
                + "Prochain appel possible à partir de minuit, heure de Paris. Données ouvertes de Nudger : "
                + "https://nudger.fr/opendata ; contact pour un usage plus important : https://nudger.fr/contact");
        assertThat(served).hasValue(300);

        // 23:59:50 in Paris, almost a day after the last accepted call. These refused calls do not use the minute's
        // budget, whose window is still open after midnight.
        now.set(paris("2026-12-28T23:59:50"));
        assertThat(accepted(SCRIPT, 40)).isZero();
        forward(10);
        assertThat(accepted(SCRIPT, 31)).isEqualTo(30);
    }

    @Test
    void theAssistantsAddressesHaveNoBudget() throws Exception {
        // One range of the settings (Anthropic), one of OpenAI's list, read from the copy of the JAR.
        for (String assistant : List.of(ANTHROPIC, firstOpenAiAddress())) {
            served.set(0);
            for (int minute = 0; minute < 4; minute++) {
                assertThat(accepted(assistant, 100)).as("minute %d", minute).isEqualTo(100);
                forward(60);
            }
            assertThat(served).hasValue(400);
        }
    }

    @Test
    void aForgedAddressIsNotExempt() throws Exception {
        for (String header : List.of("X-Real-Ip", "CF-Connecting-IP", "X-Forwarded-For")) {
            forward(60);
            assertThat(accepted(SCRIPT, 31, Map.of(header, ANTHROPIC))).as("untrusted peer, %s", header).isEqualTo(30);
        }
        // Behind Caddy, only the header of a Cloudflare edge gives the client.
        forward(60);
        assertThat(accepted("127.0.0.1", 31, Map.of("X-Real-Ip", SCRIPT, "CF-Connecting-IP", ANTHROPIC,
                "X-Forwarded-For", ANTHROPIC))).isEqualTo(30);
        forward(60);
        assertThat(accepted("127.0.0.1", 31, Map.of("X-Real-Ip", CLOUDFLARE_EDGE, "CF-Connecting-IP", ANTHROPIC)))
                .isEqualTo(31);
    }

    @Test
    void anAssistantsUserAgentOrChannelIsNotExempt() throws Exception {
        assertThat(accepted(SCRIPT, 31, Map.of("User-Agent", "Claude-User/1.0"))).isEqualTo(30);
        // Every request of this test carries ?client=claude.
    }

    @Test
    void twoAddressesOfOneIpv6Slash64ShareOneBudget() throws Exception {
        assertThat(accepted("2001:db8:1:2::1", 20)).isEqualTo(20);
        assertThat(accepted("2001:db8:1:2:aaaa::2", 20)).isEqualTo(10);
        assertThat(accepted("2001:db8:1:3::1", 20)).isEqualTo(20);
    }

    @Test
    void onlyToolCallsUseTheBudget() throws Exception {
        for (int i = 0; i < 40; i++) {
            assertThat(send(SCRIPT, Map.of(), i % 2 == 0 ? "initialize" : "tools/list").error()).isNull();
        }
        assertThat(accepted(SCRIPT, 31)).isEqualTo(30);
    }

    @Test
    void concurrentCallsNeverExceedTheBudget() throws Exception {
        try (ExecutorService threads = Executors.newFixedThreadPool(16)) {
            List<Callable<String>> calls = Collections.nCopies(200, () -> call(SCRIPT));
            int accepted = 0;
            for (var result : threads.invokeAll(calls)) {
                accepted += result.get() == null ? 1 : 0;
            }
            assertThat(accepted).isEqualTo(30);
        }
        assertThat(served).hasValue(30);
    }

    private int accepted(String peer, int calls) throws Exception {
        return accepted(peer, calls, Map.of());
    }

    private int accepted(String peer, int calls, Map<String, String> headers) throws Exception {
        int accepted = 0;
        for (int i = 0; i < calls; i++) {
            accepted += refusal(send(peer, headers, "tools/call")) == null ? 1 : 0;
        }
        return accepted;
    }

    /** The refusal text of one tool call, {@code null} when it is accepted. */
    private String call(String peer) throws Exception {
        return refusal(send(peer, Map.of(), "tools/call"));
    }

    private static String refusal(JSONRPCResponse response) {
        CallToolResult result = (CallToolResult) response.result();
        return Boolean.TRUE.equals(result.isError()) ? ((TextContent) result.content().getFirst()).text() : null;
    }

    private JSONRPCResponse send(String peer, Map<String, String> headers, String method) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setServletPath("/mcp");
        request.setQueryString("client=claude");
        request.setRemoteAddr(peer);
        headers.forEach(request::addHeader);
        AtomicReference<JSONRPCResponse> answer = new AtomicReference<>();
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, (servletRequest, servletResponse) -> {
            RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
            try {
                answer.set(handler.handleRequest(McpTransportContext.create(Map.of()),
                        new JSONRPCRequest("2.0", method, 1, Map.of("name", "get_product"))).block());
            }
            finally {
                RequestContextHolder.resetRequestAttributes();
            }
        });
        assertThat(response.getStatus()).isEqualTo(200);
        return answer.get();
    }

    private static String firstOpenAiAddress() {
        JsonNode list = JsonMapper.builder().build()
                .readTree(ToolCallBudgetTest.class.getResourceAsStream("/chatgpt-connectors.json"));
        return list.path("prefixes").path(0).path("ipv4Prefix").asString().split("/")[0];
    }

    private void forward(int seconds) {
        now.updateAndGet(instant -> instant.plusSeconds(seconds));
    }

    private long nanos() {
        return now.get().getEpochSecond() * 1_000_000_000L;
    }

    private static Instant paris(String dateTime) {
        return ZonedDateTime.parse(dateTime + "+01:00[Europe/Paris]").toInstant();
    }

    /** The MCP server behind the decorator: answers everything and counts the tool calls it gets. */
    private final class CountingServer implements McpStatelessServerHandler {

        @Override
        public Mono<JSONRPCResponse> handleRequest(McpTransportContext context, JSONRPCRequest request) {
            if (request.method().equals("tools/call")) {
                served.incrementAndGet();
            }
            return Mono.just(new JSONRPCResponse("2.0", request.id(),
                    new CallToolResult(List.of(new TextContent("ok")), false, null, null), null));
        }

        @Override
        public Mono<Void> handleNotification(McpTransportContext context, JSONRPCNotification notification) {
            return Mono.empty();
        }
    }
}
