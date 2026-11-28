package org.open4goods.mcpserver.exception;

/**
 * Nudger cannot answer right now: front-api is down, slow, throttling or misconfigured, the front-api bulkhead is
 * full, or the server failed unexpectedly. The same call may succeed later.
 */
public final class UnavailableException extends AgentFacingException {

    /** front-api did not answer (I/O error, timeout, HTTP 429 or 5xx, configuration error). */
    public static final String UNAVAILABLE = "Nudger est momentanément indisponible, réessaie dans quelques minutes.";

    /** Every front-api permit of the bulkhead is taken. */
    public static final String BUSY = "Nudger est très sollicité, réessaie dans une minute.";

    /** Unexpected failure of the server itself, including a request front-api rejects as malformed (400, 422). */
    public static final String INTERNAL = "Nudger n'a pas pu traiter cette demande à cause d'une erreur interne. "
            + "Réessaie plus tard.";

    private static final long serialVersionUID = 1L;

    /**
     * @param message one of the messages of this class
     */
    public UnavailableException(String message) {
        super(message);
    }
}
