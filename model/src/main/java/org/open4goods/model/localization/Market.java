package org.open4goods.model.localization;

import java.util.List;
import java.util.Locale;

import org.open4goods.model.price.Currency;

/**
 * Market of a source and of its offers (ADR 0025): the country where the merchant sells, with its only currency.
 * <p>
 * The name of a value is its ISO 3166-1 alpha-2 country code. The list is closed: adding a market is a code change, so
 * that a {@code switch} on it stays exhaustive. A market is not a language: an offer of the Austrian market can come
 * from a feed in English ({@code DataSourceProperties#getLanguage()}).
 * </p>
 */
public enum Market {

    /** France, the market of every source and offer read before the markets existed. */
    FR(Currency.EUR, "fr"),

    /** Austria. */
    AT(Currency.EUR, "de"),

    /** Belgium. */
    BE(Currency.EUR, "fr", "nl");

    private final Currency currency;

    private final List<String> languages;

    Market(Currency currency, String... languages) {
        this.currency = currency;
        this.languages = List.of(languages);
    }

    /**
     * @return the currency of the market: a price in another one is refused, never converted
     */
    public Currency currency() {
        return currency;
    }

    /**
     * @return the ISO 639-1 languages of the country that Nudger reads or serves, main one first
     */
    public List<String> languages() {
        return languages;
    }

    /**
     * For the affiliation networks only: what a visitor reads comes from the {@link Edition}.
     *
     * @return the main language of the market with its country, whose {@code toString()} is the form the affiliation
     *         networks expect ({@code fr_FR}, {@code de_AT}, {@code fr_BE})
     */
    public Locale locale() {
        return Locale.of(languages.getFirst(), name());
    }

    /**
     * Market of a data written before the markets existed: it was French.
     *
     * @param market the market read, {@code null} when missing
     * @return the market, {@link #FR} when missing
     */
    public static Market orDefault(Market market) {
        return market == null ? FR : market;
    }
}
