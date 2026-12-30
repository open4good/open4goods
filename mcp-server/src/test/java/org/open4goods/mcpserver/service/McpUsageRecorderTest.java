package org.open4goods.mcpserver.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.groups.Tuple.tuple;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.service.McpUsageRecorder.ToolCall;
import org.open4goods.mcpserver.service.PlausibleEventSender.UsageEvent;
import org.springframework.cache.caffeine.CaffeineCacheManager;
import org.springframework.mock.env.MockEnvironment;

import com.github.benmanes.caffeine.cache.Caffeine;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import tools.jackson.databind.json.JsonMapper;

/**
 * What a tool call and an {@code initialize} become: metrics with closed tag values, and Plausible events that carry
 * no argument, no user text and no raw client identity; nothing at all for the internal listener.
 */
class McpUsageRecorderTest {

    private static final String USER_TEXT = "lave-linge silencieux pour mon studio";
    private static final Set<String> PROPS = Set.of("tool", "client", "clientName", "outcome", "category", "results",
            "links", "edition");

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final List<UsageEvent> events = new ArrayList<>();
    private McpUsageRecorder recorder;

    @BeforeEach
    void setUp() {
        McpServerProperties properties = new McpServerProperties();
        properties.setKnownClients(List.of("claude", "chatgpt", "cursor", "vscode"));
        JsonMapper jsonMapper = JsonMapper.builder().build();
        // Keeps each submitted event, as the queue would.
        PlausibleEventSender sender = new PlausibleEventSender(properties, new MockEnvironment(), registry, jsonMapper,
                "test") {
            @Override
            public boolean isEnabled() {
                return true;
            }

            @Override
            public boolean submit(UsageEvent event) {
                events.add(event);
                return true;
            }
        };
        recorder = new McpUsageRecorder(registry, sender, new McpClientNames(properties), jsonMapper,
                () -> Set.of("search_products", "get_product", "list_categories", "explain_impact_score",
                        "find_used_alternatives", "find_better_alternatives"),
                edition -> edition == Edition.FR_FR ? Set.of("washing-machine", "tv") : Set.of("washing-machine"));
    }

