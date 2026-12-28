package org.open4goods.nudgerfrontapi.config.properties;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.open4goods.model.localization.Market;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import jakarta.validation.constraints.Min;

/**
 * Settings of the Google CSS product pages: preparation and dry run (GOU-2080), synchronisation with Google
 * ({@link Sync}, GOU-2081: sends only with {@code front.css.sync.enabled=true}) and reading of its verdict.
 * <p>
 * Disabled by default: no CSS bean and no {@code /admin/css} endpoint exists until {@code front.css.enabled=true}
 * ({@code GET /api/metriks/css} always exists and then reports the module as disabled).
 * </p>
 */
@Validated
@ConfigurationProperties("front.css")
public class CssProperties {

    /** Enables the CSS dry run (service and internal admin endpoint). */
    private boolean enabled = false;

    /**
     * Starts one dry run in the background once the application is ready (GOU-4484), with no admin call: lets Ops
     * measure the eligibility by a restart, then read the report on the host. Needs {@code enabled=true}.
     */
    private boolean dryRunOnStartup = false;

    /**
     * Cron of the scheduled dry run (GOU-4497), same path as {@code POST /admin/css/dry-run}; {@code -} (default)
     * disables it. Needs {@code enabled=true}; read by {@code @Scheduled} as {@code front.css.dry-run-cron}.
     */
    private String dryRunCron = "-";

    /** Directory receiving the NDJSON files (one per vertical) and the report, created when missing. */
    private String outputDirectory = "/tmp/nudger-css-dry-run";

    /** Public base URL of the site, used to build {@code cppLink}, the headline offer link and relative image URLs. */
    private String siteBaseUrl = "https://nudger.fr";

    /**
     * Query parameters appended to {@code cppLink} only (GOU-4733), so that Plausible tells a visit from a CSS product
     * page apart from the Google search ({@code utm_medium=css}). Fixed value: Google wants the same link from one send
     * to the next, so never a date nor a run identifier. Blank: {@code cppLink} is the canonical URL, unchanged.
     */
    private String cppLinkTrackingParams = "utm_source=google&utm_medium=css";

    /** Market whose offers are sent (ADR 0025): the offers of the other markets are ignored. */
    private Market market = Market.FR;

    /** Content language of the produced inputs ({@code contentLanguage}). */
    private String contentLanguage = "fr";

    /** Feed label of the produced inputs ({@code feedLabel}). */
    private String feedLabel = "FR";

    /** Minimum number of distinct merchant domains with a fresh offer for a product to be eligible. */
    private int minMerchantDomains = 2;

    /** Validity of an input from its generation ({@code expirationDate}); {@code freshnessTime} is deprecated. */
    private Duration expiration = Duration.ofDays(3);

    /** Destinations of the inputs ({@code includedDestinations}). */
    private List<String> includedDestinations = new ArrayList<>(List.of("css_organic_experiences"));

    /** Titles (compared trimmed, case insensitive) that are not a real product title. */
    private Set<String> genericTitles = new LinkedHashSet<>(List.of(
            "produit", "product", "article", "sans titre", "untitled", "inconnu", "unknown", "n/a", "null"));

    /** Maximum number of product details sent per input. */
    private int maxProductDetails = 30;

    /**
     * Maximum age of the headline offer (GOU-4562): Google checks the merchant's current price, so a product whose
     * headline offer was last seen longer ago is not eligible, and no other offer replaces it.
     */
    private Duration headlineMaxAge = Duration.ofHours(24);

    /**
     * Only sends a product whose headline offer is announced in stock (GOU-4907): an offer whose stock is unknown, out
     * of stock or never read is refused and no other offer replaces it. Off by default. The dry run and the
     * synchronisation count the stock of the headline offers either way: read these counts before turning it on, since
     * the products it refuses are deleted from Google with no guard ({@link Sync#getMaxDeleteRatio()} only warns). An
     * offer read before the stock state was kept (GOU-4896) is refused too: needs a complete read of the feeds first.
     */
    private boolean requireConfirmedStock = false;

    /**
     * Sources ({@code datasourceName}, compared trimmed, case insensitive) whose offer is refused as headline offer
     * (GOU-4949): the product is not sent and no other offer replaces it. Listed but not at the top of the page, the
     * source changes nothing: it still counts in the offers and in the merchant domains. Empty by default. The dry run
     * and the synchronisation count the headline offers by source either way: read these counts first, since the
     * products refused are deleted from Google with no guard ({@link Sync#getMaxDeleteRatio()} only warns).
     */
    private Set<String> excludedHeadlineMerchants = new LinkedHashSet<>();

