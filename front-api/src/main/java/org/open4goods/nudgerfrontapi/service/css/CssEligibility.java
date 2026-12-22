package org.open4goods.nudgerfrontapi.service.css;

import java.util.Collections;
import java.util.Set;

/**
 * Eligibility of one product to the Google CSS API.
 *
 * @param reasons         failed rules, empty when eligible
 * @param merchantDomains distinct merchant domains of the fresh offers (affiliation networks excluded)
 */
public record CssEligibility(Set<CssExclusionReason> reasons, Set<String> merchantDomains) {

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
}
