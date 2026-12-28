
package org.open4goods.commons.config.yml.datasource;

import java.net.URI;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;

import org.open4goods.commons.model.constants.TimeConstants;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.Currency;
import org.open4goods.model.product.ProductCondition;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.validation.annotation.Validated;

import ch.qos.logback.classic.Level;
import jakarta.validation.constraints.NotBlank;

/**
 * Config for a provider website
 *
 * @author goulven
 *
 */
/**
 * @author goulven
 *
 */
@Validated
public class DataSourceProperties {

	/**
	 * TODO(gof) :; should be from a global conf The mapping of attributes that must
	 * be indexed as referentiel attributes
	 */
	private static Map<String, ReferentielKey> defaultReferentielAttributes = new HashMap<>();

	static {
		// Load the default referentiel attributes

		defaultReferentielAttributes.put("MODEL", ReferentielKey.MODEL);
		defaultReferentielAttributes.put("MODELE", ReferentielKey.MODEL);
		defaultReferentielAttributes.put("MODÈLE", ReferentielKey.MODEL);
		defaultReferentielAttributes.put("MODEL", ReferentielKey.MODEL);
		defaultReferentielAttributes.put("BRAND", ReferentielKey.BRAND);
		defaultReferentielAttributes.put("MARQUE", ReferentielKey.BRAND);
		defaultReferentielAttributes.put("GTIN", ReferentielKey.GTIN);
		defaultReferentielAttributes.put("GTIN13", ReferentielKey.GTIN);
		defaultReferentielAttributes.put("EAN", ReferentielKey.GTIN);
		defaultReferentielAttributes.put("EAN13", ReferentielKey.GTIN);
		defaultReferentielAttributes.put("GENCOD EAN", ReferentielKey.GTIN);
	}

	protected static final Logger logger = LoggerFactory.getLogger(DataSourceProperties.class);

	@NotBlank
	private String name;

	/**
	 * The eventual feedKey, if a match from catalog (feedservice)
	 */
	private String feedKey;

	/**
	 * Hot time populated: last import of the feed by its network (epoch ms), as the feed list of the network gave it
	 * (Awin only, GOU-5190). {@code null} when unknown.
	 */
	private Long importedAt;

	/**
	 * Hot time populated: id of the feed at its network (Awin {@code Feed ID}, GOU-5439). {@code null} when unknown.
	 */
	private String networkFeedId;

	/**
	 * Hot time populated
	 */
	private String datasourceConfigName;

	@NotBlank
	private String favico;

	private String logo;


	private String portalUrl;

	private String affiliatedPortalUrl;

	/**
	 * Licence under which the data of this source is reused, in its usual name (for example "Licence Ouverte 2.0").
	 * Empty by default: each source states it at its integration, never guessed.
	 */
	private String license;

	/** URL of the full text of the {@link #license}. Empty by default. */
	private String licenseUrl;

	/**
	 * Text displayed to credit the source, for example "Producteurs, via data.gouv.fr". Empty by default: each source
	 * states it at its integration.
	 */
	private String attribution;


	/**
	 * Scheduling of this datasource Can be TimeConstants.CRON_DAY
	 * |TimeConstants.CRON_WEEK | TimeConstants.CRON_MONTH or a spring cronexp
	 *
	 *
	 */

	//	 "*/10 * * * * *" = every ten seconds.
	//	 "0 0 8-10 * * *" = 8, 9 and 10 o'clock of every day.
	//	 "0 0 8,10 * * *" = 8 and 10 o'clock of every day.
	//	* "0 0/30 8-10 * * *" = 8:00, 8:30, 9:00, 9:30 and 10 o'clock every day.
	//	* "0 0 9-17 * * MON-FRI" = on the hour nine-to-five weekdays
	//	* "0 0 0 25 12 ?" = every Christmas Day at midnight
	//     *
	private String cronRefresh;

	// A local instance variable, that cache the computed cron
	private String internalCron;

	//	/**
	//	 * If true, the "debugging" will be outputed as WARN in the dedicatedLogger.
	//	 * Only apply if activeProfile = dev
	//	 */
	//	private Boolean devMode = false;

	/**
	 * If true, a best effort attempt to extract brandUid from offersNames will be
	 * processed.
	 */
	private Boolean extractBrandUidFromName = false;

	@NotBlank
	/**
	 * The datasource language.
	 */
	private String language = "FR";

	/**
	 * The home market of the datasource (ADR 0025), that of every offer read from it. A merchant with a feed per country
	 * has a datasource per feed; one that delivers the offers of a feed to a second country has {@link #secondMarkets}.
	 * Independent of {@link #language}.
	 */
	private Market market = Market.FR;

	/**
	 * Hot time populated: the other markets this feed is declared for ({@code SecondMarketDeclaration} of the
	 * feedservice, GOU-5237). Its offers are also given there, without a second read of the feed. None by default.
	 */
	private List<SecondMarket> secondMarkets = List.of();



