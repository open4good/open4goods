package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.Mockito.mock;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.localization.SecondMarket;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.AggregatedPrices;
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

    /** Feed keys as {@code FeedKeys} builds them: configuration name and URL label (GOU-4802). */
    private static final String DARTY_FEED_A = "darty.com.yml | https://productdata.awin.com/<redacted> #4c0cf312e02d";
    private static final String DARTY_FEED_B = "darty.com.yml | https://productdata.awin.com/<redacted> #9a1b2c3d4e5f";
    private static final String FNAC_FEED = "fnac.com.yml | https://feeds.example.org/<redacted> #0123456789ab";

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
        PriceHistory threeYearsAgo = new PriceHistory(now - Duration.ofDays(3 * 365).toMillis(), 259.0, null);
        PriceHistory zeroPrice = new PriceHistory(now - Duration.ofDays(20).toMillis(), 0.0, null);
        PriceHistory tenDaysAgo = new PriceHistory(now - Duration.ofDays(10).toMillis(), 199.0, null);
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
        PriceHistory threeYearsAgo = new PriceHistory(now - Duration.ofDays(3 * 365).toMillis(), 899.0, null);
        PriceHistory tenDaysAgo = new PriceHistory(now - Duration.ofDays(10).toMillis(), 799.0, null);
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
        PriceHistory tenDaysAgo = new PriceHistory(now - Duration.ofDays(10).toMillis(), 199.0, null);
        product.getPrice().setOccasionPricehistory(new ArrayList<>(Arrays.asList(
                new PriceHistory(null, 199.0, null),
                new PriceHistory(now - Duration.ofDays(5).toMillis(), null, null),
                null,
                tenDaysAgo)));

        service.onDataFragment(offer("darty.com", "https://example.com/darty", 849.99, 0.0, 2, 4), product,
                new VerticalConfig());

        assertThat(product.getPrice().getOccasionPricehistory()).containsExactly(tenDaysAgo);
        assertThat(product.getOffersCount()).isEqualTo(1);
    }

    /**
     * Hisense WF3S8043BB3 on 2026-11-28: e.leclerc at 339.99 EUR, rueducommerce.fr at 1,031.34 EUR. The new history
     * entry records e.leclerc as the merchant of the best price (GOU-3000); the entries recorded before keep no
     * merchant.
     */
    @Test
    void historyEntryRecordsTheMerchantOfTheBestPrice() throws Exception {
        long now = System.currentTimeMillis();
        Product product = new Product(6901101830371L);
        List<PriceHistory> legacy = List.of(
                new PriceHistory(now - Duration.ofDays(32).toMillis(), 399.0, null),
                new PriceHistory(now - Duration.ofDays(29).toMillis(), 1031.34, null),
                new PriceHistory(now - Duration.ofDays(9).toMillis(), 399.99, null));
        product.getPrice().setNewPricehistory(new ArrayList<>(legacy));
        product.getPrice().getOffers().add(aggregated("e.leclerc", "https://example.com/leclerc", 339.99, now));
        product.getPrice().getOffers().add(aggregated("rueducommerce.fr", "https://example.com/rdc", 1031.34, now));

        new PriceAggregationService(LOGGER).onProduct(product, new VerticalConfig());

        assertThat(product.getPrice().getNewPricehistory()).hasSize(4).startsWith(legacy.toArray(PriceHistory[]::new));
        assertThat(product.getPrice().getNewPricehistory().getLast())
                .isEqualTo(new PriceHistory(now, 339.99, "e.leclerc"));
    }

    /**
     * Realme GT 7 (6941764466838): darty.com's 399 EUR offer is gone, fnac.com's 1,000 EUR is the only one left. The
     * new entry is fnac.com's, so that readers can tell a change of merchant from a price change.
     */
    @Test
    void bestPriceOfAnotherMerchantIsRecordedWithItsMerchant() throws Exception {
        long now = System.currentTimeMillis();
        Product product = new Product(6941764466838L);
        PriceHistory darty = new PriceHistory(now - Duration.ofDays(10).toMillis(), 399.0, "darty.com");
        product.getPrice().setNewPricehistory(new ArrayList<>(List.of(darty)));
        product.getPrice().getOffers().add(aggregated("fnac.com", "https://example.com/fnac", 1000.0, now));

        new PriceAggregationService(LOGGER).onProduct(product, new VerticalConfig());

        assertThat(product.getPrice().getNewPricehistory())
                .containsExactly(darty, new PriceHistory(now, 1000.0, "fnac.com"));
    }

    /**
     * Two merchants at the same price swap places from one aggregation to the next: a swap alone adds no entry, but
     * today's entry, refreshed, takes the merchant of the current best price.
     */
    @Test
    void sameBestPriceFromAnotherMerchantAddsNoEntryAndRefreshesTodaysOne() throws Exception {
        long now = System.currentTimeMillis();
        PriceHistory yesterday = new PriceHistory(now - Duration.ofDays(1).toMillis(), 1000.0, "fnac.com");
        Product product = new Product(6941764466838L);
        product.getPrice().setNewPricehistory(new ArrayList<>(List.of(yesterday)));
        product.getPrice().getOffers().add(aggregated("rakuten.com", "https://example.com/rakuten", 1000.0, now));

        new PriceAggregationService(LOGGER).onProduct(product, new VerticalConfig());

        assertThat(product.getPrice().getNewPricehistory()).containsExactly(yesterday);

        Product refreshed = new Product(6941764466838L);
        refreshed.getPrice().setNewPricehistory(new ArrayList<>(List.of(new PriceHistory(now, 1000.0, "fnac.com"))));
        refreshed.getPrice().getOffers().add(aggregated("rakuten.com", "https://example.com/rakuten", 1000.0, now));

        new PriceAggregationService(LOGGER).onProduct(refreshed, new VerticalConfig());

        assertThat(refreshed.getPrice().getNewPricehistory())
                .containsExactly(new PriceHistory(now, 1000.0, "rakuten.com"));
    }

    /**
     * Verifies {@link PriceAggregationService#refreshPrices}, replayed by the expired price sweep (GOU-3099), gives
     * the same best offer, offers count and conditions as {@code onProduct} on mixed fresh and expired offers: the
     * expired cheaper offer is dropped, the fresh more expensive one becomes the best offer.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void refreshPricesMatchesOnProductOnMixedOffers() throws Exception {
        long now = System.currentTimeMillis();
        long expired = now - Duration.ofDays(3).toMillis();
        Product aggregated = mixedOffersProduct(now, expired);
        Product refreshed = mixedOffersProduct(now, expired);

        new PriceAggregationService(LOGGER).onProduct(aggregated, new VerticalConfig());
        new PriceAggregationService(LOGGER).refreshPrices(refreshed, now);

        assertThat(refreshed.getOffersCount()).isEqualTo(2).isEqualTo(aggregated.getOffersCount());
        assertThat(refreshed.getPrice().getMinPrice().getDatasourceName()).isEqualTo("fnac.com");
        assertThat(refreshed.getPrice().getMinPrice().getPrice()).isEqualTo(649.0);
        assertThat(refreshed.getPrice().getMinPrice().getDatasourceName())
                .isEqualTo(aggregated.getPrice().getMinPrice().getDatasourceName());
        assertThat(refreshed.getPrice().getMinPrice().getPrice())
                .isEqualTo(aggregated.getPrice().getMinPrice().getPrice());
        assertThat(refreshed.getPrice().getConditions())
                .containsExactlyInAnyOrder(ProductCondition.NEW, ProductCondition.OCCASION)
                .containsExactlyInAnyOrderElementsOf(aggregated.getPrice().getConditions());
        assertThat(refreshed.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
                .containsExactlyInAnyOrder("fnac.com", "backmarket.fr");
        assertThat(refreshed.getPrice().getDatasources())
                .containsExactlyInAnyOrder("fnac.com", "backmarket.fr")
                .containsExactlyInAnyOrderElementsOf(aggregated.getPrice().getDatasources());
    }

    /**
     * Verifies a product whose offers have all expired ends with no offer, no best offer and no condition.
     */
    @Test
    void refreshPricesWithOnlyExpiredOffersClearsTheBestOffer() {
        long now = System.currentTimeMillis();
        long expired = now - Duration.ofDays(3).toMillis();
        Product product = new Product(123L);
        AggregatedPrice darty = aggregated("darty.com", "https://example.com/darty", 599.0, expired);
        product.getPrice().getOffers().add(darty);
        product.getPrice().getOffers().add(aggregated("fnac.com", "https://example.com/fnac", 649.0, expired));
        product.getPrice().setMinPrice(darty);
        product.getPrice().getConditions().add(ProductCondition.NEW);
        product.getPrice().getDatasources().addAll(List.of("darty.com", "fnac.com"));
        product.setOffersCount(2);

        new PriceAggregationService(LOGGER).refreshPrices(product, now);

        assertThat(product.getOffersCount()).isZero();
        assertThat(product.getPrice().getMinPrice()).isNull();
        assertThat(product.getPrice().getOffers()).isEmpty();
        assertThat(product.getPrice().getConditions()).isEmpty();
        assertThat(product.getPrice().getDatasources()).isEmpty();
        assertThat(product.getPrice().getLastOfferSeen()).containsEntry(ProductCondition.NEW, expired);
    }

    /**
     * GOU-5705, GOU-5708: an offer seen 3 days ago stays while its {@code expiresAt} is in the future, only while the
     * feed line registry skips lines; a past {@code expiresAt} keeps the 2 days.
     */
    @Test
    void refreshPricesKeepsAnOfferWhoseExpiresAtIsInTheFuture() {
        long now = System.currentTimeMillis();
        long seen = now - Duration.ofDays(3).toMillis();

        OfferExpiryByFeedRead skipping = new OfferExpiryByFeedRead(Mode.OFF, 0, null);
        skipping.follow(mock(OfferExpiryByFeedRead.FollowedOffers.class));
        Product kept = expiringProduct(seen, now + Duration.ofDays(5).toMillis());
        new PriceAggregationService(LOGGER, null, skipping).refreshPrices(kept, now);
        assertThat(kept.getOffersCount()).isEqualTo(1);
        assertThat(kept.getPrice().getMinPrice().getDatasourceName()).isEqualTo("darty.com");
        assertThat(kept.getPrice().getMinPrice().getExpiresAt()).isEqualTo(now + Duration.ofDays(5).toMillis());

        Product ignored = expiringProduct(seen, now + Duration.ofDays(5).toMillis());
        new PriceAggregationService(LOGGER).refreshPrices(ignored, now);
        assertThat(ignored.getOffersCount()).isZero();
        assertThat(ignored.getPrice().getMinPrice()).isNull();

        Product past = expiringProduct(seen, now - 1);
        new PriceAggregationService(LOGGER, null, skipping).refreshPrices(past, now);
        assertThat(past.getOffersCount()).isZero();
    }

    private static Product expiringProduct(long seenAt, long expiresAt) {
        Product product = new Product(124L);
        AggregatedPrice darty = aggregated("darty.com", "https://example.com/darty", 599.0, seenAt);
        darty.setExpiresAt(expiresAt);
        product.getPrice().getOffers().add(darty);
        product.getPrice().setMinPrice(darty);
        product.setOffersCount(1);
        return product;
    }

    /**
     * GOU-3211: on a product of a vertical, fnac.com changes its price while darty.com stays the cheapest. The merchant
     * history records fnac.com's prices; the best price history keeps darty.com's only.
     */
    @Test
    void merchantHistoryRecordsTheOffersThatAreNotTheBestOne() {
        long now = System.currentTimeMillis();
        long yesterday = now - Duration.ofDays(1).toMillis();
        Product product = new Product(6941764466838L);
        product.setVertical("smartphone");
        PriceHistory darty = new PriceHistory(yesterday, 399.0, "darty.com");
        product.getPrice().setNewPricehistory(new ArrayList<>(List.of(darty)));
        product.getPrice().setNewMerchantPricehistory(new ArrayList<>(List.of(darty,
                new PriceHistory(yesterday, 649.0, "fnac.com"))));
        product.getPrice().getOffers().add(aggregated("darty.com", "https://example.com/darty", 399.0, now));
        product.getPrice().getOffers().add(aggregated("fnac.com", "https://example.com/fnac", 629.0, now));

        new PriceAggregationService(LOGGER).refreshPrices(product, now);

        assertThat(product.getPrice().getNewPricehistory()).containsExactly(darty);
        assertThat(product.getPrice().getNewMerchantPricehistory()).containsExactly(darty,
                new PriceHistory(yesterday, 649.0, "fnac.com"), new PriceHistory(now, 629.0, "fnac.com"));
        assertThat(product.getPrice().getOccasionMerchantPricehistory()).isEmpty();
    }

    /** GOU-3211: a product without vertical (a book) gets no merchant history, and keeps the one it has. */
    @Test
    void productWithoutVerticalGetsNoMerchantHistory() {
        long now = System.currentTimeMillis();
        PriceHistory kept = new PriceHistory(now - Duration.ofDays(1).toMillis(), 19.9, "fnac.com");
        Product book = new Product(9782070368228L);
        book.getPrice().getOffers().add(aggregated("fnac.com", "https://example.com/fnac", 18.9, now));
        Product formerlyInAVertical = new Product(9782070368229L);
        formerlyInAVertical.getPrice().setNewMerchantPricehistory(new ArrayList<>(List.of(kept)));
        formerlyInAVertical.getPrice().getOffers().add(aggregated("fnac.com", "https://example.com/fnac", 18.9, now));

        new PriceAggregationService(LOGGER).refreshPrices(book, now);
        new PriceAggregationService(LOGGER).refreshPrices(formerlyInAVertical, now);

        assertThat(book.getPrice().getNewMerchantPricehistory()).isEmpty();
        assertThat(book.getPrice().getNewPricehistory()).hasSize(1);
        assertThat(formerlyInAVertical.getPrice().getNewMerchantPricehistory()).containsExactly(kept);
    }

    /**
     * GOU-4580: the feed row read NEW yesterday is read REFURBISHED today (same merchant, same url). Offers are kept per
     * (datasource, condition) pair: the refurbished offer is added at once, the former NEW one stays until it expires,
     * {@code VALID_UNTIL_DURATION} (2 days) after it was last seen.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void offerWhoseConditionChangesKeepsItsFormerOneUntilItExpires() throws Exception {
        long now = System.currentTimeMillis();
        String url = "https://example.com/tcl-65p635-reconditionne";
        Product product = new Product(637962135404L);
        product.setVertical("tv");
        product.getPrice().getOffers().add(aggregated("fnac.com", url, 319.0, now - Duration.ofDays(1).toMillis()));
        PriceAggregationService service = new PriceAggregationService(LOGGER);

        service.onDataFragment(offer("fnac.com", url, 319.0, 0.0, 2, 4, ProductCondition.REFURBISHED, InStock.INSTOCK),
                product, new VerticalConfig());

        assertThat(product.getPrice().getConditions())
                .containsExactlyInAnyOrder(ProductCondition.NEW, ProductCondition.REFURBISHED);
        assertThat(product.getOffersCount()).isEqualTo(2);

        service.refreshPrices(product, now + Duration.ofHours(25).toMillis());

        assertThat(product.getPrice().getConditions()).containsExactly(ProductCondition.REFURBISHED);
        assertThat(product.getOffersCount()).isEqualTo(1);
        assertThat(product.getPrice().getOccasionPricehistory()).singleElement()
                .extracting(PriceHistory::getPrice).isEqualTo(319.0);
        assertThat(product.getPrice().getOccasionMerchantPricehistory()).singleElement()
                .extracting(PriceHistory::getPrice).isEqualTo(319.0);
        assertThat(product.getPrice().getTrends()).containsOnlyKeys(ProductCondition.OCCASION);
    }

    /** GOU-4580: an offer without condition does not stop the aggregation, and gives no condition to the product. */
    @Test
    void offerWithoutConditionDoesNotStopTheAggregation() throws Exception {
        Product product = new Product(123L);

        new PriceAggregationService(LOGGER).onDataFragment(
                offer("inconnu.fr", "https://example.com/x", 99.0, 0.0, 2, 4, null, InStock.INSTOCK), product,
                new VerticalConfig());

        assertThat(product.getOffersCount()).isEqualTo(1);
        assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(99.0);
        assertThat(product.getPrice().getConditions()).isEmpty();
        assertThat(product.hasOccasions()).isFalse();
    }

    /**
     * GOU-4802: an offer read from a feed keeps the key of its feed, the best offer included, and the product lists
     * the feed keys of its offers; an offer from no feed (crawl, microdata) has no key and adds none.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void feedOfferKeepsItsFeedKeyAndTheProductListsIt() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);
        DataFragment fromFeed = offer("darty.com", "https://example.com/darty", 599.0, 0.0, 2, 4);
        fromFeed.setFeedKey(DARTY_FEED_A);
        DataFragment crawled = offer("fnac.com", "https://example.com/fnac", 649.0, 0.0, 2, 4);

        service.onDataFragment(fromFeed, product, new VerticalConfig());
        service.onDataFragment(crawled, product, new VerticalConfig());

        assertThat(product.getPrice().getOffers())
                .extracting(AggregatedPrice::getDatasourceName, AggregatedPrice::getFeedKey)
                .containsExactlyInAnyOrder(tuple("darty.com", DARTY_FEED_A), tuple("fnac.com", null));
        assertThat(product.getPrice().getMinPrice().getFeedKey()).isEqualTo(DARTY_FEED_A);
        assertThat(product.getPrice().getOfferFeedKeys()).containsExactly(DARTY_FEED_A);
    }

    /**
     * GOU-4802: a product whose offers come from no feed lists no feed key.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void offersFromNoFeedListNoFeedKey() throws Exception {
        Product product = new Product(123L);

        new PriceAggregationService(LOGGER).onDataFragment(
                offer("fnac.com", "https://example.com/fnac", 649.0, 0.0, 2, 4), product, new VerticalConfig());

        assertThat(product.getPrice().getOffers()).singleElement().extracting(AggregatedPrice::getFeedKey).isNull();
        assertThat(product.getPrice().getOfferFeedKeys()).isEmpty();
    }

    /**
     * GOU-4802: only the feed keys of the kept offers are listed. Two feeds giving the same datasource name and
     * condition keep one offer, the one of the latest feed run, so only its key; the key of an expired offer leaves
     * the list.
     */
    @Test
    void onlyTheFeedKeysOfTheKeptOffersAreListed() {
        long now = System.currentTimeMillis();
        Product product = new Product(123L);
        AggregatedPrice earlierRun = aggregated("darty.com", "https://example.com/darty-a", 599.0,
                now - Duration.ofHours(20).toMillis());
        earlierRun.setFeedKey(DARTY_FEED_A);
        AggregatedPrice latestRun = aggregated("darty.com", "https://example.com/darty-b", 609.0, now);
        latestRun.setFeedKey(DARTY_FEED_B);
        AggregatedPrice expired = aggregated("fnac.com", "https://example.com/fnac", 649.0,
                now - Duration.ofDays(3).toMillis());
        expired.setFeedKey(FNAC_FEED);
        product.getPrice().getOffers().addAll(List.of(earlierRun, latestRun, expired));
        product.getPrice().getOfferFeedKeys().addAll(List.of(DARTY_FEED_A, FNAC_FEED));

        new PriceAggregationService(LOGGER).refreshPrices(product, now);

        assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getFeedKey)
                .containsExactly(DARTY_FEED_B);
        assertThat(product.getPrice().getOfferFeedKeys()).containsExactly(DARTY_FEED_B);
    }

    /**
     * GOU-4896: a row read again out of stock removes its stored offer at once, in the shown offers and in those kept
     * for the other feeds, and the best price and the count follow. Its price history stays: the price was real.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void rowReadAgainOutOfStockRemovesItsStoredOffer() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product product = new Product(123L);
        service.onDataFragment(offer("darty.com", "https://example.com/darty", 599.0, 0.0, 2, 4), product, new VerticalConfig());
        service.onDataFragment(offer("fnac.com", "https://example.com/fnac", 649.0, 0.0, 2, 4), product, new VerticalConfig());
        assertThat(product.bestPrice().getDatasourceName()).isEqualTo("darty.com");
        assertThat(product.bestPrice().getStockStatus()).isEqualTo(InStock.INSTOCK);

        DataFragment outOfStock = offer("darty.com", "https://example.com/darty", 599.0, 0.0, 2, 4,
                ProductCondition.NEW, InStock.OUTOFSTOCK);
        // A row out of stock may give no price at all
        outOfStock.setPrice(null);
        service.onDataFragment(outOfStock, product, new VerticalConfig());

        assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
                .containsExactly("fnac.com");
        assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(649.0);
        assertThat(product.getOffersCount()).isEqualTo(1);
        assertThat(product.getPrice().getNewPricehistory()).extracting(PriceHistory::getPrice).contains(599.0);
        assertThat(product.getPrice().getLastOfferSeen()).containsKey(ProductCondition.NEW);
    }

    /**
     * GOU-4896: only the offers of the row itself are removed: not the one of another seller of the marketplace with
     * the same title, nor the one of another merchant, nor one seen after the row was read.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void rowOutOfStockKeepsTheOffersOfTheOtherRows() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        long now = System.currentTimeMillis();
        DataFragment outOfStock = offer("rakuten.com", "https://example.com/seller-a", 99.0, 0.0, 2, 4,
                ProductCondition.NEW, InStock.OUTOFSTOCK);
        outOfStock.setLastIndexationDate(now);

        for (AggregatedPrice other : List.of(
                aggregated("rakuten.com", "https://example.com/seller-b", 109.0, now - 1000),
                aggregated("fnac.com", "https://example.com/seller-a", 109.0, now - 1000),
                aggregated("rakuten.com", "https://example.com/seller-a", 109.0, now + 1000))) {
            other.setOfferName(outOfStock.longestName());
            Product product = new Product(123L);
            product.getPrice().getOffers().add(other);

            service.onDataFragment(outOfStock, product, new VerticalConfig());

            assertThat(product.getPrice().getOffers()).containsExactly(other);
            assertThat(product.getOffersCount()).isEqualTo(1);
        }
    }

    /**
     * GOU-4896: an offer whose stock is unknown stays shown, and says it is unknown; read again unknown, it replaces
     * the one read in stock.
     *
     * @throws Exception when aggregation fails
     */
    @Test
    void offerWithUnknownStockIsKeptAsUnknown() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        long now = System.currentTimeMillis();
        Product product = new Product(123L);
        AggregatedPrice inStock = aggregated("darty.com", "https://example.com/darty", 599.0, now - 1000);
        product.getPrice().getOffers().add(inStock);
        DataFragment unknown = offer("darty.com", "https://example.com/darty", 599.0, 0.0, 2, 4,
                ProductCondition.NEW, InStock.UNKNOWN);
        unknown.setLastIndexationDate(now);

        service.onDataFragment(unknown, product, new VerticalConfig());

        assertThat(product.getOffersCount()).isEqualTo(1);
        assertThat(product.getPrice().getMinPrice().getStockStatus()).isEqualTo(InStock.UNKNOWN);
    }

    /**
     * GOU-4375: each market has its own best offer, count, history, trend and dates; the cheaper Austrian offer never
     * becomes the French best price, and its out-of-stock row withdraws the Austrian offer only.
     */
    @Test
    void eachMarketHasItsOwnPrices() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        VerticalConfig vertical = new VerticalConfig();
        Product product = new Product(123L);
        product.setVertical("tv");

        service.onDataFragment(offer("darty.com", "https://darty.com/a", 599.0, 0.0, 2, 4), product, vertical);
        service.onDataFragment(austrian(offer("mediamarkt.at", "https://mediamarkt.at/a", 499.0, 0.0, 2, 4)), product,
                vertical);
        service.onDataFragment(austrian(offer("cyberport.at", "https://cyberport.at/a", 519.0, 0.0, 2, 4)), product,
                vertical);

        AggregatedPrices french = product.getPrice();
        AggregatedPrices austrian = french.forMarket(Market.AT);
        assertThat(french.getOffers()).extracting(AggregatedPrice::getDatasourceName).containsExactly("darty.com");
        assertThat(french.getMinPrice().getPrice()).isEqualTo(599.0);
        assertThat(product.getOffersCount()).isEqualTo(1);
        assertThat(french.getNewPricehistory()).extracting(PriceHistory::getPrice).containsExactly(599.0);
        assertThat(french.getNewMerchantPricehistory()).extracting(PriceHistory::datasourceName)
                .containsExactly("darty.com");
        assertThat(austrian.getOffers()).extracting(AggregatedPrice::getDatasourceName)
                .containsExactlyInAnyOrder("mediamarkt.at", "cyberport.at");
        assertThat(austrian.getMinPrice().getDatasourceName()).isEqualTo("mediamarkt.at");
        assertThat(austrian.getConditions()).containsExactly(ProductCondition.NEW);
        assertThat(product.offersCount(Market.AT)).isEqualTo(2);
        assertThat(austrian.getNewPricehistory()).extracting(PriceHistory::datasourceName)
                .containsExactly("mediamarkt.at");
        assertThat(austrian.getNewMerchantPricehistory()).extracting(PriceHistory::datasourceName)
                .containsExactlyInAnyOrder("mediamarkt.at", "cyberport.at");
        assertThat(austrian.getLastOfferSeen()).containsOnlyKeys(ProductCondition.NEW);
        // The sweeps and the purge find the product by the datasources of every market
        assertThat(french.getDatasources()).containsExactlyInAnyOrder("darty.com", "mediamarkt.at", "cyberport.at");

        // Out of stock in Austria: the French prices do not move
        service.onDataFragment(austrian(offer("mediamarkt.at", "https://mediamarkt.at/a", 499.0, 0.0, 2, 0,
                ProductCondition.NEW, InStock.OUTOFSTOCK)), product, vertical);

        assertThat(french.forMarket(Market.AT).getOffers()).extracting(AggregatedPrice::getDatasourceName)
                .containsExactly("cyberport.at");
        assertThat(french.forMarket(Market.AT).getMinPrice().getPrice()).isEqualTo(519.0);
        assertThat(product.offersCount(Market.AT)).isEqualTo(1);
        assertThat(french.getMinPrice().getPrice()).isEqualTo(599.0);
        assertThat(product.getOffersCount()).isEqualTo(1);
    }

    /** GOU-4375: an offer of another market found among the French ones is moved to its market before any computation. */
    @Test
    void anAustrianOfferAmongTheFrenchOnesIsSeparatedBeforeTheComputation() {
        long now = System.currentTimeMillis();
        Product product = new Product(123L);
        AggregatedPrice austrian = aggregated("mediamarkt.at", "https://mediamarkt.at/a", 499.0, now);
        austrian.setMarket(Market.AT);
        product.getPrice().getOffers().add(aggregated("darty.com", "https://darty.com/a", 599.0, now));
        product.getPrice().getOffers().add(austrian);
        product.getPrice().setMinPrice(austrian);
        product.setOffersCount(2);

        new PriceAggregationService(LOGGER).refreshPrices(product, now);

        assertThat(product.getPrice().getOffers()).extracting(AggregatedPrice::getDatasourceName)
                .containsExactly("darty.com");
        assertThat(product.getPrice().getMinPrice().getPrice()).isEqualTo(599.0);
        assertThat(product.getOffersCount()).isEqualTo(1);
        assertThat(product.getPrice().getNewPricehistory()).extracting(PriceHistory::getPrice).containsExactly(599.0);
        assertThat(product.getPrice().forMarket(Market.AT).getMinPrice().getPrice()).isEqualTo(499.0);
        assertThat(product.offersCount(Market.AT)).isEqualTo(1);
    }

    /** GOU-4375: a product sold in France only gets no entry for another market. */
    @Test
    void aFrenchProductHasNoOtherMarket() {
        long now = System.currentTimeMillis();
        Product product = mixedOffersProduct(now, now - Duration.ofDays(3).toMillis());

        new PriceAggregationService(LOGGER).refreshPrices(product, now);

        assertThat(product.getPrice().getMarkets()).isNull();
    }

    /**
     * GOU-5237: a row of a source declared for Belgium gives the same offer on both markets, the Belgian one without
     * the French delivery and with an unknown stock; without a declaration it gives the French one only, and the French
     * prices are the same in both cases.
     */
    @Test
    void aSourceDeclaredForASecondMarketGivesItsOfferThereToo() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        Product undeclared = smartphone();
        service.onDataFragment(offer("cdiscount.com", "https://cdiscount.com/a", 299.0, 4.99, 2, 4), undeclared,
                new VerticalConfig());
        assertThat(undeclared.getPrice().getMarkets()).isNull();

        Product declared = smartphone();
        service.onDataFragment(declaredForBelgium(offer("cdiscount.com", "https://cdiscount.com/a", 299.0, 4.99, 2, 4)),
                declared, new VerticalConfig());

        assertThat(declared.getOffersCount()).isEqualTo(1);
        AggregatedPrice french = declared.getPrice().getMinPrice();
        assertThat(french).usingRecursiveComparison().ignoringFields("timeStamp")
                .isEqualTo(undeclared.getPrice().getMinPrice());
        assertThat(List.of(french.getShippingCost(), french.getShippingTime(), french.getQuantityInStock()))
                .containsExactly(4.99, 2, 4);
        assertThat(french.getHomeMarket()).isNull();

        assertThat(declared.offersCount(Market.BE)).isEqualTo(1);
        AggregatedPrice belgian = declared.getPrice().forMarket(Market.BE).getMinPrice();
        assertThat(belgian.getDatasourceName()).isEqualTo("cdiscount.com");
        assertThat(belgian.getUrl()).isEqualTo(french.getUrl());
        assertThat(belgian.getPrice()).isEqualTo(299.0);
        assertThat(belgian.getProductState()).isEqualTo(ProductCondition.NEW);
        assertThat(belgian.getTimeStamp()).isEqualTo(french.getTimeStamp());
        assertThat(belgian.getMarket()).isEqualTo(Market.BE);
        assertThat(belgian.getHomeMarket()).isEqualTo(Market.FR);
        assertThat(belgian.getStockStatus()).isEqualTo(InStock.UNKNOWN);
        assertThat(belgian.getShippingCost()).isNull();
        assertThat(belgian.getShippingTime()).isNull();
        assertThat(belgian.getQuantityInStock()).isNull();
    }

    /** GOU-5237: the vertical is an allow-list read at each computation; a product without vertical is not in it. */
    @Test
    void anOfferOfASecondMarketNeedsAProductOfADeclaredVertical() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        for (String vertical : Arrays.asList("tv", null)) {
            Product product = smartphone();
            product.setVertical(vertical);
            service.onDataFragment(declaredForBelgium(offer("cdiscount.com", "https://cdiscount.com/a", 299.0, 0.0, 2, 4)),
                    product, new VerticalConfig());
            assertThat(product.getOffersCount()).as(vertical).isEqualTo(1);
            assertThat(product.offersCount(Market.BE)).as(vertical).isZero();
            assertThat(product.getPrice().forMarket(Market.BE).getOffers()).as(vertical).isEmpty();
        }

        // The product leaves the vertical: the next computation, without any new row, withdraws the offer
        Product moved = smartphone();
        service.onDataFragment(declaredForBelgium(offer("cdiscount.com", "https://cdiscount.com/a", 299.0, 0.0, 2, 4)),
                moved, new VerticalConfig());
        assertThat(moved.offersCount(Market.BE)).isEqualTo(1);
        moved.setVertical("tv");
        service.refreshPrices(moved, System.currentTimeMillis());
        assertThat(moved.offersCount(Market.BE)).isZero();
        assertThat(moved.getPrice().forMarket(Market.BE).getMinPrice()).isNull();
        assertThat(moved.getOffersCount()).isEqualTo(1);
    }

    /** GOU-5237: out of stock in the feed, by its availability or by its quantity, the row has no Belgian offer left. */
    @Test
    void aRowOutOfStockWithdrawsItsOfferOfTheSecondMarket() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        for (DataFragment outOfStock : List.of(
                offer("cdiscount.com", "https://cdiscount.com/a", 299.0, 0.0, 2, 4, ProductCondition.NEW,
                        InStock.OUTOFSTOCK),
                offer("cdiscount.com", "https://cdiscount.com/a", 299.0, 0.0, 2, 0))) {
            Product product = smartphone();
            service.onDataFragment(declaredForBelgium(offer("cdiscount.com", "https://cdiscount.com/a", 299.0, 0.0, 2, 4)),
                    product, new VerticalConfig());
            service.onDataFragment(declaredForBelgium(offer("cdiscount.com", "https://cdiscount.com/b", 319.0, 0.0, 2, 4,
                    ProductCondition.OCCASION, InStock.INSTOCK)), product, new VerticalConfig());
            assertThat(product.offersCount(Market.BE)).isEqualTo(2);

            // Read before the offer: it says nothing of it
            long now = System.currentTimeMillis();
            outOfStock.setLastIndexationDate(now - Duration.ofHours(1).toMillis());
            service.onDataFragment(declaredForBelgium(outOfStock), product, new VerticalConfig());
            assertThat(product.offersCount(Market.BE)).isEqualTo(2);

            outOfStock.setLastIndexationDate(now);
            service.onDataFragment(declaredForBelgium(outOfStock), product, new VerticalConfig());

            assertThat(product.getPrice().forMarket(Market.BE).getOffers()).extracting(AggregatedPrice::getUrl)
                    .containsExactly("https://cdiscount.com/b");
        }
    }

    /**
     * GOU-5237: a Belgian programme with a feed per language gives one offer per merchant, that of the French feed even
     * dearer and older, whatever the order of the feeds; the Dutch one is used when it is the only one.
     */
    @Test
    void aMerchantWithAFeedPerLanguageGivesOneOfferInTheMainLanguage() throws Exception {
        PriceAggregationService service = new PriceAggregationService(LOGGER);
        long now = System.currentTimeMillis();
        for (List<String> languages : List.of(List.of("fr", "nl"), List.of("nl", "fr"))) {
            Product product = new Product(123L);
            for (String language : languages) {
                boolean french = "fr".equals(language);
                DataFragment row = belgian("krefel.be", french ? 499.0 : 479.0, language);
                row.setLastIndexationDate(french ? now - Duration.ofHours(20).toMillis() : now);
                service.onDataFragment(row, product, new VerticalConfig());
            }
            service.onDataFragment(belgian("coolblue.be", 519.0, "nl"), product, new VerticalConfig());

            assertThat(product.offersCount(Market.BE)).isEqualTo(2);
            assertThat(product.getPrice().forMarket(Market.BE).getOffers())
                    .extracting(AggregatedPrice::getDatasourceName, AggregatedPrice::getLanguage, AggregatedPrice::getPrice)
                    .containsExactlyInAnyOrder(tuple("krefel.be", "fr", 499.0), tuple("coolblue.be", "nl", 519.0));
        }
    }

    private static Product smartphone() {
        Product product = new Product(123L);
        product.setVertical("smartphones");
        return product;
    }

    private static DataFragment declaredForBelgium(DataFragment fragment) {
        fragment.setLanguage("fr");
        fragment.setSecondMarkets(List.of(new SecondMarket(Market.BE, Set.of("smartphones"))));
        return fragment;
    }

    /** A row of the feed of a Belgian merchant in a language. */
    private static DataFragment belgian(String datasource, double price, String language) {
        DataFragment fragment = offer(datasource, "https://" + datasource + "/" + language, price, 0.0, 2, 4);
        fragment.setMarket(Market.BE);
        fragment.setLanguage(language);
        fragment.setFeedKey(datasource + "-" + language);
        return fragment;
    }

    private static DataFragment austrian(DataFragment fragment) {
        fragment.setMarket(Market.AT);
        return fragment;
    }

    /** A product whose stored best offer has expired, with a fresh more expensive offer and a fresh occasion. */
    private static Product mixedOffersProduct(long now, long expired) {
        Product product = new Product(123L);
        AggregatedPrice expiredCheapest = aggregated("darty.com", "https://example.com/darty", 599.0, expired);
        product.getPrice().getOffers().add(expiredCheapest);
        product.getPrice().getOffers().add(aggregated("fnac.com", "https://example.com/fnac", 649.0, now));
        AggregatedPrice occasion = aggregated("backmarket.fr", "https://example.com/bm", 699.0, now);
        occasion.setProductState(ProductCondition.OCCASION);
        product.getPrice().getOffers().add(occasion);
        product.getPrice().setMinPrice(expiredCheapest);
        product.setOffersCount(3);
        return product;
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
