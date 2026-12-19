package org.open4goods.services.favicon.service;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;

import org.apache.tika.Tika;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.services.favicon.config.FaviconConfig;
import org.open4goods.services.favicon.dto.FaviconResponse;
import org.open4goods.services.favicon.exception.FaviconException;
import org.open4goods.services.favicon.service.PublicWebClient.RefusedUrlException;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import com.github.benmanes.caffeine.cache.Expiry;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;

/**
 * Implementation of FaviconService that retrieves favicons for a given URL.
 * <p>
 * It supports direct domain mapping from configuration or, if not available,
 * fetching the provided URL and/or the root domain page and parsing for favicon links (using jsoup).
 * It also caches favicons (including their MIME type) in memory and updates actuator metrics.
 * Additionally, the service accepts either a full URL or just a domain name (e.g. "google.com").
 * The favicon retrieval sequence is: in-memory cache, file cache (via direct mapping), then remote fetch.
 * If no favicon is found from primary sources, a fallback mechanism is employed using a configurable URL.
 * Everything but the direct mapping is read by {@link PublicWebClient}: public web sites only. A requested URL it
 * refuses has no favicon, and the fallback is not asked.
 * </p>
 */
@Service
public class FaviconServiceImpl implements FaviconService, HealthIndicator {

    private static final Logger logger = LoggerFactory.getLogger(FaviconServiceImpl.class);

    private final FaviconConfig faviconConfig;
    private final RemoteFileCachingService remoteFileCachingService;
    private final PublicWebClient webClient;

    /** In-memory cache: 32 MiB of icons, an entry counting for at least 8 KiB, so 4,096 entries at most. */
    private static final long CACHE_MAX_WEIGHT = 32L * 1024 * 1024;
    private static final int CACHE_ENTRY_MIN_WEIGHT = 8 * 1024;
    private static final Duration FOUND_TTL = Duration.ofDays(1);
    private static final Duration NOT_FOUND_TTL = Duration.ofHours(1);

    /** Icon links tried in a page. */
    private static final int MAX_ICON_LINKS = 5;

    // In-memory cache: key is the normalized URL, value is FaviconResponse (data + content type).
    final Cache<String, FaviconResponse> faviconCache = Caffeine.newBuilder()
            .maximumWeight(CACHE_MAX_WEIGHT)
            .weigher((String url, FaviconResponse favicon) -> Math.max(CACHE_ENTRY_MIN_WEIGHT,
                    url.length() + favicon.faviconData().length))
            .expireAfter(Expiry.writing(
                    (String url, FaviconResponse favicon) -> isEmpty(favicon) ? NOT_FOUND_TTL : FOUND_TTL))
            .build();

    // Metrics counters.
    private final Counter faviconsReturnedCounter;
    private final Counter faviconsFetchedOkCounter;
    private final Counter faviconsFetchedKoCounter;

    // Favicon link relation priorities (extended with msapplication-TileImage).
    private static final String[] FAVICON_REL_PRIORITIES = {
            "icon", "shortcut icon", "apple-touch-icon", "apple-touch-icon-precomposed",
            "mask-icon", "fluid-icon", "msapplication-TileImage"
    };

    private final Tika tika = new Tika();

    // Negative cache response to represent a failed favicon retrieval.
    private static final FaviconResponse NEGATIVE_RESPONSE = new FaviconResponse(new byte[0], "");

    /**
     * Constructs a new FaviconServiceImpl.
     *
     * @param faviconConfig the favicon configuration properties.
     * @param remoteFileCachingService the service for caching remote files.
     * @param meterRegistry the MeterRegistry for metrics.
     */
    @Autowired
    public FaviconServiceImpl(FaviconConfig faviconConfig,
                              RemoteFileCachingService remoteFileCachingService,
                              MeterRegistry meterRegistry) {
        this(faviconConfig, remoteFileCachingService, meterRegistry,
                new PublicWebClient(Duration.ofMillis(faviconConfig.getUrlTimeout())));
    }

    /** For tests. */
    FaviconServiceImpl(FaviconConfig faviconConfig,
                       RemoteFileCachingService remoteFileCachingService,
                       MeterRegistry meterRegistry,
                       PublicWebClient webClient) {
        this.faviconConfig = faviconConfig;
        this.remoteFileCachingService = remoteFileCachingService;
        this.webClient = webClient;
        this.faviconsReturnedCounter = meterRegistry.counter("favicon.returned.count");
        this.faviconsFetchedOkCounter = meterRegistry.counter("favicon.fetched.ok.count");
        this.faviconsFetchedKoCounter = meterRegistry.counter("favicon.fetched.ko.count");
    }

    /**
     * Normalizes the provided URL. If the URL does not contain a scheme (e.g. "http://"),
     * it is prefixed with "http://".
     *
     * @param url the input URL or domain name.
     * @return a fully-qualified URL.
     */
    private String normalizeUrl(String url) {
        if (url == null) {
            return null;
        }
        url = url.trim();
        if (!url.contains("://")) {
            return "http://" + url;
        }
        return url;
    }

