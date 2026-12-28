package org.open4goods.services.feedservice.service;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.config.yml.datasource.FeedFormat;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.commons.util.HttpUtils;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.affiliation.AffiliationCapability;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.model.affiliation.AffiliationTransaction;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.scheduling.annotation.Scheduled;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Feed service implementation for Kwanko.
 * 
 * @author open4goods
 */
public class KwankoFeedService extends AbstractFeedService
{
    private static final String BASE_URL = "https://api.kwanko.com";
    private static final String PRODUCT_FEED_AD_TYPE = "product_feed";
    private static final String VOUCHER_CODE_AD_TYPE = "voucher_code";
    private static final String DEEPLINK_AD_TYPE = "deeplink";
    /**
     * A Kwanko offer url is tracked when it points to a Kwanko tracking host ({@code action.metaffiliation.com}) or
     * carries a Kwanko click token ({@code P...S1U...V4}), also used by first-party tracking domains such as
     * {@code qby.mda-electromenager.com/?P5122F758B41F15S1UC41363f080465V4}.
     */
    static final String KWANKO_TRACKED_URL_PATTERN =
            "^(?i:https?://(?:[^/?#]*\\.)?(?:metaffiliation|netaffiliation|kwanko)\\.com)(?:[:/?#]|$)"
            + "|[?&=/]P[0-9A-F]+S[0-9]+U[0-9A-Za-z]+V[0-9]+(?:[&#/]|$)";
    private static final String[] KWANKO_PRODUCT_URL_COLUMNS = {"product_url", "Product page URL", "page url", "Product URL", "url", "URL", "link", "merchant_deep_link"};
    private static final String[] KWANKO_TRACKED_URL_COLUMNS = {"tracking_url", "tracked_url", "deeplink", "tracking_link", "merchant_deep_link", "URL"};
    private static final String[] KWANKO_NAME_COLUMNS = {"product_name", "Product name", "Name", "name", "title", "Title", "product_title"};
    private static final String[] KWANKO_PRICE_COLUMNS = {"price", "Price", "Current price", "product_price", "sale_price", "search_price", "price_vat_inc", "StrikePrice"};
    private static final String[] KWANKO_DESCRIPTION_COLUMNS = {"description", "Description", "Product description", "product_description", "short_description", "long_description"};
    private static final String[] KWANKO_IMAGE_COLUMNS = {"image_url", "Image", "URL related to the big image", "Image URL", "image", "picture", "picture_url", "product_image", "large_image"};
    private static final String[] KWANKO_STOCK_COLUMNS = {"availability", "Availability", "Stock status", "in_stock", "stock", "stock_status", "StockIndicator"};
    private static final String[] KWANKO_GTIN_COLUMNS = {"gtin", "GTIN", "ean", "EAN", "ean13", "EAN13", "isbn", "ISBN", "barcode", "product_gtin"};
    private static final String[] KWANKO_BRAND_COLUMNS = {"brand", "Brand", "brand_name", "Brand name", "manufacturer", "Manufacturer"};
    private static final String[] KWANKO_MODEL_COLUMNS = {"model", "Model", "reference", "Internal reference", "Manufacturer reference", "product_reference", "ManafuacturerNumber"};
    private static final String[] KWANKO_MPN_COLUMNS = {"mpn", "MPN"};
    private static final String[] KWANKO_SKU_COLUMNS = {"sku", "SKU"};
    /**
     * Element names of XML product feeds (Netaffiliation {@code feed.php}, Google Shopping RSS), added after the CSV
     * columns. Columns are compared without case, accents nor separators ({@code g:image_link} is {@code image_link}).
     */
    private static final String[] KWANKO_XML_URL_COLUMNS = {"url_produit", "lien", "link"};
    private static final String[] KWANKO_XML_NAME_COLUMNS = {"nom", "titre", "libelle"};
    private static final String[] KWANKO_XML_PRICE_COLUMNS = {"prix", "prix_ttc", "sale_price", "prix_barre"};
    private static final String[] KWANKO_XML_IMAGE_COLUMNS = {"image_link", "url_image", "image_url", "img", "photo"};
    private static final String[] KWANKO_XML_STOCK_COLUMNS = {"disponibilite", "stock"};
    private static final String[] KWANKO_XML_DESCRIPTION_COLUMNS = {"descriptif"};
    private static final String[] KWANKO_XML_GTIN_COLUMNS = {"ean13", "code_ean"};
    private static final String[] KWANKO_XML_BRAND_COLUMNS = {"marque"};

