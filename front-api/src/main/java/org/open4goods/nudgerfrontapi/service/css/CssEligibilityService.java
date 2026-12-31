package org.open4goods.nudgerfrontapi.service.css;

import java.time.Clock;
import java.util.EnumSet;
import java.util.Objects;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Stream;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCanonicalUrl;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.resource.ImageInfo;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.config.properties.CssProperties;
import org.open4goods.nudgerfrontapi.dto.product.ProductDuplicateGroupDto;
import org.open4goods.nudgerfrontapi.service.MerchantDomainsService.MerchantDomain;
import org.open4goods.nudgerfrontapi.service.OfferFreshnessService;
import org.open4goods.nudgerfrontapi.service.ProductDuplicateGroupService;
import org.open4goods.nudgerfrontapi.service.SameProductViewService;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Tells whether a product can be sent to the Google CSS API, with one exclusion reason per failed rule (GOU-2080).
 * <p>
 * A product needs at least {@code front.css.min-merchant-domains} distinct merchant domains with a fresh offer
 * (offers of the market {@code front.css.market} read through {@link OfferFreshnessService}, domains resolved by
 * {@link org.open4goods.nudgerfrontapi.service.MerchantDomainsService#domainResolver()}, so the registrable domain
 * and the affiliation networks exclusion are the rules of the merchant domains count), an image, a real title, a
 * valid GTIN and a canonical URL. Its headline offer, the one the top of the product page puts forward, must have a
 * merchant link, have been seen less than {@code front.css.headline-max-age} ago (GOU-4562) and, with
 * {@code front.css.require-confirmed-stock}, be announced in stock (GOU-4907). When the settings ask for it, its
 * source must not be in {@code front.css.excluded-headline-merchants}, must be in
 * {@code front.css.allowed-headline-merchants} (GOU-5407), and its delivery time must not exceed
 * {@code front.css.headline-max-shipping-days} (GOU-4949). Its condition
 * bucket must hold at least {@value #MIN_SENT_OFFERS} offers in its currency ({@link #sentOffers}, GOU-4732). A product excluded from the catalogue is never sent (GOU-4536): its vertical is
 * not proven, so Google would receive a projector as a television.
 * </p>
 * <p>
 * The cover must be a real image of known dimensions, at least {@value #MIN_COVER_SIDE} px on each side, never the
 * « no image » icon. A page whose canonical points to its master page ({@link ProductDuplicateGroupService}, the rule
 * of the page) is not sent: its master GTIN is (GOU-4566). Neither is an exact duplicate of a smartphone line that is
 * not its variant head ({@code variants.google} of the YAML): its head is sent with its offers (GOU-5765, GOU-5783).
 * </p>
 */
@Service
@ConditionalOnProperty(prefix = "front.css", name = "enabled", havingValue = "true")
public class CssEligibilityService {

    private static final Edition LANGUAGE = Edition.FR_FR;
    private static final String IMAGES_PATH = "/images/";
    private static final String ICONS_PATH = "/icons/";

    /** Smallest side of a cover, in pixels: Google refuses smaller images from 31/01/2027. */
    static final int MIN_COVER_SIDE = 500;

    /** Smallest {@code number_of_offers}: Google refuses 1 ({@code integer_out_of_range}, GOU-4732). */
    static final int MIN_SENT_OFFERS = 2;

    private final OfferFreshnessService offerFreshnessService;
    private final ProductDuplicateGroupService duplicateGroupService;
    private final SameProductViewService sameProductViewService;
    private final CssDuplicateOffers duplicateOffers;
    private final CssProperties properties;
    private final ApiProperties apiProperties;
    private final Clock clock;

    /**
     * @param offerFreshnessService  single freshness filter of the offers
     * @param duplicateGroupService  duplicate group of a page and its master page, as the page exposes it
     * @param sameProductViewService verticals whose pages show the offers of their twins
     * @param duplicateOffers        offers of the exact duplicates of a smartphone head (GOU-5783)
     * @param properties             CSS settings
     * @param apiProperties          resource root of the images
     */
    @Autowired
    public CssEligibilityService(OfferFreshnessService offerFreshnessService,
            ProductDuplicateGroupService duplicateGroupService, SameProductViewService sameProductViewService,
            CssDuplicateOffers duplicateOffers, CssProperties properties, ApiProperties apiProperties) {
        this(offerFreshnessService, duplicateGroupService, sameProductViewService, duplicateOffers, properties,
                apiProperties, Clock.systemUTC());
    }

    /** Without the offers of the exact duplicates ({@link CssDuplicateOffers#NONE}). */
    public CssEligibilityService(OfferFreshnessService offerFreshnessService,
            ProductDuplicateGroupService duplicateGroupService, SameProductViewService sameProductViewService,
            CssProperties properties, ApiProperties apiProperties) {
        this(offerFreshnessService, duplicateGroupService, sameProductViewService, CssDuplicateOffers.NONE,
                properties, apiProperties, Clock.systemUTC());
    }

    CssEligibilityService(OfferFreshnessService offerFreshnessService,
            ProductDuplicateGroupService duplicateGroupService, SameProductViewService sameProductViewService,
            CssDuplicateOffers duplicateOffers, CssProperties properties, ApiProperties apiProperties,
            Clock clock) {
        this.offerFreshnessService = offerFreshnessService;
        this.duplicateGroupService = duplicateGroupService;
        this.sameProductViewService = sameProductViewService;
        this.duplicateOffers = duplicateOffers;
        this.properties = properties;
        this.apiProperties = apiProperties;
        this.clock = clock;
    }

    /**
     * Evaluates every rule. The head of exact duplicates of a smartphone line first receives their offers, in memory
     * ({@link CssDuplicateOffers#join}): its rules, then {@link CssProductInputMapper}, read them.
     *
     * @param product        product to evaluate
     * @param verticalConfig configuration of its vertical, may be null
     * @param resolver       datasource to merchant domain resolver of the run
     * @return the failed rules and the merchant domains found
     */
    public CssEligibility evaluate(Product product, VerticalConfig verticalConfig,
            Function<String, MerchantDomain> resolver) {
        duplicateOffers.join(product, verticalConfig);
        Set<CssExclusionReason> reasons = EnumSet.noneOf(CssExclusionReason.class);
        Set<String> domains = new TreeSet<>();
        merchantReason(product, resolver, domains, reasons);
        AggregatedPrice headline = headlineReason(product, reasons);
        coverReason(product, reasons);
        if (title(product) == null) {
            reasons.add(CssExclusionReason.NO_REAL_TITLE);
        }
        if (!isValidGtin(product.gtin())) {
            reasons.add(CssExclusionReason.INVALID_GTIN);
        }
        if (canonicalPath(product, verticalConfig) == null) {
            reasons.add(CssExclusionReason.NO_CANONICAL_URL);
        }
        if (product.isExcluded()) {
            reasons.add(CssExclusionReason.CATALOGUE_EXCLUDED);
        }
        if (VariantLines.variantHead(product, verticalConfig, null) != null) {
            reasons.add(CssExclusionReason.NOT_VARIANT_HEAD);
        }
        ProductDuplicateGroupDto group = duplicateGroupService.masterDuplicate(product, verticalConfig, LANGUAGE);
        if (group != null && !group.master()) {
            reasons.add(CssExclusionReason.NON_MASTER_DUPLICATE);
        }
        return new CssEligibility(reasons, domains, headline);
    }

    /**
     * One reason at most for the cover: missing, the « no image » icon, of unknown dimensions or too small.
     */
    private static void coverReason(Product product, Set<CssExclusionReason> reasons) {
        String cover = product.getCoverImagePath();
        if (!StringUtils.hasText(cover)) {
            reasons.add(CssExclusionReason.NO_IMAGE);
            return;
        }
        if (cover.startsWith(ICONS_PATH)) {
            reasons.add(CssExclusionReason.PLACEHOLDER_IMAGE);
            return;
        }
        Resource resource = coverResource(product);
        ImageInfo info = resource == null ? null : resource.getImageInfo();
        if (info == null || info.getWidth() == null || info.getHeight() == null) {
            reasons.add(CssExclusionReason.COVER_SIZE_UNKNOWN);
        } else if (info.getWidth() < MIN_COVER_SIDE || info.getHeight() < MIN_COVER_SIDE) {
            reasons.add(CssExclusionReason.COVER_TOO_SMALL);
        }
    }

    /**
     * Resource of the cover: the image whose path ({@link Resource#path()}, a {@code .webp} whatever the extension of
     * the source) is the cover path the batch stored.
     *
     * @param product product to read
     * @return the resource, or null when no image has the cover path
     */
    static Resource coverResource(Product product) {
        String cover = product.getCoverImagePath();
        if (!StringUtils.hasText(cover) || product.getResources() == null) {
            return null;
        }
        return product.getResources().stream()
                .filter(r -> r != null && r.getResourceType() == ResourceType.IMAGE
                        && StringUtils.hasText(r.getFileName()) && StringUtils.hasText(r.getCacheKey()))
                .filter(r -> cover.equals(r.path()))
                .findFirst()
                .orElse(null);
    }

    /**
     * Fresh offers usable for a price: with a price and a currency.
     *
     * @param product product to read
     * @return the offers served by the product page ({@link OfferFreshnessService}), without price-less ones
     */
    public List<AggregatedPrice> usableOffers(Product product) {
        AggregatedPrices fresh = freshPrices(product);
        if (fresh == null) {
            return List.of();
        }
        return fresh.getOffers().stream()
                .filter(CssEligibilityService::isUsable)
                .toList();
    }

    /**
     * Fresh offers of the page, with those of its twins in a vertical whose joined view is on (GOU-5504), or when it is
     * the head of exact duplicates of a smartphone line (GOU-5783).
     */
    private AggregatedPrices freshPrices(Product product) {
        return offerFreshnessService.freshPrices(product, properties.getMarket(),
                sameProductViewService.isEnabled(product.getVertical()) || duplicateOffers.carriesDuplicates(product));
    }

    /**
     * Headline offer of a product: the offer the top of the product page puts forward
     * ({@link OfferFreshnessService#headlineOffer}, GOU-4562). Never replaced by another offer.
     *
     * @param product product to read
     * @return the headline offer, or null without fresh offer
     */
    public AggregatedPrice headlineOffer(Product product) {
        return OfferFreshnessService.headlineOffer(freshPrices(product));
    }

    /**
     * Usable fresh offers of the headline offer's condition bucket, which give the price range and the offer count
     * (GOU-4562): new, or every second-hand condition, refurbished included (GOU-4578).
     *
     * @param product  product to read
     * @param headline its headline offer ({@link #headlineOffer(Product)})
     * @return the usable offers of the same bucket not known to be out of stock, cheapest first: the offers the
     *         JSON-LD price range of the page summarises
     */
    public List<AggregatedPrice> headlineConditionOffers(Product product, AggregatedPrice headline) {
        return OfferFreshnessService.headlineConditionOffers(freshPrices(product), headline)
                .stream()
                .filter(CssEligibilityService::isUsable)
                .filter(offer -> !isOutOfStock(offer))
                .toList();
    }

    /**
     * Offers sent to Google: those of the headline offer's condition bucket ({@link #headlineConditionOffers}) in the
     * currency of the headline offer. They give {@code lowPrice}, {@code highPrice} and {@code numberOfOffers}
     * ({@link CssProductInputMapper}) and the {@link CssExclusionReason#SINGLE_OFFER_IN_HEADLINE_CONDITION} rule, so
     * both always count the same offers (GOU-4732).
     *
     * @param product  product to read
     * @param headline its headline offer ({@link #headlineOffer(Product)}), with a currency
     * @return the offers of the bucket in the headline currency, cheapest first
     */
    public List<AggregatedPrice> sentOffers(Product product, AggregatedPrice headline) {
        return headlineConditionOffers(product, headline).stream()
                .filter(offer -> offer.getCurrency() == headline.getCurrency())
                .toList();
    }

    /**
     * Tells whether the headline offer can be sent: a price, a currency, a merchant and a URL (its {@code /contrib/}
     * link), not known to be out of stock, seen less than {@code front.css.headline-max-age} ago, announced in stock when
     * {@code front.css.require-confirmed-stock} asks for it (GOU-4907), from a source and with a delivery time the
     * settings accept (GOU-4949), with at least {@value #MIN_SENT_OFFERS} {@link #sentOffers} (GOU-4732). Checked only when the product has a usable offer:
     * otherwise {@link CssExclusionReason#NO_FRESH_OFFER} says it.
     *
     * @return the headline offer, null without usable offer
     */
    private AggregatedPrice headlineReason(Product product, Set<CssExclusionReason> reasons) {
        if (usableOffers(product).isEmpty()) {
            return null;
        }
        AggregatedPrice headline = headlineOffer(product);
        if (headline == null || !isUsable(headline) || !StringUtils.hasText(headline.getDatasourceName())
                || !StringUtils.hasText(headline.getUrl()) || isOutOfStock(headline)) {
            reasons.add(CssExclusionReason.UNUSABLE_HEADLINE_OFFER);
            return headline;
        }
        if (headline.getTimeStamp() == null
                || headline.getTimeStamp() < clock.millis() - properties.getHeadlineMaxAge().toMillis()) {
            reasons.add(CssExclusionReason.STALE_HEADLINE_OFFER);
        }
        if (properties.isRequireConfirmedStock() && headline.getStockStatus() != InStock.INSTOCK) {
            reasons.add(CssExclusionReason.UNCONFIRMED_HEADLINE_STOCK);
        }
        if (isRefusedMerchant(headline.getDatasourceName())) {
            reasons.add(CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT);
        }
        Integer maxShippingDays = properties.getHeadlineMaxShippingDays();
        if (maxShippingDays != null && headline.getShippingTime() != null
                && headline.getShippingTime() > maxShippingDays) {
            reasons.add(CssExclusionReason.SLOW_HEADLINE_DELIVERY);
        }
        if (sentOffers(product, headline).size() < MIN_SENT_OFFERS) {
            reasons.add(CssExclusionReason.SINGLE_OFFER_IN_HEADLINE_CONDITION);
        }
        return headline;
    }

    /** Listed as excluded, or missing from the allowed sources when there are some: the exclusion wins (GOU-5407). */
    private boolean isRefusedMerchant(String datasourceName) {
        Set<String> allowed = properties.getAllowedHeadlineMerchants();
        return isListed(properties.getExcludedHeadlineMerchants(), datasourceName)
                || allowed.stream().anyMatch(StringUtils::hasText) && !isListed(allowed, datasourceName);
    }

    private static boolean isListed(Set<String> merchants, String datasourceName) {
        String name = datasourceName.trim();
        return merchants.stream().anyMatch(m -> m != null && m.trim().equalsIgnoreCase(name));
    }

    private static boolean isOutOfStock(AggregatedPrice offer) {
        return offer.getQuantityInStock() != null && offer.getQuantityInStock() <= 0;
    }

    private static boolean isUsable(AggregatedPrice offer) {
        return offer.getPrice() != null && offer.getPrice() > 0 && offer.getCurrency() != null;
    }

    private void merchantReason(Product product, Function<String, MerchantDomain> resolver, Set<String> domains,
            Set<CssExclusionReason> reasons) {
        List<AggregatedPrice> offers = usableOffers(product);
        if (offers.isEmpty()) {
            reasons.add(CssExclusionReason.NO_FRESH_OFFER);
            return;
        }
        int networks = 0;
        int unresolved = 0;
        for (AggregatedPrice offer : offers) {
            MerchantDomain merchant = resolver.apply(offer.getDatasourceName());
            if (merchant.domain() == null) {
                unresolved++;
            } else if (merchant.network()) {
                networks++;
            } else {
                domains.add(merchant.domain());
            }
        }
        if (domains.size() >= Math.max(1, properties.getMinMerchantDomains())) {
            return;
        }
        if (domains.isEmpty() && networks > 0) {
            reasons.add(CssExclusionReason.AFFILIATION_NETWORK_ONLY);
        } else if (domains.isEmpty() && unresolved > 0) {
            reasons.add(CssExclusionReason.UNRESOLVED_MERCHANT_DOMAIN);
        } else {
            reasons.add(CssExclusionReason.NOT_ENOUGH_MERCHANT_DOMAINS);
        }
    }

    /**
     * @param product product to read
     * @return the display title in French, or null when it is missing, the GTIN alone or a generic title
     */
    public String title(Product product) {
        if (product.getNames() == null) {
            return null;
        }
        for (java.util.Map<String, String> candidates : List.of(product.getNames().getDisplayName(),
                product.getNames().getCardName(), product.getNames().getPageTitle(),
                product.getNames().getSeoName())) {
            String value = localise(candidates);
            if (StringUtils.hasText(value)) {
                return isRealTitle(value, product.gtin()) ? value.trim() : null;
            }
        }
        return null;
    }

    private boolean isRealTitle(String title, String gtin) {
        String trimmed = title.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        if (trimmed.matches("\\d+") || trimmed.equals(gtin)) {
            return false;
        }
        return properties.getGenericTitles().stream().noneMatch(g -> g != null && g.trim().toLowerCase(Locale.ROOT).equals(lower));
    }

    private static String localise(java.util.Map<String, String> values) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        for (String key : LANGUAGE.keys()) {
            String value = values.get(key);
            if (StringUtils.hasText(value)) {
                return value;
            }
        }
        return null;
    }

    /**
     * @param product product to read
     * @return the absolute URL of the cover image, or null when the product has none
     */
    public String imageUrl(Product product) {
        String cover = product.getCoverImagePath();
        if (!StringUtils.hasText(cover)) {
            return null;
        }
        return absolute(cover);
    }

    /**
     * @param product product to read
     * @return the absolute URLs of the other processed images, without the cover: compared on the resource (cache key
     *         or content), never on the URL, since the cover is served as {@code .webp} and the others with their
     *         extension (GOU-4566), and without the images that carry added text (GOU-4567); an image not analysed yet
     *         is kept
     */
    public List<String> additionalImageUrls(Product product) {
        String root = apiProperties.getResourceRootPath();
        return otherImages(product)
                .filter(r -> !hasAddedText(r))
                .map(r -> root + IMAGES_PATH + r.getFileName() + "_" + r.getCacheKey() + "." + r.getExtension())
                .distinct()
                .limit(10)
                .toList();
    }

    /**
     * Counts what the added text flag of the images (GOU-4567) does to a product: its cover is sent as it is even when
     * flagged, its other flagged images are left out of {@link #additionalImageUrls(Product)}.
     *
     * @param product product to read
     * @return the counts of this product
     */
    public CssDryRunReport.ImageReport addedText(Product product) {
        List<Resource> others = otherImages(product).toList();
        Resource cover = coverResource(product);
        long notAnalysed = Stream.concat(Stream.ofNullable(cover), others.stream())
                .filter(r -> r.getImageInfo() == null || r.getImageInfo().getAddedText() == null)
                .count();
        return new CssDryRunReport.ImageReport(cover != null && hasAddedText(cover) ? 1 : 0,
                others.stream().filter(CssEligibilityService::hasAddedText).count(), notAnalysed);
    }

    private Stream<Resource> otherImages(Product product) {
        Resource cover = coverResource(product);
        String coverPath = product.getCoverImagePath();
        return product.images().stream()
                .filter(r -> StringUtils.hasText(r.getFileName()) && StringUtils.hasText(r.getCacheKey())
                        && StringUtils.hasText(r.getExtension())
                        && StringUtils.hasText(apiProperties.getResourceRootPath()))
                .filter(r -> !isCover(r, cover, coverPath));
    }

    private static boolean hasAddedText(Resource image) {
        return image.getImageInfo() != null && Boolean.TRUE.equals(image.getImageInfo().getAddedText());
    }

    private static boolean isCover(Resource image, Resource cover, String coverPath) {
        if (image.path().equals(coverPath)) {
            return true;
        }
        return cover != null && (image.getCacheKey().equals(cover.getCacheKey())
                || cover.getMd5() != null && Objects.equals(image.getMd5(), cover.getMd5()));
    }

    private String absolute(String path) {
        String root = apiProperties.getResourceRootPath();
        String url = StringUtils.hasText(root) ? root + path : path;
        return url.startsWith("http") ? url : trimTrailingSlash(properties.getSiteBaseUrl()) + url;
    }

    /**
     * @param product        product to address
     * @param verticalConfig its vertical configuration, may be null
     * @return the canonical path ({@link ProductCanonicalUrl#fullSlug}), or null without slug
     */
    public String canonicalPath(Product product, VerticalConfig verticalConfig) {
        return ProductCanonicalUrl.fullSlug(product, verticalConfig, LANGUAGE);
    }

    /**
     * @param product        product to address
     * @param verticalConfig its vertical configuration, may be null
     * @return the absolute canonical URL, or null without slug
     */
    public String canonicalUrl(Product product, VerticalConfig verticalConfig) {
        String path = canonicalPath(product, verticalConfig);
        return path == null ? null : trimTrailingSlash(properties.getSiteBaseUrl()) + path;
    }

    /**
     * Checks a GTIN (8, 12, 13 or 14 digits, GS1 check digit).
     *
     * @param gtin candidate
     * @return true when valid
     */
    public static boolean isValidGtin(String gtin) {
        if (gtin == null || !gtin.matches("\\d{8}|\\d{12,14}")) {
            return false;
        }
        int sum = 0;
        for (int i = gtin.length() - 2, weight = 3; i >= 0; i--, weight = 4 - weight) {
            sum += (gtin.charAt(i) - '0') * weight;
        }
        return (10 - sum % 10) % 10 == gtin.charAt(gtin.length() - 1) - '0';
    }

    private static String trimTrailingSlash(String url) {
        return url != null && url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
