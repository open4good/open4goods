package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductIndexRule;
import org.open4goods.model.product.Score;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.CommercialNameProperties;
import org.open4goods.nudgerfrontapi.config.properties.EditionProperties;
import org.open4goods.nudgerfrontapi.config.properties.EditionProperties.Status;
import org.open4goods.nudgerfrontapi.config.properties.MasterCanonicalProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;

/** Indexability and alternates per edition (ADR 0025, sections 5 to 8; GOU-4376). */
class EditionIndexingServiceTest {

    private static final Map<String, String> PRODUCT_CLUSTER = Map.of(
            "fr-FR", "https://fr.example/televiseurs/tv-55-pouces",
            "fr-BE", "https://be.example/televiseurs/tv-55-pouces",
            "de-AT", "https://at.example/fernseher/tv-55-zoll");
    private static final Map<String, String> CATEGORY_CLUSTER = Map.of(
            "fr-FR", "https://fr.example/televiseurs", "fr-BE", "https://be.example/televiseurs",
            "de-AT", "https://at.example/fernseher");

    private ApiProperties properties;
    private EditionIndexingService service;
    private VerticalConfig vertical;
    private Product product;

    @BeforeEach
    void setUp() {
        properties = new ApiProperties();
        edition(Edition.FR_FR, "https://fr.example/", null);
        edition(Edition.DE_AT, "https://at.example", Status.LIVE);
        OfferFreshnessService freshness = new OfferFreshnessService(new OfferFreshnessProperties());
        service = new EditionIndexingService(properties, freshness,
                new ProductSeoMetaService(freshness, new ProductCommercialNameService(new CommercialNameProperties())),
                new ProductDuplicateGroupService(new MasterCanonicalProperties()));
        vertical = vertical();
        product = product();
    }

    @ParameterizedTest
    @EnumSource(Edition.class)
    void alternatesAreTheSameInEveryEditionOfTheCluster(Edition edition) {
        openBelgium();
        product.getPrice().getOffers().add(offer(Market.BE));

        assertThat(service.isIndexable(product, vertical, edition)).isTrue();
        assertThat(service.productAlternates(product, vertical, edition)).isEqualTo(PRODUCT_CLUSTER);
        assertThat(service.categoryAlternates(vertical, edition)).isEqualTo(CATEGORY_CLUSTER);
    }

    @Test
    void anEditionIsNoindexUntilItsConfigurationOpensIt() {
        edition(Edition.DE_AT, "https://at.example", null);

        assertThat(service.isIndexable(product, vertical, Edition.DE_AT)).isFalse();
        assertThat(service.isIndexable(product, vertical, Edition.FR_FR)).isTrue();
        assertNoAlternates();
    }

    @Test
    void aPageWithoutTextsInTheLanguageIsNotIndexableThere() {
        product.getNames().getPageTitle().remove("de");

        assertThat(service.isIndexable(product, vertical, Edition.DE_AT)).isFalse();
        assertThat(service.isIndexable(product, vertical, Edition.FR_FR)).isTrue();
        assertNoProductAlternates();
    }

    @Test
    void aPageWithoutUrlInTheLanguageHasNoAlternates() {
        product.getNames().getUrl().remove("de");
        assertNoProductAlternates();

        vertical.getI18n().remove("de");
        assertNoAlternates();
    }

    @Test
    void anOfferOfAnotherMarketDoesNotOpenAnEdition() {
        product.getPrice().getOffers().removeIf(offer -> offer.getMarket() == Market.AT);

        assertThat(service.isIndexable(product, vertical, Edition.DE_AT)).isFalse();
        assertThat(service.isIndexable(product, vertical, Edition.FR_FR)).isTrue();
        assertNoProductAlternates();
    }

    @Test
    void anEditionWithoutAnOfferOfItsMarketLeavesTheClusterOfTheOthers() {
        openBelgium();

        // Same language as fr-FR, whose offers are on the French market: they do not open the Belgian page
        assertThat(service.isIndexable(product, vertical, Edition.FR_BE)).isFalse();
        assertThat(service.productAlternates(product, vertical, Edition.FR_BE)).isEmpty();
        assertThat(service.productAlternates(product, vertical, Edition.FR_FR)).containsOnlyKeys("fr-FR", "de-AT");
        assertThat(service.categoryAlternates(vertical, Edition.FR_BE)).isEqualTo(CATEGORY_CLUSTER);
    }

