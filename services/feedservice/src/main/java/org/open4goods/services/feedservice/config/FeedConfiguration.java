package org.open4goods.services.feedservice.config;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.model.localization.Market;
import org.open4goods.services.feedservice.service.UsedKeywordMatcher;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@ConfigurationProperties(prefix = "feed")
public class FeedConfiguration {

    private String catalogUrl;
    private String datasourceKeyAttribute;
    private String datasourceUrlAttribute;
    private String datasourceFeedNameAttribute;
    private String datasourceRegionAttribute;
    private String datasourceLanguageAttribute;
    private Map<String, String> filterAttributes = new HashMap<>();
    private Set<String> excludeFeedKeyContains = new HashSet<>();
    private Map<String, FeedConfiguration> providers = new HashMap<>();
    
    private CsvDataSourceProperties defaultCsvProperties;

    private AwinConfig awin = new AwinConfig();
    private EffiliationConfig effiliation = new EffiliationConfig();
    private TradeTrackerConfig tradetracker = new TradeTrackerConfig();
    private KwankoConfig kwanko = new KwankoConfig();
    private WebgainsConfig webgains = new WebgainsConfig();
    private CjConfig cj = new CjConfig();

    /**
     * Configuration of a network: {@code feed.providers.<name>} when it is defined, otherwise the {@code feed} root.
     * The feed names excluded at the root apply to every network, on top of those of the network (GOU-5308).
     */
    public FeedConfiguration provider(String providerName) {
        FeedConfiguration provider = providers.get(providerName);
        if (provider == null) {
            return this;
        }
        Set<String> excluded = new LinkedHashSet<>(provider.excludeFeedKeyContains);
        excluded.addAll(excludeFeedKeyContains);
        provider.excludeFeedKeyContains = excluded;
        return provider;
    }

    public static class AwinConfig {
        private String cron = "0 43 1 * * ?";
        private boolean enabled = true;
        private int cacheTtlDays = 1;
        /**
         * Markets whose feeds are indexed (ADR 0025): a feed is kept when the region of its programme is one of them
         * and its language one of {@link Market#languages()}. The region comes from the feed list column
         * {@code datasource-region-attribute}, then from the merchant metadata; the language from the column
         * {@code datasource-language-attribute} (Awin {@code Language} by default). An unknown one skips the feed.
         */
        private Set<Market> activeMarkets = new LinkedHashSet<>(Set.of(Market.FR));
        /**
         * Age of the last import by Awin ({@code Last Imported} of the feed list) from which a feed is no longer read
         * (GOU-5190). Zero, the default, reads every feed. A feed without a readable date is always read.
         */
        private Duration maxImportAge = Duration.ZERO;
        /**
         * {@code Feed ID} of the feed list lines that are never read (GOU-5257), whatever the other feeds of the same
         * advertiser. Empty, the default, excludes none.
         */
        private Set<String> excludeFeedIds = new LinkedHashSet<>();
        /**
         * Feeds whose offers are also given on a second market (GOU-5237), none by default. Independent of
         * {@link #activeMarkets}, which opens the programmes of a region.
         */
        private List<SecondMarketDeclaration> secondMarkets = new ArrayList<>();

        public String getCron() { return cron; }
        public void setCron(String cron) { this.cron = cron; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getCacheTtlDays() { return cacheTtlDays; }
        public void setCacheTtlDays(int cacheTtlDays) { this.cacheTtlDays = cacheTtlDays; }
        public Set<Market> getActiveMarkets() { return activeMarkets; }
        public void setActiveMarkets(Set<Market> activeMarkets) { this.activeMarkets = activeMarkets == null ? new LinkedHashSet<>() : activeMarkets; }
        public Duration getMaxImportAge() { return maxImportAge; }
        public void setMaxImportAge(Duration maxImportAge) { this.maxImportAge = maxImportAge; }
        public Set<String> getExcludeFeedIds() { return excludeFeedIds; }
        public void setExcludeFeedIds(Set<String> excludeFeedIds) { this.excludeFeedIds = excludeFeedIds == null ? new LinkedHashSet<>() : excludeFeedIds; }
        public List<SecondMarketDeclaration> getSecondMarkets() { return secondMarkets; }
        public void setSecondMarkets(List<SecondMarketDeclaration> secondMarkets) { this.secondMarkets = secondMarkets == null ? new ArrayList<>() : secondMarkets; }
    }

