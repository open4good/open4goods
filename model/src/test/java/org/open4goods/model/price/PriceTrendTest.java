package org.open4goods.model.price;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import org.junit.jupiter.api.Test;

/**
 * Tests the variation of {@link PriceTrend#of(List, AggregatedPrice)}: the displayed offer is compared with its
 * merchant's own previous price (GOU-3000).
 *
 * <p>Prices and timestamps are the last entries of the prod history of nudger.fr on 2026-11-29. The history did not
 * store merchants then: the attribution is reconstructed from the current offers (e.leclerc at 339.99, rueducommerce.fr
 * at 1,031.34, fnac.com at 1,000) and from the recurring prices of the other merchants.
 */
class PriceTrendTest {

    /** Realme GT 7 12/256 (6941764466838): fnac.com lists it at 1,000 EUR while cheaper merchants come and go. */
    private static final List<PriceHistory> REALME = List.of(
            new PriceHistory(1793336590781L, 979.03, "rakuten.com"),
            new PriceHistory(1793413601098L, 429.99, "cdiscount.com"),
            new PriceHistory(1793512654608L, 1000.0, "fnac.com"),
            new PriceHistory(1793660458923L, 429.99, "cdiscount.com"),
            new PriceHistory(1793758593378L, 940.14, "rakuten.com"),
            new PriceHistory(1793920356836L, 429.99, "cdiscount.com"),
            new PriceHistory(1794454150275L, 1000.0, "fnac.com"),
            new PriceHistory(1795045609078L, 399.0, "darty.com"),
            new PriceHistory(1795752498143L, 1000.0, "fnac.com"));

    /** Hisense WF3S8043BB3 (6901101830371): e.leclerc, with rueducommerce.fr on the days it is missing. */
    private static final List<PriceHistory> HISENSE = List.of(
            new PriceHistory(1792372209587L, 499.99, "e.leclerc"),
            new PriceHistory(1792531735860L, 429.0, "e.leclerc"),
            new PriceHistory(1793061816397L, 399.0, "e.leclerc"),
            new PriceHistory(1793326952442L, 1031.34, "rueducommerce.fr"),
            new PriceHistory(1793484834899L, 399.0, "e.leclerc"),
            new PriceHistory(1795127601466L, 399.99, "e.leclerc"),
            new PriceHistory(1795218931412L, 339.99, "e.leclerc"));

    @Test
    void aMerchantStillAtItsPriceIsStableWhenACheaperMerchantLeaves() {
        PriceTrend trend = PriceTrend.of(REALME, offer("fnac.com", 1000.0, 1795845319941L));

        // Before GOU-3000: +601 against darty.com's 399, read as "Fnac raised its price by 601 EUR".
        assertThat(trend.trend()).isZero();
        assertThat(trend.variation()).isZero();
        assertThat(trend.lastPrice()).isEqualTo(1000.0);
        assertThat(trend.lastPriceDatasourceName()).isEqualTo("fnac.com");
        assertThat(trend.period()).isEqualTo(1795845319941L - 1794454150275L);
        // The historical lowest price stays the lowest best price of any merchant.
        assertThat(trend.historicalLowestPrice()).isEqualTo(399.0);
    }

    @Test
    void historyWithoutMerchantKeepsThePreviousBestPrice() {
        PriceTrend trend = PriceTrend.of(withoutMerchant(REALME), offer("fnac.com", 1000.0, 1795845319941L));

        assertThat(trend.trend()).isEqualTo(1);
        assertThat(trend.variation()).isEqualTo(601.0);
        assertThat(trend.lastPrice()).isEqualTo(399.0);
        assertThat(trend.lastPriceDatasourceName()).isNull();
    }

    @Test
    void aMerchantLoweringItsPriceDecreases() {
        PriceTrend trend = PriceTrend.of(HISENSE, offer("e.leclerc", 339.99, 1795846890188L));

        assertThat(trend.trend()).isEqualTo(-1);
        assertThat(trend.variation()).isCloseTo(-60.0, org.assertj.core.data.Offset.offset(0.001));
        assertThat(trend.lastPrice()).isEqualTo(399.99);
        assertThat(trend.lastPriceDatasourceName()).isEqualTo("e.leclerc");
    }

    @Test
    void aMerchantNewToTheHistoryIsComparedWithThePreviousBestPriceAndNamesIt() {
        List<PriceHistory> history = new ArrayList<>(HISENSE);
        history.add(new PriceHistory(1795300000000L, 329.0, "boulanger.com"));

        PriceTrend trend = PriceTrend.of(history, offer("boulanger.com", 329.0, 1795300000000L));

        assertThat(trend.lastPrice()).isEqualTo(339.99);
        assertThat(trend.lastPriceDatasourceName()).isEqualTo("e.leclerc");
        assertThat(trend.trend()).isEqualTo(-1);
    }

    @Test
    void aPriceNotRecordedYetIsComparedWithTheMerchantsLatestEntry() {
        // fnac.com moved to 950 EUR while darty.com was the best offer: its 950 is in no entry yet.
        PriceTrend trend = PriceTrend.of(REALME.subList(0, 8), offer("fnac.com", 950.0, 1795800000000L));

        assertThat(trend.lastPrice()).isEqualTo(1000.0);
        assertThat(trend.lastPriceDatasourceName()).isEqualTo("fnac.com");
        assertThat(trend.variation()).isEqualTo(-50.0);
    }

    @Test
    void noComparisonPointGivesAStableTrendWithoutValues() {
        PriceTrend trend = PriceTrend.of(List.of(new PriceHistory(1795752498143L, 1000.0, "fnac.com")),
                offer("fnac.com", 1000.0, 1795845319941L));

        assertThat(trend.trend()).isZero();
        assertThat(trend.actualPrice()).isNull();
        assertThat(trend.lastPriceDatasourceName()).isNull();
    }

    private static List<PriceHistory> withoutMerchant(List<PriceHistory> history) {
        return history.stream().map(entry -> new PriceHistory(entry.timestamp(), entry.price(), null)).toList();
    }

    private static AggregatedPrice offer(String datasource, double price, long seenAt) {
        AggregatedPrice offer = new AggregatedPrice();
        offer.setDatasourceName(datasource);
        offer.setPrice(price);
        offer.setTimeStamp(seenAt);
        return offer;
    }
}
