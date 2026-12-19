package org.open4goods.api.services.metriks.plausible;

/**
 * A Plausible read that failed. The message names the step and, for an HTTP error, the status code only: never the
 * request URL, a header, the response body or the message of a lower-level exception, any of which could carry the
 * Stats API key. It is therefore safe to show as the {@code message} of a Metriks source.
 */
public class PlausibleException extends Exception {

    private static final long serialVersionUID = 1L;

    public PlausibleException(String message) {
        super(message);
    }
}
