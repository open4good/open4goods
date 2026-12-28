package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.model.affiliation.AffiliationTransaction;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.feedservice.config.SecondMarketDeclaration;
import org.open4goods.services.remotefilecaching.config.CacheResourceConfig;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.IThrowableProxy;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests for {@link AwinFeedService} normalized affiliation mapping.
 */
class AwinFeedServiceTest
{
    private static final String SECRET = "secret-key";

    private static final String CATALOG_URL = "https://productdata.awin.com/datafeed/list/apikey/" + SECRET;

    private static final String FEED_URL = "https://productdata.awin.com/datafeed/download/apikey/" + SECRET
            + "/fid/42/format/csv";

    private static final String CATALOG_HEADER = "Advertiser ID,Advertiser Name,Membership Status,Primary Region,Language,URL\n";

    /** Programmes of three markets and of a country without market, each with feeds in and out of its languages. */
    private static final String MIXED_CATALOG = CATALOG_HEADER
            + "42,Shop,Active,FR,fr," + FEED_URL + "\n"
            + "50,Shop Nom,Active,France,French," + FEED_URL + "\n"
            + "51,Shop Locale,Active,fr,fr_FR," + FEED_URL + "\n"
            + "52,Shop DE,Active,FR,de," + FEED_URL + "\n"
            + "53,Shop NL,Active,FR,nl," + FEED_URL + "\n"
            + "54,Laden,Active,AT,de," + FEED_URL + "\n"
            + "55,Laden Name,Active,Austria,German," + FEED_URL + "\n"
            + "56,Laden FR,Active,AT,fr," + FEED_URL + "\n"
            + "57,Laden EN,Active,AT,en," + FEED_URL + "\n"
            + "58,Belge,Active,BE,fr," + FEED_URL + "\n"
            + "59,Belg,Active,BE,nl," + FEED_URL + "\n"
            + "60,Deutsch,Active,DE,de," + FEED_URL + "\n"
            + "61,Pending,Pending,FR,fr," + FEED_URL + "\n";

    /** Feed list with the import date and the size of each feed (GOU-5190) */
    private static final String IMPORTS_HEADER = "Advertiser ID,Advertiser Name,Membership Status,Primary Region,Language,"
            + "Feed ID,Last Imported,No of products,URL\n";
    /** Feed 1 of programmes 42 and 43, feed 2 of programme 42. */
    private static final String SECOND_MARKET_CATALOG = IMPORTS_HEADER
            + "42,Shop,Active,FR,fr,1,,10," + FEED_URL + "\n"
            + "42,Shop marketplace,Active,FR,fr,2,,10," + FEED_URL + "\n"
            + "43,Other,Active,FR,fr,1,,10," + FEED_URL + "\n";

    private final ObjectMapper objectMapper = new ObjectMapper();

    @TempDir
    Path tempDir;

