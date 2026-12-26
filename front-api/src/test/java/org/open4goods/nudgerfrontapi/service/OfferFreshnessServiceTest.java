package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.nudgerfrontapi.config.properties.OfferFreshnessProperties;
import org.open4goods.services.productrepository.services.ProductRepository;

/**
 * Unit tests for {@link OfferFreshnessService}: an offer older than {@code front.offers.max-age} is never
 * served, and nothing precomputed from a stale offer survives.
 */
class OfferFreshnessServiceTest {

    private static final Instant NOW = Instant.parse("2026-10-29T12:00:00Z");
    private static final long ONE_HOUR = Duration.ofHours(1).toMillis();
    private static final long THREE_DAYS = Duration.ofDays(3).toMillis();

    private final OfferFreshnessService service = new OfferFreshnessService(new OfferFreshnessProperties(),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void defaultMaxAgeIsTheApiRule() {
        assertThat(new OfferFreshnessProperties().getMaxAge())
                .isEqualTo(Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION))
                .isEqualTo(Duration.ofDays(2));
    }

    @Test
    void freshOfferIsServedAndStaleOfferIsNot() {
        long now = NOW.toEpochMilli();
        long maxAge = ProductRepository.VALID_UNTIL_DURATION;

        assertThat(service.isFresh(offer("shop", 10.0, ProductCondition.NEW, now - ONE_HOUR))).isTrue();
        assertThat(service.isFresh(offer("shop", 10.0, ProductCondition.NEW, now - maxAge))).isTrue();
        assertThat(service.isFresh(offer("shop", 10.0, ProductCondition.NEW, now - maxAge - 1))).isFalse();
        assertThat(service.isFresh(offer("shop", 10.0, ProductCondition.NEW, null))).isFalse();
        assertThat(service.isFresh(null)).isFalse();
    }

    @Test
    void freshSinceIsTheOldestTimestampOfAFreshOffer() {
        OfferFreshnessProperties properties = new OfferFreshnessProperties();
        properties.setMaxAge(Duration.ofDays(3));
        OfferFreshnessService threeDays = new OfferFreshnessService(properties, Clock.fixed(NOW, ZoneOffset.UTC));

        long freshSince = threeDays.freshSince();

        assertThat(freshSince).isEqualTo(NOW.toEpochMilli() - Duration.ofDays(3).toMillis());
        assertThat(threeDays.isFresh(offer("shop", 10.0, ProductCondition.NEW, freshSince))).isTrue();
        assertThat(threeDays.isFresh(offer("shop", 10.0, ProductCondition.NEW, freshSince - 1))).isFalse();
    }

    @Test
    void maxAgeIsConfigurable() {
        OfferFreshnessProperties properties = new OfferFreshnessProperties();
        properties.setMaxAge(Duration.ofDays(30));
        OfferFreshnessService lenient = new OfferFreshnessService(properties, Clock.fixed(NOW, ZoneOffset.UTC));

        AggregatedPrice threeDaysOld = offer("shop", 10.0, ProductCondition.NEW, NOW.toEpochMilli() - THREE_DAYS);

        assertThat(service.isFresh(threeDaysOld)).isFalse();
        assertThat(lenient.isFresh(threeDaysOld)).isTrue();
    }

    @Test
    void freshPricesDropStaleOffersAndRecomputeMinPriceAndConditions() {
        long now = NOW.toEpochMilli();
        AggregatedPrice freshNew = offer("fnac", 120.0, ProductCondition.NEW, now - ONE_HOUR);
        AggregatedPrice staleNew = offer("rakuten", 80.0, ProductCondition.NEW, now - THREE_DAYS);
        AggregatedPrice staleOccasion = offer("rakuten", 50.0, ProductCondition.OCCASION, now - THREE_DAYS);
        Product product = product(staleNew, freshNew, staleOccasion);
        // Precomputed at aggregation time from a stale offer.
        product.getPrice().setMinPrice(staleOccasion);
        List<PriceHistory> history = product.getPrice().getNewPricehistory();

        AggregatedPrices fresh = service.freshPrices(product, Market.FR);

        assertThat(fresh.getOffers()).containsExactly(freshNew);
        assertThat(fresh.getMinPrice()).isSameAs(freshNew);
        assertThat(fresh.getConditions()).containsExactly(ProductCondition.NEW);
        assertThat(fresh.getNewPricehistory()).isSameAs(history);
        assertThat(service.bestPrice(product, Market.FR)).isSameAs(freshNew);
        assertThat(service.offersCount(product, Market.FR)).isEqualTo(1);
        // The indexed product is left untouched.
        assertThat(product.getPrice().getOffers()).hasSize(3);
        assertThat(product.bestPrice()).isSameAs(staleOccasion);
    }