    private final String token;
    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public KwankoFeedService(FeedConfiguration feedConfig,
                             RemoteFileCachingService remoteFileCachingService,
                             DataSourceConfigService dataSourceConfigService,
                             SerialisationService serialisationService,
                             String token)
    {
        super(feedConfig, remoteFileCachingService, dataSourceConfigService, serialisationService);
        this.token = token;
        this.httpClient = HttpClient.newHttpClient();
        this.objectMapper = new ObjectMapper();
    }

    @Scheduled(cron = "${feed.kwanko.cron:-}")
    public void scheduledLoad()
    {
        if (!isEnabled())
        {
            logger.info("Kwanko feed service is disabled. Skipping scheduled load.");
            return;
        }
        logger.info("Scheduled refresh of Kwanko datasources initiated.");
        load();
    }

    @Override
    protected Set<DataSourceProperties> loadDatasources() throws Exception
    {
        Set<DataSourceProperties> result = new HashSet<>();
        if (!isEnabled() || isBlank(token))
        {
            logger.info("Kwanko feed service is disabled or token is blank. Returning empty datasource set.");
            return result;
        }

        JsonNode root = retrieveKwankoAds(PRODUCT_FEED_AD_TYPE);
        JsonNode adsNode = arrayNode(root, "ads", "data", "items");
        if (adsNode == null)
        {
            logger.warn("Kwanko product feed payload has no supported ads array.");
            return result;
        }

        return buildDatasources(selectCsvProductFeedAds(adsNode), loadClickTemplatesByCampaign());
    }

    /**
     * Builds the datasources of the selected product-feed ads: the CSV ads, and the XML-only ads when
     * {@code feed.kwanko.xml.enabled} is true.
     *
     * @param selection product-feed ads sorted by format
     * @param clickTemplates deeplink click templates by campaign id
     * @return the datasources to index
     */
    Set<DataSourceProperties> buildDatasources(KwankoFeedSelection selection, Map<String, String> clickTemplates) throws Exception
    {
        Set<DataSourceProperties> result = new HashSet<>();
        boolean xmlEnabled = isXmlEnabled();
        List<KwankoProductFeedAd> ads = new ArrayList<>(selection.csvAds());
        if (xmlEnabled)
        {
            ads.addAll(selection.xmlOnlyAds());
        }
        int withoutClickTemplate = 0;
        int xmlEmitted = 0;
        for (KwankoProductFeedAd adCandidate : ads)
        {
            DataSourceProperties ds = getVolatileDatasource(adCandidate.feedKey(), feedConfig, adCandidate.feedUrl());
            applyKwankoCsvDefaults(ds);
            if (adCandidate.format() == KwankoFeedFormat.XML)
            {
                applyKwankoXmlDefaults(ds);
                xmlEmitted++;
            }
            if (!applyTrackingDefaults(ds, isBlank(adCandidate.campaignId()) ? null : clickTemplates.get(adCandidate.campaignId())))
            {
                withoutClickTemplate++;
                logger.warn("Kwanko product feed '{}' (campaign {}) has no deeplink click template: its untracked offers will be rejected.",
                        adCandidate.feedKey(), adCandidate.campaignId());
            }
            applyCampaign(ds, adCandidate);
            result.add(ds);
        }

        // The production log level is WARN: a feed read as XML or left aside (XML-only, ambiguous) must be visible there
        String classification = "Kwanko product-feed classification: csv_emitted={}, xml_emitted={}, xml_replaced_by_csv={}, xml_only={}, ambiguous={}, xml_enabled={}";
        Object[] counts = {selection.csvAds().size(), xmlEmitted, selection.xmlReplacedByCsv(), selection.xmlOnly(), selection.ambiguous(), xmlEnabled};
        if (selection.xmlOnly() > 0 || selection.ambiguous() > 0)
        {
            logger.warn(classification, counts);
            if (!xmlEnabled && selection.xmlOnly() > 0)
            {
                logger.warn("Kwanko XML-only product feeds not indexed (feed.kwanko.xml.enabled=false): {}",
                        selection.xmlOnlyAds().stream().map(KwankoProductFeedAd::feedKey).toList());
            }
        }
        else
        {
            logger.info(classification, counts);
        }
        logger.info("Kwanko datasources loaded: {} entries ({} without deeplink click template)", result.size(), withoutClickTemplate);
        return result;
    }

