package org.open4goods.model.product;

import org.open4goods.model.localization.Edition;

/**
 * Condition for a product page to be indexable in an edition (ADR 0025, section 6). It is a setting of the edition:
 * front-api reads it for the page, {@code ui} for the product sitemap, and both must hold the same value.
 *
 * @see ProductIndexability#isIndexable(Product, org.open4goods.model.vertical.VerticalConfig, ProductIndexRule,
 *      org.open4goods.model.localization.Market, long, java.time.Duration)
 */
public enum ProductIndexRule {

	/** An active offer in the edition's market or a shown ImpactScore (SEO decision D2). */
	OFFER_OR_SCORE,

	/** An active offer in the edition's market and a shown ImpactScore V2. */
	OFFER_AND_SCORE;

	/**
	 * @param edition edition without a setting of its own
	 * @return its rule: D2 for the default edition, the strict rule for any other one
	 */
	public static ProductIndexRule defaultFor(Edition edition) {
		return edition == Edition.DEFAULT ? OFFER_OR_SCORE : OFFER_AND_SCORE;
	}
}
