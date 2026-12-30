package org.open4goods.mcpserver.config;

import java.util.List;
import java.util.Map;

import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;
import org.open4goods.mcpserver.service.ClientChannelResolver;
import org.open4goods.mcpserver.service.LinkService;
import org.open4goods.mcpserver.service.McpUsageRecorder;
import org.open4goods.mcpserver.service.McpUsageRecorder.ToolCall;
import org.open4goods.mcpserver.service.ToolCallBudget;
import org.open4goods.mcpserver.service.ToolOutcome;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpStatelessServerHandler;
import io.modelcontextprotocol.spec.McpSchema;
import io.modelcontextprotocol.spec.McpSchema.CallToolResult;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCNotification;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCRequest;
import io.modelcontextprotocol.spec.McpSchema.JSONRPCResponse;
import io.modelcontextprotocol.spec.McpSchema.TextContent;
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import reactor.core.publisher.Mono;

/**
 * Decorates the stateless MCP transport to observe every JSON-RPC request the server handles: the one place that
 * sees each {@code initialize} with its {@code clientInfo}, and each {@code tools/call} with its tool, its outcome and
 * its latency, whatever the tool.
 *
 * <p>The server hands its request handler to the transport ({@link #setMcpHandler}); the decorator wraps it. The
 * request reaches the handler already parsed by the transport, so nothing reads the body twice, and the result is
 * seen before it is serialised. The transport calls the handler on the request thread and blocks until it answers:
 * the User-Agent and the failure recorded by the tool ({@link ToolOutcome}) are read from the request bound to that
 * thread. The channel and the internal listener flag come from the transport context ({@link McpTransportConfig}).</p>
 *
 * <p>Observing never changes the answer: a failure of the recorder is logged and ignored.</p>
 *
 * <p>It also applies {@link ToolCallBudget} to the {@code tools/call} of the public listener, before the server sees
 * them, for the client {@link RateLimitFilter} identified; exempt clients ({@link ExemptRanges}) have none. A refusal
 * is an {@code isError} tool result rather than an HTTP 429, so that the assistant can read it.</p>
 */
public class ObservedServerTransport implements McpStatelessServerTransport {

    private static final Logger LOGGER = LoggerFactory.getLogger(ObservedServerTransport.class);

    private final McpStatelessServerTransport delegate;
    private final McpUsageRecorder recorder;
    private final ToolCallBudget budget;
    private final LinkService links;
    private final Editions editions;

    /**
     * @param delegate the WebMVC stateless transport
     * @param recorder usage metrics and events
     * @param budget   tool call budget per client address
     * @param links    pages named in a refusal
     * @param editions open editions, to name the one of a call
     */
    public ObservedServerTransport(McpStatelessServerTransport delegate, McpUsageRecorder recorder,
            ToolCallBudget budget, LinkService links, Editions editions) {
        this.delegate = delegate;
        this.recorder = recorder;
        this.budget = budget;
        this.links = links;
        this.editions = editions;
    }

    @Override
    public void setMcpHandler(McpStatelessServerHandler handler) {
        delegate.setMcpHandler(new ObservedHandler(handler));
    }

    @Override
    public void close() {
        delegate.close();
    }

    @Override
    public Mono<Void> closeGracefully() {
        return delegate.closeGracefully();
    }

    @Override
    public List<String> protocolVersions() {
        return delegate.protocolVersions();
    }

    /**
     * Handler that records {@code initialize} and {@code tools/call} around the server's own handler.
     */
    final class ObservedHandler implements McpStatelessServerHandler {

        private final McpStatelessServerHandler handler;

        ObservedHandler(McpStatelessServerHandler handler) {
            this.handler = handler;
        }

        @Override
        public Mono<JSONRPCResponse> handleRequest(McpTransportContext context, JSONRPCRequest request) {
            if (McpSchema.METHOD_INITIALIZE.equals(request.method())) {
                recordInitialize(context, request.params());
                return handler.handleRequest(context, request);
            }
            if (McpSchema.METHOD_TOOLS_CALL.equals(request.method())) {
                return observeToolCall(context, request);
            }
            return handler.handleRequest(context, request);
        }

        @Override
        public Mono<Void> handleNotification(McpTransportContext context, JSONRPCNotification notification) {
            return handler.handleNotification(context, notification);
        }

        private Mono<JSONRPCResponse> observeToolCall(McpTransportContext context, JSONRPCRequest request) {
            String tool = string(request.params(), "name");
            Edition edition = edition(request.params());
            RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
            long start = System.nanoTime();
            ToolCallBudget.Refusal refusal = refusal(attributes);
            if (refusal != null) {
                JSONRPCResponse answer = new JSONRPCResponse(McpSchema.JSONRPC_VERSION, request.id(),
                        new CallToolResult(List.of(new TextContent(message(refusal))), true, null, null), null);
                recorder.recordRefusal(refusal.period());
                record(context, tool, edition, attributes, start, answer, ToolOutcome.RATE_LIMITED);
                return Mono.just(answer);
            }
            Mono<JSONRPCResponse> response;
            try {
                response = handler.handleRequest(context, request);
            }
            catch (RuntimeException e) {
                record(context, tool, edition, attributes, start, null);
                throw e;
            }
            return response
                    .doOnSuccess(answer -> record(context, tool, edition, attributes, start, answer))
                    .doOnError(error -> record(context, tool, edition, attributes, start, null));
        }

