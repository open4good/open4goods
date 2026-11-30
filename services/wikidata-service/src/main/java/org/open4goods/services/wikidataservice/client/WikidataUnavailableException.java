package org.open4goods.services.wikidataservice.client;

/**
 * Raised when Wikidata could not answer (5xx, timeout, I/O error, rate limit, unreadable body).
 *
 * <p>Distinct from "no result": callers must not record a product as unknown to Wikidata on this
 * error, so that it is searched again at the next batch (GOU-3232).
 */
public class WikidataUnavailableException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public WikidataUnavailableException(String message) {
        super(message);
    }

    public WikidataUnavailableException(String message, Throwable cause) {
        super(message, cause);
    }
}
