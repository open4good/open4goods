package org.open4goods.nudgerfrontapi.service;

import java.time.Clock;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.product.ProductIndexRule;
import org.open4goods.model.product.ProductIndexability;
import org.open4goods.model.product.TwinPrices;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Single freshness filter for the offers exposed by front-api.
 * <p>
 * An offer is stale when {@code now - timeStamp > maxAge} ({@code front.offers.max-age}, 2 days by default
 * like the api re-aggregation). An offer without timestamp cannot be proven fresh and is treated as stale.
 * Every place that exposes offers (offer list, best prices, offer count, SEO price range, search
 * suggestions and the {@code /contrib/} tokens built from the offer list) reads them through this service,
 * so a product whose offers are all stale is served as a product without offer.
 * <p>
 * The filter never mutates the indexed {@link Product}: it returns filtered copies.
 */
@Service
public class OfferFreshnessService {

    /** Conditions of the headline offer, in priority order: the page puts the occasion offers first. */
    private static final List<ProductCondition> HEADLINE_CONDITIONS = List.of(ProductCondition.OCCASION,
            ProductCondition.NEW);

    private final Duration maxAge;
    private final Clock clock;

    /**
     * Build the service with the system clock.
     *
     * @param properties freshness configuration
     */
    @Autowired
    public OfferFreshnessService(OfferFreshnessProperties properties) {
        this(properties, Clock.systemUTC());
    }

    /**
     * Build the service with an explicit clock (tests).
     *
     * @param properties freshness configuration
     * @param clock      clock giving the current time
     */
    OfferFreshnessService(OfferFreshnessProperties properties, Clock clock) {
        this.maxAge = Objects.requireNonNull(properties.getMaxAge(), "front.offers.max-age is required");
        this.clock = clock;
    }

    /**
     * Tell whether an offer can be served.
     *
     * @param offer offer to check, may be {@code null}
     * @return {@code true} when the offer has a timestamp no older than {@code maxAge}
     */
    public boolean isFresh(AggregatedPrice offer) {
        return ProductIndexability.isActiveOffer(offer, clock.millis(), maxAge);
    }

    /**
     * Oldest timestamp a fresh offer can have now: an offer stamped at or after this instant is fresh
     * ({@link #isFresh(AggregatedPrice)}), an older one or one without timestamp is stale. Elasticsearch queries
     * use it to apply the same rule to indexed timestamps.
     *
     * @return epoch millis, {@code now - maxAge}
     */
    public long freshSince() {
        return clock.millis() - maxAge.toMillis();
    }

    /**
     * Tell whether a product meets the index rule of an edition, on the offers of its market. Same rule as the product
     * sitemap ({@link ProductIndexability}, GOU-2705).
     *
     * @param product product to check, may be {@code null}
     * @param vConfig the product's vertical, {@code null} when unknown
     * @param rule    index rule of the edition
     * @param market  market of the edition
     * @return {@code true} when the page may be indexed
     */
    public boolean isIndexable(Product product, VerticalConfig vConfig, ProductIndexRule rule, Market market) {
        return ProductIndexability.isIndexable(product, vConfig, rule, market, clock.millis(), maxAge);
    }

    /**
     * Copy the product prices keeping only the fresh offers.
     * <p>
     * The minimal price and the condition summary are recomputed from the fresh offers, so no precomputed
     * value coming from a stale offer survives. Price histories and trends are history, not offers: they are
     * kept as is.
     *
     * @param prices indexed prices, may be {@code null}
     * @return filtered copy, or {@code null} when {@code prices} is {@code null}
     */
    public AggregatedPrices freshPrices(AggregatedPrices prices) {
        return freshPrices(prices, offer -> true);
    }

    /**
     * Copy the prices of a product on a market (ADR 0025) keeping only the fresh offers: minimal price, conditions,
     * histories, trends and last offer dates are those of the market. An offer whose market is not the one it is stored
     * under, on a product not aggregated since its source changed market, is left out.
     *
     * @param product product to read, may be {@code null}
     * @param market  market of the offers to keep
     * @return filtered copy, or {@code null} when the product has no prices
     */
    public AggregatedPrices freshPrices(Product product, Market market) {
        return product == null || product.getPrice() == null ? null
                : freshPrices(product.getPrice().forMarket(market), offer -> offer.getMarket() == market);
    }

