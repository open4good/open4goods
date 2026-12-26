package org.open4goods.services.feedservice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Market;
import org.open4goods.services.feedservice.config.FeedConfiguration;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;

/**
 * Binds the per-provider settings with the production shape ({@code feed.providers.<provider>.<provider>.*}), the
 * one read through {@link FeedConfiguration#provider(String)}.
 */
@SpringBootTest(classes = { FeedConfiguration.class })
@EnableConfigurationProperties(FeedConfiguration.class)
@TestPropertySource(properties = {
        "feed.exclude-feed-key-contains=every-network.example",
        "feed.providers.awin.exclude-feed-key-contains=awin-only.example",
        "feed.providers.awin.awin.active-markets=FR,BE",
        "feed.providers.awin.datasource-region-attribute=Primary Region",
        "feed.providers.tradetracker.tradetracker.used-keywords=open box,tweedehands" })
class FeedServiceProviderBindingTest {

    @Autowired
    private FeedConfiguration feedConfiguration;

    @Test
    void providerOverridesAreApplied() {
        assertThat(feedConfiguration.provider("awin").getAwin().getActiveMarkets()).containsExactlyInAnyOrder(Market.FR, Market.BE);
        assertThat(feedConfiguration.provider("awin").getDatasourceRegionAttribute()).isEqualTo("Primary Region");
        assertThat(feedConfiguration.provider("tradetracker").getTradetracker().getUsedKeywords())
                .containsExactly("open box", "tweedehands");
    }

    @Test
    void rootExclusionsAddUpWithThoseOfTheNetwork() {
        assertThat(feedConfiguration.provider("awin").getExcludeFeedKeyContains())
                .containsExactlyInAnyOrder("every-network.example", "awin-only.example");
        assertThat(feedConfiguration.provider("tradetracker").getExcludeFeedKeyContains())
                .containsExactly("every-network.example");
        assertThat(feedConfiguration.provider("effiliation").getExcludeFeedKeyContains())
                .containsExactly("every-network.example");
    }

    @Test
    void defaultsApplyWithoutOverride() {
        assertThat(feedConfiguration.provider("effiliation")).isSameAs(feedConfiguration);
        assertThat(feedConfiguration.getAwin().getActiveMarkets()).containsExactly(Market.FR);
        assertThat(feedConfiguration.getTradetracker().getUsedKeywords()).contains("occasion", "refurb").doesNotContain("used");
    }
}
