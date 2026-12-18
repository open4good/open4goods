package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.services.feedservice.config.FeedConfiguration;

/**
 * Tests the used-goods keyword rule of TradeTracker feeds.
 */
class UsedKeywordMatcherTest {

    private final UsedKeywordMatcher defaults =
            new UsedKeywordMatcher(new FeedConfiguration().getTradetracker().getUsedKeywords());

    @Test
    void matchesUsedGoodsNamesWhateverTheAccentsAndCase() {
        assertThat(defaults.firstMatch("Téléphones d'occasion")).isNotNull();
        assertThat(defaults.firstMatch("Mobile24", "TELEPHONES D'OCCASION")).isNotNull();
        assertThat(defaults.firstMatch("Smartphones reconditionnés")).isNotNull();
        assertThat(defaults.firstMatch("Reconditionne")).isNotNull();
        assertThat(defaults.firstMatch("Vente de seconde main")).isNotNull();
        assertThat(defaults.firstMatch("Second-Hand phones")).isNotNull();
        assertThat(defaults.firstMatch("Refurbished phones")).isNotNull();
        assertThat(defaults.firstMatch("Pre-owned phones")).isNotNull();
        assertThat(defaults.firstMatch("Reconditioned phones")).isNotNull();
        assertThat(defaults.firstMatch("Refurb deals")).isNotNull();
        assertThat(defaults.firstMatch("Smartphones remis à neuf")).isNotNull();
    }

    @Test
    void matchesWholeWordsOnly() {
        assertThat(defaults.firstMatch("Housed in Paris")).isNull();
        // bare "used" is not a default keyword
        assertThat(defaults.firstMatch("Most used gadgets")).isNull();
        assertThat(defaults.firstMatch("Mobile24", "Téléphones neufs")).isNull();
        assertThat(defaults.firstMatch("Causeday", null)).isNull();
        assertThat(defaults.firstMatch((String) null)).isNull();
        // the words of a multi-word keyword must be consecutive
        assertThat(defaults.firstMatch("Seconde vie, main courante")).isNull();
    }

    @Test
    void keywordsAreConfigurable() {
        UsedKeywordMatcher custom = new UsedKeywordMatcher(java.util.List.of("Open box", " "));
        assertThat(custom.firstMatch("Open-Box deals")).isEqualTo("open box");
        assertThat(custom.firstMatch("Téléphones d'occasion")).isNull();
    }

    @Test
    void aMatchingFeedDefaultsToOccasionAndANonMatchingOneStaysNew() {
        TradeTrackerFeedService service = new TradeTrackerFeedService(new FeedConfiguration(), mock(org.open4goods.services.remotefilecaching.service.RemoteFileCachingService.class),
                mock(org.open4goods.commons.services.DataSourceConfigService.class), mock(org.open4goods.services.serialisation.service.SerialisationService.class), "c", "k");
        DataSourceProperties used = new DataSourceProperties();
        DataSourceProperties regular = new DataSourceProperties();

        service.markUsedFeed(used, "Mobile24", "Téléphones d'occasion", defaults);
        service.markUsedFeed(regular, "Boutique", "Produits neufs", defaults);

        assertThat(used.getDefaultItemCondition()).isEqualTo(ProductCondition.OCCASION);
        assertThat(regular.getDefaultItemCondition()).isEqualTo(ProductCondition.NEW);
    }
}
