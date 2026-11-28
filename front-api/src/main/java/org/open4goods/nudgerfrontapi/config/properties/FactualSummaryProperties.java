package org.open4goods.nudgerfrontapi.config.properties;

import java.util.LinkedHashSet;
import java.util.Set;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Environment switch of the factual product summary (GOU-2802).
 * <p>
 * The vertical flag {@code factualSummary.enabled} is the same in every environment. This list turns the summary
 * on for more verticals in one environment only, so QA can check it in beta while production keeps the vertical
 * flag ({@code false}). Empty by default.
 * </p>
 */
@ConfigurationProperties(prefix = "front.factual-summary")
public class FactualSummaryProperties {

    /** Vertical ids whose product pages get the factual summary whatever their YAML flag. */
    private Set<String> enabledVerticals = new LinkedHashSet<>();

    public Set<String> getEnabledVerticals() {
        return enabledVerticals;
    }

    public void setEnabledVerticals(Set<String> enabledVerticals) {
        this.enabledVerticals = enabledVerticals == null ? new LinkedHashSet<>() : enabledVerticals;
    }
}
