package org.open4goods.model.product;

import java.util.Map;

import org.open4goods.model.localization.Edition;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;

/**
 * Single canonical rule for the public path of a product page.
 *
 * <p>The path is {@code /<verticalHomeUrl>/<slug>} for a product attached to a
 * vertical, and {@code /<slug>} otherwise. The front-api exposes it as
 * {@code fullSlug} (the Nuxt product page 301-redirects every other path to it
 * and uses it as {@code rel=canonical}), and the ui sitemap generation writes
 * the same value. Both must call this class so the sitemap never lists a URL
 * that redirects.</p>
 *
 * <p>The rule only depends on the product, its vertical configuration and the
 * edition. A product without a slug, or whose vertical has no home URL, in the
 * language of another edition than the default one has no page there: the path
 * is {@code null}, never the one of another language (ADR 0025).</p>
 */
public final class ProductCanonicalUrl {

	private ProductCanonicalUrl() {
	}

	/**
	 * Resolve the canonical path of a product page.
	 *
	 * @param product        product to address
	 * @param verticalConfig configuration of the product vertical, or {@code null}
	 *                       when the product has no known vertical
	 * @param edition        edition of the site
	 * @return path starting with a slash, or {@code null} when the product has no
	 *         page in this edition
	 */
	public static String fullSlug(Product product, VerticalConfig verticalConfig, Edition edition) {
		if (product == null) {
			return null;
		}
		String slug = slug(product, edition);
		if (!hasText(slug)) {
			return null;
		}
		if (!hasText(product.getVertical())) {
			return path(slug, null);
		}
		return verticalPath(slug, verticalConfig, edition);
	}

	/**
	 * Resolve the canonical path of a product page of a vertical from its localised slugs, when only the slugs of
	 * the product are at hand (the master page of a duplicate group, {@link ProductDuplicateGroup#getMasterUrl()}).
	 *
	 * @param localisedSlugs slugs by language ({@code names.url} of the product), may be {@code null}
	 * @param verticalConfig configuration of the product vertical
	 * @param edition        edition of the site
	 * @return path starting with a slash, or {@code null} when the product has no
	 *         page in this edition
	 */
	public static String fullSlugOfSlugs(Map<String, String> localisedSlugs, VerticalConfig verticalConfig,
			Edition edition) {
		return verticalPath(edition.localise(localisedSlugs), verticalConfig, edition);
	}

	/**
	 * Resolve the localised product slug ({@code names.url}).
	 *
	 * @param product        product to address
	 * @param edition        edition of the site
	 * @return slug, or {@code null} when none is available
	 */
	public static String slug(Product product, Edition edition) {
		if (product == null || product.getNames() == null) {
			return null;
		}
		return edition.localise(product.getNames().getUrl());
	}

	/**
	 * Resolve the localised vertical home URL.
	 *
	 * @param verticalConfig vertical configuration, may be {@code null}
	 * @param edition        edition of the site
	 * @return vertical home URL, or {@code null} when none is configured
	 */
	public static String verticalHomeUrl(VerticalConfig verticalConfig, Edition edition) {
		if (verticalConfig == null) {
			return null;
		}
		Map<String, ProductI18nElements> values = verticalConfig.getI18n();
		if (values == null) {
			return null;
		}
		for (String key : edition.keys()) {
			ProductI18nElements candidate = values.get(key);
			if (candidate != null && hasText(candidate.getVerticalHomeUrl())) {
				return candidate.getVerticalHomeUrl();
			}
		}
		return null;
	}

	/**
	 * Join a vertical home URL and a slug into a canonical path.
	 *
	 * @param slug            product slug
	 * @param verticalHomeUrl vertical home URL, or {@code null} for an
	 *                        uncategorised product
	 * @return path starting with a slash, or {@code null} when the slug is blank
	 */
	public static String path(String slug, String verticalHomeUrl) {
		if (!hasText(slug)) {
			return null;
		}
		String trimmedSlug = trimSlashes(slug);
		if (!hasText(verticalHomeUrl)) {
			return "/" + trimmedSlug;
		}
		return "/" + trimSlashes(verticalHomeUrl) + "/" + trimmedSlug;
	}

	/**
	 * Path of a product of a vertical. Without a vertical home URL, only the default edition keeps the root path.
	 */
	private static String verticalPath(String slug, VerticalConfig verticalConfig, Edition edition) {
		String verticalHomeUrl = verticalHomeUrl(verticalConfig, edition);
		return hasText(verticalHomeUrl) || edition == Edition.DEFAULT ? path(slug, verticalHomeUrl) : null;
	}

	private static String trimSlashes(String value) {
		String trimmed = value.trim();
		while (trimmed.startsWith("/")) {
			trimmed = trimmed.substring(1);
		}
		while (trimmed.endsWith("/")) {
			trimmed = trimmed.substring(0, trimmed.length() - 1);
		}
		return trimmed;
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}
}