	/**
	 * The datasource description
	 */
	private String description;

	/**
	 * Currency of the prices that state none, when {@link CsvDataSourceProperties#getCurrency()} is not set
	 * (see {@link #effectiveCurrency()})
	 */
	private Currency defaultCurrency;

	/**
	 * If set, the validation will occurs on those fields (and not the classical
	 * name/price/currency) Used for example by referentiels items
	 */
	private Set<String> validationFields;

	/**
	 * If true, this is a referentiel item
	 */
	private Boolean referentiel = false;

	/**
	 * The log level for specific logging file. If empty, no specific logging
	 */
	private String dedicatedLogLevel = "WARN";

	/**
	 * In case where MaxRating is not defined, allow to define the site specific
	 * rating max
	 */
	private Double ratingMax;

	/**
	 * In case where MaxRating is not defined, allow to define the site specific
	 * rating min
	 */

	private Integer ratingMin;

	/**
	 * The condition of the items whose feed line gives none: {@code NEW}, {@code OCCASION} or {@code REFURBISHED}. A
	 * name that announces a refurbished item wins over it ({@code ProductConditionParser.announcesRefurbished}), and
	 * over a {@code NEW} condition read on the line.
	 */
	private ProductCondition defaultItemCondition = ProductCondition.NEW;

	/**
	 * When {@code true}, a line without condition and with a NEW default is marked OCCASION if the
	 * {@code utm_campaign} of its url announces used goods. Set by the TradeTracker feed service only, whose tracking
	 * links carry the merchant campaign.
	 */
	private boolean usedFromUtmCampaign = false;

	/**
	 * The date format
	 * (https://docs.oracle.com/javase/8/docs/api/java/time/format/DateTimeFormatter.html),
	 * used by this provider
	 */
	private String dateFormat;

	/**
	 * Those prefixes will be removed from dates before parsing
	 */
	private Set<String> datesPrefixesToRemove = new HashSet<>();

	/**
	 * If set all chars after this string in dates will be trimed
	 */
	private String datesCutAt;

	/**
	 * If set, the affiliation link will be the DataFragmentUrl appened to this
	 * affiliationLinkPrefix. The DataFragmentURl will then be urlencoded.
	 */
	private String affiliationLinkPrefix;

	/**
	 * If set and if a affiliationLinkPrefix is also set, the affiliation link will
	 * be the DataFragmentUrl suffixed with this affiliationLinkSuffix.
	 */
	private String affiliationLinkSuffix;

	/**
	 * Identifier of the affiliation programme of this datasource on its network (the Awin advertiser id). Set by
	 * the feed service from the network catalogue, or declared in the datasource YAML. Used to attach the network
	 * sales to the clicks of the datasource.
	 */
	private String affiliationProgramId;

	/**
	 * For regression check, indicates the minimum number of items that should have
	 * been indexed
	 */

	private Long minimumIndexedItems = Long.MAX_VALUE;

	/**
	 * If set, this tokens will be removed from descriptions
	 */
	private Set<String> descriptionRemoveToken;

	/**
	 * If set, means this is a CSV datasource.
	 */
	private CsvDataSourceProperties csvDatasource;

	private ApiDataSourceProperties apiDatasource;

	/**
	 * Return a well formatted cron expression from cron OR from a DAILY / WEEKLY /
	 * MONTHLY
	 *
	 * @return
	 */
	public String cron() {

		if (internalCron != null) {
			return internalCron;
		}

		String c = null;
		if (org.apache.commons.lang3.StringUtils.isEmpty(cronRefresh)) {

			if (null != apiDatasource) {
				logger.info("Undefined cronReferesh for apidatasource {}. Defaulting to every day", name);
				cronRefresh = TimeConstants.CRON_DAY;

			} else {
				logger.info("Undefined cronReferesh for csvdatasource {}. Defaulting to every day", name);
				cronRefresh = TimeConstants.CRON_DAY;

			}

		}

        c = switch (cronRefresh.toUpperCase()) {
            case TimeConstants.CRON_DAY -> "0 " + getRandomMinute() + " " + getRandomHour() + " ? * *";
            case TimeConstants.CRON_WEEK ->
                    "0 " + getRandomMinute() + " " + getRandomHour() + " ? * " + getRandomDayOfWeek();
            case TimeConstants.CRON_MONTH ->
                    "0 " + getRandomMinute() + " " + getRandomHour() + " " + getRandomDayOfMonth() + " * ?";
            default -> cronRefresh;
        };

		internalCron = c;
		return internalCron;
	}




