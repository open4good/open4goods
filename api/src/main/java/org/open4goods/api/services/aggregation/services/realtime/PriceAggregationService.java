
package org.open4goods.api.services.aggregation.services.realtime;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.Period;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.attribute.SourcedAttribute;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.OfferValidity;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductNature;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributeTitleExtractionConfig;
import org.open4goods.model.vertical.PriceOutliersConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;

/**
 * Aggregates pricing information from all contributing {@link DataFragment}s
 * into a consolidated {@link AggregatedPrices} structure on the product.
 *
 * <p>Processing steps:
 * <ol>
 *   <li>On a product of a vertical, keep no offer from a fragment whose own category is a spare part or accessory
 *       category ({@link #dropOfferOfAnotherNature}, GOU-4682), and remove the stored offer of that row.</li>
 *   <li>Drop the offers whose title gives another value than their product, for an attribute whose
 *       {@code titleExtraction} has {@code excludeMismatchedOffers} ({@link #dropMismatchedOffers}, GOU-4045).</li>
 *   <li>Remove from the price histories the entries of each offer dropped by the two steps above: same datasource,
 *       same price ({@link #purgeHistory}, GOU-4682), so that the history repairs itself.</li>
 *   <li>Add the fragment's price to the product's offer set, unless the
 *       fragment is explicitly out of stock (merchants such as Back Market
 *       publish placeholder prices, e.g. 1 EUR, on out-of-stock rows). Such a
 *       fragment removes the stored offer of its row, its history kept
 *       ({@link #dropOfferOutOfStock}, GOU-4896).</li>
 *   <li>Record per condition when an offer was last seen
 *       ({@link AggregatedPrices#getLastOfferSeen()}), kept after the offers expire.</li>
 *   <li>Filter out offers older than {@code ProductRepository.VALID_UNTIL_DURATION}, and those older than the last
 *       valid read of their feed when {@link OfferExpiryByFeedRead} is on (GOU-4803).</li>
 *   <li>Keep one offer per (datasource, product-state) pair: among the offers of the
 *       latest feed run of the pair (seen within {@link #FEED_RUN_WINDOW} of its most
 *       recent offer), the lowest price, the most recent one on equal prices. An offer
 *       of an earlier run is superseded, even when it was cheaper. In dry run and on (GOU-4803), the current offer
 *       of each other feed of the pair is kept in {@code price.feedOffers}, never shown: a shadow for the measure in
 *       dry run, candidates again at the next aggregation in mode on. An offer read outside a feed pass replaces, in
 *       these two modes, the one its feed gave to the pair, and competes as part of the last pass
 *       ({@link #addReadOffer}, GOU-5438).</li>
 *   <li>On a product of a vertical, drop the aberrant offers: facade, high and low prices against the median of the
 *       other offers of the same condition ({@link #dropOutlierOffers}, GOU-4683), and purge their history
 *       entries.</li>
 *   <li>Compute the estimated nudger contribution for each offer.</li>
 *   <li>Update min-price, offer count, and available product conditions.</li>
 *   <li>Maintain and trim a price history per condition bucket, new and second-hand
 *       (used and refurbished together, {@link ProductCondition#bucket()}), max 2 years,
 *       one entry per day, computed trends, each entry with the datasource
 *       of its price. A bucket without offer keeps its trimmed history but
 *       loses its trend.</li>
 *   <li>For a product of a vertical, maintain the price history of each merchant
 *       ({@link MerchantPriceHistory}, GOU-3211): an entry per price change of
 *       each datasource, whether its offer is the best one or not.</li>
 * </ol>
 *
 * <p>All of it is done market by market (ADR 0025, section 4, GOU-4375): the offers are separated first, so that an
 * offer is only ever compared with offers of its own market. A fragment whose source is declared for a second market
 * gives a second offer there ({@link #addSecondMarketOffers}, GOU-5237), kept only on the products of the declared
 * verticals; each market then chooses its own offer of the merchant.
 *
 * <p>The price history of a condition is limited to {@link #PRICE_HISTORY_MAX_AGE}.
 */
public class PriceAggregationService extends AbstractAggregationService {

	/** Age above which an entry leaves the price history. */
	private static final Period PRICE_HISTORY_MAX_AGE = Period.ofYears(2);

	/** Average percent reversed to Nudger by affiliation platforms. */
	private static final double averageAffiliationRatio = 0.05;

	/** Ratio used to estimate benefits from revenue. */
	private static final double incomesToBenefitsRatio = 0.75;

	/** Percent of benefits reversed to the collective. */
	private static final double percentBenefitsReversed = 0.1;

	/**
	 * Offers of a (datasource, product-state) pair seen within this window of its most recent offer belong to the
	 * same feed run. Feeds are indexed once a day ({@code feed.indexation.cron}, 23:13) and the batch completions
	 * (Amazon offers) once a day: one run of a datasource lasts a few hours, and the previous run is about a day
	 * older. Within a run, several rows of a datasource (sellers, listings) compete and the lowest price wins;
	 * across runs, the latest run supersedes the earlier one. A feed read again between two passes opens no run
	 * ({@link #runAt}, GOU-5438).
	 */
	static final long FEED_RUN_WINDOW = Duration.ofHours(12).toMillis();


	/** Reads the attribute values of the offer titles; {@code null} when no offer is dropped for its title. */
	private final AttributeRealtimeAggregationService titleReader;

	/** Expiry of offers by feed read (GOU-4803), {@link OfferExpiryByFeedRead#OFF} by default. */
	private final OfferExpiryByFeedRead feedReadExpiry;

	/**
	 * Whether an offer whose {@code expiresAt} is in the future stays valid past
	 * {@code ProductRepository.VALID_UNTIL_DURATION} ({@link OfferValidity}, GOU-5705). {@code false} applies the 2 days
	 * to every offer, as the expired price sweep does while the expiry by feed read is off.
	 */
	private final boolean honourExpiresAt;

	/**
	 * Builds a price aggregation that drops no offer for its title.
	 *
	 * @param logger logger dedicated to aggregation diagnostics
	 */
	public PriceAggregationService(final Logger logger) {
		this(logger, null);
	}

	/**
	 * Builds a price aggregation that drops the offers whose title gives another value than their product
	 * ({@link #dropMismatchedOffers}), where the configuration of the attribute asks for it.
	 *
	 * @param logger      logger dedicated to aggregation diagnostics
	 * @param titleReader reads an attribute in the offer titles, as the attribute aggregation does; {@code null}
	 *                    drops no offer
	 */
	public PriceAggregationService(final Logger logger, final AttributeRealtimeAggregationService titleReader) {
		this(logger, titleReader, OfferExpiryByFeedRead.OFF);
	}

