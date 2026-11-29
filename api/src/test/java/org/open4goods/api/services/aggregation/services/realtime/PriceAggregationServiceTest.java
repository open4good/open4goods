package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.InStock;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductCondition;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Tests price aggregation behavior for offer-level logistics fields.
 */
class PriceAggregationServiceTest {

    private static final Logger LOGGER = LoggerFactory.getLogger(PriceAggregationServiceTest.class);

    /**
     * Verifies logistics fields are copied while price ordering remains item-price based.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void aggregatesOfferLogisticsWithoutChangingBestPriceRanking() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);

        DataFragment cheaperWithShipping = offer("merchant-a", "https://example.com/a", 100.0, 20.0, 2, 4);
        DataFragment expensiveFreeShipping = offer("merchant-b", "https://example.com/b", 105.0, 0.0, 1, 10);

        service.onDataFragment(cheaperWithShipping, product, new VerticalConfig());
        service.onDataFragment(expensiveFreeShipping, product, new VerticalConfig());

        AggregatedPrice best = product.bestPrice();

        assertThat(best.getDatasourceName()).isEqualTo("merchant-a");
        assertThat(best.getPrice()).isEqualTo(100.0);
        assertThat(best.getShippingCost()).isEqualTo(20.0);
        assertThat(best.getShippingTime()).isEqualTo(2);
        assertThat(best.getQuantityInStock()).isEqualTo(4);
        assertThat(product.getOffersCount()).isEqualTo(2);
    }

    /**
     * Verifies out-of-stock placeholder prices (Back Market publishes 1 EUR on
     * out-of-stock rows) never become offers nor the occasion minimum price.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void ignoresOutOfStockOffers() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);

        DataFragment outOfStock = offer("backmarket.fr", "https://example.com/oos", 1.0, 0.0, 2, 10,
                ProductCondition.OCCASION, InStock.OUTOFSTOCK);
        DataFragment inStock = offer("certideal.fr", "https://example.com/ok", 249.0, 0.0, 2, 3,
                ProductCondition.OCCASION, InStock.INSTOCK);

        service.onDataFragment(outOfStock, product, new VerticalConfig());
        assertThat(product.getPrice().getOffers()).isEmpty();
        assertThat(product.getPrice().getMinPrice()).isNull();
        assertThat(product.getPrice().getOccasionPricehistory()).isEmpty();

        service.onDataFragment(inStock, product, new VerticalConfig());

        assertThat(product.getOffersCount()).isEqualTo(1);
        assertThat(product.bestPrice().getDatasourceName()).isEqualTo("certideal.fr");
        assertThat(product.bestPrice().getPrice()).isEqualTo(249.0);
    }

    /**
     * Verifies fragments without explicit stock information are still aggregated.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void keepsOffersWithUnknownStock() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);

        service.onDataFragment(offer("merchant-a", "https://example.com/a", 100.0, 0.0, 2, 4,
                ProductCondition.NEW, null), product, new VerticalConfig());

        assertThat(product.getOffersCount()).isEqualTo(1);
    }

    /**
     * Verifies a merchant re-sending an offer at the same price refreshes its timestamp (GOU-1699). Offers are
     * kept in a {@code HashSet} and {@code Price} defines equality on price and currency only, so the stored and
     * the incoming offer used to tie and the stored one could survive, expiring 2 days after it was first seen
     * although the merchant kept listing it. Repeated because the tie depended on hash-set iteration order.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void sameDatasourceSamePriceKeepsMostRecentOffer() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        long now = System.currentTimeMillis();
        long seenBefore = now - Duration.ofHours(36).toMillis();

        for (int i = 0; i < 50; i++) {
            Product product = new Product(123L);
            DataFragment first = offer("darty.com", "https://example.com/darty", 849.99, 0.0, 2, 4);
            first.setLastIndexationDate(seenBefore);
            service.onDataFragment(first, product, new VerticalConfig());

            DataFragment again = offer("darty.com", "https://example.com/darty", 849.99, 0.0, 2, 4);
            again.setLastIndexationDate(now);
            service.onDataFragment(again, product, new VerticalConfig());

            assertThat(product.getPrice().getOffers()).singleElement()
                    .extracting(AggregatedPrice::getTimeStamp).isEqualTo(now);
            assertThat(product.getOffersCount()).isEqualTo(1);
        }
    }

    /**
     * Verifies the date an offer was last seen survives the expiry of the offer, per condition, and never moves
     * backwards (GOU-1699).
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void keepsLastOfferSeenAfterOffersExpire() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);
        long seen = System.currentTimeMillis() - Duration.ofDays(3).toMillis();

        DataFragment darty = offer("darty.com", "https://example.com/darty", 849.99, 0.0, 2, 4);
        darty.setLastIndexationDate(seen);
        product.getPrice().getOffers().add(new AggregatedPrice(darty));
        product.getPrice().getLastOfferSeen().put(ProductCondition.NEW, seen - 1000);
        product.getPrice().getLastOfferSeen().put(ProductCondition.OCCASION, seen + 1000);

        // Any later fragment of the product triggers the re-aggregation that drops the expired offer
        service.onDataFragment(offer("fnac.com", "https://example.com/fnac", 0.0, 0.0, 2, 4), product,
                new VerticalConfig());

        assertThat(product.getPrice().getOffers()).isEmpty();
        assertThat(product.getOffersCount()).isZero();
        assertThat(product.getPrice().getLastOfferSeen())
                .containsEntry(ProductCondition.NEW, seen)
                .containsEntry(ProductCondition.OCCASION, seen + 1000);
    }

    /**
     * Verifies a lower price from the same merchant and condition still wins over a more recent higher one within
     * one feed run (several rows of the datasource, for example several sellers).
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void sameDatasourceKeepsLowestPrice() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);

        service.onDataFragment(offer("darty.com", "https://example.com/a", 799.0, 0.0, 2, 4), product,
                new VerticalConfig());
        service.onDataFragment(offer("darty.com", "https://example.com/b", 849.99, 0.0, 2, 4), product,
                new VerticalConfig());

        assertThat(product.getPrice().getOffers()).singleElement()
                .extracting(AggregatedPrice::getPrice).isEqualTo(799.0);
    }

    /**
     * Verifies a price increase from a later feed run replaces the older lower price at once. The lower price,
     * still younger than 2 days, used to win until it expired, and the new price was dropped meanwhile.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void priceIncreaseOfALaterFeedRunReplacesTheOlderLowerPrice() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);
        long now = System.currentTimeMillis();

        DataFragment yesterday = offer("darty.com", "https://example.com/darty", 799.0, 0.0, 2, 4);
        yesterday.setLastIndexationDate(now - Duration.ofHours(24).toMillis());
        service.onDataFragment(yesterday, product, new VerticalConfig());
        DataFragment today = offer("darty.com", "https://example.com/darty", 849.99, 0.0, 2, 4);
        today.setLastIndexationDate(now);
        service.onDataFragment(today, product, new VerticalConfig());

        assertThat(product.getPrice().getOffers()).singleElement().satisfies(offer -> {
            assertThat(offer.getPrice()).isEqualTo(849.99);
            assertThat(offer.getTimeStamp()).isEqualTo(now);
        });
        assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(849.99);
        assertThat(product.getOffersCount()).isEqualTo(1);
    }

    /**
     * Verifies a cheaper row of the previous feed run, gone from this run, gives way to the pricier row this run
     * still lists, and that the result does not depend on the order of the offer set.
     */
    @Test
    void rowGoneFromTheLatestRunGivesWayToTheRowsOfThatRun() throws Exception {
        long now = System.currentTimeMillis();
        long previousRun = now - Duration.ofHours(24).toMillis();

        for (int i = 0; i < 50; i++) {
            Product product = new Product(123L);
            product.getPrice().getOffers().add(aggregated("cdiscount.com", "https://example.com/a", 799.0, previousRun));
            product.getPrice().getOffers().add(aggregated("cdiscount.com", "https://example.com/b", 869.0,
                    previousRun + Duration.ofMinutes(5).toMillis()));
            product.getPrice().getOffers().add(aggregated("cdiscount.com", "https://example.com/b", 869.0,
                    now - Duration.ofMinutes(10).toMillis()));
            product.getPrice().getOffers().add(aggregated("cdiscount.com", "https://example.com/c", 849.99, now));

            new PriceAggregationService(LOGGER).onProduct(product, new VerticalConfig());

            assertThat(product.getPrice().getOffers()).singleElement().satisfies(offer -> {
                assertThat(offer.getPrice()).isEqualTo(849.99);
                assertThat(offer.getUrl()).isEqualTo("https://example.com/c");
            });
        }
    }

