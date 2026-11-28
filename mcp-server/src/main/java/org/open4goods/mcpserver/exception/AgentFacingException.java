package org.open4goods.mcpserver.exception;

/**
 * A tool error whose message is shown to the agent as is: French, actionable, and said once.
 *
 * <p>The Spring AI tool callback ({@code AbstractSyncMcpToolMethodCallback.createSyncErrorResult}) writes
 * {@code getMessage()}, a line separator, then the message of the root cause. An exception without cause is its
 * own root cause, so its message would be written twice. Every agent-facing exception therefore carries a
 * {@link SilentCause}, whose message is empty: the tool error text is the message followed by one line
 * separator. The real failure, when there is one, is logged where it happens and never chained, since its
 * message may name internal hosts or hold the agent's text.</p>
 *
 * <p>Subclasses tell the agent what to do next: fix the input ({@link InvalidInputException}), use another
 * identifier ({@link NotFoundException}) or retry later ({@link UnavailableException}).</p>
 */
public abstract sealed class AgentFacingException extends RuntimeException
        permits InvalidInputException, NotFoundException, UnavailableException {

    private static final long serialVersionUID = 1L;

    /**
     * @param message French message shown to the agent
     */
    protected AgentFacingException(String message) {
        super(message, new SilentCause());
    }

    /**
     * Empty cause that keeps the tool error text from repeating the message. It has no stack trace.
     */
    static final class SilentCause extends RuntimeException {

        private static final long serialVersionUID = 1L;

        SilentCause() {
            super("", null, false, false);
        }
    }
}
