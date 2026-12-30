package org.open4goods.services.brandsites.service;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Duration;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.CategoryRule;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.LabelRule;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.Site;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.ValueRange;

/**
 * One validated site of a brand, with its compiled rules.
 *
 * @param brand the brand identifier
 * @param definition the YAML entry
 * @param origins the origins the reader may contact ({@code scheme://host[:port]})
 * @param imageOrigins the origins the images may be downloaded from
 * @param productUrl the compiled pattern of a product page address
 * @param delay the minimum delay between two requests to one host
 * @param labels normalized label to its projection target (catalog key or display name)
 */
public record BrandSite(String brand, Site definition, Set<String> origins, Set<String> imageOrigins,
        Pattern productUrl, Duration delay, Map<String, String> labels) {

    /** Shortest delay between two requests to one host (ADR 0028, section 3). */
    public static final Duration MIN_DELAY = Duration.ofSeconds(1);

    /** Most images taken from one page (ADR 0028, section 8). */
    public static final int MAX_IMAGES = 6;

    /**
     * @param brand the brand identifier
     * @param definition a site that passed the catalog validation
     * @return the compiled site
     */
    static BrandSite of(String brand, Site definition) {
        Map<String, String> labels = new LinkedHashMap<>();
        for (LabelRule rule : definition.labels() == null ? List.<LabelRule>of() : definition.labels()) {
            labels.put(BrandSiteText.labelKey(rule.label()), rule.key() != null ? rule.key() : rule.name());
        }
        long delayMs = definition.delayMs() == null ? MIN_DELAY.toMillis() : definition.delayMs();
        return new BrandSite(brand, definition, origins(definition.hosts()), origins(definition.imageHosts()),
                Pattern.compile(definition.productUrl()), Duration.ofMillis(Math.max(delayMs, MIN_DELAY.toMillis())),
                Collections.unmodifiableMap(labels));
    }

    private static Set<String> origins(List<String> hosts) {
        Set<String> origins = new LinkedHashSet<>();
        if (hosts != null) {
            hosts.forEach(host -> origins.add(origin(URI.create(host))));
        }
        return Collections.unmodifiableSet(origins);
    }

    /**
     * The site as seen by the client that downloads its images: only the image hosts can be contacted.
     *
     * @return the same site, limited to {@link #imageOrigins()}
     */
    BrandSite imageSite() {
        return new BrandSite(brand, definition, imageOrigins, imageOrigins, productUrl, delay, labels);
    }

    /**
     * @param pageImages the image addresses of a page, in page order
     * @return the images taken from this page: the first {@value #MAX_IMAGES} on an image host, in page order
     */
    public List<String> images(List<String> pageImages) {
        if (imageOrigins.isEmpty() || pageImages == null) {
            return List.of();
        }
        return pageImages.stream().filter(this::isImageAddress).distinct().limit(MAX_IMAGES).toList();
    }

    private boolean isImageAddress(String url) {
        try {
            return imageOrigins.contains(origin(new URI(url)));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    /**
     * @param uri an absolute address
     * @return its origin, {@code scheme://host[:port]} in lower case
     */
    public static String origin(URI uri) {
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase();
        String host = uri.getHost() == null ? "" : uri.getHost().toLowerCase();
        return scheme + "://" + host + (uri.getPort() < 0 ? "" : ":" + uri.getPort());
    }

    /**
     * @param uri an absolute address
     * @return {@code true} when its host is declared in the YAML
     */
    public boolean isDeclared(URI uri) {
        return origins.contains(origin(uri));
    }

    /**
     * @param url an address
     * @return the normalized reference when the address is a product page of the site
     */
    public Optional<String> reference(String url) {
        Matcher matcher = productUrl.matcher(url);
        if (!matcher.matches()) {
            return Optional.empty();
        }
        String reference = BrandSiteText.reference(matcher.group("ref"));
        return reference.isEmpty() ? Optional.empty() : Optional.of(reference);
    }

    /** @return {@code true} when the category comes from the page address */
    public boolean categoryFromUrl() {
        return Boolean.TRUE.equals(definition.category().url());
    }

    /**
     * @param category the category text of a page, or the path of its address for a site that reads the category
     *        from the address
     * @return the kept category that matches
     */
    public Optional<CategoryRule> category(String category) {
        if (category == null) {
            return Optional.empty();
        }
        String key = BrandSiteText.labelKey(category);
        return definition.categories().stream()
                .filter(rule -> categoryFromUrl() ? category.startsWith(rule.match())
                        : BrandSiteText.labelKey(rule.match()).equals(key))
                .findFirst();
    }

    /**
     * @param target a projection target of {@link #target(String)}
     * @return {@code true} for a catalog key, {@code false} for a display name
     */
    public boolean isKey(String target) {
        return definition.labels().stream().anyMatch(rule -> target.equals(rule.key()));
    }

    /**
     * @param key a catalog key
     * @return the plausible range the brand file gives it
     */
    public Optional<ValueRange> range(String key) {
        return definition.ranges() == null ? Optional.empty() : Optional.ofNullable(definition.ranges().get(key));
    }

    /**
     * @param label a label of a page
     * @return its projection target when the label is listed
     */
    public Optional<String> target(String label) {
        return Optional.ofNullable(labels.get(BrandSiteText.labelKey(label)));
    }

    /**
     * @param label a label of a page
     * @return its place in the YAML list, which decides between two labels of one target; -1 when it is not listed
     */
    public int rank(String label) {
        return List.copyOf(labels.keySet()).indexOf(BrandSiteText.labelKey(label));
    }
}
