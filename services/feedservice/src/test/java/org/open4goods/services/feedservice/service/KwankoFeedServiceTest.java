package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.lang.reflect.Method;
import java.time.Instant;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.config.yml.datasource.FeedFormat;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.model.affiliation.AffiliationTransaction;
import org.open4goods.model.price.Currency;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;

import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.databind.ObjectMapper;

/**
 * Tests for {@link KwankoFeedService} normalized affiliation mapping.
 */
class KwankoFeedServiceTest
{
    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void parseKwankoProgramsShouldReturnMappedPrograms() throws Exception
    {
        KwankoFeedService service = buildService();

        Collection<AffiliationProgram> mapped = service.parseKwankoPrograms(objectMapper.readTree("""
                {"campaigns":[
                  {
                    "id":71827,
                    "name":"Kwanko Merchant",
                    "state":"active",
                    "url":"https://merchant.example/",
                    "logo":"https://merchant.example/logo.png",
                    "description":"Merchant description",
                    "currency":"EUR",
                    "languages":["fr_FR"],
                    "postclick_default":30,
                    "iab_categories":["shopping"]
                  }
                ]}
                """));

        assertThat(mapped).hasSize(1);
        AffiliationProgram program = mapped.iterator().next();
        assertThat(program.getProviderName()).isEqualTo("Kwanko");
        assertThat(program.getProgramId()).isEqualTo("71827");
        assertThat(program.getAdvertiserName()).isEqualTo("Kwanko Merchant");
        assertThat(program.getStatus()).isEqualTo("active");
        assertThat(program.getPortalUrl()).isEqualTo("https://merchant.example/");
        assertThat(program.getLogoUrl()).isEqualTo("https://merchant.example/logo.png");
        assertThat(program.getCurrency()).isEqualTo("EUR");
        assertThat(program.getCookieDurationDays()).isEqualTo(30);
        assertThat(program.getCountryCodes()).containsExactly("FR");
        assertThat(program.getCategories()).containsExactly("shopping");
    }

    @Test
    void parseKwankoPromotionsShouldReturnMappedVoucherAds() throws Exception
    {
        KwankoFeedService service = buildService();

        Collection<AffiliationPromotion> mapped = service.parseKwankoPromotions(objectMapper.readTree("""
                {"ads":[
                  {
                    "campaign":{"id":1111,"name":"Campaign name","url":"https://merchant.example","languages":["fr_FR"]},
                    "type":"voucher_code",
                    "name":"Voucher code name",
                    "description":"Voucher code description",
                    "code":"PROMO20",
                    "validity_date":{"start":"2026-01-01T00:00:00+00:00","end":"2026-12-31T23:59:59+00:00"},
                    "tracked_material_per_websites":[{"urls":{"click":"https://action.metaffiliation.com/trk.php?mclic=XXXXX"}}]
                  }
                ]}
                """));

        assertThat(mapped).hasSize(1);
        AffiliationPromotion promotion = mapped.iterator().next();
        assertThat(promotion.getProviderName()).isEqualTo("Kwanko");
        assertThat(promotion.getProgramId()).isEqualTo("1111");
        assertThat(promotion.getAdvertiserName()).isEqualTo("Campaign name");
        assertThat(promotion.getTitle()).isEqualTo("Voucher code name");
        assertThat(promotion.getVoucherCode()).isEqualTo("PROMO20");
        assertThat(promotion.getStartDate().toString()).isEqualTo("2026-01-01");
        assertThat(promotion.getEndDate().toString()).isEqualTo("2026-12-31");
        assertThat(promotion.getTrackingUrl()).isEqualTo("https://action.metaffiliation.com/trk.php?mclic=XXXXX");
        assertThat(promotion.getCountryCodes()).containsExactly("FR");
    }

    @Test
    void parseKwankoTransactionsShouldReturnMappedConversions() throws Exception
    {
        KwankoFeedService service = buildService();

        Collection<AffiliationTransaction> mapped = service.parseKwankoTransactions(objectMapper.readTree("""
                {"conversions":[
                  {
                    "kwanko_id":123456,
                    "unique_conversion_id":"conversion-1",
                    "state":"approved",
                    "completed_at":"2026-05-29T12:00:00Z",
                    "campaign":{"id":12345,"name":"Merchant","currency":"EUR"},
                    "websites_per_language":[{"argsites":{"argsite":"sub-1"},"earnings":{"value":"1.50"}}]
                  }
                ]}
                """));

        assertThat(mapped).hasSize(1);
        AffiliationTransaction transaction = mapped.iterator().next();
        assertThat(transaction.getProviderName()).isEqualTo("Kwanko");
        assertThat(transaction.getTransactionId()).isEqualTo("conversion-1");
        assertThat(transaction.getProgramId()).isEqualTo("12345");
        assertThat(transaction.getTransactionDate()).isEqualTo(Instant.parse("2026-05-29T12:00:00Z"));
        assertThat(transaction.getStatus()).isEqualTo("approved");
        assertThat(transaction.getCommissionAmount()).isEqualByComparingTo("1.50");
        assertThat(transaction.getCurrency()).isEqualTo("EUR");
        assertThat(transaction.getSubId()).isEqualTo("sub-1");
    }

