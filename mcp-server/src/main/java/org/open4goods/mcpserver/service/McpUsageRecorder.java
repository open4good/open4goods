package org.open4goods.mcpserver.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.service.PlausibleEventSender.UsageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.cache.interceptor.SimpleKey;
import org.springframework.stereotype.Service;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.DistributionSummary;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.modelcontextprotocol.server.McpStatelessSyncServer;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.Content;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpSchema.Tool;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Records MCP usage: Micrometer metrics for operations, Plausible events for the product (ADR 0022, amendment of
 * 2026-11-28; reading guide in {@code docs/operations/mcp-usage.md}).
 *
 * <p>What is recorded, and only that:</p>
 * <ul>
 * <li>{@code initialize}: the client family ({@link McpClientNames}), its sanitised version and the install channel;</li>
 * <li>{@code tools/call}: the tool (a registered tool name, else {@value #UNKNOWN_TOOL}), the channel, the client
 * family read from the User-Agent, the outcome, the latency, the number of front-api calls and, from the result
 * the agent received, the number of results, whether merchant links were handed out and the covered category.</li>
 * </ul>
 *
 * <p>Never recorded: the arguments of a tool (the user's text, GTINs, filters), the raw {@code categoryId} given by
 * the agent, the client's address, its raw User-Agent or {@code clientInfo}, the content of a result. Metric tags only
 * take values from closed lists.</p>
 */
@Service
public class McpUsageRecorder {

    /** Timer of the tool calls, tags {@code tool}, {@code channel} and {@code outcome}. */
    public static final String TOOL_CALLS_METRIC = "mcp.tool.calls";

    /** Distribution of the front-api calls made by one tool call, tag {@code tool}. */
    public static final String TOOL_FRONTAPI_CALLS_METRIC = "mcp.tool.frontapi.calls";

    /** Counter of the {@code initialize} requests, tag {@code client_name}. */
    public static final String INITIALIZE_METRIC = "mcp.initialize";

    /** Plausible event (goal) of a tool call. */
    public static final String CALL_EVENT = "MCP call";

    /** Plausible event (goal) of an {@code initialize}. */
    public static final String INIT_EVENT = "MCP init";

    /** Tool name of a call to a tool the server does not have. */
    public static final String UNKNOWN_TOOL = "unknown";

    /** Category of a result whose category is not covered by Nudger. */
    static final String UNCOVERED_CATEGORY = "uncovered";

    /** Cache of {@code FrontApiClient.categories()}, read without ever loading it. */
    static final String CATEGORIES_CACHE = "categories";

    private static final Logger LOGGER = LoggerFactory.getLogger(McpUsageRecorder.class);

    /** Results larger than this are not read for the event (tool results weigh about 20 KB at most). */
    private static final int MAX_READ_RESULT = 512 * 1024;

    /** List of the result counted as its results; any other successful tool answers one result. */
    private static final Map<String, String> RESULT_LISTS = Map.of(
            "search_products", "products",
            "compare_products", "products",
            "list_categories", "categories",
            "list_category_filters", "filters",
            "find_used_alternatives", "usedOffers");

    private final MeterRegistry registry;
    private final PlausibleEventSender sender;
    private final McpClientNames clientNames;
    private final JsonMapper jsonMapper;
    private final Supplier<Set<String>> toolNames;
    private final Supplier<Set<String>> coveredCategories;
    private volatile Set<String> knownTools = Set.of();

    /**
     * @param registry     meter registry
     * @param sender       Plausible events
     * @param clientNames  client families
     * @param jsonMapper   Boot JSON mapper, reads tool results
     * @param cacheManager holds the covered categories once a tool has read them
     * @param server       MCP server, lists the registered tools (resolved lazily: it depends on the transport)
     */
    @Autowired
    public McpUsageRecorder(MeterRegistry registry, PlausibleEventSender sender, McpClientNames clientNames,
            JsonMapper jsonMapper, CacheManager cacheManager, ObjectProvider<McpStatelessSyncServer> server) {
        this(registry, sender, clientNames, jsonMapper, () -> registeredTools(server),
                () -> cachedCoveredCategories(cacheManager));
    }

    /**
     * @param registry          meter registry
     * @param sender            Plausible events
     * @param clientNames       client families
     * @param jsonMapper        JSON mapper, reads tool results
     * @param toolNames         names of the registered tools
     * @param coveredCategories covered category ids known without calling front-api, possibly empty
     */
    McpUsageRecorder(MeterRegistry registry, PlausibleEventSender sender, McpClientNames clientNames,
            JsonMapper jsonMapper, Supplier<Set<String>> toolNames, Supplier<Set<String>> coveredCategories) {
        this.registry = registry;
        this.sender = sender;
        this.clientNames = clientNames;
        this.jsonMapper = jsonMapper;
        this.toolNames = toolNames;
        this.coveredCategories = coveredCategories;
    }

    /**
     * Records an {@code initialize} request.
     *
     * @param channel          install channel ({@code ?client=}), already a closed value
     * @param rawClientName    {@code clientInfo.name}, possibly {@code null}
     * @param rawClientVersion {@code clientInfo.version}, possibly {@code null}
     */
    public void recordInitialize(String channel, String rawClientName, String rawClientVersion) {
        String clientName = clientNames.family(rawClientName);
        String clientVersion = McpClientNames.version(rawClientVersion);
        Counter.builder(INITIALIZE_METRIC)
                .description("MCP initialize requests by client family")
                .tag("client_name", clientName)
                .register(registry)
                .increment();
        LOGGER.info("MCP initialize by client {} {} on channel {}", clientName, clientVersion, channel);
        Map<String, String> props = new LinkedHashMap<>();
        props.put("client", channel);
        props.put("clientName", clientName);
        props.put("clientVersion", clientVersion);
        sender.submit(() -> new UsageEvent(INIT_EVENT, "initialize", props));
    }

    /**
     * Records a finished {@code tools/call}. Metrics are recorded at once; the event is built later, on the sender
     * thread.
     *
     * @param call the observed call
     */
    public void recordToolCall(ToolCall call) {
        String tool = knownTool(call.toolName());
        Timer.builder(TOOL_CALLS_METRIC)
                .description("MCP tool calls, from the JSON-RPC request to its response")
                .tag("tool", tool)
                .tag("channel", call.channel())
                .tag("outcome", call.outcome().tag())
                .register(registry)
                .record(call.latencyNanos(), TimeUnit.NANOSECONDS);
        DistributionSummary.builder(TOOL_FRONTAPI_CALLS_METRIC)
                .description("front-api HTTP calls made by one MCP tool call")
                .tag("tool", tool)
                .register(registry)
                .record(call.frontApiCalls());
        if (sender.isEnabled()) {
            String clientName = clientNames.family(call.userAgent());
            sender.submit(() -> callEvent(tool, clientName, call));
        }
    }

    /**
     * @param tool       registered tool name
     * @param clientName client family
     * @param call       observed call
     * @return the {@value #CALL_EVENT} event
     */
    UsageEvent callEvent(String tool, String clientName, ToolCall call) {
        JsonNode result = call.outcome() == Outcome.OK ? readResult(call.result()) : null;
        Map<String, String> props = new LinkedHashMap<>();
        props.put("tool", tool);
        props.put("client", call.channel());
        props.put("clientName", clientName);
        props.put("outcome", call.outcome().tag());
        String category = category(result);
        if (category != null) {
            props.put("category", category);
        }
        props.put("results", countBucket(results(tool, result, call.outcome())));
        props.put("links", Boolean.toString(hasLink(result, 0)));
        props.put("latency", latencyBucket(call.latencyNanos()));
        props.put("frontApiCalls", call.frontApiCalls() >= 10 ? "10+" : Integer.toString(call.frontApiCalls()));
        return new UsageEvent(CALL_EVENT, tool, props);
    }

    private String knownTool(String rawName) {
        if (rawName == null) {
            return UNKNOWN_TOOL;
        }
        Set<String> tools = knownTools;
        if (tools.isEmpty()) {
            tools = Set.copyOf(toolNames.get());
            knownTools = tools;
        }
        return tools.contains(rawName) ? rawName : UNKNOWN_TOOL;
    }

    private JsonNode readResult(Object result) {
        if (!(result instanceof CallToolResult toolResult)) {
            return null;
        }
        try {
            if (toolResult.structuredContent() != null) {
                return jsonMapper.valueToTree(toolResult.structuredContent());
            }
            List<Content> content = toolResult.content() == null ? List.of() : toolResult.content();
            for (Content part : content) {
                if (part instanceof TextContent text && text.text() != null && text.text().length() <= MAX_READ_RESULT) {
                    return jsonMapper.readTree(text.text());
                }
            }
        }
        catch (RuntimeException e) {
            // Not JSON: the event goes without result details.
        }
        return null;
    }

    /**
     * The covered category of the result: its {@code categoryId}, else its product's. A value that is not a covered
     * category is {@value #UNCOVERED_CATEGORY}: a search in an unknown category echoes the agent's raw value.
     */
    private String category(JsonNode result) {
        if (result == null || !result.isObject()) {
            return null;
        }
        JsonNode categoryId = result.get("categoryId");
        if (categoryId == null || !categoryId.isString()) {
            JsonNode product = result.get("product");
            categoryId = product == null || !product.isObject() ? null : product.get("categoryId");
        }
        if (categoryId == null || !categoryId.isString()) {
            return null;
        }
        Set<String> covered = coveredCategories.get();
        if (covered.isEmpty()) {
            return null;
        }
        return covered.contains(categoryId.stringValue()) ? categoryId.stringValue() : UNCOVERED_CATEGORY;
    }

    private static int results(String tool, JsonNode result, Outcome outcome) {
        if (outcome != Outcome.OK) {
            return 0;
        }
        String list = RESULT_LISTS.get(tool);
        if (list == null) {
            return 1;
        }
        JsonNode items = result == null ? null : result.get(list);
        return items != null && items.isArray() ? items.size() : 0;
    }

    /** Whether the result holds a merchant link: {@code link} is the field of an offer ({@code OfferView}). */
    private static boolean hasLink(JsonNode node, int depth) {
        if (node == null || depth > 8) {
            return false;
        }
        if (node.isObject()) {
            JsonNode link = node.get("link");
            if (link != null && link.isString() && !link.stringValue().isBlank()) {
                return true;
            }
        }
        if (node.isContainer()) {
            for (JsonNode child : node.values()) {
                if (hasLink(child, depth + 1)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * @param count number of results
     * @return {@code 0}, {@code 1}, {@code 2-5}, {@code 6-10}, {@code 11-20} or {@code >20}
     */
    static String countBucket(int count) {
        if (count <= 1) {
            return Integer.toString(Math.max(count, 0));
        }
        if (count <= 5) {
            return "2-5";
        }
        if (count <= 10) {
            return "6-10";
        }
        return count <= 20 ? "11-20" : ">20";
    }

    /**
     * @param nanos latency
     * @return {@code <200ms}, {@code 200ms-1s}, {@code 1-5s} or {@code >5s}
     */
    static String latencyBucket(long nanos) {
        long millis = TimeUnit.NANOSECONDS.toMillis(nanos);
        if (millis < 200) {
            return "<200ms";
        }
        if (millis < 1000) {
            return "200ms-1s";
        }
        return millis <= 5000 ? "1-5s" : ">5s";
    }

    private static Set<String> registeredTools(ObjectProvider<McpStatelessSyncServer> server) {
        McpStatelessSyncServer mcpServer = server.getIfAvailable();
        return mcpServer == null ? Set.of()
                : mcpServer.listTools().stream().map(Tool::name).collect(Collectors.toUnmodifiableSet());
    }

    /** Peeks at the {@code categories} cache of {@code FrontApiClient}: never a front-api call from here. */
    static Set<String> cachedCoveredCategories(CacheManager cacheManager) {
        Cache cache = cacheManager.getCache(CATEGORIES_CACHE);
        Cache.ValueWrapper value = cache == null ? null : cache.get(SimpleKey.EMPTY);
        if (value == null || !(value.get() instanceof List<?> categories)) {
            return Set.of();
        }
        return categories.stream()
                .filter(Category.class::isInstance)
                .map(Category.class::cast)
                .filter(category -> category.id() != null && !Boolean.FALSE.equals(category.enabled()))
                .map(Category::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** Outcome of a tool call, the {@code outcome} tag and property. */
    public enum Outcome {

        /** The tool answered. */
        OK("ok"),

        /** The tool answered an error ({@code isError}) or the call failed, front-api being fine. */
        TOOL_ERROR("tool_error"),

        /** The call failed and front-api failed during it (unreachable, unavailable or refusing the token). */
        FRONTAPI_ERROR("frontapi_error");

        private final String tag;

        Outcome(String tag) {
            this.tag = tag;
        }

        /**
         * @return the tag value
         */
        public String tag() {
            return tag;
        }
    }

    /**
     * One finished {@code tools/call}, as the transport saw it.
     *
     * @param toolName      tool name requested by the agent, possibly unknown or {@code null}
     * @param channel       install channel, already a closed value
     * @param userAgent     raw User-Agent of the HTTP request, reduced to a family before any use
     * @param outcome       outcome
     * @param latencyNanos  time from the request to the response
     * @param frontApiCalls front-api HTTP calls made meanwhile
     * @param result        JSON-RPC result ({@link CallToolResult}), possibly {@code null}
     */
    public record ToolCall(String toolName, String channel, String userAgent, Outcome outcome, long latencyNanos,
            int frontApiCalls, Object result) {
    }
}
