package org.open4goods.api.services.metriks;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.slf4j.Logger;

/**
 * Google clicks of the product pages, read once by a batch for its line heads (ADR 0031 section 4, GOU-5762).
 *
 * <p>Without a Search Console key, or when Google fails, there is no click: the heads follow
 * {@code ProductDuplicateGroups.MASTER_ORDER} alone and the batch goes on. One line tells which case applied, never
 * with a secret: the error is reduced to its HTTP status or exception type.</p>
 */
public class ProductPageClicks {

	private static final Pattern HTTP_STATUS = Pattern.compile("^Search Console API (HTTP \\d{3})");

	private final GoogleSearchConsoleService searchConsole;

	/**
	 * @param searchConsole the Search Console reader, may be {@code null} (no key)
	 */
	public ProductPageClicks(GoogleSearchConsoleService searchConsole) {
		this.searchConsole = searchConsole;
	}

	/**
	 * Reads the clicks of the product pages and logs the outcome.
	 *
	 * @param log logger of the line
	 * @return clicks by product id (several URLs of one page summed), {@code null} without key or on error
	 */
	public Map<Long, Long> read(Logger log) {
		if (searchConsole == null || !searchConsole.hasCredentials()) {
			log.info("Search Console : clé absente, ordre MASTER_ORDER");
			return null;
		}
		long start = System.nanoTime();
		try {
			GoogleSearchConsoleService.PageClicks read = searchConsole.fetchProductPageClicks();
			Map<Long, Long> clicks = new HashMap<>();
			read.clicksByPage().forEach((url, count) -> {
				Long gtin = SeoTemplate.productGtin(url);
				if (gtin != null) {
					clicks.merge(gtin, count, Long::sum);
				}
			});
			log.info("Search Console : clé présente, {} pages lues ({} fiches, {} avec clics, {} requêtes, {} ms, "
					+ "du {} au {}{})", read.rows(), clicks.size(),
					clicks.values().stream().filter(count -> count > 0).count(), read.requests(),
					(System.nanoTime() - start) / 1_000_000L, read.window().start(), read.window().end(),
					read.truncated() ? ", lecture tronquée" : "");
			return clicks;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			log.warn("Search Console : clé présente, lecture interrompue, ordre MASTER_ORDER");
			return null;
		} catch (Exception e) {
			log.warn("Search Console : clé présente, lecture en échec ({}), ordre MASTER_ORDER", cause(e));
			return null;
		}
	}

	/** HTTP status of a Search Console error, else the exception type: never a message that could hold a secret. */
	static String cause(Exception e) {
		Matcher status = e.getMessage() == null ? null : HTTP_STATUS.matcher(e.getMessage());
		return status != null && status.find() ? status.group(1) : e.getClass().getSimpleName();
	}
}