    public static class EffiliationConfig {
        private String cron = "30 43 1 * * ?";
        private boolean enabled = true;
        private int cacheTtlDays = 1;
        private int maxJitterSeconds = 30;

        public String getCron() { return cron; }
        public void setCron(String cron) { this.cron = cron; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getCacheTtlDays() { return cacheTtlDays; }
        public void setCacheTtlDays(int cacheTtlDays) { this.cacheTtlDays = cacheTtlDays; }
        public int getMaxJitterSeconds() { return maxJitterSeconds; }
        public void setMaxJitterSeconds(int maxJitterSeconds) { this.maxJitterSeconds = maxJitterSeconds; }
    }

    public static class TradeTrackerConfig {
        private String cron = "0 43 1 * * ?";
        private boolean enabled = false;
        private int cacheTtlDays = 1;
        /**
         * Words that mark a campaign or feed name as used goods (accent and case insensitive, whole words). A match
         * sets the datasource default condition to OCCASION; a condition given by a feed line still wins.
         */
        private List<String> usedKeywords = new ArrayList<>(UsedKeywordMatcher.DEFAULT_KEYWORDS);
        /**
         * Market of the account (ADR 0025): locale of the API session, and market of the feeds of an only site that
         * {@link #siteMarkets} does not declare.
         */
        private Market market = Market.FR;
        /**
         * Market of the feeds of each affiliate site of the account (GOU-5615), by host of its URL, lower case and
         * without {@code www.}. An entry of the configuration is added to the default one. With several sites, the
         * feeds of an undeclared one are not read: adding a site at TradeTracker opens no market.
         */
        private Map<String, Market> siteMarkets = new HashMap<>(Map.of("nudger.fr", Market.FR));

        public String getCron() { return cron; }
        public void setCron(String cron) { this.cron = cron; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getCacheTtlDays() { return cacheTtlDays; }
        public void setCacheTtlDays(int cacheTtlDays) { this.cacheTtlDays = cacheTtlDays; }
        public List<String> getUsedKeywords() { return usedKeywords; }
        public void setUsedKeywords(List<String> usedKeywords) { this.usedKeywords = usedKeywords == null ? new ArrayList<>() : usedKeywords; }
        public Market getMarket() { return market; }
        public void setMarket(Market market) { this.market = Market.orDefault(market); }
        public Map<String, Market> getSiteMarkets() { return siteMarkets; }
        public void setSiteMarkets(Map<String, Market> siteMarkets) { this.siteMarkets = siteMarkets == null ? new HashMap<>() : siteMarkets; }
    }

    public static class KwankoConfig {
        private String cron = "0 43 1 * * ?";
        private boolean enabled = false;
        private int cacheTtlDays = 1;
        private KwankoXmlConfig xml = new KwankoXmlConfig();

        public String getCron() { return cron; }
        public void setCron(String cron) { this.cron = cron; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getCacheTtlDays() { return cacheTtlDays; }
        public void setCacheTtlDays(int cacheTtlDays) { this.cacheTtlDays = cacheTtlDays; }
        public KwankoXmlConfig getXml() { return xml; }
        public void setXml(KwankoXmlConfig xml) { this.xml = xml; }
    }

    /**
     * Kwanko product feeds only available in XML ({@code xml_only} in the classification log).
     */
    public static class KwankoXmlConfig {
        /** When true, the XML-only product feeds are indexed as XML datasources; when false they are only counted. */
        private boolean enabled = false;

        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
    }

    public static class WebgainsConfig {
        private String cron = "0 43 1 * * ?";
        private boolean enabled = false;
        private int cacheTtlDays = 1;
        private String offersAndVouchersEndpoint = "https://api.webgains.com/platform/publisher/offers-and-vouchers";

        public String getCron() { return cron; }
        public void setCron(String cron) { this.cron = cron; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getCacheTtlDays() { return cacheTtlDays; }
        public void setCacheTtlDays(int cacheTtlDays) { this.cacheTtlDays = cacheTtlDays; }
        public String getOffersAndVouchersEndpoint() { return offersAndVouchersEndpoint; }
        public void setOffersAndVouchersEndpoint(String offersAndVouchersEndpoint) { this.offersAndVouchersEndpoint = offersAndVouchersEndpoint; }
    }

