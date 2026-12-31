package org.open4goods.model.product;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.commons.lang3.builder.EqualsBuilder;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.OfferValidity;

/**
 * Computes the offers that the joined pages of a product carry for each other (ADR 0027, section 3), for the batch and
 * for the pass of the api between two batches.
 */
public final class TwinOffers {

	/**
	 * An offer that expires within this time is already left out: nothing expires in a copy between two passes. Must
	 * stay well above the interval of the pass.
	 */
	public static final Duration EXPIRY_MARGIN = Duration.ofMinutes(30);

	/**
	 * Age from which a copied date is renewed when the twin was seen again since. Below it, the copy says the same as
	 * the source for every reader: the lowest age limit is 24 h (headline offer of the Google CSS feed), the other one
	 * 48 h. So an offer seen again without any other change is not written at each feed read.
	 */
	public static final Duration RENEWAL_AGE = Duration.ofHours(12);

	/** Order of the stored offers: the display order, then the GTIN, so that two computations compare. */
	private static final Comparator<AggregatedPrice> ORDER = AggregatedPrice.DISPLAY_ORDER
			.thenComparing(AggregatedPrice::getGtin);

	/** What separates a stored copy from the computed one. */
	public enum Difference {
		/** Nothing to write. */
		NONE,
		/** Same offers, but one of them was seen again and its copied date is old. */
		RENEWED,
		/** An offer came, left or changed. */
		CHANGED
	}

	private TwinOffers() {
	}

	/**
	 * Joined pages of the given ones, by the GTINs stored on them.
	 *
	 * @param pages pages with or without {@link ProductModelGroup}
	 * @return the groups of at least two GTINs. Fewer pages than GTINs: the others are not among {@code pages}, or
	 *         carry another list
	 */
	public static Map<List<String>, List<Product>> groups(Collection<Product> pages) {
		Map<List<String>, List<Product>> groups = new LinkedHashMap<>();
		for (Product page : pages) {
			ProductModelGroup group = page.getModelGroup();
			if (group != null && group.getGtins() != null && group.getGtins().size() > 1) {
				groups.computeIfAbsent(group.getGtins(), gtins -> new ArrayList<>()).add(page);
			}
		}
		return groups;
	}

	/**
	 * Offers that a page must carry for its twins. A twin excluded from the catalogue since the batch gives none, and an
	 * offer out of stock is not copied: it would become the best price of a page that has offers in stock (GOU-5853).
	 * It stays on its own page.
	 *
	 * @param page        a page of the group
	 * @param group       the pages of the group, {@code page} included
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return by market, the offers with a price, not out of stock, that stay active for {@link #EXPIRY_MARGIN};
	 *         {@code null} without any
	 */
	public static Map<Market, TwinPrices> of(Product page, List<Product> group, long nowMillis, Duration maxOfferAge) {
		long seenSince = nowMillis - maxOfferAge.minus(EXPIRY_MARGIN).toMillis();
		// An offer valid by its expiresAt stays so for the margin too (GOU-5705)
		long validAt = nowMillis + EXPIRY_MARGIN.toMillis();
		Map<Market, List<AggregatedPrice>> offers = new EnumMap<>(Market.class);
		for (Product twin : group) {
			if (Objects.equals(twin.getId(), page.getId()) || twin.isExcluded() || twin.getPrice() == null) {
				continue;
			}
			for (Market market : twin.getPrice().knownMarkets()) {
				activeOffers(twin.getPrice().forMarket(market), market, seenSince, validAt).stream()
						.filter(offer -> offer.getStockStatus() != InStock.OUTOFSTOCK)
						.map(offer -> offer.forTwin(twin.gtin()))
						.forEach(offers.computeIfAbsent(market, key -> new ArrayList<>())::add);
			}
		}
		Map<Market, TwinPrices> twins = new EnumMap<>(Market.class);
		offers.forEach((market, copies) -> {
			if (!copies.isEmpty()) {
				copies.sort(ORDER);
				AggregatedPrice best = copies.getFirst();
				twins.put(market, new TwinPrices(
						new TwinPrices.MinPrice(best.getPrice(), best.getTimeStamp(), best.getProductState(),
								best.getExpiresAt()),
						copies.size(), copies.stream().map(AggregatedPrice::getProductState).filter(Objects::nonNull)
								.distinct().sorted().toList(),
						copies));
			}
		});
		return twins.isEmpty() ? null : twins;
	}

	/**
	 * @param page        a page
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return whether the page has an active offer of its own on a market
	 */
	public static boolean hasOwnOffer(Product page, long nowMillis, Duration maxOfferAge) {
		AggregatedPrices prices = page.getPrice();
		long seenSince = nowMillis - maxOfferAge.toMillis();
		return prices != null && prices.knownMarkets().stream()
				.anyMatch(market -> !activeOffers(prices.forMarket(market), market, seenSince, nowMillis).isEmpty());
	}

	/**
	 * Tells whether a stored copy must be written again. After the write, or without it, each copied offer has the date
	 * of its source or is younger than {@link #RENEWAL_AGE}.
	 *
	 * @param stored    copy stored on the page, may be {@code null}
	 * @param computed  result of {@link #of}, may be {@code null}
	 * @param nowMillis current instant, epoch milliseconds
	 * @return the difference
	 */
	public static Difference difference(Map<Market, TwinPrices> stored, Map<Market, TwinPrices> computed,
			long nowMillis) {
		Map<Market, TwinPrices> before = stored == null ? Map.of() : stored;
		Map<Market, TwinPrices> after = computed == null ? Map.of() : computed;
		if (!before.keySet().equals(after.keySet())) {
			return Difference.CHANGED;
		}
		Difference difference = Difference.NONE;
		for (Map.Entry<Market, TwinPrices> entry : after.entrySet()) {
			List<AggregatedPrice> old = before.get(entry.getKey()).offers();
			List<AggregatedPrice> current = entry.getValue().offers();
			if (old == null || old.size() != current.size()) {
				return Difference.CHANGED;
			}
			for (int i = 0; i < current.size(); i++) {
				if (!sameOffer(old.get(i), current.get(i))) {
					return Difference.CHANGED;
				}
				long copied = old.get(i).getTimeStamp();
				if (current.get(i).getTimeStamp() > copied && nowMillis - copied > RENEWAL_AGE.toMillis()) {
					difference = Difference.RENEWED;
				}
			}
		}
		return difference;
	}

	/** Same offer whatever its dates, unless the source went back to an older one: the copy would outlive it. */
	private static boolean sameOffer(AggregatedPrice stored, AggregatedPrice computed) {
		return stored.getTimeStamp() != null && stored.getTimeStamp() <= computed.getTimeStamp()
				&& EqualsBuilder.reflectionEquals(stored, computed, "timeStamp", "importedAt");
	}

	/** Offers of the market with a price, valid ({@link OfferValidity}) for a seen date or an end of validity. */
	static List<AggregatedPrice> activeOffers(AggregatedPrices prices, Market market, long seenSince,
			long validAt) {
		return prices.getOffers() == null ? List.of() : prices.getOffers().stream()
				.filter(offer -> offer.getMarket() == market && offer.getPrice() != null)
				.filter(offer -> OfferValidity.isValid(offer, seenSince, validAt))
				.toList();
	}
}