	/**
	 * Extracts and returns the capitalized domain name from the portal URL.
	 * <p>
	 * Example:
	 * If portalUrl is "https://www.example.com/path", the method will return "Example".
	 *
	 * @return The domain name with the first letter capitalized.
	 */
	public String name() {

	    try {
	        // Use URI to safely parse the URL
	        URI uri = new URI(portalUrl);
	        String host = uri.getHost(); // e.g., www.example.com

	        if (host == null) {
	            return "Unknown";
	        }

	        // Remove "www." if present
	        if (host.startsWith("www.")) {
	            host = host.substring(4);
	        }

	        // Extract domain (first part before dot)
	        String domain = host.split("\\.")[0];

	        // Capitalize first letter
	        return domain.substring(0, 1).toUpperCase() + domain.substring(1);
	    } catch (Exception e) {
	        // Log if needed
	        return name;
	    }
	}
	///////////////////////////////
	// Random generation
	//////////////////////////////
	private static int getRandomNumberInRange(final int min, final int max) {

		final Random r = new Random();
		return r.ints(min, max + 1).limit(1).findFirst().getAsInt();

	}

	private int getRandomMinute() {
		return getRandomNumberInRange(0, 59);
	}

	private int getRandomHour() {
		return getRandomNumberInRange(0, 23);
	}

	private int getRandomDayOfMonth() {
		return getRandomNumberInRange(1, 29);
	}

	private int getRandomDayOfWeek() {
		return getRandomNumberInRange(1, 7);
	}

	@Override
	public String toString() {
		return name;
	}

	public Level getLogLevel() {
		return Level.toLevel(dedicatedLogLevel);
	}

	public String getName() {
		return name;
	}

	public String getFavico() {
		return favico;
	}

	public void setFavico(final String favico) {
		this.favico = favico;
	}

	public String getCronRefresh() {
		return cronRefresh;
	}

	public void setCronRefresh(final String cronRefresh) {
		this.cronRefresh = cronRefresh;
	}

	//	public Boolean getDevMode() {
	//		return devMode;
	//	}
	//
	//	public void setDevMode(Boolean devMode) {
	//		this.devMode = devMode;
	//	}

	public Boolean getExtractBrandUidFromName() {
		return extractBrandUidFromName;
	}

	public void setExtractBrandUidFromName(final Boolean extractBrandUidFromName) {
		this.extractBrandUidFromName = extractBrandUidFromName;
	}

	public String getLanguage() {
		return language;
	}

	public void setLanguage(final String language) {
		this.language = language;
	}

	/**
	 * @return the market of the offers of the datasource, never {@code null}
	 */
	public Market getMarket() {
		return market;
	}

	public void setMarket(final Market market) {
		this.market = Market.orDefault(market);
	}

	/**
	 * @return the other markets of the offers of the datasource, never {@code null}
	 */
	public List<SecondMarket> getSecondMarkets() {
		return secondMarkets;
	}

	public void setSecondMarkets(final List<SecondMarket> secondMarkets) {
		this.secondMarkets = secondMarkets == null ? List.of() : secondMarkets;
	}

	/**
	 * Currency of a price whose text states none: that of the CSV settings, then the default currency of the
	 * datasource, then that of its market.
	 *
	 * @return the currency, never {@code null}
	 */
	public Currency effectiveCurrency() {
		if (csvDatasource != null && csvDatasource.getCurrency() != null) {
			return csvDatasource.getCurrency();
		}
		return defaultCurrency != null ? defaultCurrency : market.currency();
	}

	public Currency getDefaultCurrency() {
		return defaultCurrency;
	}

	public void setDefaultCurrency(final Currency defaultCurrency) {
		this.defaultCurrency = defaultCurrency;
	}

	public Set<String> getValidationFields() {
		return validationFields;
	}

	public void setValidationFields(final Set<String> validationFields) {
		this.validationFields = validationFields;
	}

	public Boolean getReferentiel() {
		return referentiel;
	}

	public void setReferentiel(final Boolean referentiel) {
		this.referentiel = referentiel;
	}

	public String getDedicatedLogLevel() {
		return dedicatedLogLevel;
	}

	public void setDedicatedLogLevel(final String dedicatedLogLevel) {
		this.dedicatedLogLevel = dedicatedLogLevel;
	}

	public Double getRatingMax() {
		return ratingMax;
	}

	public void setRatingMax(final Double ratingMax) {
		this.ratingMax = ratingMax;
	}

	public Integer getRatingMin() {
		return ratingMin;
	}

	public void setRatingMin(final Integer ratingMin) {
		this.ratingMin = ratingMin;
	}

	public String getDateFormat() {
		return dateFormat;
	}

	public void setDateFormat(final String dateFormat) {
		this.dateFormat = dateFormat;
	}

	public Set<String> getDatesPrefixesToRemove() {
		return datesPrefixesToRemove;
	}

	public void setDatesPrefixesToRemove(final Set<String> datePrefixesToRemove) {
		datesPrefixesToRemove = datePrefixesToRemove;
	}

