package org.open4goods.model.product;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Lowest fresh price of some pages on one market, by condition bucket ({@link ProductCondition#bucket()}): new, and
 * second-hand with refurbished (ADR 0031 sections 4 and 5, GOU-5760). Computed by {@link VariantSummaries}.
 *
 * @param newPrice  best new offer, {@code null} without any
 * @param usedPrice best second-hand or refurbished offer, {@code null} without any
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record VariantPrices(BestPrice newPrice, BestPrice usedPrice) {

	/**
	 * The best offer of one bucket.
	 *
	 * @param price       its price
	 * @param offersCount offers of the bucket over the pages
	 * @param timeStamp   when the best offer was seen, epoch milliseconds: readers apply the freshness rule to it
	 * @param expiresAt   end of validity of the best offer (GOU-5705), {@code null} for the 2-day rule
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	public record BestPrice(Double price, Integer offersCount, Long timeStamp, Long expiresAt) {
	}

	/**
	 * @param condition a condition, may be {@code null}
	 * @return the best price of its bucket, {@code null} for an unknown condition
	 */
	public BestPrice of(ProductCondition condition) {
		if (condition == null) {
			return null;
		}
		return condition.isUsed() ? usedPrice : newPrice;
	}
}
