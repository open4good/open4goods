package org.open4goods.ui.services;

import java.util.List;

/**
 * Result of the product sitemap generation of one edition, compared with the previous generation (GOU-5590): the
 * URLs whose page shows a change, those that entered the sitemap and those that left it. A consumer that notifies
 * search engines (IndexNow) reads it from {@link SitemapGenerationService#getLastGenerationChanges()}.
 *
 * <p>The first generation, without previous state, records the pages without dating them: all lists are empty. The
 * pages of a vertical held by the massive exit guard are in none of the lists.</p>
 *
 * @param edition     key of {@code namings.baseUrls} ({@code fr}, {@code fr-BE}, {@code de})
 * @param changedUrls absolute URLs listed both times whose page shows a change
 * @param enteredUrls absolute URLs absent from the previous sitemap, a page coming back included
 * @param exitedUrls  absolute URLs of the previous sitemap that are no longer listed
 */
public record SitemapGenerationChanges(String edition, List<String> changedUrls, List<String> enteredUrls,
		List<String> exitedUrls) {

	public SitemapGenerationChanges {
		changedUrls = List.copyOf(changedUrls);
		enteredUrls = List.copyOf(enteredUrls);
		exitedUrls = List.copyOf(exitedUrls);
	}
}
