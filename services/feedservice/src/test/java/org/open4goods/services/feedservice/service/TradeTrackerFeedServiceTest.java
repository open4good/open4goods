package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.model.affiliation.AffiliationTransaction;
import org.open4goods.model.localization.Market;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.w3c.dom.Document;

/**
 * Tests for {@link TradeTrackerFeedService} normalized SOAP mapping.
 */
class TradeTrackerFeedServiceTest
{
    @Test
    void parseTradeTrackerProgramsShouldReturnMappedCampaigns() throws Exception
    {
        TradeTrackerFeedService service = buildService();

        Collection<AffiliationProgram> mapped = service.parseTradeTrackerPrograms(service.parseXml("""
                <Envelope>
                  <Body>
                    <getCampaignsResponse>
                      <Campaign>
                        <ID>1234</ID>
                        <name>TradeTracker Merchant</name>
                        <URL>https://merchant.example</URL>
                        <info>
                          <assignmentStatus>accepted</assignmentStatus>
                          <imageURL>https://merchant.example/logo.png</imageURL>
                          <trackingURL>https://tc.tradetracker.net/?c=1234</trackingURL>
                          <campaignDescription>Campaign description</campaignDescription>
                          <clickToConversion>P30D</clickToConversion>
                          <category><name>Shopping</name></category>
                          <commission><click>0.01</click><lead>1.50</lead><sale>5.00</sale></commission>
                        </info>
                      </Campaign>
                    </getCampaignsResponse>
                  </Body>
                </Envelope>
                """));

        assertThat(mapped).hasSize(1);
        AffiliationProgram program = mapped.iterator().next();
        assertThat(program.getProviderName()).isEqualTo("TradeTracker");
        assertThat(program.getProgramId()).isEqualTo("1234");
        assertThat(program.getAdvertiserName()).isEqualTo("TradeTracker Merchant");
        assertThat(program.getStatus()).isEqualTo("accepted");
        assertThat(program.getPortalUrl()).isEqualTo("https://merchant.example");
        assertThat(program.getLogoUrl()).isEqualTo("https://merchant.example/logo.png");
        assertThat(program.getTrackingUrl()).isEqualTo("https://tc.tradetracker.net/?c=1234");
        assertThat(program.getDescription()).isEqualTo("Campaign description");
        assertThat(program.getCookieDurationDays()).isEqualTo(30);
        assertThat(program.getCategories()).containsExactly("Shopping");
        assertThat(program.getClickCommission()).isEqualByComparingTo("0.01");
        assertThat(program.getLeadCommission()).isEqualByComparingTo("1.50");
        assertThat(program.getSaleCommissionPercent()).isEqualByComparingTo("5.00");
    }

    @Test
    void parseTradeTrackerPromotionsShouldReturnMappedVoucherItems() throws Exception
    {
        TradeTrackerFeedService service = buildService();
        Document root = service.parseXml("""
                <Envelope>
                  <Body>
                    <getMaterialIncentiveVoucherItemsResponse>
                      <MaterialItem>
                        <ID>99</ID>
                        <campaign>
                          <ID>1234</ID>
                          <name>Merchant</name>
                          <URL>https://merchant.example</URL>
                          <info><trackingURL>https://tc.tradetracker.net/?c=1234</trackingURL></info>
                        </campaign>
                        <name>Voucher title</name>
                        <description>Voucher description</description>
                        <conditions>Terms apply</conditions>
                        <validFromDate>2026-01-01</validFromDate>
                        <validToDate>2026-12-31</validToDate>
                        <discountVariable>20</discountVariable>
                        <voucherCode>PROMO20</voucherCode>
                        <code>html code</code>
                      </MaterialItem>
                    </getMaterialIncentiveVoucherItemsResponse>
                  </Body>
                </Envelope>
                """);

        Collection<AffiliationPromotion> mapped = service.parseTradeTrackerPromotions(root);

        assertThat(mapped).hasSize(1);
        AffiliationPromotion promotion = mapped.iterator().next();
        assertThat(promotion.getProviderName()).isEqualTo("TradeTracker");
        assertThat(promotion.getProgramId()).isEqualTo("1234");
        assertThat(promotion.getAdvertiserName()).isEqualTo("Merchant");
        assertThat(promotion.getTitle()).isEqualTo("Voucher title");
        assertThat(promotion.getDescription()).isEqualTo("Voucher description");
        assertThat(promotion.getVoucherCode()).isEqualTo("PROMO20");
        assertThat(promotion.getDiscountType()).isEqualTo("percent");
        assertThat(promotion.getDiscountValue()).isEqualByComparingTo("20");
        assertThat(promotion.getStartDate().toString()).isEqualTo("2026-01-01");
        assertThat(promotion.getEndDate().toString()).isEqualTo("2026-12-31");
        assertThat(promotion.getLandingUrl()).isEqualTo("https://merchant.example");
        assertThat(promotion.getTrackingUrl()).isEqualTo("https://tc.tradetracker.net/?c=1234");
        assertThat(promotion.getConditions()).isEqualTo("Terms apply");
    }