    /**
     * Only sources ({@code datasourceName}, compared as {@link #excludedHeadlineMerchants}) accepted as headline offer
     * (GOU-5407): with any other one at the top of the page, the product is not sent and no other offer replaces it.
     * Empty by default, as with blank entries only: every source is accepted. A source of both lists is refused. Below
     * the top of the page, a source out of the list changes nothing. Same counts to read first as
     * {@link #excludedHeadlineMerchants}: every held product whose source is missing here is deleted from Google with
     * no guard, a misspelt name included.
     */
    private Set<String> allowedHeadlineMerchants = new LinkedHashSet<>();

    /**
     * Longest delivery time of the headline offer, in days (GOU-4949): above it the product is not sent and no other
     * offer replaces it. An unknown delivery time is accepted. Not set by default: no limit. At least 1, otherwise
     * front-api does not start: 0 would refuse, and delete from Google with no guard, nearly every product of known
     * delivery time. Same counts to read first as {@link #excludedHeadlineMerchants}.
     */
    @Min(1)
    private Integer headlineMaxShippingDays;

    /** Synchronisation with Google (GOU-2081), disabled by default. */
    private Sync sync = new Sync();

    /** Daily read of the verdict of Google (GOU-4496), disabled by default. */
    private Verdict verdict = new Verdict();

    public Verdict getVerdict() {
        return verdict;
    }

    public void setVerdict(Verdict verdict) {
        this.verdict = verdict;
    }

    public Sync getSync() {
        return sync;
    }

    public void setSync(Sync sync) {
        this.sync = sync;
    }

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public boolean isDryRunOnStartup() {
        return dryRunOnStartup;
    }

    public void setDryRunOnStartup(boolean dryRunOnStartup) {
        this.dryRunOnStartup = dryRunOnStartup;
    }

    public String getDryRunCron() {
        return dryRunCron;
    }

    public void setDryRunCron(String dryRunCron) {
        this.dryRunCron = dryRunCron;
    }

    public String getOutputDirectory() {
        return outputDirectory;
    }

    public void setOutputDirectory(String outputDirectory) {
        this.outputDirectory = outputDirectory;
    }

    public String getSiteBaseUrl() {
        return siteBaseUrl;
    }

    public void setSiteBaseUrl(String siteBaseUrl) {
        this.siteBaseUrl = siteBaseUrl;
    }

    public String getCppLinkTrackingParams() {
        return cppLinkTrackingParams;
    }

    public void setCppLinkTrackingParams(String cppLinkTrackingParams) {
        this.cppLinkTrackingParams = cppLinkTrackingParams;
    }

    public String getContentLanguage() {
        return contentLanguage;
    }

    public void setContentLanguage(String contentLanguage) {
        this.contentLanguage = contentLanguage;
    }

    public Market getMarket() {
        return market;
    }

    public void setMarket(Market market) {
        this.market = Market.orDefault(market);
    }

    public String getFeedLabel() {
        return feedLabel;
    }

    public void setFeedLabel(String feedLabel) {
        this.feedLabel = feedLabel;
    }

    public int getMinMerchantDomains() {
        return minMerchantDomains;
    }

    public void setMinMerchantDomains(int minMerchantDomains) {
        this.minMerchantDomains = minMerchantDomains;
    }

    public Duration getExpiration() {
        return expiration;
    }

    public void setExpiration(Duration expiration) {
        this.expiration = expiration;
    }

    public List<String> getIncludedDestinations() {
        return includedDestinations;
    }

    public void setIncludedDestinations(List<String> includedDestinations) {
        this.includedDestinations = includedDestinations;
    }

    public Set<String> getGenericTitles() {
        return genericTitles;
    }

    public void setGenericTitles(Set<String> genericTitles) {
        this.genericTitles = genericTitles;
    }

    public int getMaxProductDetails() {
        return maxProductDetails;
    }

    public void setMaxProductDetails(int maxProductDetails) {
        this.maxProductDetails = maxProductDetails;
    }

    public Duration getHeadlineMaxAge() {
        return headlineMaxAge;
    }

