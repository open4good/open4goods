package org.open4goods.nudgerfrontapi.service;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.open4goods.model.affiliation.AffiliationPartner;
import org.open4goods.nudgerfrontapi.config.properties.AffiliationTargetProperties;
import org.open4goods.nudgerfrontapi.config.properties.AmazonSearchLinkProperties;
import org.open4goods.nudgerfrontapi.config.properties.MerchantDomainsProperties;
import org.open4goods.nudgerfrontapi.service.exception.AffiliationTargetRefusedException;
import org.open4goods.nudgerfrontapi.service.exception.InvalidAffiliationTokenException;
import org.open4goods.services.contribution.model.AffiliationNetwork;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Controls the target of a {@code /contrib/} redirect (GOU-5221): only a merchant or an affiliation network known by
 * Nudger is reached, and only a merchant name known by Nudger is recorded.
 * <p>
 * The reference is built from the configuration ({@code front.merchant-domains}, {@code front.amazon-search-link},
 * {@code front.affiliation-target}) and from the affiliation partners loaded from the api. Without partners (api
 * unreachable at startup) the control stays active on the configuration alone. Nothing read in a token ever feeds the
 * reference: {@link MerchantDomainsService#domainResolver()} must not be used here, it falls back on the datasource
 * name, which comes from the token.
 * </p>
 */
@Service
public class AffiliationTargetService {

    private static final Logger LOGGER = LoggerFactory.getLogger(AffiliationTargetService.class);

    /** Merchant recorded when the name of the token is not in the reference. */
    public static final String UNKNOWN_MERCHANT = "unknown";

    /** Maximum number of URLs nested in one another, and of successive percent-encodings of a value. */
    private static final int MAX_DEPTH = 5;
    /** Maximum length of the example host in the log. */
    private static final int HOST_LOG_LENGTH = 80;
    /** Example given in the log for a target without a host. */
    private static final String UNREADABLE = "unreadable";

    /** URL found in a path: only with its scheme, {@code //} is common in merchant paths. */
    private static final Pattern URL_IN_PATH = Pattern.compile("(?i)https?:[/\\\\]");
    /**
     * URL found in a query or fragment parameter: with its scheme anywhere, or at the start of a value in the forms
     * accepted by browsers ({@code //host}, backslashes, {@code https:host}).
     */
    private static final Pattern URL_IN_PARAMETER = Pattern.compile(
            "(?i)https?:[/\\\\]|(?:^|[=?&#])[\\x00-\\x20+]*(?:[/\\\\]{2}|https?:(?![%/\\\\]))");
    /** Authority (group 1) and what follows it (group 2) of a URL found by the patterns above. */
    private static final Pattern URL_PARTS = Pattern.compile(
            "(?is)[=?&#\\x00-\\x20+]*(?:https?:)?[/\\\\]*([^/\\\\?#]*)(.*)");
    /** Host with an optional port; user info and any other character are refused. */
    private static final Pattern HOST_AND_PORT = Pattern.compile("([A-Za-z0-9.-]+)(?::\\d{0,5})?");
    private static final Pattern PERCENT_ESCAPES = Pattern.compile("(?:%[0-9A-Fa-f]{2})+");

    private final AffiliationTargetProperties properties;
    private final MerchantDomainsProperties merchantDomainsProperties;
    private final AmazonSearchLinkProperties amazonSearchLinkProperties;
    private final ObjectProvider<AffiliationPartnerService> partnerService;
    private final AtomicReference<Reference> cachedReference = new AtomicReference<>();

    /** Targets outside the reference since the last log line, and the host of the first one. */
    private long unknownTargets;
    private String unknownHostExample;

    /**
     * @param partnerService read at each redirect, not at construction: {@link AffiliationPartnerService} itself needs
     *                       {@link AffiliationService}, which needs this service
     */
    public AffiliationTargetService(AffiliationTargetProperties properties,
            MerchantDomainsProperties merchantDomainsProperties, AmazonSearchLinkProperties amazonSearchLinkProperties,
            ObjectProvider<AffiliationPartnerService> partnerService) {
        this.properties = properties;
        this.merchantDomainsProperties = merchantDomainsProperties;
        this.amazonSearchLinkProperties = amazonSearchLinkProperties;
        this.partnerService = partnerService;
    }

    /**
     * Checks the URL a redirect is about to send to the browser: a valid http(s) URI ({@link #toRedirectUri}) without
     * user info, on a known domain, and every absolute URL nested in its path, query or fragment on a known domain
     * too. Must be called before anything is recorded.
     *
     * @param url redirect target, click reference included
     * @throws AffiliationTargetRefusedException when a host is unknown and the control is switched on
     * @throws InvalidAffiliationTokenException  when the URL is not a valid http(s) URI
     */
    public void check(String url) {
        String target;
        try {
            target = toRedirectUri(url).toString();
        }
        catch (IllegalArgumentException exception) {
            throw new InvalidAffiliationTokenException("Decoded URL is not a valid URI.", exception);
        }
        String unknownHost = unknownHost(target, reference().domains(), 0);
        if (unknownHost == null) {
            return;
        }
        recordUnknownTarget(unknownHost);
        if (properties.isEnabled()) {
            throw new AffiliationTargetRefusedException();
        }
    }

    /**
     * Name recorded for the merchant of a token.
     *
     * @param datasourceName name carried by the token, possibly {@code null}
     * @return the name as written in the reference (compared trimmed, case insensitive), {@value #UNKNOWN_MERCHANT}
     *         when it is not there
     */
    public String merchantName(String datasourceName) {
        return datasourceName == null ? UNKNOWN_MERCHANT
                : reference().merchants().getOrDefault(key(datasourceName), UNKNOWN_MERCHANT);
    }

    /**
     * Logs the targets outside the reference since the previous call: one line per minute at most, with their number
     * and the host of the first one, never a token nor a full URL.
     */
    @Scheduled(fixedDelayString = "PT1M")
    public synchronized void logUnknownTargets() {
        if (unknownTargets == 0) {
            return;
        }
        LOGGER.warn("{} /contrib/ redirect(s) {}: target host not known, e.g. '{}'", unknownTargets,
                properties.isEnabled() ? "refused" : "let through (front.affiliation-target.enabled=false)",
                unknownHostExample);
        unknownTargets = 0;
    }

    private synchronized void recordUnknownTarget(String host) {
        if (unknownTargets++ == 0) {
            String shown = host.replaceAll("[^A-Za-z0-9.:-]", "?");
            unknownHostExample = shown.length() > HOST_LOG_LENGTH ? shown.substring(0, HOST_LOG_LENGTH) : shown;
        }
    }

    /**
     * Looks for a host outside the allowed domains in a URL and in the URLs nested in it.
     *
     * @return the first unknown host as written, {@value #UNREADABLE} when there is none to show, or {@code null} when
     *         every host is allowed
     */
    private static String unknownHost(String url, Set<String> domains, int depth) {
        Matcher parts = URL_PARTS.matcher(url);
        if (depth > MAX_DEPTH || !parts.matches()) {
            return UNREADABLE;
        }
        String authority = parts.group(1);
        Matcher host = HOST_AND_PORT.matcher(authority);
        String domain = host.matches() ? MerchantDomainsService.normalizeDomain(host.group(1)) : null;
        if (domain == null || !domains.contains(domain)) {
            String shown = authority.substring(authority.lastIndexOf('@') + 1);
            return shown.isEmpty() ? UNREADABLE : shown;
        }
        String[] pieces = parts.group(2).split("[?&#]");
        for (int i = 0; i < pieces.length; i++) {
            String unknown = unknownNestedHost(pieces[i], i == 0 ? URL_IN_PATH : URL_IN_PARAMETER, domains, depth);
            if (unknown != null) {
                return unknown;
            }
        }
        return null;
    }

    /**
     * Same as {@link #unknownHost} for one path or parameter, read as written then after each percent-decoding.
     */
    private static String unknownNestedHost(String piece, Pattern urlPattern, Set<String> domains, int depth) {
        String current = piece;
        for (int round = 0; round <= MAX_DEPTH; round++) {
            Matcher nested = urlPattern.matcher(current);
            if (nested.find()) {
                String unknown = unknownHost(current.substring(nested.start()), domains, depth + 1);
                if (unknown != null) {
                    return unknown;
                }
                // What precedes may still hide an encoded URL
                current = current.substring(0, nested.start());
            }
            String decoded = decode(current);
            if (decoded.equals(current)) {
                return null;
            }
            current = decoded;
        }
        return UNREADABLE;
    }

    /**
     * Decodes one level of percent-encoding, a lone {@code %} left as is, without the tabs and line breaks browsers
     * drop from URLs.
     */
    private static String decode(String value) {
        return PERCENT_ESCAPES.matcher(value)
                .replaceAll(escapes -> Matcher.quoteReplacement(URLDecoder.decode(escapes.group(), StandardCharsets.UTF_8)))
                .replaceAll("[\\t\\r\\n]", "");
    }

    /**
     * @return the reference of the current partners snapshot, rebuilt only when the partners are refreshed
     */
    private Reference reference() {
        List<AffiliationPartner> partners = partnerService.getObject().getPartners();
        Reference reference = cachedReference.get();
        if (reference == null || reference.partners() != partners) {
            reference = buildReference(partners);
            cachedReference.set(reference);
        }
        return reference;
    }

    private Reference buildReference(List<AffiliationPartner> partners) {
        Set<String> domains = new HashSet<>();
        Map<String, String> merchants = new HashMap<>();
        for (AffiliationPartner partner : partners) {
            // The name of a partner comes from the api: "darty.com" is its domain (as MerchantDomainsService does)
            addDomain(domains, partner.getName());
            addDomain(domains, partner.getPortalUrl());
            addDomain(domains, partner.getAffiliationLink());
            addMerchant(merchants, partner.getName());
        }
        merchantDomainsProperties.getExcludedDomains().forEach(domain -> addDomain(domains, domain));
        merchantDomainsProperties.getDatasourceDomains().forEach(datasource -> {
            addDomain(domains, datasource.getDomain());
            addMerchant(merchants, datasource.getDatasource());
        });
        addDomain(domains, amazonSearchLinkProperties.getUrlTemplate());
        addMerchant(merchants, amazonSearchLinkProperties.getMerchant());
        amazonSearchLinkProperties.getMarkets().values().forEach(marketplace -> {
            addDomain(domains, marketplace.urlTemplate());
            addMerchant(merchants, marketplace.merchant());
        });
        properties.getAllowedDomains().forEach(domain -> addDomain(domains, domain));
        properties.getMerchants().forEach(merchant -> addMerchant(merchants, merchant));
        return new Reference(partners, domains, merchants);
    }

    /** Adds the registrable domain of a URL or host; a value without one is ignored. */
    private static void addDomain(Set<String> domains, String urlOrHost) {
        // Host first: a URL template or a feed link may hold characters java.net.URI rejects
        String host = AffiliationNetwork.hostOf(urlOrHost);
        String domain = MerchantDomainsService.normalizeDomain(host == null ? urlOrHost : host);
        if (domain != null) {
            domains.add(domain);
        }
    }

    private static void addMerchant(Map<String, String> merchants, String name) {
        if (StringUtils.hasText(name)) {
            merchants.putIfAbsent(key(name), name);
        }
    }

    private static String key(String name) {
        return name.trim().toLowerCase(Locale.ROOT);
    }

    /**
     * What Nudger knows for one partners snapshot.
     *
     * @param partners  snapshot the reference was built from
     * @param domains   registrable domains a redirect may reach
     * @param merchants merchant names by key (trimmed, lower case)
     */
    private record Reference(List<AffiliationPartner> partners, Set<String> domains, Map<String, String> merchants) {
    }

    /**
     * Build the redirect target from a merchant URL. Merchant feeds (e.g. Carrefour marketplace) may carry
     * characters that {@link URI} rejects (spaces, {@code |}, braces, brackets, quotes, raw non-ASCII, a lone
     * {@code %}, a second {@code #}). Those are percent-encoded; existing {@code %XX} escapes and URI delimiters
     * are preserved. Only absolute http/https targets are accepted.
     *
     * @param url raw merchant URL
     * @return a valid absolute http(s) URI
     * @throws IllegalArgumentException when the URL cannot be turned into a valid http(s) URI
     */
    public static URI toRedirectUri(String url) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException("Empty URL");
        }
        byte[] bytes = url.trim().getBytes(StandardCharsets.UTF_8);
        StringBuilder sb = new StringBuilder();
        boolean fragmentStarted = false;
        for (int i = 0; i < bytes.length; i++) {
            int c = bytes[i] & 0xFF;
            boolean legal = c > 0x20 && c < 0x7F && "\"<>\\^`{|}[]".indexOf(c) < 0;
            if (c == '%' && !(i + 2 < bytes.length && isHex(bytes[i + 1]) && isHex(bytes[i + 2]))) {
                legal = false;
            }
            else if (c == '#') {
                legal = !fragmentStarted;
                fragmentStarted = true;
            }
            if (legal) {
                sb.append((char) c);
            }
            else {
                sb.append('%').append(String.format(Locale.ROOT, "%02X", c));
            }
        }
        URI uri = URI.create(sb.toString());
        String scheme = uri.getScheme();
        if (scheme == null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))
                || uri.getHost() == null) {
            throw new IllegalArgumentException("Unsupported redirect target");
        }
        return uri;
    }

    private static boolean isHex(byte b) {
        return (b >= '0' && b <= '9') || (b >= 'a' && b <= 'f') || (b >= 'A' && b <= 'F');
    }
}