    @Test
    void theStrictRuleNeedsAnImpactScoreV2() {
        vertical.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V1);
        product.getImpactScoreMeta().setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V1);
        assertThat(service.isIndexable(product, vertical, Edition.DE_AT)).isFalse();

        // The rule is a setting of the edition: it can be relaxed without code
        properties.getEditions().get(Edition.DE_AT).setIndexRule(ProductIndexRule.OFFER_OR_SCORE);
        assertThat(service.isIndexable(product, vertical, Edition.DE_AT)).isTrue();
    }

    @Test
    void aDuplicateWhoseCanonicalIsItsMasterHasNoAlternates() {
        vertical.getMasterCanonical().setEnabled(true);
        ProductDuplicateGroup group = new ProductDuplicateGroup();
        group.setVertical("tv");
        group.setMasterId(778L);
        group.setMasterGtin("778");
        group.setGtins(List.of("777", "778"));
        group.setMasterUrl(Map.of("fr", "master", "de", "master"));
        product.setDuplicateGroup(group);

        assertNoProductAlternates();
    }

    @Test
    void aDisabledVerticalHasNoAlternates() {
        vertical.setEnabled(false);

        assertNoAlternates();
    }

    private void assertNoAlternates() {
        assertNoProductAlternates();
        for (Edition edition : Edition.values()) {
            assertThat(service.categoryAlternates(vertical, edition)).isEmpty();
        }
    }

    private void assertNoProductAlternates() {
        for (Edition edition : Edition.values()) {
            assertThat(service.productAlternates(product, vertical, edition)).isEmpty();
        }
    }

    private void openBelgium() {
        edition(Edition.FR_BE, "https://be.example", Status.LIVE);
        product.getNames().getPageTitle().put("fr", "Téléviseur 55 pouces");
        product.getNames().getMetaDescription().put("fr", "Téléviseur de 55 pouces");
    }

    private void edition(Edition edition, String baseUrl, Status status) {
        EditionProperties settings = new EditionProperties();
        settings.setBaseUrl(baseUrl);
        settings.setStatus(status);
        properties.getEditions().put(edition, settings);
    }

    private static VerticalConfig vertical() {
        ImpactScoreConfig impactScore = new ImpactScoreConfig();
        impactScore.setV2(new ImpactScoreV2Config());
        impactScore.setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V2);
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("tv");
        vertical.setEnabled(true);
        vertical.setImpactScoreConfig(impactScore);
        vertical.getI18n().put("fr", texts("televiseurs", "Téléviseurs"));
        vertical.getI18n().put("de", texts("fernseher", "Fernseher"));
        return vertical;
    }

    private static ProductI18nElements texts(String url, String title) {
        ProductI18nElements texts = new ProductI18nElements();
        texts.setVerticalHomeUrl(url);
        texts.setVerticalHomeTitle(title);
        texts.setVerticalMetaTitle(title);
        texts.setVerticalMetaDescription(title);
        return texts;
    }

    private static Product product() {
        Product product = new Product(777L);
        product.setVertical("tv");
        product.getNames().getUrl().put("fr", "tv-55-pouces");
        product.getNames().getUrl().put("de", "tv-55-zoll");
        product.getNames().getPageTitle().put("de", "Fernseher 55 Zoll");
        product.getNames().getMetaDescription().put("de", "Fernseher mit 55 Zoll");
        for (Market market : List.of(Market.FR, Market.AT)) {
            product.getPrice().getOffers().add(offer(market));
        }
        product.setOffersCount(2);
        product.getScores().put(Product.ECOSCORE_NAME, new Score(Product.ECOSCORE_NAME, 12.0));
        ImpactScoreMeta meta = new ImpactScoreMeta();
        meta.setMethodologyVersion(ImpactScoreConfig.METHODOLOGY_V2);
        product.setImpactScoreMeta(meta);
        return product;
    }

    private static AggregatedPrice offer(Market market) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setPrice(499.0);
        offer.setDatasourceName("shop-" + market);
        offer.setMarket(market);
        offer.setTimeStamp(System.currentTimeMillis());
        return offer;
    }
}