    /**
     * Names the datasource after its campaign (merchant name, portal url, logo, description).
     */
    private void applyCampaign(DataSourceProperties ds, KwankoProductFeedAd adCandidate)
    {
        JsonNode campaign = adCandidate.ad().path("campaign");
        ds.setDatasourceConfigName(firstNonBlank(textOrNull(campaign, "name"), adCandidate.feedKey()));
        String campaignUrl = textOrNull(campaign, "url");
        ds.setName(campaignUrl != null ? extractNameAndTld(campaignUrl) : adCandidate.feedKey());
        ds.setPortalUrl(campaignUrl);
        ds.setLogo(textOrNull(campaign, "logo"));
        ds.setDescription(textOrNull(campaign, "description"));
    }

    @Override
    protected boolean expectsDatasources()
    {
        return isEnabled();
    }

    @Override
    public String getProviderName()
    {
        return "Kwanko";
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
        if (!isEnabled() || isBlank(token))
        {
            return Collections.emptyList();
        }
        return parseKwankoPrograms(retrieveKwankoCampaigns());
    }

    Collection<AffiliationProgram> parseKwankoPrograms(JsonNode root)
    {
        JsonNode campaignsNode = arrayNode(root, "campaigns", "data", "items");
        if (campaignsNode == null)
        {
            return Collections.emptyList();
        }

        List<AffiliationProgram> list = new ArrayList<>();
        for (JsonNode campaign : campaignsNode)
        {
            AffiliationProgram program = new AffiliationProgram();
            program.setProviderName(getProviderName());
            program.setProgramId(textOrNull(campaign, "id"));
            program.setAdvertiserName(textOrNull(campaign, "name"));
            program.setStatus(firstNonBlank(textOrNull(campaign, "state"), "active"));
            program.setPortalUrl(textOrNull(campaign, "url"));
            program.setLogoUrl(textOrNull(campaign, "logo"));
            program.setDescription(textOrNull(campaign, "description"));
            program.setCurrency(textOrNull(campaign, "currency"));
            program.setCookieDurationDays(firstInteger(campaign, "postclick_default", "postclick"));
            program.setCategories(stringSet(campaign.path("iab_categories")));
            program.setCountryCodes(countriesFromLanguages(campaign.path("languages")));

            JsonNode payout = campaign.path("payout");
            if (!payout.isMissingNode())
            {
                program.setCookieDurationDays(firstInteger(payout, "postclick", "postclick_default"));
            }

            list.add(program);
        }
        return list;
    }

    @Override
    protected Collection<AffiliationPromotion> loadPromotionsInternal() throws Exception
    {
        if (!isEnabled() || isBlank(token))
        {
            return Collections.emptyList();
        }
        return parseKwankoPromotions(retrieveKwankoAds(VOUCHER_CODE_AD_TYPE));
    }

    Collection<AffiliationPromotion> parseKwankoPromotions(JsonNode root)
    {
        JsonNode adsNode = arrayNode(root, "ads", "data", "items");
        if (adsNode == null)
        {
            return Collections.emptyList();
        }

        List<AffiliationPromotion> list = new ArrayList<>();
        for (JsonNode ad : adsNode)
        {
            JsonNode campaign = ad.path("campaign");
            AffiliationPromotion promotion = new AffiliationPromotion();
            promotion.setProviderName(getProviderName());
            promotion.setProgramId(textOrNull(campaign, "id"));
            promotion.setAdvertiserName(textOrNull(campaign, "name"));
            promotion.setTitle(textOrNull(ad, "name"));
            promotion.setDescription(textOrNull(ad, "description"));
            promotion.setVoucherCode(textOrNull(ad, "code"));
            promotion.setDiscountType(textOrNull(ad, "type"));
            promotion.setStartDate(parseLocalDate(textOrNull(ad.path("validity_date"), "start")));
            promotion.setEndDate(parseLocalDate(textOrNull(ad.path("validity_date"), "end")));
            promotion.setTrackingUrl(firstTrackedUrl(ad.path("tracked_material_per_websites"), "click"));
            promotion.setLandingUrl(textOrNull(campaign, "url"));
            promotion.setConditions(firstNonBlank(textOrNull(ad, "conditions"), textOrNull(ad, "group_name")));
            promotion.setCountryCodes(countriesFromLanguages(campaign.path("languages")));
            list.add(promotion);
        }
        return list;
    }

    @Override
    public Collection<AffiliationTransaction> getTransactions(Instant from, Instant to)
    {
        if (!isEnabled() || isBlank(token))
        {
            return Collections.emptyList();
        }
        try
        {
            return parseKwankoTransactions(retrieveKwankoConversions(from, to));
        }
        catch (Exception e)
        {
            logger.warn("Failed to retrieve/parse Kwanko conversions.", e);
            return Collections.emptyList();
        }
    }