    @Override
    public boolean hasFavicon(String url) {
        try {
            FaviconResponse response = getFavicon(url);
            return response != null && response.faviconData() != null && response.faviconData().length > 0;
        } catch (FaviconException e) {
            logger.debug("No favicon: {}", e.getMessage());
            return false;
        }
    }

    @Override
    public FaviconResponse getFavicon(String url) {
        if (!StringUtils.hasText(url)) {
            throw new FaviconException("URL must not be empty");
        }
        // Normalize URL to support both full URLs and bare domain names.
        url = normalizeUrl(url);

        FaviconResponse favicon = faviconCache.getIfPresent(url);
        if (favicon == null) {
            favicon = findFavicon(url);
            faviconCache.put(url, favicon); // negative results too
            (isEmpty(favicon) ? faviconsFetchedKoCounter : faviconsFetchedOkCounter).increment();
        }
        if (isEmpty(favicon)) {
            throw new FaviconException("Favicon not found for URL: " + url);
        }
        faviconsReturnedCounter.increment();
        return favicon;
    }

    private static boolean isEmpty(FaviconResponse favicon) {
        return favicon.faviconData().length == 0;
    }

    /** Domain mapping, requested page, root page, then fallback; {@link #NEGATIVE_RESPONSE} if none has an icon. */
    private FaviconResponse findFavicon(String url) {
        try {
            String domain = extractDomain(url);
            if (faviconConfig.getDomainMapping() != null && faviconConfig.getDomainMapping().containsKey(domain)) {
                String mappedResource = faviconConfig.getDomainMapping().get(domain);
                logger.info("Domain {} found in direct mapping. Using resource: {}", domain, mappedResource);
                return fetchFaviconAndDetectType(mappedResource);
            }

            String rootUrl = getRootUrl(url);
            // The requested URL is always checked first: refused, nothing else is contacted.
            FaviconResponse favicon = findFaviconInPage(url);
            if (favicon == null && !url.equals(rootUrl)) {
                favicon = findFaviconInPage(rootUrl);
            }
            if (favicon == null) {
                favicon = fetchIcon(fallbackUrl(rootUrl));
            }
            return favicon == null ? NEGATIVE_RESPONSE : favicon;
        } catch (RefusedUrlException | URISyntaxException e) {
            logger.debug("Favicon URL {} not contacted: {}", url, e.getMessage());
        } catch (Exception e) {
            logger.warn("Error retrieving favicon for URL {}: {}", url, e.getMessage());
        }
        return NEGATIVE_RESPONSE;
    }

    @Override
    public void clearCache() {
        faviconCache.invalidateAll();
        logger.info("In-memory favicon cache cleared.");
        // Optionally clear file cache as well.
    }

    /**
     * Extracts the domain from the URL.
     */
    private String extractDomain(String url) throws Exception {
        URI uri = new URI(url);
        String domain = uri.getHost();
        if (domain == null) {
            throw new RefusedUrlException("no host");
        }
        return domain.startsWith("www.") ? domain.substring(4) : domain;
    }

    /**
     * Returns the root URL (scheme + host) for a given URL.
     */
    private String getRootUrl(String url) throws Exception {
        URI uri = new URI(url);
        String scheme = uri.getScheme();
        String domain = uri.getHost();
        if (scheme == null || domain == null) {
            throw new RefusedUrlException("no host");
        }
        return scheme + "://" + domain;
    }

    /**
     * Fetches favicon data from a resource location and detects its MIME type.
     * The resource may be a URL, file system path, or classpath resource. Only for the domain mapping.
     *
     * @throws InvalidParameterException 
     */
    private FaviconResponse fetchFaviconAndDetectType(String resourceLocation) throws IOException, InvalidParameterException {
        File faviconFile;
        if (resourceLocation.startsWith("http")) {
//        	TODO(p3,conf) : Freshness from conf
            faviconFile = remoteFileCachingService.getResource(resourceLocation, 1);
        } else if (resourceLocation.startsWith("file:")) {
            faviconFile = new File(resourceLocation.substring(5));
        } else if (resourceLocation.startsWith("classpath:")) {
            var resource = getClass().getResource(resourceLocation.substring(10));
            if (resource == null) {
                throw new IOException("Classpath resource not found: " + resourceLocation);
            }
            faviconFile = new File(resource.getFile());
        } else {
            faviconFile = new File(resourceLocation);
        }
        if (!faviconFile.exists()) {
            throw new IOException("Favicon resource not found at: " + resourceLocation);
        }
        byte[] data = java.nio.file.Files.readAllBytes(faviconFile.toPath());
        String mimeType = detectMimeType(data, resourceLocation);
        return new FaviconResponse(data, mimeType);
    }

    /** Returns the first icon linked by a page that can be fetched, or null. A URL that is not public is refused. */
    private FaviconResponse findFaviconInPage(String pageUrl) throws RefusedUrlException {
        Document page;
        try {
            page = Jsoup.parse(new ByteArrayInputStream(webClient.page(pageUrl)), null, pageUrl);
        } catch (RefusedUrlException e) {
            throw e;
        } catch (IOException e) {
            logger.info("Page {} not read: {}", pageUrl, e.getMessage());
            return null;
        }
        for (String iconUrl : iconLinks(page)) {
            FaviconResponse favicon = fetchIcon(iconUrl);
            if (favicon != null) {
                return favicon;
            }
        }
        return null;
    }

