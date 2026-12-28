package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.services.DataSourceConfigService;
import org.open4goods.model.affiliation.AffiliationPartner;
import org.open4goods.model.affiliation.AffiliationProgram;
import org.open4goods.model.affiliation.AffiliationPromotion;
import org.open4goods.model.affiliation.AffiliationTransaction;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Tests for FeedService datasource matching.
 */
class FeedServiceTest
{

    @Test
    void getFeedsByDatasourceNameMatchesDatasourceConfigName()
    {
        DataSourceProperties datasource = datasource("Partner", "provider-42");
        FeedService feedService = buildFeedService(Set.of(datasource));

        Set<DataSourceProperties> result = feedService.getFeedsByDatasourceName("provider 42");

        assertThat(result).containsExactly(datasource);
    }

    @Test
    void getFeedsByDatasourceNameMatchesDatasourceName()
    {
        DataSourceProperties datasource = datasource("Acme Partner", "acme-partner");
        FeedService feedService = buildFeedService(Set.of(datasource));

        Set<DataSourceProperties> result = feedService.getFeedsByDatasourceName("acme partner");

        assertThat(result).containsExactly(datasource);
    }

    @Test
    void getProgramsAggregatesFromAllProviders() {
        AbstractFeedService provider = mock(AbstractFeedService.class);
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        
        AffiliationProgram program = new AffiliationProgram();
        program.setProgramId("123");
        
        when(provider.getPrograms()).thenReturn(List.of(program));
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());
        
        FeedService feedService = new FeedService(List.of(provider), dataSourceConfigService);
        Collection<AffiliationProgram> result = feedService.getPrograms();
        
