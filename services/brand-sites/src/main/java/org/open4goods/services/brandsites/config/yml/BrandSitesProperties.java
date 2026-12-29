package org.open4goods.services.brandsites.config.yml;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.core.env.Environment;
import org.springframework.scheduling.support.CronExpression;

/**
 * Settings of the brand readers, one entry per brand under {@code brand-sites.<brand>.*} (ADR 0028, section 10).
 * The keys are the brand identifiers, the names of the YAML files in {@code brand-sites/}. A brand that is not
 * declared is disabled.
 */
public class BrandSitesProperties {

    /** Property prefix. */
    public static final String PREFIX = "brand-sites";

    /** Short stable kebab-case brand identifier. */
    public static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    private final Map<String, BrandSiteSettings> brands;

    /**
     * @param brands brand identifier to its settings
     * @throws IllegalStateException when a setting is invalid
     */
    public BrandSitesProperties(Map<String, BrandSiteSettings> brands) {
        this.brands = Collections.unmodifiableMap(new LinkedHashMap<>(brands));
        List<String> errors = new ArrayList<>();
        this.brands.forEach((id, settings) -> {
            if (!ID_PATTERN.matcher(id).matches()) {
                errors.add(PREFIX + "." + id + ": the identifier must be short kebab-case ([a-z0-9-])");
            }
            String cron = settings.getCron();
            if (cron != null && !cron.isBlank() && !CronExpression.isValidExpression(cron)) {
                errors.add(PREFIX + "." + id + ".cron: invalid cron expression '" + cron + "'");
            }
        });
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Invalid brand-sites configuration: " + String.join("; ", errors));
        }
    }

    /**
     * Binds and validates {@code brand-sites.<brand>.*}.
     *
     * @param environment Spring environment
     * @return the validated settings, empty when no brand is declared
     */
    public static BrandSitesProperties bind(Environment environment) {
        return new BrandSitesProperties(Binder.get(environment)
                .bind(PREFIX, Bindable.mapOf(String.class, BrandSiteSettings.class))
                .orElseGet(Map::of));
    }

    /**
     * @param brand brand identifier
     * @return the settings of the brand, or the defaults (disabled) when it is not declared
     */
    public BrandSiteSettings brand(String brand) {
        return brands.getOrDefault(brand, new BrandSiteSettings());
    }

    /**
     * @return identifiers of the enabled brands, in declaration order
     */
    public List<String> enabledBrands() {
        return brands.entrySet().stream().filter(e -> e.getValue().isEnabled()).map(Map.Entry::getKey).toList();
    }

    /** Settings of one brand. */
    public static class BrandSiteSettings {

        /** Reads the brand site. Off by default, and in production until the owner approves it. */
        private boolean enabled = false;

        /** Spring cron of the reading session; blank for manual sessions only. */
        private String cron = "0 0 8 * * *";

        public boolean isEnabled() {
            return enabled;
        }

        public void setEnabled(boolean enabled) {
            this.enabled = enabled;
        }

        public String getCron() {
            return cron;
        }

        public void setCron(String cron) {
            this.cron = cron;
        }
    }
}
