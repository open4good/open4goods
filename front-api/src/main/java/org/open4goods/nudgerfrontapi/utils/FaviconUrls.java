package org.open4goods.nudgerfrontapi.utils;

import java.net.URI;
import java.util.Locale;

import org.springframework.util.StringUtils;

/**
 * Builds the merchant favicon proxy URLs ({@code /api/favicon?url=...}) exposed to the frontend.
 * <p>
 * Only a resolvable domain is accepted: a datasource or partner name such as {@code Boulanger} is not a domain and
 * yields {@code null}, so the frontend hides the icon instead of calling the proxy with an invalid URL.
 */
public final class FaviconUrls {

    /** Path of the frontend favicon proxy. */
    public static final String FAVICON_ENDPOINT = "/api/favicon?url=";

    private FaviconUrls() {
    }

    /**
     * Build the favicon proxy URL for the provided URL or bare domain.
     *
     * @param url full URL (e.g. an offer URL) or bare domain (e.g. {@code boulanger.com})
     * @return proxy URL pointing to the root of the domain, or {@code null} when no valid domain can be extracted
     */
    public static String forUrl(String url) {
        String root = rootUrl(url);
        return root == null ? null : FAVICON_ENDPOINT + root;
    }

    /**
     * Extract the root URL (scheme, host and non default port) of a URL or bare domain.
     *
     * @param url full URL or bare domain
     * @return root URL, or {@code null} when the scheme is not HTTP(S), the host has no dot or the port is invalid
     */
    public static String rootUrl(String url) {
        if (!StringUtils.hasText(url)) {
            return null;
        }
        String normalized = url.trim();
        if (!normalized.contains("://")) {
            normalized = "https://" + normalized;
        }
        URI uri;
        try {
            uri = URI.create(normalized);
        } catch (IllegalArgumentException e) {
            return null;
        }
        String scheme = uri.getScheme() == null ? null : uri.getScheme().toLowerCase(Locale.ROOT);
        if (!"https".equals(scheme) && !"http".equals(scheme)) {
            return null;
        }
        String host = uri.getHost();
        if (!isDomain(host)) {
            return null;
        }
        int port = uri.getPort();
        if (port == 0 || port < -1) {
            return null;
        }
        StringBuilder builder = new StringBuilder(scheme).append("://").append(host.toLowerCase(Locale.ROOT));
        if (port > 0 && port != ("https".equals(scheme) ? 443 : 80)) {
            builder.append(':').append(port);
        }
        return builder.toString();
    }

    private static boolean isDomain(String host) {
        return StringUtils.hasText(host) && host.indexOf('.') > 0 && !host.endsWith(".");
    }
}