        assertThat(result).containsExactly(program);
    }

    @Test
    void getPromotionsAggregatesFromAllProviders() {
        AbstractFeedService provider = mock(AbstractFeedService.class);
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        
        AffiliationPromotion promotion = new AffiliationPromotion();
        promotion.setProgramId("123");
        
        when(provider.getPromotions()).thenReturn(List.of(promotion));
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());
        
        FeedService feedService = new FeedService(List.of(provider), dataSourceConfigService);
        Collection<AffiliationPromotion> result = feedService.getPromotions();
        
        assertThat(result).containsExactly(promotion);
    }

    @Test
    void getPromotionsAcceptsEffinityAliasForEffiliationProvider() {
        AbstractFeedService provider = mock(AbstractFeedService.class);
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);

        AffiliationPromotion promotion = new AffiliationPromotion();
        promotion.setProgramId("123");

        when(provider.getProviderName()).thenReturn("Effiliation");
        when(provider.getPromotions()).thenReturn(List.of(promotion));
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());

        FeedService feedService = new FeedService(List.of(provider), dataSourceConfigService);
        Collection<AffiliationPromotion> result = feedService.getPromotions("Effinity");

        assertThat(result).containsExactly(promotion);
    }

    @Test
    void getTransactionsAggregatesFromAllProviders() {
        AbstractFeedService provider = mock(AbstractFeedService.class);
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        
        AffiliationTransaction transaction = new AffiliationTransaction();
        transaction.setProgramId("123");
        
        Instant from = Instant.now();
        Instant to = Instant.now();
        when(provider.getTransactions(from, to)).thenReturn(List.of(transaction));
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());
        
        FeedService feedService = new FeedService(List.of(provider), dataSourceConfigService);
        Collection<AffiliationTransaction> result = feedService.getTransactions(from, to);
        
        assertThat(result).containsExactly(transaction);
    }

    @Test
    void buildTrackingLinkDelegatesToMatchingProvider() {
        AbstractFeedService provider = mock(AbstractFeedService.class);
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        
        when(provider.getProviderName()).thenReturn("Effiliation");
        when(provider.buildTrackingLink("123", "https://target", Map.of("sub1", "val1"))).thenReturn("https://track-link");
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());
        
        FeedService feedService = new FeedService(List.of(provider), dataSourceConfigService);
        String link = feedService.buildTrackingLink("Effiliation", "123", "https://target", Map.of("sub1", "val1"));
        
        assertThat(link).isEqualTo("https://track-link");
    }

    @Test
    void partnersCarryTheHomeMarketThenTheSecondMarketsOfTheirFeeds() {
        // Two feeds of one French programme, the second one also declared for Belgium
        DataSourceProperties marketplace = datasource("cdiscount.com", "Cdiscount");
        DataSourceProperties ownOffers = datasource("cdiscount.com", "Cdiscount");
        ownOffers.setFeedKey("own-offers");
        ownOffers.setSecondMarkets(List.of(new SecondMarket(Market.BE, Set.of("smartphones"))));
        DataSourceProperties austrian = datasource("haendler.at", "Haendler");
        austrian.setMarket(Market.AT);
        // Same merchant name on two home markets
        DataSourceProperties french = datasource("shop.com", "Shop");
        DataSourceProperties belgian = datasource("shop.com", "Shop");
        belgian.setMarket(Market.BE);

        FeedService feedService = buildFeedService(Set.of(marketplace, ownOffers, austrian, french, belgian));

        assertThat(feedService.getPartners()).extracting(AffiliationPartner::getName, AffiliationPartner::getMarkets)
                .containsExactlyInAnyOrder(
                        tuple("cdiscount.com", List.of(Market.FR, Market.BE)),
                        tuple("haendler.at", List.of(Market.AT)),
                        tuple("shop.com", List.of(Market.FR)),
                        tuple("shop.com", List.of(Market.BE)));
        assertThat(feedService.getPartners()).allSatisfy(partner -> assertThat(partner.getCountryCodes()).isNull());
        when(feedService.getProviders().getFirst().getProviderName()).thenReturn("Awin");
        assertThat(feedService.getPartners("Awin")).isEqualTo(feedService.getPartners());
    }

    @Test
    void partnersFollowTheFeedListsInMemory() {
        FeedService feedService = buildFeedService(Set.of(datasource("former.fr", "Former")));
        assertThat(feedService.getPartners()).extracting(AffiliationPartner::getName).containsExactly("former.fr");

        // The provider downloaded its feed list again
        when(feedService.getProviders().getFirst().getDatasources())
                .thenReturn(Set.of(datasource("former.fr", "Former"), datasource("new.fr", "New")));

        assertThat(feedService.getPartners()).extracting(AffiliationPartner::getName)
                .containsExactlyInAnyOrder("former.fr", "new.fr");
    }

    /**
     * GOU-5092: only an enabled network that gives feeds must have a feed list. Without credentials, the enabled one is
     * in error; the disabled ones are not.
     */
    @Test
    void onlyAnEnabledNetworkWithoutFeedIsAnError()
    {
        Logger logger = (Logger) LoggerFactory.getLogger(FeedService.class.getPackageName());
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try
        {
            FeedConfiguration disabled = new FeedConfiguration();
            disabled.getEffiliation().setEnabled(false);
            FeedConfiguration enabled = new FeedConfiguration();
            enabled.getCj().setEnabled(true);
            new FeedService(List.of(
                    new EffiliationFeedService(disabled, null, null, null, "key"),
                    new TradeTrackerFeedService(disabled, null, null, null, "id", "key"),
                    new KwankoFeedService(disabled, null, null, null, "token"),
                    new WebgainsFeedService(disabled, null, null, null, "key"),
                    new CjFeedService(disabled, null, null, null, "token", "publisher", "site"),
                    new CjFeedService(enabled, null, null, null, "", "", "")), mock(DataSourceConfigService.class));
        }
        finally
        {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).filteredOn(event -> event.getFormattedMessage().startsWith("Feed list of provider"))
                .extracting(ILoggingEvent::getLevel, ILoggingEvent::getFormattedMessage)
                .containsExactly(tuple(Level.ERROR,
                        "Feed list of provider CJ is empty and no former one is known: none of its feeds is read"));
    }

    private FeedService buildFeedService(Set<DataSourceProperties> datasources)
    {
        AbstractFeedService feedProvider = mock(AbstractFeedService.class);
        DataSourceConfigService dataSourceConfigService = mock(DataSourceConfigService.class);
        when(feedProvider.getDatasources()).thenReturn(datasources);
        when(dataSourceConfigService.datasourceConfigs()).thenReturn(Map.of());
        return new FeedService(List.of(feedProvider), dataSourceConfigService);
    }

    private DataSourceProperties datasource(String name, String configName)
    {
        DataSourceProperties properties = new DataSourceProperties();
        properties.setName(name);
        properties.setDatasourceConfigName(configName);
        return properties;
    }
}
