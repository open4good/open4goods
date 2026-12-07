package org.open4goods.nudgerfrontapi.config.properties;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Switch of the commercial name deduced from the offers when the model is a technical reference (GOU-3016).
 * <p>
 * For the listed verticals, a product whose model is a reference ({@code SAMSUNG SM-A175F/DSB}) gets the commercial
 * name that its offers agree on ({@code Samsung Galaxy A17 128 Go}) in its display name, card name, page title (H1)
 * and meta title. The name is computed when the product is mapped: nothing is stored, URLs never change, and
 * removing the vertical from this list restores the previous names. Empty by default.
 * </p>
 * <p>
 * For the brands of {@link #getReferenceSuffixBrands()}, the page title (H1) and the meta title also keep the
 * reference at their end ({@code Samsung Galaxy A57 128 Go SM-A576B/DS}), searched by users (GOU-3792). Empty by
 * default.
 * </p>
 */
@ConfigurationProperties(prefix = "front.commercial-name")
public class CommercialNameProperties {

    /** Vertical ids whose product names are deduced from the offers when the model is a technical reference. */
    private Set<String> enabledVerticals = new LinkedHashSet<>();

    /**
     * Brands, case-insensitive ({@code samsung}), whose page title and meta title keep the reference after the
     * commercial name deduced from the offers.
     */
    private Set<String> referenceSuffixBrands = new LinkedHashSet<>();

    public Set<String> getEnabledVerticals() {
        return enabledVerticals;
    }

    public void setEnabledVerticals(Set<String> enabledVerticals) {
        this.enabledVerticals = enabledVerticals == null ? new LinkedHashSet<>() : enabledVerticals;
    }

    public Set<String> getReferenceSuffixBrands() {
        return referenceSuffixBrands;
    }

    public void setReferenceSuffixBrands(Set<String> referenceSuffixBrands) {
        this.referenceSuffixBrands = referenceSuffixBrands == null ? new LinkedHashSet<>() : referenceSuffixBrands;
    }
}
