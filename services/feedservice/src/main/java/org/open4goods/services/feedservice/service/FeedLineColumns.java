package org.open4goods.services.feedservice.service;

import java.util.Collection;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;

/**
 * Kind of each column of the lines of a feed (GOU-5714, ADR 0030): the columns that the CSV configuration of the feed,
 * or the default columns of the parsing, read as the price, the stock, the URL or the image of the offer. A sample of
 * the feed line registry tells from them the lines where only the price, the stock, the URL or a date changed. The kind
 * of a column never changes the fingerprint of its line.
 *
 * <p>One instance per read, used by its worker alone: it caches the kind of each column name it meets.
 */
public final class FeedLineColumns {

	/** What a column holds, as the parsing of the offer reads it. */
	public enum Kind {
		/** Price of the offer. */
		PRICE,
		/** Availability or quantity in stock. */
		STOCK,
		/** Product or affiliated link. */
		URL,
		/** Date of update or of import of the line, read by no field of the offer. */
		DATE,
		/** Image of the product. */
		IMAGE,
		/** Any other column: name, description, attributes, identifiers... */
		OTHER;

		/**
		 * @return whether a change of this column alone could make the offer change without a new computation of the
		 *         product: price, stock, URL or date
		 */
		public boolean volatileOnly() {
			return this == PRICE || this == STOCK || this == URL || this == DATE;
		}
	}

	/**
	 * Date columns of the feeds: no field of the CSV configuration maps them, and no field of the offer reads them.
	 * Compared as {@link FeedIndexingWorker#comparableCsvHeader} does.
	 */
	static final List<String> DATE_COLUMNS = List.of("last_updated", "last_update", "updated_at", "updated",
			"update_date", "date_updated", "date_update", "last_modified", "date_modified", "modified_at", "date_maj",
			"date de mise à jour", "date_import", "import_date", "imported_at");

	/** Every column is {@link Kind#OTHER}: the lines fingerprinted without a configuration. */
	public static final FeedLineColumns NONE = new FeedLineColumns(Map.of());

	/** Host of the Awin images, whose addresses change by their {@code feedId} parameter alone (GOU-5710). */
	static final String AWIN_IMAGE_HOST = "images2.productserve.com";

	/** Kind by comparable header, the first kind given to a header kept. */
	private final Map<String, Kind> byComparable;

	/** Kind by column name met, filled by the worker of the read. */
	private final Map<String, Kind> byName = new HashMap<>();

	private FeedLineColumns(Map<String, Kind> byComparable) {
		this.byComparable = byComparable;
	}

	/**
	 * Kinds of the columns of a feed: the columns its CSV configuration gives to the price, the stock, the URLs and
	 * the images, then the default columns the parsing reads for each, then {@link #DATE_COLUMNS}. A column in two
	 * lists takes the first of image, price, stock, URL, date.
	 *
	 * @param csv CSV configuration of the feed, {@code null} for the default columns only
	 * @return the kinds
	 */
	public static FeedLineColumns of(CsvDataSourceProperties csv) {
		Map<Kind, Collection<String>> columns = new EnumMap<>(Kind.class);
		columns.put(Kind.IMAGE, union(csv == null ? null : csv.getImage(), FeedIndexingWorker.DEFAULT_IMAGE_COLUMNS));
		columns.put(Kind.PRICE, union(csv == null ? null : csv.getPrice(), FeedIndexingWorker.DEFAULT_PRICE_COLUMNS));
		Set<String> stock = union(csv == null ? null : csv.getInStock(), FeedIndexingWorker.DEFAULT_IN_STOCK_COLUMNS);
		stock.addAll(union(csv == null || csv.getQuantityInStock() == null ? null : Set.of(csv.getQuantityInStock()),
				FeedIndexingWorker.DEFAULT_QUANTITY_IN_STOCK_COLUMNS));
		stock.add(FeedIndexingWorker.PRE_ORDER_COLUMN);
		columns.put(Kind.STOCK, stock);
		Set<String> url = union(csv == null || csv.getUrl() == null ? null : Set.of(csv.getUrl()),
				FeedIndexingWorker.DEFAULT_URL_COLUMNS);
		url.addAll(union(csv == null || csv.getAffiliatedUrl() == null ? null : Set.of(csv.getAffiliatedUrl()),
				FeedIndexingWorker.DEFAULT_AFFILIATED_URL_COLUMNS));
		columns.put(Kind.URL, url);
		columns.put(Kind.DATE, DATE_COLUMNS);
		Map<String, Kind> byComparable = new HashMap<>();
		columns.forEach((kind, names) -> names.stream().map(FeedIndexingWorker::comparableCsvHeader)
				.filter(name -> !name.isEmpty()).forEach(name -> byComparable.putIfAbsent(name, kind)));
		return new FeedLineColumns(byComparable);
	}

	private static Set<String> union(Collection<String> configured, List<String> defaults) {
		Set<String> names = new LinkedHashSet<>();
		if (configured != null) {
			configured.stream().filter(name -> name != null && !name.isBlank()).forEach(names::add);
		}
		names.addAll(defaults);
		return names;
	}

	/**
	 * @param column name of a column, as the header of the feed gives it
	 * @return its kind, {@link Kind#OTHER} for a column of no list
	 */
	public Kind kind(String column) {
		if (byComparable.isEmpty() || column == null) {
			return Kind.OTHER;
		}
		Kind kind = byName.get(column);
		if (kind == null) {
			kind = byComparable.getOrDefault(FeedIndexingWorker.comparableCsvHeader(column), Kind.OTHER);
			byName.put(column, kind);
		}
		return kind;
	}

	/**
	 * Value of an image column with the {@code feedId} parameters of its Awin addresses emptied: two values that only
	 * differ by these parameters give the same text (GOU-5710, the same image under two addresses).
	 *
	 * @param value value of an image column
	 * @return the value without the values of {@code feedId}, {@code null} when it holds no Awin image address
	 */
	static String withoutAwinFeedId(String value) {
		if (value == null || !value.contains(AWIN_IMAGE_HOST)) {
			return null;
		}
		StringBuilder text = new StringBuilder(value.length());
		int from = 0;
		int at;
		while ((at = indexOfFeedId(value, from)) >= 0) {
			int end = at + "feedId=".length();
			text.append(value, from, end);
			while (end < value.length() && !isParameterEnd(value.charAt(end))) {
				end++;
			}
			from = end;
		}
		return text.append(value, from, value.length()).toString();
	}

	/** Index of the next parameter {@code feedId=}, after a {@code ?}, a {@code &} or {@code &amp;}. */
	private static int indexOfFeedId(String value, int from) {
		int at = from;
		while ((at = value.indexOf("feedId=", at)) >= 0) {
			if (at > 0 && (value.charAt(at - 1) == '?' || value.charAt(at - 1) == '&' || value.charAt(at - 1) == ';')) {
				return at;
			}
			at++;
		}
		return -1;
	}

	private static boolean isParameterEnd(char c) {
		return c == '&' || c == '#' || c == '|' || c == ',' || c == ';' || c == '"' || Character.isWhitespace(c);
	}
}
