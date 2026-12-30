package org.open4goods.nudgerfrontapi.config.properties;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Environment switches of the variants of one model (ADR 0031, section 7, GOU-5759).
 * <p>
 * The vertical flags {@code variants.enabled} and {@code variants.google} are the same in every environment. These
 * lists turn them on for more verticals in one environment only, so that QA can check them in beta. The api declares
 * {@code variants.enabled-verticals} with the same value ({@code BrandCriteriaVerticalsParityTest}). Empty by default:
 * the lines that the batch stores change no answer.
 * </p>
 */
@ConfigurationProperties(prefix = "variants")
public class VariantsProperties {

    /** Vertical ids whose lines and exact duplicates are used whatever their YAML flag {@code variants.enabled}. */
    private Set<String> enabledVerticals = new LinkedHashSet<>();

    /** Vertical ids whose variants are sent to Google whatever their YAML flag {@code variants.google}. */
    private Set<String> googleVerticals = new LinkedHashSet<>();

    public Set<String> getEnabledVerticals() {
        return enabledVerticals;
    }

    public void setEnabledVerticals(Set<String> enabledVerticals) {
        this.enabledVerticals = enabledVerticals == null ? new LinkedHashSet<>() : enabledVerticals;
    }

    public Set<String> getGoogleVerticals() {
        return googleVerticals;
    }

    public void setGoogleVerticals(Set<String> googleVerticals) {
        this.googleVerticals = googleVerticals == null ? new LinkedHashSet<>() : googleVerticals;
    }
}