    @Test
    void betterAlternativesCountTheirAlternativesAndLinks() {
        recorder.recordToolCall(call("find_better_alternatives", "claude", null, ToolOutcome.OK, 120, structuredResult("""
                {"reference":{"gtin":"4242005321452","categoryId":"washing-machine","bestOffer":{"merchant":"m",
                 "condition":"neuf","price":249.0}},"categoryId":"washing-machine",
                 "appliedFilters":{"impactScoreAbove":6.0,"maxPrice":298.8,"priceRule":"r"},
                 "alternatives":[
                  {"product":{"gtin":"3701542106164","bestOffer":{"merchant":"m","condition":"neuf","price":279.99,
                   "link":"https://nudger.fr/contrib/t?from=/mcp/claude"}},"impactScoreGain":6.1},
                  {"product":{"gtin":"3615993780838"},"impactScoreGain":3.7}],
                 "rankedBy":"ImpactScore décroissant","note":"n"}
                """)));
        // A reference without rating: no alternative, its own link still counts.
        recorder.recordToolCall(call("find_better_alternatives", "claude", null, ToolOutcome.OK, 40, structuredResult("""
                {"reference":{"gtin":"4242005777777","categoryId":"wine-cooler","bestOffer":{"merchant":"m",
                 "condition":"neuf","price":499.0,"link":"https://nudger.fr/contrib/w?from=/mcp/claude"}},
                 "categoryId":"wine-cooler","alternatives":[],"note":"Aucune alternative"}
                """)));

        assertThat(events).extracting(event -> event.props().get("tool"), event -> event.props().get("results"),
                event -> event.props().get("links"), event -> event.props().get("category")).containsExactly(
                        tuple("find_better_alternatives", "2-5", "true", "washing-machine"),
                        tuple("find_better_alternatives", "0", "true", "uncovered"));
        assertThat(timerCount("find_better_alternatives", "claude", "ok")).isEqualTo(2);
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

        recorder.recordToolCall(call("search_products", "claude", "Claude-User/1.0 (+https://claude.ai)",
                ToolOutcome.OK, 150, textResult(result, false)));

        UsageEvent event = events.getFirst();
        assertThat(event.name()).isEqualTo("MCP call");
        assertThat(event.path()).isEqualTo("search_products");
        assertThat(event.props()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "tool", "search_products",
                "client", "claude",
                "clientName", "claude",
                "outcome", "ok",
                "edition", "fr-FR",
                "category", "washing-machine",
                "results", "2-5",
                "links", "true"));
        assertThat(timerCount("search_products", "claude", "ok")).isEqualTo(1);
    }

    @Test
    void structuredResultsGiveTheirCountAndLinks() {
        // As the SDK sends them since the tools publish an outputSchema: the text copy aside, structuredContent read.
        recorder.recordToolCall(call("search_products", "claude", null, ToolOutcome.OK, 90, structuredResult("""
                {"categoryId":"washing-machine","products":[
                  {"gtin":"4242005321452","bestOffer":{"merchant":"m","condition":"neuf","price":300.0,
                   "link":"https://nudger.fr/contrib/t?from=/mcp/claude"}},
                  {"gtin":"4242005999999","bestOffer":{"merchant":"m","condition":"neuf","price":310.0}}]}
                """)));
        recorder.recordToolCall(call("get_product", "claude", null, ToolOutcome.OK, 90, structuredResult("""
                {"product":{"gtin":"0684910432559","categoryId":"tv","bestOffer":{"merchant":"m","condition":"neuf",
                 "price":199.0,"link":"https://nudger.fr/contrib/t?from=/mcp/claude"}},"newOffers":[],"usedOffers":[]}
                """)));
        // The only used offer is the product's bestOffer, which usedOffers no longer repeats: one result.
        recorder.recordToolCall(call("find_used_alternatives", "claude", null, ToolOutcome.OK, 90, structuredResult("""
                {"product":{"gtin":"4242005321452","categoryId":"washing-machine","bestOffer":{"merchant":"m",
                 "condition":"occasion","price":389.0,"link":"https://nudger.fr/contrib/u?from=/mcp/claude"}},
                 "usedOffers":[]}
                """)));

        assertThat(events).extracting(event -> event.props().get("tool"), event -> event.props().get("results"),
                event -> event.props().get("links"), event -> event.props().get("category")).containsExactly(
                        tuple("search_products", "2-5", "true", "washing-machine"),
                        tuple("get_product", "1", "true", "tv"),
                        tuple("find_used_alternatives", "1", "true", "washing-machine"));
    }

    @Test
    void unavailableFrontApiIsRecordedWithoutResultDetails() {
        recorder.recordToolCall(call("search_products", "autre", null, ToolOutcome.UNAVAILABLE, 3000,
                textResult("Nudger est très sollicité, réessaie dans une minute.", true)));

        assertThat(events.getFirst().props()).containsEntry("outcome", "unavailable")
                .containsEntry("results", "0")
                .containsEntry("links", "false")
                .containsEntry("clientName", "other")
                .doesNotContainKey("category");
        assertThat(timerCount("search_products", "autre", "unavailable")).isEqualTo(1);
    }

    @Test
    void echoedUnknownCategoryIsNeverSent() {
        // A search in an unknown category echoes the agent's value: it must not reach Plausible.
        String result = """
                {"categoryId":"%s","products":[],"note":"Catégorie non couverte par Nudger."}
                """.formatted(USER_TEXT);

        recorder.recordToolCall(call("search_products", "chatgpt", "openai-mcp/1.0.0", ToolOutcome.OK, 1500,
                textResult(result, false)));

        Map<String, String> props = events.getFirst().props();
        assertThat(props).containsEntry("category", "uncovered").containsEntry("results", "0")
                .containsEntry("clientName", "chatgpt");
        assertThat(props.keySet()).isSubsetOf(PROPS);
        assertThat(props.values()).noneMatch(value -> value.contains("silencieux") || value.contains("lave-linge"));
    }

    @Test
    void theEditionAppliedIsSentAndARefusedOneIsUncovered() {
        String result = "{\"categoryId\":\"tv\",\"products\":[]}";
        for (Edition edition : Arrays.asList(Edition.FR_BE, null)) {
            recorder.recordToolCall(new ToolCall("search_products", edition, "claude", false, null,
                    edition == null ? ToolOutcome.INPUT_ERROR : ToolOutcome.OK, 1, textResult(result, false)));
        }

        // The category is checked against those of the same edition: tv is only covered in France here.
        assertThat(events).extracting(event -> event.props().get("edition"), event -> event.props().get("category"))
                .containsExactly(tuple("fr-BE", "uncovered"), tuple("uncovered", null));
    }

    @Test
    void unknownToolNameIsReplaced() {
        recorder.recordToolCall(call(USER_TEXT, "claude", "Claude-User", ToolOutcome.INPUT_ERROR, 5, null));

        assertThat(events.getFirst().path()).isEqualTo(McpUsageRecorder.UNKNOWN_TOOL);
        assertThat(events.getFirst().props()).containsEntry("tool", "unknown").containsEntry("outcome", "input_error");
        assertThat(timerCount("unknown", "claude", "input_error")).isEqualTo(1);
    }

    @Test
    void singleAnswerToolsCountOneResultAndProductCategory() {
        String sheet = """
                {"product":{"gtin":1,"categoryId":"tv","categoryCovered":true,
                  "bestOffer":{"merchant":"m","price":499.0,"link":"https://nudger.fr/contrib/t?from=/mcp/cursor"}}}
                """;

        recorder.recordToolCall(call("get_product", "cursor", "cursor-vscode/1.0", ToolOutcome.OK, 6000,
                textResult(sheet, false)));

        assertThat(events.getFirst().props()).containsEntry("results", "1")
                .containsEntry("category", "tv")
                .containsEntry("links", "true")
                .containsEntry("clientName", "cursor");
    }

    @Test
    void internalCallsAreMetricsOnlyOnTheInternalChannel() {
        recorder.recordToolCall(new ToolCall("get_product", Edition.FR_FR, "autre", true, "claude-code/2.0", ToolOutcome.OK,
                TimeUnit.MILLISECONDS.toNanos(20), textResult("{\"product\":{}}", false)));
        recorder.recordInitialize("autre", true, "claude-code", "2.0.1");

        assertThat(events).isEmpty();
        assertThat(timerCount("get_product", "internal", "ok")).isEqualTo(1);
        assertThat(registry.get(McpUsageRecorder.INITIALIZE_METRIC).tag("client_name", "claude")
                .tag("channel", "internal").counter().count()).isEqualTo(1);
    }

    @Test
    void initializeKeepsOnlyTheClientFamilyAndANumericVersion() {
        recorder.recordInitialize("claude", false, "claude-ai <Jean Dupont>", "0.9.1");
        recorder.recordInitialize("claude", false, "claude-ai", "0.9.1 \"beta\"; Jean");

        assertThat(registry.get(McpUsageRecorder.INITIALIZE_METRIC).tag("client_name", "claude")
                .tag("channel", "claude").counter().count()).isEqualTo(2);
        UsageEvent event = events.getFirst();
        assertThat(event.name()).isEqualTo("MCP init");
        assertThat(event.path()).isEqualTo("initialize");
        assertThat(event.props()).containsExactlyInAnyOrderEntriesOf(Map.of(
                "client", "claude",
                "clientName", "claude",
                "clientVersion", "0.9.1"));
        assertThat(events.get(1).props()).containsEntry("clientVersion", "unknown");
    }

    @Test
    void unrecognisedClientIsOther() {
        recorder.recordInitialize("autre", false, "Jean's private assistant", null);

        assertThat(registry.get(McpUsageRecorder.INITIALIZE_METRIC).tag("client_name", "other").counter().count())
                .isEqualTo(1);
        assertThat(events.getFirst().props()).containsEntry("clientName", "other")
                .containsEntry("clientVersion", "unknown");
    }

    @Test
    void coveredCategoriesAreReadFromTheCacheWithoutLoadingNorCountingIt() {
        CaffeineCacheManager cacheManager = new CaffeineCacheManager(McpUsageRecorder.CATEGORIES_CACHE);
        cacheManager.setCaffeine(Caffeine.newBuilder().recordStats());
        assertThat(McpUsageRecorder.cachedCoveredCategories(cacheManager, Edition.FR_FR)).isEmpty();

        // Read back through the real cache proxy in CategoryCacheTest: the edition is the only argument, hence the key.
        cacheManager.getCache(McpUsageRecorder.CATEGORIES_CACHE).put(Edition.FR_FR, List.of(
                new Category("washing-machine", true, 1, null, null, null, null),
                new Category("dark-launch", false, 2, null, null, null, null)));

        assertThat(McpUsageRecorder.cachedCoveredCategories(cacheManager, Edition.FR_FR)).containsExactly("washing-machine");
        assertThat(McpUsageRecorder.cachedCoveredCategories(cacheManager, Edition.FR_BE)).isEmpty();
        com.github.benmanes.caffeine.cache.Cache<?, ?> nativeCache = (com.github.benmanes.caffeine.cache.Cache<?, ?>)
                cacheManager.getCache(McpUsageRecorder.CATEGORIES_CACHE).getNativeCache();
        assertThat(nativeCache.stats().requestCount()).isZero();
    }

    @Test
    void countBucketsCoverTheirBounds() {
        assertThat(List.of(0, 1, 2, 5, 6, 10, 11, 20, 21).stream().map(McpUsageRecorder::countBucket))
                .containsExactly("0", "1", "2-5", "2-5", "6-10", "6-10", "11-20", "11-20", ">20");
    }

    private static ToolCall call(String tool, String channel, String userAgent, ToolOutcome outcome, long millis,
            CallToolResult result) {
        return new ToolCall(tool, Edition.FR_FR, channel, false, userAgent, outcome,
                TimeUnit.MILLISECONDS.toNanos(millis), result);
    }

    private long timerCount(String tool, String channel, String outcome) {
        return registry.get(McpUsageRecorder.TOOL_CALLS_METRIC)
                .tag("tool", tool).tag("channel", channel).tag("outcome", outcome)
                .timer().count();
    }

    private static CallToolResult structuredResult(String json) {
        Object structured = JsonMapper.builder().build().readValue(json, Map.class);
        return new CallToolResult(List.of(new TextContent("{}")), false, structured, null);
    }

    private static CallToolResult textResult(String text, boolean error) {
        return new CallToolResult(List.of(new TextContent(text)), error, null, null);
    }
}
