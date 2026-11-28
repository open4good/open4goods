package org.open4goods.mcpserver.exception;

/**
 * The input of a tool call is invalid, or front-api refused it as too large (HTTP 413 or 414). Sending the same
 * call again fails again: the message says what to change.
 */
public final class InvalidInputException extends AgentFacingException {

    /** Message of a front-api size refusal: the faulty argument is unknown, the advice covers every free one. */
    public static final String REJECTED_BY_FRONT_API = "Nudger a refusé cette demande : elle est trop longue. "
            + "Raccourcis query, les identifiants et les filtres avant de réessayer ; la même demande échouera encore.";

    private static final long serialVersionUID = 1L;

    /**
     * @param message French message saying what to change
     */
    public InvalidInputException(String message) {
        super(message);
    }
}