	/**
	 * Builds a price aggregation that also applies the expiry of offers by feed read (GOU-4803).
	 *
	 * @param logger         logger dedicated to aggregation diagnostics
	 * @param titleReader    reads an attribute in the offer titles; {@code null} drops no offer for its title
	 * @param feedReadExpiry expiry of offers by feed read, {@code null} read as {@link OfferExpiryByFeedRead#OFF}
	 */
	public PriceAggregationService(final Logger logger, final AttributeRealtimeAggregationService titleReader,
			final OfferExpiryByFeedRead feedReadExpiry) {
		this(logger, titleReader, feedReadExpiry, true);
	}

	/**
	 * Builds a price aggregation that may ignore the {@code expiresAt} of the offers (GOU-5705).
	 *
	 * @param logger          logger dedicated to aggregation diagnostics
	 * @param titleReader     reads an attribute in the offer titles; {@code null} drops no offer for its title
	 * @param feedReadExpiry  expiry of offers by feed read, {@code null} read as {@link OfferExpiryByFeedRead#OFF}
	 * @param honourExpiresAt {@code false} drops every offer older than {@code ProductRepository.VALID_UNTIL_DURATION},
	 *                        whatever its {@code expiresAt}
	 */
	public PriceAggregationService(final Logger logger, final AttributeRealtimeAggregationService titleReader,
			final OfferExpiryByFeedRead feedReadExpiry, final boolean honourExpiresAt) {
		super(logger);
		this.titleReader = titleReader;
		this.feedReadExpiry = feedReadExpiry == null ? OfferExpiryByFeedRead.OFF : feedReadExpiry;
		this.honourExpiresAt = honourExpiresAt;
	}

	/**
	 * Whether an offer is still valid at {@code now} by its dates ({@link OfferValidity}): seen within
	 * {@code ProductRepository.VALID_UNTIL_DURATION}, or, unless {@link #honourExpiresAt} is off, with an
	 * {@code expiresAt} in the future.
	 */
	private boolean isValidAt(AggregatedPrice offer, long now) {
		return OfferValidity.isValid(offer.getTimeStamp(), honourExpiresAt ? offer.getExpiresAt() : null,
				now - ProductRepository.VALID_UNTIL_DURATION, now);
	}

	@Override
	public void onDataFragment(final DataFragment fragment, final Product aggregatedData, final VerticalConfig vConf) throws AggregationSkipException {

		unfollowFormerOffers(fragment, aggregatedData);
		if (isOffer(fragment)) {
			AggregatedPrice aggPrice = new AggregatedPrice(fragment);
			if (!dropOfferOfAnotherNature(fragment, aggPrice, aggregatedData, vConf)) {
				addReadOffer(fragment, aggPrice, aggregatedData);
				addSecondMarketOffers(fragment, aggPrice, aggregatedData);
			}
		} else {
			dedicatedLogger.debug("Data fragment {} carries no offer (no price, price 0 or out of stock), skipping its price", fragment);
			dropOfferOutOfStock(fragment, aggregatedData);
		}

		onProduct(aggregatedData, vConf);
	}

	/**
	 * Takes the longer validity away from the offers that the feeds of a fragment gave its product before it (GOU-5708,
	 * ADR 0030). An offer lives past 2 days by its {@code expiresAt} because its unchanged line is skipped. A line of
	 * its datasource configuration read since for the same product means that it was not: the offer is replaced by this
	 * fragment, or its line changed and left it there (out of stock on another URL, another condition, another
	 * language). It then lives 2 days after it was seen, as before, unless a read gives it again.
	 *
	 * @param fragment the incoming data fragment
	 * @param data     its product
	 */
	private static void unfollowFormerOffers(final DataFragment fragment, final Product data) {
		String group = FeedKeys.datasourceConfigName(fragment.getFeedKey());
		if (group == null) {
			return;
		}
		data.getPrice().everyMarket().stream().flatMap(PriceAggregationService::shownAndFeedOffers)
				.filter(offer -> offer.getExpiresAt() != null && offer.getTimeStamp() != null
						&& offer.getTimeStamp() < fragment.getLastIndexationDate()
						&& group.equals(FeedKeys.datasourceConfigName(offer.getFeedKey())))
				.forEach(offer -> offer.setExpiresAt(null));
	}

	/**
	 * Tells whether a fragment becomes an offer of its product: it has a non-zero price and is not explicitly out
	 * of stock. Also used to date the last offer of each datasource ({@code DatasourceOfferActivityService}).
	 *
	 * @param fragment the incoming data fragment
	 * @return true when {@link #onDataFragment} adds the fragment's price to the product offers
	 */
	public static boolean isOffer(final DataFragment fragment) {
		return fragment != null
				&& fragment.hasPrice()
				&& fragment.getPrice().getPrice() != 0.0
				&& fragment.getInStock() != InStock.OUTOFSTOCK;
	}

	/**
	 * Tells whether the prices of a product say what a fragment says (GOU-5707): aggregating it again would change
	 * nothing. To be asked once every fragment of the product is aggregated, since each one can replace the offer of
	 * another ({@link #currentOffer}).
	 *
	 * @param fragment an aggregated fragment
	 * @param data     its product
	 * @return for a fragment that is an offer ({@link #isOffer}), whether the offer shown for its merchant and condition
	 *         is its own; otherwise, whether the product shows no offer of its merchant in its condition, or in any
	 *         condition when it gives none
	 */
	public static boolean showsFragment(final DataFragment fragment, final Product data) {
		if (isOffer(fragment)) {
			AggregatedPrice own = new AggregatedPrice(fragment);
			return data.getPrice().forMarket(fragment.getMarket()).getOffers().stream()
					.anyMatch(shown -> isSameRead(shown, own));
		}
		return data.getPrice().everyMarket().stream().flatMap(prices -> prices.getOffers().stream())
				.noneMatch(shown -> Objects.equals(shown.getDatasourceName(), fragment.getDatasourceName())
						&& (fragment.getProductState() == null || shown.getProductState() == fragment.getProductState()));
	}

	/** Whether two offers come from the same read of the same row; {@code Price.equals} ignores the date. */
	private static boolean isSameRead(AggregatedPrice a, AggregatedPrice b) {
		return Objects.equals(a.getTimeStamp(), b.getTimeStamp()) && Objects.equals(a.getPrice(), b.getPrice())
				&& a.getCurrency() == b.getCurrency() && a.getProductState() == b.getProductState()
				&& Objects.equals(a.getDatasourceName(), b.getDatasourceName())
				&& Objects.equals(a.getFeedKey(), b.getFeedKey()) && Objects.equals(a.getUrl(), b.getUrl());
	}