    @Test
    void productWithOnlyStaleOffersHasNoPrice() {
        long now = NOW.toEpochMilli();
        AggregatedPrice stale = offer("rakuten", 9.9, ProductCondition.NEW, now - Duration.ofDays(28).toMillis());
        Product product = product(stale);
        product.getPrice().setMinPrice(stale);

        AggregatedPrices fresh = service.freshPrices(product, Market.FR);

        assertThat(fresh.getOffers()).isEmpty();
        assertThat(fresh.getMinPrice()).isNull();
        assertThat(fresh.getConditions()).isEmpty();
        assertThat(service.bestPrice(product, Market.FR)).isNull();
        assertThat(service.offersCount(product, Market.FR)).isZero();
    }

    @Test
    void lastOfferSeenIsTheLatestOfRecordedDateAndIndexedOffersStaleIncluded() {
        long now = NOW.toEpochMilli();
        AggregatedPrice staleNew = offer("darty", 849.99, ProductCondition.NEW, now - THREE_DAYS);
        AggregatedPrice staleOccasion = offer("rakuten", 500.0, ProductCondition.OCCASION, now - THREE_DAYS);
        Product product = product(staleNew, staleOccasion);
        // Recorded by the api: older than the stale NEW offer, more recent than the stale OCCASION one.
        product.getPrice().getLastOfferSeen().put(ProductCondition.NEW, now - THREE_DAYS - ONE_HOUR);
        product.getPrice().getLastOfferSeen().put(ProductCondition.OCCASION, now - ONE_HOUR);

        assertThat(service.lastOfferSeen(product, Market.FR, ProductCondition.NEW)).isEqualTo(now - THREE_DAYS);
        assertThat(service.lastOfferSeen(product, Market.FR, ProductCondition.OCCASION)).isEqualTo(now - ONE_HOUR);
        assertThat(service.freshPrices(product, Market.FR).getLastOfferSeen())
                .containsEntry(ProductCondition.OCCASION, now - ONE_HOUR);
    }

    @Test
    void lastOfferSeenAfterTheOffersWereDroppedComesFromTheRecordedDate() {
        long recorded = NOW.toEpochMilli() - THREE_DAYS;
        Product product = product();
        AggregatedPrices prices = product.getPrice();
        prices.getLastOfferSeen().put(ProductCondition.NEW, recorded);

        assertThat(service.lastOfferSeen(product, Market.FR, ProductCondition.NEW)).isEqualTo(recorded);
        assertThat(service.lastOfferSeen(product, Market.FR, ProductCondition.OCCASION)).isNull();
        assertThat(service.lastOfferSeen(null, Market.FR, ProductCondition.NEW)).isNull();
        prices.setLastOfferSeen(null);
        assertThat(service.lastOfferSeen(product, Market.FR, ProductCondition.NEW)).isNull();
    }

    /**
     * GOU-4375: an Austrian offer never shows on the French page, nor the reverse, wherever it is stored: under its
     * market, or still with the French ones on a product not aggregated since its source changed market.
     */
    @Test
    void eachEditionReadsTheOffersHistoryAndDatesOfItsMarket() {
        long now = NOW.toEpochMilli();
        AggregatedPrice french = offer("fnac", 120.0, ProductCondition.NEW, now - ONE_HOUR);
        AggregatedPrice austrian = offer("shop.at", 80.0, ProductCondition.OCCASION, now - ONE_HOUR);
        austrian.setMarket(Market.AT);
        AggregatedPrice misplaced = offer("other.at", 70.0, ProductCondition.NEW, now - ONE_HOUR);
        misplaced.setMarket(Market.AT);
        Product product = product(french, misplaced);
        product.getPrice().addOffer(austrian);
        List<PriceHistory> austrianHistory = List.of(new PriceHistory(now - THREE_DAYS, 90.0, "shop.at"));
        product.getPrice().forMarketToUpdate(Market.AT).setOccasionPricehistory(austrianHistory);
        product.getPrice().forMarketToUpdate(Market.AT).getLastOfferSeen()
                .put(ProductCondition.OCCASION, now - THREE_DAYS);

        assertThat(service.freshPrices(product, Market.FR).getOffers()).containsExactly(french);
        assertThat(service.bestPrice(product, Market.FR)).isSameAs(french);
        assertThat(service.offersCount(product, Market.FR)).isEqualTo(1);
        assertThat(service.lastOfferSeen(product, Market.FR, ProductCondition.OCCASION)).isNull();
        assertThat(service.freshPrices(product, Market.FR).getOccasionPricehistory()).isNullOrEmpty();

        assertThat(service.freshPrices(product, Market.AT).getOffers()).containsExactly(austrian);
        assertThat(service.bestPrice(product, Market.AT)).isSameAs(austrian);
        assertThat(service.lastOfferSeen(product, Market.AT, ProductCondition.OCCASION)).isEqualTo(now - ONE_HOUR);
        assertThat(service.freshPrices(product, Market.AT).getOccasionPricehistory()).isSameAs(austrianHistory);

        assertThat(service.offersCount(product, Market.BE)).isZero();
        assertThat(service.freshPrices(product, Market.BE).getMinPrice()).isNull();
        assertThat(service.lastOfferSeen(product, Market.BE, ProductCondition.NEW)).isNull();
    }