    Collection<AffiliationTransaction> parseKwankoTransactions(JsonNode root)
    {
        JsonNode conversionsNode = arrayNode(root, "conversions", "data", "items");
        if (conversionsNode == null)
        {
            return Collections.emptyList();
        }

        List<AffiliationTransaction> list = new ArrayList<>();
        for (JsonNode conversion : conversionsNode)
        {
            JsonNode campaign = conversion.path("campaign");
            JsonNode websitePerLanguage = firstArrayElement(conversion.path("websites_per_language"));
            JsonNode earnings = firstExisting(conversion, "earnings", "spending");
            if (earnings.isEmpty())
            {
                earnings = firstExisting(websitePerLanguage, "earnings", "spending");
            }
            AffiliationTransaction transaction = new AffiliationTransaction();
            transaction.setProviderName(getProviderName());
            transaction.setTransactionId(firstNonBlank(textOrNull(conversion, "unique_conversion_id"), textOrNull(conversion, "kwanko_id")));
            transaction.setProgramId(textOrNull(campaign, "id"));
            transaction.setTransactionDate(parseInstant(textOrNull(conversion, "completed_at")));
            transaction.setStatus(textOrNull(conversion, "state"));
            transaction.setCommissionAmount(parseBigDecimal(firstNonBlank(textOrNull(earnings, "value"), textOrNull(earnings, "countervalue"))));
            transaction.setCurrency(firstNonBlank(textOrNull(campaign, "currency"), textOrNull(conversion, "countervalue_currency")));
            transaction.setSubId(firstArgsite(conversion.path("websites_per_language")));
            list.add(transaction);
        }
        return list;
    }

    @Override
    public String buildTrackingLink(String programId, String targetUrl, Map<String, String> subIds)
    {
        if (isBlank(token) || isBlank(programId) || isBlank(targetUrl))
        {
            return targetUrl;
        }
        try
        {
            JsonNode root = retrieveKwankoAds(DEEPLINK_AD_TYPE, programId);
            JsonNode adsNode = arrayNode(root, "ads", "data", "items");
            if (adsNode == null)
            {
                return targetUrl;
            }
            for (JsonNode ad : adsNode)
            {
                String clickPattern = firstTrackedUrl(ad.path("tracked_material_per_websites"), "click");
                if (!isBlank(clickPattern))
                {
                    return clickPattern.replace("{XXX}", HttpUtils.urlEncode(targetUrl));
                }
            }
        }
        catch (Exception e)
        {
            logger.warn("Failed to build Kwanko tracking link from deeplink ad.", e);
        }
        return targetUrl;
    }

    /**
     * Loads the deeplink click template ({@code tracked_material_per_websites[].urls.click} containing
     * {@value CsvDataSourceProperties#TRACKING_LINK_PLACEHOLDER}) of every campaign, in a single API call.
     *
     * @return click templates by campaign id, empty when the deeplink ads cannot be retrieved
     */
    private Map<String, String> loadClickTemplatesByCampaign()
    {
        try
        {
            return clickTemplatesByCampaign(retrieveKwankoAds(DEEPLINK_AD_TYPE));
        }
        catch (Exception e)
        {
            logger.warn("Failed to retrieve Kwanko deeplink ads: untracked product feed offers will be rejected.", e);
            return new LinkedHashMap<>();
        }
    }

    /**
     * Maps each campaign to the first click template of its deeplink ads that contains the url placeholder.
     *
     * @param root deeplink ads payload
     * @return click templates by campaign id
     */
    Map<String, String> clickTemplatesByCampaign(JsonNode root)
    {
        Map<String, String> templates = new LinkedHashMap<>();
        JsonNode adsNode = arrayNode(root, "ads", "data", "items");
        if (adsNode == null)
        {
            return templates;
        }
        for (JsonNode ad : adsNode)
        {
            String campaignId = campaignId(ad);
            String clickPattern = firstTrackedUrl(ad.path("tracked_material_per_websites"), "click");
            if (!isBlank(campaignId) && clickPattern != null && clickPattern.contains(CsvDataSourceProperties.TRACKING_LINK_PLACEHOLDER))
            {
                templates.putIfAbsent(campaignId, clickPattern);
            }
        }
        return templates;
    }

