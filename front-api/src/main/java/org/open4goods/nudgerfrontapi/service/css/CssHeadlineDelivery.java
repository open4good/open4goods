package org.open4goods.nudgerfrontapi.service.css;

import java.util.Map;

import org.open4goods.model.price.AggregatedPrice;

/**
 * Delivery times announced for the headline offers of the products that pass every other rule than
 * {@link CssExclusionReason#UNRELIABLE_HEADLINE_MERCHANT} and {@link CssExclusionReason#SLOW_HEADLINE_DELIVERY}
 * (GOU-4949), the same whether these rules are on or off. Counted by source ({@code datasourceName}).
 *
 * @param unknown        its feed or source gives no delivery time
 * @param upTo7Days      7 days or less
 * @param from8To14Days  8 to 14 days
 * @param from15To30Days 15 to 30 days
 * @param over30Days     more than 30 days
 */
public record CssHeadlineDelivery(long unknown, long upTo7Days, long from8To14Days, long from15To30Days,
        long over30Days) {

    static final CssHeadlineDelivery NONE = new CssHeadlineDelivery(0, 0, 0, 0, 0);

    /**
     * Counts one more headline offer under its source.
     *
     * @param bySource counts by source, changed
     * @param headline headline offer, with a source
     */
    static void count(Map<String, CssHeadlineDelivery> bySource, AggregatedPrice headline) {
        bySource.merge(headline.getDatasourceName(), of(headline.getShippingTime()), CssHeadlineDelivery::plus);
    }

    /**
     * @param days delivery time in days, null when unknown
     * @return the counts of this single offer
     */
    static CssHeadlineDelivery of(Integer days) {
        if (days == null) {
            return new CssHeadlineDelivery(1, 0, 0, 0, 0);
        }
        if (days <= 7) {
            return new CssHeadlineDelivery(0, 1, 0, 0, 0);
        }
        if (days <= 14) {
            return new CssHeadlineDelivery(0, 0, 1, 0, 0);
        }
        return days <= 30 ? new CssHeadlineDelivery(0, 0, 0, 1, 0) : new CssHeadlineDelivery(0, 0, 0, 0, 1);
    }

    CssHeadlineDelivery plus(CssHeadlineDelivery other) {
        return new CssHeadlineDelivery(unknown + other.unknown, upTo7Days + other.upTo7Days,
                from8To14Days + other.from8To14Days, from15To30Days + other.from15To30Days,
                over30Days + other.over30Days);
    }

    /** @return the number of headline offers counted; not named as a getter, so never written to the report */
    long total() {
        return unknown + upTo7Days + from8To14Days + from15To30Days + over30Days;
    }
}
