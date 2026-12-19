
package org.open4goods.model.price;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.model.Standardisable;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;

public class AggregatedPrices implements Standardisable {

	private Set<AggregatedPrice> offers = new HashSet<>();

	private AggregatedPrice minPrice;

	private List<PriceHistory> newPricehistory = new ArrayList<>();

	private List<PriceHistory> occasionPricehistory = new ArrayList<>();

	/**
	 * Price history of each merchant for new offers (GOU-3211): an entry per price change of each datasource, not
	 * only of the best price, in time order, each with its {@code datasourceName}. Readers take a merchant's usual
	 * price from it even when that merchant is not the cheapest. {@link #newPricehistory} stays the best price.
	 */
	private List<PriceHistory> newMerchantPricehistory = new ArrayList<>();

	/** Price history of each merchant for occasion offers (GOU-3211), as {@link #newMerchantPricehistory}. */
	private List<PriceHistory> occasionMerchantPricehistory = new ArrayList<>();

	// Price evolution trend :
	// 0 -> equals
	// 1 -> Increasing
	// -1 -> Decreasing
	// TODO(perf, p2) : Remove, migration on trends
//	private Integer trend= 0;


	/** Trends by product condition **/
	private Map<ProductCondition, Integer> trends = new HashMap<>();


	// Contains the conditions for this product. Shortcut for elastic queryng
	private Set<ProductCondition> conditions = new HashSet<>();

	/**
	 * Epoch millis at which an offer of each condition was last seen, kept after the offers expire, so a product
	 * without offer can tell when it last had one. The price history only records price changes (GOU-1699).
	 */
	private Map<ProductCondition, Long> lastOfferSeen = new HashMap<>();

	public List<AggregatedPrice> newOffers() {
		return sortedOffers(ProductCondition.NEW);
	}


	public List<AggregatedPrice> occasionOffers() {
		return sortedOffers(ProductCondition.OCCASION);
	}


	/**
	 * Offers of a condition in {@link AggregatedPrice#DISPLAY_ORDER}: cheapest first, stable at equal price.
	 *
	 * @param productState condition of the offers
	 * @return the offers of that condition, cheapest first
	 */
	public List<AggregatedPrice> sortedOffers(ProductCondition productState) {

		// Find the cheapest in any case
		final List<AggregatedPrice> res = offers.stream()
				.filter(e -> e.getProductState() == productState)
				.sorted(AggregatedPrice.DISPLAY_ORDER)
				.collect(Collectors.toList());

		return res;


	}

	public AggregatedPrice bestOccasionOffer() {
		return bestOffer(ProductCondition.OCCASION);
	}

	public AggregatedPrice bestNewOffer() {
		return bestOffer(ProductCondition.NEW);
	}


	public AggregatedPrice bestOffer(ProductCondition condition) {
		var list = sortedOffers(condition);
		if (list != null && list.size() > 0 ) {
			return list.getFirst();
		}
		return null;

	}


	public List<PriceHistory> getHistory(ProductCondition state) {

		return switch (state) {
	    case OCCASION  -> this.occasionPricehistory;
	    case NEW -> this.newPricehistory;
		default -> throw new IllegalArgumentException("Unexpected value: " + state);

		};
	}

	/**
	 * Returns the price history of each merchant for a condition (GOU-3211).
	 *
	 * @param state the product condition (NEW or OCCASION)
	 * @return the entries of every merchant, in time order
	 */
	public List<PriceHistory> getMerchantHistory(ProductCondition state) {
		return switch (state) {
		case OCCASION -> this.occasionMerchantPricehistory;
		case NEW -> this.newMerchantPricehistory;
		default -> throw new IllegalArgumentException("Unexpected value: " + state);
		};
	}

	 /**
     * Returns the lowest historical price for the given condition (NEW or OCCASION).
     *
     * @param condition the product condition
     * @return the PriceHistory object with the lowest price, or null if history is empty
     */
    public PriceHistory getHistoryLowest(ProductCondition condition) {
        List<PriceHistory> history = getHistory(condition);

        return history.stream()
                .min(Comparator.comparing(PriceHistory::getPrice))
                .orElse(null);
    }