	/**
	 * Gives the offer of a row on the other markets its source is declared for ({@link DataFragment#getSecondMarkets()},
	 * GOU-5237). A row out of stock by its quantity, still shown on its home market, gives none and removes the one it
	 * gave before: the stock of such an offer is only said to be unknown. Nothing converts a price: a market with another
	 * currency gets none. The vertical of the product is checked at each computation ({@link #refreshPrices}).
	 *
	 * @param fragment the incoming data fragment
	 * @param offer    its offer on its home market
	 * @param data     the product, its offers updated in place
	 */
	private void addSecondMarketOffers(DataFragment fragment, AggregatedPrice offer, Product data) {
		for (SecondMarket second : fragment.getSecondMarkets()) {
			if (offer.getStockStatus() == InStock.OUTOFSTOCK) {
				removeRow(data.getPrice().forMarket(second.market()),
						stored -> stored.getHomeMarket() != null && Objects.equals(stored.getUrl(), offer.getUrl())
								&& Objects.equals(stored.getDatasourceName(), offer.getDatasourceName())
								&& seenAt(stored) <= seenAt(offer));
			} else if (offer.getCurrency() == second.market().currency()) {
				addReadOffer(fragment, offer.forSecondMarket(second), data);
			}
		}
	}

	/**
	 * Adds the offer of a fragment to the prices of its market. In dry run and on, where the offer of each feed is
	 * stored, a read outside a feed pass (GOU-5438) corrects what its feed gave to the (datasource, condition) pair:
	 * <ul>
	 *   <li>read outside a pass, the offer replaces those its feed gave before that read, whether the price goes up or
	 *       down (the rows of the read itself still compete), and carries the date of the last run of the pair
	 *       ({@link AggregatedPrice#getLastPassSeenAt()}): it competes with the offers of the other feeds seen in that
	 *       run, without moving their window ({@link #runAt});</li>
	 *   <li>read in a pass, the offer replaces those its feed gave outside a pass, and the pair is chosen again among the
	 *       offers of every feed: one of them may have hidden the offer another feed gave in the same pass.</li>
	 * </ul>
	 * Off, the offers of the other feeds are not known: the offer is added as any other.
	 *
	 * @param fragment the incoming data fragment
	 * @param offer    its offer on one market
	 * @param data     the product, its offers updated in place
	 */
	private void addReadOffer(DataFragment fragment, AggregatedPrice offer, Product data) {
		if (feedReadExpiry.storesOfferPerFeed() && offer.getFeedKey() != null) {
			AggregatedPrices prices = data.getPrice().forMarketToUpdate(offer.getMarket());
			String pair = pricMerchanteKey(offer);
			Predicate<AggregatedPrice> samePair = stored -> pair.equals(pricMerchanteKey(stored));
			Predicate<AggregatedPrice> sameFeed = samePair.and(stored -> offer.getFeedKey().equals(stored.getFeedKey()));
			Long readStartedAt = fragment.getOffPassReadStartedAt();
			if (readStartedAt == null) {
				if (removeRow(prices, sameFeed.and(stored -> stored.getLastPassSeenAt() != null
						&& seenAt(stored) <= seenAt(offer)))) {
					poolFeedOffers(prices, pair::equals);
				}
			} else {
				offer.setLastPassSeenAt(shownAndFeedOffers(prices)
						.filter(samePair.and(stored -> stored.inMainLanguage() == offer.inMainLanguage()))
						.mapToLong(PriceAggregationService::runAt).max().orElse(0L));
				removeRow(prices, sameFeed.and(stored -> seenAt(stored) < readStartedAt));
			}
		}
		data.getPrice().addOffer(offer);
	}

	/** @return the shown offers of a market and those kept for its other feeds */
	private static Stream<AggregatedPrice> shownAndFeedOffers(AggregatedPrices prices) {
		return Stream.of(prices.getOffers(), prices.getFeedOffers()).filter(Objects::nonNull).flatMap(Set::stream);
	}

	/** Removes the offers of a row from the offers of a market and from those kept for its other feeds. */
	private static boolean removeRow(AggregatedPrices prices, Predicate<AggregatedPrice> row) {
		boolean removed = prices.getOffers().removeIf(row);
		if (prices.getFeedOffers() != null) {
			removed |= prices.getFeedOffers().removeIf(row);
		}
		return removed;
	}

	/**
	 * Removes the stored offers of a row now explicitly out of stock (GOU-4896), from {@code price.offers} and
	 * {@code price.feedOffers} of every market: they would otherwise stay shown until they expire. Same row: same
	 * datasource and same url as stored by {@link AggregatedPrice}, seen no later than the fragment. Never by title:
	 * two sellers of a marketplace can share one. The price histories are kept, the price was real.
	 *
	 * @param fragment the incoming data fragment, any stock state
	 * @param data     the product, its offers updated in place
	 */
	private void dropOfferOutOfStock(DataFragment fragment, Product data) {
		String url = fragment == null ? null : fragment.affiliatedUrlIfPossible();
		if (url == null || fragment.getInStock() != InStock.OUTOFSTOCK) {
			return;
		}
		long readAt = fragment.getLastIndexationDate() == null ? Long.MAX_VALUE : fragment.getLastIndexationDate();
		Predicate<AggregatedPrice> sameRow = stored -> url.equals(stored.getUrl())
				&& Objects.equals(stored.getDatasourceName(), fragment.getDatasourceName()) && seenAt(stored) <= readAt;
		boolean removed = false;
		for (AggregatedPrices prices : data.getPrice().everyMarket()) {
			removed |= removeRow(prices, sameRow);
		}
		if (removed) {
			dedicatedLogger.info("Offer of {} removed from {}: its row is now out of stock", fragment.getDatasourceName(),
					data.gtin());
		}
	}

	/**
	 * Keeps no offer from a fragment whose own category ({@link DataFragment#getCategory()}) carries a spare part or
	 * accessory marker ({@link VerticalConfig#offerCategoryNature}, GOU-4682), on a product of a vertical. A merchant
	 * that gives the GTIN of a product to a row of another nature (Certideal: a "Batterie neuve" at 44.99 EUR filed
	 * under "APPAREILS ELECTRONIQUES | TELEPHONIE | BATTERIES NEUVES" on the iPhone 15 0195949036781) then no longer
	 * gives the best price. The category of the row decides, not those of the product. A product without vertical
	 * keeps every offer: its nature already says whether it is a spare part or an accessory.
	 *
	 * <p>The offers already stored for the row (same datasource, and same url or same title) are removed as well, in
	 * every market, and the history entries of the row are purged ({@link #purgeHistory}). The dropped offer is logged
	 * once, at INFO.
	 *
	 * @param fragment the incoming data fragment
	 * @param offer    the offer built from the fragment
	 * @param data     the product, its prices updated in place when the offer is dropped
	 * @param vConf    configuration of the vertical of the product
	 * @return true when the offer is dropped
	 */
	boolean dropOfferOfAnotherNature(DataFragment fragment, AggregatedPrice offer, Product data, VerticalConfig vConf) {
		if (data.getVertical() == null || vConf == null) {
			return false;
		}
		ProductNature nature = vConf.offerCategoryNature(fragment.getCategory());
		if (nature == null) {
			return false;
		}
		Predicate<AggregatedPrice> sameRow = stored -> Objects.equals(stored.getDatasourceName(), offer.getDatasourceName())
				&& (Objects.equals(stored.getUrl(), offer.getUrl())
						|| Objects.equals(stored.getOfferName(), offer.getOfferName()));
		for (AggregatedPrices prices : data.getPrice().everyMarket()) {
			List<AggregatedPrice> dropped = new ArrayList<>();
			dropped.add(offer);
			prices.getOffers().removeIf(stored -> {
				if (sameRow.test(stored)) {
					dropped.add(stored);
					return true;
				}
				return false;
			});
			// Its copies kept for the other feeds would come back (GOU-4803); never shown, their history is left alone
			if (prices.getFeedOffers() != null) {
				prices.getFeedOffers().removeIf(sameRow);
			}
			purgeHistory(prices, dropped);
		}
		dedicatedLogger.info("Offer of {} dropped from {}: its category {} is a {} category ({})",
				offer.getDatasourceName(), data.gtin(), fragment.getCategory(), nature, offer.getOfferName());
		return true;
	}

