package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.delivered;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.offer;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.product;

import java.time.Duration;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductModelGroup;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.vertical.MasterCanonicalConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.service.SameProductViewService;

class CssEligibilityServiceTest {

    private final CssEligibilityService service = CssTestFixtures.eligibility();

    private CssEligibility evaluate(Product p) {
        return service.evaluate(p, CssTestFixtures.vertical(), CssTestFixtures.resolver());
    }

    private Product eligible() {
        return product(offer("darty.com", 100), offer("boulanger.com", 120));
    }

    @Test
    void twoMerchantDomainsAreEligible() {
        CssEligibility result = evaluate(eligible());
        assertThat(result.eligible()).isTrue();
        assertThat(result.merchantDomains()).containsExactly("boulanger.com", "darty.com");
    }

    /** GOU-4370: Google compares merchants of one country, an offer of another market is no second merchant. */
    @Test
    void offersOfAnotherMarketDoNotCount() {
        AggregatedPrice austrian = offer("mediamarkt.at", 90);
        austrian.setMarket(Market.AT);
        Product p = product(offer("darty.com", 100));
        p.getPrice().addOffer(austrian);

        assertThat(evaluate(p).reasons()).contains(CssExclusionReason.NOT_ENOUGH_MERCHANT_DOMAINS);
        assertThat(service.headlineOffer(p).getDatasourceName()).isEqualTo("darty.com");

        CssProperties austria = new CssProperties();
        austria.setMarket(Market.AT);
        assertThat(CssTestFixtures.eligibility(austria).headlineOffer(p)).isSameAs(austrian);
    }

    /** GOU-5504: Google checks the price sent against the page, which shows the offers of its twins. */
    @Test
    void theOffersOfTheTwinsCountInAVerticalWhoseJoinedViewIsOn() {
        Product p = product(offer("darty.com", 100));
        p.setVertical("tv");
        ProductModelGroup group = new ProductModelGroup();
        group.setVertical("tv");
        Product twin = product(offer("boulanger.com", 90));
        twin.setId(4006381333948L);
        group.setTwins(TwinOffers.of(p, List.of(p, twin), System.currentTimeMillis(),
                new OfferFreshnessProperties().getMaxAge()));
        p.setModelGroup(group);
        SameProductViewService view = mock(SameProductViewService.class);
        when(view.isEnabled("tv")).thenReturn(true);

        assertThat(service.headlineOffer(p).getDatasourceName()).isEqualTo("darty.com");
        assertThat(evaluate(p).reasons()).contains(CssExclusionReason.NOT_ENOUGH_MERCHANT_DOMAINS);
        CssEligibilityService joined = CssTestFixtures.eligibility(new CssProperties(), view);
        assertThat(joined.headlineOffer(p).getDatasourceName()).isEqualTo("boulanger.com");
        assertThat(joined.sentOffers(p, joined.headlineOffer(p))).hasSize(2);
    }

    @Test
    void sameRegistrableDomainTwiceIsExcluded() {
        CssEligibility result = evaluate(product(offer("fr.aliexpress.com", 10), offer("aliexpress.com", 12)));
        assertThat(result.reasons()).containsExactly(CssExclusionReason.NOT_ENOUGH_MERCHANT_DOMAINS);
    }

    @Test
    void affiliationNetworkOnlyIsExcluded() {
        CssEligibility result = evaluate(product(offer("awin1.com", 10), offer("awin1.com", 12)));
        assertThat(result.reasons()).containsExactly(CssExclusionReason.AFFILIATION_NETWORK_ONLY);
    }

    @Test
    void unresolvedDomainsAreExcluded() {
        CssEligibility result = evaluate(product(offer("?a", 10), offer("?b", 12)));
        assertThat(result.reasons()).containsExactly(CssExclusionReason.UNRESOLVED_MERCHANT_DOMAIN);
    }

