package org.open4goods.services.feedservice.service;

import java.util.HashMap;
import java.util.Map;

import org.open4goods.services.feedservice.model.FeedStockValues;

/**
 * Counts the raw stock values of the lines of a feed read (GOU-5306), in bounded memory. Used by one thread.
 */
class StockValueCounter {

	private final Map<String, Long> linesPerValue = new HashMap<>();
	private long filledLines;

	/**
	 * @param value raw stock value of a line, empty when it has none
	 */
	void add(String value) {
		if (value.isEmpty()) {
			return;
		}
		filledLines++;
		if (linesPerValue.size() < FeedStockValues.MAX_DISTINCT_VALUES || linesPerValue.containsKey(value)) {
			linesPerValue.merge(value, 1L, Long::sum);
		}
	}

	FeedStockValues summary() {
		long top = linesPerValue.values().stream().mapToLong(Long::longValue).max().orElse(0);
		return new FeedStockValues(filledLines, linesPerValue.size(), filledLines == 0 ? 0 : (double) top / filledLines);
	}
}
