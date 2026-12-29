package org.open4goods.services.brandsites.model;

import java.time.Instant;
import java.util.List;

/**
 * The page addresses of the sitemaps of one site, {@code <brand>/_sitemap-<site>.json}. Read again each month.
 *
 * @param readAt the date of the reading
 * @param urls the page addresses, in sitemap order
 */
public record BrandSitemap(Instant readAt, List<String> urls) {
}