    public static class CjConfig {
        private String cron = "0 43 1 * * ?";
        private boolean enabled = false;
        private int cacheTtlDays = 1;

        public String getCron() { return cron; }
        public void setCron(String cron) { this.cron = cron; }
        public boolean isEnabled() { return enabled; }
        public void setEnabled(boolean enabled) { this.enabled = enabled; }
        public int getCacheTtlDays() { return cacheTtlDays; }
        public void setCacheTtlDays(int cacheTtlDays) { this.cacheTtlDays = cacheTtlDays; }
    }
    
	public String getCatalogUrl() {
		return catalogUrl;
	}
	public void setCatalogUrl(String catalogUrl) {
		this.catalogUrl = catalogUrl;
	}
	public String getDatasourceKeyAttribute() {
		return datasourceKeyAttribute;
	}
	public void setDatasourceKeyAttribute(String datasourceKeyAttribute) {
		this.datasourceKeyAttribute = datasourceKeyAttribute;
	}
	public String getDatasourceFeedNameAttribute() {
		return datasourceFeedNameAttribute;
	}
	public void setDatasourceFeedNameAttribute(String datasourceFeedNameAttribute) {
		this.datasourceFeedNameAttribute = datasourceFeedNameAttribute;
	}
	public String getDatasourceRegionAttribute() {
		return datasourceRegionAttribute;
	}
	public void setDatasourceRegionAttribute(String datasourceRegionAttribute) {
		this.datasourceRegionAttribute = datasourceRegionAttribute;
	}
	public String getDatasourceLanguageAttribute() {
		return datasourceLanguageAttribute;
	}
	public void setDatasourceLanguageAttribute(String datasourceLanguageAttribute) {
		this.datasourceLanguageAttribute = datasourceLanguageAttribute;
	}

	public Map<String, String> getFilterAttributes() {
		return filterAttributes;
	}
	public void setFilterAttributes(Map<String, String> filterAttributes) {
		this.filterAttributes = filterAttributes;
	}
	public String getDatasourceUrlAttribute() {
		return datasourceUrlAttribute;
	}
	public void setDatasourceUrlAttribute(String datasourceUrlAttribute) {
		this.datasourceUrlAttribute = datasourceUrlAttribute;
	}
	public CsvDataSourceProperties getDefaultCsvProperties() {
		return defaultCsvProperties;
	}
	public void setDefaultCsvProperties(CsvDataSourceProperties defaultCsvProperties) {
		this.defaultCsvProperties = defaultCsvProperties;
	}
	public Set<String> getExcludeFeedKeyContains() {
		return excludeFeedKeyContains;
	}
	public void setExcludeFeedKeyContains(Set<String> excludeFeedKeyContains) {
		this.excludeFeedKeyContains = excludeFeedKeyContains;
	}

    public Map<String, FeedConfiguration> getProviders() {
        return providers;
    }

    public void setProviders(Map<String, FeedConfiguration> providers) {
        this.providers = providers == null ? new HashMap<>() : providers;
    }

    public AwinConfig getAwin() {
        return awin;
    }

    public void setAwin(AwinConfig awin) {
        this.awin = awin;
    }

    public EffiliationConfig getEffiliation() {
        return effiliation;
    }

    public void setEffiliation(EffiliationConfig effiliation) {
        this.effiliation = effiliation;
    }

    public TradeTrackerConfig getTradetracker() {
        return tradetracker;
    }

    public void setTradetracker(TradeTrackerConfig tradetracker) {
        this.tradetracker = tradetracker;
    }

    public KwankoConfig getKwanko() {
        return kwanko;
    }

    public void setKwanko(KwankoConfig kwanko) {
        this.kwanko = kwanko;
    }

    public WebgainsConfig getWebgains() {
        return webgains;
    }

    public void setWebgains(WebgainsConfig webgains) {
        this.webgains = webgains;
    }

    public CjConfig getCj() {
        return cj;
    }

    public void setCj(CjConfig cj) {
        this.cj = cj;
    }
}
