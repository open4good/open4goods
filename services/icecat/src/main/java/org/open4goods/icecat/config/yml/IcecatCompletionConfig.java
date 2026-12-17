package org.open4goods.icecat.config.yml;

import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Configuration for the Icecat live API completion service.
 *
 * <p>The URL prefix must include the username and language parameters.
 * The GTIN is appended at request time. The language parameter should be
 * passed dynamically in production; this default is for backward compatibility.
 */
public class IcecatCompletionConfig {

    /** Default live API URL prefix (Open Icecat free tier, language must be appended dynamically). */
    private String iceCatUrlPrefix = "https://live.icecat.biz/api?UserName=openIcecat-live&Language=fr&GTIN=";

    /** Minimum delay in milliseconds between consecutive Icecat API calls (politeness / rate policy). */
    private Integer politenessDelayMs = 500;

    /** An Icecat language code: {@code fr}, {@code de}, {@code en}, or a regional one such as {@code zh_tw}. */
    public static final Pattern LANGUAGE_CODE = Pattern.compile("[a-z]{2,3}(_[a-z]{2,4})?");

    /**
     * Market (ISO 3166-1 alpha-2, ADR 0025) whose language the live API is called in. One product serves every
     * edition, and an offer does not carry its market yet (lot 1.2 of GOU-4363): the completion runs for one market.
     */
    private String market = "FR";

    /** Icecat language code of each market (GOU-4401). {@code FR} is {@code fr}; {@code AT} will be {@code de}. */
    private Map<String, String> languages = new LinkedHashMap<>(Map.of("FR", "fr"));

    /** Number of days after a successful completion before a product is eligible for re-completion. */
    private Integer refreshIntervalDays = 30;

    /**
     * Number of days after a NOT_FOUND/RESTRICTED/ERROR outcome before a product is retried.
     * Kept shorter than {@link #refreshIntervalDays} would be wrong here since misses are not
     * expected to resolve quickly; same default, tune independently once volumetry is known.
     */
    private Integer negativeCacheIntervalDays = 30;

    /** Maximum number of attempts for a single live API call (initial attempt included), on timeout or 5xx only. */
    private Integer maxRetryAttempts = 3;

    /** Delay in milliseconds between retry attempts. */
    private Integer retryBackoffMs = 1000;

    /** Connect timeout in milliseconds for live API calls. */
    private Integer connectTimeoutMs = 5000;

    /** Read timeout in milliseconds for live API calls. */
    private Integer readTimeoutMs = 10000;

    public String getIceCatUrlPrefix() {
        return iceCatUrlPrefix;
    }

    public void setIceCatUrlPrefix(String iceCatUrlPrefix) {
        this.iceCatUrlPrefix = iceCatUrlPrefix;
    }

    public Integer getPolitenessDelayMs() {
        return politenessDelayMs;
    }

    public void setPolitenessDelayMs(Integer politenessDelayMs) {
        this.politenessDelayMs = politenessDelayMs;
    }

    /**
     * The Icecat language of {@link #getMarket()}, requested from the live API and stated on the attributes Icecat
     * gives without a language of its own. A market without a language is an error, never a French default
     * (ADR 0025, section 5).
     *
     * @return the lower-case Icecat language code, {@code fr} for the market {@code FR}
     * @throws IllegalStateException when the market has no language or a malformed one
     */
    public String language() {
        String language = languages.get(market);
        if (language == null) {
            throw new IllegalStateException("No Icecat language for market " + market + " in " + languages);
        }
        String code = language.trim().toLowerCase(Locale.ROOT);
        if (!LANGUAGE_CODE.matcher(code).matches()) {
            throw new IllegalStateException("Malformed Icecat language '" + language + "' for market " + market);
        }
        return code;
    }

    public String getMarket() {
        return market;
    }

    public void setMarket(String market) {
        this.market = market;
    }

    public Map<String, String> getLanguages() {
        return languages;
    }

    public void setLanguages(Map<String, String> languages) {
        this.languages = languages;
    }

    public Integer getRefreshIntervalDays() {
        return refreshIntervalDays;
    }

    public void setRefreshIntervalDays(Integer refreshIntervalDays) {
        this.refreshIntervalDays = refreshIntervalDays;
    }

    public Integer getNegativeCacheIntervalDays() {
        return negativeCacheIntervalDays;
    }

    public void setNegativeCacheIntervalDays(Integer negativeCacheIntervalDays) {
        this.negativeCacheIntervalDays = negativeCacheIntervalDays;
    }

    public Integer getMaxRetryAttempts() {
        return maxRetryAttempts;
    }

    public void setMaxRetryAttempts(Integer maxRetryAttempts) {
        this.maxRetryAttempts = maxRetryAttempts;
    }

    public Integer getRetryBackoffMs() {
        return retryBackoffMs;
    }

    public void setRetryBackoffMs(Integer retryBackoffMs) {
        this.retryBackoffMs = retryBackoffMs;
    }

    public Integer getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(Integer connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public Integer getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(Integer readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

}
