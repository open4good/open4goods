package org.open4goods.mcpserver.edition;

/**
 * Editions of the site a tool can answer for: a country and its language (ADR 0025), with the same tags as front-api.
 *
 * <p>An edition listed here is not open: see {@link Editions}.</p>
 */
public enum Edition {

    /** France: the edition of a call without {@code edition}. */
    FR_FR("fr-FR", "FR", true),

    /** Belgium in French. */
    FR_BE("fr-BE", "BE", true),

    /** Austria: closed whatever its address, as the server has no German text. */
    DE_AT("de-AT", "AT", false);

    private final String tag;
    private final String market;
    private final boolean translated;

    Edition(String tag, String market, boolean translated) {
        this.tag = tag;
        this.market = market;
        this.translated = translated;
    }

    /**
     * @return the tag agents and front-api use
     */
    public String tag() {
        return tag;
    }

    /**
     * @return the country whose prices and merchants the edition shows, as an ISO code
     */
    public String market() {
        return market;
    }

    /**
     * @return whether the notes and errors of the server exist in the language of the edition
     */
    public boolean translated() {
        return translated;
    }
}