    /** A French product is listed on every edition, one offered in Austria only on the Austrian edition alone. */
    @Test
    void anEditionListsTheFrenchCatalogueAndTheProductsOfItsMarket() {
        long now = NOW.toEpochMilli();
        AggregatedPrice austrian = offer("shop.at", 80.0, ProductCondition.NEW, now - ONE_HOUR);
        austrian.setMarket(Market.AT);
        Product austrianOnly = product();
        austrianOnly.getPrice().addOffer(austrian);
        Product french = product(offer("fnac", 120.0, ProductCondition.NEW, now - ONE_HOUR));
        Product stale = product(offer("fnac", 120.0, ProductCondition.NEW, now - THREE_DAYS));

        assertThat(service.isListedIn(austrianOnly, Market.FR)).isFalse();
        assertThat(service.isListedIn(austrianOnly, Market.AT)).isTrue();
        assertThat(service.isListedIn(austrianOnly, Market.BE)).isFalse();
        for (Market market : Market.values()) {
            assertThat(service.isListedIn(french, market)).isTrue();
            assertThat(service.isListedIn(stale, market)).isFalse();
        }
    }

    @Test
    void productWithoutPricesStaysWithoutPrices() {
        Product product = new Product(1L);
        product.setPrice(null);

        assertThat(service.freshPrices(product, Market.FR)).isNull();
        assertThat(service.freshPrices(null, Market.FR)).isNull();
        assertThat(service.bestPrice(product, Market.FR)).isNull();
        assertThat(service.offersCount(product, Market.FR)).isZero();
    }

    /**
     * GOU-4775: the offers of the JSON-LD AggregateOffer ({@code selectAggregatedOffers} of {@code product-jsonld.ts}). The
     * headline offer is the cheapest second-hand offer even out of stock; its bucket holds occasion and refurbished
     * offers, never new ones, and only the offers the page lists in the headline currency.
     */
    @Test
    void priceRangeOffersAreTheListedOffersOfTheHeadlineBucketInStock() {
        long now = NOW.toEpochMilli() - ONE_HOUR;
        AggregatedPrice outOfStock = offer("backmarket", 399.0, ProductCondition.OCCASION, now);
        outOfStock.setQuantityInStock(0);
        AggregatedPrice occasion = offer("rakuten", 412.99, ProductCondition.OCCASION, now);
        occasion.setQuantityInStock(3);
        AggregatedPrice refurbished = offer("cdiscount", 479.0, ProductCondition.REFURBISHED, now);
        AggregatedPrice withoutUrl = offer("ebay", 430.0, ProductCondition.OCCASION, now);
        withoutUrl.setUrl(" ");
        AggregatedPrice otherCurrency = offer("amazon-us", 420.0, ProductCondition.OCCASION, now);
        otherCurrency.setCurrency(Currency.USD);
        AggregatedPrice stale = offer("old-shop", 300.0, ProductCondition.OCCASION, NOW.toEpochMilli() - THREE_DAYS);
        AggregatedPrice cheapNew = offer("fnac", 454.99, ProductCondition.NEW, now);
        AggregatedPrice expensiveNew = offer("darty", 723.69, ProductCondition.NEW, now);
        AggregatedPrices fresh = service.freshPrices(product(outOfStock, occasion, refurbished, withoutUrl,
                otherCurrency, stale, cheapNew, expensiveNew), Market.FR);

        assertThat(OfferFreshnessService.headlineOffer(fresh)).isSameAs(outOfStock);
        assertThat(OfferFreshnessService.priceRangeOffers(fresh)).containsExactly(occasion, refurbished);
    }

    @Test
    void priceRangeOffersOfANewHeadlineAreTheNewOffers() {
        long now = NOW.toEpochMilli() - ONE_HOUR;
        AggregatedPrice cheapNew = offer("fnac", 454.99, ProductCondition.NEW, now);
        AggregatedPrice expensiveNew = offer("darty", 723.69, ProductCondition.NEW, now);

        assertThat(OfferFreshnessService.priceRangeOffers(service.freshPrices(product(expensiveNew, cheapNew), Market.FR)))
                .containsExactly(cheapNew, expensiveNew);
    }

