package org.open4goods.services.referencedatasets.config.yml;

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
 * Settings of the reference sources, one entry per source under {@code reference-datasets.<id>.*}
 * ({@code docs/datasources/integration/README.md} section 3.3). The keys are the source
 * identifiers, so the prefix holds no global setting.
 * <p>
 * The settings are validated when bound: an invalid source stops the application start with
 * every problem listed.
 */
public class ReferenceDatasetsProperties {

    /** Property prefix. */
    public static final String PREFIX = "reference-datasets";

    /** Short stable kebab-case source identifier. */
    public static final Pattern ID_PATTERN = Pattern.compile("[a-z0-9]+(?:-[a-z0-9]+)*");

    private final Map<String, ReferenceSourceProperties> sources;

    /**
     * @param sources source identifier to its settings
     * @throws IllegalStateException when a source is invalid
     */
    public ReferenceDatasetsProperties(Map<String, ReferenceSourceProperties> sources) {
        this.sources = Collections.unmodifiableMap(new LinkedHashMap<>(sources));
        List<String> errors = validate(this.sources);
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Invalid reference-datasets configuration: " + String.join("; ", errors));
        }
    }

    /**
     * Binds and validates {@code reference-datasets.<id>.*}.
     *
     * @param environment Spring environment
     * @return the validated settings, empty when no source is declared
     * @throws IllegalStateException when a source is invalid
     */
    public static ReferenceDatasetsProperties bind(Environment environment) {
        Map<String, ReferenceSourceProperties> sources = Binder.get(environment)
                .bind(PREFIX, Bindable.mapOf(String.class, ReferenceSourceProperties.class))
                .orElseGet(Map::of);
        return new ReferenceDatasetsProperties(sources);
    }

    /**
     * @return source identifier to its settings, in declaration order
     */
    public Map<String, ReferenceSourceProperties> getSources() {
        return sources;
    }

    /**
     * @param sourceId source identifier
     * @return the settings of the source, or the defaults (disabled) when it is not declared
     */
    public ReferenceSourceProperties source(String sourceId) {
        return sources.getOrDefault(sourceId, new ReferenceSourceProperties());
    }

    /**
     * @return identifiers of the enabled sources, in declaration order
     */
    public List<String> enabledSources() {
        return sources.entrySet().stream().filter(e -> e.getValue().isEnabled()).map(Map.Entry::getKey).toList();
    }

    private static List<String> validate(Map<String, ReferenceSourceProperties> sources) {
        List<String> errors = new ArrayList<>();
        sources.forEach((id, source) -> {
            String prefix = PREFIX + "." + id;
            if (!ID_PATTERN.matcher(id).matches()) {
                errors.add(prefix + ": the identifier must be short kebab-case ([a-z0-9-])");
            }
            if (id.contains("openfoodfacts")) {
                errors.add(prefix + ": the identifier must not contain 'openfoodfacts' (P0-1)");
            }
            if (source.isEnabled() && source.getProjection() == ProjectionMode.CREATE) {
                errors.add(prefix + ".projection: CREATE is refused until the P0-11 prerequisites are delivered"
                        + " (GOU-3296, CTO decision of 2026-12-01); set ENRICH_EXISTING");
            }
            if (source.getProjection() == null || source.getMatch() == null) {
                errors.add(prefix + ": projection and match must not be empty");
            }
            if (!(source.getMinRowsRatio() >= 0 && source.getMinRowsRatio() <= 1)) {
                errors.add(prefix + ".min-rows-ratio: must be between 0 and 1, got " + source.getMinRowsRatio());
            }
            if (source.getMaxCreatedPerRun() < 0) {
                errors.add(prefix + ".max-created-per-run: must not be negative");
            }
            if (source.getCron() != null && !source.getCron().isBlank() && !CronExpression.isValidExpression(source.getCron())) {
                errors.add(prefix + ".cron: invalid cron expression '" + source.getCron() + "'");
            }
            if (source.getProject().contains(ProjectionPart.NONE) && source.getProject().size() > 1) {
                errors.add(prefix + ".project: NONE cannot be combined with another part");
            }
            if (!source.getEprelModel().isEmpty() && source.getMatch() != MatchMode.FAMILY) {
                errors.add(prefix + ".eprel-model: only a FAMILY source matches some verticals on the EPREL model");
            }
            source.getEprelModel().forEach((vertical, rule) -> {
                Integer year = rule == null ? null : rule.getAbsentFromYear();
                if (year != null && (year < 2000 || year > 2100)) {
                    errors.add(prefix + ".eprel-model." + vertical + ".absent-from-year: must be a year, got " + year);
                }
            });
        });
        return errors;
    }
}
