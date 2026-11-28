package org.open4goods.mcpserver.client;

/**
 * Raised when front-api cannot answer. The message is shown to the agent, so it stays generic and
 * in French. The HTTP failure is logged by {@link FrontApiClient} and deliberately not chained:
 * the MCP layer appends the cause message to the tool error, and it may name internal hosts.
 */
public class FrontApiUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /**
     * Creates the exception with its fixed agent-facing message.
     */
    public FrontApiUnavailableException() {
        super("Nudger est momentanément indisponible, réessaie dans quelques minutes.");
    }
}
