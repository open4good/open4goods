package org.open4goods.nudgerfrontapi.service.css;

import java.util.Collections;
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
     * product passes every other rule, so the answer does not depend on {@code front.css.require-confirmed-stock}.
     *
     * @return true when no rule failed, the confirmed stock one aside; {@link #headlineOffer()} is then never null
     */
    boolean stockMeasured() {
        return reasons.stream().allMatch(reason -> reason == CssExclusionReason.UNCONFIRMED_HEADLINE_STOCK);
    }
}
