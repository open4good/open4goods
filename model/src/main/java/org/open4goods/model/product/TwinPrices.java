package org.open4goods.model.product;

import java.util.List;

import org.open4goods.model.price.AggregatedPrice;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Offers of the twins of a page on one market, and their summary (ADR 0027, section 3). Stored under
 * {@code modelGroup.twins.<MARKET>}, computed by {@link TwinOffers}. The summary is searchable, the offers are not.
 *
 * @param minPrice    best price of the twins
 * @param offersCount number of offers
 * @param conditions  conditions of the offers, in {@link ProductCondition} order
 * @param offers      the offers, best first, each with the GTIN of its page ({@link AggregatedPrice#getGtin()})
 */
public record TwinPrices(MinPrice minPrice, Integer offersCount, List<ProductCondition> conditions,
		List<AggregatedPrice> offers) {

	/**
	 * Best price of the twins, whatever the condition, as {@code price.minPrice} for the page's own offers.
	 *
	 * @param price        the price
	 * @param timeStamp    when its offer was seen, epoch milliseconds
	 * @param productState condition of its offer
	 * @param expiresAt    end of validity of its offer ({@link AggregatedPrice#getExpiresAt()}, GOU-5705), {@code null}
	 *                     for the 2-day rule
	 */
	public record MinPrice(Double price, Long timeStamp, ProductCondition productState,
			@JsonInclude(JsonInclude.Include.NON_NULL) Long expiresAt) {
	}
}