    /**
     * Requires a tracked url for every offer of a Kwanko product feed (see {@link #KWANKO_TRACKED_URL_PATTERN}), and
     * gives the campaign deeplink click template used to track the rows whose url is direct. Values already set in the
     * datasource YAML are kept.
     *
     * @param datasource datasource generated from the product-feed ad
     * @param clickTemplate deeplink click template of the campaign, or {@code null}
     * @return {@code true} if the datasource has a tracking link template
     */
    boolean applyTrackingDefaults(DataSourceProperties datasource, String clickTemplate)
    {
        CsvDataSourceProperties csv = datasource.getCsvDatasource();
        if (isBlank(csv.getTrackedUrlPattern()))
        {
            csv.setTrackedUrlPattern(KWANKO_TRACKED_URL_PATTERN);
        }
        if (isBlank(csv.getTrackingLinkTemplate()))
        {
            csv.setTrackingLinkTemplate(clickTemplate);
        }
        return !isBlank(csv.getTrackingLinkTemplate());
    }

    private boolean isEnabled()
    {
        return feedConfig != null && feedConfig.getKwanko() != null && feedConfig.getKwanko().isEnabled();
    }

    private boolean isXmlEnabled()
    {
        return isEnabled() && feedConfig.getKwanko().getXml() != null && feedConfig.getKwanko().getXml().isEnabled();
    }

    /**
     * Reads the datasource files as XML and adds the element names of XML product feeds to the CSV defaults set by
     * {@link #applyKwankoCsvDefaults(DataSourceProperties)}. Columns set in the datasource YAML are kept.
     *
     * @param datasource datasource generated from an XML product-feed ad
     */
    static void applyKwankoXmlDefaults(DataSourceProperties datasource)
    {
        CsvDataSourceProperties csv = datasource.getCsvDatasource();
        csv.setFeedFormat(FeedFormat.XML);
        addAllIfDefault(csv.getPrice(), KWANKO_PRICE_COLUMNS, KWANKO_XML_PRICE_COLUMNS);
        addAllIfDefault(csv.getDescription(), KWANKO_DESCRIPTION_COLUMNS, KWANKO_XML_DESCRIPTION_COLUMNS);
        addAllIfDefault(csv.getImage(), KWANKO_IMAGE_COLUMNS, KWANKO_XML_IMAGE_COLUMNS);
        addAllIfDefault(csv.getInStock(), KWANKO_STOCK_COLUMNS, KWANKO_XML_STOCK_COLUMNS);
        addAllIfDefault(csv.getReferentiel().get(ReferentielKey.GTIN), KWANKO_GTIN_COLUMNS, KWANKO_XML_GTIN_COLUMNS);
        addAllIfDefault(csv.getReferentiel().get(ReferentielKey.BRAND), KWANKO_BRAND_COLUMNS, KWANKO_XML_BRAND_COLUMNS);
        // Url and name are single columns: the worker adds its own defaults after them, then these ones
        if (KWANKO_PRODUCT_URL_COLUMNS[0].equals(csv.getUrl()))
        {
            csv.setUrl(KWANKO_XML_URL_COLUMNS[0]);
        }
        if (KWANKO_NAME_COLUMNS[0].equals(csv.getName()))
        {
            csv.setName(KWANKO_XML_NAME_COLUMNS[0]);
        }
    }

    /**
     * Adds the XML column names to a column set that only holds the Kwanko CSV defaults.
     */
    private static void addAllIfDefault(Set<String> existing, String[] csvDefaults, String[] xmlColumns)
    {
        if (existing != null && existing.equals(new LinkedHashSet<>(List.of(csvDefaults))))
        {
            existing.addAll(List.of(xmlColumns));
        }
    }

    /**
     * Applies Kwanko V4 product-feed defaults documented for publisher ads while preserving
     * any datasource-specific mapping already configured in YAML.
     *
     * @param datasource datasource generated from the product-feed ad
     */
    private void applyKwankoCsvDefaults(DataSourceProperties datasource)
    {
        if (datasource.getCsvDatasource() == null)
        {
            datasource.setCsvDatasource(new CsvDataSourceProperties());
        }
        CsvDataSourceProperties csv = datasource.getCsvDatasource();
        csv.setImportAllAttributes(true);
        if (csv.getCurrency() == null)
        {
            csv.setCurrency(datasource.effectiveCurrency());
        }
        if (isBlank(csv.getUrl()))
        {
            csv.setUrl(firstHeader(KWANKO_PRODUCT_URL_COLUMNS));
        }
        if (isBlank(csv.getAffiliatedUrl()))
        {
            csv.setAffiliatedUrl(firstHeader(KWANKO_TRACKED_URL_COLUMNS));
        }
        if (isBlank(csv.getName()))
        {
            csv.setName(firstHeader(KWANKO_NAME_COLUMNS));
        }
        addAllIfEmpty(csv.getPrice(), csv::setPrice, KWANKO_PRICE_COLUMNS);
        addAllIfEmpty(csv.getDescription(), csv::setDescription, KWANKO_DESCRIPTION_COLUMNS);
        addAllIfEmpty(csv.getImage(), csv::setImage, KWANKO_IMAGE_COLUMNS);
        addAllIfEmpty(csv.getInStock(), csv::setInStock, KWANKO_STOCK_COLUMNS);
        addReferentielDefaults(csv, ReferentielKey.GTIN, KWANKO_GTIN_COLUMNS);
        addReferentielDefaults(csv, ReferentielKey.BRAND, KWANKO_BRAND_COLUMNS);
        addReferentielDefaults(csv, ReferentielKey.MODEL, KWANKO_MODEL_COLUMNS);
        addAllIfEmpty(csv.getMpn(), csv::setMpn, KWANKO_MPN_COLUMNS);
        addAllIfEmpty(csv.getSku(), csv::setSku, KWANKO_SKU_COLUMNS);
    }

