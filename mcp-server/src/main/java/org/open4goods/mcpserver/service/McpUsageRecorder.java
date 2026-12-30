package org.open4goods.mcpserver.service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Collectors;

import org.open4goods.mcpserver.client.dto.FrontApiDtos.Category;
import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.service.PlausibleEventSender.UsageEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cache.Cache;
import org.springframework.cache.CacheManager;
import org.springframework.stereotype.Service;

import io.micrometer.core.instrument.Counter;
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
 * <li>{@code initialize}: the client family ({@link McpClientNames}), its version when it is plain numbers, and the
 * install channel;</li>
 * <li>{@code tools/call}: the tool (a registered tool name, else {@value #UNKNOWN_TOOL}), the channel, the client
 * family read from the User-Agent, the {@link ToolOutcome}, the latency (metrics only), the edition applied (events
 * only) and, from the result the agent received, the number of results, whether merchant links were handed out and the
 * covered category.</li>
 * </ul>
 *
 * <p>Calls through the internal listener (internal agents, ADR 0023) are not product usage: their metrics carry
 * {@code channel=internal} and they send no event.</p>
 *
 * <p>Never recorded: the arguments of a tool (the user's text, GTINs, filters), the raw {@code categoryId} or
 * {@code edition} given by the agent, the client's address, its raw User-Agent or {@code clientInfo}, the content of a
 * result. Metric tags and event properties only take values from closed lists.</p>
 *
 * <p>The event is built on the request thread, so the queue of {@link PlausibleEventSender} holds a few short
 * strings per event, never a tool result.</p>
 */
@Service
public class McpUsageRecorder {

    /** Timer of the tool calls, tags {@code tool}, {@code channel} and {@code outcome}. */
    public static final String TOOL_CALLS_METRIC = "mcp.tool.calls";

    /** Counter of the {@code initialize} requests, tags {@code client_name} and {@code channel}. */
    public static final String INITIALIZE_METRIC = "mcp.initialize";

    /** Counter of the tool calls refused by {@link ToolCallBudget}, tag {@code period} ({@code minute}, {@code day}). */
    public static final String REFUSALS_METRIC = "mcp.ratelimit.refusals";

    /** Plausible event (goal) of a tool call. */
    public static final String CALL_EVENT = "MCP call";

    /** Plausible event (goal) of an {@code initialize}. */
    public static final String INIT_EVENT = "MCP init";

    /** Tool name of a call to a tool the server does not have. */
    public static final String UNKNOWN_TOOL = "unknown";

    /** Channel tag of the calls received by the internal listener. */
    public static final String INTERNAL_CHANNEL = "internal";

    /** Category of a result whose category is not covered by Nudger. */
    static final String UNCOVERED_CATEGORY = "uncovered";

    /** Edition of a call for an unknown or closed edition. */
    static final String UNCOVERED_EDITION = "uncovered";

    /** Cache of {@code FrontApiClient.categories(edition)}, read without loading it nor counting a cache get. */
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
            "find_used_alternatives", "usedOffers",
            "find_better_alternatives", "alternatives");

    private static final String USED_ALTERNATIVES = "find_used_alternatives";

    private final MeterRegistry registry;
    private final PlausibleEventSender sender;
    private final McpClientNames clientNames;
    private final JsonMapper jsonMapper;
    private final Supplier<Set<String>> toolNames;
    private final Function<Edition, Set<String>> coveredCategories;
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
                edition -> cachedCoveredCategories(cacheManager, edition));
    }

    /**
     * @param registry          meter registry
     * @param sender            Plausible events
     * @param clientNames       client families
     * @param jsonMapper        JSON mapper, reads tool results
     * @param toolNames         names of the registered tools
     * @param coveredCategories covered category ids of an edition known without calling front-api, possibly empty
     */
    McpUsageRecorder(MeterRegistry registry, PlausibleEventSender sender, McpClientNames clientNames,
            JsonMapper jsonMapper, Supplier<Set<String>> toolNames,
            Function<Edition, Set<String>> coveredCategories) {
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
     * @param internal         whether it came through the internal listener
     * @param rawClientName    {@code clientInfo.name}, possibly {@code null}
     * @param rawClientVersion {@code clientInfo.version}, possibly {@code null}
     */
    public void recordInitialize(String channel, boolean internal, String rawClientName, String rawClientVersion) {
        String clientName = clientNames.family(rawClientName);
        String clientVersion = McpClientNames.version(rawClientVersion);
        String channelTag = internal ? INTERNAL_CHANNEL : channel;
        Counter.builder(INITIALIZE_METRIC)
                .description("MCP initialize requests by client family")
                .tag("client_name", clientName)
                .tag("channel", channelTag)
                .register(registry)
                .increment();
        LOGGER.info("MCP initialize by client {} {} on channel {}", clientName, clientVersion, channelTag);
        if (internal || !sender.isEnabled()) {
            return;
        }
        Map<String, String> props = new LinkedHashMap<>();
        props.put("client", channel);
        props.put("clientName", clientName);
        props.put("clientVersion", clientVersion);
        sender.submit(new UsageEvent(INIT_EVENT, "initialize", props));
    }

    /**
     * Records a finished {@code tools/call}.
     *
     * @param call the observed call
     */
    public void recordToolCall(ToolCall call) {
        String tool = knownTool(call.toolName());
        Timer.builder(TOOL_CALLS_METRIC)
                .description("MCP tool calls, from the JSON-RPC request to its response")
                .tag("tool", tool)
                .tag("channel", call.internal() ? INTERNAL_CHANNEL : call.channel())
                .tag("outcome", call.outcome().tag())
                .register(registry)
                .record(call.latencyNanos(), TimeUnit.NANOSECONDS);
        if (!call.internal() && sender.isEnabled()) {
            sender.submit(callEvent(tool, call));
        }
    }

    /**
     * Counts a tool call refused by {@link ToolCallBudget}, on top of its {@link #recordToolCall(ToolCall)}.
     *
     * @param period the spent budget
     */
    public void recordRefusal(ToolCallBudget.Period period) {
        Counter.builder(REFUSALS_METRIC)
                .description("MCP tool calls refused by the budget per client address")
                .tag("period", period.tag())
                .register(registry)
                .increment();
    }

    /**
     * @param tool registered tool name
     * @param call observed call
     * @return the {@value #CALL_EVENT} event
     */
    UsageEvent callEvent(String tool, ToolCall call) {
        JsonNode result = call.outcome() == ToolOutcome.OK ? readResult(call.result()) : null;
        Map<String, String> props = new LinkedHashMap<>();
        props.put("tool", tool);
        props.put("client", call.channel());
        props.put("clientName", clientNames.family(call.userAgent()));
        props.put("outcome", call.outcome().tag());
        props.put("edition", call.edition() == null ? UNCOVERED_EDITION : call.edition().tag());
        String category = category(result, call.edition());
        if (category != null) {
            props.put("category", category);
        }
        props.put("results", countBucket(results(tool, result, call.outcome())));
        props.put("links", Boolean.toString(hasLink(result, 0)));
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
    private String category(JsonNode result, Edition edition) {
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
        Set<String> covered = coveredCategories.apply(edition);
        if (covered.isEmpty()) {
            return null;
        }
        return covered.contains(categoryId.stringValue()) ? categoryId.stringValue() : UNCOVERED_CATEGORY;
    }

    private static int results(String tool, JsonNode result, ToolOutcome outcome) {
        if (outcome != ToolOutcome.OK) {
            return 0;
        }
        String list = RESULT_LISTS.get(tool);
        if (list == null) {
            return 1;
        }
        JsonNode items = result == null ? null : result.get(list);
        int count = items != null && items.isArray() ? items.size() : 0;
        if (USED_ALTERNATIVES.equals(tool) && result != null && result.path("product").path("bestOffer").isObject()) {
            // The best used offer is the product's bestOffer: usedOffers only lists the next ones.
            count++;
        }
        return count;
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

    private static Set<String> registeredTools(ObjectProvider<McpStatelessSyncServer> server) {
        McpStatelessSyncServer mcpServer = server.getIfAvailable();
        return mcpServer == null ? Set.of()
                : mcpServer.listTools().stream().map(Tool::name).collect(Collectors.toUnmodifiableSet());
    }

    /**
     * Peeks at the {@code categories} cache of {@code FrontApiClient} through its native map: never a front-api call
     * from here, and no {@code cache.gets} hit or miss, so the hit ratio stays the tools' own. The edition is the only
     * argument of {@code categories(edition)}, so Spring caches it under the edition itself.
     */
    static Set<String> cachedCoveredCategories(CacheManager cacheManager, Edition edition) {
        Cache cache = cacheManager.getCache(CATEGORIES_CACHE);
        Object value = cache == null || edition == null ? null : peek(cache.getNativeCache(), edition);
        if (!(value instanceof List<?> categories)) {
            return Set.of();
        }
        return categories.stream()
                .filter(Category.class::isInstance)
                .map(Category.class::cast)
                .filter(category -> category.id() != null && !Boolean.FALSE.equals(category.enabled()))
                .map(Category::id)
                .collect(Collectors.toUnmodifiableSet());
    }

    /** {@code Map.get} on Caffeine's map view records no statistics, unlike {@code Cache.getIfPresent}. */
    private static Object peek(Object nativeCache, Edition edition) {
        if (nativeCache instanceof com.github.benmanes.caffeine.cache.Cache<?, ?> caffeine) {
            return caffeine.asMap().get(edition);
        }
        return nativeCache instanceof Map<?, ?> map ? map.get(edition) : null;
    }

    /**
     * One finished {@code tools/call}, as the transport saw it.
     *
     * @param toolName     tool name requested by the agent, possibly unknown or {@code null}
     * @param edition      edition applied, {@code null} when the call asked for an unknown or closed one
     * @param channel      install channel, already a closed value
     * @param internal     whether it came through the internal listener
     * @param userAgent    raw User-Agent of the HTTP request, reduced to a family before any use
     * @param outcome      outcome
     * @param latencyNanos time from the request to the response
     * @param result       JSON-RPC result ({@link CallToolResult}), possibly {@code null}; read on the request thread,
     *                     never kept
     */
    public record ToolCall(String toolName, Edition edition, String channel, boolean internal, String userAgent,
            ToolOutcome outcome, long latencyNanos, Object result) {
    }
}
