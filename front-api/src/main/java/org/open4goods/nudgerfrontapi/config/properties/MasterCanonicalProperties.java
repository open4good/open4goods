package org.open4goods.nudgerfrontapi.config.properties;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Environment switch of the canonical to the master page for duplicate pages (GOU-2733).
 * <p>
 * The vertical flag {@code masterCanonical.enabled} is the same in every environment. This list turns the canonical
 * to the master page on for more verticals in one environment only, so QA can check it in beta while production
 * keeps the vertical flag ({@code false}). It only acts on the product pages; the sitemap follows the vertical flag.
 * {@code smartphones} is never concerned. Empty by default.
 * </p>
 */
@ConfigurationProperties(prefix = "front.master-canonical")
public class MasterCanonicalProperties {

    /** Vertical ids whose duplicate pages point to their master page whatever their YAML flag. */
    private Set<String> enabledVerticals = new LinkedHashSet<>();

    public Set<String> getEnabledVerticals() {
        return enabledVerticals;
    }

    public void setEnabledVerticals(Set<String> enabledVerticals) {
        this.enabledVerticals = enabledVerticals == null ? new LinkedHashSet<>() : enabledVerticals;
    }
}