    /**
     * Loading a catalog whose URL, feed URLs and API endpoint carry the Awin key never writes the key in logs, while
     * the datasource keeps its real feed URL.
     */
    @Test
    void loadingTheCatalogNeverLogsTheApiKey() throws Exception
    {
        RemoteFileCachingService cacheService = catalogService(CATALOG_HEADER
                + "42,Shop,Active,FR,fr," + FEED_URL + "\n"
                + "43,,Active,FR,fr," + FEED_URL + "\n");
        AwinFeedService service = buildOfflineService(cacheService);

        ListAppender<ILoggingEvent> appender = captureLogs();
        Set<DataSourceProperties> datasources;
        try
        {
            datasources = service.getDatasources();
        }
        finally
        {
            releaseLogs(appender);
        }

        assertThat(datasources).singleElement()
                .satisfies(ds -> assertThat(ds.getCsvDatasource().getDatasourceUrls()).containsExactly(FEED_URL));
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .startsWith("Loading datasource properties for provider Awin from catalog: https://productdata.awin.com/"));
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .startsWith("Skipping Awin catalog line of advertiser '43'"));
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .startsWith("Retrieving Awin merchant metadata"));
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .startsWith("Volatile datasource for key 'Shop'"));
        assertNoSecretLogged(appender);

        ArgumentCaptor<CacheResourceConfig> catalog = ArgumentCaptor.forClass(CacheResourceConfig.class);
        verify(cacheService).retrieve(catalog.capture());
        assertThat(catalog.getValue().getUrl()).isEqualTo(CATALOG_URL);
        assertThat(catalog.getValue().getLogLabel()).isEqualTo("Awin catalog");
    }

    /**
     * The catalogue "Advertiser ID" is kept on the datasource as its programme id, the key of the Awin sales.
     */
    @Test
    void datasourceCarriesTheAwinProgrammeIdOfItsCatalogLine() throws Exception
    {
        AwinFeedService service = buildOfflineService(catalogService(CATALOG_HEADER + "42,Shop,Active,FR,fr," + FEED_URL + "\n"));

        assertThat(service.getDatasources()).singleElement().satisfies(ds -> {
            assertThat(ds.getName()).isEqualTo("shop.example");
            assertThat(ds.getAffiliationProgramId()).isEqualTo("42");
        });
    }

    /**
     * An empty catalog is reported without its URL.
     */
    @Test
    void emptyFirstCatalogIsAnErrorThatNeverLogsTheApiKey() throws Exception
    {
        AwinFeedService service = buildOfflineService(catalogService(CATALOG_HEADER + "43,,Active,FR,fr," + FEED_URL + "\n"));

        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            assertThat(service.getDatasources()).isEmpty();
        }
        finally
        {
            releaseLogs(appender);
        }

        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).startsWith("Feed list of provider Awin is empty and no former one");
        });
        assertNoSecretLogged(appender);
    }

    /**
     * GOU-5092: an empty catalog, or one that cannot be read, keeps the feeds and the matched exclusions of the former
     * one with an ERROR; the next filled catalog replaces them.
     */
    @Test
    void anEmptyOrUnreadableCatalogKeepsTheFormerFeedList() throws Exception
    {
        String excluded = "43,Excluded,Active,FR,fr," + FEED_URL + "\n";
        RemoteFileCachingService cacheService = catalogService(CATALOG_HEADER + "42,Shop,Active,FR,fr," + FEED_URL + "\n" + excluded);
        FeedConfiguration config = feedConfiguration();
        config.setExcludeFeedKeyContains(Set.of("Excluded"));
        AwinFeedService service = offlineService(config, cacheService);
        service.load();

        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            catalogService(CATALOG_HEADER);
            service.load();
            assertThat(service.reloadDatasources()).isFalse();
            assertThat(service.getDatasources()).extracting(DataSourceProperties::getFeedKey).containsExactly("Shop");
            assertThat(service.getMatchedExclusions()).containsExactly("Excluded");
            assertThat(errors(appender)).containsExactly("Feed list of provider Awin is empty, former one kept (1 feeds)");

            Files.delete(tempDir.resolve("catalog.csv"));
            service.load();
            assertThat(service.getDatasources()).extracting(DataSourceProperties::getFeedKey).containsExactly("Shop");
            assertThat(errors(appender)).last().isEqualTo("Feed list of provider Awin not loaded, former one kept (1 feeds)");

            catalogService(CATALOG_HEADER + "50,Shop Nom,Active,FR,fr," + FEED_URL + "\n");
            service.load();
            assertThat(service.getDatasources()).extracting(DataSourceProperties::getFeedKey).containsExactly("Shop Nom");

            // Every feed excluded by configuration: the catalog is not empty and replaces the list
            catalogService(CATALOG_HEADER + excluded);
            service.load();
            assertThat(service.getDatasources()).isEmpty();
            assertThat(errors(appender)).hasSize(2);
        }
        finally
        {
            releaseLogs(appender);
        }
        assertNoSecretLogged(appender);
    }

    /** GOU-5092: neither the catalog nor the merchants of the disabled network are downloaded, without any ERROR. */
    @Test
    void theDisabledNetworkDownloadsNothing() throws Exception
    {
        FeedConfiguration config = feedConfiguration();
        config.getAwin().setEnabled(false);
        RemoteFileCachingService cacheService = catalogService(CATALOG_HEADER + "42,Shop,Active,FR,fr," + FEED_URL + "\n");
        AwinFeedService service = offlineService(config, cacheService);

        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            assertThat(service.getDatasources()).isEmpty();
        }
        finally
        {
            releaseLogs(appender);
        }

        verifyNoInteractions(cacheService);
        assertThat(errors(appender)).isEmpty();
    }

    @Test
    void parseAwinPromotionsShouldReturnMappedPromotions() throws Exception
    {
        AwinFeedService service = buildService();

        Collection<AffiliationPromotion> mapped = service.parseAwinPromotions(objectMapper.readTree("""
                {"promotions":[
                  {
                    "promotionId":123,
                    "type":"voucher",
                    "advertiser":{"id":456,"name":"Awin Merchant","joined":true},
                    "title":"Promo Title",
                    "description":"20% off",
                    "terms":"Terms apply",
                    "startDate":"2026-01-01T00:00:00.000",
                    "endDate":"2026-12-31T00:00:00.000",
                    "url":"https://merchant.example/promo",
                    "urlTracking":"https://www.awin1.com/cread.php?awinmid=456",
                    "regions":{"list":[{"name":"France","countryCode":"FR"}]},
                    "voucher":{"code":"PROMO20"}
                  }
                ]}
                """));

        assertThat(mapped).hasSize(1);
        AffiliationPromotion promotion = mapped.iterator().next();
        assertThat(promotion.getProviderName()).isEqualTo("Awin");
        assertThat(promotion.getProgramId()).isEqualTo("456");
        assertThat(promotion.getAdvertiserName()).isEqualTo("Awin Merchant");
        assertThat(promotion.getTitle()).isEqualTo("Promo Title");
        assertThat(promotion.getVoucherCode()).isEqualTo("PROMO20");
        assertThat(promotion.getDiscountType()).isEqualTo("voucher");
        assertThat(promotion.getStartDate().toString()).isEqualTo("2026-01-01");
        assertThat(promotion.getEndDate().toString()).isEqualTo("2026-12-31");
        assertThat(promotion.getLandingUrl()).isEqualTo("https://merchant.example/promo");
        assertThat(promotion.getTrackingUrl()).isEqualTo("https://www.awin1.com/cread.php?awinmid=456");
        assertThat(promotion.getConditions()).isEqualTo("Terms apply");
        assertThat(promotion.getCountryCodes()).containsExactly("FR");
    }

    @Test
    void parseAwinTransactionsShouldReturnMappedTransactions() throws Exception
    {
        AwinFeedService service = buildService();

        Collection<AffiliationTransaction> mapped = service.parseAwinTransactions(objectMapper.readTree("""
                {"transactions":[
                  {
                    "id":"tx-1",
                    "advertiserId":456,
                    "clickDate":"2026-05-29T11:00:00Z",
                    "transactionDate":"2026-05-29T12:00:00Z",
                    "status":"approved",
                    "saleAmount":{"amount":"120.50","currency":"EUR"},
                    "commissionAmount":{"amount":"6.03","currency":"EUR"},
                    "clickRef":"sub-1",
                    "basketProducts":[{"productId":"sku-1"}]
                  }
                ]}
                """));

        assertThat(mapped).hasSize(1);
        AffiliationTransaction transaction = mapped.iterator().next();
        assertThat(transaction.getProviderName()).isEqualTo("Awin");
        assertThat(transaction.getTransactionId()).isEqualTo("tx-1");
        assertThat(transaction.getProgramId()).isEqualTo("456");
        assertThat(transaction.getClickDate()).isEqualTo(Instant.parse("2026-05-29T11:00:00Z"));
        assertThat(transaction.getTransactionDate()).isEqualTo(Instant.parse("2026-05-29T12:00:00Z"));
        assertThat(transaction.getStatus()).isEqualTo("approved");
        assertThat(transaction.getSaleAmount()).isEqualByComparingTo("120.50");
        assertThat(transaction.getCommissionAmount()).isEqualByComparingTo("6.03");
        assertThat(transaction.getCurrency()).isEqualTo("EUR");
        assertThat(transaction.getSubId()).isEqualTo("sub-1");
        assertThat(transaction.getProductId()).isEqualTo("sku-1");
    }

    private AwinFeedService buildService()
    {
        return new AwinFeedService(feedConfiguration(), mock(RemoteFileCachingService.class), dataSourceConfigService(),
                new SerialisationService(), "123456", SECRET);
    }

    /**
     * Only the programmes of the active markets are kept: FR stays, a UK programme such as Cronjager and a
     * programme without any region are skipped, and the skips are logged with the programme id and region.
     */
    @Test
    void activeMarketKeepsFrenchProgrammesOnly() throws Exception
    {
        AwinFeedService service = buildOfflineService(catalogService(CATALOG_HEADER
                + "42,Shop,Active,FR,fr," + FEED_URL + "\n"
                + "44,Cronjager,Active,GB,fr," + FEED_URL + "\n"
                + "45,Nowhere,Active,,fr," + FEED_URL + "\n"));

        ListAppender<ILoggingEvent> appender = captureLogs();
        Set<DataSourceProperties> datasources;
        try
        {
            datasources = service.getDatasources();
        }
        finally
        {
            releaseLogs(appender);
        }

        assertThat(datasources).extracting(DataSourceProperties::getAffiliationProgramId).containsExactly("42");
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).startsWith("Skipping Awin programme 44 (Cronjager): region GB not in active markets [FR]");
        });
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).startsWith("Skipping Awin programme 45 (Nowhere): region unknown");
        });
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains("1 kept, 1 skipped by region, 1 skipped with unknown region"));
        assertNoSecretLogged(appender);
    }

    /**
     * GOU-5095: the default configuration keeps the same feeds as the former lists of regions (FR) and languages (fr),
     * whatever the spelling, and gives them the French market.
     */
    @Test
    void defaultMarketKeepsTheFrenchFeedsOfFrenchProgrammesOnly() throws Exception
    {
        AwinFeedService service = buildOfflineService(catalogService(MIXED_CATALOG));

        assertThat(service.getDatasources())
                .allSatisfy(ds -> {
                    assertThat(ds.getLanguage()).isEqualTo("fr");
                    assertThat(ds.getMarket()).isEqualTo(Market.FR);
                })
                .extracting(DataSourceProperties::getAffiliationProgramId).containsExactlyInAnyOrder("42", "50", "51");
    }

    /**
     * Without a region in the feed list, the merchant metadata {@code primaryRegion} decides.
     */
    @Test
    void regionFallsBackToTheMerchantMetadata() throws Exception
    {
        String catalog = CATALOG_HEADER + "42,Shop,Active,,fr," + FEED_URL + "\n" + "44,Cronjager,Active,,fr," + FEED_URL + "\n";
        Path catalogFile = Files.writeString(tempDir.resolve("catalog.csv"), catalog, StandardCharsets.UTF_8);
        Path merchantsFile = Files.writeString(tempDir.resolve("merchants.json"),
                "[{\"id\":42,\"name\":\"Shop\",\"displayUrl\":\"https://www.shop.example\",\"primaryRegion\":{\"countryCode\":\"FR\"}},"
                        + "{\"id\":44,\"name\":\"Cronjager\",\"displayUrl\":\"https://www.cronjager.example\",\"primaryRegion\":{\"countryCode\":\"GB\"}}]",
                StandardCharsets.UTF_8);
        RemoteFileCachingService cacheService = mock(RemoteFileCachingService.class);
        when(cacheService.retrieve(any(CacheResourceConfig.class))).thenReturn(catalogFile.toFile());
        when(cacheService.getResource(anyString(), anyInt())).thenReturn(merchantsFile.toFile());

        Set<DataSourceProperties> datasources = buildOfflineService(cacheService).getDatasources();

        assertThat(datasources).extracting(DataSourceProperties::getAffiliationProgramId).containsExactly("42");
    }

    /**
     * A two-letter value that is not an ISO country is ignored, so the merchant metadata decides; and when the
     * filter keeps no programme out of a non-empty list, an ERROR is logged.
     */
    @Test
    void invalidRegionFallsBackToMetadataAndEmptyResultIsAnError() throws Exception
    {
        String catalog = CATALOG_HEADER + "44,Cronjager,Active,ZZ,fr," + FEED_URL + "\n";
        Path catalogFile = Files.writeString(tempDir.resolve("catalog.csv"), catalog, StandardCharsets.UTF_8);
        Path merchantsFile = Files.writeString(tempDir.resolve("merchants.json"),
                "[{\"id\":44,\"name\":\"Cronjager\",\"displayUrl\":\"https://www.cronjager.example\",\"primaryRegion\":{\"countryCode\":\"GB\"}}]",
                StandardCharsets.UTF_8);
        RemoteFileCachingService cacheService = mock(RemoteFileCachingService.class);
        when(cacheService.retrieve(any(CacheResourceConfig.class))).thenReturn(catalogFile.toFile());
        when(cacheService.getResource(anyString(), anyInt())).thenReturn(merchantsFile.toFile());
        AwinFeedService service = buildOfflineService(cacheService);

        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            assertThat(service.getDatasources()).isEmpty();
        }
        finally
        {
            releaseLogs(appender);
        }

        // ZZ ignored: the region is GB (metadata), skipped by region and not as unknown
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .startsWith("Skipping Awin programme 44 (Cronjager): region GB not in active markets"));
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).startsWith("Awin region filter kept no programme");
        });
    }

    /**
     * GOU-5095: the Austrian feed in German gives an Austrian source once the market is active, and only the languages of
     * its own market are read: neither the Austrian feed in French nor the French one in German.
     */
    @Test
    void activeAustrianMarketKeepsTheGermanFeedsOfAustrianProgrammes() throws Exception
    {
        FeedConfiguration config = feedConfiguration();
        config.getAwin().setActiveMarkets(Set.of(Market.FR, Market.AT));

        assertThat(offlineService(config, catalogService(MIXED_CATALOG)).getDatasources())
                .extracting(DataSourceProperties::getAffiliationProgramId, DataSourceProperties::getMarket, DataSourceProperties::getLanguage)
                .containsExactlyInAnyOrder(tuple("42", Market.FR, "fr"), tuple("50", Market.FR, "fr"), tuple("51", Market.FR, "fr"),
                        tuple("54", Market.AT, "de"), tuple("55", Market.AT, "de"));
    }

    /**
     * GOU-5095: a market can have several languages.
     */
    @Test
    void aMarketOfTwoLanguagesKeepsTheFeedsOfBoth() throws Exception
    {
        FeedConfiguration config = feedConfiguration();
        config.getAwin().setActiveMarkets(Set.of(Market.BE));

        assertThat(offlineService(config, catalogService(MIXED_CATALOG)).getDatasources())
                .extracting(DataSourceProperties::getAffiliationProgramId, DataSourceProperties::getMarket, DataSourceProperties::getLanguage)
                .containsExactlyInAnyOrder(tuple("58", Market.BE, "fr"), tuple("59", Market.BE, "nl"));
    }

    /**
     * GOU-5237: only the listed feeds of a declared programme get the second market, on the home market of the programme
     * and read once; a feed of another programme, or not listed, gets none.
     */
    @Test
    void aSecondMarketIsGivenToTheDeclaredFeedsOnly() throws Exception
    {
        FeedConfiguration config = feedConfiguration();
        config.getAwin().setSecondMarkets(List.of(belgium("42", "https://shop.example/livraison")));

        assertThat(offlineService(config, catalogService(SECOND_MARKET_CATALOG)).getDatasources())
                .extracting(DataSourceProperties::getFeedKey, DataSourceProperties::getMarket, DataSourceProperties::getSecondMarkets)
                .containsExactlyInAnyOrder(
                        tuple("Shop", Market.FR, List.of(new SecondMarket(Market.BE, Set.of("smartphones")))),
                        tuple("Shop marketplace", Market.FR, List.of()),
                        tuple("Other", Market.FR, List.of()));
    }

    /**
     * GOU-5237: a declaration without its evidence gives nothing and is an error; the feeds are still read.
     */
    @Test
    void anIncompleteSecondMarketIsIgnoredWithAnError() throws Exception
    {
        FeedConfiguration config = feedConfiguration();
        config.getAwin().setSecondMarkets(List.of(belgium("42", " ")));

        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            assertThat(offlineService(config, catalogService(SECOND_MARKET_CATALOG)).getDatasources()).hasSize(3)
                    .allSatisfy(ds -> assertThat(ds.getSecondMarkets()).isEmpty());
            assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.ERROR).singleElement()
                    .satisfies(event -> assertThat(event.getFormattedMessage())
                            .startsWith("Awin second market ignored for programme 42"));
            assertNoSecretLogged(appender);
        }
        finally
        {
            releaseLogs(appender);
        }
    }

    private static SecondMarketDeclaration belgium(String programId, String evidenceUrl)
    {
        return new SecondMarketDeclaration(programId, Market.BE, Set.of("1"), Set.of("smartphones"), evidenceUrl,
                LocalDate.of(2026, 12, 25));
    }

    /**
     * An empty list of active markets falls back to France, with an ERROR, instead of dropping all Awin.
     */
    @Test
    void emptyActiveMarketsFallBackToFrance() throws Exception
    {
        FeedConfiguration config = feedConfiguration();
        config.getAwin().setActiveMarkets(Set.of());
        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            assertThat(offlineService(config, catalogService(MIXED_CATALOG)).getDatasources())
                    .extracting(DataSourceProperties::getAffiliationProgramId).containsExactlyInAnyOrder("42", "50", "51");
        }
        finally
        {
            releaseLogs(appender);
        }
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).contains("falling back to FR");
        });
    }

    /**
     * A French programme keeps its French feed and drops its Spanish feed and its feed without language; the kept
     * datasource carries the feed language, and the summary counts both skips.
     */
    @Test
    void marketLanguagesKeepFrenchFeedsOnly() throws Exception
    {
        AwinFeedService service = buildOfflineService(catalogService(CATALOG_HEADER
                + "42,Shop,Active,FR,fr," + FEED_URL + "\n"
                + "48,Voghion ES,Active,FR,es," + FEED_URL + "\n"
                + "49,Mute,Active,FR,," + FEED_URL + "\n"));

        ListAppender<ILoggingEvent> appender = captureLogs();
        Set<DataSourceProperties> datasources;
        try
        {
            datasources = service.getDatasources();
        }
        finally
        {
            releaseLogs(appender);
        }

        assertThat(datasources).singleElement().satisfies(ds -> {
            assertThat(ds.getAffiliationProgramId()).isEqualTo("42");
            assertThat(ds.getLanguage()).isEqualTo("fr");
        });
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.INFO);
            assertThat(event.getFormattedMessage()).startsWith("Skipping Awin feed of programme 48 (Voghion ES): language es not in languages of market FR: [fr]");
        });
        assertThat(appender.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.WARN);
            assertThat(event.getFormattedMessage()).startsWith("Skipping Awin feed of programme 49 (Mute): language unknown");
        });
        assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
                .contains("1 kept, 0 skipped by region, 0 skipped with unknown region, 1 skipped by language, 1 skipped with unknown language"));
        assertNoSecretLogged(appender);
    }

    /**
     * Locale and language-name spellings of French are read as {@code fr}; unknown values are unreadable.
     */
    @Test
    void languageSpellingsAreNormalised()
    {
        assertThat(AwinFeedService.toLanguageCode("fr")).isEqualTo("fr");
        assertThat(AwinFeedService.toLanguageCode(" FR ")).isEqualTo("fr");
        assertThat(AwinFeedService.toLanguageCode("fr_FR")).isEqualTo("fr");
        assertThat(AwinFeedService.toLanguageCode("fr-FR")).isEqualTo("fr");
        assertThat(AwinFeedService.toLanguageCode("French")).isEqualTo("fr");
        assertThat(AwinFeedService.toLanguageCode("Français")).isEqualTo("fr");
        assertThat(AwinFeedService.toLanguageCode("es_ES")).isEqualTo("es");
        assertThat(AwinFeedService.toLanguageCode("zz")).isNull();
        assertThat(AwinFeedService.toLanguageCode("Klingon")).isNull();
        assertThat(AwinFeedService.toLanguageCode(" ")).isNull();
        assertThat(AwinFeedService.toLanguageCode(null)).isNull();
    }

    /**
     * A feed list spelling the language as {@code fr_FR} or {@code French} is kept, labelled {@code fr}.
     */
    @Test
    void feedLanguageSpelledAsLocaleOrNameIsKept() throws Exception
    {
        AwinFeedService service = buildOfflineService(catalogService(CATALOG_HEADER
                + "42,Shop,Active,FR,fr_FR," + FEED_URL + "\n"
                + "50,Other,Active,FR,French," + FEED_URL + "\n"));

        assertThat(service.getDatasources()).hasSize(2)
                .allSatisfy(ds -> assertThat(ds.getLanguage()).isEqualTo("fr"))
                .extracting(DataSourceProperties::getAffiliationProgramId).containsExactlyInAnyOrder("42", "50");
    }

    /**
     * The datasource language is the feed language: the programme region (merchant metadata FR) no longer
     * overwrites it.
     */
    @Test
    void datasourceLanguageIsTheFeedLanguageNotTheProgrammeRegion() throws Exception
    {
        String catalog = CATALOG_HEADER + "42,Shop,Active,BE,nl," + FEED_URL + "\n";
        Path catalogFile = Files.writeString(tempDir.resolve("catalog.csv"), catalog, StandardCharsets.UTF_8);
        Path merchantsFile = Files.writeString(tempDir.resolve("merchants.json"),
                "[{\"id\":42,\"name\":\"Shop\",\"displayUrl\":\"https://www.shop.example\",\"primaryRegion\":{\"countryCode\":\"FR\"}}]",
                StandardCharsets.UTF_8);
        RemoteFileCachingService cacheService = mock(RemoteFileCachingService.class);
        when(cacheService.retrieve(any(CacheResourceConfig.class))).thenReturn(catalogFile.toFile());
        when(cacheService.getResource(anyString(), anyInt())).thenReturn(merchantsFile.toFile());
        FeedConfiguration config = feedConfiguration();
        config.getAwin().setActiveMarkets(Set.of(Market.BE));

        assertThat(offlineService(config, cacheService).getDatasources()).singleElement()
                .satisfies(ds -> assertThat(ds.getLanguage()).isEqualTo("nl"));
    }

    /**
     * The language column is the configured {@code datasource-language-attribute}.
     */
    @Test
    void languageColumnComesFromTheConfiguration() throws Exception
    {
        FeedConfiguration config = feedConfiguration();
        config.setDatasourceLanguageAttribute("Feed Language");
        String catalog = "Advertiser ID,Advertiser Name,Membership Status,Primary Region,Feed Language,URL\n"
                + "42,Shop,Active,FR,fr," + FEED_URL + "\n" + "48,Voghion ES,Active,FR,es," + FEED_URL + "\n";

        assertThat(offlineService(config, catalogService(catalog)).getDatasources())
                .extracting(DataSourceProperties::getAffiliationProgramId).containsExactly("42");
    }

    /**
     * When the language filter keeps no feed out of a non-empty list, an ERROR is logged.
     */
    @Test
    void noFeedInTheLanguagesOfTheMarketIsAnError() throws Exception
    {
        AwinFeedService spanishOnly = buildOfflineService(catalogService(CATALOG_HEADER
                + "48,Voghion ES,Active,FR,es," + FEED_URL + "\n"));
        ListAppender<ILoggingEvent> errors = captureLogs();
        try
        {
            assertThat(spanishOnly.getDatasources()).isEmpty();
        }
        finally
        {
            releaseLogs(errors);
        }
        assertThat(errors.list).anySatisfy(event -> {
            assertThat(event.getLevel()).isEqualTo(Level.ERROR);
            assertThat(event.getFormattedMessage()).startsWith("Awin language filter kept no feed");
        });
        assertNoSecretLogged(errors);
    }

    /**
     * Returns a service built on {@code config} whose program and promotion loads are disabled.
     */
    private AwinFeedService offlineService(FeedConfiguration config, RemoteFileCachingService cacheService)
    {
        return new AwinFeedService(config, cacheService, dataSourceConfigService(), new SerialisationService(), "123456", SECRET)
        {
            @Override
            protected Collection<AffiliationProgram> loadProgramsInternal()
            {
                return List.of();
            }

            @Override
            protected Collection<AffiliationPromotion> loadPromotionsInternal()
            {
                return List.of();
            }
        };
    }

    /** The import date of the feed list, in UTC, is kept with the feed; a date unknown or unreadable changes nothing. */
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "2026-12-24 09:16:05, 2026-12-24T09:16:05Z",
            "2026-12-24 09:16, 2026-12-24T09:16:00Z",
            "2026-12-24T09:16:05Z, 2026-12-24T09:16:05Z",
            "2026-12-24T10:16:05+01:00, 2026-12-24T09:16:05Z",
            "'', null",
            "N/A, null",
            "2026-13-45 09:16:05, null",
            "0000-00-00 00:00:00, null",
            "9999-12-31 00:00:00, null" })
    void theImportDateIsReadInUtcAndIgnoredWhenUnknown(String text, Instant expected) throws Exception
    {
        FeedConfiguration config = feedConfiguration();
        config.getAwin().setMaxImportAge(Duration.ofDays(36500));
        AwinFeedService service = offlineService(config,
                catalogService(IMPORTS_HEADER + "42,Shop,Active,FR,fr,1," + text + ",10," + FEED_URL + "\n"));

        assertThat(service.getDatasources()).singleElement().extracting(DataSourceProperties::getImportedAt)
                .isEqualTo(expected == null ? null : expected.toEpochMilli());
    }

    /**
     * GOU-5190: without a maximum age, every feed is read and the old ones are counted in the log; with one of 30 days,
     * the feed imported 31 days ago is left out, neither the one of 29 days nor the one without a date.
     */
    @Test
    void feedsNoLongerImportedAreCountedAndOnlyLeftOutPastTheMaximumAge() throws Exception
    {
        Instant now = Instant.now();
        String catalog = IMPORTS_HEADER
                + "42,Fresh,Active,FR,fr,1," + daysBefore(now, 1) + ",10," + FEED_URL + "\n"
                + "43,Recent,Active,FR,fr,2," + daysBefore(now, 3) + ",20," + FEED_URL + "\n"
                + "44,Month,Active,FR,fr,3," + daysBefore(now, 29) + ",300," + FEED_URL + "\n"
                + "45,Frozen,Active,FR,fr,4," + daysBefore(now, 31) + ",4000," + FEED_URL + "\n"
                + "46,Undated,Active,FR,fr,5,,50000," + FEED_URL + "\n";
        String counts = "Awin feed imports: 5 feeds, 1 without a readable date; older than 48 h: 3 (4320 products), "
                + "older than 7 days: 2 (4300 products), older than 30 days: 1 (4000 products); ";

        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            assertThat(buildOfflineService(catalogService(catalog)).getDatasources())
                    .extracting(DataSourceProperties::getAffiliationProgramId)
                    .containsExactlyInAnyOrder("42", "43", "44", "45", "46");
            assertThat(importLogs(appender)).hasSize(4).first().isEqualTo(counts + "0 left out (maximum age: none)");
            assertThat(importLogs(appender).get(1)).startsWith("Awin feed 4 of advertiser 45 (Frozen): imported ")
                    .endsWith(", 31 days ago, 4000 products");
            assertNoSecretLogged(appender);
            appender.list.clear();

            FeedConfiguration config = feedConfiguration();
            config.getAwin().setMaxImportAge(Duration.ofDays(30));
            assertThat(offlineService(config, catalogService(catalog)).getDatasources())
                    .extracting(DataSourceProperties::getAffiliationProgramId)
                    .containsExactlyInAnyOrder("42", "43", "44", "46");
            assertThat(importLogs(appender)).hasSize(4).first().isEqualTo(counts + "1 left out (maximum age: 30 days)");
            assertThat(importLogs(appender).get(1)).endsWith(", 31 days ago, 4000 products, left out");
        }
        finally
        {
            releaseLogs(appender);
        }
    }

    /**
     * GOU-5257: only the feeds whose {@code Feed ID} is listed are left out, not the other feeds of their merchant; a
     * listed id absent from the feed list is named in one WARN, not one whose feed another filter leaves out.
     */
    @Test
    void feedsAreExcludedByTheirFeedId() throws Exception
    {
        String catalog = IMPORTS_HEADER
                + "42,Shop,Active,FR,fr,38753,,10," + FEED_URL + "/38753\n"
                + "42,Shop,Active,FR,fr,88329,,20," + FEED_URL + "/88329\n"
                + "42,Shop,Active,FR,de,7,,30," + FEED_URL + "/7\n";

        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            assertThat(feedUrls(buildOfflineService(catalogService(catalog))))
                    .containsExactlyInAnyOrder(FEED_URL + "/38753", FEED_URL + "/88329");
            assertThat(appender.list).noneMatch(event -> event.getFormattedMessage().contains("exclude")
                    || event.getLevel() == Level.WARN);
            appender.list.clear();

            FeedConfiguration config = feedConfiguration();
            config.getAwin().setExcludeFeedIds(Set.of("88329", "7", "99999"));
            assertThat(feedUrls(offlineService(config, catalogService(catalog)))).containsExactly(FEED_URL + "/38753");
            assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                    .contains("Awin feed 88329 of advertiser 42 (Shop) excluded by configuration");
            assertThat(appender.list).filteredOn(event -> event.getLevel().isGreaterOrEqual(Level.WARN))
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .containsExactly("Feed IDs of exclude-feed-ids absent from the Awin feed list: [99999]");
            assertNoSecretLogged(appender);
        }
        finally
        {
            releaseLogs(appender);
        }
    }

    private static List<String> feedUrls(AwinFeedService service)
    {
        return service.getDatasources().stream().flatMap(ds -> ds.getCsvDatasource().getDatasourceUrls().stream()).toList();
    }

    /** The date as the feed list writes it. */
    private static String daysBefore(Instant now, int days)
    {
        return now.minus(Duration.ofDays(days)).truncatedTo(ChronoUnit.SECONDS).toString().replace('T', ' ').replace("Z", "");
    }

    private static List<String> importLogs(ListAppender<ILoggingEvent> appender)
    {
        return appender.list.stream().filter(event -> event.getLoggerName().equals(AwinImportAges.class.getName()))
                .map(ILoggingEvent::getFormattedMessage).toList();
    }

    /**
     * The configured {@code filter-attributes} replace the built-in Membership Status rule; without configuration
     * the Membership Status must still be Active.
     */
    @Test
    void filterAttributesComeFromTheConfiguration() throws Exception
    {
        String catalog = CATALOG_HEADER + "42,Shop,Active,FR,fr," + FEED_URL + "\n" + "47,Pending,Pending,FR,fr," + FEED_URL + "\n";

        // default: Membership Status = Active
        assertThat(buildOfflineService(catalogService(catalog)).getDatasources())
                .extracting(DataSourceProperties::getAffiliationProgramId).containsExactly("42");

        // configured: same value as production
        FeedConfiguration prod = feedConfiguration();
        prod.setFilterAttributes(Map.of("Membership Status", "active"));
        assertThat(prod.getFilterAttributes()).hasSize(1);
        assertThat(new AwinFeedService(prod, catalogService(catalog), dataSourceConfigService(), new SerialisationService(), "1", SECRET)
        {
            @Override
            protected Collection<AffiliationProgram> loadProgramsInternal()
            {
                return List.of();
            }

            @Override
            protected Collection<AffiliationPromotion> loadPromotionsInternal()
            {
                return List.of();
            }
        }.getDatasources()).extracting(DataSourceProperties::getAffiliationProgramId).containsExactly("42");

        // configured differently: the configuration wins
        FeedConfiguration other = feedConfiguration();
        other.setFilterAttributes(Map.of("Membership Status", "Pending"));
        assertThat(new AwinFeedService(other, catalogService(catalog), dataSourceConfigService(), new SerialisationService(), "1", SECRET)
        {
            @Override
            protected Collection<AffiliationProgram> loadProgramsInternal()
            {
                return List.of();
            }

            @Override
            protected Collection<AffiliationPromotion> loadPromotionsInternal()
            {
                return List.of();
            }
        }.getDatasources()).extracting(DataSourceProperties::getAffiliationProgramId).containsExactly("47");
    }

    /**
     * Returns a service whose program and promotion loads, which call the Awin API, are disabled.
     */
    private AwinFeedService buildOfflineService(RemoteFileCachingService cacheService)
    {
        return new AwinFeedService(feedConfiguration(), cacheService, dataSourceConfigService(),
                new SerialisationService(), "123456", SECRET)
        {
            @Override
            protected Collection<AffiliationProgram> loadProgramsInternal()
            {
                return List.of();
            }

            @Override
            protected Collection<AffiliationPromotion> loadPromotionsInternal()
            {
                return List.of();
            }
        };
    }

    private static FeedConfiguration feedConfiguration()
    {
        FeedConfiguration config = new FeedConfiguration();
        config.setDefaultCsvProperties(new CsvDataSourceProperties());
        config.setCatalogUrl(CATALOG_URL);
        config.setDatasourceKeyAttribute("Advertiser Name");
        config.setDatasourceUrlAttribute("URL");
        config.setDatasourceRegionAttribute("Primary Region");
        return config;
    }

    private static DataSourceConfigService dataSourceConfigService()
    {
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());
        return dataSourceConfigService;
    }

    /**
     * Returns a cache service serving {@code catalog} as the Awin catalog and one joined merchant as the programmes.
     */
    private RemoteFileCachingService catalogService(String catalog) throws Exception
    {
        Path catalogFile = Files.writeString(tempDir.resolve("catalog.csv"), catalog, StandardCharsets.UTF_8);
        Path merchantsFile = Files.writeString(tempDir.resolve("merchants.json"), "[{\"id\":42,\"name\":\"Shop\",\"displayUrl\":\"https://www.shop.example\"}]",
                StandardCharsets.UTF_8);
        RemoteFileCachingService cacheService = mock(RemoteFileCachingService.class);
        when(cacheService.retrieve(any(CacheResourceConfig.class))).thenReturn(catalogFile.toFile());
        when(cacheService.getResource(anyString(), anyInt())).thenReturn(merchantsFile.toFile());
        return cacheService;
    }

    private static ListAppender<ILoggingEvent> captureLogs()
    {
        // AbstractFeedService logs under the runtime class name, AwinFeedService under its own
        Logger logger = (Logger) LoggerFactory.getLogger(AwinFeedService.class.getPackageName());
        logger.setLevel(Level.DEBUG);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    private static List<String> errors(ListAppender<ILoggingEvent> appender)
    {
        return appender.list.stream().filter(event -> event.getLevel() == Level.ERROR)
                .map(ILoggingEvent::getFormattedMessage).toList();
    }

    private static void releaseLogs(ListAppender<ILoggingEvent> appender)
    {
        Logger logger = (Logger) LoggerFactory.getLogger(AwinFeedService.class.getPackageName());
        logger.detachAppender(appender);
        logger.setLevel(null);
    }

    private static void assertNoSecretLogged(ListAppender<ILoggingEvent> appender)
    {
        assertThat(appender.list).isNotEmpty();
        assertThat(appender.list).allSatisfy(event -> {
            assertThat(event.getFormattedMessage()).doesNotContain(SECRET);
            for (IThrowableProxy proxy = event.getThrowableProxy(); proxy != null; proxy = proxy.getCause())
            {
                assertThat(String.valueOf(proxy.getMessage())).doesNotContain(SECRET);
            }
        });
    }
}