    /** As the JSON-LD: Google requires lowPrice, so a bucket whose offers are all out of stock still gives its range. */
    @Test
    void priceRangeOffersKeepTheOutOfStockOffersWhenTheyAreAllOutOfStock() {
        long now = NOW.toEpochMilli() - ONE_HOUR;
        AggregatedPrice first = offer("backmarket", 399.0, ProductCondition.OCCASION, now);
        first.setQuantityInStock(0);
        AggregatedPrice second = offer("rakuten", 450.0, ProductCondition.REFURBISHED, now);
        second.setQuantityInStock(-1);
        AggregatedPrice newOffer = offer("fnac", 454.99, ProductCondition.NEW, now);

        assertThat(OfferFreshnessService.priceRangeOffers(service.freshPrices(product(first, second, newOffer), Market.FR)))
                .containsExactly(first, second);
    }

    /**
     * As the JSON-LD: when the page lists no offer of the headline bucket (no URL), the listed new offers not known to
     * be out of stock, then any listed offer.
     */
    @Test
    void priceRangeOffersFallBackAsTheJsonLdWhenTheHeadlineBucketIsNotListed() {
        long now = NOW.toEpochMilli() - ONE_HOUR;
        AggregatedPrice unlisted = offer("backmarket", 399.0, ProductCondition.OCCASION, now);
        unlisted.setUrl(null);
        AggregatedPrice cheapNew = offer("fnac", 454.99, ProductCondition.NEW, now);
        AggregatedPrice expensiveNew = offer("darty", 723.69, ProductCondition.NEW, now);
        AggregatedPrice outOfStockNew = offer("boulanger", 499.0, ProductCondition.NEW, now);
        outOfStockNew.setQuantityInStock(0);

        AggregatedPrices fresh = service.freshPrices(product(unlisted, cheapNew, expensiveNew, outOfStockNew), Market.FR);
        assertThat(OfferFreshnessService.headlineOffer(fresh)).isSameAs(unlisted);
        assertThat(OfferFreshnessService.priceRangeOffers(fresh)).containsExactly(cheapNew, expensiveNew);

        AggregatedPrice outOfStockUsed = offer("rakuten", 450.0, ProductCondition.REFURBISHED, now);
        outOfStockUsed.setQuantityInStock(0);
        outOfStockUsed.setUrl("");
        AggregatedPrice listedOutOfStockNew = offer("ldlc", 520.0, ProductCondition.NEW, now);
        listedOutOfStockNew.setQuantityInStock(0);
        assertThat(OfferFreshnessService.priceRangeOffers(service.freshPrices(
                product(unlisted, outOfStockUsed, listedOutOfStockNew), Market.FR))).containsExactly(listedOutOfStockNew);
    }

    /** The page lists no offer without condition: no AggregateOffer, no range. */
    @Test
    void priceRangeOffersAreEmptyWithoutHeadlineOrWithAHeadlineWithoutCondition() {
        long now = NOW.toEpochMilli() - ONE_HOUR;

        assertThat(OfferFreshnessService.priceRangeOffers(service.freshPrices(
                product(offer("shop", 99.0, null, now)), Market.FR))).isEmpty();
        assertThat(OfferFreshnessService.priceRangeOffers(null)).isEmpty();
        assertThat(OfferFreshnessService.priceRangeOffers(service.freshPrices(
                product(offer("old-shop", 99.0, ProductCondition.NEW, NOW.toEpochMilli() - THREE_DAYS)), Market.FR))).isEmpty();
    }

    static AggregatedPrice offer(String datasource, double price, ProductCondition condition, Long timeStamp) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName(datasource);
        offer.setUrl("https://" + datasource + ".example/offer/" + price);
        offer.setOfferName(datasource + " offer");
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setProductState(condition);
        offer.setTimeStamp(timeStamp);
        return offer;
    }

    private static Product product(AggregatedPrice... offers) {
        Product product = new Product(9782070360024L);
        AggregatedPrices prices = new AggregatedPrices();
        prices.setOffers(Set.of(offers));
        EnumSet<ProductCondition> conditions = EnumSet.noneOf(ProductCondition.class);
        for (AggregatedPrice offer : offers) {
            if (offer.getProductState() != null) {
                conditions.add(offer.getProductState());
            }
        }
        prices.setConditions(conditions);
        prices.setNewPricehistory(new ArrayList<>());
        prices.setTrends(Map.of());
        product.setPrice(prices);
        product.setOffersCount(offers.length);
        return product;
    }
}
