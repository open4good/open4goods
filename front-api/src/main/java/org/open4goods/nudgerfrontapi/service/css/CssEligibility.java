package org.open4goods.nudgerfrontapi.service.css;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

import org.open4goods.model.price.AggregatedPrice;

/**
 * Eligibility of one product to the Google CSS API.
 *
 * @param reasons         failed rules, empty when eligible
 * @param merchantDomains distinct merchant domains of the fresh offers (affiliation networks excluded)
 * @param headlineOffer   headline offer of the page, null without fresh offer
 */
public record CssEligibility(Set<CssExclusionReason> reasons, Set<String> merchantDomains,
        AggregatedPrice headlineOffer) {

    /** Rules of GOU-4949, left out of the measure of the delivery times. */
    private static final Set<CssExclusionReason> MERCHANT_AND_DELIVERY = EnumSet.of(
            CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT, CssExclusionReason.SLOW_HEADLINE_DELIVERY);

    /** The same, and the confirmed stock rule, left out of the measure of the stock. */
    private static final Set<CssExclusionReason> STOCK_MERCHANT_AND_DELIVERY = EnumSet.of(
            CssExclusionReason.UNCONFIRMED_HEADLINE_STOCK, CssExclusionReason.UNRELIABLE_HEADLINE_MERCHANT,
            CssExclusionReason.SLOW_HEADLINE_DELIVERY);

    /**
     * @return true when no rule failed
     */
    public boolean eligible() {
        return reasons.isEmpty();
    }

    /**
     * @return true when a failed rule is about the headline offer ({@link CssExclusionReason#HEADLINE_OFFER_REASONS}),
     *         whatever the other failed rules
     */
    boolean rejectedForHeadlineOffer() {
        return !Collections.disjoint(reasons, CssExclusionReason.HEADLINE_OFFER_REASONS);
    }

    /**
     * Tells whether the stock of the headline offer counts in the measure ({@link CssHeadlineStock}, GOU-4907): the
     * product passes every other rule, so the answer does not depend on {@code front.css.require-confirmed-stock}, nor
     * on the merchant and delivery rules (GOU-4949).
     *
     * @return true when no rule failed, these three aside; {@link #headlineOffer()} is then never null
     */
    boolean stockMeasured() {
        return STOCK_MERCHANT_AND_DELIVERY.containsAll(reasons);
    }

    /**
     * Tells whether the headline offer counts in the measure by source and delivery time ({@link CssHeadlineDelivery},
     * GOU-4949): the product passes every other rule, {@code front.css.require-confirmed-stock} included when it is on,
     * so the answer does not depend on {@code front.css.excluded-headline-merchants},
     * {@code front.css.allowed-headline-merchants} nor {@code front.css.headline-max-shipping-days}.
     *
     * @return true when no rule failed, these two aside; {@link #headlineOffer()} is then never null and has a source
     */
    boolean deliveryMeasured() {
        return MERCHANT_AND_DELIVERY.containsAll(reasons);
    }
}
