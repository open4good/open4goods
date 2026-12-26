package org.open4goods.services.feedservice.model;

/**
 * Summary of the raw stock values of one feed read (GOU-5306), never the values themselves. The value of a line joins its
 * availability and quantity columns: it varies as soon as one of them does.
 *
 * @param filledLines    lines with a stock value
 * @param distinctValues different values, counted up to {@link #MAX_DISTINCT_VALUES}
 * @param topShare       share of the filled lines with the most frequent value (0 to 1), among the values counted
 */
public record FeedStockValues(long filledLines, int distinctValues, double topShare) {

	/** Different values counted per read; the next ones are only filled lines. */
	public static final int MAX_DISTINCT_VALUES = 100;

	/** Filled lines from which a single value says that the column is constant, not that the feed is small. */
	public static final long MIN_CONSTANT_LINES = 1_000;

	/**
	 * @return true when all the filled lines have the same value and are enough to tell: "in stock" then proves nothing
	 */
	public boolean constant() {
		return distinctValues == 1 && filledLines >= MIN_CONSTANT_LINES;
	}
}