    @Test
    void applyKwankoCsvDefaultsShouldMaximizeProductFeedFieldCapture() throws Exception
    {
        KwankoFeedService service = buildService();
        DataSourceProperties datasource = new DataSourceProperties();
        datasource.setCsvDatasource(new CsvDataSourceProperties());

        Method method = KwankoFeedService.class.getDeclaredMethod("applyKwankoCsvDefaults", DataSourceProperties.class);
        method.setAccessible(true);
        method.invoke(service, datasource);

        CsvDataSourceProperties csv = datasource.getCsvDatasource();
        assertThat(csv.getImportAllAttributes()).isTrue();
        assertThat(csv.getCurrency()).isEqualTo(Currency.EUR);
        assertThat(csv.getUrl()).isEqualTo("product_url");
        assertThat(csv.getAffiliatedUrl()).isEqualTo("tracking_url");
        assertThat(csv.getName()).isEqualTo("product_name");
        assertThat(csv.getPrice()).contains("price", "Price", "sale_price", "price_vat_inc", "StrikePrice");
        assertThat(csv.getDescription()).contains("description", "Description", "short_description");
        assertThat(csv.getImage()).contains("image_url", "Image", "product_image");
        assertThat(csv.getInStock()).contains("availability", "Availability", "stock_status", "StockIndicator");
        assertThat(csv.getReferentiel().get(ReferentielKey.GTIN)).contains("gtin", "ean", "ean13");
        assertThat(csv.getReferentiel().get(ReferentielKey.BRAND)).contains("brand", "brand_name");
        assertThat(csv.getReferentiel().get(ReferentielKey.MODEL)).contains("model", "reference", "ManafuacturerNumber")
                .doesNotContain("mpn", "MPN", "sku", "SKU");
        assertThat(csv.getMpn()).contains("mpn", "MPN");
        assertThat(csv.getSku()).contains("sku", "SKU");
    }

    @Test
    void selectCsvProductFeedAdsShouldPreferCsvEquivalentOverXml() throws Exception
    {
        KwankoFeedService service = buildService();

        KwankoFeedService.KwankoFeedSelection selection = service.selectCsvProductFeedAds(objectMapper.readTree("""
                [
                  {
                    "id":"csv-1",
                    "name":"Merchant Products",
                    "format":"csv",
                    "campaign":{"id":"123"},
                    "tracked_material_per_websites":[{"product_feed":"https://feeds.example/merchant.csv"}]
                  },
                  {
                    "id":"xml-1",
                    "name":"Merchant products",
                    "format":"xml",
                    "campaign":{"id":"123"},
                    "tracked_material_per_websites":[{"product_feed":"https://feeds.example/merchant.xml"}]
                  }
                ]
                """));

        assertThat(selection.csvAds()).hasSize(1);
        assertThat(selection.csvAds().getFirst().feedUrl()).endsWith("merchant.csv");
        assertThat(selection.xmlReplacedByCsv()).isEqualTo(1);
        assertThat(selection.xmlOnly()).isZero();
        assertThat(selection.ambiguous()).isZero();
    }

    @Test
    void selectCsvProductFeedAdsShouldTreatXmfAsXmlAndSkipXmlOnly() throws Exception
    {
        KwankoFeedService service = buildService();

        KwankoFeedService.KwankoFeedSelection selection = service.selectCsvProductFeedAds(objectMapper.readTree("""
                [
                  {
                    "id":"xml-only",
                    "name":"XML only feed",
                    "format":"xmf",
                    "campaign":{"id":"999"},
                    "tracked_material_per_websites":[{"product_feed":"https://feeds.example/merchant.xml"}]
                  }
                ]
                """));

        assertThat(selection.csvAds()).isEmpty();
        assertThat(selection.xmlReplacedByCsv()).isZero();
        assertThat(selection.xmlOnly()).isEqualTo(1);
        assertThat(selection.xmlOnlyAds()).extracting(KwankoFeedService.KwankoProductFeedAd::feedKey).containsExactly("XML only feed");
        assertThat(selection.ambiguous()).isZero();
    }

