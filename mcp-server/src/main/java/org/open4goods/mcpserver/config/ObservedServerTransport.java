package org.open4goods.mcpserver.config;

import java.util.List;
import java.util.Map;

import org.open4goods.mcpserver.client.FrontApiCallTracker;
import org.open4goods.mcpserver.service.ClientChannelResolver;
import org.open4goods.mcpserver.service.McpUsageRecorder;
import org.open4goods.mcpserver.service.McpUsageRecorder.Outcome;
import org.open4goods.mcpserver.service.McpUsageRecorder.ToolCall;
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
import io.modelcontextprotocol.spec.McpStatelessServerTransport;
import reactor.core.publisher.Mono;

/**
 * Decorates the stateless MCP transport to observe every JSON-RPC request the server handles: the one place that
 * sees each {@code initialize} with its {@code clientInfo}, and each {@code tools/call} with its tool, its outcome and
 * its latency, whatever the tool.
 *
 * <p>The server hands its request handler to the transport ({@link #setMcpHandler}); the decorator wraps it. The
 * request reaches the handler already parsed by the transport, so nothing reads the body twice, and the result is
 * seen before it is serialised. The User-Agent is read from the servlet request bound to the thread: the transport
 * calls the handler on the request thread and blocks until it answers.</p>
 *
 * <p>Around a {@code tools/call}, a {@link FrontApiCallTracker} counts the front-api calls of the tool and tells a
 * front-api failure apart from an input error. Observing never changes the answer: a failure of the recorder is
 * logged and ignored.</p>
 */
public class ObservedServerTransport implements McpStatelessServerTransport {

    private static final Logger LOGGER = LoggerFactory.getLogger(ObservedServerTransport.class);

    private final McpStatelessServerTransport delegate;
    private final McpUsageRecorder recorder;

    /**
     * @param delegate the WebMVC stateless transport
     * @param recorder usage metrics and events
     */
    public ObservedServerTransport(McpStatelessServerTransport delegate, McpUsageRecorder recorder) {
        this.delegate = delegate;
        this.recorder = recorder;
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
            String channel = channel(context);
            String userAgent = userAgent();
            long start = System.nanoTime();
            // Opened around the handler call itself and closed when its answer ends: the tool runs either while the
            // handler builds its Mono or when the transport blocks on it, on this thread in both cases.
            FrontApiCallTracker tracker = FrontApiCallTracker.open();
            Mono<JSONRPCResponse> response;
            try {
                response = handler.handleRequest(context, request);
            }
            catch (RuntimeException e) {
                tracker.close();
                record(tool, channel, userAgent, start, tracker, null);
                throw e;
            }
            return response
                    .doOnSuccess(answer -> record(tool, channel, userAgent, start, tracker, answer))
                    .doOnError(error -> record(tool, channel, userAgent, start, tracker, null))
                    .doFinally(signal -> tracker.close());
        }

        private void record(String tool, String channel, String userAgent, long start, FrontApiCallTracker tracker,
                JSONRPCResponse response) {
            try {
                Object result = response == null ? null : response.result();
                recorder.recordToolCall(new ToolCall(tool, channel, userAgent, outcome(response, tracker),
                        System.nanoTime() - start, tracker.calls(), result));
            }
            catch (RuntimeException e) {
                LOGGER.warn("MCP tool call not recorded: {}", e.getClass().getSimpleName());
            }
        }

        private void recordInitialize(McpTransportContext context, Object params) {
            try {
                Object clientInfo = params instanceof Map<?, ?> map ? map.get("clientInfo") : null;
                recorder.recordInitialize(channel(context), string(clientInfo, "name"), string(clientInfo, "version"));
            }
            catch (RuntimeException e) {
                LOGGER.warn("MCP initialize not recorded: {}", e.getClass().getSimpleName());
            }
        }
    }

    /**
     * @param response JSON-RPC response, {@code null} when the call ended without one
     * @param tracker  front-api calls of the call
     * @return {@code ok} when the tool answered; otherwise {@code frontapi_error} when front-api failed meanwhile,
     *         {@code tool_error} when it did not (invalid input, unknown tool, unknown product...)
     */
    static Outcome outcome(JSONRPCResponse response, FrontApiCallTracker tracker) {
        boolean failed = response == null || response.error() != null || isError(response.result());
        if (!failed) {
            return Outcome.OK;
        }
        return tracker.failed() ? Outcome.FRONTAPI_ERROR : Outcome.TOOL_ERROR;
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

    private static String string(Object map, String key) {
        Object value = map instanceof Map<?, ?> values ? values.get(key) : null;
        return value instanceof String text ? text : null;
    }

    private static String userAgent() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        return attributes instanceof ServletRequestAttributes servlet
                ? servlet.getRequest().getHeader(HttpHeaders.USER_AGENT)
                : null;
    }
}
