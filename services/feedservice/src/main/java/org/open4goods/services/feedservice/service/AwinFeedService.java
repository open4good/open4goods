package org.open4goods.services.feedservice.service;

import java.io.File;
import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.commons.lang3.StringUtils;
import org.open4goods.model.affiliation.AffiliationCapability;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.model.affiliation.AffiliationTransaction;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;

import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.feedservice.config.SecondMarketDeclaration;
import org.open4goods.services.feedservice.model.AwinMerchant;
import org.open4goods.services.remotefilecaching.config.CacheResourceConfig;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.MappingIterator;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.csv.CsvMapper;
import tools.jackson.dataformat.csv.CsvSchema;

/**
 * Feed service implementation for Awin.
 * <p>
 * This service loads a CSV catalog file (cached on disk) and enhances each datasource
 * with additional metadata from the Awin API. It uses the getVolatileDatasource() method
 * (inherited from AbstractFeedService) to create or clone datasources with proper CSV parsing options.
 * </p>
 */
public class AwinFeedService extends AbstractFeedService {

    private final Logger logger = LoggerFactory.getLogger(AwinFeedService.class);

    /** Feed list column: id of the feed at Awin. */
    static final String FEED_ID = "Feed ID";

    /** Feed list filter applied when {@code filter-attributes} is not configured. */
    private static final Map<String, String> DEFAULT_FILTER_ATTRIBUTES = Map.of("Membership Status", "Active");

    /** ISO 3166 country codes. */
    private static final Set<String> ISO_COUNTRY_CODES = Set.of(Locale.getISOCountries());

    /** Lower-case English and French country names to ISO codes, for feed lists that spell the region out. */
    private static final Map<String, String> COUNTRY_CODES_BY_NAME = new HashMap<>();
    static {
        for (String code : Locale.getISOCountries()) {
            Locale country = Locale.of("", code);
            COUNTRY_CODES_BY_NAME.put(country.getDisplayCountry(Locale.ENGLISH).toLowerCase(Locale.ROOT), code);
            COUNTRY_CODES_BY_NAME.put(country.getDisplayCountry(Locale.FRENCH).toLowerCase(Locale.ROOT), code);
        }
    }

    /** ISO 639-1 language codes. */
    private static final Set<String> ISO_LANGUAGE_CODES = Set.of(Locale.getISOLanguages());

    /** Lower-case English and French language names to ISO 639-1 codes ("French", "Français"). */
    private static final Map<String, String> LANGUAGE_CODES_BY_NAME = new HashMap<>();
    static {
        for (String code : Locale.getISOLanguages()) {
            Locale language = Locale.of(code);
            LANGUAGE_CODES_BY_NAME.put(language.getDisplayLanguage(Locale.ENGLISH).toLowerCase(Locale.ROOT), code);
            LANGUAGE_CODES_BY_NAME.put(language.getDisplayLanguage(Locale.FRENCH).toLowerCase(Locale.ROOT), code);
        }
    }

    /** Feed list column holding the feed language when {@code datasource-language-attribute} is not configured. */
    static final String DEFAULT_LANGUAGE_ATTRIBUTE = "Language";

    // CSV mapper for parsing the catalog file.
    private final CsvMapper csvMapper;

    // ObjectMapper for JSON processing.
    private final ObjectMapper objectMapper;

    private final HttpClient httpClient;

    // Placeholder Awin API credentials; in production these would be injected via configuration.
    private final String awinAccessToken;
    private final String advertiserId;

    /**
     * Constructor.
     *
     * @param feedConfig the Awin-specific feed configuration
     * @param remoteFileCachingService service to cache remote files
     * @param dataSourceConfigService service to retrieve existing datasource properties
     * @param serialisationService service to deep copy datasource properties
     */
    public AwinFeedService(FeedConfiguration feedConfig,
                           RemoteFileCachingService remoteFileCachingService,
                           DataSourceConfigService dataSourceConfigService,
                           SerialisationService serialisationService,
                           String advertiserId,
                           String awinAccessToken
                           ) {
        super(feedConfig, remoteFileCachingService, dataSourceConfigService, serialisationService);
        this.csvMapper = CsvMapper.builder().build();
        this.objectMapper = new ObjectMapper();
        this.httpClient = HttpClient.newHttpClient();
        // Placeholder values; these should be provided via external configuration.
        this.awinAccessToken = awinAccessToken;
        this.advertiserId = advertiserId;
    }

