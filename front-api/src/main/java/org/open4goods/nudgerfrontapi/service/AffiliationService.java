package org.open4goods.nudgerfrontapi.service;

import java.net.URLDecoder;
import java.net.URLEncoder;
import java.nio.charset.Charset;
import java.util.regex.Pattern;
import java.util.UUID;

import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.services.contribution.model.AffiliationClick;
import org.open4goods.services.contribution.model.AffiliationNetwork;
import org.open4goods.services.contribution.model.ContributionVote;
import org.open4goods.services.contribution.repository.AffiliationClickRepository;
import org.open4goods.services.contribution.repository.ContributionVoteRepository;
import org.open4goods.services.contribution.service.ContributionService;
import org.open4goods.services.serialisation.exception.SerialisationException;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.nudgerfrontapi.service.exception.AffiliationTrackingException;
import org.open4goods.nudgerfrontapi.service.exception.InvalidAffiliationTokenException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Service handling the encoding, decoding and tracking of affiliation redirect tokens.
 * <p>
 * The implementation mirrors the legacy UI controller by serialising {@link ContributionVote}
 * instances through {@link SerialisationService}. Each redirect is stored in Elasticsearch as an
 * {@link AffiliationClick} (no personal data) and, for compatibility, as a {@link ContributionVote}.
 * </p>
 */