	/**
	 * Removes from the best price histories and the merchant histories of both conditions the entries of the given
	 * offers: same datasource and same price (GOU-4682). An entry left by an offer that is no longer kept would
	 * otherwise stay up to 2 years, and show a price the product never had. An entry without datasource (recorded
	 * before GOU-3000) is kept: its merchant is unknown.
	 *
	 * @param prices  the product prices, updated in place
	 * @param dropped the offers no longer kept
	 */
	static void purgeHistory(AggregatedPrices prices, Collection<AggregatedPrice> dropped) {
		if (dropped.isEmpty()) {
			return;
		}
		prices.setNewPricehistory(withoutEntriesOf(prices.getNewPricehistory(), dropped));
		prices.setOccasionPricehistory(withoutEntriesOf(prices.getOccasionPricehistory(), dropped));
		prices.setNewMerchantPricehistory(withoutEntriesOf(prices.getNewMerchantPricehistory(), dropped));
		prices.setOccasionMerchantPricehistory(withoutEntriesOf(prices.getOccasionMerchantPricehistory(), dropped));
	}

	/**
	 * @return the history without the entries of the dropped offers, or the history itself when it is null
	 */
	private static List<PriceHistory> withoutEntriesOf(List<PriceHistory> history, Collection<AggregatedPrice> dropped) {
		if (history == null) {
			return null;
		}
		return history.stream()
				.filter(entry -> entry == null || dropped.stream().noneMatch(offer -> entry.datasourceName() != null
						&& entry.datasourceName().equals(offer.getDatasourceName())
						&& entry.getPrice() != null && entry.getPrice().equals(offer.getPrice())))
				.collect(Collectors.toCollection(ArrayList::new));
	}

	@Override
	public void onProduct(Product data, VerticalConfig vConf) throws AggregationSkipException {
		refreshPrices(data, vConf, System.currentTimeMillis());
	}

	/**
	 * Same as {@link #refreshPrices(Product, VerticalConfig, long)} without a vertical: no offer is dropped for its
	 * title.
	 *
	 * @param data the product, updated in place
	 * @param now  current time, epoch millis
	 */
	public void refreshPrices(Product data, long now) {
		refreshPrices(data, null, now);
	}

	/**
	 * Recomputes the prices of a product from its offers, as of {@code now}: drops the offers whose title contradicts
	 * the product ({@link #dropMismatchedOffers}), then the offers older than
	 * {@code ProductRepository.VALID_UNTIL_DURATION} whose {@code expiresAt} is not in the future ({@link #isValidAt})
	 * or expired by a read of their feed ({@link OfferExpiryByFeedRead}),
	 * keeps one offer per (datasource, condition) pair ({@link #currentOffer}; in dry run and on, the current offer of
	 * each other feed of the pair goes to {@code price.feedOffers}, never shown), drops the aberrant ones ({@link #dropOutlierOffers}), then sets the best offer ({@code price.minPrice}, null when no offer is left),
	 * {@code offersCount}, the price history, the trends, {@code price.conditions}, {@code price.datasources} and
	 * {@code price.offerFeedKeys} (the feed keys of the kept offers, GOU-4802). It reads and writes
	 * {@code price} and {@code offersCount} only.
	 *
	 * <p>The offers are first separated by market ({@link AggregatedPrices#separateMarkets()}, GOU-4375), then each
	 * market is computed on its own, with its own offers count. Only {@code price.datasources} and
	 * {@code price.offerFeedKeys} cover them all. Each market has one currency and nothing converts a price.
	 *
	 * <p>An offer of a source of another market is dropped when the product is not in a vertical the source is declared
	 * for on this one ({@link AggregatedPrice#isDeclaredFor}, GOU-5237).
	 *
	 * <p>This is the whole of {@link #onProduct}, also replayed between two aggregations by the expired price sweep
	 * ({@code PriceExpirySweepService}, GOU-3099) on products whose best offer has expired.
	 *
	 * @param data  the product, updated in place
	 * @param vConf configuration of the vertical of the product, {@code null} to drop no offer for its title
	 * @param now   current time, epoch millis
	 */
	public void refreshPrices(Product data, VerticalConfig vConf, long now) {
		AggregatedPrices prices = data.getPrice();
		prices.separateMarkets();

		// Mode on: the offers of the other feeds of a datasource name are candidates as well (GOU-4803). Dry run computes
		// the shown offers from price.offers alone, but for the pairs read again since the last pass (GOU-5438). Off
		// always does
		if (feedReadExpiry.expiresOffers()) {
			prices.everyMarket().forEach(market -> poolFeedOffers(market, pair -> true));
		} else if (feedReadExpiry.storesOfferPerFeed()) {
			prices.everyMarket().forEach(market -> poolFeedOffers(market, pairsReadOutsideAPass(market)::contains));
		} else {
			prices.everyMarket().stream().flatMap(PriceAggregationService::shownAndFeedOffers)
					.forEach(offer -> offer.setLastPassSeenAt(null));
		}

		///////////////////
		// Filtering :
		//////////////////

		// Offers of another model than the product, by their title (GOU-4045)
		dropMismatchedOffers(data, vConf);

		for (Market market : prices.knownMarkets()) {
			refreshMarket(data, market, vConf, now);
		}
		prices.dropEmptyMarkets();
		prices.refreshDatasources();
	}