    /**
     * Scheduled refresh of Awin datasource properties according to configuration.
     */
    @Scheduled(cron = "${feed.awin.cron:-}")
    public void scheduledLoad() {
        if (!feedConfig.getAwin().isEnabled()) {
            logger.info("Awin feed service is disabled. Skipping scheduled load.");
            return;
        }
        logger.info("Scheduled refresh of Awin datasources initiated.");
        load();
    }

    @Override
    protected Set<DataSourceProperties> loadDatasources() throws Exception {
        Set<DataSourceProperties> result = new HashSet<>();
        if (!expectsDatasources()) {
            logger.info("Awin feed service is disabled. No feed list downloaded.");
            return result;
        }

        // Use RemoteFileCachingService to download and cache the CSV catalog file (with a one-day refresh).
        CacheResourceConfig cacheConfig = new CacheResourceConfig();
        cacheConfig.setUrl(feedConfig.getCatalogUrl());
        cacheConfig.setRefreshInDays(1);
        // The catalog URL carries the Awin API key
        cacheConfig.setLogLabel("Awin catalog");
        File cachedCatalog = remoteFileCachingService.retrieve(cacheConfig);

        // Define CSV schema based on the feed configuration (header, comma separator, quoted values).
        CsvSchema schema = CsvSchema.emptySchema()
                .withHeader()
                .withColumnSeparator(',')
                .withQuoteChar('"');
        ObjectReader oReader = csvMapper.readerFor(HashMap.class).with(schema);

        MappingIterator<Map<String, String>> it = oReader.readValues(cachedCatalog);
        // Retrieve additional metadata from the Awin API and update datasource properties.
        List<AwinMerchant> merchants = retrieveAwinMerchantMetadata(awinAccessToken, advertiserId);

        // Optimization: Index merchants by ID and Name for O(1) lookup
        Map<Integer, AwinMerchant> merchantsById = merchants.stream()
                .collect(Collectors.toMap(AwinMerchant::getId, Function.identity(), (existing, replacement) -> existing));
        Map<String, AwinMerchant> merchantsByName = merchants.stream()
                .filter(m -> m.getName() != null)
                .collect(Collectors.toMap(m -> m.getName().toLowerCase(), Function.identity(), (existing, replacement) -> existing));

        Set<Market> activeMarkets = feedConfig.getAwin().getActiveMarkets();
        if (activeMarkets.isEmpty())
        {
            // An empty list would silently drop every programme: France stays the default
            logger.error("Awin active-markets is empty, falling back to FR");
            activeMarkets = Set.of(Market.FR);
        }
        int skippedByRegion = 0;
        int skippedUnknownRegion = 0;

        String languageAttribute = languageAttribute();
        int skippedByLanguage = 0;
        int skippedUnknownLanguage = 0;
        List<SecondMarketDeclaration> secondMarkets = completeSecondMarkets();
        AwinImportAges importAges = new AwinImportAges(Instant.now(), feedConfig.getAwin().getMaxImportAge());
        // Ids not found in the feed list yet: what is left at the end is out of date
        Set<String> excludedFeedIds = feedConfig.getAwin().getExcludeFeedIds();
        Set<String> unknownFeedIds = new TreeSet<>(excludedFeedIds);

        while (it.hasNext()) {
            Map<String, String> line = it.next();
            String feedId = StringUtils.trimToEmpty(line.get(FEED_ID));
            unknownFeedIds.remove(feedId);

            if (!matchesFilterAttributes(line)) {
            	continue;
            }
            // Retrieve the feed key using the attribute defined in the feed configuration.
            String feedKey = line.get(feedConfig.getDatasourceKeyAttribute());
            Integer programId = null;
            try {
                programId = Integer.valueOf(line.get("Advertiser ID"));
            } catch (NumberFormatException e) {
                // ignore
            }

            if (feedKey == null || feedKey.trim().isEmpty()) {
                // The line holds the feed URL, which carries the Awin API key: never log its values
                logger.warn("Skipping Awin catalog line of advertiser '{}' due to missing feed key (columns: {}).",
                        line.get("Advertiser ID"), line.keySet());
                continue;
            }

            AwinMerchant merchant = null;
            if (!merchants.isEmpty()) {
                if (programId != null) {
                    merchant = merchantsById.get(programId);
                }
                if (merchant == null) {
                    merchant = merchantsByName.get(feedKey.toLowerCase());
                }
            }

            // Market guard, region first: only the programmes of the active markets are indexed
            String region = programmeRegion(line, merchant);
            if (region == null) {
                skippedUnknownRegion++;
                logger.warn("Skipping Awin programme {} ({}): region unknown (column '{}' empty, no merchant metadata), active markets {}",
                        line.get("Advertiser ID"), feedKey, feedConfig.getDatasourceRegionAttribute(), activeMarkets);
                continue;
            }
            Market market = activeMarkets.stream().filter(active -> active.name().equals(region)).findFirst().orElse(null);
            if (market == null) {
                skippedByRegion++;
                logger.info("Skipping Awin programme {} ({}): region {} not in active markets {}",
                        line.get("Advertiser ID"), feedKey, region, activeMarkets);
                continue;
            }

            // Then the language: a programme of an active market may publish feeds in other languages
            String language = toLanguageCode(line.get(languageAttribute));
            if (language == null) {
                skippedUnknownLanguage++;
                logger.warn("Skipping Awin feed of programme {} ({}): language unknown (column '{}' empty or unreadable), languages of market {}: {}",
                        line.get("Advertiser ID"), feedKey, languageAttribute, market, market.languages());
                continue;
            }
            if (!market.languages().contains(language)) {
                skippedByLanguage++;
                logger.info("Skipping Awin feed of programme {} ({}): language {} not in languages of market {}: {}",
                        line.get("Advertiser ID"), feedKey, language, market, market.languages());
                continue;
            }

            // (Optional) Apply filtering logic based on excludeFeedKeyContains.
            String feedUrl = line.get(feedConfig.getDatasourceUrlAttribute());

            // Instantiate a volatile datasource (cloning an existing one or creating a new one).
            DataSourceProperties ds = getVolatileDatasource(feedKey, feedConfig, feedUrl);
            if (programId != null) {
                // The catalogue "Advertiser ID" is the programme of the Awin transactions
                ds.setAffiliationProgramId(String.valueOf(programId));
            }

            // The datasource language is the feed language, not the programme region
            ds.setLanguage(language);
            ds.setMarket(market);
            ds.setSecondMarkets(secondMarkets(secondMarkets, line, market));

            ds.setImportedAt(importAges.importedAt(line));
            ds.setNetworkFeedId(StringUtils.trimToNull(feedId));
            // A feed excluded by name stays in the list: load() drops it, and checks that each excluded name matches a feed
            if (!feedConfig.getExcludeFeedKeyContains().contains(ds.getFeedKey())) {
                // Left out here, a feed is not expected by the feed pass of its merchant either
                if (excludedFeedIds.contains(feedId)) {
                    EXCLUSION_LOGGER.info("Awin feed {} of advertiser {} ({}) excluded by configuration", feedId,
                            line.get("Advertiser ID"), feedKey);
                    continue;
                }
                if (importAges.frozen(line, ds.getImportedAt())) {
                    continue;
                }
            }

            if (!merchants.isEmpty()) {
                if (null != merchant ) {
                    ds.setDatasourceConfigName(merchant.getName());

                    ds.setLogo(merchant.getLogoUrl());
                    ds.setPortalUrl(merchant.getDisplayUrl());
                    ds.setAffiliatedPortalUrl(merchant.getClickThroughUrl());
                    ds.setName(extractNameAndTld(ds.getPortalUrl()));
                    ds.setDescription(merchant.getDescription());
                }
            } else {
                logger.warn("No Awin merchant metadata found for feed key '{}'.", feedKey);
            }

            result.add(ds);
        }
        importAges.log();
        if (!unknownFeedIds.isEmpty()) {
            logger.warn("Feed IDs of exclude-feed-ids absent from the Awin feed list: {}", unknownFeedIds);
        }
        if (result.isEmpty() && skippedByRegion + skippedUnknownRegion > 0) {
            logger.error("Awin region filter kept no programme (active markets {}, {} skipped by region, {} with unknown region): check the region column and active-markets",
                    activeMarkets, skippedByRegion, skippedUnknownRegion);
        }
        if (result.isEmpty() && skippedByLanguage + skippedUnknownLanguage > 0) {
            logger.error("Awin language filter kept no feed (active markets {}, {} skipped by language, {} with unknown language): check the language column '{}' and active-markets",
                    activeMarkets, skippedByLanguage, skippedUnknownLanguage, languageAttribute);
        }
        logger.info("Awin feeds by region and language of the active markets {}: {} kept, {} skipped by region, {} skipped with unknown region, {} skipped by language, {} skipped with unknown language",
                activeMarkets, result.size(), skippedByRegion, skippedUnknownRegion, skippedByLanguage, skippedUnknownLanguage);
        logger.info("Awin datasources loaded: {} entries", result.size());
        return result;
    }

