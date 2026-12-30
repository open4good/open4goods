package org.open4goods.mcpserver.service;

import org.open4goods.mcpserver.edition.Edition;
import org.open4goods.mcpserver.edition.Editions;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Builds the public links handed to agents.
 *
 * <p>Every link is on the public address of the edition of the call ({@link Editions}).</p>
 *
 * <p>Offer links reuse the site {@code /contrib/} redirect, so the click is recorded by front-api
 * and the affiliate reference is added there. The {@code from=/mcp/<channel>} parameter becomes the
 * {@code contentPath} of the click, which is how agent clicks are told apart in the affiliation
 * statistics.</p>
 *
 * <p>Product, category and sub-category links carry {@link #VISIT_TAGS}, so that Plausible counts these
 * visits on the site of the edition. The tags are the same for every client: the category list is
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

    private final Editions editions;

    /**
     * @param editions open editions and their public address
     */
    public LinkService(Editions editions) {
        this.editions = editions;
    }

    /**
     * Same rule as the site ({@code resolveOfferHref} of the frontend): the stored token when there is
     * one, otherwise the {@code /contrib/} path front-api builds in {@code url}. A {@code url} that is
     * not a {@code /contrib/} path is a raw merchant URL and gives no link: every click must go through
     * the tracked redirect.
     *
     * @param edition          edition of the call
     * @param affiliationToken stored token of the offer, possibly {@code null}; already URL-encoded,
     *                         appended as is (re-encoding it would break the redirect)
     * @param url              {@code url} of the offer from front-api, possibly {@code null}
     * @param channel          MCP client channel (see {@link ClientChannelResolver})
     * @return the tracked link, {@code null} when the offer has none
     */
    public String offerLink(Edition edition, String affiliationToken, String url, String channel) {
        String path = contribPath(affiliationToken, url);
        return path == null ? null
                : editions.baseUrl(edition) + withQuery(path, "from=" + MCP_CONTENT_PREFIX + channel);
    }

    /**
     * @param affiliationToken stored token of the offer, possibly {@code null}
     * @param url              {@code url} of the offer from front-api, possibly {@code null}
     * @return whether the offer has a tracked link, on any edition
     */
    static boolean hasOfferLink(String affiliationToken, String url) {
        return contribPath(affiliationToken, url) != null;
    }

    private static String contribPath(String affiliationToken, String url) {
        if (StringUtils.hasText(affiliationToken)) {
            return CONTRIB_PATH + affiliationToken;
        }
        return url != null && url.startsWith(CONTRIB_PATH) && url.length() > CONTRIB_PATH.length() ? url : null;
    }

    /**
     * @param edition  edition of the call
     * @param fullSlug product path returned by front-api ({@code /<category>/<product>})
     * @return the product page URL with {@link #VISIT_TAGS}, {@code null} without slug
     */
    public String productUrl(Edition edition, String fullSlug) {
        return taggedPageUrl(edition, fullSlug);
    }

    /**
     * @param edition edition of the call
     * @param homeUrl category or sub-category path, with or without leading slash
     * @return the page URL with {@link #VISIT_TAGS}, {@code null} without path
     */
    public String categoryUrl(Edition edition, String homeUrl) {
        return taggedPageUrl(edition, homeUrl);
    }

    /**
     * @param edition edition of the call
     * @return the public page explaining the ImpactScore
     */
    public String methodologyUrl(Edition edition) {
        return editions.baseUrl(edition) + "/impact-score";
    }

    /**
     * @return URL of the open data page of the French site, named before the edition of a call is read
     */
    public String openDataUrl() {
        return editions.baseUrl(Edition.FR_FR) + "/opendata";
    }

    /**
     * @return URL of the contact page of the French site, named before the edition of a call is read
     */
    public String contactUrl() {
        return editions.baseUrl(Edition.FR_FR) + "/contact";
    }

    private String taggedPageUrl(Edition edition, String path) {
        if (!StringUtils.hasText(path)) {
            return null;
        }
        return editions.baseUrl(edition) + withQuery(path.startsWith("/") ? path : "/" + path, VISIT_TAGS);
    }

    private static String withQuery(String path, String parameters) {
        return path + (path.indexOf('?') < 0 ? "?" : "&") + parameters;
    }
}