    /**
     * Verifies the feed run boundary: an offer seen exactly {@link PriceAggregationService#FEED_RUN_WINDOW} before
     * the most recent one of its pair is in the same run, one millisecond more is an earlier run.
     */
    @Test
    void feedRunWindowBoundary() {
        long now = System.currentTimeMillis();
        AggregatedPrice latest = aggregated("darty.com", "https://example.com/darty", 849.99, now);
        AggregatedPrice sameRun = aggregated("darty.com", "https://example.com/other", 799.0,
                now - PriceAggregationService.FEED_RUN_WINDOW);
        AggregatedPrice earlierRun = aggregated("darty.com", "https://example.com/other", 799.0,
                now - PriceAggregationService.FEED_RUN_WINDOW - 1);

        assertThat(PriceAggregationService.currentOffer(List.of(latest, sameRun))).isSameAs(sameRun);
        assertThat(PriceAggregationService.currentOffer(List.of(sameRun, latest))).isSameAs(sameRun);
        assertThat(PriceAggregationService.currentOffer(List.of(latest, earlierRun))).isSameAs(latest);
        assertThat(PriceAggregationService.currentOffer(List.of(earlierRun, latest))).isSameAs(latest);
    }

    /** An offer without timestamp counts as seen at epoch 0: it never supersedes a dated offer. */
    @Test
    void offerWithoutTimestampNeverSupersedesADatedOffer() {
        long now = System.currentTimeMillis();
        AggregatedPrice dated = aggregated("darty.com", "https://example.com/darty", 849.99, now);
        AggregatedPrice undated = aggregated("darty.com", "https://example.com/other", 799.0, null);

        assertThat(PriceAggregationService.currentOffer(List.of(undated, dated))).isSameAs(dated);
    }

