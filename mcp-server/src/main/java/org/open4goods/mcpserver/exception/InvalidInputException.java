package org.open4goods.mcpserver.exception;

/**
 * The input of a tool call is invalid, or front-api refused it (HTTP 400, 413, 414 or 422). Sending the same call
 * again fails again: the message says what to change.
 */
public final class InvalidInputException extends AgentFacingException {

    /** Message of a front-api refusal: the faulty argument is unknown, the advice covers every free argument. */
    public static final String REJECTED_BY_FRONT_API = "Nudger a refusé cette demande : un argument est invalide ou "
            + "trop long. Corrige ou raccourcis les arguments (query, identifiants, filtres) avant de réessayer ; la "
            + "même demande échouera encore.";

    private static final long serialVersionUID = 1L;

    /**
     * @param message French message saying what to change
     */
    public InvalidInputException(String message) {
        super(message);
    }
}
