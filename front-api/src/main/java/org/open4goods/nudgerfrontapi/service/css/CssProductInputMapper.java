package org.open4goods.nudgerfrontapi.service.css;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.open4goods.model.attribute.ProductAttribute;
import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.service.AffiliationService;
import org.open4goods.nudgerfrontapi.service.ProductSeoMetaService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.google.protobuf.Timestamp;
import com.google.shopping.css.v1.Attributes;
import com.google.shopping.css.v1.Certification;
import com.google.shopping.css.v1.CssProductInput;
import com.google.shopping.css.v1.ProductDetail;
import com.google.shopping.type.Price;

/**
 * Maps a {@link Product} to a Google CSS {@link CssProductInput} (GOU-2080). Pure mapping: no client, no call to Google.
 * <p>
 * The headline offer is the one the top of the product page puts forward, with its condition
 * ({@link CssEligibilityService#headlineOffer}, GOU-4562); the price range and the offer count describe the fresh
 * offers of its condition bucket only: new, or every second-hand condition, refurbished included (GOU-4578). Its
 * link is the {@code /contrib/} link of its button on the page, made absolute, never the {@code cppLink}: Google
 * opens it to check the offer at the merchant. The mapper never sets {@code rating}, {@code reviewCount},
 * {@code minRating} or {@code maxRating}: the ImpactScore is not a review rating. The description is composed from
 * the governed attributes ({@link ProductSeoMetaService#buildFactualDescription}): Google refuses prices, promotional
 * text and the name of the site there, so the meta description of the page must never be sent (GOU-4536).
 * </p>
 */
@Service
@ConditionalOnProperty(prefix = "front.css", name = "enabled", havingValue = "true")
public class CssProductInputMapper {

    private static final String DETAILS_SECTION = "Caractéristiques";
    private static final String CERTIFICATION_NAME = "EPREL";
    private static final String CERTIFICATION_AUTHORITY = "European_Commission";

    private final CssEligibilityService eligibility;
    private final AffiliationService affiliationService;
    private final CssProperties properties;
    private final Clock clock;

    /**
     * @param eligibility        eligibility rules and shared product fields
     * @param affiliationService builds the {@code /contrib/} link of the headline offer
     * @param properties         CSS settings
     */
    @Autowired
    public CssProductInputMapper(CssEligibilityService eligibility, AffiliationService affiliationService,
            CssProperties properties) {
        this(eligibility, affiliationService, properties, Clock.systemUTC());
    }

    CssProductInputMapper(CssEligibilityService eligibility, AffiliationService affiliationService,
            CssProperties properties, Clock clock) {
        this.eligibility = eligibility;
        this.affiliationService = affiliationService;
        this.properties = properties;
        this.clock = clock;
    }

