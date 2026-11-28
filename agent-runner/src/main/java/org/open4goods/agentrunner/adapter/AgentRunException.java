package org.open4goods.agentrunner.adapter;

/**
 * A run that cannot produce a valid result. The message is returned to the caller: it never
 * contains the prompt or raw provider output.
 */
public class AgentRunException extends Exception {

    private static final long serialVersionUID = 1L;

    /**
     * @param message failure reason
     */
    public AgentRunException(String message) {
        super(message);
    }
}
