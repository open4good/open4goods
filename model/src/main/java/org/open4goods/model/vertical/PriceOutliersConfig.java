package org.open4goods.model.vertical;

import java.util.ArrayList;
import java.util.List;

/**
 * Thresholds of the aberrant offers that the price aggregation drops from the prices of a product of a vertical
 * (GOU-4683): the best price, the headline offer, the price range and the history no longer read them.
 * <p>
 * An offer is compared with the median of the <b>other</b> offers of the same condition bucket (new, or used and
 * refurbished together), one offer per merchant and condition, in three steps:
 * <ol>
 *   <li>a facade price: a price of {@link #facadePrices} above {@link #highRatio} times the median of at least one
 *       other offer that is not a facade price (Fnac and Rue du Commerce list unavailable used iPhones at exactly
 *       9,999 EUR);</li>
 *   <li>a high price: above {@link #highRatio} times the median of at least {@link #highMinOtherOffers} other
 *       offers;</li>
 *   <li>then, among the offers left, a low price: below {@link #lowRatio} times the median of at least
 *       {@link #lowMinOtherOffers} other offers.</li>
 * </ol>
 * The defaults switch every step off; the values are set in {@code _default.yml}, and a vertical may override each
 * of them.
 * </p>
 */
public class PriceOutliersConfig {

	/** Exact prices (EUR) that merchants show on an unavailable product, e.g. 9999. Empty: no facade price. */
	private List<Double> facadePrices = new ArrayList<>();

	/** An offer above this many times the median of the other offers is a high price. 0: no high price. */
	private double highRatio = 0;

	/** Other offers of the same condition needed for the high price step (not for a facade price). */
	private int highMinOtherOffers = 2;

	/** An offer below this share of the median of the other offers is a low price. 0: no low price. */
	private double lowRatio = 0;

	/** Other offers of the same condition, left after the facade and high steps, needed for the low price step. */
	private int lowMinOtherOffers = 2;

	/**
	 * @param price a price, may be null
	 * @return true when the price is one of the {@link #facadePrices}, to the cent
	 */
	public boolean isFacadePrice(Double price) {
		if (price == null || facadePrices == null) {
			return false;
		}
		return facadePrices.stream().anyMatch(facade -> facade != null && Math.abs(facade - price) < 0.005);
	}

	public List<Double> getFacadePrices() {
		return facadePrices;
	}

	public void setFacadePrices(List<Double> facadePrices) {
		this.facadePrices = facadePrices;
	}

	public double getHighRatio() {
		return highRatio;
	}

	public void setHighRatio(double highRatio) {
		this.highRatio = highRatio;
	}

	public int getHighMinOtherOffers() {
		return highMinOtherOffers;
	}

	public void setHighMinOtherOffers(int highMinOtherOffers) {
		this.highMinOtherOffers = highMinOtherOffers;
	}

	public double getLowRatio() {
		return lowRatio;
	}

	public void setLowRatio(double lowRatio) {
		this.lowRatio = lowRatio;
	}

	public int getLowMinOtherOffers() {
		return lowMinOtherOffers;
	}

	public void setLowMinOtherOffers(int lowMinOtherOffers) {
		this.lowMinOtherOffers = lowMinOtherOffers;
	}
}
