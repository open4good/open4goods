package org.open4goods.nudgerfrontapi.service.css;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.offer;
import static org.open4goods.nudgerfrontapi.service.css.CssTestFixtures.product;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.localization.Edition;
import org.open4goods.model.localization.Market;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.nudgerfrontapi.service.AffiliationPartnerService;
import org.open4goods.nudgerfrontapi.service.OfferFreshnessService;
import org.open4goods.services.contribution.model.ContributionVote;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import com.google.protobuf.util.JsonFormat;
import com.google.shopping.css.v1.CssProductInput;

class CssProductInputMapperTest {

    private static final Instant NOW = Instant.parse("2026-11-10T10:00:00Z");

    private final CssProductInputMapper mapper = CssTestFixtures.mapper(new CssProperties(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void mapsRequiredFields() {
        AggregatedPrice cheap = offer("darty.com", 99.99);
        cheap.setShippingCost(4.9);
        Product p = product(cheap, offer("boulanger.com", 120));
        CssProductInput input = mapper.map(p, CssTestFixtures.vertical());

        assertThat(input.getRawProvidedId()).isEqualTo(CssTestFixtures.GTIN);
        assertThat(input.getContentLanguage()).isEqualTo("fr");
        assertThat(input.getFeedLabel()).isEqualTo("FR");
        var a = input.getAttributes();
        assertThat(a.getGtin()).isEqualTo(CssTestFixtures.GTIN);
        assertThat(a.getTitle()).isEqualTo("Acme X-100");
        assertThat(a.getBrand()).isEqualTo("Acme");
        assertThat(a.getMpn()).isEqualTo("X-100");
        assertThat(a.getImageLink()).isEqualTo("https://static.nudger.fr/images/acme_abc.webp");
        assertThat(a.getProductTypesList()).containsExactly("Téléviseurs");
        assertThat(a.getIncludedDestinationsList()).containsExactly("css_organic_experiences");
        assertThat(a.getExpirationDate().getSeconds()).isEqualTo(NOW.plusSeconds(3 * 86400).getEpochSecond());
        assertThat(a.getHeadlineOfferCondition()).isEqualTo("new");
        assertThat(a.getHeadlineOfferShippingPrice().getAmountMicros()).isEqualTo(4_900_000L);
    }

    /** GOU-4578: Google distinguishes new, used and refurbished; no call to the CSS API is made. */
    @ParameterizedTest
    @CsvSource({ "NEW,new", "OCCASION,used", "REFURBISHED,refurbished" })
    void headlineOfferConditionIsTheConditionOfTheHeadlineOffer(ProductCondition condition, String expected) {
        AggregatedPrice cheapest = offer("darty.com", 90);
        cheapest.setProductState(condition);
        Product p = product(cheapest, offer("boulanger.com", 120));

        assertThat(mapper.map(p, CssTestFixtures.vertical()).getAttributes().getHeadlineOfferCondition())
                .isEqualTo(expected);
    }

    /**
     * GOU-4578: a refurbished offer is second-hand, so it can be the headline offer (the cheapest non-new one), and
     * its price range and offer count cover the whole second-hand bucket, occasion offers included.
     */
    @Test
    void aRefurbishedOfferCanBeTheHeadlineOfferAndTheRangeCoversTheWholeSecondHandBucket() {
        AggregatedPrice refurbished = offer("backmarket.fr", 250);
        refurbished.setProductState(ProductCondition.REFURBISHED);
        AggregatedPrice occasion = offer("rakuten.fr", 300);
        occasion.setProductState(ProductCondition.OCCASION);
        Product p = product(offer("darty.com", 200), refurbished, occasion);

        var a = mapper.map(p, CssTestFixtures.vertical()).getAttributes();

        assertThat(a.getHeadlineOfferCondition()).isEqualTo("refurbished");
        assertThat(a.getHeadlineOfferPrice().getAmountMicros()).isEqualTo(250_000_000L);
        assertThat(a.getLowPrice().getAmountMicros()).isEqualTo(250_000_000L);
        assertThat(a.getHighPrice().getAmountMicros()).isEqualTo(300_000_000L);
        assertThat(a.getNumberOfOffers()).isEqualTo(2);
    }

    /**
     * An offer without condition is the headline offer only through the cheapest-offer fallback: it is sent with the
     * other offers without condition and no {@code headline_offer_condition}, as before GOU-4578, never an exception.
     */
    @Test
    void aHeadlineOfferWithoutConditionIsSentWithTheOtherOffersWithoutCondition() {
        AggregatedPrice unknown = offer("darty.com", 100);
        unknown.setProductState(null);
        AggregatedPrice otherUnknown = offer("boulanger.com", 120);
        otherUnknown.setProductState(null);
        Product p = product(unknown, otherUnknown);

        var a = mapper.map(p, CssTestFixtures.vertical()).getAttributes();

        assertThat(a.hasHeadlineOfferCondition()).isFalse();
        assertThat(a.getHeadlineOfferPrice().getAmountMicros()).isEqualTo(100_000_000L);
        assertThat(a.getLowPrice().getAmountMicros()).isEqualTo(100_000_000L);
        assertThat(a.getHighPrice().getAmountMicros()).isEqualTo(120_000_000L);
        assertThat(a.getNumberOfOffers()).isEqualTo(2);
    }

    @Test
    void cppLinkIsTheCanonicalUrlAndHeadlineLinkTheContribLinkOfTheOfferButton() {
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        CssProductInput input = mapper.map(p, CssTestFixtures.vertical());
        String path = ProductCanonicalUrl.fullSlug(p, CssTestFixtures.vertical(), Edition.FR_FR);
        assertThat(path).isEqualTo("/televisions/acme-x-100-4006381333931");
        assertThat(input.getAttributes().getCppLink())
                .isEqualTo("https://nudger.fr" + path + "?utm_source=google&utm_medium=css");
        // Same expression as the button of the offer on the page (ProductMappingService#mapAggregatedPrice).
        String buttonPath = AffiliationPartnerService.CONTRIB_ENDPOINT + CssTestFixtures.affiliation()
                .encryptAffiliationLink("darty.com", "https://darty.com/p", CssTestFixtures.GTIN);
        assertThat(input.getAttributes().getHeadlineOfferLink())
                .isEqualTo("https://nudger.fr" + buttonPath)
                .startsWith("https://nudger.fr/contrib/")
                .isNotEqualTo(input.getAttributes().getCppLink());
        ContributionVote vote = CssTestFixtures.affiliation()
                .decryptAffiliationLink(buttonPath.substring(AffiliationPartnerService.CONTRIB_ENDPOINT.length()));
        assertThat(vote.getUrl()).isEqualTo("https://darty.com/p");
        assertThat(vote.getGtin()).isEqualTo(CssTestFixtures.GTIN);
    }

    /** GOU-4733: Plausible tells a visit from the CSS page apart; the canonical URL of the page stays bare. */
    @Test
    void cppLinkCarriesTheTrackingParamsOnceAndTheCanonicalUrlNone() {
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        String canonical = CssTestFixtures.eligibility().canonicalUrl(p, CssTestFixtures.vertical());
        String cppLink = mapper.map(p, CssTestFixtures.vertical()).getAttributes().getCppLink();
        assertThat(canonical).isEqualTo("https://nudger.fr/televisions/acme-x-100-4006381333931").doesNotContain("?");
        assertThat(cppLink).isEqualTo(canonical + "?utm_source=google&utm_medium=css");
        assertThat(cppLink.split("utm_source=", -1)).hasSize(2);
        assertThat(cppLink.split("utm_medium=", -1)).hasSize(2);
    }

    @Test
    void blankTrackingParamsLeaveTheCppLinkAsTheCanonicalUrl() {
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        for (String blank : new String[] { "", "  ", null }) {
            CssProperties properties = new CssProperties();
            properties.setCppLinkTrackingParams(blank);
            CssProductInput input = CssTestFixtures.mapper(properties, Clock.fixed(NOW, ZoneOffset.UTC))
                    .map(p, CssTestFixtures.vertical());
            assertThat(input.getAttributes().getCppLink())
                    .isEqualTo("https://nudger.fr/televisions/acme-x-100-4006381333931");
        }
    }

    @Test
    void trackingParamsJoinAnExistingQueryAndAreNeverAddedTwice() {
        String params = "utm_source=google&utm_medium=css";
        assertThat(CssProductInputMapper.withTrackingParams("https://nudger.fr/a", params))
                .isEqualTo("https://nudger.fr/a?" + params);
        assertThat(CssProductInputMapper.withTrackingParams("https://nudger.fr/a?x=1", params))
                .isEqualTo("https://nudger.fr/a?x=1&" + params);
        assertThat(CssProductInputMapper.withTrackingParams("https://nudger.fr/a?", "?" + params))
                .isEqualTo("https://nudger.fr/a?" + params);
        assertThat(CssProductInputMapper.withTrackingParams("https://nudger.fr/a#top", params))
                .isEqualTo("https://nudger.fr/a?" + params + "#top");
        String once = CssProductInputMapper.withTrackingParams("https://nudger.fr/a", params);
        assertThat(CssProductInputMapper.withTrackingParams(once, params)).isEqualTo(once);
        assertThat(CssProductInputMapper.withTrackingParams("https://nudger.fr/a?x=1&" + params, params))
                .isEqualTo("https://nudger.fr/a?x=1&" + params);
    }

    /** GOU-4562: the page puts the occasion forward, so Google gets it, with the occasion offers only. */
    @Test
    void headlineOfferIsTheOccasionOfferOfTheTopOfThePage() {
        AggregatedPrice newOffer = offer("darty.com", 500);
        AggregatedPrice otherNew = offer("fnac.com", 520);
        AggregatedPrice occasion = offer("backmarket.fr", 300);
        occasion.setProductState(ProductCondition.OCCASION);
        occasion.setShippingCost(9.9);
        AggregatedPrice otherOccasion = offer("rakuten.fr", 340);
        otherOccasion.setProductState(ProductCondition.OCCASION);
        // Left out of the range and the count, as in the JSON-LD of the page.
        AggregatedPrice outOfStock = offer("ebay.fr", 310);
        outOfStock.setProductState(ProductCondition.OCCASION);
        outOfStock.setQuantityInStock(0);
        Product p = product(newOffer, otherNew, occasion, otherOccasion, outOfStock);

        var a = mapper.map(p, CssTestFixtures.vertical()).getAttributes();

        assertThat(OfferFreshnessService.headlineOffer(
                new OfferFreshnessService(new OfferFreshnessProperties()).freshPrices(p, Market.FR))).isSameAs(occasion);
        assertThat(a.getHeadlineOfferPrice().getAmountMicros()).isEqualTo(300_000_000L);
        assertThat(a.getHeadlineOfferCondition()).isEqualTo("used");
        assertThat(a.getHeadlineOfferShippingPrice().getAmountMicros()).isEqualTo(9_900_000L);
        assertThat(a.getLowPrice().getAmountMicros()).isEqualTo(300_000_000L);
        assertThat(a.getHighPrice().getAmountMicros()).isEqualTo(340_000_000L);
        assertThat(a.getNumberOfOffers()).isEqualTo(2);
        assertThat(a.getHeadlineOfferLink()).isEqualTo("https://nudger.fr" + AffiliationPartnerService.CONTRIB_ENDPOINT
                + CssTestFixtures.affiliation().encryptAffiliationLink("backmarket.fr", "https://backmarket.fr/p",
                        CssTestFixtures.GTIN));
    }

    @Test
    void newHeadlineOfferIgnoresNothingButOccasions() {
        Product p = product(offer("darty.com", 500), offer("fnac.com", 520));
        var a = mapper.map(p, CssTestFixtures.vertical()).getAttributes();
        assertThat(a.getHeadlineOfferCondition()).isEqualTo("new");
        assertThat(a.getHeadlineOfferPrice().getAmountMicros()).isEqualTo(500_000_000L);
        assertThat(a.getNumberOfOffers()).isEqualTo(2);
    }

    /** GOU-4562: at equal price the headline offer, hence the fingerprint, never changes from one run to the next. */
    @Test
    void equalPricesGiveTheSameInputWhateverTheOrderOfTheOffers() throws Exception {
        String first = null;
        CssProductInput input = null;
        for (int run = 0; run < 20; run++) {
            AggregatedPrice darty = offer("darty.com", 100);
            AggregatedPrice boulanger = offer("boulanger.com", 100);
            AggregatedPrice fnac = offer("fnac.com", 100);
            fnac.setShippingCost(5.0);
            List<AggregatedPrice> offers = new ArrayList<>(List.of(darty, boulanger, fnac));
            Collections.rotate(offers, run);
            input = mapper.map(product(offers.toArray(AggregatedPrice[]::new)), CssTestFixtures.vertical());
            String json = JsonFormat.printer().print(input);
            if (first == null) {
                first = json;
            }
            assertThat(json).isEqualTo(first);
        }
        // At equal price: the known shipping cost first (an unknown one comes last), then the merchant name.
        String token = input.getAttributes().getHeadlineOfferLink()
                .substring(("https://nudger.fr" + AffiliationPartnerService.CONTRIB_ENDPOINT).length());
        assertThat(CssTestFixtures.affiliation().decryptAffiliationLink(token).getDatasourceName())
                .isEqualTo("fnac.com");
    }

    @Test
    void pricesAreTheFreshPricesOfTheDisplayedProduct() {
        var stale = offer("cheap-but-stale.com", 1);
        stale.setTimeStamp(1L);
        Product p = product(offer("darty.com", 100.1), offer("boulanger.com", 120), stale);
        var displayed = new OfferFreshnessService(new OfferFreshnessProperties()).freshPrices(p, Market.FR);

        var a = mapper.map(p, CssTestFixtures.vertical()).getAttributes();
        assertThat(a.getLowPrice().getAmountMicros())
                .isEqualTo(Math.round(displayed.getMinPrice().getPrice() * 1_000_000));
        assertThat(a.getLowPrice().getAmountMicros()).isEqualTo(100_100_000L);
        assertThat(a.getHighPrice().getAmountMicros()).isEqualTo(120_000_000L);
        assertThat(a.getLowPrice().getCurrencyCode()).isEqualTo("EUR");
        assertThat(a.getNumberOfOffers()).isEqualTo(displayed.getOffers().size()).isEqualTo(2);
        assertThat(a.getHeadlineOfferPrice()).isEqualTo(a.getLowPrice());
    }

    @Test
    void neverSetsRatings() throws Exception {
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        CssProductInput input = mapper.map(p, CssTestFixtures.vertical());
        var a = input.getAttributes();
        assertThat(a.getRating()).isZero();
        assertThat(a.getReviewCount()).isZero();
        assertThat(a.getMinRating()).isZero();
        assertThat(a.getMaxRating()).isZero();
        String json = JsonFormat.printer().omittingInsignificantWhitespace().print(input);
        assertThat(json).doesNotContain("rating", "Rating", "reviewCount").doesNotContain("\n");
    }

    @Test
    void certificationCodeIsTheEprelRegistrationNumber() {
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        EprelProduct eprel = new EprelProduct();
        eprel.setEnergyClass("E");
        eprel.setEprelRegistrationNumber(" 1234567 ");
        p.setEprelDatas(eprel);
        var a = mapper.map(p, CssTestFixtures.vertical()).getAttributes();
        assertThat(a.getCertificationsList()).singleElement().satisfies(c -> {
            assertThat(c.getAuthority()).isEqualTo("European_Commission");
            assertThat(c.getName()).isEqualTo("EPREL");
            assertThat(c.getCode()).isEqualTo("1234567");
        });
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = { "", "E", "EPREL-12" })
    void noCertificationWithoutAnEprelRegistrationNumber(String number) {
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        EprelProduct eprel = new EprelProduct();
        eprel.setEnergyClass("E");
        eprel.setEprelRegistrationNumber(number);
        p.setEprelDatas(eprel);
        assertThat(mapper.map(p, CssTestFixtures.vertical()).getAttributes().getCertificationsList()).isEmpty();
    }

    @Test
    void descriptionIsComposedAndIgnoresTheStoredMetaDescription() {
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        p.getNames().getMetaDescription().put("fr", "Dès 100 €. Comparez les offres sur Nudger.");
        var a = mapper.map(p, CssTestFixtures.vertical()).getAttributes();
        assertThat(a.getDescription()).isEqualTo("Acme X-100.");
    }

    @Test
    void priceUsesDecimalMicros() {
        assertThat(CssProductInputMapper.price(0.1 + 0.2, "EUR").getAmountMicros()).isEqualTo(300_000L);
        assertThat(CssProductInputMapper.price(19.99, "EUR").getAmountMicros()).isEqualTo(19_990_000L);
    }

    /**
     * GOU-4566: the product details of the shipped tv vertical are its governed attributes under their French label,
     * never a raw attribute (crossed price, stock indicator, URL).
     */
    @Test
    void productDetailsAreTheGovernedAttributesOfTheVerticalOnly() {
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver());
        VerticalConfig tv = verticals.getConfigById("tv");
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        raw(p, "CROSSED PRICE", "655.99 EUR");
        raw(p, "STOCK INDICATOR", "1");
        raw(p, "STORE_PRICE", "599");
        raw(p, "LIEN", "https://merchant.example/tv");
        raw(p, "ABC_CODE_42", "X");
        Set<String> governed = new java.util.LinkedHashSet<>();
        for (List<String> keys : List.of(tv.getPopularAttributes(), tv.getTechnicalFilters(), tv.getEcoFilters())) {
            if (keys != null) {
                governed.addAll(keys);
            }
        }
        tv.getAttributesConfig().getConfigs().forEach(config -> {
            boolean labelled = config.getValues() != null && !config.getValues().isEmpty();
            IndexedAttribute attribute = new IndexedAttribute(config.getKey(),
                    labelled ? config.getValues().keySet().iterator().next() : "12");
            attribute.setNumericValue(labelled ? null : 12.0);
            p.getAttributes().getIndexed().put(config.getKey(), attribute);
        });
        Set<String> labels = tv.getAttributesConfig().getConfigs().stream()
                .filter(config -> governed.contains(config.getKey()) && config.getName() != null
                        && config.getName().get("fr") != null)
                .map(config -> config.getName().get("fr").replaceAll("\\s*\\([^)]*\\)", "").trim())
                .collect(Collectors.toSet());

        var details = mapper.map(p, tv).getAttributes().getProductDetailsList();

        assertThat(details).isNotEmpty().allSatisfy(d -> {
            assertThat(d.getSectionName()).isEqualTo("Caractéristiques");
            assertThat(labels).contains(d.getAttributeName());
            assertThat(d.getAttributeValue()).doesNotContain("http", "EUR", "€");
        });
        assertThat(details).extracting(d -> d.getAttributeName())
                .doesNotContain("CROSSED PRICE", "STOCK INDICATOR", "STORE_PRICE", "LIEN", "ABC_CODE_42");
    }

    private static void raw(Product p, String name, String value) {
        ProductAttribute attribute = new ProductAttribute();
        attribute.setName(name);
        attribute.setValue(value);
        p.getAttributes().getAll().put(name, attribute);
    }

    /** GOU-4566: an {@code mpn} is sent only when it is plausible. */
    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "X-100, Acme, X-100",
            "SAMSUNG SM-A175F/DSB, SAMSUNG, SM-A175F/DSB",
            "E62LB200S 911572124, Electrolux, E62LB200S",
            "4006381333931, Acme, null",
            "REF-4006381333931, Acme, null",
            "3700000000002, Acme, null",
            "406962_AABWP44299_6_MANOFR, Acme, null",
            // GOU-4753: no longer the range code EU01 shared by six Cecotec wine coolers
            "EU01_109604, CECOTEC, null",
            "Thomson Smart TV 32HG2S15W, Thomson, null",
            "BRAVIA, Sony, null",
            "AB12-CD34-EF56-GH78-IJ90-KL12-MN34-OP56-Q, Acme, null",
            "null, Acme, null" })
    void mpnIsSentOnlyWhenPlausible(String model, String brand, String expected) {
        assertThat(CssProductInputMapper.plausibleMpn(model, brand, CssTestFixtures.GTIN)).isEqualTo(expected);
    }

    @Test
    void implausibleMpnIsNotSent() {
        Product p = product(offer("darty.com", 100), offer("boulanger.com", 120));
        p.getAttributes().getReferentielAttributes().put(org.open4goods.model.attribute.ReferentielKey.MODEL,
                "406962_AABWP44299_6_MANOFR");
        assertThat(mapper.map(p, CssTestFixtures.vertical()).getAttributes().hasMpn()).isFalse();
    }
}
