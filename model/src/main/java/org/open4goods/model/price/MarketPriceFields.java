package org.open4goods.model.price;

import java.util.Set;

import org.open4goods.model.localization.Market;

/**
 * Index path of a price field for a market (ADR 0025, section 4). The French market is at the root ({@code offersCount},
 * {@code price.*}), every other one under {@code price.markets.<MARKET>}. No query writes the path of a market by hand.
 *
 * <p>Only {@link #OFFERS_COUNT}, {@link #CONDITIONS}, {@link #MIN_PRICE}, {@link #MIN_PRICE_TIMESTAMP},
 * {@link #MIN_PRICE_EXPIRES_AT} and {@link #MIN_PRICE_CONDITION} are indexed for the other markets. A product without offer on a market has no field there:
 * a query on "no offer" or "at most one offer" must match the missing {@link #OFFERS_COUNT} too.
 */
public final class MarketPriceFields {

	/** Number of offers. */
	public static final String OFFERS_COUNT = "offersCount";

	/** Conditions of the offers. */
	public static final String CONDITIONS = "price.conditions";

	/** Best price. */
	public static final String MIN_PRICE = "price.minPrice.price";

	/** Date the offer of the best price was seen. */
	public static final String MIN_PRICE_TIMESTAMP = "price.minPrice.timeStamp";

	/**
	 * End of validity of the offer of the best price (GOU-5705, {@link OfferValidity}): absent unless it stays valid
	 * beyond 2 days.
	 */
	public static final String MIN_PRICE_EXPIRES_AT = "price.minPrice.expiresAt";

	/** Condition of the offer of the best price. */
	public static final String MIN_PRICE_CONDITION = "price.minPrice.productState";

	/** Offers, in {@code _source} only: for the source filter of a read. */
	public static final String OFFERS = "price.offers";

	private static final String PRICE_PREFIX = "price.";

	private static final String MARKETS_PREFIX = "price.markets.";

	/** Offers of the other joined pages of the product (ADR 0027): {@code Product.modelGroup.twins}. */
	public static final String TWINS = "modelGroup.twins";

	/** Fields that cover the offers of every market: same path whatever the market. */
	private static final Set<String> EVERY_MARKET = Set.of("price.datasources", "price.offerFeedKeys");

	private MarketPriceFields() {
	}

	/**
	 * @param market market read, {@code null} read as France
	 * @param field  path of the field for the French market
	 * @return the path of the same field for the market; the field itself for France, for a field that is not a price
	 *         field, and for {@code price.datasources} and {@code price.offerFeedKeys}, which cover every market
	 */
	public static String path(Market market, String field) {
		if (field == null || Market.orDefault(market) == Market.FR) {
			return field;
		}
		if (OFFERS_COUNT.equals(field)) {
			return MARKETS_PREFIX + market.name() + "." + OFFERS_COUNT;
		}
		if (!field.startsWith(PRICE_PREFIX) || field.startsWith(MARKETS_PREFIX) || EVERY_MARKET.contains(field)) {
			return field;
		}
		return MARKETS_PREFIX + market.name() + "." + field.substring(PRICE_PREFIX.length());
	}

	/**
	 * @param market market read, {@code null} read as France
	 * @param field  {@link #OFFERS_COUNT}, {@link #CONDITIONS} or one of the {@code MIN_PRICE} fields
	 * @return the path of the same field in the offers copied from the twins of the page ({@code TwinPrices})
	 */
	public static String twinsPath(Market market, String field) {
		return TWINS + "." + Market.orDefault(market).name() + "."
				+ (field.startsWith(PRICE_PREFIX) ? field.substring(PRICE_PREFIX.length()) : field);
	}
}