    @Test
    void xmlOnlyFeedsAreOnlyCountedAndLoggedAtWarnWhenXmlIsDisabled() throws Exception
    {
        KwankoFeedService service = buildService();
        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            Set<DataSourceProperties> datasources = service.buildDatasources(
                    service.selectCsvProductFeedAds(objectMapper.readTree(BOULANGER_AND_CSV_ADS)), Map.of("80793", CLICK_TEMPLATE, "123", CLICK_TEMPLATE));

            assertThat(datasources).extracting(DataSourceProperties::getDatasourceConfigName).containsExactly("Merchant");
            assertThat(datasources.iterator().next().getCsvDatasource().getFeedFormat()).isEqualTo(FeedFormat.CSV);
            assertThat(appender.list)
                    .filteredOn(event -> event.getLevel() == Level.WARN)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .contains("Kwanko product-feed classification: csv_emitted=1, xml_emitted=0, xml_replaced_by_csv=0, xml_only=1, ambiguous=0, xml_enabled=false",
                            "Kwanko XML-only product feeds not indexed (feed.kwanko.xml.enabled=false): [Boulanger]");
        }
        finally
        {
            ((Logger) LoggerFactory.getLogger(KwankoFeedService.class)).detachAppender(appender);
        }
    }

    @Test
    void xmlOnlyFeedsBecomeTrackedXmlDatasourcesWhenXmlIsEnabled() throws Exception
    {
        KwankoFeedService service = buildService();
        service.feedConfig.getKwanko().getXml().setEnabled(true);
        ListAppender<ILoggingEvent> appender = captureLogs();
        try
        {
            Set<DataSourceProperties> datasources = service.buildDatasources(
                    service.selectCsvProductFeedAds(objectMapper.readTree(BOULANGER_AND_CSV_ADS)), Map.of("80793", CLICK_TEMPLATE));

            DataSourceProperties boulanger = datasources.stream()
                    .filter(ds -> "Boulanger".equals(ds.getDatasourceConfigName()))
                    .findFirst()
                    .orElseThrow();
            CsvDataSourceProperties xml = boulanger.getCsvDatasource();
            assertThat(boulanger.getName()).isEqualTo("boulanger.com");
            assertThat(xml.getFeedFormat()).isEqualTo(FeedFormat.XML);
            assertThat(xml.getDatasourceUrls()).containsExactly("https://flux.netaffiliation.example/feed.php?maff=XML");
            assertThat(xml.getTrackedUrlPattern()).isEqualTo(KwankoFeedService.KWANKO_TRACKED_URL_PATTERN);
            assertThat(xml.getTrackingLinkTemplate()).isEqualTo(CLICK_TEMPLATE);
            assertThat(xml.getUrl()).isEqualTo("url_produit");
            assertThat(xml.getName()).isEqualTo("nom");
            assertThat(xml.getPrice()).contains("price", "prix");
            assertThat(xml.getImage()).contains("image_url", "image_link");
            assertThat(xml.getReferentiel().get(ReferentielKey.GTIN)).contains("ean", "gtin");
            assertThat(datasources).hasSize(2);
            assertThat(appender.list)
                    .extracting(ILoggingEvent::getFormattedMessage)
                    .contains("Kwanko product-feed classification: csv_emitted=1, xml_emitted=1, xml_replaced_by_csv=0, xml_only=1, ambiguous=0, xml_enabled=true")
                    .noneMatch(message -> message.startsWith("Kwanko XML-only product feeds not indexed"));
        }
        finally
        {
            ((Logger) LoggerFactory.getLogger(KwankoFeedService.class)).detachAppender(appender);
        }
    }

    @Test
    void applyKwankoXmlDefaultsShouldKeepYamlColumns()
    {
        DataSourceProperties datasource = new DataSourceProperties();
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.setUrl("lien_suivi");
        csv.setPrice(new java.util.LinkedHashSet<>(Set.of("montant")));
        datasource.setCsvDatasource(csv);

        KwankoFeedService.applyKwankoXmlDefaults(datasource);

        assertThat(csv.getFeedFormat()).isEqualTo(FeedFormat.XML);
        assertThat(csv.getUrl()).isEqualTo("lien_suivi");
        assertThat(csv.getPrice()).containsExactly("montant");
    }

    private static final String CLICK_TEMPLATE = "https://action.metaffiliation.com/trk.php?mclic=P0000000B00F00DS1U&redir={XXX}";

    private static final String BOULANGER_AND_CSV_ADS = """
            [
              {
                "id":"PF.12745",
                "name":"Boulanger",
                "format":"xml",
                "campaign":{"id":"80793","name":"Boulanger","url":"https://www.boulanger.com/"},
                "tracked_material_per_websites":[{"product_feed":"https://flux.netaffiliation.example/feed.php?maff=XML"}]
              },
              {
                "id":"PF.1",
                "name":"Merchant Products",
                "format":"csv",
                "campaign":{"id":"123","name":"Merchant"},
                "tracked_material_per_websites":[{"product_feed":"https://flux.netaffiliation.example/feed.php?maff=CSV"}]
              }
            ]
            """;

    private ListAppender<ILoggingEvent> captureLogs()
    {
        Logger logger = (Logger) LoggerFactory.getLogger(KwankoFeedService.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        return appender;
    }

    @Test
    void selectCsvProductFeedAdsShouldUseSingleCampaignCsvFallbackForSingleXml() throws Exception
    {
        KwankoFeedService service = buildService();

        KwankoFeedService.KwankoFeedSelection selection = service.selectCsvProductFeedAds(objectMapper.readTree("""
                [
                  {
                    "id":"csv-1",
                    "name":"CSV catalog",
                    "format":"csv",
                    "campaign":{"id":"123"},
                    "tracked_material_per_websites":[{"product_feed":"https://feeds.example/merchant.csv"}]
                  },
                  {
                    "id":"xml-1",
                    "name":"XML catalog",
                    "format":"xml",
                    "campaign":{"id":"123"},
                    "tracked_material_per_websites":[{"product_feed":"https://feeds.example/merchant.xml"}]
                  }
                ]
                """));

        assertThat(selection.csvAds()).hasSize(1);
        assertThat(selection.xmlReplacedByCsv()).isEqualTo(1);
        assertThat(selection.xmlOnly()).isZero();
        assertThat(selection.ambiguous()).isZero();
    }

    @Test
    void selectCsvProductFeedAdsShouldCountAmbiguousXmlEquivalents() throws Exception
    {
        KwankoFeedService service = buildService();

        KwankoFeedService.KwankoFeedSelection selection = service.selectCsvProductFeedAds(objectMapper.readTree("""
                [
                  {
                    "id":"csv-1",
                    "name":"CSV catalog A",
                    "format":"csv",
                    "campaign":{"id":"123"},
                    "tracked_material_per_websites":[{"product_feed":"https://feeds.example/merchant-a.csv"}]
                  },
                  {
                    "id":"csv-2",
                    "name":"CSV catalog B",
                    "format":"csv",
                    "campaign":{"id":"123"},
                    "tracked_material_per_websites":[{"product_feed":"https://feeds.example/merchant-b.csv"}]
                  },
                  {
                    "id":"xml-1",
                    "name":"XML catalog",
                    "format":"xml",
                    "campaign":{"id":"123"},
                    "tracked_material_per_websites":[{"product_feed":"https://feeds.example/merchant.xml"}]
                  }
                ]
                """));

        assertThat(selection.csvAds()).hasSize(2);
        assertThat(selection.xmlReplacedByCsv()).isZero();
        assertThat(selection.xmlOnly()).isZero();
        assertThat(selection.ambiguous()).isEqualTo(1);
    }

    @Test
    void volatileDatasourceShouldPreserveExistingCsvOverrides() throws Exception
    {
        FeedConfiguration config = new FeedConfiguration();
        config.getKwanko().setEnabled(true);
        config.setDefaultCsvProperties(new CsvDataSourceProperties());

        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        DataSourceProperties existing = new DataSourceProperties();
        existing.setName("Existing Merchant");
        CsvDataSourceProperties existingCsv = new CsvDataSourceProperties();
        existingCsv.setCsvSeparator('|');
        existingCsv.setCsvQuoteChar('\'');
        existingCsv.setCsvEscapeChar('\\');
        existingCsv.setDatasourceUrls(Set.of("https://old.example/feed.csv"));
        existing.setCsvDatasource(existingCsv);
        when(dataSourceConfigService.getDatasourcePropertiesForFeed("Merchant Products")).thenReturn(existing);

        KwankoFeedService service = new KwankoFeedService(
                config,
                mock(RemoteFileCachingService.class),
                dataSourceConfigService,
                new SerialisationService(),
                "token");

        DataSourceProperties volatileDatasource = service.getVolatileDatasource(
                "Merchant Products",
                config,
                "https://new.example/feed.csv");

        assertThat(volatileDatasource.getCsvDatasource().getCsvSeparator()).isEqualTo('|');
        assertThat(volatileDatasource.getCsvDatasource().getCsvQuoteChar()).isEqualTo('\'');
        assertThat(volatileDatasource.getCsvDatasource().getCsvEscapeChar()).isEqualTo('\\');
        assertThat(volatileDatasource.getCsvDatasource().getDatasourceUrls()).containsExactly("https://new.example/feed.csv");
        assertThat(volatileDatasource.getFeedKey()).isEqualTo("Merchant Products");
    }

    @Test
    void trackedUrlPatternShouldAcceptKwankoLinksAndRejectDirectMerchantLinks()
    {
        Pattern tracked = Pattern.compile(KwankoFeedService.KWANKO_TRACKED_URL_PATTERN);

        assertThat(tracked.matcher("https://action.metaffiliation.com/trk.php?mclic=P51378758B41F21DS1UF413a8b014024980V4").find()).isTrue();
        assertThat(tracked.matcher("https://track.kwanko.com/click?x=1").find()).isTrue();
        assertThat(tracked.matcher("https://qby.mda-electromenager.com/?P5122F758B41F15S1UC41363f080465V4").find()).isTrue();
        assertThat(tracked.matcher("https://www.carrefour.fr/p/tcl-c80-50c805-tv-127-cm-(50\")-4k-ultra-hd-smart-tv-5901292521486?s=3093").find()).isFalse();
        assertThat(tracked.matcher("https://www.carrefour.fr/p/samsung-galaxy-a57-5g-8806099028282?s=3103").find()).isFalse();
        assertThat(tracked.matcher("https://metaffiliation.com.example.org/p/1").find()).isFalse();
    }

    @Test
    void clickTemplatesByCampaignShouldKeepFirstTemplateWithPlaceholder() throws Exception
    {
        KwankoFeedService service = buildService();
        String json = """
                {"ads":[
                  {"id":"1","campaign":{"id":"c1"},"tracked_material_per_websites":[{"urls":{"click":"https://action.metaffiliation.com/trk.php?mclic=A"}}]},
                  {"id":"2","campaign":{"id":"c1"},"tracked_material_per_websites":[{"urls":{"click":"https://action.metaffiliation.com/trk.php?mclic=B&redir={XXX}"}}]},
                  {"id":"3","campaign":{"id":"c1"},"tracked_material_per_websites":[{"urls":{"click":"https://action.metaffiliation.com/trk.php?mclic=C&redir={XXX}"}}]},
                  {"id":"4","tracked_material_per_websites":[{"urls":{"click":"https://action.metaffiliation.com/trk.php?mclic=D&redir={XXX}"}}]}
                ]}
                """;

        Map<String, String> templates = service.clickTemplatesByCampaign(objectMapper.readTree(json));

        assertThat(templates).containsExactly(Map.entry("c1", "https://action.metaffiliation.com/trk.php?mclic=B&redir={XXX}"));
    }

    @Test
    void applyTrackingDefaultsShouldRequireTrackedUrlsAndKeepYamlOverrides() throws Exception
    {
        KwankoFeedService service = buildService();
        DataSourceProperties datasource = new DataSourceProperties();
        datasource.setCsvDatasource(new CsvDataSourceProperties());

        assertThat(service.applyTrackingDefaults(datasource, null)).isFalse();
        assertThat(datasource.getCsvDatasource().getTrackedUrlPattern()).isEqualTo(KwankoFeedService.KWANKO_TRACKED_URL_PATTERN);
        assertThat(datasource.getCsvDatasource().getTrackingLinkTemplate()).isNull();

        DataSourceProperties overridden = new DataSourceProperties();
        overridden.setCsvDatasource(new CsvDataSourceProperties());
        overridden.getCsvDatasource().setTrackedUrlPattern("^https://yaml\\.example/");
        overridden.getCsvDatasource().setTrackingLinkTemplate("https://yaml.example/?u={XXX}");

        assertThat(service.applyTrackingDefaults(overridden, "https://api.example/?u={XXX}")).isTrue();
        assertThat(overridden.getCsvDatasource().getTrackedUrlPattern()).isEqualTo("^https://yaml\\.example/");
        assertThat(overridden.getCsvDatasource().getTrackingLinkTemplate()).isEqualTo("https://yaml.example/?u={XXX}");
    }

    private KwankoFeedService buildService()
    {
        FeedConfiguration config = new FeedConfiguration();
        config.getKwanko().setEnabled(true);
        config.setDefaultCsvProperties(new CsvDataSourceProperties());
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());
        return new KwankoFeedService(
                config,
                mock(RemoteFileCachingService.class),
                dataSourceConfigService,
                new SerialisationService(),
                "token");
    }
}