    private String firstHeader(String[] headers)
    {
        return headers.length == 0 ? null : headers[0];
    }

    private void addAllIfEmpty(Set<String> existing, java.util.function.Consumer<Set<String>> setter, String... values)
    {
        if (existing == null || existing.isEmpty())
        {
            setter.accept(new LinkedHashSet<>(List.of(values)));
        }
    }

    private void addReferentielDefaults(CsvDataSourceProperties csv, ReferentielKey key, String... values)
    {
        Set<String> existing = csv.getReferentiel().computeIfAbsent(key, ignored -> new LinkedHashSet<>());
        if (existing.isEmpty())
        {
            existing.addAll(List.of(values));
        }
    }

    KwankoFeedSelection selectCsvProductFeedAds(JsonNode adsNode)
    {
        if (adsNode == null || !adsNode.isArray())
        {
            return new KwankoFeedSelection(List.of(), List.of(), 0, 0);
        }

        List<KwankoProductFeedAd> candidates = new ArrayList<>();
        for (JsonNode ad : adsNode)
        {
            String feedUrl = firstTrackedValue(ad.path("tracked_material_per_websites"), "product_feed");
            if (isBlank(feedUrl))
            {
                logger.warn("Skipping Kwanko product feed '{}' because no product_feed URL was found.", textOrNull(ad, "id"));
                continue;
            }

            String feedKey = firstNonBlank(textOrNull(ad, "name"), textOrNull(ad, "id"));
            if (isBlank(feedKey))
            {
                logger.warn("Skipping Kwanko product feed because no id/name was found.");
                continue;
            }

            KwankoFeedFormat format = KwankoFeedFormat.from(textOrNull(ad, "format"), feedUrl);
            if (format == KwankoFeedFormat.UNKNOWN)
            {
                logger.warn("Skipping Kwanko product feed '{}' (id={}) because format '{}' is unsupported.",
                        feedKey,
                        textOrNull(ad, "id"),
                        textOrNull(ad, "format"));
                continue;
            }
            candidates.add(new KwankoProductFeedAd(ad, feedKey, feedUrl, format, campaignId(ad), normalizedFeedName(feedKey)));
        }

        Map<String, List<KwankoProductFeedAd>> byEquivalentKey = candidates.stream()
                .collect(Collectors.groupingBy(KwankoProductFeedAd::equivalentKey, LinkedHashMap::new, Collectors.toList()));

        Set<KwankoProductFeedAd> emitted = new LinkedHashSet<>();
        Set<KwankoProductFeedAd> unresolvedXml = new LinkedHashSet<>();
        int xmlReplacedByCsv = 0;
        int ambiguous = 0;

        for (List<KwankoProductFeedAd> group : byEquivalentKey.values())
        {
            List<KwankoProductFeedAd> csv = byFormat(group, KwankoFeedFormat.CSV);
            List<KwankoProductFeedAd> xml = byFormat(group, KwankoFeedFormat.XML);
            emitted.addAll(csv);
            if (!xml.isEmpty())
            {
                if (csv.size() == 1)
                {
                    xmlReplacedByCsv += xml.size();
                }
                else if (csv.size() > 1)
                {
                    ambiguous += xml.size();
                }
                else
                {
                    unresolvedXml.addAll(xml);
                }
            }
        }

        Map<String, List<KwankoProductFeedAd>> csvByCampaign = emitted.stream()
                .filter(ad -> !isBlank(ad.campaignId()))
                .collect(Collectors.groupingBy(KwankoProductFeedAd::campaignId));
        Map<String, List<KwankoProductFeedAd>> unresolvedXmlByCampaign = unresolvedXml.stream()
                .filter(ad -> !isBlank(ad.campaignId()))
                .collect(Collectors.groupingBy(KwankoProductFeedAd::campaignId));

        Set<KwankoProductFeedAd> resolvedXml = new HashSet<>();
        for (Map.Entry<String, List<KwankoProductFeedAd>> entry : unresolvedXmlByCampaign.entrySet())
        {
            List<KwankoProductFeedAd> campaignCsv = csvByCampaign.getOrDefault(entry.getKey(), List.of());
            List<KwankoProductFeedAd> campaignXml = entry.getValue();
            if (campaignCsv.isEmpty())
            {
                continue;
            }
            else if (campaignCsv.size() == 1 && campaignXml.size() == 1)
            {
                xmlReplacedByCsv++;
                resolvedXml.add(campaignXml.getFirst());
            }
            else
            {
                ambiguous += campaignXml.size();
                resolvedXml.addAll(campaignXml);
            }
        }

        List<KwankoProductFeedAd> xmlOnly = unresolvedXml.stream()
                .filter(xml -> !resolvedXml.contains(xml))
                .toList();

        return new KwankoFeedSelection(List.copyOf(emitted), xmlOnly, xmlReplacedByCsv, ambiguous);
    }