    @Test
    void parseTradeTrackerTransactionsShouldReturnMappedConversions() throws Exception
    {
        TradeTrackerFeedService service = buildService();

        Collection<AffiliationTransaction> mapped = service.parseTradeTrackerTransactions(service.parseXml("""
                <Envelope>
                  <Body>
                    <getConversionTransactionsResponse>
                      <ConversionTransaction>
                        <ID>tx-1</ID>
                        <campaign><ID>1234</ID></campaign>
                        <transactionStatus>accepted</transactionStatus>
                        <currency>EUR</currency>
                        <orderAmount>120.50</orderAmount>
                        <commission>6.03</commission>
                        <registrationDate>2026-05-29T12:00:00Z</registrationDate>
                        <reference>sub-1</reference>
                      </ConversionTransaction>
                    </getConversionTransactionsResponse>
                  </Body>
                </Envelope>
                """));

        assertThat(mapped).hasSize(1);
        AffiliationTransaction transaction = mapped.iterator().next();
        assertThat(transaction.getProviderName()).isEqualTo("TradeTracker");
        assertThat(transaction.getTransactionId()).isEqualTo("tx-1");
        assertThat(transaction.getProgramId()).isEqualTo("1234");
        assertThat(transaction.getTransactionDate()).isEqualTo(Instant.parse("2026-05-29T12:00:00Z"));
        assertThat(transaction.getStatus()).isEqualTo("accepted");
        assertThat(transaction.getSaleAmount()).isEqualByComparingTo("120.50");
        assertThat(transaction.getCommissionAmount()).isEqualByComparingTo("6.03");
        assertThat(transaction.getCurrency()).isEqualTo("EUR");
        assertThat(transaction.getSubId()).isEqualTo("sub-1");
    }

    /** GOU-4370: the locale of the account follows its market, France by default. */
    @Test
    void marketOfTheProviderIsFranceByDefault()
    {
        FeedConfiguration.TradeTrackerConfig config = new FeedConfiguration.TradeTrackerConfig();

        assertThat(config.getMarket().locale()).hasToString("fr_FR");
        config.setMarket(Market.AT);
        assertThat(config.getMarket().locale()).hasToString("de_AT");
    }

    /** GOU-5615: the feeds of a site take the market declared for its host, the same campaign included. */
    @Test
    void theFeedsOfASiteTakeItsDeclaredMarket() throws Exception
    {
        SitesService service = sitesService(site("1", "https://www.nudger.fr/"), site("2", "https://nudger.be"),
                site("3", "Nudger.at"));
        service.config.getTradetracker().getSiteMarkets().putAll(Map.of("nudger.be", Market.BE, "nudger.at", Market.AT));

        // The language of the French sources is that of every source by default, unchanged
        assertThat(service.loadDatasources())
                .extracting(DataSourceProperties::getMarket, DataSourceProperties::getLanguage,
                        DataSourceProperties::getDatasourceConfigName, TradeTrackerFeedServiceTest::feedUrl)
                .containsExactlyInAnyOrder(
                        tuple(Market.FR, new DataSourceProperties().getLanguage(), "Merchant", "https://feed.example/?aid=1&type=csv"),
                        tuple(Market.BE, "fr", "Merchant", "https://feed.example/?aid=2&type=csv"),
                        tuple(Market.AT, "de", "Merchant", "https://feed.example/?aid=3&type=csv"));
    }

