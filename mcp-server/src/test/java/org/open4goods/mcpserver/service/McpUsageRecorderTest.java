package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.service.McpUsageRecorder.Outcome;
import org.open4goods.mcpserver.service.McpUsageRecorder.ToolCall;
import org.open4goods.mcpserver.service.PlausibleEventSender.UsageEvent;
import org.springframework.cache.concurrent.ConcurrentMapCacheManager;
import org.springframework.cache.interceptor.SimpleKey;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a tool call and an {@code initialize} become: metrics with closed tag values, and Plausible events that carry
 * no argument, no user text and no raw client identity.
 */
class McpUsageRecorderTest {

    private static final String USER_TEXT = "lave-linge silencieux pour mon studio";
    private static final Set<String> PROPS = Set.of("tool", "client", "clientName", "outcome", "category", "results",
            "links", "latency", "frontApiCalls");

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final List<UsageEvent> events = new ArrayList<>();
    private McpUsageRecorder recorder;

    @BeforeEach
    void setUp() {
        McpServerProperties properties = new McpServerProperties();
        properties.setKnownClients(List.of("claude", "chatgpt", "cursor", "vscode"));
        JsonMapper jsonMapper = JsonMapper.builder().build();
        // Builds each event at once, as the sender thread would, and keeps it.
        PlausibleEventSender sender = new PlausibleEventSender(properties, registry, jsonMapper, "test") {
            @Override
            public boolean isEnabled() {
                return true;
            }

            @Override
            public boolean submit(Supplier<UsageEvent> event) {
                events.add(event.get());
                return true;
            }
        };
        recorder = new McpUsageRecorder(registry, sender, new McpClientNames(properties), jsonMapper,
                () -> Set.of("search_products", "get_product", "list_categories", "explain_impact_score"),
                () -> Set.of("washing-machine", "tv"));
    }