    private List<KwankoProductFeedAd> byFormat(List<KwankoProductFeedAd> group, KwankoFeedFormat format)
    {
        return group.stream().filter(ad -> ad.format() == format).toList();
    }

    private String campaignId(JsonNode ad)
    {
        return firstNonBlank(textOrNull(ad.path("campaign"), "id"), textOrNull(ad, "campaign_id"));
    }

    private String normalizedFeedName(String value)
    {
        if (value == null)
        {
            return "";
        }
        return value.trim().toLowerCase().replaceAll("[^a-z0-9]+", "");
    }

    /**
     * Product-feed ads sorted by format: the CSV ads to index, and the XML ads without CSV equivalent
     * ({@code xml_only}), indexed only when {@code feed.kwanko.xml.enabled} is true.
     */
    record KwankoFeedSelection(List<KwankoProductFeedAd> csvAds,
                               List<KwankoProductFeedAd> xmlOnlyAds,
                               int xmlReplacedByCsv,
                               int ambiguous)
    {
        int xmlOnly()
        {
            return xmlOnlyAds.size();
        }
    }

    record KwankoProductFeedAd(JsonNode ad,
                               String feedKey,
                               String feedUrl,
                               KwankoFeedFormat format,
                               String campaignId,
                               String normalizedName)
    {
        String equivalentKey()
        {
            return campaignId + "|" + normalizedName;
        }
    }

    enum KwankoFeedFormat
    {
        CSV,
        XML,
        UNKNOWN;

        private static final Map<String, KwankoFeedFormat> FORMATS = Map.of(
                "csv", CSV,
                "xml", XML,
                "xmf", XML);

        static KwankoFeedFormat from(String format, String feedUrl)
        {
            String normalized = format == null ? "" : format.trim().toLowerCase();
            KwankoFeedFormat fromFormat = FORMATS.get(normalized);
            if (fromFormat != null)
            {
                return fromFormat;
            }
            String normalizedUrl = feedUrl == null ? "" : feedUrl.toLowerCase();
            if (normalizedUrl.contains(".xml") || normalizedUrl.contains("format=xml"))
            {
                return XML;
            }
            if (normalizedUrl.contains(".csv") || normalizedUrl.contains("format=csv"))
            {
                return CSV;
            }
            return isBlank(normalized) ? CSV : UNKNOWN;
        }
    }

    private JsonNode retrieveKwankoCampaigns() throws Exception
    {
        return readCachedJson(BASE_URL + "/publishers/campaigns?campaign_states=active");
    }

    private JsonNode retrieveKwankoAds(String adType) throws Exception
    {
        return retrieveKwankoAds(adType, null);
    }

    private JsonNode retrieveKwankoAds(String adType, String programId) throws Exception
    {
        String endpoint = BASE_URL + "/publishers/ads?ad_types=" + HttpUtils.urlEncode(adType)
                + (isBlank(programId) ? "" : "&campaigns=" + HttpUtils.urlEncode(programId));
        return readCachedJson(endpoint);
    }

    private JsonNode retrieveKwankoConversions(Instant from, Instant to) throws Exception
    {
        // Kwanko rejects the 'Z' suffix from ISO_INSTANT; it requires the explicit '+00:00' offset form.
        DateTimeFormatter kwankoFmt = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
        String endpoint = BASE_URL + "/publishers/conversions"
                + "?completion_date_from=" + HttpUtils.urlEncode(kwankoFmt.format(from.atOffset(java.time.ZoneOffset.UTC)))
                + "&completion_date_to=" + HttpUtils.urlEncode(kwankoFmt.format(to.atOffset(java.time.ZoneOffset.UTC)));
        return readCachedJson(endpoint);
    }

