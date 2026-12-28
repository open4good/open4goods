package org.open4goods.mcpserver.service;

import org.open4goods.mcpserver.config.yml.McpServerProperties;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Builds the public links handed to agents.
 *
 * <p>Offer links reuse the site {@code /contrib/} redirect, so the click is recorded by front-api
 * and the affiliate reference is added there. The {@code from=/mcp/<channel>} parameter becomes the
 * {@code contentPath} of the click, which is how agent clicks are told apart in the affiliation
 * statistics.</p>
 *
 * <p>Product, category and sub-category links carry {@link #VISIT_TAGS}, so that Plausible counts these
 * visits on the {@code nudger.fr} site. The tags are the same for every client: the category list is
 * cached and shared by all of them.</p>
 */
@Service
public class LinkService {

    /** Prefix of the {@code from} value of agent clicks. */
    public static final String MCP_CONTENT_PREFIX = "/mcp/";

    /** Path of the tracked redirect of the site. */
    public static final String CONTRIB_PATH = "/contrib/";

    /** Fixed query parameters of the product and category links, read by Plausible. */
    public static final String VISIT_TAGS = "utm_source=mcp&utm_medium=mcp";

    private final String siteBaseUrl;

    /**
     * @param properties server settings ({@code mcp.site-base-url})
     */
    public LinkService(McpServerProperties properties) {
        String base = properties.getSiteBaseUrl();
        this.siteBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /**
     * Same rule as the site ({@code resolveOfferHref} of the frontend): the stored token when there is
     * one, otherwise the {@code /contrib/} path front-api builds in {@code url}. A {@code url} that is
     * not a {@code /contrib/} path is a raw merchant URL and gives no link: every click must go through
     * the tracked redirect.
     *
     * @param affiliationToken stored token of the offer, possibly {@code null}; already URL-encoded,
     *                         appended as is (re-encoding it would break the redirect)
     * @param url              {@code url} of the offer from front-api, possibly {@code null}
     * @param channel          MCP client channel (see {@link ClientChannelResolver})
     * @return the tracked link, {@code null} when the offer has none
     */
    public String offerLink(String affiliationToken, String url, String channel) {
        String path;
        if (StringUtils.hasText(affiliationToken)) {
            path = CONTRIB_PATH + affiliationToken;
        }
        else if (url != null && url.startsWith(CONTRIB_PATH) && url.length() > CONTRIB_PATH.length()) {
            path = url;
        }
        else {
            return null;
        }
        return siteBaseUrl + withQuery(path, "from=" + MCP_CONTENT_PREFIX + channel);
    }

    /**
     * @param fullSlug product path returned by front-api ({@code /<category>/<product>})
     * @return the product page URL with {@link #VISIT_TAGS}, {@code null} without slug
     */
    public String productUrl(String fullSlug) {
        return taggedPageUrl(fullSlug);
    }

    /**
     * @param homeUrl category or sub-category path, with or without leading slash
     * @return the page URL with {@link #VISIT_TAGS}, {@code null} without path
     */
    public String categoryUrl(String homeUrl) {
        return taggedPageUrl(homeUrl);
    }

    /**
     * @return the public page explaining the ImpactScore
     */
    public String methodologyUrl() {
        return siteBaseUrl + "/impact-score";
    }

    /**
     * @return URL of the open data page
     */
    public String openDataUrl() {
        return siteBaseUrl + "/opendata";
    }

    /**
     * @return URL of the contact page
     */
    public String contactUrl() {
        return siteBaseUrl + "/contact";
    }

    private String taggedPageUrl(String path) {
        if (!StringUtils.hasText(path)) {
            return null;
        }
        return siteBaseUrl + withQuery(path.startsWith("/") ? path : "/" + path, VISIT_TAGS);
    }

    private static String withQuery(String path, String parameters) {
        return path + (path.indexOf('?') < 0 ? "?" : "&") + parameters;
    }
}