    private AggregatedPrices freshPrices(AggregatedPrices prices, Predicate<AggregatedPrice> kept) {
        if (prices == null) {
            return null;
        }
        Set<AggregatedPrice> offers = prices.getOffers() == null ? Set.of()
                : prices.getOffers().stream().filter(this::isFresh).filter(kept).collect(Collectors.toSet());

        AggregatedPrices fresh = new AggregatedPrices();
        setOffers(fresh, offers);
        fresh.setNewPricehistory(prices.getNewPricehistory());
        fresh.setOccasionPricehistory(prices.getOccasionPricehistory());
        fresh.setNewMerchantPricehistory(prices.getNewMerchantPricehistory());
        fresh.setOccasionMerchantPricehistory(prices.getOccasionMerchantPricehistory());
        fresh.setTrends(prices.getTrends());
        fresh.setLastOfferSeen(prices.getLastOfferSeen());
        return fresh;
    }

    /** Sets the offers, with the best price and the conditions they give. */
    private static void setOffers(AggregatedPrices prices, Set<AggregatedPrice> offers) {
        prices.setOffers(offers);
        prices.setMinPrice(offers.stream()
                .filter(offer -> offer.getPrice() != null)
                .min(AggregatedPrice.DISPLAY_ORDER)
                .orElse(null));
        prices.setConditions(offers.stream()
                .map(AggregatedPrice::getProductState)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(() -> EnumSet.noneOf(ProductCondition.class))));
    }

    /**
     * {@link #freshPrices(Product, Market)}, with the fresh offers of the other joined pages of the product when the
     * joined view is asked for (ADR 0027, GOU-5504): same instances as stored, each with its GTIN. The offers of the
     * twins count as long as the best one is fresh, the rule of the lists ({@link JoinedOffersQuery}). Histories,
     * trends and last offer dates stay those of the page.
     *
     * @param product product to read, may be {@code null}
     * @param market  market of the offers to keep
     * @param joined  whether to add the offers of the twins
     * @return filtered copy, or {@code null} when the product has no prices nor twin
     */
    public AggregatedPrices freshPrices(Product product, Market market, boolean joined) {
        AggregatedPrices own = freshPrices(product, market);
        TwinPrices twins = joined ? twins(product, market) : null;
        if (twins == null) {
            return own;
        }
        AggregatedPrices prices = own == null ? new AggregatedPrices() : own;
        setOffers(prices, Stream.concat(own == null ? Stream.empty() : own.getOffers().stream(),
                twins.offers().stream().filter(this::isFresh)).collect(Collectors.toSet()));
        return prices;
    }

    private TwinPrices twins(Product product, Market market) {
        if (product == null || product.getModelGroup() == null || product.getModelGroup().getTwins() == null) {
            return null;
        }
        TwinPrices twins = product.getModelGroup().getTwins().get(market);
        return twins == null || twins.offers() == null || twins.minPrice() == null
                || twins.minPrice().timeStamp() == null || twins.minPrice().timeStamp() < freshSince() ? null : twins;
    }

    /**
     * Cheapest fresh offer of a product on a market, replacing {@link Product#bestPrice()} which reads the minimal price
     * precomputed at aggregation time.
     *
     * @param product product to read, may be {@code null}
     * @param market  market of the edition
     * @return cheapest fresh offer, or {@code null} when the product has no fresh offer on the market
     */
    public AggregatedPrice bestPrice(Product product, Market market) {
        AggregatedPrices fresh = freshPrices(product, market);
        return fresh == null ? null : fresh.getMinPrice();
    }

    /**
     * Headline offer of a product (GOU-4562): the offer the top of the product page puts forward, and the only one
     * the JSON-LD price range and the Google CSS input describe.
     * <p>
     * The cheapest second-hand offer (occasion or refurbished, GOU-4578) when there is one, otherwise the cheapest new
     * offer, otherwise the cheapest offer whatever its condition. Ties at equal price follow
     * {@link AggregatedPrice#DISPLAY_ORDER}, condition last, so the same offers always give the same headline offer.
     * Never fall back to another offer when the headline offer is rejected somewhere: the page would show one offer and
     * the consumer describe another.
     *
     * @param fresh fresh prices of the product ({@link #freshPrices(Product, Market)}), may be {@code null}
     * @return the headline offer, or {@code null} when no fresh offer has a price
     */
    public static AggregatedPrice headlineOffer(AggregatedPrices fresh) {
        if (fresh == null) {
            return null;
        }
        for (ProductCondition condition : HEADLINE_CONDITIONS) {
            AggregatedPrice offer = fresh.bestOffer(condition);
            if (offer != null && offer.getPrice() != null) {
                return offer;
            }
        }
        AggregatedPrice cheapest = fresh.getMinPrice();
        return cheapest != null && cheapest.getPrice() != null ? cheapest : null;
    }

    /**
     * Fresh offers of the headline offer's condition bucket (GOU-4562): the offers summarised by the price range and
     * the offer count next to the headline offer. Second-hand and refurbished offers share one bucket (GOU-4578); an
     * offer without condition only goes with a headline offer without condition.
     *
     * @param fresh    fresh prices of the product, may be {@code null}
     * @param headline headline offer ({@link #headlineOffer(AggregatedPrices)}), may be {@code null}
     * @return the offers of the same bucket in {@link AggregatedPrice#DISPLAY_ORDER}, the headline offer first;
     *         empty without headline offer
     */
    public static List<AggregatedPrice> headlineConditionOffers(AggregatedPrices fresh, AggregatedPrice headline) {
        if (fresh == null || headline == null || fresh.getOffers() == null) {
            return List.of();
        }
        return fresh.getOffers().stream()
                .filter(Objects::nonNull)
                .filter(offer -> sameBucket(offer.getProductState(), headline.getProductState()))
                .sorted(AggregatedPrice.DISPLAY_ORDER)
                .toList();
    }

    /**
     * Second-hand and refurbished offers share one price range and one count (GOU-4578). A missing condition only
     * matches a missing condition, as before: the headline offer falls back to the cheapest offer whatever its
     * condition, and its range must at least hold it.
     */
    private static boolean sameBucket(ProductCondition offer, ProductCondition headline) {
        return offer == null || headline == null ? offer == headline : offer.bucket() == headline.bucket();
    }

    /**
     * Offers summarised by the price range of the product page (GOU-4775): the {@code AggregateOffer} of its JSON-LD
     * ({@code selectAggregatedOffers} of {@code frontend/app/utils/product-jsonld.ts}) and its meta description give the
     * same range. They are the offers of the headline offer's condition bucket ({@link #headlineConditionOffers}) that
     * the page lists ({@link #isListed}), in the currency of the headline offer when it has one. Offers known to be out
     * of stock are left out, unless every offer of the bucket is: the range then holds them all. When the page lists no
     * offer of that bucket (its offers have no URL), the JSON-LD falls back to the listed new offers not known to be out
     * of stock, then to every listed offer not known to be out of stock, then to every listed offer: so does this
     * method. The Google CSS input reads the same bucket without these fallbacks
     * ({@code CssEligibilityService#sentOffers}).
     *
     * @param fresh fresh prices of the product ({@link #freshPrices(Product, Market)}), may be {@code null}
     * @return the offers of the range in {@link AggregatedPrice#DISPLAY_ORDER}, cheapest first; empty when the page
     *         lists no offer
     */
    public static List<AggregatedPrice> priceRangeOffers(AggregatedPrices fresh) {
        if (fresh == null || fresh.getOffers() == null) {
            return List.of();
        }
        AggregatedPrice headline = headlineOffer(fresh);
        if (headline != null && headline.getProductState() != null) {
            List<AggregatedPrice> bucket = headlineConditionOffers(fresh, headline).stream()
                    .filter(OfferFreshnessService::isListed)
                    .filter(offer -> headline.getCurrency() == null || offer.getCurrency() == headline.getCurrency())
                    .toList();
            List<AggregatedPrice> inStock = notOutOfStock(bucket);
            if (!inStock.isEmpty()) {
                return inStock;
            }
            if (!bucket.isEmpty()) {
                return bucket;
            }
        }
        List<AggregatedPrice> listed = fresh.getOffers().stream()
                .filter(Objects::nonNull)
                .filter(OfferFreshnessService::isListed)
                .sorted(AggregatedPrice.DISPLAY_ORDER)
                .toList();
        List<AggregatedPrice> inStock = notOutOfStock(listed);
        List<AggregatedPrice> newOffers = inStock.stream()
                .filter(offer -> offer.getProductState() == ProductCondition.NEW)
                .toList();
        return !newOffers.isEmpty() ? newOffers : !inStock.isEmpty() ? inStock : listed;
    }

    /**
     * Whether the product page lists an offer: {@code offersByCondition} of the product DTO only holds offers with a
     * condition, and the JSON-LD only keeps those with a price and a URL ({@code buildOfferList}).
     */
    private static boolean isListed(AggregatedPrice offer) {
        return offer.getProductState() != null && offer.getPrice() != null && StringUtils.hasText(offer.getUrl());
    }

    private static List<AggregatedPrice> notOutOfStock(List<AggregatedPrice> offers) {
        return offers.stream()
                .filter(offer -> offer.getQuantityInStock() == null || offer.getQuantityInStock() > 0)
                .toList();
    }

    /**
     * Number of fresh offers of a product on a market.
     *
     * @param product product to read, may be {@code null}
     * @param market  market of the edition
     * @return number of fresh offers, {@code 0} when the product has none on the market
     */
    public int offersCount(Product product, Market market) {
        AggregatedPrices fresh = freshPrices(product, market);
        return fresh == null ? 0 : fresh.getOffers().size();
    }

    /**
     * Markets whose offers put a product in the lists of an edition (GOU-4375): the French one, where the catalogue
     * lives, and the edition's own. An edition opens with the catalogue before its market has any offer
     * (ADR 0025, section 8): a product offered in France only is listed there without price.
     *
     * @param market market of the edition
     * @return France alone for a French edition, else France and the market
     */
    public static Set<Market> listingMarkets(Market market) {
        return EnumSet.of(Market.FR, Market.orDefault(market));
    }

    /**
     * Tell whether a product has a fresh offer that lists it in an edition ({@link #listingMarkets(Market)}).
     *
     * @param product product to read, may be {@code null}
     * @param market  market of the edition
     * @return {@code true} with a fresh offer on one of these markets
     */
    public boolean isListedIn(Product product, Market market) {
        return isListedIn(product, market, false);
    }

    /** {@link #isListedIn(Product, Market)}, with the offers of the twins when the joined view is asked for. */
    boolean isListedIn(Product product, Market market, boolean joined) {
        return listingMarkets(market).stream().map(listing -> freshPrices(product, listing, joined))
                .anyMatch(fresh -> fresh != null && !fresh.getOffers().isEmpty());
    }

    /**
     * Date an offer of a condition was last seen, fresh or stale, so a product without offer can tell when it
     * last had one (GOU-1699).
     * <p>
     * The latest of the date recorded by the api ({@link AggregatedPrices#getLastOfferSeen()}, kept after the
     * offers expire) and the timestamps of the indexed offers, stale ones included: products aggregated before
     * the api recorded that date still hold their expired offers until their next aggregation.
     *
     * @param product   product to read, may be {@code null}
     * @param market    market of the edition
     * @param condition product condition
     * @return epoch millis, or {@code null} when no offer of that condition was ever recorded on the market
     */
    public Long lastOfferSeen(Product product, Market market, ProductCondition condition) {
        if (product == null || product.getPrice() == null || condition == null) {
            return null;
        }
        AggregatedPrices prices = product.getPrice().forMarket(market);
        // second-hand and refurbished offers share one date (GOU-4578)
        Long recorded = prices.lastOfferSeenInBucket(condition);
        Long fromOffers = prices.getOffers() == null ? null
                : prices.getOffers().stream()
                        .filter(Objects::nonNull)
                        .filter(offer -> offer.getProductState() != null
                                && condition.bucket() == offer.getProductState().bucket())
                        .map(AggregatedPrice::getTimeStamp)
                        .filter(Objects::nonNull)
                        .max(Long::compare)
                        .orElse(null);
        if (recorded == null) {
            return fromOffers;
        }
        return fromOffers == null ? recorded : Math.max(recorded, fromOffers);
    }

    /**
     * @return configured maximum offer age
     */
    public Duration getMaxAge() {
        return maxAge;
    }
}