    /** GOU-5615: with several sites, an undeclared one gives no feed; a sub-domain is another site. */
    @Test
    void theFeedsOfAnUndeclaredSiteAreNotRead() throws Exception
    {
        SitesService service = sitesService(site("1", "https://nudger.fr"), site("2", "https://be.nudger.fr"),
                site("3", ""), site("4", "https://not a url"));

        assertThat(service.loadDatasources()).extracting(DataSourceProperties::getMarket).containsExactly(Market.FR);
        assertThat(service.sitesAskedForFeeds).containsExactly("1");
    }

    /** GOU-5615: an account with one site keeps its market, whatever the URL of the site. */
    @Test
    void anUndeclaredOnlySiteTakesTheMarketOfTheAccount() throws Exception
    {
        SitesService service = sitesService(site("1", "https://other.example"));
        service.config.getTradetracker().setMarket(Market.AT);

        assertThat(service.loadDatasources()).extracting(DataSourceProperties::getMarket).containsExactly(Market.AT);
    }

    private static String feedUrl(DataSourceProperties datasource)
    {
        return datasource.getCsvDatasource().getDatasourceUrls().iterator().next();
    }

    private static String site(String id, String url)
    {
        return "<AffiliateSite><ID>%s</ID><name>Nudger</name><URL>%s</URL></AffiliateSite>".formatted(id, url);
    }

    private static SitesService sitesService(String... sites)
    {
        return new SitesService(buildConfig(), String.join("", sites));
    }

    /** Answers in place of the network: the given sites, and one feed of the same campaign for each of them. */
    private static final class SitesService extends TradeTrackerFeedService
    {
        private final FeedConfiguration config;
        private final String sites;
        private final List<String> sitesAskedForFeeds = new ArrayList<>();

        private SitesService(FeedConfiguration config, String sites)
        {
            super(config, mock(RemoteFileCachingService.class), mock(DataSourceConfigService.class),
                    new SerialisationService(), "123456", "passphrase");
            this.config = config;
            this.sites = sites;
        }

        @Override
        Document call(String operation, String body) throws Exception
        {
            return parseXml("<Envelope><Body>%s</Body></Envelope>".formatted(switch (operation)
            {
                case "authenticate" -> "";
                case "getAffiliateSites" -> "<affiliateSites>" + sites + "</affiliateSites>";
                case "getFeeds" ->
                {
                    String siteId = body.replaceAll("(?s).*<affiliateSiteID>(.*?)</affiliateSiteID>.*", "$1");
                    sitesAskedForFeeds.add(siteId);
                    yield """
                            <feeds><Feed><ID>7</ID><name>Products</name><URL>https://feed.example/?aid=%s&amp;type=csv</URL>
                            <campaign><ID>1234</ID><name>Merchant</name><URL>https://merchant.example</URL></campaign></Feed></feeds>
                            """.formatted(siteId);
                }
                default -> throw new IllegalArgumentException(operation);
            }));
        }
    }

    private static FeedConfiguration buildConfig()
    {
        FeedConfiguration config = new FeedConfiguration();
        config.setDefaultCsvProperties(new CsvDataSourceProperties());
        config.getTradetracker().setEnabled(true);
        return config;
    }

    private TradeTrackerFeedService buildService()
    {
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());
        return new TradeTrackerFeedService(
                buildConfig(),
                mock(RemoteFileCachingService.class),
                dataSourceConfigService,
                new SerialisationService(),
                "123456",
                "passphrase");
    }
}
