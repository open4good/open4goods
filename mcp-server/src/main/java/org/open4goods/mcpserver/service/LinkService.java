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
 */
@Service
public class LinkService {

    /** Prefix of the {@code from} value of agent clicks. */
    public static final String MCP_CONTENT_PREFIX = "/mcp/";

    private final String siteBaseUrl;

    /**
     * @param properties server settings ({@code mcp.site-base-url})
     */
    public LinkService(McpServerProperties properties) {
        String base = properties.getSiteBaseUrl();
        this.siteBaseUrl = base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    /**
     * @param affiliationToken token of the offer, already URL-encoded by front-api: it is appended
     *                         as is, re-encoding it would break the redirect
     * @param channel          MCP client channel (see {@link ClientChannelResolver})
     * @return the tracked link, {@code null} without token
     */
    public String offerLink(String affiliationToken, String channel) {
        if (!StringUtils.hasText(affiliationToken)) {
            return null;
        }
        return siteBaseUrl + "/contrib/" + affiliationToken + "?from=" + MCP_CONTENT_PREFIX + channel;
    }

    /**
     * @param fullSlug product path returned by front-api ({@code /<category>/<product>})
     * @return the product page URL, {@code null} without slug
     */
    public String productUrl(String fullSlug) {
        return sitePath(fullSlug);
    }

    /**
     * @param homeUrl category home path, with or without leading slash
     * @return the category page URL, {@code null} without path
     */
    public String categoryUrl(String homeUrl) {
        return sitePath(homeUrl);
    }

    /**
     * @return the public page explaining the ImpactScore
     */
    public String methodologyUrl() {
        return siteBaseUrl + "/impact-score";
    }

    private String sitePath(String path) {
        if (!StringUtils.hasText(path)) {
            return null;
        }
        return siteBaseUrl + (path.startsWith("/") ? path : "/" + path);
    }
}
