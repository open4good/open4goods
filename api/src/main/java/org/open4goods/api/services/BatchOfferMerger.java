package org.open4goods.api.services;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.MarketPrices;
import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.OfferState;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Gives the products of a vertical batch the offers written in realtime since the batch loaded them, without losing
 * the offers the batch added itself.
 *
 * <p>The batch completes its products (EPREL, Icecat, Wikidata) through the standard aggregation chain,
 * whose identity service moves {@code lastChange}: the realtime states are therefore compared with the
 * {@code lastChange} each product had when the batch loaded it, never with the one the completion wrote. For a
 * product written in realtime since its load (index, full queue or partial queue,
 * {@link ProductRepository#newerOfferStates}):</p>
 * <ul>
 *   <li>without offer added by the batch, the realtime {@code price} and {@code offersCount} replace the batch ones
 *       (GOU-1709);</li>
 *   <li>with offers added by the batch (by a completion, none does today), those offers join a copy of the realtime
 *       offers, and {@link PriceAggregationService#onProduct} recomputes the best offer per (datasource, condition) with its
 *       latest feed run rule, the minimal price, the count, the conditions and the history. An offer joins its own
 *       market, and every market is copied (GOU-4375).</li>
 * </ul>
 * <p>The written {@code lastChange} is the latest of the batch one (moved by a completion) and the realtime one.
 * An offer added by the batch is an offer of the product dated after its load: offers are dated by their fragment,
 * which is always read before the aggregation that moves {@code lastChange}.</p>
 */
final class BatchOfferMerger {

	private static final Logger LOGGER = LoggerFactory.getLogger(BatchOfferMerger.class);

	private final ProductRepository repository;
	private final PriceAggregationService priceAggregation;

	/**
	 * @param repository       product repository, giving the realtime states
	 * @param priceAggregation price aggregation of the standard chain (stateless)
	 */
	BatchOfferMerger(ProductRepository repository, PriceAggregationService priceAggregation) {
		this.repository = repository;
		this.priceAggregation = priceAggregation;
	}

	/**
	 * Applies the realtime offers written since the load to a page of batch products, just before it is queued.
	 *
	 * @param page           products about to be queued for full indexation
	 * @param loadedVersions {@code lastChange} of each product when the batch loaded it; a product missing from it is
	 *                       compared with its current {@code lastChange}
	 * @return how many products got realtime offers, and how many of them were merged with offers of the batch
	 */
	Result apply(List<Product> page, Map<Product, Long> loadedVersions) {
		Map<Long, OfferState> newer = repository.newerOfferStates(page,
				product -> loadedVersion(product, loadedVersions));
		int refreshed = 0;
		int merged = 0;
		for (Product product : page) {
			OfferState state = product == null || product.getId() == null ? null : newer.get(product.getId());
			if (state == null) {
				continue;
			}
			long loaded = loadedVersion(product, loadedVersions);
			List<AggregatedPrice> batchOffers = offersAddedSince(product, loaded);
			List<AggregatedPrice> batchFeedOffers = feedOffersAddedSince(product, loaded);
			if (batchOffers.isEmpty() && batchFeedOffers.isEmpty()) {
				product.setPrice(state.price());
				product.setOffersCount(state.offersCount());
			} else if (mergeOffers(product, state, batchOffers, batchFeedOffers)) {
				merged++;
			}
			product.setLastChange(Math.max(product.getLastChange(), state.lastChange()));
			refreshed++;
		}
		return new Result(refreshed, merged);
	}

	/**
	 * Puts the batch offers into a copy of the realtime prices and recomputes them. When the aggregation fails, the
	 * realtime offers are kept and the batch ones are lost until the next batch: never the realtime ones.
	 *
	 * @return {@code true} when the offers were merged
	 */
	private boolean mergeOffers(Product product, OfferState state, List<AggregatedPrice> batchOffers,
			List<AggregatedPrice> batchFeedOffers) {
		AggregatedPrices prices = copyOf(state.price());
		batchOffers.forEach(prices::addOffer);
		// Kept apart as the batch kept them: candidates to the display in mode on only (GOU-4803)
		batchFeedOffers.forEach(offer -> prices.forMarketToUpdate(offer.getMarket()).getFeedOffers().add(offer));
		product.setPrice(prices);
		try {
			priceAggregation.onProduct(product, null);
			return true;
		} catch (AggregationSkipException | RuntimeException e) {
			LOGGER.error("Cannot merge the batch offers of product {} with its realtime offers, realtime offers kept",
					product.getId(), e);
			product.setPrice(state.price());
			product.setOffersCount(state.offersCount());
			return false;
		}
	}

	/**
	 * @param product        a batch product
	 * @param loadedVersions {@code lastChange} of each product at load time
	 * @return the {@code lastChange} the product was loaded with
	 */
	private static long loadedVersion(Product product, Map<Product, Long> loadedVersions) {
		Long loaded = loadedVersions.get(product);
		return loaded == null ? product.getLastChange() : loaded;
	}

	/**
	 * @param product a batch product
	 * @param loaded  its {@code lastChange} at load time
	 * @return its offers of every market dated after its load: the offers the batch added
	 */
	static List<AggregatedPrice> offersAddedSince(Product product, long loaded) {
		return addedSince(product, AggregatedPrices::getOffers, loaded);
	}

	/**
	 * @param product a batch product
	 * @param loaded  its {@code lastChange} at load time
	 * @return its offers kept for the other feeds of their name ({@code price.feedOffers}, GOU-4803) dated after its
	 *         load
	 */
	static List<AggregatedPrice> feedOffersAddedSince(Product product, long loaded) {
		return addedSince(product, AggregatedPrices::getFeedOffers, loaded);
	}

	private static List<AggregatedPrice> addedSince(Product product,
			Function<AggregatedPrices, Set<AggregatedPrice>> offers, long loaded) {
		if (product.getPrice() == null) {
			return List.of();
		}
		return product.getPrice().everyMarket().stream().map(offers).filter(Objects::nonNull).flatMap(Set::stream)
				.filter(offer -> offer != null && offer.getTimeStamp() != null && offer.getTimeStamp() > loaded)
				.toList();
	}

	/**
	 * Copies the collections the price aggregation changes in place, for every market: the realtime prices may be
	 * those of a product still in the indexation queue.
	 *
	 * @param prices realtime prices
	 * @return an independent copy (offers themselves are shared)
	 */
	static AggregatedPrices copyOf(AggregatedPrices prices) {
		AggregatedPrices copy = new AggregatedPrices();
		copyInto(copy, prices);
		if (prices.getMarkets() != null) {
			prices.getMarkets().forEach((market, source) -> {
				MarketPrices target = (MarketPrices) copy.forMarketToUpdate(market);
				copyInto(target, source);
				target.setOffersCount(source.getOffersCount());
			});
		}
		return copy;
	}

	private static void copyInto(AggregatedPrices copy, AggregatedPrices prices) {
		if (prices.getOffers() != null) {
			copy.setOffers(new HashSet<>(prices.getOffers()));
		}
		if (prices.getFeedOffers() != null) {
			copy.setFeedOffers(new HashSet<>(prices.getFeedOffers()));
		}
		copy.setMinPrice(prices.getMinPrice());
		if (prices.getNewPricehistory() != null) {
			copy.setNewPricehistory(new ArrayList<>(prices.getNewPricehistory()));
		}
		if (prices.getOccasionPricehistory() != null) {
			copy.setOccasionPricehistory(new ArrayList<>(prices.getOccasionPricehistory()));
		}
		if (prices.getNewMerchantPricehistory() != null) {
			copy.setNewMerchantPricehistory(new ArrayList<>(prices.getNewMerchantPricehistory()));
		}
		if (prices.getOccasionMerchantPricehistory() != null) {
			copy.setOccasionMerchantPricehistory(new ArrayList<>(prices.getOccasionMerchantPricehistory()));
		}
		if (prices.getTrends() != null) {
			copy.setTrends(new HashMap<>(prices.getTrends()));
		}
		if (prices.getConditions() != null) {
			copy.setConditions(new HashSet<>(prices.getConditions()));
		}
		if (prices.getDatasources() != null) {
			copy.setDatasources(new HashSet<>(prices.getDatasources()));
		}
		if (prices.getOfferFeedKeys() != null) {
			copy.setOfferFeedKeys(new HashSet<>(prices.getOfferFeedKeys()));
		}
		if (prices.getLastOfferSeen() != null) {
			copy.setLastOfferSeen(new HashMap<>(prices.getLastOfferSeen()));
		}
	}

	/**
	 * @param refreshed products that got realtime offers
	 * @param merged    among them, products whose batch offers were merged with the realtime ones
	 */
	record Result(int refreshed, int merged) {
	}
}