    /**
     * Returns the first icon links of a page, using the defined priority order.
     * Links are sorted in descending order by their size (if available) to maximize quality.
     */
    private List<String> iconLinks(Document page) {
        Set<String> urls = new LinkedHashSet<>();
        for (String rel : FAVICON_REL_PRIORITIES) {
            page.select("link[rel~=(?i)" + rel + "]").stream()
                    .sorted(Comparator.comparingInt(this::getIconSize).reversed())
                    .map(link -> link.absUrl("href"))
                    .filter(StringUtils::hasText)
                    .forEach(urls::add);
        }
        return urls.stream().limit(MAX_ICON_LINKS).toList();
    }

    /** Returns an icon of a public site, or null if it cannot be fetched or is not an image. */
    private FaviconResponse fetchIcon(String iconUrl) {
        try {
            byte[] data = webClient.icon(iconUrl);
            String mimeType = data.length == 0 ? "" : detectMimeType(data, iconUrl);
            if (mimeType.startsWith("image/")) {
                return new FaviconResponse(data, mimeType);
            }
            logger.info("No image at {}", iconUrl);
        } catch (IOException e) {
            logger.info("Icon {} not fetched: {}", iconUrl, e.getMessage());
        }
        return null;
    }

    /**
     * Detects the MIME type using Apache Tika.
     * If Tika fails, it falls back to checking the resource URL extension and defaults to "image/png".
     *
     * @param data the favicon bytes.
     * @param resourceUrl the URL or resource location of the favicon.
     * @return the detected MIME type.
     */
    private String detectMimeType(byte[] data, String resourceUrl) {
        String mimeType = null;
        try {
            mimeType = tika.detect(data);
            if (mimeType == null || mimeType.isBlank() || "application/octet-stream".equals(mimeType)) {
                logger.warn("Tika detection returned unhelpful MIME type for {}. Falling back to file extension.", resourceUrl);
            } else {
                return mimeType;
            }
        } catch (Exception e) {
            logger.warn("Tika detection failed for {}: {}. Falling back to file extension.", resourceUrl, e.getMessage());
        }
        String lowerUrl = resourceUrl.toLowerCase();
        if (lowerUrl.endsWith(".ico")) {
            return "image/x-icon";
        } else if (lowerUrl.endsWith(".svg")) {
            return "image/svg+xml";
        } else if (lowerUrl.endsWith(".jpg") || lowerUrl.endsWith(".jpeg")) {
            return "image/jpeg";
        } else if (lowerUrl.endsWith(".gif")) {
            return "image/gif";
        }
        return "image/png";
    }

    /**
     * Extracts icon size from a link element based on the "sizes" attribute.
     * Returns an integer representing the area (width * height) or a default value if not available.
     *
     * @param link the HTML link element.
     * @return the computed size, with "any" being considered as Integer.MAX_VALUE.
     */
    private int getIconSize(Element link) {
        String sizes = link.attr("sizes");
        if (!StringUtils.hasText(sizes)) {
            return 0;
        }
        if ("any".equalsIgnoreCase(sizes.trim())) {
            return Integer.MAX_VALUE;
        }
        try {
            String[] dimensions = sizes.trim().split("x");
            if (dimensions.length == 2) {
                int width = Integer.parseInt(dimensions[0].trim());
                int height = Integer.parseInt(dimensions[1].trim());
                return width * height;
            }
        } catch (NumberFormatException e) {
            logger.warn("Unable to parse sizes attribute '{}': {}", sizes, e.getMessage());
        }
        return 0;
    }

    /**
     * Builds the fallback URL from the configured template, for a site that {@link PublicWebClient} did not refuse.
     */
    private String fallbackUrl(String rootUrl) {
        String fallbackTemplate = faviconConfig.getFallbackUrl();
        if (!StringUtils.hasText(fallbackTemplate)) {
            fallbackTemplate = "https://t3.gstatic.com/faviconV2?client=SOCIAL&type=FAVICON&fallback_opts=TYPE,SIZE,URL&url={url}&size=64";
        }
        return fallbackTemplate.replace("{url}", URLEncoder.encode(rootUrl, StandardCharsets.UTF_8));
    }

    /**
     * Health check: the service is healthy if the cache folder is configured and accessible.
     */
    @Override
    public Health health() {
        if (faviconConfig.getCacheFolder() == null || faviconConfig.getCacheFolder().isBlank()) {
            logger.error("Cache folder is not configured.");
            return Health.down().withDetail("error", "Cache folder not configured").build();
        }
        File folder = new File(faviconConfig.getCacheFolder());
        if (!folder.exists() || !folder.canWrite()) {
            logger.error("Cache folder {} is not accessible.", faviconConfig.getCacheFolder());
            return Health.down().withDetail("error", "Cache folder not accessible").build();
        }
        return Health.up().build();
    }
}
