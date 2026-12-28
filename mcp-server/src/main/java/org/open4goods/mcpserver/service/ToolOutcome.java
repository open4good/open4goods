package org.open4goods.mcpserver.service;

import org.open4goods.mcpserver.exception.InvalidInputException;
import org.open4goods.mcpserver.exception.NotFoundException;
import org.open4goods.mcpserver.exception.UnavailableException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;

import io.modelcontextprotocol.spec.McpError;

/**
 * Outcome of an MCP tool call, the {@code outcome} tag of {@code mcp.tool.calls} and property of the {@code MCP call}
 * event.
 *
 * <p>A failed tool reaches the transport as an {@code isError} text only. So that the outcome follows the failure
 * class rather than its text, {@code NudgerTools.guard} records the failure in a request attribute
 * ({@link #recordFailure(Throwable)}), which the transport observer reads once the call ends. The tool runs on the
 * request thread; a stateless MCP request carries one JSON-RPC message, so the request is the call.</p>
 */
public enum ToolOutcome {

    /** The tool answered. */
    OK("ok"),

    /**
     * The agent's input is invalid or unknown ({@link InvalidInputException}, {@link NotFoundException}), or the SDK
     * refused the call before the tool ran (unknown tool, arguments not matching the schema).
     */
    INPUT_ERROR("input_error"),

    /** front-api is unreachable, unavailable or refusing the token, or its bulkhead is full ({@code BUSY}). */
    UNAVAILABLE("unavailable"),

    /** The client address spent its budget ({@link ToolCallBudget}): the tool did not run. */
    RATE_LIMITED("rate_limited"),

    /**
     * The server failed: an unexpected exception, a request front-api rejected as malformed, or a result the SDK
     * rejected against the tool's {@code outputSchema}.
     */
    INTERNAL_ERROR("internal_error");

    /** Request attribute holding the failure recorded by the tool layer. */
    static final String ATTRIBUTE = ToolOutcome.class.getName();

    /** Request attribute set when the tool returned a result. */
    static final String RETURNED_ATTRIBUTE = ToolOutcome.class.getName() + ".returned";

    private final String tag;

    ToolOutcome(String tag) {
        this.tag = tag;
    }

    /**
     * @return the tag and property value
     */
    public String tag() {
        return tag;
    }

    /**
     * @param failure failure of a tool
     * @return its outcome, from its class only
     */
    public static ToolOutcome of(Throwable failure) {
        return switch (failure) {
            case InvalidInputException invalid -> INPUT_ERROR;
            case NotFoundException notFound -> INPUT_ERROR;
            case McpError protocolError -> INPUT_ERROR;
            case UnavailableException unavailable ->
                UnavailableException.INTERNAL.equals(unavailable.getMessage()) ? INTERNAL_ERROR : UNAVAILABLE;
            default -> INTERNAL_ERROR;
        };
    }

    /**
     * Records the failure of the running tool call for the transport observer. Does nothing outside a request.
     *
     * @param failure failure of the tool, before it is turned into the agent's error
     */
    public static void recordFailure(Throwable failure) {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(ATTRIBUTE, of(failure), RequestAttributes.SCOPE_REQUEST);
        }
    }

    /**
     * Records that the running tool returned a result, which the SDK then validates against the tool's
     * {@code outputSchema}. Does nothing outside a request.
     */
    public static void recordReturn() {
        RequestAttributes attributes = RequestContextHolder.getRequestAttributes();
        if (attributes != null) {
            attributes.setAttribute(RETURNED_ATTRIBUTE, Boolean.TRUE, RequestAttributes.SCOPE_REQUEST);
        }
    }

    /**
     * @param attributes attributes of the request that carried the call, possibly {@code null}
     * @return whether the tool returned a result
     */
    public static boolean returned(RequestAttributes attributes) {
        return attributes != null
                && Boolean.TRUE.equals(attributes.getAttribute(RETURNED_ATTRIBUTE, RequestAttributes.SCOPE_REQUEST));
    }

    /**
     * @param attributes attributes of the request that carried the call, possibly {@code null}
     * @return the failure the tool recorded, {@code null} when it recorded none
     */
    public static ToolOutcome recordedFailure(RequestAttributes attributes) {
        Object outcome = attributes == null ? null : attributes.getAttribute(ATTRIBUTE, RequestAttributes.SCOPE_REQUEST);
        return outcome instanceof ToolOutcome recorded ? recorded : null;
    }
}
