package org.open4goods.nudgerfrontapi.config.properties;

import java.time.Duration;
import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Switch of the colour suffix of the page title (H1) and meta title of colour variants (GOU-4033).
 * <p>
 * In the listed verticals, a product whose page title label is shared by at least one other product of the vertical
 * (colour variants of a same model, each its own canonical page) gets its {@code COLOR} attribute at the end of its
 * page title and meta title ({@code Xiaomi Redmi Note 17 5G 128 Go Noir}). Products with a unique label are
 * unchanged; nothing is stored, URLs and canonicals never change. Empty by default: removing the vertical from the
 * list restores the previous titles.
 * </p>
 */
@ConfigurationProperties(prefix = "front.title-color-suffix")
public class TitleColorSuffixProperties {

    /** Vertical ids whose colour variants sharing a page title get their colour at its end. */
    private Set<String> enabledVerticals = new LinkedHashSet<>();

    /** Brands, case-insensitive ({@code samsung}), whose titles never get the colour suffix. */
    private Set<String> excludedBrands = new LinkedHashSet<>();

    /** Delay between two computations of the shared labels (read as {@code fixedDelay} of the refresh). */
    private Duration refreshInterval = Duration.ofHours(6);

    public Set<String> getEnabledVerticals() {
        return enabledVerticals;
    }

    public void setEnabledVerticals(Set<String> enabledVerticals) {
        this.enabledVerticals = enabledVerticals == null ? new LinkedHashSet<>() : enabledVerticals;
    }

    public Set<String> getExcludedBrands() {
        return excludedBrands;
    }

    public void setExcludedBrands(Set<String> excludedBrands) {
        this.excludedBrands = excludedBrands == null ? new LinkedHashSet<>() : excludedBrands;
    }

    public Duration getRefreshInterval() {
        return refreshInterval;
    }

    public void setRefreshInterval(Duration refreshInterval) {
        this.refreshInterval = refreshInterval == null ? Duration.ofHours(6) : refreshInterval;
    }
}