        private void record(McpTransportContext context, String tool, Edition edition, RequestAttributes attributes,
                long start, JSONRPCResponse response) {
            record(context, tool, edition, attributes, start, response,
                    outcome(response, ToolOutcome.recordedFailure(attributes), ToolOutcome.returned(attributes)));
        }

        private void record(McpTransportContext context, String tool, Edition edition, RequestAttributes attributes,
                long start, JSONRPCResponse response, ToolOutcome outcome) {
            try {
                recorder.recordToolCall(new ToolCall(tool, edition, channel(context), internal(context),
                        userAgent(attributes), outcome, System.nanoTime() - start,
                        response == null ? null : response.result()));
            }
            catch (RuntimeException e) {
                LOGGER.warn("MCP tool call not recorded: {}", e.getClass().getSimpleName());
            }
        }

        private void recordInitialize(McpTransportContext context, Object params) {
            try {
                Object clientInfo = params instanceof Map<?, ?> map ? map.get("clientInfo") : null;
                recorder.recordInitialize(channel(context), internal(context), string(clientInfo, "name"),
                        string(clientInfo, "version"));
            }
            catch (RuntimeException e) {
                LOGGER.warn("MCP initialize not recorded: {}", e.getClass().getSimpleName());
            }
        }
    }

    /**
     * @param attributes attributes of the request that carried the call
     * @return why the call is refused; {@code null} when it is accepted, or has no budget: an exempt client, or the
     *         internal listener, whose requests {@link RateLimitFilter} does not identify
     */
    private ToolCallBudget.Refusal refusal(RequestAttributes attributes) {
        Object client = attributes == null ? null
                : attributes.getAttribute(RateLimitFilter.CLIENT_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        return client instanceof RateLimitFilter.Client(String key, boolean exempt) && !exempt
                ? budget.tryAcquire(key) : null;
    }

    /** Facts only, as every text handed to agents: the limit, when it ends, the open data, the contact. */
    private String message(ToolCallBudget.Refusal refusal) {
        String limit = switch (refusal.period()) {
            case MINUTE -> "Limite atteinte : " + refusal.limit() + " appels d'outils par minute et par adresse. "
                    + "Prochain appel possible dans " + refusal.retryAfterSeconds() + " s.";
            case DAY -> "Limite atteinte : " + refusal.limit() + " appels d'outils par jour et par adresse. "
                    + "Prochain appel possible à partir de minuit, heure de Paris.";
        };
        return limit + " Données ouvertes de Nudger : " + links.openDataUrl()
                + " ; contact pour un usage plus important : " + links.contactUrl();
    }

    /**
     * @param response        JSON-RPC response, {@code null} when the call ended without one
     * @param recordedFailure failure recorded by the tool layer, {@code null} when none
     * @param returned        whether the tool returned a result
     * @return {@code ok} when the tool answered; else the recorded failure; else {@code internal_error} when the tool
     *         returned yet the call failed (the SDK rejected its result against the {@code outputSchema}) or the call
     *         ended without a response; else {@code input_error}, a refusal by the SDK before the tool ran (unknown
     *         tool, arguments against the schema)
     */
    static ToolOutcome outcome(JSONRPCResponse response, ToolOutcome recordedFailure, boolean returned) {
        if (response != null && response.error() == null && !isError(response.result())) {
            return ToolOutcome.OK;
        }
        if (recordedFailure != null) {
            return recordedFailure;
        }
        return response == null || returned ? ToolOutcome.INTERNAL_ERROR : ToolOutcome.INPUT_ERROR;
    }

    /**
     * @param params parameters of the call
     * @return the open edition the call asks for, {@code null} for any other value: the event never holds it
     */
    private Edition edition(Object params) {
        Object arguments = params instanceof Map<?, ?> map ? map.get("arguments") : null;
        Object tag = arguments instanceof Map<?, ?> map ? map.get("edition") : null;
        return tag == null || tag instanceof String ? editions.find((String) tag).orElse(null) : null;
    }

    private static boolean isError(Object result) {
        if (result instanceof CallToolResult toolResult) {
            return Boolean.TRUE.equals(toolResult.isError());
        }
        return result instanceof Map<?, ?> map && Boolean.TRUE.equals(map.get("isError"));
    }

    private static String channel(McpTransportContext context) {
        Object channel = context == null ? null : context.get(ClientChannelResolver.CONTEXT_KEY);
        return channel instanceof String value ? value : ClientChannelResolver.UNKNOWN_CLIENT;
    }

    private static boolean internal(McpTransportContext context) {
        return context != null && Boolean.TRUE.equals(context.get(McpTransportConfig.INTERNAL_CONTEXT_KEY));
    }

    private static String string(Object map, String key) {
        Object value = map instanceof Map<?, ?> values ? values.get(key) : null;
        return value instanceof String text ? text : null;
    }

    private static String userAgent(RequestAttributes attributes) {
        return attributes instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getHeader(HttpHeaders.USER_AGENT)
                : null;
    }
}