    /**
     * Maps an eligible product.
     *
     * @param product        eligible product
     * @param verticalConfig configuration of its vertical, may be null
     * @return the input to send
     * @throws IllegalArgumentException when the product has no usable offer or no canonical URL
     */
    public CssProductInput map(Product product, VerticalConfig verticalConfig) {
        AggregatedPrice headline = eligibility.headlineOffer(product);
        List<AggregatedPrice> offers = eligibility.headlineConditionOffers(product, headline);
        String canonicalUrl = eligibility.canonicalUrl(product, verticalConfig);
        String contribPath = affiliationService.offerContribPath(headline, product.gtin());
        if (offers.stream().noneMatch(o -> o == headline) || canonicalUrl == null || contribPath == null) {
            throw new IllegalArgumentException("Product " + product.gtin()
                    + " has no usable headline offer, no merchant link or no canonical URL");
        }
        String currency = headline.getCurrency().name();
        // Price range and count of the headline offer's condition bucket only, in its currency: never a second-hand
        // offer next to a new headline offer, as on the page; occasion and refurbished offers count together.
        List<AggregatedPrice> sameCurrency = offers.stream().filter(o -> o.getCurrency() == headline.getCurrency())
                .toList();
        AggregatedPrice highest = sameCurrency.getLast();

        Attributes.Builder attributes = Attributes.newBuilder()
                .setCppLink(canonicalUrl)
                .setTitle(eligibility.title(product))
                .setImageLink(eligibility.imageUrl(product))
                .addAllAdditionalImageLinks(eligibility.additionalImageUrls(product))
                .setGtin(product.gtin())
                .setLowPrice(price(sameCurrency.getFirst().getPrice(), currency))
                .setHighPrice(price(highest.getPrice(), currency))
                .setNumberOfOffers(sameCurrency.size())
                .setHeadlineOfferPrice(price(headline.getPrice(), currency))
                .setHeadlineOfferLink(trimTrailingSlash(properties.getSiteBaseUrl()) + contribPath)
                .setExpirationDate(timestamp(clock.instant().plus(properties.getExpiration())))
                .addAllIncludedDestinations(properties.getIncludedDestinations());
        if (headline.getProductState() != null) {
            attributes.setHeadlineOfferCondition(headlineOfferCondition(headline.getProductState()));
        }
        if (headline.getShippingCost() != null) {
            attributes.setHeadlineOfferShippingPrice(price(headline.getShippingCost(), currency));
        }
        String description = ProductSeoMetaService.buildFactualDescription(product, eligibility.title(product),
                verticalConfig, DomainLanguage.fr);
        if (StringUtils.hasText(description)) {
            attributes.setDescription(description);
        }
        if (StringUtils.hasText(product.brand())) {
            attributes.setBrand(product.brand());
        }
        if (StringUtils.hasText(product.model())) {
            attributes.setMpn(product.model());
        }
        String taxonomy = product.getGoogleTaxonomyId() != null ? String.valueOf(product.getGoogleTaxonomyId())
                : verticalConfig != null && verticalConfig.getGoogleTaxonomyId() != null
                        ? String.valueOf(verticalConfig.getGoogleTaxonomyId()) : null;
        if (taxonomy != null) {
            attributes.setGoogleProductCategory(taxonomy);
        }
        String productType = productType(product, verticalConfig);
        if (productType != null) {
            attributes.addProductTypes(productType);
        }
        details(product).forEach(attributes::addProductDetails);
        String registrationNumber = eprelRegistrationNumber(product.getEprelDatas());
        if (registrationNumber != null) {
            attributes.addCertifications(Certification.newBuilder().setName(CERTIFICATION_NAME)
                    .setAuthority(CERTIFICATION_AUTHORITY).setCode(registrationNumber));
        }
        return CssProductInput.newBuilder()
                .setRawProvidedId(product.gtin())
                .setContentLanguage(properties.getContentLanguage())
                .setFeedLabel(properties.getFeedLabel())
                .setAttributes(attributes)
                .build();
    }

    /**
     * Google reads the certification code as the EPREL registration number and finds the energy class itself: a class
     * sent here is an « Unknown certification code ».
     */
    private static String eprelRegistrationNumber(EprelProduct eprel) {
        String number = eprel == null ? null : eprel.getEprelRegistrationNumber();
        return number != null && number.trim().matches("\\d+") ? number.trim() : null;
    }

    private String productType(Product product, VerticalConfig verticalConfig) {
        if (verticalConfig != null && verticalConfig.getI18n() != null) {
            Map<String, ProductI18nElements> i18n = verticalConfig.getI18n();
            ProductI18nElements fr = i18n.getOrDefault("fr", i18n.get("default"));
            if (fr != null && StringUtils.hasText(fr.getVerticalHomeTitle())) {
                return fr.getVerticalHomeTitle().trim();
            }
        }
        return StringUtils.hasText(product.getVertical()) ? product.getVertical() : null;
    }

    private List<ProductDetail> details(Product product) {
        if (product.getAttributes() == null || product.getAttributes().getAll() == null) {
            return List.of();
        }
        return product.getAttributes().getAll().values().stream()
                .filter(a -> a != null && StringUtils.hasText(a.getName()) && StringUtils.hasText(a.getValue()))
                .sorted(Comparator.comparing(ProductAttribute::getName))
                .limit(properties.getMaxProductDetails())
                .map(a -> ProductDetail.newBuilder().setSectionName(DETAILS_SECTION)
                        .setAttributeName(a.getName()).setAttributeValue(a.getValue()).build())
                .toList();
    }

    /**
     * Converts an amount to micros with decimal arithmetic, never a floating point multiplication.
     */
    static Price price(double amount, String currencyCode) {
        long micros = BigDecimal.valueOf(amount).movePointRight(6).setScale(0, RoundingMode.HALF_UP).longValueExact();
        return Price.newBuilder().setAmountMicros(micros).setCurrencyCode(currencyCode).build();
    }

    private static String trimTrailingSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }

    private static Timestamp timestamp(Instant instant) {
        return Timestamp.newBuilder().setSeconds(instant.getEpochSecond()).setNanos(instant.getNano()).build();
    }

    /**
     * Google's {@code headline_offer_condition} of an offer condition: {@code new}, {@code used} or
     * {@code refurbished} (GOU-4578).
     *
     * @param condition condition of the headline offer
     * @return the value sent to Google
     */
    static String headlineOfferCondition(ProductCondition condition) {
        return switch (condition) {
            case NEW -> "new";
            case OCCASION -> "used";
            case REFURBISHED -> "refurbished";
        };
    }
}
