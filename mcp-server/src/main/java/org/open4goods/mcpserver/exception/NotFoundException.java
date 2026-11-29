package org.open4goods.mcpserver.exception;

/**
 * Nudger does not know the product or resource asked for (front-api HTTP 404). Retrying the same identifier does
 * not help.
 */
public final class NotFoundException extends AgentFacingException {

    /** Message of a front-api 404 on a call that has no more specific message. */
    public static final String UNKNOWN_TO_FRONT_API = "Nudger ne connaît pas cet élément : vérifie l'identifiant "
            + "(voir list_categories) ou le GTIN.";

    private static final long serialVersionUID = 1L;

    /**
     * @param message French message naming what was not found
     */
    public NotFoundException(String message) {
        super(message);
    }
}