    private JsonNode readCachedJson(String endpoint) throws Exception
    {
        // Kwanko authentication is header-based; the generic URL cache cannot attach the access-token header.
        return getJson(endpoint);
    }

    private JsonNode getJson(String endpoint) throws Exception
    {
        HttpRequest request = HttpRequest.newBuilder(URI.create(endpoint))
                .header("Authorization", "Bearer " + token)
                .header("Accept", "application/json")
                .GET()
                .build();
        HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        if (response.statusCode() < 200 || response.statusCode() >= 300)
        {
            throw new IllegalStateException("Kwanko API call failed for " + HttpUtils.safeEndpointForLogs(endpoint)
                    + " with HTTP status " + response.statusCode());
        }
        return objectMapper.readTree(response.body());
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

    private String firstTrackedUrl(JsonNode trackedMaterials, String field)
    {
        if (trackedMaterials == null || !trackedMaterials.isArray())
        {
            return null;
        }
        for (JsonNode trackedMaterial : trackedMaterials)
        {
            String value = textOrNull(trackedMaterial.path("urls"), field);
            if (!isBlank(value))
            {
                return value;
            }
        }
        return null;
    }

    private String firstTrackedValue(JsonNode trackedMaterials, String field)
    {
        if (trackedMaterials == null || !trackedMaterials.isArray())
        {
            return null;
        }
        for (JsonNode trackedMaterial : trackedMaterials)
        {
            String value = firstNonBlank(textOrNull(trackedMaterial, field), textOrNull(trackedMaterial.path("urls"), field));
            if (!isBlank(value))
            {
                return value;
            }
        }
        return null;
    }

    private Set<String> countriesFromLanguages(JsonNode languages)
    {
        Set<String> result = new HashSet<>();
        if (languages == null || !languages.isArray())
        {
            return result;
        }
        for (JsonNode language : languages)
        {
            String value = language.asText();
            if (!isBlank(value) && value.contains("_"))
            {
                result.add(value.substring(value.indexOf('_') + 1).toUpperCase());
            }
        }
        return result;
    }

    private Set<String> stringSet(JsonNode node)
    {
        Set<String> result = new HashSet<>();
        if (node == null || !node.isArray())
        {
            return result;
        }
        for (JsonNode value : node)
        {
            if (!isBlank(value.asText()))
            {
                result.add(value.asText());
            }
        }
        return result;
    }

    private Integer firstInteger(JsonNode node, String... fields)
    {
        for (String field : fields)
        {
            JsonNode value = node.path(field);
            if (value.isInt())
            {
                return value.asInt();
            }
            if (!value.isMissingNode() && !value.isNull())
            {
                try
                {
                    return Integer.valueOf(value.asText().trim());
                }
                catch (Exception ignored) {}
            }
        }
        return null;
    }

    private JsonNode firstExisting(JsonNode node, String... fields)
    {
        if (node == null)
        {
            return objectMapper.createObjectNode();
        }
        for (String field : fields)
        {
            JsonNode value = node.path(field);
            if (!value.isMissingNode() && !value.isNull())
            {
                return value;
            }
        }
        return objectMapper.createObjectNode();
    }

    private JsonNode firstArrayElement(JsonNode node)
    {
        if (node == null || !node.isArray() || node.isEmpty())
        {
            return objectMapper.createObjectNode();
        }
        return node.get(0);
    }

    private String firstArgsite(JsonNode websitesPerLanguage)
    {
        if (websitesPerLanguage == null || !websitesPerLanguage.isArray() || websitesPerLanguage.isEmpty())
        {
            return null;
        }
        for (JsonNode websitePerLanguage : websitesPerLanguage)
        {
            JsonNode argsites = websitePerLanguage.path("argsites");
            String value = firstNonBlank(textOrNull(argsites, "argsite"), textOrNull(argsites, "argsite1"), textOrNull(argsites, "argsite2"));
            if (!isBlank(value))
            {
                return value;
            }
        }
        return null;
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
        catch (DateTimeParseException | StringIndexOutOfBoundsException ignored)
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

    private BigDecimal parseBigDecimal(String value)
    {
        if (isBlank(value))
        {
            return null;
        }
        try
        {
            return new BigDecimal(value.trim().replace(",", "."));
        }
        catch (Exception ignored)
        {
            return null;
        }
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

    private static boolean isBlank(String value)
    {
        return value == null || value.trim().isEmpty();
    }
}
