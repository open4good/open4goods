package org.open4goods.model.price;

import java.util.List;
import java.util.Locale;

import org.open4goods.model.util.TimeAgoFormatter;

/**
 * Represents the price trend of a product, including price variation,
 * period between price updates, and historical comparisons.
 *
 * @param lastPriceDatasourceName datasource of {@code lastPrice}: the merchant of the displayed offer when the
 *                                variation compares that merchant's own prices, another merchant when the history
 *                                has no earlier price of it, {@code null} when unknown (entries recorded before
 *                                GOU-3000)
 */
public record PriceTrend(
                Integer trend,
                Long period,
                Double actualPrice,
                Double lastPrice,
                Double variation,
                Double historicalLowestPrice,
                Double historicalVariation,
                String lastPriceDatasourceName) {

	/**
	 * Computes the trend of the displayed offer against the price history.
	 *
	 * <p>The comparison point is {@link #previousPrice(List, AggregatedPrice)}: the merchant's own previous price
	 * when the history has one, otherwise the previous best price whatever its merchant. The historical lowest
	 * price stays the lowest best price of any merchant.
	 *
	 * @param history price history of the offer's condition, in time order
	 * @param actual  the displayed offer of that condition
	 * @return the trend, or a stable trend without values when there is no comparison point
	 */
        public static PriceTrend of(List<PriceHistory> history, AggregatedPrice actual) {
                PriceHistory last = actual == null || actual.getPrice() == null ? null : previousPrice(history, actual);
                if (last != null) {
                        double actualVal = actual.getPrice();
                        double lastVal = last.getPrice();
                        Long timeDiff = actual.getTimeStamp() == null || last.getTimestamp() == null ? null
                                        : actual.getTimeStamp() - last.getTimestamp();

                        double variation = actualVal - lastVal;
                        double historicalLowest = history.stream()
                                        .filter(entry -> entry != null && entry.getPrice() != null)
                                        .mapToDouble(PriceHistory::getPrice)
                                        .min()
                                        .orElse(0.0);
                        double historicalVar = actualVal - historicalLowest;

                        return new PriceTrend(
                                        Double.compare(variation, 0),
                                        timeDiff,
                                        actualVal,
                                        lastVal,
                                        variation,
                                        historicalLowest,
                                        historicalVar,
                                        last.datasourceName());
                }

                return new PriceTrend(0, null, null, null, null, null, null, null);
        }

	/**
	 * The price the displayed offer is compared with (GOU-3000).
	 *
	 * <p>When the history holds entries of the offer's datasource, it is that merchant's previous price: its latest
	 * entry, or the one before when the latest is the offer's current price. A marketplace seller listed at
	 * 1,000 EUR for months is then stable, instead of rising by 601 EUR each time a cheaper merchant leaves the
	 * offers. Otherwise (a merchant new to the history, entries recorded before GOU-3000 without datasource), it is
	 * the previous best price as before: the entry before the last one, whatever its merchant.
	 *
	 * @param history price history of the offer's condition, in time order
	 * @param actual  the displayed offer, with a price
	 * @return the entry to compare with, {@code null} when the history has none
	 */
        static PriceHistory previousPrice(List<PriceHistory> history, AggregatedPrice actual) {
                List<PriceHistory> priced = history.stream()
                                .filter(entry -> entry != null && entry.getPrice() != null)
                                .toList();
                String merchant = actual.getDatasourceName();
                if (merchant != null) {
                        List<PriceHistory> own = priced.stream()
                                        .filter(entry -> merchant.equals(entry.datasourceName()))
                                        .toList();
                        if (!own.isEmpty()) {
                                PriceHistory latest = own.getLast();
                                if (Double.compare(latest.getPrice(), actual.getPrice()) != 0) {
                                        return latest;
                                }
                                if (own.size() > 1) {
                                        return own.get(own.size() - 2);
                                }
                        }
                }
                return priced.size() > 1 ? priced.get(priced.size() - 2) : null;
        }

	/**
	 * Formats the duration since the last price change in a localized format.
	 *
	 * @return A localized string describing the time since the last price change.
	 */
        public String formatedDuration() {
                return ago(Locale.getDefault(), period);
        }

	/**
	 * Localized "ago" time formatter.
	 *
	 * @param locale   The locale to use for formatting.
	 * @param duration The duration in milliseconds.
	 * @return A localized string like "2 days", "3 minutes", etc.
	 */
	public String ago(Locale locale, long duration) {
		return TimeAgoFormatter.formatDuration(locale, duration);
	}

	/**
	 * @return The absolute value of the price variation.
	 */
	public Double absVariation() {
		return variation != null ? Math.abs(variation) : null;
	}

	/**
	 * @return The percentage price variation compared to the last price.
	 *         Returns null if lastPrice is null or zero.
	 */
	public Double percentVariation() {
		if (lastPrice == null || lastPrice == 0.0) return null;
		return (variation / lastPrice) * 100;
	}

        // Compatibility accessors ------------------------------------------

        public Integer getTrend() {
                return trend;
        }

        public Long getPeriod() {
                return period;
        }

        public Double getActualPrice() {
                return actualPrice;
        }

        public Double getLastPrice() {
                return lastPrice;
        }

        public Double getVariation() {
                return variation;
        }

        public Double getHistoricalLowestPrice() {
                return historicalLowestPrice;
        }

        public Double getHistoricalVariation() {
                return historicalVariation;
        }
}
