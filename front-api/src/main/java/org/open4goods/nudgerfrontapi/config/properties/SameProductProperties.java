package org.open4goods.nudgerfrontapi.config.properties;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Environment switch of the joined view of the same product (ADR 0027, GOU-5502).
 * <p>
 * The vertical flag {@code sameProduct.enabled} is the same in every environment. This list turns the joined view on
 * for more verticals in one environment only, so that QA can check it in beta. The api declares the same key with the
 * same value ({@code BrandCriteriaVerticalsParityTest}). {@code smartphones} and {@code laptop} are never
 * concerned. Empty by default.
 * </p>
 */
@ConfigurationProperties(prefix = "same-product")
public class SameProductProperties {

    /** Vertical ids whose joined pages are used whatever their YAML flag. */
    private Set<String> enabledVerticals = new LinkedHashSet<>();

    /**
     * Vertical ids whose separate pages link their near model whatever their YAML flag {@code sameProduct.nearModel}
     * (GOU-5753). Read by front-api only.
     */
    private Set<String> nearModelVerticals = new LinkedHashSet<>();

    public Set<String> getEnabledVerticals() {
        return enabledVerticals;
    }

    public void setEnabledVerticals(Set<String> enabledVerticals) {
        this.enabledVerticals = enabledVerticals == null ? new LinkedHashSet<>() : enabledVerticals;
    }

    public Set<String> getNearModelVerticals() {
        return nearModelVerticals;
    }

    public void setNearModelVerticals(Set<String> nearModelVerticals) {
        this.nearModelVerticals = nearModelVerticals == null ? new LinkedHashSet<>() : nearModelVerticals;
    }
}
