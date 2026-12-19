package org.open4goods.nudgerfrontapi.service.css;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import org.open4goods.model.eprel.EprelProduct;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductDuplicateGroup;
import org.open4goods.model.product.ProductDuplicateGroups;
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
 * <p>
 * The title is the product type and the label of the page title, without capitals of emphasis
 * ({@link ProductSeoMetaService#channelTitle}). The product details are the governed attributes of the vertical under
 * their label ({@link ProductSeoMetaService#governedAttributeFacts}), never a raw attribute: no price, no promotion, no
 * stock, no URL. The {@code mpn} is sent only when it is plausible ({@link #plausibleMpn}). The {@code item_group_id}
 * is sent only where the duplicate groups of the batch are true variants ({@link #itemGroupId}, GOU-4566).
 * </p>
 */
@Service
@ConditionalOnProperty(prefix = "front.css", name = "enabled", havingValue = "true")
public class CssProductInputMapper {

    private static final String DETAILS_SECTION = "Caractéristiques";
    private static final String CERTIFICATION_NAME = "EPREL";
    private static final String CERTIFICATION_AUTHORITY = "European_Commission";

    /** Longest {@code item_group_id} Google accepts. */
    static final int MAX_ITEM_GROUP_ID_LENGTH = 50;
    /** Longest {@code mpn} sent: a longer one is a sentence or a concatenation. */
    static final int MAX_MPN_LENGTH = 40;
    /** A feed reference: an underscore followed by digits ({@code 406962_AABWP44299_6_MANOFR}). */
    private static final Pattern FEED_REFERENCE = Pattern.compile("_\\d");
    /** A GTIN-like number. */
    private static final Pattern GTIN_LIKE = Pattern.compile("\\d{8,14}");
    /** A word without digit: in an {@code mpn} of several words, the sign of a sentence. */
    private static final Pattern PLAIN_WORD = Pattern.compile("[^\\d]+");

    private final CssEligibilityService eligibility;
    private final ProductSeoMetaService seoMetaService;
    private final AffiliationService affiliationService;
    private final CssProperties properties;
    private final Clock clock;

    /**
     * @param eligibility        eligibility rules and shared product fields
     * @param seoMetaService     title and governed attributes, as the product page builds them
     * @param affiliationService builds the {@code /contrib/} link of the headline offer
     * @param properties         CSS settings
     */
    @Autowired
    public CssProductInputMapper(CssEligibilityService eligibility, ProductSeoMetaService seoMetaService,
            AffiliationService affiliationService, CssProperties properties) {
        this(eligibility, seoMetaService, affiliationService, properties, Clock.systemUTC());
    }

    CssProductInputMapper(CssEligibilityService eligibility, ProductSeoMetaService seoMetaService,
            AffiliationService affiliationService, CssProperties properties, Clock clock) {
        this.eligibility = eligibility;
        this.seoMetaService = seoMetaService;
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
        String name = eligibility.title(product);
        String title = seoMetaService.channelTitle(product, name, verticalConfig, DomainLanguage.fr);

        Attributes.Builder attributes = Attributes.newBuilder()
                .setCppLink(canonicalUrl)
                .setTitle(StringUtils.hasText(title) ? title : name)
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
        String description = ProductSeoMetaService.buildFactualDescription(product,
                StringUtils.hasText(title) ? title : name, verticalConfig, DomainLanguage.fr);
        if (StringUtils.hasText(description)) {
            attributes.setDescription(description);
        }
        if (StringUtils.hasText(product.brand())) {
            attributes.setBrand(product.brand());
        }
        String mpn = plausibleMpn(product.model(), product.brand(), product.gtin());
        if (mpn != null) {
            attributes.setMpn(mpn);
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
        String itemGroupId = itemGroupId(product, verticalConfig);
        if (itemGroupId != null) {
            attributes.setItemGroupId(itemGroupId);
        }
        details(product, verticalConfig).forEach(attributes::addProductDetails);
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

    /**
     * Governed attributes of the vertical under their French label, in the order of the vertical: the facts of the
     * description, never a raw attribute.
     */
    private List<ProductDetail> details(Product product, VerticalConfig verticalConfig) {
        return ProductSeoMetaService.governedAttributeFacts(product, verticalConfig, DomainLanguage.fr).stream()
                .limit(properties.getMaxProductDetails())
                .map(fact -> ProductDetail.newBuilder().setSectionName(DETAILS_SECTION)
                        .setAttributeName(fact.name()).setAttributeValue(fact.value()).build())
                .toList();
    }

    /**
     * Shared identifier of the variants of a model (a smartphone in 128 and 256 Go), required by Google in France. The
     * batch groups the pages of a vertical by brand and base model ({@link ProductDuplicateGroups}); only in the
     * verticals kept out of the canonical to the master page ({@link ProductDuplicateGroups#EXCLUDED_VERTICALS}) are
     * these groups true variants (capacity, colour). Elsewhere a group is one product under several GTINs, never
     * variants: nothing is sent.
     *
     * @param product        product to read
     * @param verticalConfig its vertical, may be null
     * @return the group key without its vertical ({@code SAMSUNG-SMA175F}), or null outside a group of variants
     */
    static String itemGroupId(Product product, VerticalConfig verticalConfig) {
        if (verticalConfig == null || ProductDuplicateGroups.isConcerned(verticalConfig)) {
            return null;
        }
        // Not activeGroup(): a group of variants needs no master page
        ProductDuplicateGroup group = product.getDuplicateGroup();
        if (group == null || !StringUtils.hasText(group.getKey()) || group.getGtins() == null
                || group.getGtins().size() < 2 || !verticalConfig.getId().equals(group.getVertical())
                || !verticalConfig.getId().equals(product.getVertical())) {
            return null;
        }
        String key = group.getKey();
        String prefix = verticalConfig.getId() + "|";
        String id = (key.startsWith(prefix) ? key.substring(prefix.length()) : key).replace('|', '-');
        return StringUtils.hasText(id) && id.length() <= MAX_ITEM_GROUP_ID_LENGTH ? id : null;
    }

    /**
     * Manufacturer part number to send, only when it is plausible: Google asks for an {@code mpn} only when it is sure.
     * The model is cleaned of its trailing manufacturer reference and of its leading brand; it is then refused when it
     * equals or holds the GTIN, looks like a GTIN, is longer than {@value #MAX_MPN_LENGTH} characters, holds a feed
     * reference ({@code _} followed by digits), has no digit, or is a sentence: several words, one of them without
     * digit ({@code Thomson Smart TV 32HG2S15W}).
     *
     * @param model raw model of the product
     * @param brand brand of the product, may be null
     * @param gtin  GTIN of the product
     * @return the {@code mpn}, or null when none is plausible
     */
    static String plausibleMpn(String model, String brand, String gtin) {
        String mpn = ProductSeoMetaService.cleanModel(model);
        if (!StringUtils.hasText(mpn)) {
            return null;
        }
        mpn = mpn.trim().replaceAll("\\s+", " ");
        if (StringUtils.hasText(brand)
                && mpn.toLowerCase(Locale.ROOT).startsWith(brand.trim().toLowerCase(Locale.ROOT) + " ")) {
            mpn = mpn.substring(brand.trim().length()).trim();
        }
        if (mpn.isEmpty() || mpn.length() > MAX_MPN_LENGTH || GTIN_LIKE.matcher(mpn).matches()
                || StringUtils.hasText(gtin) && mpn.contains(gtin.trim()) || FEED_REFERENCE.matcher(mpn).find()
                || mpn.chars().noneMatch(Character::isDigit)) {
            return null;
        }
        String[] words = mpn.split(" ");
        if (words.length > 1) {
            for (String word : words) {
                if (PLAIN_WORD.matcher(word).matches()) {
                    return null;
                }
            }
        }
        return mpn;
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
