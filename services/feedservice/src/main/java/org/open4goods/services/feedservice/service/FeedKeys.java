package org.open4goods.services.feedservice.service;

/**
 * Key of one feed, shared by the feed read journal (GOU-4801) and the offers it produced (GOU-4802), see GOU-4800.
 *
 * <p>A feed is one URL of a datasource configuration: {@code datasourceConfigName} plus the label of the URL that
 * {@link FeedIndexingWorker#loggableFeedUrl(String)} gives (scheme, host, port and the first characters of the
 * SHA-256 of the full URL). The key never carries the path or the query of the URL, where Awin and Effinity put
 * their API keys. It is never the displayed merchant name: {@code darty.com} can come from several feeds and
 * networks.
 *
 * <p>Not to be confused with {@code DataSourceProperties#getFeedKey()}, the catalogue key of an affiliation network.
 */
public final class FeedKeys {

	/** Separator between the datasource configuration name and the URL label. */
	static final String SEPARATOR = " | ";

	private FeedKeys() {
	}

	/**
	 * Returns the key of a feed URL of a datasource configuration.
	 *
	 * @param datasourceConfigName name of the datasource configuration, {@code null} read as empty
	 * @param url                  full feed URL, possibly carrying an API key
	 * @return the feed key, or {@code null} when no URL was supplied
	 */
	public static String of(String datasourceConfigName, String url) {
		if (url == null) {
			return null;
		}
		return fromLabel(datasourceConfigName, FeedIndexingWorker.loggableFeedUrl(url));
	}

	/**
	 * Returns the key of a feed from the URL label already computed by
	 * {@link FeedIndexingWorker#loggableFeedUrl(String)}.
	 *
	 * @param datasourceConfigName name of the datasource configuration, {@code null} read as empty
	 * @param feedLabel            loggable label of the feed URL
	 * @return the feed key, or {@code null} when no label was supplied
	 */
	public static String fromLabel(String datasourceConfigName, String feedLabel) {
		if (feedLabel == null) {
			return null;
		}
		return prefix(datasourceConfigName) + feedLabel;
	}

	/**
	 * Returns the start shared by the keys of every feed of a datasource configuration (GOU-4952).
	 *
	 * @param datasourceConfigName name of the datasource configuration, {@code null} read as empty
	 * @return the prefix of its feed keys
	 */
	public static String prefix(String datasourceConfigName) {
		return (datasourceConfigName == null ? "" : datasourceConfigName) + SEPARATOR;
	}

	/**
	 * Returns the datasource configuration of a feed key (GOU-4952): the feeds of a merchant split into several files
	 * share it.
	 *
	 * @param feedKey a feed key
	 * @return its datasource configuration name, or {@code null} when {@code feedKey} is not a feed key
	 */
	public static String datasourceConfigName(String feedKey) {
		// The URL label holds no separator
		int separator = feedKey == null ? -1 : feedKey.lastIndexOf(SEPARATOR);
		return separator < 0 ? null : feedKey.substring(0, separator);
	}
}
