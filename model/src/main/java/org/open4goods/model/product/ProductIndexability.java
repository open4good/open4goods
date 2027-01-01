package org.open4goods.model.product;

import java.time.Duration;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.stream.Stream;

import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.MarketPriceFields;
import org.open4goods.model.price.OfferValidity;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * The single rule deciding whether a product page may be indexed by search engines (decision D2, GOU-2705).
 *
 * <p>A product page is indexable when the product has at least one active offer <b>or</b> an ImpactScore the site
 * shows:</p>
 * <ul>
 *   <li>an offer is active when its timestamp is no older than the maximum offer age (GOU-1385); an offer without
 *       timestamp cannot be proven fresh and is not active;</li>
 *   <li>an ImpactScore is shown when it belongs to the vertical's current methodology (design
 *       {@code docs/impactscore/v2-design.md}, section 4.2): once a vertical switches to V2 (GOU-1889), only a V2
 *       score counts; in version 3, a V2 score counts too until the batch.</li>
 * </ul>
 * <p>That is the rule of the French site ({@link ProductIndexRule#OFFER_OR_SCORE}). Each edition has its own
 * {@link ProductIndexRule}, on the offers of its market (ADR 0025).</p>
 * <p>The product sitemap lists only indexable products and the front-api exposes the same answer to the product
 * page, which renders {@code noindex, follow} otherwise. Vertical-level rules (disabled vertical, uncategorised or
 * excluded product) stay with their callers.</p>
 */
public final class ProductIndexability {

	/**
	 * Source fields {@link #shownImpactScore} reads, with the offers count of every market. A partial read of a product
	 * that shows its ImpactScore asks for all of them, and for {@code vertical}: without one, the rule reads a score of
	 * version 1 or a product without offers, and hides the score (GOU-5874).
	 */
	public static final List<String> SHOWN_IMPACT_SCORE_FIELDS = Stream.concat(
			Stream.of("scores.ECOSCORE", "impactScoreMeta.methodologyVersion", "impactScoreMeta.methodologyRevision"),
			Stream.of(Market.values()).map(market -> MarketPriceFields.path(market, MarketPriceFields.OFFERS_COUNT)))
			.toList();

	private ProductIndexability() {
	}

	/**
	 * Whether a product page may be indexed in an edition, by the rule of that edition and the offers of its market. An
	 * offer without market belongs to France ({@link AggregatedPrice#getMarket()}): it opens no other edition.
	 *
	 * @param product     product to check, may be {@code null}
	 * @param vertical    the product's vertical, {@code null} when unknown
	 * @param rule        rule of the edition
	 * @param market      market of the edition
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return {@code true} when the product meets the rule
	 */
	public static boolean isIndexable(Product product, VerticalConfig vertical, ProductIndexRule rule, Market market,
			long nowMillis, Duration maxOfferAge) {
		boolean offered = hasActiveOffer(product, market, nowMillis, maxOfferAge);
		boolean scored = shownImpactScore(product, vertical) != null;
		return switch (rule) {
			case OFFER_OR_SCORE -> offered || scored;
			case OFFER_AND_SCORE -> offered && scored && vertical != null && vertical.getImpactScoreConfig() != null
					&& vertical.getImpactScoreConfig().isAtLeastV2();
		};
	}

	/**
	 * Whether an offer is active.
	 *
	 * @param offer       offer to check, may be {@code null}
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return {@code true} when the offer has a timestamp no older than {@code maxOfferAge}, or an
	 *         {@link AggregatedPrice#getExpiresAt()} after {@code nowMillis} ({@link OfferValidity})
	 */
	public static boolean isActiveOffer(AggregatedPrice offer, long nowMillis, Duration maxOfferAge) {
		return OfferValidity.isValid(offer,
				nowMillis - Objects.requireNonNull(maxOfferAge, "maxOfferAge").toMillis(), nowMillis);
	}

	/**
	 * Whether a product has at least one active offer on a market.
	 *
	 * @param product     product to check, may be {@code null}
	 * @param market      market of the offers
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return {@code true} when one of the indexed offers of the market is active
	 */
	public static boolean hasActiveOffer(Product product, Market market, long nowMillis, Duration maxOfferAge) {
		return activeOffersCount(product, market, nowMillis, maxOfferAge) > 0;
	}

	/**
	 * Number of active offers of a product on a market.
	 *
	 * @param product     product to check, may be {@code null}
	 * @param market      market of the offers
	 * @param nowMillis   current instant, epoch milliseconds
	 * @param maxOfferAge maximum age of an active offer
	 * @return the number of indexed offers of the market that are active
	 */
	public static int activeOffersCount(Product product, Market market, long nowMillis, Duration maxOfferAge) {
		AggregatedPrices prices = product == null ? null : product.getPrice();
		Collection<AggregatedPrice> offers = prices == null ? null : prices.forMarket(market).getOffers();
		return offers == null ? 0
				: (int) offers.stream().filter(offer -> isActiveOffer(offer, nowMillis, maxOfferAge)).count();
	}

	/**
	 * The product's ImpactScore when the site shows it, that is when it belongs to the vertical's current methodology.
	 *
	 * @param product  product to read, may be {@code null}
	 * @param vertical the product's vertical, {@code null} when unknown (no methodology rule applied)
	 * @return the ECOSCORE score, or {@code null} when absent or not current
	 *         ({@link ImpactScoreConfig#isCurrentMethodology(ImpactScoreConfig, Product)})
	 */
	public static Score shownImpactScore(Product product, VerticalConfig vertical) {
		if (product == null || product.getScores() == null) {
			return null;
		}
		ImpactScoreConfig impactScoreConfig = vertical == null ? null : vertical.getImpactScoreConfig();
		return ImpactScoreConfig.isCurrentMethodology(impactScoreConfig, product)
				? product.ecoscore()
				: null;
	}
}
