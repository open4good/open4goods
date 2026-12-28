
package org.open4goods.model.price;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.model.Standardisable;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * Prices of a product, per market (ADR 0025, section 4). Every field is the one of the French market, except
 * {@link #markets}, which holds the other markets, and {@link #datasources} and {@link #offerFeedKeys}, which cover
 * them all. {@link #forMarket(Market)} gives the prices of a market.
 */
public class AggregatedPrices implements Standardisable {

	private Set<AggregatedPrice> offers = new HashSet<>();

	/**
	 * Offers of the same datasource name and condition as an offer of {@link #offers}, but read from another feed
	 * (GOU-4803). Kept only when the expiry of offers by feed read is enabled: the offer of each feed is stored, so
	 * that the expiry of one feed never drops the offer of another feed of the same name, while {@link #offers} keeps
	 * one offer per (datasource name, condition) for the display, the best price and the offers count. Not indexed,
	 * never displayed.
	 */
	private Set<AggregatedPrice> feedOffers = new HashSet<>();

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
	 * Names of the datasources of the current offers, a keyword aggregated in Elasticsearch to count the merchants
	 * with an offer and the products with an offer of each merchant, per vertical (GOU-4686): {@link #offers} is not
	 * indexed. Recomputed with {@link #conditions} by {@link #refreshDatasources()}.
	 */
	private Set<String> datasources = new HashSet<>();

	/**
	 * Feed keys of the current offers ({@link AggregatedPrice#getFeedKey()}, GOU-4802), a keyword of the products
	 * indexes: it finds the products that hold an offer of a feed, {@link #offers} being not indexed. The offers of
	 * {@link #offers} and of {@link #feedOffers} count (GOU-4803): when the expiry by feed read is enabled, each feed
	 * of a datasource name is listed. Offers without feed key add nothing. Recomputed with {@link #datasources} by
	 * {@link #refreshDatasources()}.
	 */
	private Set<String> offerFeedKeys = new HashSet<>();

	/**
	 * Epoch millis at which an offer of each condition was last seen, kept after the offers expire, so a product
	 * without offer can tell when it last had one. The price history only records price changes (GOU-1699).
	 */
	private Map<ProductCondition, Long> lastOfferSeen = new HashMap<>();

	/**
	 * Prices of the markets other than France, {@code null} when the product was never offered there: the field is not
	 * written then. Never holds {@link Market#FR}.
	 */
	@JsonInclude(JsonInclude.Include.NON_EMPTY)
	private Map<Market, MarketPrices> markets;

	/**
	 * Prices of a market, to be read: this object for France, a detached and empty one when the product was never
	 * offered on the market.
	 *
	 * @param market the market, {@code null} read as France
	 * @return its prices, never {@code null}
	 */
	public AggregatedPrices forMarket(Market market) {
		if (Market.orDefault(market) == Market.FR) {
			return this;
		}
		MarketPrices prices = markets == null ? null : markets.get(market);
		return prices == null ? new MarketPrices() : prices;
	}

	/**
	 * Prices of a market, to be written: created when the product was never offered on it.
	 *
	 * @param market the market, {@code null} read as France
	 * @return its prices, attached to this object
	 */
	public AggregatedPrices forMarketToUpdate(Market market) {
		if (Market.orDefault(market) == Market.FR) {
			return this;
		}
		if (markets == null) {
			markets = new EnumMap<>(Market.class);
		}
		return markets.computeIfAbsent(market, m -> new MarketPrices());
	}

	/**
	 * @return the markets the product is or was offered on, France first and always there
	 */
	public List<Market> knownMarkets() {
		List<Market> known = new ArrayList<>();
		known.add(Market.FR);
		if (markets != null) {
			known.addAll(markets.keySet());
		}
		return known;
	}

	/**
	 * @return the prices of each of {@link #knownMarkets()}, this object first
	 */
	public List<AggregatedPrices> everyMarket() {
		return knownMarkets().stream().map(this::forMarket).toList();
	}

	/**
	 * @return the offers of every market, France first: for what an offer says of the product itself (its title), never
	 *         for a price. An offer of a source of another market is left out: its row already counts on its home market
	 *         (GOU-5237)
	 */
	public List<AggregatedPrice> offersOfEveryMarket() {
		return everyMarket().stream().map(AggregatedPrices::getOffers).filter(Objects::nonNull).flatMap(Set::stream)
				.filter(offer -> offer.getHomeMarket() == null).toList();
	}

	/**
	 * Adds an offer to the prices of its own market.
	 *
	 * @param offer the offer
	 */
	public void addOffer(AggregatedPrice offer) {
		forMarketToUpdate(offer.getMarket()).getOffers().add(offer);
	}

	/**
	 * Moves the offers of the other markets out of the French ones: no computation ever mixes two markets, wherever
	 * the offer was put.
	 */
	public void separateMarkets() {
		for (AggregatedPrice offer : removeForeign(offers)) {
			addOffer(offer);
		}
		for (AggregatedPrice offer : removeForeign(feedOffers)) {
			forMarketToUpdate(offer.getMarket()).getFeedOffers().add(offer);
		}
	}

	private static List<AggregatedPrice> removeForeign(Set<AggregatedPrice> offers) {
		if (offers == null || offers.stream().allMatch(offer -> offer.getMarket() == Market.FR)) {
			return List.of();
		}
		List<AggregatedPrice> foreign = offers.stream().filter(offer -> offer.getMarket() != Market.FR).toList();
		offers.removeIf(offer -> offer.getMarket() != Market.FR);
		return foreign;
	}

	/** Forgets the markets with neither offer nor history: nothing is written for them. */
	public void dropEmptyMarkets() {
		if (markets == null) {
			return;
		}
		markets.values().removeIf(AggregatedPrices::isBlank);
		if (markets.isEmpty()) {
			markets = null;
		}
	}

	private boolean isBlank() {
		return Stream.of(offers, feedOffers, newPricehistory, occasionPricehistory, newMerchantPricehistory,
				occasionMerchantPricehistory).allMatch(c -> c == null || c.isEmpty())
				&& (lastOfferSeen == null || lastOfferSeen.isEmpty());
	}

	public List<AggregatedPrice> newOffers() {
		return sortedOffers(ProductCondition.NEW);
	}


	/**
	 * @return every second-hand offer ({@code OCCASION} and {@code REFURBISHED}), cheapest first
	 */
	public List<AggregatedPrice> occasionOffers() {
		return sortedBucketOffers(ProductCondition.OCCASION);
	}

	/**
	 * Offers of a condition bucket: {@code NEW} gives the new offers, any other condition gives all the second-hand
	 * ones (GOU-4578, everything that is not new is second-hand for readers).
	 *
	 * @param condition a condition, replaced by its {@link ProductCondition#bucket()}
	 * @return the offers of that bucket, cheapest first
	 */
	public List<AggregatedPrice> sortedBucketOffers(ProductCondition condition) {
		return bucketOffers(condition)
				.sorted(AggregatedPrice.DISPLAY_ORDER)
				.collect(Collectors.toList());
	}

	/** Offers of the bucket of a condition; an offer without condition is in no bucket. */
	private Stream<AggregatedPrice> bucketOffers(ProductCondition condition) {
		final ProductCondition bucket = condition.bucket();
		return offers.stream().filter(e -> e.getProductState() != null && e.getProductState().bucket() == bucket);
	}

	/**
	 * Epoch millis an offer of the bucket of {@code condition} was last seen: the latest of the entries of every
	 * condition of that bucket.
	 *
	 * @param condition a condition, replaced by its {@link ProductCondition#bucket()}
	 * @return the latest date, {@code null} when none is recorded
	 */
	public Long lastOfferSeenInBucket(ProductCondition condition) {
		if (lastOfferSeen == null || condition == null) {
			return null;
		}
		final ProductCondition bucket = condition.bucket();
		return lastOfferSeen.entrySet().stream()
				.filter(e -> e.getKey() != null && e.getKey().bucket() == bucket && e.getValue() != null)
				.map(Map.Entry::getValue)
				.max(Long::compare)
				.orElse(null);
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

	/**
	 * @return the cheapest second-hand offer, whatever its condition ({@code OCCASION} or {@code REFURBISHED})
	 */
	public AggregatedPrice bestOccasionOffer() {
		return bestOffer(ProductCondition.OCCASION);
	}

	public AggregatedPrice bestNewOffer() {
		return bestOffer(ProductCondition.NEW);
	}


	/**
	 * @param condition a condition, replaced by its {@link ProductCondition#bucket()}: {@code OCCASION} and
	 *                  {@code REFURBISHED} both give the cheapest second-hand offer
	 * @return the cheapest offer of that bucket, {@code null} when none
	 */
	public AggregatedPrice bestOffer(ProductCondition condition) {
		var list = sortedBucketOffers(condition);
		if (list != null && list.size() > 0 ) {
			return list.getFirst();
		}
		return null;

	}


	public List<PriceHistory> getHistory(ProductCondition state) {

		return switch (state) {
	    case OCCASION, REFURBISHED -> this.occasionPricehistory;
	    case NEW -> this.newPricehistory;
		};
	}

	/**
	 * Returns the price history of each merchant for a condition (GOU-3211).
	 *
	 * @param state the product condition (NEW, or OCCASION for every second-hand condition)
	 * @return the entries of every merchant, in time order
	 */
	public List<PriceHistory> getMerchantHistory(ProductCondition state) {
		return switch (state) {
		case OCCASION, REFURBISHED -> this.occasionMerchantPricehistory;
		case NEW -> this.newMerchantPricehistory;
		};
	}

	 /**
     * Returns the lowest historical price for the given condition (NEW, or OCCASION for every second-hand condition).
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
     * Returns the highest historical price for the given condition (NEW, or OCCASION for every second-hand condition).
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

	/**
	 * @param state a condition, replaced by its {@link ProductCondition#bucket()}
	 * @return the lowest price of that bucket, offers without condition left out
	 */
	public Optional<AggregatedPrice> getMinPrice(ProductCondition state) {
		return bucketOffers(state).min(Comparator.comparing(AggregatedPrice::getPrice));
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

	/**
	 * @param minPrice the best offer, {@code null} when none. One read outside a feed pass is copied without
	 *                 {@link AggregatedPrice#getLastPassSeenAt()}, which the strict mapping of {@code price.minPrice}
	 *                 would refuse (GOU-5438)
	 */
	public void setMinPrice(AggregatedPrice minPrice) {
		this.minPrice = minPrice == null ? null : minPrice.withoutLastPass();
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

	/**
	 * Sets {@link #getDatasources()} to the datasource names of the current offers, and {@link #getOfferFeedKeys()}
	 * to the feed keys of the current offers and of {@link #getFeedOffers()}, over every market: the sweeps and the
	 * purges find by them the offers of a feed or of a datasource wherever they are sold.
	 */
	public void refreshDatasources() {
		Set<String> names = new HashSet<>();
		Set<String> feedKeys = new HashSet<>();
		for (AggregatedPrices prices : everyMarket()) {
			if (prices.offers != null) {
				prices.offers.stream().map(AggregatedPrice::getDatasourceName).filter(Objects::nonNull).forEach(names::add);
				prices.offers.stream().map(AggregatedPrice::getFeedKey).filter(Objects::nonNull).forEach(feedKeys::add);
			}
			if (prices.feedOffers != null) {
				prices.feedOffers.stream().map(AggregatedPrice::getFeedKey).filter(Objects::nonNull).forEach(feedKeys::add);
			}
		}
		datasources = names;
		offerFeedKeys = feedKeys;
	}

	public Set<AggregatedPrice> getFeedOffers() {
		return feedOffers;
	}

	public void setFeedOffers(Set<AggregatedPrice> feedOffers) {
		this.feedOffers = feedOffers;
	}

	public Set<String> getDatasources() {
		return datasources;
	}

	public void setDatasources(Set<String> datasources) {
		this.datasources = datasources;
	}

	public Set<String> getOfferFeedKeys() {
		return offerFeedKeys;
	}

	public void setOfferFeedKeys(Set<String> offerFeedKeys) {
		this.offerFeedKeys = offerFeedKeys;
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

	public Map<Market, MarketPrices> getMarkets() {
		return markets;
	}

	public void setMarkets(Map<Market, MarketPrices> markets) {
		this.markets = markets;
	}


}