    @Test
    void searchCallGivesBucketsAndTheCoveredCategoryOnly() {
        String result = """
                {"categoryId":"washing-machine","products":[
                  {"gtin":1,"bestOffer":{"merchant":"m","price":300.0,"link":"https://nudger.fr/contrib/t?from=/mcp/claude"}},
                  {"gtin":2,"bestOffer":{"merchant":"m","price":310.0}},
                  {"gtin":3}],
                 "note":"Aucun produit pour « %s »"}
                """.formatted(USER_TEXT);

        recorder.recordToolCall(new ToolCall("search_products", "claude", "Claude-User/1.0 (+https://claude.ai)",
                Outcome.OK, TimeUnit.MILLISECONDS.toNanos(150), 1, textResult(result, false)));

        UsageEvent event = events.getFirst();
        assertThat(event.name()).isEqualTo("MCP call");
        assertThat(event.path()).isEqualTo("search_products");
        assertThat(event.props()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "tool", "search_products",
                "client", "claude",
                "clientName", "claude",
                "outcome", "ok",
                "category", "washing-machine",
                "results", "2-5",
                "links", "true",
                "latency", "<200ms",
                "frontApiCalls", "1"));
        assertThat(timerCount("search_products", "claude", "ok")).isEqualTo(1);
        assertThat(registry.get(McpUsageRecorder.TOOL_FRONTAPI_CALLS_METRIC).tag("tool", "search_products")
                .summary().totalAmount()).isEqualTo(1);
    }

    @Test
    void frontApiFailureIsRecordedWithoutResultDetails() {
        recorder.recordToolCall(new ToolCall("search_products", "autre", null, Outcome.FRONTAPI_ERROR,
                TimeUnit.SECONDS.toNanos(3), 2,
                textResult("Nudger est momentanément indisponible, réessaie dans quelques minutes.", true)));

        assertThat(events.getFirst().props()).containsEntry("outcome", "frontapi_error")
                .containsEntry("results", "0")
                .containsEntry("links", "false")
                .containsEntry("latency", "1-5s")
                .containsEntry("clientName", "other")
                .doesNotContainKey("category");
        assertThat(timerCount("search_products", "autre", "frontapi_error")).isEqualTo(1);
    }

    @Test
    void echoedUnknownCategoryIsNeverSent() {
        // A search in an unknown category echoes the agent's value: it must not reach Plausible.
        String result = """
                {"categoryId":"%s","products":[],"note":"Catégorie non couverte par Nudger."}
                """.formatted(USER_TEXT);

        recorder.recordToolCall(new ToolCall("search_products", "chatgpt", "openai-mcp/1.0.0", Outcome.OK,
                TimeUnit.MILLISECONDS.toNanos(1500), 1, textResult(result, false)));

        Map<String, String> props = events.getFirst().props();
        assertThat(props).containsEntry("category", "uncovered").containsEntry("results", "0")
                .containsEntry("clientName", "chatgpt").containsEntry("latency", "1-5s");
        assertThat(props.keySet()).isSubsetOf(PROPS);
        assertThat(props.values()).noneMatch(value -> value.contains("silencieux") || value.contains("lave-linge"));
    }

    @Test
    void unknownToolNameIsReplaced() {
        recorder.recordToolCall(new ToolCall(USER_TEXT, "claude", "Claude-User", Outcome.TOOL_ERROR,
                TimeUnit.MILLISECONDS.toNanos(5), 0, null));

        assertThat(events.getFirst().path()).isEqualTo(McpUsageRecorder.UNKNOWN_TOOL);
        assertThat(events.getFirst().props()).containsEntry("tool", "unknown").containsEntry("outcome", "tool_error");
        assertThat(timerCount("unknown", "claude", "tool_error")).isEqualTo(1);
    }

    @Test
    void singleAnswerToolsCountOneResultAndProductCategory() {
        String sheet = """
                {"product":{"gtin":1,"categoryId":"tv","categoryCovered":true,
                  "bestOffer":{"merchant":"m","price":499.0,"link":"https://nudger.fr/contrib/t?from=/mcp/cursor"}}}
                """;

        recorder.recordToolCall(new ToolCall("get_product", "cursor", "cursor-vscode/1.0", Outcome.OK,
                TimeUnit.MILLISECONDS.toNanos(6000), 12, textResult(sheet, false)));

        assertThat(events.getFirst().props()).containsEntry("results", "1")
                .containsEntry("category", "tv")
                .containsEntry("links", "true")
                .containsEntry("clientName", "cursor")
                .containsEntry("latency", ">5s")
                .containsEntry("frontApiCalls", "10+");
    }

    @Test
    void initializeKeepsOnlyTheClientFamilyAndASanitisedVersion() {
        recorder.recordInitialize("claude", "claude-ai <Jean Dupont>", "0.9.1 \"beta\"; rm -rf");

        assertThat(registry.get(McpUsageRecorder.INITIALIZE_METRIC).tag("client_name", "claude").counter().count())
                .isEqualTo(1);
        UsageEvent event = events.getFirst();
        assertThat(event.name()).isEqualTo("MCP init");
        assertThat(event.path()).isEqualTo("initialize");
        assertThat(event.props()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "client", "claude",
                "clientName", "claude",
                "clientVersion", "0.9.1betarm-rf"));
    }

    @Test
    void unrecognisedClientIsOther() {
        recorder.recordInitialize("autre", "Jean's private assistant", null);

        assertThat(registry.get(McpUsageRecorder.INITIALIZE_METRIC).tag("client_name", "other").counter().count())
                .isEqualTo(1);
        assertThat(events.getFirst().props()).containsEntry("clientName", "other")
                .containsEntry("clientVersion", "unknown");
    }

    @Test
    void coveredCategoriesAreReadFromTheCacheWithoutLoadingIt() {
        ConcurrentMapCacheManager cacheManager = new ConcurrentMapCacheManager(McpUsageRecorder.CATEGORIES_CACHE);
        assertThat(McpUsageRecorder.cachedCoveredCategories(cacheManager)).isEmpty();

        // FrontApiClient.categories() takes no argument: Spring caches it under SimpleKey.EMPTY.
        cacheManager.getCache(McpUsageRecorder.CATEGORIES_CACHE).put(SimpleKey.EMPTY, List.of(
                new Category("washing-machine", true, 1, null, null, null, null),
                new Category("dark-launch", false, 2, null, null, null, null)));

        assertThat(McpUsageRecorder.cachedCoveredCategories(cacheManager)).containsExactly("washing-machine");
    }

    @Test
    void bucketsCoverTheirBounds() {
        assertThat(List.of(0, 1, 2, 5, 6, 10, 11, 20, 21).stream().map(McpUsageRecorder::countBucket))
                .containsExactly("0", "1", "2-5", "2-5", "6-10", "6-10", "11-20", "11-20", ">20");
        assertThat(List.of(0L, 199L, 200L, 999L, 1000L, 5000L, 5001L).stream()
                .map(millis -> McpUsageRecorder.latencyBucket(TimeUnit.MILLISECONDS.toNanos(millis))))
                .containsExactly("<200ms", "<200ms", "200ms-1s", "200ms-1s", "1-5s", "1-5s", ">5s");
    }

    private long timerCount(String tool, String channel, String outcome) {
        return registry.get(McpUsageRecorder.TOOL_CALLS_METRIC)
                .tag("tool", tool).tag("channel", channel).tag("outcome", outcome)
                .timer().count();
    }

    private static CallToolResult textResult(String text, boolean error) {
        return new CallToolResult(List.of(new TextContent(text)), error, null, null);
    }
}