    @Override
    protected boolean expectsDatasources() {
        return feedConfig.getAwin().isEnabled();
    }

    /**
     * Tells whether a feed list line passes the configured {@code filter-attributes} (column name to expected
     * value, case-insensitive). Without configuration the historical rule applies: {@code Membership Status} must be
     * {@code Active}. A column absent from the feed list does not filter.
     *
     * @param line feed list line
     * @return {@code true} when the line is kept
     */
    boolean matchesFilterAttributes(Map<String, String> line) {
        Map<String, String> filters = feedConfig.getFilterAttributes();
        if (filters == null || filters.isEmpty()) {
            filters = DEFAULT_FILTER_ATTRIBUTES;
        }
        for (Map.Entry<String, String> filter : filters.entrySet()) {
            String actual = line.get(filter.getKey());
            if (line.containsKey(filter.getKey()) && (actual == null || !actual.trim().equalsIgnoreCase(filter.getValue()))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Resolves the region of an Awin programme: the feed list column named by
     * {@code datasource-region-attribute} first, the merchant metadata {@code primaryRegion} otherwise.
     *
     * @param line feed list line
     * @param merchant merchant metadata of the programme, may be {@code null}
     * @return upper-case ISO country code, {@code null} when unknown
     */
    String programmeRegion(Map<String, String> line, AwinMerchant merchant) {
        String attribute = feedConfig.getDatasourceRegionAttribute();
        if (attribute != null) {
            String region = toCountryCode(line.get(attribute));
            if (region != null) {
                return region;
            }
        }
        if (merchant != null && merchant.getPrimaryRegion() != null) {
            return toCountryCode(merchant.getPrimaryRegion().getCountryCode());
        }
        return null;
    }

    /**
     * @param value ISO code ("FR") or English / French country name ("France")
     * @return upper-case ISO country code, {@code null} when blank or unrecognised
     */
    private static String toCountryCode(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() == 2) {
            String code = trimmed.toUpperCase(Locale.ROOT);
            return ISO_COUNTRY_CODES.contains(code) ? code : null;
        }
        return COUNTRY_CODES_BY_NAME.get(trimmed.toLowerCase(Locale.ROOT));
    }

    /**
     * @return the declarations of second markets that can be applied. An incomplete one is left out with an error, and
     *         the other feeds are still read
     */
    private List<SecondMarketDeclaration> completeSecondMarkets() {
        return feedConfig.getAwin().getSecondMarkets().stream().filter(declaration -> {
            if (!declaration.isComplete()) {
                logger.error("Awin second market ignored for programme {}: programme, market other than FR, feeds, "
                        + "verticals, evidence URL and evidence date are all required", declaration.programId());
            }
            return declaration.isComplete();
        }).toList();
    }

    /**
     * @param declarations declarations to apply
     * @param line         row of the feed list
     * @param homeMarket   market of the programme
     * @return the second markets declared for this very feed. Nothing in the list or in the feed gives one
     */
    private static List<SecondMarket> secondMarkets(List<SecondMarketDeclaration> declarations,
            Map<String, String> line, Market homeMarket) {
        return declarations.stream()
                .filter(declaration -> declaration.covers(line.get("Advertiser ID"), line.get("Feed ID")))
                .filter(declaration -> declaration.market() != homeMarket)
                .map(SecondMarketDeclaration::secondMarket).toList();
    }

    /**
     * @return the feed list column holding the feed language: {@code datasource-language-attribute}, the Awin
     *         {@value #DEFAULT_LANGUAGE_ATTRIBUTE} column otherwise
     */
    private String languageAttribute() {
        String attribute = feedConfig.getDatasourceLanguageAttribute();
        return attribute == null || attribute.isBlank() ? DEFAULT_LANGUAGE_ATTRIBUTE : attribute;
    }

    /**
     * @param value ISO 639-1 code ("fr"), locale ("fr_FR", "fr-FR") or English / French language name ("French",
     *              "Français")
     * @return lower-case ISO 639-1 code, {@code null} when blank or unrecognised
     */
    static String toLanguageCode(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim().toLowerCase(Locale.ROOT);
        if (trimmed.matches("[a-z]{2}([-_][a-z0-9]+)*")) {
            String code = trimmed.substring(0, 2);
            return ISO_LANGUAGE_CODES.contains(code) ? code : null;
        }
        return LANGUAGE_CODES_BY_NAME.get(trimmed);
    }

    /**
     * Retrieves Awin merchant metadata using file caching.
     * <p>
     * The API response is cached on disk (using RemoteFileCachingService) for one day.
     * </p>
     *
     * @param accessToken the Awin API access token
     * @param advertiserId the advertiser identifier
     * @return a list of AwinMerchant objects containing metadata
     * @throws Exception if the API call or parsing fails
     */
    public List<AwinMerchant> retrieveAwinMerchantMetadata(String accessToken, String advertiserId) throws Exception {
        String endpoint = "https://api.awin.com/publishers/" + advertiserId
                + "/programmes?relationship=joined&accessToken=" + accessToken;
        logger.info("Retrieving Awin merchant metadata from endpoint: {}", safeEndpointForLogs(endpoint));

        int cacheTtl = feedConfig.getAwin().getCacheTtlDays();
        File cachedResponse = remoteFileCachingService.getResource(endpoint, cacheTtl);

        if (cachedResponse == null || !cachedResponse.exists()) {
            throw new Exception("Cached response file not found for Awin merchant metadata");
        }

        // Read the file content as a UTF-8 string.
        String jsonResponse = new String(Files.readAllBytes(cachedResponse.toPath()), StandardCharsets.UTF_8);
        // Parse the JSON response to a list of AwinMerchant objects.
        List<AwinMerchant> merchants = objectMapper.readValue(jsonResponse, new TypeReference<List<AwinMerchant>>() {});
        if (merchants == null || merchants.isEmpty()) {
            throw new Exception("No merchants found for advertiserId: " + advertiserId);
        }
        logger.info("Retrieved {} Awin merchant metadata entries", merchants.size());
        return merchants;
    }

    /**
     * Retrieves Awin publisher promotions using the Offers API.
     *
     * @param accessToken Awin API access token
     * @param publisherId Awin publisher identifier
     * @return raw promotions payload
     * @throws Exception when the API call fails
     */
    public JsonNode retrieveAwinPromotions(String accessToken, String publisherId) throws Exception
    {
        String endpoint = "https://api.awin.com/publisher/" + publisherId + "/promotions";
        String body = """
                {"filters":{"membership":"joined","status":"active","type":"all"},"pagination":{"page":1,"pageSize":200}}
                """;
        logger.info("Retrieving Awin promotions from endpoint: {}", endpoint);
        return postJson(endpoint, accessToken, body);
    }

    /**
     * Retrieves Awin publisher transactions using the Transactions API.
     *
     * @param accessToken Awin API access token
     * @param publisherId Awin publisher identifier
     * @param from start date/time
     * @param to end date/time
     * @return raw transactions payload
     * @throws Exception when the API call fails
     */
    public JsonNode retrieveAwinTransactions(String accessToken, String publisherId, Instant from, Instant to) throws Exception
    {
        String endpoint = "https://api.awin.com/publishers/" + org.open4goods.commons.util.HttpUtils.urlEncode(publisherId)
                + "/transactions/?startDate=" + org.open4goods.commons.util.HttpUtils.urlEncode(formatAwinDateTime(from))
                + "&endDate=" + org.open4goods.commons.util.HttpUtils.urlEncode(formatAwinDateTime(to))
                + "&timezone=UTC&dateType=transaction";
        logger.info("Retrieving Awin transactions from endpoint: {}", safeEndpointForLogs(endpoint));
        return getJson(endpoint, accessToken);
    }

    @Override
    public String getProviderName()
    {
        return "Awin";
    }

    @Override
    public Set<AffiliationCapability> getCapabilities()
    {
        return Set.of(
            AffiliationCapability.FEEDS,
            AffiliationCapability.PROGRAMS,
            AffiliationCapability.PROMOTIONS,
            AffiliationCapability.TRANSACTIONS,
            AffiliationCapability.TRACKING
        );
    }

    @Override
    protected Collection<AffiliationProgram> loadProgramsInternal() throws Exception
    {
        if (awinAccessToken == null || awinAccessToken.trim().isEmpty() || advertiserId == null || advertiserId.trim().isEmpty())
        {
            return Collections.emptyList();
        }
        List<AwinMerchant> raw = retrieveAwinMerchantMetadata(awinAccessToken, advertiserId);
        if (raw == null || raw.isEmpty())
        {
            return Collections.emptyList();
        }
        List<AffiliationProgram> list = new ArrayList<>();
        for (AwinMerchant m : raw)
        {
            AffiliationProgram ap = new AffiliationProgram();
            ap.setProviderName(getProviderName());
            ap.setProgramId(String.valueOf(m.getId()));
            ap.setAdvertiserName(m.getName());
            ap.setStatus("ACTIVE"); // Joined merchants are active
            
            if (m.getPrimaryRegion() != null && m.getPrimaryRegion().getCountryCode() != null)
            {
                ap.setCountryCodes(Set.of(m.getPrimaryRegion().getCountryCode().toUpperCase()));
            }
            ap.setLogoUrl(m.getLogoUrl());
            ap.setPortalUrl(m.getDisplayUrl());
            ap.setTrackingUrl(m.getClickThroughUrl());
            ap.setDescription(m.getDescription());
            
            list.add(ap);
        }
        return list;
    }

    @Override
    protected Collection<AffiliationPromotion> loadPromotionsInternal() throws Exception
    {
        if (isBlank(awinAccessToken) || isBlank(advertiserId))
        {
            return Collections.emptyList();
        }
        JsonNode root = retrieveAwinPromotions(awinAccessToken, advertiserId);
        return parseAwinPromotions(root);
    }

    Collection<AffiliationPromotion> parseAwinPromotions(JsonNode root)
    {
        JsonNode offersNode = arrayNode(root, "promotions", "offers", "results", "data", "items");
        if (offersNode == null)
        {
            return Collections.emptyList();
        }

        List<AffiliationPromotion> list = new ArrayList<>();
        for (JsonNode node : offersNode)
        {
            AffiliationPromotion promotion = new AffiliationPromotion();
            JsonNode advertiser = node.path("advertiser");
            JsonNode voucher = node.path("voucher");
            promotion.setProviderName(getProviderName());
            promotion.setProgramId(firstNonBlank(textOrNull(advertiser, "id"), textOrNull(node, "advertiserId"), textOrNull(node, "programId")));
            promotion.setAdvertiserName(firstNonBlank(textOrNull(advertiser, "name"), textOrNull(node, "advertiserName")));
            promotion.setTitle(textOrNull(node, "title"));
            promotion.setDescription(textOrNull(node, "description"));
            promotion.setVoucherCode(firstNonBlank(textOrNull(voucher, "code"), textOrNull(node, "voucherCode")));
            promotion.setDiscountType(firstNonBlank(textOrNull(node, "type"), textOrNull(node, "discountType")));
            promotion.setStartDate(parseLocalDate(textOrNull(node, "startDate")));
            promotion.setEndDate(parseLocalDate(textOrNull(node, "endDate")));
            promotion.setLandingUrl(firstNonBlank(textOrNull(node, "url"), textOrNull(node, "landingUrl")));
            promotion.setTrackingUrl(firstNonBlank(textOrNull(node, "urlTracking"), textOrNull(node, "trackingUrl")));
            promotion.setConditions(firstNonBlank(textOrNull(node, "terms"), textOrNull(node, "conditions")));

            Set<String> countryCodes = parseRegionCodes(node.path("regions"));
            if (!countryCodes.isEmpty())
            {
                promotion.setCountryCodes(countryCodes);
            }
            list.add(promotion);
        }
        return list;
    }

    @Override
    public Collection<AffiliationTransaction> getTransactions(Instant from, Instant to)
    {
        if (isBlank(awinAccessToken) || isBlank(advertiserId))
        {
            return Collections.emptyList();
        }
        try
        {
            JsonNode root = retrieveAwinTransactions(awinAccessToken, advertiserId, from, to);
            return parseAwinTransactions(root);
        }
        catch (Exception e)
        {
            logger.warn("Failed to retrieve/parse Awin transactions.", e);
            return Collections.emptyList();
        }
    }

    Collection<AffiliationTransaction> parseAwinTransactions(JsonNode root)
    {
        JsonNode transactionsNode = arrayNode(root, "transactions", "results", "data", "items");
        if (transactionsNode == null)
        {
            return Collections.emptyList();
        }

        List<AffiliationTransaction> list = new ArrayList<>();
        for (JsonNode node : transactionsNode)
        {
            AffiliationTransaction transaction = new AffiliationTransaction();
            transaction.setProviderName(getProviderName());
            transaction.setTransactionId(firstNonBlank(textOrNull(node, "id"), textOrNull(node, "transactionId"), textOrNull(node, "transaction_id")));
            transaction.setProgramId(firstNonBlank(textOrNull(node, "advertiserId"), textOrNull(node, "programId"), textOrNull(node, "awinAdvertiserId")));
            transaction.setClickDate(parseInstant(firstNonBlank(textOrNull(node, "clickDate"), textOrNull(node, "clickTime"))));
            transaction.setTransactionDate(parseInstant(firstNonBlank(textOrNull(node, "transactionDate"), textOrNull(node, "transactionTime"), textOrNull(node, "date"))));
            transaction.setStatus(textOrNull(node, "status"));
            transaction.setSaleAmount(firstBigDecimal(node, "saleAmount", "amount", "transactionAmount"));
            transaction.setCommissionAmount(firstBigDecimal(node, "commissionAmount", "commission"));
            transaction.setCurrency(firstNonBlank(textOrNull(node, "currency"), textOrNull(node.path("saleAmount"), "currency"), textOrNull(node.path("amount"), "currency")));
            transaction.setSubId(firstNonBlank(textOrNull(node, "clickRef"), textOrNull(node, "clickref"), textOrNull(node, "clickRef1")));
            transaction.setProductId(firstBasketProductId(node.path("basketProducts")));
            list.add(transaction);
        }
        return list;
    }

    @Override
    public String buildTrackingLink(String programId, String targetUrl, Map<String, String> subIds)
    {
        if (programId == null || programId.trim().isEmpty())
        {
            return targetUrl;
        }
        
        StringBuilder sb = new StringBuilder("https://www.awin1.com/cread.php");
        sb.append("?awinmid=").append(org.open4goods.commons.util.HttpUtils.urlEncode(programId));
        if (advertiserId != null && !advertiserId.trim().isEmpty())
        {
            sb.append("&awinaffid=").append(org.open4goods.commons.util.HttpUtils.urlEncode(advertiserId));
        }
        if (targetUrl != null && !targetUrl.trim().isEmpty())
        {
            sb.append("&ued=").append(org.open4goods.commons.util.HttpUtils.urlEncode(targetUrl));
        }
        
        if (subIds != null && !subIds.isEmpty())
        {
            int index = 1;
            for (Map.Entry<String, String> entry : subIds.entrySet())
            {
                String key = (index == 1) ? "clickref" : "clickref" + index;
                sb.append("&").append(key).append("=").append(org.open4goods.commons.util.HttpUtils.urlEncode(entry.getValue()));
                index++;
            }
        }
        return sb.toString();
    }

    private JsonNode getJson(String endpoint, String accessToken) throws Exception
    {
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .header("Authorization", "Bearer " + accessToken)
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseSuccessfulResponse(endpoint, response);
    }

    private JsonNode postJson(String endpoint, String accessToken, String body) throws Exception
    {
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .header("Authorization", "Bearer " + accessToken)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        return parseSuccessfulResponse(endpoint, response);
    }

    private JsonNode parseSuccessfulResponse(String endpoint, HttpResponse<String> response) throws Exception
    {
        if (response.statusCode() < 200 || response.statusCode() >= 300)
        {
            throw new IllegalStateException("Awin API call failed for " + safeEndpointForLogs(endpoint)
                    + " with HTTP status " + response.statusCode());
        }
        return objectMapper.readTree(response.body());
    }

    private String formatAwinDateTime(Instant instant)
    {
        return DateTimeFormatter.ISO_INSTANT.format(instant);
    }

    private JsonNode arrayNode(JsonNode root, String... fields)
    {
        if (root == null)
        {
            return null;
        }
        if (root.isArray())
        {
            return root;
        }
        for (String field : fields)
        {
            JsonNode candidate = root.path(field);
            if (!candidate.isMissingNode() && candidate.isArray())
            {
                return candidate;
            }
        }
        return null;
    }

    private Set<String> parseRegionCodes(JsonNode regions)
    {
        if (regions == null || regions.isMissingNode() || regions.isNull())
        {
            return Collections.emptySet();
        }
        JsonNode listNode = regions.path("list");
        if (!listNode.isArray())
        {
            return Collections.emptySet();
        }
        Set<String> result = new HashSet<>();
        for (JsonNode region : listNode)
        {
            String code = textOrNull(region, "countryCode");
            if (!isBlank(code))
            {
                result.add(code.toUpperCase());
            }
        }
        return result;
    }

    private LocalDate parseLocalDate(String value)
    {
        if (isBlank(value))
        {
            return null;
        }
        try
        {
            return LocalDate.parse(value.trim().substring(0, 10));
        }
        catch (Exception ignored)
        {
            return null;
        }
    }

    private Instant parseInstant(String value)
    {
        if (isBlank(value))
        {
            return null;
        }
        try
        {
            return Instant.parse(value.trim());
        }
        catch (Exception ignored)
        {
            return null;
        }
    }

    private BigDecimal firstBigDecimal(JsonNode node, String... fields)
    {
        for (String field : fields)
        {
            BigDecimal parsed = parseBigDecimal(node.path(field));
            if (parsed != null)
            {
                return parsed;
            }
        }
        return null;
    }

    private BigDecimal parseBigDecimal(JsonNode node)
    {
        if (node == null || node.isMissingNode() || node.isNull())
        {
            return null;
        }
        JsonNode amountNode = node.path("amount");
        String value = amountNode.isMissingNode() ? node.asText() : amountNode.asText();
        if (isBlank(value))
        {
            return null;
        }
        try
        {
            return new BigDecimal(value.trim());
        }
        catch (Exception ignored)
        {
            return null;
        }
    }

    private String firstBasketProductId(JsonNode basketProducts)
    {
        if (basketProducts == null || !basketProducts.isArray() || basketProducts.isEmpty())
        {
            return null;
        }
        JsonNode first = basketProducts.get(0);
        return firstNonBlank(textOrNull(first, "productId"), textOrNull(first, "sku"), textOrNull(first, "id"));
    }

    private String textOrNull(JsonNode node, String field)
    {
        if (node == null || field == null)
        {
            return null;
        }
        JsonNode v = node.get(field);
        if (v == null || v.isNull())
        {
            return null;
        }
        String s = v.asText();
        return isBlank(s) ? null : s;
    }

    private String firstNonBlank(String... values)
    {
        if (values == null)
        {
            return null;
        }
        for (String value : values)
        {
            if (!isBlank(value))
            {
                return value;
            }
        }
        return null;
    }

    private boolean isBlank(String value)
    {
        return org.open4goods.commons.util.HttpUtils.isBlank(value);
    }

    private String safeEndpointForLogs(String endpoint)
    {
        return org.open4goods.commons.util.HttpUtils.safeEndpointForLogs(endpoint)
                .replaceAll("(accessToken=)([^&]+)", "$1****");
    }
}