    public boolean isHistoricalLowest(AggregatedPrice price) {
    	PriceHistory lowest = getHistoryLowest(price.getProductState());
    	return (lowest.getPrice().equals(bestOffer(price.getProductState()).getPrice()));
    }

    /**
     * Returns the highest historical price for the given condition (NEW or OCCASION).
     *
     * @param condition the product condition
     * @return the PriceHistory object with the highest price, or null if history is empty
     */
    public PriceHistory getHistoryHighest(ProductCondition condition) {
        List<PriceHistory> history = getHistory(condition);

        return history.stream()
                .max(Comparator.comparing(PriceHistory::getPrice))
                .orElse(null);
    }

    /**
     * Calculates the average price from the historical data for the given condition.
     *
     * @param condition the product condition
     * @return the average historical price, or null if history is empty
     */
    public Double getHistoryAverage(ProductCondition condition) {
        List<PriceHistory> history = getHistory(condition);

        return history.stream()
                .mapToDouble(PriceHistory::getPrice)
                .average()
                .orElse(Double.NaN); // Can also return null if preferred
    }




	@Override
	public Set<Standardisable> standardisableChildren() {
        final Set<Standardisable> ret = new HashSet<>(offers);
		ret.add(minPrice);
		//		ret.add(maxPrice);
		//		ret.add(avgPrice);

		return ret;
	}

	@Override
	public void standardize(final StandardiserService standardiser, final Currency currency) {
		// NOTE(gof) : handled externally

	}

	public Optional<AggregatedPrice> getMinPrice(ProductCondition state) {
		return offers.stream().filter(e -> e.getProductState().equals(state)) .min(Comparator.comparing(AggregatedPrice::getPrice)) ;
	}



	/////////////////////////////////////////////
	// Getters / Setters
	////////////////////////////////////////////

	public Set<AggregatedPrice> getOffers() {
		return offers;
	}

	public void setOffers(Set<AggregatedPrice> offers) {
		this.offers = offers;
	}

	public AggregatedPrice getMinPrice() {
		return minPrice;
	}

	public void setMinPrice(AggregatedPrice minPrice) {
		this.minPrice = minPrice;
	}




	public Map<ProductCondition, Integer> getTrends() {
		return trends;
	}


	public void setTrends(Map<ProductCondition, Integer> trends) {
		this.trends = trends;
	}


	public Set<ProductCondition> getConditions() {
		return conditions;
	}

	public void setConditions(Set<ProductCondition> conditions) {
		this.conditions = conditions;
	}

	public List<PriceHistory> getNewPricehistory() {
		return newPricehistory;
	}

	public void setNewPricehistory(List<PriceHistory> newPricehistory) {
		this.newPricehistory = newPricehistory;
	}

	public List<PriceHistory> getOccasionPricehistory() {
		return occasionPricehistory;
	}

	public void setOccasionPricehistory(List<PriceHistory> occasionPricehistory) {
		this.occasionPricehistory = occasionPricehistory;
	}

	public List<PriceHistory> getNewMerchantPricehistory() {
		return newMerchantPricehistory;
	}

	public void setNewMerchantPricehistory(List<PriceHistory> newMerchantPricehistory) {
		this.newMerchantPricehistory = newMerchantPricehistory;
	}

	public List<PriceHistory> getOccasionMerchantPricehistory() {
		return occasionMerchantPricehistory;
	}

	public void setOccasionMerchantPricehistory(List<PriceHistory> occasionMerchantPricehistory) {
		this.occasionMerchantPricehistory = occasionMerchantPricehistory;
	}

	public Map<ProductCondition, Long> getLastOfferSeen() {
		return lastOfferSeen;
	}

	public void setLastOfferSeen(Map<ProductCondition, Long> lastOfferSeen) {
		this.lastOfferSeen = lastOfferSeen;
	}


}