	/**
	 * {@link #refreshPrices(Product, VerticalConfig, long)} for the offers of one market.
	 */
	private void refreshMarket(Product data, Market market, VerticalConfig vConf, long now) {
		AggregatedPrices aggPrices = data.getPrice().forMarketToUpdate(market);

		// Offers of a source of another market, on a product outside its declared verticals (GOU-5237): checked each
		// time, as a product can change vertical
		removeRow(aggPrices, offer -> !offer.isDeclaredFor(data.getVertical()));

		// Remembering when an offer of each condition was last seen, before outdated offers are dropped
		recordLastOfferSeen(aggPrices);

		// Offers still valid, grouped by (provider, condition) pair
		final Map<String, List<AggregatedPrice>> offersByMerchant = new HashMap<>();

		for (final AggregatedPrice df : aggPrices.getOffers()) {

			// Filtering : removing outdated prices
			if (!isValidAt(df, now)) {
				dedicatedLogger.info("price too old for datafragment {}, removing it", df);

			} else if (feedReadExpiry.isExpired(df, data.getId())) {
				// Every feed of its merchant was read again without it since it was seen (GOU-4803, GOU-4952)
				dedicatedLogger.info("offer of feed {} absent from every feed of its datasource configuration, removing it", df.getFeedKey());
			} else {
				offersByMerchant.computeIfAbsent(pricMerchanteKey(df), key -> new ArrayList<>()).add(df);
			}
		}

		// One offer per (provider, condition) pair: the lowest of its latest feed run
		final Set<AggregatedPrice> prices = new HashSet<>();
		for (List<AggregatedPrice> merchantOffers : offersByMerchant.values()) {
			prices.add(currentOffer(merchantOffers));
		}
		// Dry run and on: the current offer of each other feed of a pair, kept apart (GOU-4803). Off: none, those of an
		// earlier dry run dropped
		Set<AggregatedPrice> feedOffers = feedReadExpiry.storesOfferPerFeed()
				? otherFeedOffers(data, aggPrices, prices, now)
				: new HashSet<>();

		// Facade, high and low prices against the other offers of the same condition (GOU-4683)
		dropOutlierOffers(data, aggPrices, prices, vConf);

		////////////////////////////
		// Set the contribution amount
		////////////////////////////
		for (AggregatedPrice price : prices) {
			price.setCompensation(computeEstimatedContribution(price.getPrice()));
		}

		/////////////////////////
		// Prices computation
		////////////////////////

		// Compute current prices
		computeMinPrice(prices, aggPrices);

		// set Number of offers
		data.setOffersCount(market, prices.size());

		// Reseting prices (reducing)
		aggPrices.setOffers(prices);
		aggPrices.setFeedOffers(feedOffers);

		// Computing / incrementing history
		computePriceHistory(aggPrices, ProductCondition.OCCASION);
		computePriceHistory(aggPrices, ProductCondition.NEW);
		computeMerchantPriceHistory(data, aggPrices, prices, now);

		// Setting the product state summary
		aggPrices.getConditions().clear();
		aggPrices.getOffers().stream().map(AggregatedPrice::getProductState).filter(Objects::nonNull)
				.forEach(aggPrices.getConditions()::add);
	}


	/**
	 * Drops from the prices of a product of a vertical the offers whose price is aberrant against the other offers of
	 * the same condition bucket ({@link ProductCondition#bucket()}), one offer per merchant and condition, with the
	 * thresholds of {@link VerticalConfig#getPriceOutliers()} (GOU-4683), in three steps:
	 * <ol>
	 *   <li>a facade price: a price of {@code facadePrices} (Fnac and Rue du Commerce list unavailable used iPhones at
	 *       9,999 EUR) above {@code highRatio} times the median of at least one other offer that is not a facade price,
	 *       so that two facade prices on a product do not keep each other;</li>
	 *   <li>a high price: above {@code highRatio} times the median of at least {@code highMinOtherOffers} others;</li>
	 *   <li>then, among the offers left, so that the facade prices no longer raise the median, a low price: below
	 *       {@code lowRatio} times the median of at least {@code lowMinOtherOffers} others (an offer of another product
	 *       on the GTIN, as a battery at 44.99 EUR on an iPhone 15).</li>
	 * </ol>
	 * Each step compares every offer with the same set, then drops its offers together. A dropped offer no longer
	 * gives the best price, the headline offer, the price range or the history: it leaves the offers of the product,
	 * its history entries are purged ({@link #purgeHistory}), and it is logged once, at INFO, with its reason. It
	 * comes back with its next feed row, and is checked again. Between two offers alone, the price does not say which
	 * one is wrong: both are kept.
	 *
	 * @param data   the product
	 * @param prices the prices of the market of the offers, their history updated in place
	 * @param offers the offers of the product on one market, one per merchant and condition, updated in place
	 * @param vConf  configuration of the vertical of the product; {@code null} drops no offer
	 */
	private void dropOutlierOffers(Product data, AggregatedPrices prices, Collection<AggregatedPrice> offers,
			VerticalConfig vConf) {
		if (data.getVertical() == null || vConf == null || vConf.getPriceOutliers() == null) {
			return;
		}
		PriceOutliersConfig conf = vConf.getPriceOutliers();
		List<AggregatedPrice> dropped = new ArrayList<>();
		if (conf.getHighRatio() > 0) {
			Predicate<AggregatedPrice> facade = offer -> conf.isFacadePrice(offer.getPrice());
			dropped.addAll(dropOutliers(data, offers, facade, facade.negate(), conf.getHighRatio(),
					1, true, "a facade price"));
			dropped.addAll(dropOutliers(data, offers, offer -> true, offer -> true, conf.getHighRatio(),
					Math.max(1, conf.getHighMinOtherOffers()), true, "a high price"));
		}
		if (conf.getLowRatio() > 0) {
			dropped.addAll(dropOutliers(data, offers, offer -> true, offer -> true, conf.getLowRatio(),
					Math.max(1, conf.getLowMinOtherOffers()), false, "a low price"));
		}
		purgeHistory(prices, dropped);
	}

	/**
	 * One step of {@link #dropOutlierOffers}: drops the candidate offers above (or below) {@code ratio} times the median
	 * of the other reference offers of their condition bucket, when there are at least {@code minOthers} of them.
	 *
	 * @return the dropped offers
	 */
	private List<AggregatedPrice> dropOutliers(Product data, Collection<AggregatedPrice> offers,
			Predicate<AggregatedPrice> candidate, Predicate<AggregatedPrice> reference, double ratio, int minOthers,
			boolean above, String reason) {
		List<AggregatedPrice> outliers = new ArrayList<>();
		for (AggregatedPrice offer : offers) {
			if (offer.getPrice() == null || !candidate.test(offer)) {
				continue;
			}
			List<Double> others = offers.stream()
					.filter(other -> other != offer && other.getPrice() != null
							&& bucket(other) == bucket(offer) && reference.test(other))
					.map(AggregatedPrice::getPrice).sorted().toList();
			if (others.size() < minOthers) {
				continue;
			}
			double median = median(others);
			if (above ? offer.getPrice() > ratio * median : offer.getPrice() < ratio * median) {
				dedicatedLogger.info("Offer of {} dropped from {}: its price {} is {}, {} {} times the median {} of the {} other {} offers ({})",
						offer.getDatasourceName(), data.gtin(), offer.getPrice(), reason, above ? "above" : "below", ratio,
						median, others.size(), bucket(offer), offer.getOfferName());
				outliers.add(offer);
			}
		}
		offers.removeIf(offer -> outliers.stream().anyMatch(outlier -> outlier == offer));
		return outliers;
	}

	/**
	 * @return the condition bucket of the offer (new, or used and refurbished together), null when unknown
	 */
	private static ProductCondition bucket(AggregatedPrice offer) {
		return offer.getProductState() == null ? null : offer.getProductState().bucket();
	}

