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
		return (datasourceConfigName == null ? "" : datasourceConfigName) + SEPARATOR + feedLabel;
	}
}
