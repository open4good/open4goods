package org.open4goods.nudgerfrontapi.service.css;

import java.util.Set;

/**
 * Why a product is not eligible to the Google CSS API. One reason per failed rule (GOU-2080).
 */
public enum CssExclusionReason {

    /** No fresh offer with a price and a currency. */
    NO_FRESH_OFFER,

    /** Every fresh offer comes from affiliation networks, which are not merchants. */
    AFFILIATION_NETWORK_ONLY,

    /** The merchant domain of no fresh offer can be resolved. */
    UNRESOLVED_MERCHANT_DOMAIN,

    /** Fewer distinct merchant domains than required (for instance {@code fr.aliexpress.com} + {@code aliexpress.com}). */
    NOT_ENOUGH_MERCHANT_DOMAINS,

    /** No image. */
    NO_IMAGE,

    /** No title, the GTIN alone or a generic title. */
    NO_REAL_TITLE,

    /** The GTIN is missing, not numeric or its check digit is wrong. */
    INVALID_GTIN,

    /** The canonical URL cannot be computed (no slug). */
    NO_CANONICAL_URL,

    /** Excluded from the catalogue ({@code Product#isExcluded()}): not a product of its vertical, or incomplete. */
    CATALOGUE_EXCLUDED,

    /**
     * The headline offer, the one the top of the product page puts forward, has no price, currency, merchant or URL,
     * or is known to be out of stock (GOU-4562). No other offer is sent instead.
     */
    UNUSABLE_HEADLINE_OFFER,

    /**
     * The headline offer was last seen longer ago than {@code front.css.headline-max-age} (24 h): Google checks the
     * merchant's current price (GOU-4562). No other offer is sent instead.
     */
    STALE_HEADLINE_OFFER,

    /**
     * The headline offer is not announced in stock (unknown, out of stock, or read before GOU-4896), with
     * {@code front.css.require-confirmed-stock} on (GOU-4907). No other offer is sent instead. A known quantity of 0 is
     * {@link #UNUSABLE_HEADLINE_OFFER}, whatever this setting.
     */
    UNCONFIRMED_HEADLINE_STOCK,

    /**
     * The source of the headline offer ({@code datasourceName}) is listed in
     * {@code front.css.excluded-headline-merchants} (GOU-4949), or missing from
     * {@code front.css.allowed-headline-merchants} when it is set (GOU-5407). No other offer is sent instead. The
     * source name, never the resolved domain: the reason must not depend on the affiliation partners.
     */
    UNRELIABLE_HEADLINE_MERCHANT,

    /**
     * The headline offer announces a delivery longer than {@code front.css.headline-max-shipping-days} (GOU-4949). No
     * other offer is sent instead. An unknown delivery time is not a reason.
     */
    SLOW_HEADLINE_DELIVERY,

    /**
     * The condition bucket of the headline offer holds fewer than 2 offers in its currency
     * ({@link CssEligibilityService#sentOffers}): Google refuses {@code number_of_offers} = 1
     * ({@code integer_out_of_range}, GOU-4732), for instance a lone occasion offer at the top of a page with new
     * offers. The headline offer and the count stay those of the page.
     */
    SINGLE_OFFER_IN_HEADLINE_CONDITION,

    /** The cover is the « no image » icon the batch sets when no image fits ({@code /icons/no-image.png}, GOU-4566). */
    PLACEHOLDER_IMAGE,

    /**
     * The dimensions of the cover are unknown: its resource or its image information is missing, so its size cannot be
     * checked (GOU-4566).
     */
    COVER_SIZE_UNKNOWN,

    /** The cover is smaller than 500 × 500 px: Google refuses it from 31/01/2027 (GOU-4566). */
    COVER_TOO_SMALL,

    /**
     * The page points its canonical to the master page of its duplicate group ({@code masterCanonical}): only the
     * master GTIN is sent, never two CSS products for one product (GOU-4566).
     */
    NON_MASTER_DUPLICATE,

    /**
     * The page is joined as the same product as another page of its smartphone line and is not its variant head
     * ({@code variants.google} of the YAML, ADR 0031, § 6, GOU-5765): its offers are carried by the head, which is the
     * only one sent.
     */
    NOT_VARIANT_HEAD;

    /**
     * Reasons that reject a product for its headline offer (GOU-4897): the synchronisation always sends the delete of
     * such a product, no guard withholds it. Only reasons read from the offers of the product itself belong here, never
     * one that depends on the affiliation partners (merchant domains): with the partners not loaded, it would be wrong.
     */
    static final Set<CssExclusionReason> HEADLINE_OFFER_REASONS = Set.of(NO_FRESH_OFFER, UNUSABLE_HEADLINE_OFFER,
            STALE_HEADLINE_OFFER, UNCONFIRMED_HEADLINE_STOCK, UNRELIABLE_HEADLINE_MERCHANT, SLOW_HEADLINE_DELIVERY);
}
