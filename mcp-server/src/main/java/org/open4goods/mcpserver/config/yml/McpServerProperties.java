package org.open4goods.mcpserver.config.yml;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the Nudger MCP server, bound from the {@code mcp.*} namespace.
 *
 * <p>{@link #getSharedToken()} is the frontend shared token sent to front-api in the
 * {@code X-Shared-Token} header. It is rendered from the GitHub environment in beta and prod and
 * left empty in the {@code local} profile.</p>
 */
@ConfigurationProperties(prefix = "mcp")
public class McpServerProperties {

    /** Base URL of front-api, usually on the internal network. */
    private String frontApiUrl = "http://localhost:8082";

    /** Frontend shared token sent as {@code X-Shared-Token}; empty means no header. */
    private String sharedToken = "";

    /** Public site base URL of the edition {@code fr-FR}, used for its links handed to agents. */
    private String siteBaseUrl = "https://nudger.fr";

    /** Public site base URL of each other edition, by tag ({@code fr-BE}); an edition without URL is closed. */
    private Map<String, String> editionBaseUrls = new LinkedHashMap<>();

    /** Products returned when the agent does not ask for a count. */
    private int defaultResults = 5;

    /** Upper bound of products returned by one tool call. */
    private int maxResults = 20;

    /** Upper bound of products in one comparison. */
    private int maxComparedProducts = 3;

    /**
     * Whether the usual price needs 3 records of the shown offer's merchant (GOU-3205). {@code false} falls back to
     * the median of all records, the rule before GOU-3205.
     */
    private boolean usualPriceMerchantOnly = true;

    /** Connect timeout towards front-api. */
    private Duration connectTimeout = Duration.ofSeconds(2);

    /** Read timeout towards front-api. */
    private Duration readTimeout = Duration.ofSeconds(10);

    /** MCP client slugs accepted in the {@code client} query parameter of the install URL. */
    private List<String> knownClients = new ArrayList<>();

    /** Browser origins accepted in the {@code Origin} header; a request without the header always passes. */
    private List<String> allowedOrigins = new ArrayList<>();

    /** Throttling of the public listener. */
    private RateLimit rateLimit = new RateLimit();

    /** Cap of the concurrent front-api calls. */
    private Bulkhead bulkhead = new Bulkhead();

    /** Second, unthrottled listener for trusted internal agents. */
    private InternalListener internalListener = new InternalListener();

    public String getFrontApiUrl() {
        return frontApiUrl;
    }

    public void setFrontApiUrl(String frontApiUrl) {
        this.frontApiUrl = frontApiUrl;
    }

    public String getSharedToken() {
        return sharedToken;
    }

    public void setSharedToken(String sharedToken) {
        this.sharedToken = sharedToken;
    }

    public String getSiteBaseUrl() {
        return siteBaseUrl;
    }

    public void setSiteBaseUrl(String siteBaseUrl) {
        this.siteBaseUrl = siteBaseUrl;
    }

    public Map<String, String> getEditionBaseUrls() {
        return editionBaseUrls;
    }

    public void setEditionBaseUrls(Map<String, String> editionBaseUrls) {
        this.editionBaseUrls = editionBaseUrls;
    }

    public int getDefaultResults() {
        return defaultResults;
    }

    public void setDefaultResults(int defaultResults) {
        this.defaultResults = defaultResults;
    }

    public int getMaxResults() {
        return maxResults;
    }

    public void setMaxResults(int maxResults) {
        this.maxResults = maxResults;
    }

    public int getMaxComparedProducts() {
        return maxComparedProducts;
    }

    public void setMaxComparedProducts(int maxComparedProducts) {
        this.maxComparedProducts = maxComparedProducts;
    }

    public boolean isUsualPriceMerchantOnly() {
        return usualPriceMerchantOnly;
    }

    public void setUsualPriceMerchantOnly(boolean usualPriceMerchantOnly) {
        this.usualPriceMerchantOnly = usualPriceMerchantOnly;
    }

    public Duration getConnectTimeout() {
        return connectTimeout;
    }

    public void setConnectTimeout(Duration connectTimeout) {
        this.connectTimeout = connectTimeout;
    }

    public Duration getReadTimeout() {
        return readTimeout;
    }

    public void setReadTimeout(Duration readTimeout) {
        this.readTimeout = readTimeout;
    }

    public List<String> getKnownClients() {
        return knownClients;
    }

    public void setKnownClients(List<String> knownClients) {
        this.knownClients = knownClients;
    }

    public List<String> getAllowedOrigins() {
        return allowedOrigins;
    }

    public void setAllowedOrigins(List<String> allowedOrigins) {
        this.allowedOrigins = allowedOrigins;
    }

    public RateLimit getRateLimit() {
        return rateLimit;
    }

    public void setRateLimit(RateLimit rateLimit) {
        this.rateLimit = rateLimit;
    }

    public Bulkhead getBulkhead() {
        return bulkhead;
    }

    public void setBulkhead(Bulkhead bulkhead) {
        this.bulkhead = bulkhead;
    }

    public InternalListener getInternalListener() {
        return internalListener;
    }

    public void setInternalListener(InternalListener internalListener) {
        this.internalListener = internalListener;
    }

    /** Usage analytics sent outside the server (Plausible), ADR 0022 amendment of 2026-11-28. */
    private Analytics analytics = new Analytics();

    public Analytics getAnalytics() {
        return analytics;
    }

    public void setAnalytics(Analytics analytics) {
        this.analytics = analytics;
    }

    /**
     * Throttling settings.
     */
    public static class RateLimit {

        /** Accepted MCP requests per minute and per client address; 0 or less disables the limit. */
        private int requestsPerMinute = 300;

        /** Accepted MCP requests per minute for all clients together; 0 or less disables the limit. */
        private int globalRequestsPerMinute = 1200;

        /**
         * Part of {@link #globalRequestsPerMinute} that the clients outside the exempt ranges may use together; 0 or
         * less lets them use all of it.
         */
        private int globalNonExemptRequestsPerMinute = 900;

        /** Accepted tool calls per minute and per non exempt client address; 0 or less disables the budget. */
        private int toolCallsPerMinute = 30;

        /** Accepted tool calls per day (Paris) and per non exempt client address; 0 or less disables the budget. */
        private int toolCallsPerDay = 300;

        /** Published ranges (CIDR) of Claude's servers, exempt from the tool call budget. */
        private List<String> anthropicRanges = new ArrayList<>();

        /** Published list of the ranges of ChatGPT's servers, exempt too; empty keeps the copy of the JAR. */
        private String openaiRangesUrl = "https://openai.com/chatgpt-connectors.json";

        /** Time between two readings of {@link #openaiRangesUrl}; 0 keeps the copy of the JAR. */
        private Duration openaiRangesRefresh = Duration.ofHours(12);

        /** Cloudflare edge ranges (CIDR) whose {@code CF-Connecting-IP} header is trusted. */
        private List<String> cloudflareRanges = new ArrayList<>();

        public int getRequestsPerMinute() {
            return requestsPerMinute;
        }

        public void setRequestsPerMinute(int requestsPerMinute) {
            this.requestsPerMinute = requestsPerMinute;
        }

        public int getGlobalRequestsPerMinute() {
            return globalRequestsPerMinute;
        }

        public void setGlobalRequestsPerMinute(int globalRequestsPerMinute) {
            this.globalRequestsPerMinute = globalRequestsPerMinute;
        }

        public int getGlobalNonExemptRequestsPerMinute() {
            return globalNonExemptRequestsPerMinute;
        }

        public void setGlobalNonExemptRequestsPerMinute(int globalNonExemptRequestsPerMinute) {
            this.globalNonExemptRequestsPerMinute = globalNonExemptRequestsPerMinute;
        }

        public int getToolCallsPerMinute() {
            return toolCallsPerMinute;
        }

        public void setToolCallsPerMinute(int toolCallsPerMinute) {
            this.toolCallsPerMinute = toolCallsPerMinute;
        }

        public int getToolCallsPerDay() {
            return toolCallsPerDay;
        }

        public void setToolCallsPerDay(int toolCallsPerDay) {
            this.toolCallsPerDay = toolCallsPerDay;
        }

        public List<String> getAnthropicRanges() {
            return anthropicRanges;
        }

        public void setAnthropicRanges(List<String> anthropicRanges) {
            this.anthropicRanges = anthropicRanges;
        }

        public String getOpenaiRangesUrl() {
            return openaiRangesUrl;
        }

        public void setOpenaiRangesUrl(String openaiRangesUrl) {
            this.openaiRangesUrl = openaiRangesUrl;
        }

        public Duration getOpenaiRangesRefresh() {
            return openaiRangesRefresh;
        }

        public void setOpenaiRangesRefresh(Duration openaiRangesRefresh) {
            this.openaiRangesRefresh = openaiRangesRefresh;
        }

        public List<String> getCloudflareRanges() {
            return cloudflareRanges;
        }

        public void setCloudflareRanges(List<String> cloudflareRanges) {
            this.cloudflareRanges = cloudflareRanges;
        }
    }

    /**
     * Bulkhead in front of front-api: every front-api call, from the public or the internal listener, takes one
     * permit, and a call that cannot get one within {@link #getAcquireTimeout()} fails at once as unavailable.
     */
    public static class Bulkhead {

        /** Concurrent front-api calls allowed. */
        private int maxConcurrentCalls = 32;

        /** Longest wait for a permit before the call fails. */
        private Duration acquireTimeout = Duration.ofSeconds(1);

        public int getMaxConcurrentCalls() {
            return maxConcurrentCalls;
        }

        public void setMaxConcurrentCalls(int maxConcurrentCalls) {
            this.maxConcurrentCalls = maxConcurrentCalls;
        }

        public Duration getAcquireTimeout() {
            return acquireTimeout;
        }

        public void setAcquireTimeout(Duration acquireTimeout) {
            this.acquireTimeout = acquireTimeout;
        }
    }

    /**
     * Second HTTP listener serving the same {@code /mcp} endpoint without throttling, for internal agents
     * (the Question pages agent, ADR 0023). Its front-api calls go through the same {@link Bulkhead}. It must never
     * be exposed by Caddy: only a firewall rule opens it to the agents' network.
     */
    public static class InternalListener {

        /** Whether the internal listener is started. */
        private boolean enabled = false;

        /** Address the internal listener binds to. */
        private String address = "127.0.0.1";

        /** Port of the internal listener; must differ from {@code server.port}. */
        private int port = 8095;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getAddress() {
            return address;
        }

        public void setAddress(String address) {
            this.address = address;
        }

        public int getPort() {
            return port;
        }

        public void setPort(int port) {
            this.port = port;
        }
    }

    /**
     * Usage analytics: product events sent to Plausible. Operational metrics go to Micrometer and do not need
     * any setting here.
     */
    public static class Analytics {

        /** Server-side events of the Plausible Events API. */
        private Plausible plausible = new Plausible();

        public Plausible getPlausible() {
            return plausible;
        }

        public void setPlausible(Plausible plausible) {
            this.plausible = plausible;
        }
    }

    /**
     * Plausible Events API settings ({@code POST <host>/api/event}), towards the dedicated site of the MCP server.
     * Events are only sent when {@link #isEnabled()} is true and the JVM runs with the {@code prod} profile, which
     * the launcher sets from the host's environment, never a YAML file: beta cannot send, whatever its config says.
     */
    public static class Plausible {

        /** Whether usage events are sent. */
        private boolean enabled = false;

        /** Base URL of the Plausible instance. */
        private String host = "https://plausible.nudger.fr";

        /** Site of the MCP server in Plausible, not the nudger.fr site; also the host of the event URLs. */
        private String domain = "mcp.nudger.fr";

        /** Events waiting to be sent; an event that does not fit is dropped, never waited for. */
        private int queueCapacity = 1000;

        /** Timeout of one call to Plausible, connection included. */
        private Duration timeout = Duration.ofSeconds(2);

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getHost() {
            return host;
        }

        public void setHost(String host) {
            this.host = host;
        }

        public String getDomain() {
            return domain;
        }

        public void setDomain(String domain) {
            this.domain = domain;
        }

        public int getQueueCapacity() {
            return queueCapacity;
        }

        public void setQueueCapacity(int queueCapacity) {
            this.queueCapacity = queueCapacity;
        }

        public Duration getTimeout() {
            return timeout;
        }

        public void setTimeout(Duration timeout) {
            this.timeout = timeout;
        }
    }
}