    public void setHeadlineMaxAge(Duration headlineMaxAge) {
        this.headlineMaxAge = headlineMaxAge;
    }

    public boolean isRequireConfirmedStock() {
        return requireConfirmedStock;
    }

    public void setRequireConfirmedStock(boolean requireConfirmedStock) {
        this.requireConfirmedStock = requireConfirmedStock;
    }

    public Set<String> getExcludedHeadlineMerchants() {
        return excludedHeadlineMerchants;
    }

    public void setExcludedHeadlineMerchants(Set<String> excludedHeadlineMerchants) {
        this.excludedHeadlineMerchants = excludedHeadlineMerchants;
    }

    public Set<String> getAllowedHeadlineMerchants() {
        return allowedHeadlineMerchants;
    }

    public void setAllowedHeadlineMerchants(Set<String> allowedHeadlineMerchants) {
        this.allowedHeadlineMerchants = allowedHeadlineMerchants;
    }

    public Integer getHeadlineMaxShippingDays() {
        return headlineMaxShippingDays;
    }

    public void setHeadlineMaxShippingDays(Integer headlineMaxShippingDays) {
        this.headlineMaxShippingDays = headlineMaxShippingDays;
    }

    /**
     * Settings of the synchronisation with the Google CSS API ({@code front.css.sync.*}).
     * <p>
     * Needs {@code front.css.enabled=true} as well. With {@code enabled=false} (default) no client, no scheduled job and
     * no credential is needed.
     * </p>
     */
    public static class Sync {

        /** Enables the synchronisation job and the CSS client. */
        private boolean enabled = false;

        /** Uses the simulated client (no network call): dry run of the whole synchronisation. */
        private boolean simulated = false;

        /** CSS account (domain or group) identifier: requests target {@code accounts/<accountId>}. */
        private String accountId;

        /** Path of the service account JSON file (never in the repository). */
        private String serviceAccountPath;

        /** Raw service account JSON, alternative to the path (typically an environment variable). */
        private String serviceAccountJson;

        /** OAuth scope of the CSS API. */
        private String scope = "https://www.googleapis.com/auth/content";

        /** Delay between two runs (fixed delay after the end of a run). */
        private Duration interval = Duration.ofHours(6);

        /** Delay before the first run after startup. */
        private Duration initialDelay = Duration.ofMinutes(5);

        /** State file of the last successful send (JSON), kept across restarts. */
        private String stateFile = "/tmp/nudger-css-sync-state.json";

        /** An unchanged product is sent again when its expiration is closer than this delay. */
        private Duration resendBefore = Duration.ofHours(24);

        /** Maximum number of calls (inserts, deletes and new tries) per run, 0 for no limit. */
        private int maxProductsPerRun = 0;

        /** Maximum number of calls per second, 0 for no limit. */
        private double maxRequestsPerSecond = 2.0;

        /**
         * Maximum number of calls in flight at the same time (GOU-4530), at least 1. Only lets the run reach
         * {@code maxRequestsPerSecond} when Google answers slowly, never exceed it.
         */
        private int maxConcurrentRequests = 4;

        /** Verticals synchronised, empty for all enabled verticals. */
        private Set<String> verticals = new LinkedHashSet<>();

        /**
         * Closed list of GTINs (lot-3 sample), empty for all products. When set, only these products are sent and any
         * other product of the state is deleted once its vertical is fully scanned: Google holds exactly the listed
         * eligible products.
         */
        private Set<String> gtins = new LinkedHashSet<>();

        /**
         * A run is aborted after this number of consecutive failed calls, in the order of the answers (state of the
         * sent ones is kept). An access refusal aborts at once.
         */
        private int maxConsecutiveFailures = 10;

        /**
         * Largest share of the held products (sent, expiration not passed) a run may delete (GOU-4569), from 0 to 1,
         * for another cause than their headline offer: gone from the index, outside the closed list, any other
         * exclusion reason. Above it, the run sends none of these deletes and logs a warning: such a wave is more
         * likely an incident (missing merchant domains, empty index) than real changes. The withheld products are not
         * renewed and expire at Google by themselves. The products read by the run and rejected for their headline
         * offer (none fresh, unusable, stale, of unconfirmed stock, from an excluded merchant or delivered too late) do
         * not count in this share and are always deleted (GOU-4897). When they exceed the same share on their own, the
         * run logs a warning and the Metriks page shows an alert, without holding any of them back (GOU-4907).
         */
        private double maxDeleteRatio = 0.10;

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public boolean isSimulated() {
            return simulated;
        }