    @Test
    void staleOffersDoNotCount() {
        var stale = offer("boulanger.com", 120);
        stale.setTimeStamp(1L);
        assertThat(evaluate(product(offer("darty.com", 100), stale)).reasons()).containsExactly(
                CssExclusionReason.NOT_ENOUGH_MERCHANT_DOMAINS, CssExclusionReason.SINGLE_OFFER_IN_HEADLINE_CONDITION);
        assertThat(evaluate(product(stale)).reasons()).containsExactly(CssExclusionReason.NO_FRESH_OFFER);
    }

    /**
     * GOU-4562: a headline offer seen 25 h ago is fresh for the page (2 days) but not for Google, and the next offer
     * never replaces it.
     */
    @Test
    void headlineOfferSeenMoreThan24HoursAgoIsExcludedWithoutFallback() {
        long now = System.currentTimeMillis();
        AggregatedPrice headline = offer("darty.com", 100);
        headline.setTimeStamp(now - Duration.ofHours(25).toMillis());
        Product p = product(headline, offer("boulanger.com", 120));

        assertThat(service.headlineOffer(p)).isSameAs(headline);
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.STALE_HEADLINE_OFFER);

        headline.setTimeStamp(now - Duration.ofHours(23).toMillis());
        assertThat(evaluate(p).eligible()).isTrue();
    }

    @Test
    void headlineOfferWithoutMerchantLinkIsExcluded() {
        AggregatedPrice headline = offer("darty.com", 100);
        headline.setUrl(null);
        assertThat(evaluate(product(headline, offer("boulanger.com", 120))).reasons())
                .containsExactly(CssExclusionReason.UNUSABLE_HEADLINE_OFFER);
    }

    @Test
    void headlineOfferKnownOutOfStockIsExcludedWithoutFallback() {
        AggregatedPrice headline = offer("darty.com", 100);
        headline.setQuantityInStock(0);
        assertThat(evaluate(product(headline, offer("boulanger.com", 120))).reasons())
                .containsExactly(CssExclusionReason.UNUSABLE_HEADLINE_OFFER);
    }

    /** The rule of GOU-4907, on. */
    private static CssEligibility evaluateConfirmed(Product p) {
        CssProperties properties = new CssProperties();
        properties.setRequireConfirmedStock(true);
        return CssTestFixtures.eligibility(properties).evaluate(p, CssTestFixtures.vertical(),
                CssTestFixtures.resolver());
    }

    @Test
    void headlineOfferAnnouncedInStockWithoutQuantityIsEligible() {
        CssEligibility result = evaluateConfirmed(
                product(offer("darty.com", 100, InStock.INSTOCK), offer("boulanger.com", 120)));
        assertThat(result.eligible()).isTrue();
        assertThat(result.stockMeasured()).isTrue();
    }

    /** GOU-4907: off by default, the rule changes nothing and the stock still counts in the measure. */
    @ParameterizedTest
    @NullSource
    @EnumSource(value = InStock.class, names = "INSTOCK", mode = EnumSource.Mode.EXCLUDE)
    void headlineOfferNotAnnouncedInStockIsExcludedOnlyWithTheSetting(InStock stock) {
        assertThat(new CssProperties().isRequireConfirmedStock()).isFalse();
        AggregatedPrice headline = offer("darty.com", 100, stock);
        // The second offer, in stock, never replaces it
        Product p = product(headline, offer("boulanger.com", 120, InStock.INSTOCK));

        CssEligibility off = evaluate(p);
        CssEligibility on = evaluateConfirmed(p);

        assertThat(off.eligible()).isTrue();
        assertThat(on.reasons()).containsExactly(CssExclusionReason.UNCONFIRMED_HEADLINE_STOCK);
        assertThat(on.rejectedForHeadlineOffer()).isTrue();
        for (CssEligibility result : List.of(off, on)) {
            assertThat(result.stockMeasured()).isTrue();
            assertThat(result.headlineOffer()).isSameAs(headline);
        }
    }

    /** GOU-4907: the rule is about the headline offer only, the other offers of the range keep counting. */
    @Test
    void unconfirmedStockOfTheOtherOffersDoesNotMatter() {
        AggregatedPrice headline = offer("darty.com", 100, InStock.INSTOCK);
        Product p = product(headline, offer("boulanger.com", 120, InStock.UNKNOWN));

        assertThat(evaluateConfirmed(p).eligible()).isTrue();
        assertThat(service.sentOffers(p, headline)).hasSize(2);
    }

    /** GOU-4907: a known quantity of 0 keeps its own reason, whatever the setting, and is not in the measure. */
    @Test
    void knownQuantityOfZeroStaysUnusableWithTheSetting() {
        AggregatedPrice headline = offer("darty.com", 100, InStock.OUTOFSTOCK);
        headline.setQuantityInStock(0);
        Product p = product(headline, offer("boulanger.com", 120, InStock.INSTOCK));

        for (CssEligibility result : List.of(evaluate(p), evaluateConfirmed(p))) {
            assertThat(result.reasons()).containsExactly(CssExclusionReason.UNUSABLE_HEADLINE_OFFER);
            assertThat(result.stockMeasured()).isFalse();
        }
    }

    /** GOU-4907: a product another rule excludes gives every reason, but is out of the measure. */
    @Test
    void productExcludedByAnotherRuleIsNotMeasured() {
        Product p = product(offer("darty.com", 100, InStock.UNKNOWN), offer("boulanger.com", 120));
        p.setCoverImagePath(null);

        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.NO_IMAGE);
        assertThat(evaluateConfirmed(p).reasons()).containsExactlyInAnyOrder(CssExclusionReason.NO_IMAGE,
                CssExclusionReason.UNCONFIRMED_HEADLINE_STOCK);
        assertThat(evaluate(p).stockMeasured()).isFalse();
        assertThat(evaluateConfirmed(p).stockMeasured()).isFalse();
    }

    /** The rules of GOU-4949, with this limit in days (null for none) and these listed sources. */
    private static CssEligibility evaluateMerchantAndDelivery(Product p, Integer maxDays, String... merchants) {
        CssProperties properties = new CssProperties();
        properties.setHeadlineMaxShippingDays(maxDays);
        properties.setExcludedHeadlineMerchants(new LinkedHashSet<>(Arrays.asList(merchants)));
        return CssTestFixtures.eligibility(properties).evaluate(p, CssTestFixtures.vertical(),
                CssTestFixtures.resolver());
    }

    /** GOU-4949: off by default, listed with another case and spaces; the next offer never replaces the headline. */
    @ParameterizedTest
    @ValueSource(strings = { "shop-a.fr", "SHOP-A.fr", "  Shop-A.FR " })
    void headlineOfferOfAListedMerchantIsExcludedWithoutFallback(String listed) {
        AggregatedPrice headline = offer("shop-a.fr", 100);
        Product p = product(headline, offer("shop-b.fr", 120));

        CssEligibility off = evaluate(p);
        CssEligibility on = evaluateMerchantAndDelivery(p, null, "shop-z.fr", listed);

        assertThat(off.eligible()).isTrue();
        assertThat(on.reasons()).containsExactly(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT);
        assertThat(on.rejectedForHeadlineOffer()).isTrue();
        assertThat(on.merchantDomains()).containsExactly("shop-a.fr", "shop-b.fr");
        for (CssEligibility result : List.of(off, on)) {
            assertThat(result.headlineOffer()).isSameAs(headline);
            assertThat(result.deliveryMeasured()).isTrue();
            assertThat(result.stockMeasured()).isTrue();
        }
    }

    /** GOU-4949: the spaces and the case of the source itself do not matter either. */
    @Test
    void sourceNameWithSpacesAndCapitalsMatchesTheList() {
        AggregatedPrice headline = offer("shop-a.fr", 100);
        headline.setDatasourceName(" Shop-A.fr ");

        assertThat(evaluateMerchantAndDelivery(product(headline, offer("shop-b.fr", 120)), null, "shop-a.fr").reasons())
                .containsExactly(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT);
    }

    /** GOU-4949: a listed merchant below the top still makes the second merchant and the second offer. */
    @Test
    void listedMerchantThatIsNotTheHeadlineOfferChangesNothing() {
        AggregatedPrice headline = offer("shop-a.fr", 100);
        Product p = product(headline, offer("shop-b.fr", 120));

        CssEligibility on = evaluateMerchantAndDelivery(p, null, "shop-b.fr");

        assertThat(on).isEqualTo(evaluate(p));
        assertThat(on.eligible()).isTrue();
        assertThat(on.merchantDomains()).containsExactly("shop-a.fr", "shop-b.fr");
        assertThat(service.sentOffers(p, headline)).hasSize(2);
    }

    /** GOU-4949: the source name decides, even when its domain cannot be resolved (partners not loaded). */
    @Test
    void listedMerchantIsRecognisedWithoutItsDomain() {
        CssEligibility on = evaluateMerchantAndDelivery(product(offer("?portal", 100), offer("shop-b.fr", 120)), null,
                "?portal");

        assertThat(on.reasons()).containsExactlyInAnyOrder(CssExclusionReason.NOT_ENOUGH_MERCHANT_DOMAINS,
                CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT);
        assertThat(on.rejectedForHeadlineOffer()).isTrue();
        assertThat(on.deliveryMeasured()).isFalse();
    }

    /** GOU-4949: an offer without source keeps its own reason, empty entries of the list match nothing. */
    @Test
    void headlineOfferWithoutSourceStaysUnusableAndEmptyEntriesMatchNothing() {
        AggregatedPrice headline = offer("shop-a.fr", 100);
        Product p = product(headline, offer("shop-b.fr", 120));
        assertThat(evaluateMerchantAndDelivery(p, 7, "", " ", null).eligible()).isTrue();

        headline.setDatasourceName(null);
        headline.setShippingTime(40);
        CssEligibility result = evaluateMerchantAndDelivery(p, 7, "", " ", null);

        assertThat(result.reasons()).contains(CssExclusionReason.UNUSABLE_HEADLINE_OFFER).doesNotContain(
                CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT, CssExclusionReason.SLOW_HEADLINE_DELIVERY);
        assertThat(result.deliveryMeasured()).isFalse();
    }

    /** The merchant rules alone, with these accepted sources and these excluded ones. */
    private static CssEligibility evaluateAllowed(Product p, List<String> allowed, String... excluded) {
        CssProperties properties = new CssProperties();
        properties.setAllowedHeadlineMerchants(new LinkedHashSet<>(allowed));
        properties.setExcludedHeadlineMerchants(new LinkedHashSet<>(Arrays.asList(excluded)));
        return CssTestFixtures.eligibility(properties).evaluate(p, CssTestFixtures.vertical(),
                CssTestFixtures.resolver());
    }

    /** GOU-5407: a source nobody checked is refused as soon as it is the cheapest, the checked one never replaces it. */
    @Test
    void headlineOfferOfAMerchantOutOfTheAllowedOnesIsExcludedWithoutFallback() {
        AggregatedPrice headline = offer("shop-a.fr", 100);
        Product p = product(headline, offer("shop-b.fr", 120));

        CssEligibility off = evaluate(p);
        CssEligibility on = evaluateAllowed(p, List.of("shop-b.fr"));

        assertThat(off.eligible()).isTrue();
        assertThat(on.reasons()).containsExactly(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT);
        assertThat(on.rejectedForHeadlineOffer()).isTrue();
        assertThat(on.merchantDomains()).containsExactly("shop-a.fr", "shop-b.fr");
        for (CssEligibility result : List.of(off, on)) {
            assertThat(result.headlineOffer()).isSameAs(headline);
            assertThat(result.deliveryMeasured()).isTrue();
            assertThat(result.stockMeasured()).isTrue();
        }
    }

    /** GOU-5407: spaces and case matter neither in the source ("MDA Electromenager " in the index) nor in the list. */
    @ParameterizedTest
    @ValueSource(strings = { "shop-a.fr", "SHOP-A.fr", "  Shop-A.FR " })
    void headlineOfferOfAnAllowedMerchantIsKeptUnlessItIsExcludedToo(String name) {
        Product listedOtherwise = product(offer("shop-a.fr", 100), offer("shop-b.fr", 120));
        AggregatedPrice headline = offer("shop-a.fr", 100);
        headline.setDatasourceName(name);
        Product namedOtherwise = product(headline, offer("shop-b.fr", 120));

        assertThat(evaluateAllowed(listedOtherwise, List.of("shop-z.fr", name)).eligible()).isTrue();
        assertThat(evaluateAllowed(namedOtherwise, List.of("shop-a.fr")).reasons())
                .isEqualTo(evaluate(namedOtherwise).reasons())
                .doesNotContain(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT);
        assertThat(evaluateAllowed(listedOtherwise, List.of("shop-a.fr"), name).reasons())
                .containsExactly(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT);
    }

    /** GOU-5407: below the top, a source out of the list still makes the second merchant and the second offer. */
    @Test
    void merchantOutOfTheAllowedOnesThatIsNotTheHeadlineOfferChangesNothing() {
        Product p = product(offer("shop-a.fr", 100), offer("shop-b.fr", 120));

        CssEligibility on = evaluateAllowed(p, List.of("shop-a.fr"));

        assertThat(on).isEqualTo(evaluate(p));
        assertThat(on.eligible()).isTrue();
        assertThat(on.merchantDomains()).containsExactly("shop-a.fr", "shop-b.fr");
    }

    /** GOU-5407: blank entries alone are an empty list, never a list that refuses, and deletes, every product. */
    @Test
    void allowedMerchantsWithBlankEntriesOnlyAcceptEverySource() {
        Product p = product(offer("shop-a.fr", 100), offer("shop-b.fr", 120));

        assertThat(evaluateAllowed(p, List.of()).eligible()).isTrue();
        assertThat(evaluateAllowed(p, Arrays.asList("", " ", null)).eligible()).isTrue();
        assertThat(evaluateAllowed(p, Arrays.asList("", "shop-b.fr", null)).reasons())
                .containsExactly(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT);
    }

    /** GOU-4949: with a limit of 14 days, only a known delivery time above it is refused; no limit by default. */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({ ",true", "0,true", "14,true", "15,false", "60,false" })
    void headlineOfferDeliveredAfterTheLimitIsExcluded(Integer days, boolean eligible) {
        AggregatedPrice headline = delivered("shop-a.fr", 100, days);
        Product p = product(headline, delivered("shop-b.fr", 120, 1));

        CssEligibility off = evaluate(p);
        CssEligibility on = evaluateMerchantAndDelivery(p, 14);

        assertThat(off.eligible()).isTrue();
        assertThat(on.reasons()).isEqualTo(eligible ? java.util.Set.of()
                : java.util.Set.of(CssExclusionReason.SLOW_HEADLINE_DELIVERY));
        assertThat(on.rejectedForHeadlineOffer()).isEqualTo(!eligible);
        for (CssEligibility result : List.of(off, on)) {
            assertThat(result.headlineOffer()).isSameAs(headline);
            assertThat(result.deliveryMeasured()).isTrue();
            assertThat(result.stockMeasured()).isTrue();
        }
    }

    /** GOU-4949: the delivery time of the other offers does not matter. */
    @Test
    void slowDeliveryOfTheOtherOffersDoesNotMatter() {
        Product p = product(delivered("shop-a.fr", 100, 2), delivered("shop-b.fr", 120, 60));

        assertThat(evaluateMerchantAndDelivery(p, 14).eligible()).isTrue();
    }

    /**
     * GOU-4732: a lone occasion offer at the top of the page, next to several new offers, would go out with
     * {@code number_of_offers} = 1, which Google refuses. The headline offer and its bucket stay those of the page.
     */
    @Test
    void loneOccasionHeadlineOfferNextToNewOffersIsExcluded() {
        AggregatedPrice occasion = offer("backmarket.fr", 300);
        occasion.setProductState(ProductCondition.OCCASION);
        Product p = product(offer("darty.com", 500), offer("fnac.com", 520), occasion);

        assertThat(service.headlineOffer(p)).isSameAs(occasion);
        assertThat(service.sentOffers(p, occasion)).containsExactly(occasion);
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.SINGLE_OFFER_IN_HEADLINE_CONDITION);
    }

    /** GOU-4732: an out-of-stock offer or one in another currency does not make the second offer of the bucket. */
    @Test
    void offersLeftOutOfTheSentCountDoNotMakeTheSecondOffer() {
        AggregatedPrice occasion = offer("backmarket.fr", 300);
        occasion.setProductState(ProductCondition.OCCASION);
        AggregatedPrice outOfStock = offer("rakuten.fr", 310);
        outOfStock.setProductState(ProductCondition.OCCASION);
        outOfStock.setQuantityInStock(0);
        AggregatedPrice otherCurrency = offer("ebay.fr", 320);
        otherCurrency.setProductState(ProductCondition.OCCASION);
        otherCurrency.setCurrency(Currency.USD);
        Product p = product(offer("darty.com", 500), occasion, outOfStock, otherCurrency);

        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.SINGLE_OFFER_IN_HEADLINE_CONDITION);
    }

    /** GOU-4732: two occasion offers make the bucket sent to Google, whatever the new offers. */
    @Test
    void twoOffersInTheHeadlineConditionAreEligible() {
        AggregatedPrice occasion = offer("backmarket.fr", 300);
        occasion.setProductState(ProductCondition.OCCASION);
        AggregatedPrice otherOccasion = offer("rakuten.fr", 340);
        otherOccasion.setProductState(ProductCondition.OCCASION);
        Product p = product(offer("darty.com", 500), occasion, otherOccasion);

        assertThat(evaluate(p).eligible()).isTrue();
        assertThat(CssTestFixtures.mapper(new CssProperties(), java.time.Clock.systemUTC())
                .map(p, CssTestFixtures.vertical()).getAttributes().getNumberOfOffers()).isEqualTo(2);
    }

    @Test
    void missingImageIsExcluded() {
        Product p = eligible();
        p.setCoverImagePath(null);
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.NO_IMAGE);
    }

    @ParameterizedTest
    @ValueSource(strings = { CssTestFixtures.GTIN, "Produit", "  ", "12345" })
    void gtinAloneOrGenericTitleIsExcluded(String title) {
        Product p = eligible();
        p.getNames().getDisplayName().put("fr", title);
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.NO_REAL_TITLE);
    }

    @Test
    void invalidGtinIsExcluded() {
        Product p = eligible();
        p.getAttributes().getReferentielAttributes().put(org.open4goods.model.attribute.ReferentielKey.GTIN,
                "4006381333932");
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.INVALID_GTIN);
    }

    @Test
    void missingSlugIsExcluded() {
        Product p = eligible();
        p.getNames().getUrl().clear();
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.NO_CANONICAL_URL);
    }

    @Test
    void productExcludedFromTheCatalogueIsNeverSent() {
        Product p = eligible();
        p.setExcluded(true);
        CssEligibility result = evaluate(p);
        assertThat(result.eligible()).isFalse();
        assertThat(result.reasons()).containsExactly(CssExclusionReason.CATALOGUE_EXCLUDED);
    }

    @Test
    void gtinChecksum() {
        assertThat(CssEligibilityService.isValidGtin(CssTestFixtures.GTIN)).isTrue();
        assertThat(CssEligibilityService.isValidGtin("96385074")).isTrue();
        assertThat(CssEligibilityService.isValidGtin("abc")).isFalse();
        assertThat(CssEligibilityService.isValidGtin(null)).isFalse();
    }

    /** GOU-4566: the « no image » icon of the batch is not an image. */
    @Test
    void noImageIconIsExcluded() {
        Product p = eligible();
        p.setCoverImagePath("/icons/no-image.png");
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.PLACEHOLDER_IMAGE);
    }

    /** GOU-4566: a cover without resource or without dimensions cannot be checked. */
    @Test
    void coverOfUnknownDimensionsIsExcluded() {
        Product p = eligible();
        p.getResources().clear();
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.COVER_SIZE_UNKNOWN);
        p.getResources().add(CssTestFixtures.image("acme", "abc", "jpg", null, null));
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.COVER_SIZE_UNKNOWN);
    }

    /** GOU-4566: Google refuses covers under 500 × 500 px from 31/01/2027. */
    @ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({ "499,800", "800,499" })
    void coverUnder500PixelsIsExcluded(int width, int height) {
        Product p = eligible();
        p.getResources().clear();
        p.getResources().add(CssTestFixtures.image("acme", "abc", "jpg", width, height));
        assertThat(evaluate(p).reasons()).containsExactly(CssExclusionReason.COVER_TOO_SMALL);
        p.getResources().clear();
        p.getResources().add(CssTestFixtures.image("acme", "abc", "jpg", 500, 500));
        assertThat(evaluate(p).eligible()).isTrue();
    }

    /** GOU-4566: with the canonical to the master page, only the master GTIN is sent. */
    @Test
    void nonMasterDuplicateIsExcludedWhenTheMasterCanonicalIsActive() {
        VerticalConfig vertical = CssTestFixtures.vertical();
        MasterCanonicalConfig masterCanonical = new MasterCanonicalConfig();
        masterCanonical.setEnabled(true);
        vertical.setMasterCanonical(masterCanonical);
        Product p = eligible();
        ProductDuplicateGroup group = new ProductDuplicateGroup();
        group.setKey("tv|ACME|X100");
        group.setVertical("tv");
        group.setMasterId(5000000000005L);
        group.setMasterGtin("5000000000005");
        group.getMasterUrl().put("fr", "acme-x-100-5000000000005");
        group.setGtins(List.of(CssTestFixtures.GTIN, "5000000000005"));
        p.setDuplicateGroup(group);

        assertThat(service.evaluate(p, vertical, CssTestFixtures.resolver()).reasons())
                .containsExactly(CssExclusionReason.NON_MASTER_DUPLICATE);
        masterCanonical.setEnabled(false);
        assertThat(service.evaluate(p, vertical, CssTestFixtures.resolver()).eligible()).isTrue();
        masterCanonical.setEnabled(true);
        group.setMasterId(p.getId());
        group.setMasterGtin(CssTestFixtures.GTIN);
        assertThat(service.evaluate(p, vertical, CssTestFixtures.resolver()).eligible()).isTrue();
    }

    /**
     * GOU-4566: the cover is served as {@code .webp}, the other images with their extension: it is recognised by its
     * resource, never by its URL.
     */
    @Test
    void coverIsNeverAnAdditionalImage() {
        Product p = eligible();
        p.getResources().iterator().next().setMd5("same");
        var copy = CssTestFixtures.image("acme-copy", "def", "png", 800, 800);
        copy.setMd5("same");
        copy.setGroup(2);
        var other = CssTestFixtures.image("acme-side", "ghi", "jpg", 800, 800);
        other.setGroup(3);
        p.getResources().add(copy);
        p.getResources().add(other);

        assertThat(service.additionalImageUrls(p)).containsExactly("https://static.nudger.fr/images/acme-side_ghi.jpg");
    }

    /**
     * GOU-4567: an image with added text is left out of the additional images; a cover with added text is sent as it is,
     * and the product stays eligible.
     */
    @Test
    void imagesWithAddedTextAreNeverAdditionalImages() {
        Product p = eligible();
        String cover = service.imageUrl(p);
        p.getResources().iterator().next().getImageInfo().setAddedText(true);
        p.getResources().add(image("acme-clean", "c1", 2, false));
        p.getResources().add(image("acme-banner", "c2", 3, true));
        p.getResources().add(image("acme-new", "c3", 4, null));

        assertThat(service.additionalImageUrls(p)).containsExactlyInAnyOrder(
                "https://static.nudger.fr/images/acme-clean_c1.jpg", "https://static.nudger.fr/images/acme-new_c3.jpg");
        assertThat(service.imageUrl(p)).isEqualTo(cover);
        assertThat(service.evaluate(p, CssTestFixtures.vertical(), CssTestFixtures.resolver()).eligible()).isTrue();
        assertThat(service.addedText(p)).isEqualTo(new CssDryRunReport.ImageReport(1, 1, 1));
    }

    private static org.open4goods.model.resource.Resource image(String name, String cacheKey, int group, Boolean addedText) {
        var image = CssTestFixtures.image(name, cacheKey, "jpg", 800, 800);
        image.setGroup(group);
        image.getImageInfo().setAddedText(addedText);
        return image;
    }
}