    /**
     * Verifies a condition left without offer loses its stored trend and still gets its history trimmed
     * (GOU-2277). The early return of the history computation used to freeze the last trend (here -1) and skip
     * the removal of entries older than 2 years or priced 0. The condition that still has an offer keeps a
     * recomputed trend.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void conditionWithoutOfferDropsItsTrendAndTrimsItsHistory() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);
        long now = System.currentTimeMillis();
        PriceHistory threeYearsAgo = new PriceHistory(now - Duration.ofDays(3 * 365).toMillis(), 259.0);
        PriceHistory zeroPrice = new PriceHistory(now - Duration.ofDays(20).toMillis(), 0.0);
        PriceHistory tenDaysAgo = new PriceHistory(now - Duration.ofDays(10).toMillis(), 199.0);
        product.getPrice().setOccasionPricehistory(new ArrayList<>(List.of(threeYearsAgo, zeroPrice, tenDaysAgo)));
        product.getPrice().getTrends().put(ProductCondition.OCCASION, -1);
        product.getPrice().getTrends().put(ProductCondition.NEW, -1);

        service.onDataFragment(offer("darty.com", "https://example.com/darty", 849.99, 0.0, 2, 4), product,
                new VerticalConfig());

        assertThat(product.getPrice().getTrends())
                .doesNotContainKey(ProductCondition.OCCASION)
                .containsEntry(ProductCondition.NEW, 0);
        assertThat(product.getPrice().getOccasionPricehistory()).containsExactly(tenDaysAgo);
        assertThat(product.getPrice().getNewPricehistory()).singleElement()
                .extracting(PriceHistory::getPrice).isEqualTo(849.99);
    }

    /**
     * Mirror of {@link #conditionWithoutOfferDropsItsTrendAndTrimsItsHistory()} for the new condition, the most
     * frequent case in production (discontinued products only sold second-hand): the NEW trend is removed and
     * the NEW history trimmed (GOU-2277).
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void newConditionWithoutOfferDropsItsTrendAndTrimsItsHistory() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);
        long now = System.currentTimeMillis();
        PriceHistory threeYearsAgo = new PriceHistory(now - Duration.ofDays(3 * 365).toMillis(), 899.0);
        PriceHistory tenDaysAgo = new PriceHistory(now - Duration.ofDays(10).toMillis(), 799.0);
        product.getPrice().setNewPricehistory(new ArrayList<>(List.of(threeYearsAgo, tenDaysAgo)));
        product.getPrice().getTrends().put(ProductCondition.NEW, -1);

        service.onDataFragment(offer("backmarket.fr", "https://example.com/bm", 499.0, 0.0, 2, 4,
                ProductCondition.OCCASION, InStock.INSTOCK), product, new VerticalConfig());

        assertThat(product.getPrice().getTrends())
                .doesNotContainKey(ProductCondition.NEW)
                .containsEntry(ProductCondition.OCCASION, 0);
        assertThat(product.getPrice().getNewPricehistory()).containsExactly(tenDaysAgo);
    }

    /**
     * Verifies stored history entries without timestamp or price are dropped instead of failing the
     * aggregation. The history of a condition without offer is now read again (GOU-2277), and legacy data may
     * hold such entries: an exception on the partial update path would lose the whole realtime buffer.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void historyEntriesWithoutTimestampOrPriceAreDropped() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);
        long now = System.currentTimeMillis();
        PriceHistory tenDaysAgo = new PriceHistory(now - Duration.ofDays(10).toMillis(), 199.0);
        product.getPrice().setOccasionPricehistory(new ArrayList<>(Arrays.asList(
                new PriceHistory(null, 199.0),
                new PriceHistory(now - Duration.ofDays(5).toMillis(), null),
                null,
                tenDaysAgo)));

        service.onDataFragment(offer("darty.com", "https://example.com/darty", 849.99, 0.0, 2, 4), product,
                new VerticalConfig());

        assertThat(product.getPrice().getOccasionPricehistory()).containsExactly(tenDaysAgo);
        assertThat(product.getOffersCount()).isEqualTo(1);
    }

    private static AggregatedPrice aggregated(String datasource, String url, double priceValue, Long seenAt) {
        AggregatedPrice offer = new AggregatedPrice(offer(datasource, url, priceValue, 0.0, 2, 4));
        offer.setTimeStamp(seenAt);
        return offer;
    }

    private static DataFragment offer(String datasource, String url, double priceValue, double shippingCost,
            int shippingTime, int quantityInStock) {
        return offer(datasource, url, priceValue, shippingCost, shippingTime, quantityInStock,
                ProductCondition.NEW, InStock.INSTOCK);
    }

    private static DataFragment offer(String datasource, String url, double priceValue, double shippingCost,
            int shippingTime, int quantityInStock, ProductCondition condition, InStock stock) {
        DataFragment fragment = DataFragment.newOffer(url, datasource);
        fragment.addName("Offer " + datasource);
        fragment.setProductState(condition);
        fragment.setInStock(stock);
        fragment.setShippingCost(shippingCost);
        fragment.setShippingTime(shippingTime);
        fragment.setQuantityInStock(quantityInStock);

        Price price = new Price();
        price.setCurrency(Currency.EUR);
        price.setPrice(priceValue);
        price.setTimeStamp(System.currentTimeMillis());
        fragment.setPrice(price);
        return fragment;
    }
}