        public void setSimulated(boolean simulated) {
            this.simulated = simulated;
        }

        public String getAccountId() {
            return accountId;
        }

        public void setAccountId(String accountId) {
            this.accountId = accountId;
        }

        public String getServiceAccountPath() {
            return serviceAccountPath;
        }

        public void setServiceAccountPath(String serviceAccountPath) {
            this.serviceAccountPath = serviceAccountPath;
        }

        public String getServiceAccountJson() {
            return serviceAccountJson;
        }

        public void setServiceAccountJson(String serviceAccountJson) {
            this.serviceAccountJson = serviceAccountJson;
        }

        public String getScope() {
            return scope;
        }

        public void setScope(String scope) {
            this.scope = scope;
        }

        public Duration getInterval() {
            return interval;
        }

        public void setInterval(Duration interval) {
            this.interval = interval;
        }

        public Duration getInitialDelay() {
            return initialDelay;
        }

        public void setInitialDelay(Duration initialDelay) {
            this.initialDelay = initialDelay;
        }

        public String getStateFile() {
            return stateFile;
        }

        public void setStateFile(String stateFile) {
            this.stateFile = stateFile;
        }

        public Duration getResendBefore() {
            return resendBefore;
        }

        public void setResendBefore(Duration resendBefore) {
            this.resendBefore = resendBefore;
        }

        public int getMaxProductsPerRun() {
            return maxProductsPerRun;
        }

        public void setMaxProductsPerRun(int maxProductsPerRun) {
            this.maxProductsPerRun = maxProductsPerRun;
        }

        public double getMaxRequestsPerSecond() {
            return maxRequestsPerSecond;
        }

        public void setMaxRequestsPerSecond(double maxRequestsPerSecond) {
            this.maxRequestsPerSecond = maxRequestsPerSecond;
        }

        public int getMaxConcurrentRequests() {
            return maxConcurrentRequests;
        }

        public void setMaxConcurrentRequests(int maxConcurrentRequests) {
            this.maxConcurrentRequests = maxConcurrentRequests;
        }

        public Set<String> getVerticals() {
            return verticals;
        }

        public void setVerticals(Set<String> verticals) {
            this.verticals = verticals;
        }

        public Set<String> getGtins() {
            return gtins;
        }

        public void setGtins(Set<String> gtins) {
            this.gtins = gtins;
        }

        public int getMaxConsecutiveFailures() {
            return maxConsecutiveFailures;
        }

        public void setMaxConsecutiveFailures(int maxConsecutiveFailures) {
            this.maxConsecutiveFailures = maxConsecutiveFailures;
        }

        public double getMaxDeleteRatio() {
            return maxDeleteRatio;
        }

        public void setMaxDeleteRatio(double maxDeleteRatio) {
            this.maxDeleteRatio = maxDeleteRatio;
        }
    }

    /**
     * Daily read of the verdict of Google on the products it holds ({@code front.css.verdict.*}, GOU-4496): read only,
     * independent of {@code front.css.sync.enabled}. Needs {@code front.css.enabled=true}; reuses the account, the
     * service account, the scope, {@code simulated} and {@code max-requests-per-second} of {@code front.css.sync}.
     */
    public static class Verdict {

        /** Enables the daily read of {@code cssProducts.list} and {@code quotas.list}. */
        private boolean enabled = false;

        /** Delay before the first read after startup. */
        private Duration initialDelay = Duration.ofMinutes(10);

        /** Delay between two reads (fixed delay after the end of a read). */
        private Duration interval = Duration.ofDays(1);

        /** Country of the totals ({@code approvedCountries}, {@code pendingCountries}, {@code disapprovedCountries}). */
        private String country = "FR";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public Duration getInitialDelay() {
            return initialDelay;
        }

        public void setInitialDelay(Duration initialDelay) {
            this.initialDelay = initialDelay;
        }

        public Duration getInterval() {
            return interval;
        }

        public void setInterval(Duration interval) {
            this.interval = interval;
        }

        public String getCountry() {
            return country;
        }

        public void setCountry(String country) {
            this.country = country;
        }
    }
}