	/**
	 * @param sorted values in ascending order, not empty
	 * @return their median, the mean of the two middle values for an even count
	 */
	private static double median(List<Double> sorted) {
		int middle = sorted.size() / 2;
		return sorted.size() % 2 == 1 ? sorted.get(middle) : (sorted.get(middle - 1) + sorted.get(middle)) / 2;
	}

	/**
	 * Drops the offers whose title gives another value than the one indexed on their product, for each attribute of
	 * the vertical whose {@code titleExtraction} block has {@code excludeMismatchedOffers} (off by default, GOU-4045).
	 * A merchant that gives the GTIN of a product to rows of other models (Certideal: "iPhone 17 Pro 256 Go" on the
	 * iPhone 16 128 Go 195949821967) then no longer lists them as offers of the product.
	 *
	 * <p>The title is read by the rules of the attribute, as the attribute aggregation reads it
	 * ({@link AttributeRealtimeAggregationService#titleValue}), and compared as a number with the indexed value, which
	 * the attribute aggregation elects before the prices are aggregated (it comes first in the chain of services). An
	 * offer is kept when its title gives no value, and every offer is kept when the product has no indexed value.
	 *
	 * <p>The indexed value may itself come from the offer titles, one vote per merchant (GOU-4036): an offer is dropped
	 * only when a datasource other than its own merchant carries the indexed value, so that no merchant has its own
	 * offers dropped by a value it elected alone. The carriers of the value are the sources of the indexed attribute
	 * that give it and, for a value read from the titles ({@value AttributeRealtimeAggregationService#OFFER_NAMES_DATASOURCE}),
	 * the merchants of the current offers whose own titles give it in majority
	 * ({@link AttributeRealtimeAggregationService#merchantValues}). The past titles of {@code offerNames} carry no
	 * merchant: a value read from them alone drops no offer.
	 *
	 * <p>Each dropped offer is logged once per aggregation, at INFO, and its history entries are purged
	 * ({@link #purgeHistory}, GOU-4682).
	 *
	 * @param data  the product, its offers updated in place
	 * @param vConf configuration of the vertical of the product; {@code null} drops no offer
	 */
	void dropMismatchedOffers(Product data, VerticalConfig vConf) {
		if (titleReader == null || vConf == null || vConf.getAttributesConfig() == null
				|| vConf.getAttributesConfig().getConfigs() == null || data.getAttributes() == null
				|| data.getPrice().everyMarket().stream().allMatch(prices -> prices.getOffers().isEmpty())) {
			return;
		}
		for (AttributeConfig attrConf : vConf.getAttributesConfig().getConfigs()) {
			AttributeTitleExtractionConfig conf = attrConf.getTitleExtraction();
			if (conf == null || !conf.isExcludeMismatchedOffers()) {
				continue;
			}
			IndexedAttribute indexed = data.getAttributes().getIndexed().get(attrConf.getKey());
			BigDecimal productValue = indexed == null ? null : number(indexed.getValue());
			if (productValue == null) {
				continue;
			}
			Set<String> carriers = carriers(data, indexed, productValue, attrConf, vConf);
			for (AggregatedPrices prices : data.getPrice().everyMarket()) {
				List<AggregatedPrice> dropped = new ArrayList<>();
				prices.getOffers().removeIf(offer -> {
					String read = titleReader.titleValue(offer.getOfferName(), attrConf, vConf);
					BigDecimal offerValue = number(read);
					if (offerValue == null || offerValue.compareTo(productValue) == 0
							|| carriers.stream().allMatch(carrier -> carrier.equals(offer.getDatasourceName()))) {
						return false;
					}
					dedicatedLogger.info("Offer of {} dropped from {}: its title gives {} {}, the product {} ({})",
							offer.getDatasourceName(), data.gtin(), attrConf.getKey(), read, indexed.getValue(),
							offer.getOfferName());
					dropped.add(offer);
					return true;
				});
				purgeHistory(prices, dropped);
			}
		}
	}

	/**
	 * @return the datasources that carry the indexed value: the sources of the attribute that give it and, for a value
	 *         read from the titles, the merchants of the current offers whose own titles give it in majority
	 */
	private Set<String> carriers(Product data, IndexedAttribute indexed, BigDecimal productValue,
			AttributeConfig attrConf, VerticalConfig vConf) {
		Set<String> carriers = new HashSet<>();
		for (SourcedAttribute source : indexed.getSource()) {
			if (AttributeRealtimeAggregationService.OFFER_NAMES_DATASOURCE.equals(source.getDataSourcename())) {
				titleReader.merchantValues(data.getPrice().offersOfEveryMarket(), attrConf, vConf).forEach((merchant, value) -> {
					if (sameNumber(value, productValue)) {
						carriers.add(merchant);
					}
				});
			} else if (source.getDataSourcename() != null && sameNumber(
					source.getCleanedValue() != null ? source.getCleanedValue() : source.getValue(), productValue)) {
				carriers.add(source.getDataSourcename());
			}
		}
		return carriers;
	}

	private static boolean sameNumber(String value, BigDecimal number) {
		BigDecimal parsed = number(value);
		return parsed != null && parsed.compareTo(number) == 0;
	}