@Service
public class AffiliationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AffiliationService.class);
    /** Maximum length of the originating path sent in {@code X-Affiliation-Origin}. */
    public static final int MAX_ORIGIN_PATH_LENGTH = 200;
    /**
     * Prefixes accepted in {@code X-Affiliation-Content}: article, guide, and MCP agent channel
     * ({@code /mcp/<client>}, set by the mcp-server links).
     */
    private static final String[] CONTENT_PATH_PREFIXES = {"/blog/", "/guides/", "/mcp/", "/questions/"};

    /** Accepted shape of the {@code X-Affiliation-Crawler} header value (GOU-4599). */
    private static final Pattern CRAWLER_TOKEN = Pattern.compile("^[A-Za-z0-9._-]{1,64}$");
    /** Number of characters of a malformed crawler header kept in the warning. */
    private static final int CRAWLER_LOG_LENGTH = 40;

    private final SerialisationService serialisationService;
    private final ContributionVoteRepository contributionVoteRepository;
    private final AffiliationClickRepository affiliationClickRepository;
    private final AffiliationClickRefService affiliationClickRefService;
    private final AffiliationTargetService affiliationTargetService;

    public AffiliationService(SerialisationService serialisationService,
            ContributionVoteRepository contributionVoteRepository,
            AffiliationClickRepository affiliationClickRepository,
            AffiliationClickRefService affiliationClickRefService,
            AffiliationTargetService affiliationTargetService) {
        this.serialisationService = serialisationService;
        this.contributionVoteRepository = contributionVoteRepository;
        this.affiliationClickRepository = affiliationClickRepository;
        this.affiliationClickRefService = affiliationClickRefService;
        this.affiliationTargetService = affiliationTargetService;
    }

    /**
     * Serialises the provided datasource name and URL into a redirect token that can later be consumed
     * by the affiliation controller.
     *
     * @param datasourceName the datasource generating the affiliation link
     * @param url            the destination URL to reach after decoding the token
     * @return a URL-safe token encapsulating a {@link ContributionVote}
     */
    public String encryptAffiliationLink(String datasourceName, String url) {
        return encryptAffiliationLink(datasourceName, url, null);
    }

    /**
     * Serialises the provided datasource name, URL and product GTIN into a redirect token. The GTIN is recorded
     * with the click when the token is consumed; tokens without GTIN remain valid. The same arguments always give
     * the same token (GOU-4562).
     *
     * @param datasourceName the datasource generating the affiliation link
     * @param url            the destination URL to reach after decoding the token
     * @param gtin           GTIN of the product the offer belongs to, or {@code null}
     * @return a URL-safe token encapsulating a {@link ContributionVote}
     */
    public String encryptAffiliationLink(String datasourceName, String url, String gtin) {
        try {
            ContributionVote vote = new ContributionVote(datasourceName, url);
            vote.setGtin(StringUtils.hasText(gtin) ? gtin : null);
            // Same offer, same token (GOU-4562): the redirect sets its own id and date, so none is serialised here
            // and the Google CSS input does not change from one run to the next.
            vote.setId(null);
            vote.setTs(0L);
            String json = serialisationService.toJson(vote);
            String compressed = serialisationService.compressString(json);
            return URLEncoder.encode(compressed, Charset.defaultCharset());
        }
        catch (SerialisationException exception) {
            throw new AffiliationTrackingException("Unable to serialise affiliation link", exception);
        }
    }

    /**
     * Path of the {@code /contrib/} redirect of an offer, the link of its button on the product page (GOU-4562).
     *
     * @param offer offer to link, may be {@code null}
     * @param gtin  GTIN of the product the offer belongs to, or {@code null}
     * @return {@code /contrib/<token>}, or {@code null} when the offer has no merchant or no URL
     */
    public String offerContribPath(AggregatedPrice offer, String gtin) {
        if (offer == null || !StringUtils.hasText(offer.getDatasourceName()) || !StringUtils.hasText(offer.getUrl())) {
            return null;
        }
        return AffiliationPartnerService.CONTRIB_ENDPOINT
                + encryptAffiliationLink(offer.getDatasourceName(), offer.getUrl(), gtin);
    }

    /**
     * Decodes and deserialises a redirect token into the original {@link ContributionVote} payload.
     *
     * @param token the encrypted token received from the client
     * @return the contribution vote payload stored within the token
     */
    public ContributionVote decryptAffiliationLink(String token) {
        try {
            String decoded = URLDecoder.decode(token, Charset.defaultCharset());
            String json = SerialisationService.uncompressString(decoded);
            ContributionVote vote = serialisationService.fromJson(json, ContributionVote.class);
            if (!StringUtils.hasText(vote.getUrl())) {
                throw new InvalidAffiliationTokenException("Decoded token does not contain a target URL.");
            }
            return vote;
        }
        catch (InvalidAffiliationTokenException exception) {
            throw exception;
        }
        catch (Exception exception) {
            throw new InvalidAffiliationTokenException("Unable to decode affiliation token.", exception);
        }
    }

    /**
     * Tracks the redirect represented by the given token and returns its destination.
     * <p>
     * The destination is checked first ({@link AffiliationTargetService#check(String)}): a refused token writes
     * nothing. The merchant recorded is the name of the reference, {@code unknown} when the token gives another one.
     * </p>
     * <p>
     * Two documents are written, each fail-open (a persistence failure never prevents the redirect):
     * <ul>
     * <li>an {@link AffiliationClick} ({@code affiliation-clicks} index), aggregated by the Metriks endpoint: network,
     * merchant, product GTIN, originating path, article or guide path and target host, without any personal
     * data;</li>
     * <li>the legacy {@link ContributionVote} ({@code contribution-votes} index), kept for compatibility, without IP
     * nor user agent.</li>
     * </ul>
     * The returned URL carries the {@link AffiliationClick} id in the reference parameter of its network when that
     * network is enabled ({@link AffiliationClickRefService}), even when the click could not be saved; the legacy
     * vote keeps the URL of the token.
     *
     * @param token      the encrypted contribution vote token
     * @param originPath  raw value of the {@code X-Affiliation-Origin} header, validated by
     *                    {@link #sanitiseOriginPath(String)}; {@code null} when absent
     * @param contentPath raw value of the {@code X-Affiliation-Content} header, validated by
     *                    {@link #sanitiseContentPath(String)}; {@code null} when absent
     * @return the destination URL extracted from the token, with the click reference of its network when enabled
     * @throws InvalidAffiliationTokenException when the token cannot be decoded or its target is refused
     */
    public String trackRedirect(String token, String originPath, String contentPath) {
        ContributionVote vote = decryptAffiliationLink(token);
        long now = System.currentTimeMillis();
        vote.setId(UUID.randomUUID().toString());
        vote.setTs(now);
        vote.setIp(null);
        vote.setUa(null);
        vote.setVote(ContributionService.DEFAULT_VOTE);
        vote.setDatasourceName(affiliationTargetService.merchantName(vote.getDatasourceName()));

        AffiliationClick click = AffiliationClick.of(vote.getDatasourceName(), vote.getUrl(), vote.getGtin(),
                sanitiseOriginPath(originPath), sanitiseContentPath(contentPath), now);
        String destination = affiliationClickRefService.withClickRef(vote.getUrl(), click.getId());
        affiliationTargetService.check(destination);
        try {
            affiliationClickRepository.save(click);
            LOGGER.info("Tracked affiliation click for datasource '{}' through network '{}' towards host '{}'",
                    click.getMerchant(), click.getNetwork(), click.getTargetHost());
        }
        catch (Exception exception) {
            // Fail-open: a tracking/persistence failure must never prevent the user from
            // reaching the merchant. The redirect always proceeds; only the click log is lost.
            LOGGER.error("Failed to persist affiliation click for datasource '{}' towards host '{}'",
                    click.getMerchant(), click.getTargetHost(), exception);
        }

        try {
            contributionVoteRepository.save(vote);
        }
        catch (Exception exception) {
            LOGGER.error("Failed to persist affiliation redirect vote for datasource '{}' towards host '{}'",
                    vote.getDatasourceName(), click.getTargetHost(), exception);
        }
        return destination;
    }

    /**
     * Resolves the redirect of a crawler verified by the frontend (GOU-4599): the token is decoded and its target URL
     * returned as is, after the same check as {@link #trackRedirect}. Nothing is recorded: no {@link AffiliationClick},
     * no {@link ContributionVote}, no click reference ({@link AffiliationClickRefService} is not called), so the
     * redirect is not counted and no click id reaches the affiliation network. One INFO line gives the robot, the
     * datasource and the target host (no token, no full URL).
     *
     * @param token   the encrypted contribution vote token
     * @param crawler token of the verified robot, already validated by {@link #sanitiseCrawlerToken(String)}
     * @return the destination URL carried by the token, unchanged
     * @throws InvalidAffiliationTokenException when the token cannot be decoded or its target is refused, as
     *                                          {@link #trackRedirect}
     */
    public String resolveCrawlerRedirect(String token, String crawler) {
        ContributionVote vote = decryptAffiliationLink(token);
        affiliationTargetService.check(vote.getUrl());
        LOGGER.info("Verified crawler '{}' redirected for datasource '{}' towards host '{}' (not counted)", crawler,
                affiliationTargetService.merchantName(vote.getDatasourceName()),
                AffiliationNetwork.hostOf(vote.getUrl()));
        return vote.getUrl();
    }

    /**
     * Validates the crawler token sent by the frontend in the {@code X-Affiliation-Crawler} header.
     *
     * @param crawler raw header value, possibly {@code null}
     * @return the trimmed value when it matches {@code ^[A-Za-z0-9._-]{1,64}$}; {@code null} when the header is absent
     *         or blank (treated as absent), or malformed (a truncated warning is logged, any character outside
     *         printable ASCII shown as {@code ?}, and the click is counted as without the header, so a malformed value
     *         opens no uncounted path)
     */
    public static String sanitiseCrawlerToken(String crawler) {
        if (crawler == null) {
            return null;
        }
        String value = crawler.trim();
        if (value.isEmpty()) {
            return null;
        }
        if (!CRAWLER_TOKEN.matcher(value).matches()) {
            String shown = value.length() > CRAWLER_LOG_LENGTH ? value.substring(0, CRAWLER_LOG_LENGTH) + "..." : value;
            LOGGER.warn("Ignoring malformed X-Affiliation-Crawler header ({} characters, starts with '{}'): the click is counted",
                    value.length(), shown.replaceAll("[^\\x20-\\x7E]", "?"));
            return null;
        }
        return value;
    }

    /**
     * Validates the originating page sent by the frontend in the {@code X-Affiliation-Origin} header.
     *
     * @param originPath raw header value, possibly {@code null}
     * @return the value when it is a bare path (starts with a single {@code /}, no query nor fragment, no
     *         whitespace or control character, at most {@value #MAX_ORIGIN_PATH_LENGTH} characters), {@code null}
     *         otherwise
     */
    public static String sanitiseOriginPath(String originPath) {
        if (originPath == null || originPath.isEmpty() || originPath.length() > MAX_ORIGIN_PATH_LENGTH
                || originPath.charAt(0) != '/' || originPath.startsWith("//")) {
            return null;
        }
        for (int i = 0; i < originPath.length(); i++) {
            char c = originPath.charAt(i);
            if (c == '?' || c == '#' || Character.isWhitespace(c) || Character.isISOControl(c)) {
                return null;
            }
        }
        return originPath;
    }

    /**
     * Validates the article or guide path, or the MCP agent channel, sent by the frontend in the
     * {@code X-Affiliation-Content} header (the {@code from} parameter of a {@code /contrib/} link). Links handed
     * to AI agents by the mcp-server carry {@code from=/mcp/<client>}, so agent clicks show up as their own origin.
     *
     * @param contentPath raw header value, possibly {@code null}
     * @return the value when {@link #sanitiseOriginPath(String)} keeps it and it starts with {@code /blog/}, {@code /questions/},
     *         {@code /guides/} or {@code /mcp/}, {@code null} otherwise
     */
    public static String sanitiseContentPath(String contentPath) {
        String path = sanitiseOriginPath(contentPath);
        if (path == null) {
            return null;
        }
        for (String prefix : CONTENT_PATH_PREFIXES) {
            if (path.startsWith(prefix)) {
                return path;
            }
        }
        return null;
    }
}
