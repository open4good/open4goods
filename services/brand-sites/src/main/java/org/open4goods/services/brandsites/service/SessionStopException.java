package org.open4goods.services.brandsites.service;

/** Stops the reading session of a brand. */
public class SessionStopException extends Exception {

    private static final long serialVersionUID = 1L;

    /** Why the session stops. */
    public enum Kind {
        /** The site refused the reader: 401, 403, 429, 503, cut connection or control page (ADR 0028, section 3). */
        REFUSED,
        /** The reader is broken: the brand is suspended until a person enables it again (ADR 0028, section 4). */
        BROKEN_READER,
        /** The session cannot go on (sitemap missing, unreadable): the next session tries again. */
        ERROR
    }

    private final Kind kind;

    /**
     * @param kind why the session stops
     * @param message the reason, for the report
     */
    public SessionStopException(Kind kind, String message) {
        super(message);
        this.kind = kind;
    }

    /** @return why the session stops */
    public Kind getKind() {
        return kind;
    }
}