	/** @return the number of a cleaned value, or {@code null} when it is absent or not a number */
	private static BigDecimal number(String value) {
		if (value == null || value.isBlank()) {
			return null;
		}
		try {
			return new BigDecimal(value.trim());
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * Records, per condition, the most recent timestamp among the product's offers (expired ones included) into
	 * {@link AggregatedPrices#getLastOfferSeen()}. The value only moves forward, so it survives the removal of
	 * the offers and dates the last offer of a product that has none left.
	 *
	 * @param prices the product prices, updated in place
	 */
	static void recordLastOfferSeen(AggregatedPrices prices) {
		if (prices.getLastOfferSeen() == null) {
			prices.setLastOfferSeen(new HashMap<>());
		}
		for (AggregatedPrice offer : prices.getOffers()) {
			if (offer.getProductState() != null && offer.getTimeStamp() != null) {
				prices.getLastOfferSeen().merge(offer.getProductState(), offer.getTimeStamp(), Math::max);
			}
		}
	}

	/**
	 * Chooses the offer kept for a (datasource, condition) pair: the offers seen within {@link #FEED_RUN_WINDOW} of
	 * the most recent one form the latest feed run of the pair, and the preferred one among them
	 * ({@link #preferredOffer}) is kept. An offer of an earlier run is dropped even when it is cheaper: when a
	 * merchant raises its price, the new price replaces the old one at once, instead of being hidden by the older
	 * lower price until it expires. Only offers of equal price and timestamp can make the result depend on the
	 * order of {@code offers}.
	 *
	 * <p>An offer read outside a feed pass belongs to the run of the last pass, whenever it was read ({@link #runAt},
	 * GOU-5438): it does not push out the offers of the other feeds, and leaves with that run at the next pass.
	 *
	 * <p>On a market with several languages, a merchant can have a feed per language (GOU-5237): when one of the offers
	 * is in the main language of the market, only those in that language are candidates, whatever the prices and the
	 * dates. All the offers of a market with one language are.
	 *
	 * @param offers valid offers of one (datasource, condition) pair, not empty
	 * @return the offer to keep
	 */
	static AggregatedPrice currentOffer(Collection<AggregatedPrice> offers) {
		List<AggregatedPrice> inMainLanguage = offers.stream().filter(AggregatedPrice::inMainLanguage).toList();
		Collection<AggregatedPrice> candidates = inMainLanguage.isEmpty() ? offers : inMainLanguage;
		long latestRun = candidates.stream().mapToLong(PriceAggregationService::runAt).max().orElse(0L);
		return candidates.stream()
				.filter(offer -> latestRun - runAt(offer) <= FEED_RUN_WINDOW)
				.reduce(PriceAggregationService::preferredOffer)
				.orElseThrow();
	}

	/**
	 * @param offer an offer
	 * @return when the offer was seen, 0 when unknown
	 */
	private static long seenAt(AggregatedPrice offer) {
		return offer.getTimeStamp() == null ? 0L : offer.getTimeStamp();
	}

	/**
	 * @param offer an offer
	 * @return the date that places the offer in a run of its (datasource, condition) pair: when it was seen or, read
	 *         outside a feed pass, when the last pass saw the pair (GOU-5438)
	 */
	private static long runAt(AggregatedPrice offer) {
		return offer.getLastPassSeenAt() == null ? seenAt(offer) : offer.getLastPassSeenAt();
	}

	/**
	 * Chooses between two offers of the same (datasource, condition) pair and feed run: the lowest price wins, and
	 * on equal prices the most recently seen offer wins.
	 *
	 * <p>The stored offer and a re-sent one at the same price are both in the offer set ({@code Price} equality
	 * ignores the timestamp and has no matching {@code hashCode}), in no defined order. Keeping the stored one
	 * made the offer expire {@code VALID_UNTIL_DURATION} after it was first seen, although the merchant kept
	 * listing it (GOU-1699).
	 *
	 * @param existing offer already retained for the pair
	 * @param incoming other offer of the pair
	 * @return the offer to keep
	 */
	static AggregatedPrice preferredOffer(AggregatedPrice existing, AggregatedPrice incoming) {
		int byPrice = Double.compare(incoming.getPrice(), existing.getPrice());
		if (byPrice != 0) {
			return byPrice < 0 ? incoming : existing;
		}
		long incomingSeen = incoming.getTimeStamp() == null ? 0L : incoming.getTimeStamp();
		long existingSeen = existing.getTimeStamp() == null ? 0L : existing.getTimeStamp();
		return incomingSeen > existingSeen ? incoming : existing;
	}

	/**
	 * Compute the estimated contribution for the given price
	 * @param price
	 * @return
	 */
	private Double computeEstimatedContribution(Double price) {
		return price * averageAffiliationRatio * incomesToBenefitsRatio * percentBenefitsReversed;
	}

    /**
     * Compute the price history and the trend of a condition bucket.
     *
     * <p>The history is always normalized (lowest price per day, sorted) and trimmed (entries without timestamp or
     * price, priced 0 or older than 2 years are dropped), even when the condition has no offer left. With an
     * offer, its lowest price is appended to the history and the trend compares the last two entries. Without an
     * offer, the trend of the condition is removed, as for a product that never had an offer of this condition;
     * it used to keep its last value indefinitely (GOU-2277).
     *
     * <p>Each new or refreshed entry carries the datasource of the offer that gave the price
     * ({@link PriceHistory#datasourceName()}, GOU-3000), so that readers compare a merchant with its own prices. An
     * entry is still appended only when the price changes: two merchants at the same price swap places in
     * {@link #computeMinPrice} from one aggregation to the next, and an entry per swap would add changes that are
     * not price changes. Entries recorded before GOU-3000 keep a {@code null} datasource.
     *
     * @param prices the aggregated prices data, updated in place
     * @param state  the bucket: NEW, or OCCASION for every second-hand condition, refurbished included
     */
    private void computePriceHistory(AggregatedPrices prices, ProductCondition state) {

        AggregatedPrice minPrice = prices.getMinPrice(state).orElse(null);

        // Ensure only the lowest price is kept per day (deduplicates history that may
        // contain multiple entries for the same day from earlier ingestion runs).
        Map<Long, PriceHistory> dailyLowestPrices = new HashMap<>();
        List<PriceHistory> storedHistory = prices.getHistory(state);
        int invalidEntries = 0;
        if (storedHistory != null) {
            for (PriceHistory ph : storedHistory) {

                // Entries without timestamp or price cannot be dated nor compared: dropped, as legacy data may hold some
                if (ph == null || ph.getTimestamp() == null || ph.getPrice() == null) {
                    invalidEntries++;
                    continue;
                }

                // Check if we have a price for the current day
                dailyLowestPrices.merge(ph.getDay(), ph, (existing, newPrice) ->
                    existing.getPrice() <= newPrice.getPrice() ? existing : newPrice);
            }
        }
        if (invalidEntries > 0) {
            dedicatedLogger.debug("Dropped {} {} price history entries without timestamp or price", invalidEntries, state);
        }


        // Update the history with normalized prices
        List<PriceHistory> history = new ArrayList<>(dailyLowestPrices.values());
        history.sort(Comparator.comparingLong(PriceHistory::getTimestamp)); // Sort by timestamp to maintain order


        if (minPrice == null) {
            // No offer left for the condition: no current price to compare, so no trend (GOU-2277)
            if (prices.getTrends() != null) {
                prices.getTrends().remove(state);
            }
        } else {

            /*
             * Maintain one price entry per day. If the price changed, append a new entry.
             * If the price is unchanged but we already have an entry for today, replace it
             * to refresh the timestamp (and the datasource of the price) rather than leaving a gap.
             */
            long today = System.currentTimeMillis() / (1000 * 60 * 60 * 24);
            if (history.isEmpty() || !history.getLast().getPrice().equals(minPrice.getPrice())) {
                history.add(new PriceHistory(minPrice));
            } else {
                PriceHistory lastEntry = history.getLast();
                if (lastEntry.getDay() == today) {
                    // Refresh today's entry with the current timestamp
                    history.removeLast();
                    history.add(new PriceHistory(minPrice));
                }
            }

            // Set the trend based on the last two price history values if the minimum price timestamp matches today's date
            if (history.size() >= 2) {
                int trend = 0;
                PriceHistory secondLastPrice = history.get(history.size() - 2);
                PriceHistory lastPrice = history.get(history.size() - 1);

                if (lastPrice.getPrice() < secondLastPrice.getPrice()) {
                    trend = -1; // Price decreased
                } else if (lastPrice.getPrice() > secondLastPrice.getPrice()) {
                    trend = 1; // Price increased
                }

                prices.getTrends().put(state, trend);

            } else {
                prices.getTrends().put(state, 0);
            }
        }

        Instant oldestEntry = LocalDate.now().minus(PRICE_HISTORY_MAX_AGE).atStartOfDay(ZoneId.systemDefault()).toInstant();

        // Remove entries with a price of 0.0 (invalid data) and entries that are too old
        history = history.stream()
            .filter(e -> e.getPrice() != 0.0) // Retain only valid price entries
            .filter(e -> Instant.ofEpochMilli(e.getTimestamp()).isAfter(oldestEntry))
            .toList();

        // Update the price history based on the product condition
        switch (state) {
            case NEW:
                prices.setNewPricehistory(history);
                break;
            case OCCASION:
                prices.setOccasionPricehistory(history);
                break;
        }
    }


	/**
	 * Computes the price history of each merchant ({@link MerchantPriceHistory}, GOU-3211) of a product of a
	 * vertical. Product pages and price verdicts serve the products of a vertical (about 32,000 with an offer on
	 * 2026-11-30); the other products (about 80 million, books for the most part) get no merchant history, as a
	 * weekly entry per merchant would weigh on the whole index. A product without vertical keeps the merchant
	 * history it has as it is: the expired price sweep ({@code PriceExpirySweepService}) reads the product without
	 * its vertical, and only drops offers, which adds no entry.
	 *
	 * @param data   the product
	 * @param prices its prices on a market, updated in place
	 * @param offers its current offers on the market, one per (datasource, condition) pair
	 * @param now    current time, epoch millis
	 */
	private void computeMerchantPriceHistory(Product data, AggregatedPrices prices,
			Collection<AggregatedPrice> offers, long now) {
		if (data.getVertical() == null) {
			return;
		}
		prices.setNewMerchantPricehistory(MerchantPriceHistory.record(prices.getNewMerchantPricehistory(), offers,
				ProductCondition.NEW, now));
		prices.setOccasionMerchantPricehistory(MerchantPriceHistory.record(prices.getOccasionMerchantPricehistory(),
				offers, ProductCondition.OCCASION, now));
	}

	/**
	 * Add a key for a aprice and a marketplace.
	 *
	 * @param df
	 * @return
	 */
	private static String pricMerchanteKey(final AggregatedPrice df) {
		// Not hashing offerdame bypass the sellers (nice for min price logic)
		return df.getDatasourceName() + (df.getProductState() == null ? "" : df.getProductState());
	}

	/**
	 * Moves the offers kept for the other feeds of their datasource name ({@link AggregatedPrices#getFeedOffers()},
	 * GOU-4803) back among the offers, so that the aggregation chooses again among all of them.
	 *
	 * @param prices the product prices, updated in place
	 * @param pairs  the (datasource, condition) pairs to choose again ({@link #pricMerchanteKey}): all of them in mode
	 *               on, {@link #pairsReadOutsideAPass} in dry run
	 */
	private static void poolFeedOffers(AggregatedPrices prices, Predicate<String> pairs) {
		if (prices.getFeedOffers() != null) {
			prices.getFeedOffers().stream().filter(offer -> pairs.test(pricMerchanteKey(offer)))
					.forEach(prices.getOffers()::add);
			// By pair, never by removeAll: two offers of the same price are equal
			prices.getFeedOffers().removeIf(offer -> pairs.test(pricMerchanteKey(offer)));
		}
	}

	/**
	 * Pairs whose latest run holds an offer read outside a feed pass (GOU-5438). In dry run, their shown offer is chosen
	 * among the offers of every feed: the price read again may be above the one of another feed, kept apart until then.
	 * The next pass opens a new run, and the pair goes back to {@code price.offers} alone.
	 *
	 * @param prices the product prices on one market
	 * @return the keys of these pairs ({@link #pricMerchanteKey})
	 */
	private static Set<String> pairsReadOutsideAPass(AggregatedPrices prices) {
		if (shownAndFeedOffers(prices).allMatch(offer -> offer.getLastPassSeenAt() == null)) {
			return Set.of();
		}
		Map<String, Long> latestRuns = new HashMap<>();
		shownAndFeedOffers(prices).forEach(offer -> latestRuns.merge(pricMerchanteKey(offer), runAt(offer), Math::max));
		return shownAndFeedOffers(prices)
				.filter(offer -> offer.getLastPassSeenAt() != null
						&& latestRuns.get(pricMerchanteKey(offer)) - runAt(offer) <= FEED_RUN_WINDOW)
				.map(PriceAggregationService::pricMerchanteKey).collect(Collectors.toSet());
	}

	/**
	 * Offers of the other feeds (GOU-4803): per (datasource, condition) pair, the current offer ({@link #currentOffer})
	 * of each feed other than the feed of the shown offer, among the valid candidates (48 h, and the expiry by feed read
	 * in mode on). Never shown: in dry run they are only stored for the measure and for the reads outside a pass
	 * (GOU-5438), in mode on they are candidates again at the next aggregation.
	 *
	 * @param prices the product prices: {@code offers} still the candidates, {@code feedOffers} those of the last
	 *               aggregation (empty in mode on, pooled)
	 * @param shown  the offer shown per pair
	 * @param now    current time, epoch millis
	 * @return the offers to keep in {@code price.feedOffers}
	 */
	private Set<AggregatedPrice> otherFeedOffers(Product data, AggregatedPrices prices, Set<AggregatedPrice> shown,
			long now) {
		Map<String, String> shownFeed = new HashMap<>();
		shown.forEach(offer -> shownFeed.put(pricMerchanteKey(offer), String.valueOf(offer.getFeedKey())));
		Map<String, List<AggregatedPrice>> byFeed = new HashMap<>();
		for (Set<AggregatedPrice> offers : Arrays.asList(prices.getOffers(), prices.getFeedOffers())) {
			if (offers == null) {
				continue;
			}
			for (AggregatedPrice offer : offers) {
				String pair = pricMerchanteKey(offer);
				String feed = String.valueOf(offer.getFeedKey());
				if (isValidAt(offer, now) && !feedReadExpiry.isExpired(offer, data.getId())
						&& !feed.equals(shownFeed.get(pair))) {
					byFeed.computeIfAbsent(pair + "\n" + feed, key -> new ArrayList<>()).add(offer);
				}
			}
		}
		Set<AggregatedPrice> others = new HashSet<>();
		byFeed.values().forEach(feedOffers -> others.add(currentOffer(feedOffers)));
		return others;
	}

	/**
	 * Computes the actual prices (min, max, average)
	 *
	 * @param filtered
	 * @param p
	 */
	private void computeMinPrice(final Collection<AggregatedPrice> filtered, final AggregatedPrices p) {

		// Resetting the min price
		p.setMinPrice(null);
		// Min / max
		for (final AggregatedPrice o : filtered) {

			if (p.getMinPrice() == null) {
				p.setMinPrice(o);
			}
			if (o.lowerThan(p.getMinPrice())) {
				p.setMinPrice(o);
			}
		}
	}

}
