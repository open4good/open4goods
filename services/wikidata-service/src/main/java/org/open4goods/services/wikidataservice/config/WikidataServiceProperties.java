package org.open4goods.services.wikidataservice.config;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for the Wikidata completion service.
 *
 * <p>Bind via {@code wikidata.*} in application YAML/properties.
 */
@ConfigurationProperties(prefix = "wikidata")
public class WikidataServiceProperties {

    /**
     * User-Agent header sent with every Wikidata request.
     * Wikidata policy requires an identifiable UA with contact info.
     * Clients without one can be blocked.
     */
    private String userAgent = "nudger.fr/1.0 (https://nudger.fr; contact@nudger.fr) Spring-RestClient";

    /** SPARQL endpoint URL. */
    private String sparqlEndpoint = "https://query.wikidata.org/sparql";

    /** Wikidata MediaWiki API base URL used for wbgetentities calls. */
    private String restApiBase = "https://www.wikidata.org/w/api.php";

    /** Minimum delay in milliseconds between consecutive Wikidata API calls (politeness). */
    private int politenessDelayMs = 300;

    /**
     * Number of days before an already-fetched Wikidata entity is refreshed.
     * Products with a stored Q-id older than this are re-fetched.
     */
    private int refreshInDays = 30;

    /**
     * Number of days before a product for which no Wikidata entity was found is searched again. Without it, every
     * product unknown to Wikidata was searched (GTIN then brand and model SPARQL queries) on each daily batch
     * (GOU-2099).
     */
    private int missRefreshInDays = 7;

    /**
     * Number of hours before the in-memory table of every Wikidata GTIN is loaded again, by a single SPARQL query
     * (GOU-4862).
     */
    private int gtinIndexRefreshInHours = 24;

    /**
     * Whether to attempt brand+model fallback when no GTIN match is found. Off by default: it found no product in
     * 25 995 searches (beta, 12 to 22/12/2026) and sends up to {@link #maxModelCandidates} SPARQL queries per product.
     * The circuit breaker does not protect the batch from a slow Wikidata here: any answer, "not found" included,
     * resets its count of consecutive failures (GOU-4862).
     */
    private boolean brandModelFallbackEnabled = false;

    /** Maximum number of model candidates to try in the brand+model fallback. */
    private int maxModelCandidates = 5;

    /**
     * BCP-47 language codes for which labels and descriptions are fetched.
     * Order determines priority in the DataFragment.
     */
    private List<String> languages = List.of("en", "fr", "de", "es", "it");

    /**
     * Maximum number of SPARQL queries in flight at once, across all threads.
     * WDQS accepts 5 parallel queries per client; the batch completion runs up to 10 threads (GOU-3242).
     * Values below 1 count as 1.
     */
    private int sparqlMaxConcurrentQueries = 4;

    /** Connection timeout for HTTP calls, in milliseconds. */
    private int connectTimeoutMs = 5000;

    /**
     * Read timeout for HTTP calls, in milliseconds, covering the whole response. The query loading every GTIN takes
     * about 5 s when WDQS has not cached it; WDQS only gives up after 60 s, with a 502 (GOU-3232).
     */
    private int readTimeoutMs = 15000;

    /**
     * Number of consecutive failed products (Wikidata unavailable) after which the completion skips products for
     * {@link #circuitBreakerOpenDurationMs}. Zero or less disables the circuit breaker. An answer between two
     * failures resets the count.
     */
    private int circuitBreakerFailureThreshold = 20;

    /**
     * Duration, in milliseconds, during which the completion skips products once the circuit breaker opens. Also the
     * delay before a failed load of the GTIN table is attempted again.
     */
    private long circuitBreakerOpenDurationMs = 600_000L;

    public String getUserAgent() {
        return userAgent;
    }

    public void setUserAgent(String userAgent) {
        this.userAgent = userAgent;
    }

    public String getSparqlEndpoint() {
        return sparqlEndpoint;
    }

    public void setSparqlEndpoint(String sparqlEndpoint) {
        this.sparqlEndpoint = sparqlEndpoint;
    }

    public String getRestApiBase() {
        return restApiBase;
    }

    public void setRestApiBase(String restApiBase) {
        this.restApiBase = restApiBase;
    }

    public int getPolitenessDelayMs() {
        return politenessDelayMs;
    }

    public void setPolitenessDelayMs(int politenessDelayMs) {
        this.politenessDelayMs = politenessDelayMs;
    }

    public int getRefreshInDays() {
        return refreshInDays;
    }

    public void setRefreshInDays(int refreshInDays) {
        this.refreshInDays = refreshInDays;
    }

    public int getMissRefreshInDays() {
        return missRefreshInDays;
    }

    public void setMissRefreshInDays(int missRefreshInDays) {
        this.missRefreshInDays = missRefreshInDays;
    }

    public int getGtinIndexRefreshInHours() {
        return gtinIndexRefreshInHours;
    }

    public void setGtinIndexRefreshInHours(int gtinIndexRefreshInHours) {
        this.gtinIndexRefreshInHours = gtinIndexRefreshInHours;
    }

    public boolean isBrandModelFallbackEnabled() {
        return brandModelFallbackEnabled;
    }

    public void setBrandModelFallbackEnabled(boolean brandModelFallbackEnabled) {
        this.brandModelFallbackEnabled = brandModelFallbackEnabled;
    }

    public int getMaxModelCandidates() {
        return maxModelCandidates;
    }

    public void setMaxModelCandidates(int maxModelCandidates) {
        this.maxModelCandidates = maxModelCandidates;
    }

    public List<String> getLanguages() {
        return languages;
    }

    public void setLanguages(List<String> languages) {
        this.languages = languages;
    }

    public int getSparqlMaxConcurrentQueries() {
        return sparqlMaxConcurrentQueries;
    }

    public void setSparqlMaxConcurrentQueries(int sparqlMaxConcurrentQueries) {
        this.sparqlMaxConcurrentQueries = sparqlMaxConcurrentQueries;
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    public int getCircuitBreakerFailureThreshold() {
        return circuitBreakerFailureThreshold;
    }

    public void setCircuitBreakerFailureThreshold(int circuitBreakerFailureThreshold) {
        this.circuitBreakerFailureThreshold = circuitBreakerFailureThreshold;
    }

    public long getCircuitBreakerOpenDurationMs() {
        return circuitBreakerOpenDurationMs;
    }

    public void setCircuitBreakerOpenDurationMs(long circuitBreakerOpenDurationMs) {
        this.circuitBreakerOpenDurationMs = circuitBreakerOpenDurationMs;
    }
}
