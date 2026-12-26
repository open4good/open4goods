package org.open4goods.model.price;

/**
 * Prices of a product on a market other than France (ADR 0025, section 4): same content as {@link AggregatedPrices},
 * computed from the offers of this market only, with its own offers count. Stored under
 * {@code price.markets.<MARKET>}; the prices of the French market stay at the root of {@code price}, their count in
 * {@code Product.offersCount}.
 *
 * <p>{@link #getDatasources()}, {@link #getOfferFeedKeys()} and {@link #getMarkets()} stay empty here: the root ones
 * cover every market.
 */
public class MarketPrices extends AggregatedPrices {

	/** Number of offers of the product on this market. */
	private Integer offersCount;

	public Integer getOffersCount() {
		return offersCount;
	}

	public void setOffersCount(Integer offersCount) {
		this.offersCount = offersCount;
	}
}