	public CsvDataSourceProperties getCsvDatasource() {
		return csvDatasource;
	}

	public void setCsvDatasource(final CsvDataSourceProperties csvDatasource) {
		this.csvDatasource = csvDatasource;
	}

	public void setName(final String name) {
		this.name = name;
	}

	public static Map<String, ReferentielKey> getDefaultReferentielAttributes() {
		return defaultReferentielAttributes;
	}

	public String getDatesCutAt() {
		return datesCutAt;
	}

	public void setDatesCutAt(final String datesCutAfter) {
		datesCutAt = datesCutAfter;
	}

	public String getAffiliationLinkPrefix() {
		return affiliationLinkPrefix;
	}

	public void setAffiliationLinkPrefix(final String affiliationLinkPrefix) {
		this.affiliationLinkPrefix = affiliationLinkPrefix;
	}

	public String getAffiliationProgramId() {
		return affiliationProgramId;
	}

	public void setAffiliationProgramId(final String affiliationProgramId) {
		this.affiliationProgramId = affiliationProgramId;
	}

	public Long getMinimumIndexedItems() {
		return minimumIndexedItems;
	}

	public void setMinimumIndexedItems(final Long minimumIndexedItems) {
		this.minimumIndexedItems = minimumIndexedItems;
	}

	public ProductCondition getDefaultItemCondition() {
		return defaultItemCondition;
	}

	public void setDefaultItemCondition(final ProductCondition defaultProductState) {
		defaultItemCondition = defaultProductState;
	}

	public boolean isUsedFromUtmCampaign() {
		return usedFromUtmCampaign;
	}

	public void setUsedFromUtmCampaign(final boolean usedFromUtmCampaign) {
		this.usedFromUtmCampaign = usedFromUtmCampaign;
	}

	public String getAffiliationLinkSuffix() {
		return affiliationLinkSuffix;
	}

	public void setAffiliationLinkSuffix(final String affiliationLinkSuffix) {
		this.affiliationLinkSuffix = affiliationLinkSuffix;
	}

	public String getInternalCron() {
		return internalCron;
	}

	public void setInternalCron(final String internalCron) {
		this.internalCron = internalCron;
	}

	public ApiDataSourceProperties getApiDatasource() {
		return apiDatasource;
	}

	public void setApiDatasource(final ApiDataSourceProperties apiDatasource) {
		this.apiDatasource = apiDatasource;
	}

	public static void setDefaultReferentielAttributes(final Map<String, ReferentielKey> defaultReferentielAttributes) {
		DataSourceProperties.defaultReferentielAttributes = defaultReferentielAttributes;
	}

	public String getLogo() {
		return logo;
	}

	public void setLogo(String logo) {
		this.logo = logo;
	}

	/** @return the licence name of this source, or {@code null} when not stated */
	public String getLicense() {
		return license;
	}

	public void setLicense(String license) {
		this.license = license;
	}

	/** @return the URL of the licence text, or {@code null} when not stated */
	public String getLicenseUrl() {
		return licenseUrl;
	}

	public void setLicenseUrl(String licenseUrl) {
		this.licenseUrl = licenseUrl;
	}

	/** @return the text crediting this source, or {@code null} when not stated */
	public String getAttribution() {
		return attribution;
	}

	public void setAttribution(String attribution) {
		this.attribution = attribution;
	}

	public String getPortalUrl() {
		return portalUrl;
	}

	public void setPortalUrl(String portalUrl) {
		this.portalUrl = portalUrl;
	}

	public Set<String> getDescriptionRemoveToken() {
		return descriptionRemoveToken;
	}

	public void setDescriptionRemoveToken(Set<String> descriptionRemoveToken) {
		this.descriptionRemoveToken = descriptionRemoveToken;
	}

	public String getFeedKey() {
		return feedKey;
	}

	public void setFeedKey(String feedKey) {
		this.feedKey = feedKey;
	}

	public Long getImportedAt() {
		return importedAt;
	}

	public void setImportedAt(Long importedAt) {
		this.importedAt = importedAt;
	}

	public String getNetworkFeedId() {
		return networkFeedId;
	}

	public void setNetworkFeedId(String networkFeedId) {
		this.networkFeedId = networkFeedId;
	}

	public String getDatasourceConfigName() {
		return datasourceConfigName;
	}

	public void setDatasourceConfigName(String datasourceConfigName) {
		this.datasourceConfigName = datasourceConfigName;
	}

	public String getDescription() {
		return description;
	}

	public void setDescription(String description) {
		this.description = description;
	}

	public String getAffiliatedPortalUrl() {
		return affiliatedPortalUrl;
	}

	public void setAffiliatedPortalUrl(String affiliatedPortalUrl) {
		this.affiliatedPortalUrl = affiliatedPortalUrl;
	}





}
