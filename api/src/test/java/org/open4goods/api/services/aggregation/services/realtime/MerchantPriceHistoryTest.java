package org.open4goods.api.services.aggregation.services.realtime;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.PriceHistory;
import org.open4goods.model.product.ProductCondition;

/**
 * GOU-3211: the price history of each merchant, recorded whether its offer is the best one or not.
 */
class MerchantPriceHistoryTest {

    private static final long DAY = Duration.ofDays(1).toMillis();
    /** Noon UTC, so that a few hours more stay on the same day. */
    private static final long NOW = System.currentTimeMillis() / DAY * DAY + DAY / 2;

    /** fnac.com changes its price three times, darty.com stays the cheapest: each fnac.com price is recorded. */
    @Test
    void merchantThatIsNotTheCheapestGetsAnEntryPerPriceChange() {
        List<PriceHistory> history = new ArrayList<>();
        double[] fnac = { 649.0, 629.0, 619.0 };
        for (int day = 0; day < fnac.length; day++) {
            long seenAt = NOW - (2 - day) * DAY;
            history = MerchantPriceHistory.record(history,
                    List.of(offer("darty.com", 399.0, seenAt), offer("fnac.com", fnac[day], seenAt)),
                    ProductCondition.NEW, seenAt);
        }

        assertThat(history).filteredOn(entry -> "fnac.com".equals(entry.datasourceName()))
                .extracting(PriceHistory::getPrice).containsExactly(649.0, 629.0, 619.0);
        assertThat(history).filteredOn(entry -> "darty.com".equals(entry.datasourceName()))
                .containsExactly(new PriceHistory(NOW - 2 * DAY, 399.0, "darty.com"));
    }

    /** An unchanged price is recorded again after a week, not before. */
    @Test
    void unchangedPriceIsRecordedAgainAfterAWeek() {
        PriceHistory first = new PriceHistory(NOW - 7 * DAY, 399.0, "e.leclerc");

        List<PriceHistory> sixDaysLater = MerchantPriceHistory.record(List.of(first),
                List.of(offer("e.leclerc", 399.0, NOW - DAY)), ProductCondition.NEW, NOW - DAY);
        List<PriceHistory> aWeekLater = MerchantPriceHistory.record(List.of(first),
                List.of(offer("e.leclerc", 399.0, NOW)), ProductCondition.NEW, NOW);

        assertThat(sixDaysLater).containsExactly(first);
        assertThat(aWeekLater).containsExactly(first, new PriceHistory(NOW, 399.0, "e.leclerc"));
    }

    /** A second price on the day of the latest entry replaces it; a price back to the previous one leaves no trace. */
    @Test
    void merchantKeepsOneEntryADay() {
        PriceHistory yesterday = new PriceHistory(NOW - DAY, 399.0, "e.leclerc");
        PriceHistory thisMorning = new PriceHistory(NOW - Duration.ofHours(3).toMillis(), 349.0, "e.leclerc");

        List<PriceHistory> lower = MerchantPriceHistory.record(List.of(yesterday, thisMorning),
                List.of(offer("e.leclerc", 339.0, NOW)), ProductCondition.NEW, NOW);
        List<PriceHistory> back = MerchantPriceHistory.record(List.of(yesterday, thisMorning),
                List.of(offer("e.leclerc", 399.0, NOW)), ProductCondition.NEW, NOW);

        assertThat(lower).containsExactly(yesterday, new PriceHistory(NOW, 339.0, "e.leclerc"));
        assertThat(back).containsExactly(yesterday);
    }

    /** Replaying an aggregation on the same offers, or on an offer older than the latest entry, adds nothing. */
    @Test
    void offerNotNewerThanTheLatestEntryAddsNothing() {
        List<AggregatedPrice> offers = List.of(offer("fnac.com", 649.0, NOW));
        List<PriceHistory> once = MerchantPriceHistory.record(List.of(), offers, ProductCondition.NEW, NOW);

        List<PriceHistory> replayed = MerchantPriceHistory.record(once, offers, ProductCondition.NEW, NOW);
        List<PriceHistory> older = MerchantPriceHistory.record(once, List.of(offer("fnac.com", 599.0, NOW - DAY)),
                ProductCondition.NEW, NOW);

        assertThat(once).containsExactly(new PriceHistory(NOW, 649.0, "fnac.com"));
        assertThat(replayed).isEqualTo(once);
        assertThat(older).isEqualTo(once);
    }

    /** Each condition records its own offers only. */
    @Test
    void conditionRecordsItsOwnOffers() {
        AggregatedPrice occasion = offer("backmarket.fr", 299.0, NOW);
        occasion.setProductState(ProductCondition.OCCASION);
        List<AggregatedPrice> offers = List.of(offer("fnac.com", 649.0, NOW), occasion);

        assertThat(MerchantPriceHistory.record(null, offers, ProductCondition.NEW, NOW))
                .containsExactly(new PriceHistory(NOW, 649.0, "fnac.com"));
        assertThat(MerchantPriceHistory.record(null, offers, ProductCondition.OCCASION, NOW))
                .containsExactly(new PriceHistory(NOW, 299.0, "backmarket.fr"));
    }

    /**
     * Retention: the {@link MerchantPriceHistory#MAX_ENTRIES_PER_MERCHANT} latest entries of each merchant, within
     * 2 years, priced, of a known merchant. A merchant without offer keeps its entries.
     */
    @Test
    void retentionBoundsEachMerchant() {
        List<PriceHistory> stored = new ArrayList<>();
        for (int i = 0; i < MerchantPriceHistory.MAX_ENTRIES_PER_MERCHANT + 5; i++) {
            stored.add(new PriceHistory(NOW - (100 - i) * DAY, 400.0 + i, "amazon.fr"));
        }
        PriceHistory gone = new PriceHistory(NOW - 30 * DAY, 699.0, "boulanger.com");
        stored.add(gone);
        stored.add(new PriceHistory(NOW - Duration.ofDays(800).toMillis(), 499.0, "darty.com"));
        stored.add(new PriceHistory(NOW - 3 * DAY, 0.0, "darty.com"));
        stored.add(new PriceHistory(NOW - 2 * DAY, 459.0, null));
        stored.add(null);

        List<PriceHistory> history = MerchantPriceHistory.record(stored, List.of(), ProductCondition.NEW, NOW);

        assertThat(history).filteredOn(entry -> "amazon.fr".equals(entry.datasourceName()))
                .hasSize(MerchantPriceHistory.MAX_ENTRIES_PER_MERCHANT)
                .first().extracting(PriceHistory::getPrice).isEqualTo(405.0);
        assertThat(history).contains(gone)
                .noneMatch(entry -> "darty.com".equals(entry.datasourceName()) || entry.datasourceName() == null);
        assertThat(history).isSortedAccordingTo((left, right) -> Long.compare(left.getTimestamp(), right.getTimestamp()));
    }

    private static AggregatedPrice offer(String datasource, double price, long seenAt) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName(datasource);
        offer.setPrice(price);
        offer.setCurrency(Currency.EUR);
        offer.setProductState(ProductCondition.NEW);
        offer.setTimeStamp(seenAt);
        return offer;
    }
}
