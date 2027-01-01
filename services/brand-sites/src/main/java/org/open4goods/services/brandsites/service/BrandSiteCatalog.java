package org.open4goods.services.brandsites.service;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.CategoryRule;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.Extraction;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.FieldSpec;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.LabelRule;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.Site;
import org.open4goods.services.brandsites.config.yml.BrandSitesProperties;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The brand YAML files, {@code classpath*:brand-sites/*.yml} (ADR 0028, section 2), validated when loaded: an
 * invalid file stops the application start with every problem listed.
 */
public class BrandSiteCatalog {

    /** Classpath pattern of the brand files. */
    public static final String LOCATION = "classpath*:brand-sites/*.yml";

    /** Catalog key of the weight: mapped only from a label that says "net" (ADR 0028, section 2). */
    static final String WEIGHT_KEY = "WEIGHT";

    private static final Pattern KEY_PATTERN = Pattern.compile("[A-Z0-9_]+");

    private final Map<String, List<BrandSite>> brands;

    /**
     * @param definitions the brand files
     * @throws IllegalStateException when a file is invalid
     */
    public BrandSiteCatalog(List<BrandSiteDefinition> definitions) {
        List<String> errors = new ArrayList<>();
        Map<String, List<BrandSite>> loaded = new LinkedHashMap<>();
        for (BrandSiteDefinition definition : definitions) {
            List<String> problems = validate(definition);
            if (!problems.isEmpty()) {
                errors.addAll(problems);
            } else if (loaded.containsKey(definition.brand())) {
                errors.add("brand " + definition.brand() + ": declared twice");
            } else {
                loaded.put(definition.brand(),
                        definition.sites().stream().map(site -> BrandSite.of(definition.brand(), site)).toList());
            }
        }
        if (!errors.isEmpty()) {
            throw new IllegalStateException("Invalid brand-sites files: " + String.join("; ", errors));
        }
        this.brands = Collections.unmodifiableMap(loaded);
    }

    /**
     * Loads every brand file of the classpath.
     *
     * @return the validated catalog
     * @throws IllegalStateException when a file cannot be read or is invalid
     */
    public static BrandSiteCatalog load() {
        YAMLMapper mapper = YAMLMapper.builder().enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        List<BrandSiteDefinition> definitions = new ArrayList<>();
        try {
            for (Resource resource : new PathMatchingResourcePatternResolver().getResources(LOCATION)) {
                try (InputStream in = resource.getInputStream()) {
                    BrandSiteDefinition definition = mapper.readValue(in, BrandSiteDefinition.class);
                    String fileBrand = resource.getFilename() == null ? "" : resource.getFilename().replace(".yml", "");
                    if (definition.brand() == null || !definition.brand().equals(fileBrand)) {
                        throw new IllegalStateException(resource.getFilename() + ": brand must be '" + fileBrand + "'");
                    }
                    definitions.add(definition);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Cannot read the brand-sites files", e);
        }
        return new BrandSiteCatalog(definitions);
    }

    /** @return the brand identifiers, in load order */
    public Set<String> brands() {
        return brands.keySet();
    }

    /**
     * @param brand a brand identifier
     * @return the sites of the brand
     * @throws IllegalArgumentException when the brand has no file
     */
    public List<BrandSite> sites(String brand) {
        List<BrandSite> sites = brands.get(brand);
        if (sites == null) {
            throw new IllegalArgumentException("No brand-sites file for brand " + brand);
        }
        return sites;
    }

    private static List<String> validate(BrandSiteDefinition definition) {
        List<String> errors = new ArrayList<>();
        String brand = definition.brand();
        if (brand == null || !BrandSitesProperties.ID_PATTERN.matcher(brand).matches()) {
            errors.add("brand " + brand + ": the identifier must be short kebab-case ([a-z0-9-])");
            return errors;
        }
        if (definition.sites() == null || definition.sites().isEmpty()) {
            errors.add(brand + ": at least one site is required");
            return errors;
        }
        Set<String> ids = new HashSet<>();
        for (Site site : definition.sites()) {
            String prefix = brand + "." + site.id();
            if (site.id() == null || !BrandSitesProperties.ID_PATTERN.matcher(site.id()).matches() || !ids.add(site.id())) {
                errors.add(prefix + ": the site identifier must be unique short kebab-case");
            }
            validateSite(prefix, site, errors);
        }
        return errors;
    }

    private static void validateSite(String prefix, Site site, List<String> errors) {
        if (site.hosts() == null || site.hosts().isEmpty()) {
            errors.add(prefix + ".hosts: at least one host is required");
        }
        Set<String> origins = validateHosts(prefix + ".hosts", site.hosts(), errors);
        validateHosts(prefix + ".image-hosts", site.imageHosts(), errors);
        if (site.sitemaps() == null || site.sitemaps().isEmpty()) {
            errors.add(prefix + ".sitemaps: at least one sitemap is required");
        } else {
            for (String sitemap : site.sitemaps()) {
                URI uri = parse(sitemap);
                if (uri == null || uri.getHost() == null || !origins.contains(BrandSite.origin(uri))) {
                    errors.add(prefix + ".sitemaps: '" + sitemap + "' must be on a declared host");
                }
            }
        }
        try {
            if (site.productUrl() == null || !Pattern.compile(site.productUrl()).pattern().contains("(?<ref>")) {
                errors.add(prefix + ".product-url: a pattern with a named group 'ref' is required");
            }
        } catch (PatternSyntaxException e) {
            errors.add(prefix + ".product-url: invalid pattern, " + e.getDescription());
        }
        if (site.delayMs() != null && site.delayMs() < BrandSite.MIN_DELAY.toMillis()) {
            errors.add(prefix + ".delay-ms: at least " + BrandSite.MIN_DELAY.toMillis() + " ms");
        }
        validateCategories(prefix, site, errors);
        validateExtraction(prefix, site.extraction(), errors);
        validateLabels(prefix, site.labels(), errors);
        validateRanges(prefix, site, errors);
    }

    /** @return the origins of the valid hosts */
    private static Set<String> validateHosts(String prefix, List<String> hosts, List<String> errors) {
        Set<String> origins = new HashSet<>();
        for (String host : hosts == null ? List.<String>of() : hosts) {
            URI uri = parse(host);
            if (uri == null || uri.getHost() == null || !("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))
                    || !(uri.getRawPath() == null || uri.getRawPath().isEmpty())) {
                errors.add(prefix + ": '" + host + "' must be scheme://host[:port] without path");
            } else {
                origins.add(BrandSite.origin(uri));
            }
        }
        return origins;
    }

    private static void validateRanges(String prefix, Site site, List<String> errors) {
        if (site.ranges() == null) {
            return;
        }
        site.ranges().forEach((key, range) -> {
            if (site.labels() == null || site.labels().stream().noneMatch(rule -> key.equals(rule.key()))) {
                errors.add(prefix + ".ranges." + key + ": no label gives this key");
            }
            if (range == null || range.min() == null || range.max() == null || range.min() > range.max()) {
                errors.add(prefix + ".ranges." + key + ": min and max are required, min first");
            }
        });
    }

    private static void validateCategories(String prefix, Site site, List<String> errors) {
        if (site.category() == null || sources(site.category()) != 1) {
            errors.add(prefix + ".category: exactly one of url, json-ld, row, selector is required");
        }
        if (site.categories() == null || site.categories().isEmpty()) {
            errors.add(prefix + ".categories: at least one category is required");
            return;
        }
        for (CategoryRule rule : site.categories()) {
            if (rule.match() == null || rule.match().isBlank() || rule.vertical() == null
                    || !BrandSitesProperties.ID_PATTERN.matcher(rule.vertical()).matches()) {
                errors.add(prefix + ".categories: match and a kebab-case vertical are required");
            }
        }
    }

    private static void validateExtraction(String prefix, Extraction extraction, List<String> errors) {
        if (extraction == null) {
            errors.add(prefix + ".extraction: required");
            return;
        }
        checkField(prefix + ".extraction.gtin", extraction.gtin(), true, errors);
        checkField(prefix + ".extraction.reference", extraction.reference(), true, errors);
        checkField(prefix + ".extraction.images", extraction.images(), false, errors);
        if (extraction.rows() == null || blank(extraction.rows().row()) || blank(extraction.rows().label())
                || blank(extraction.rows().value())) {
            errors.add(prefix + ".extraction.rows: row, label and value selectors are required");
        }
    }

    private static void checkField(String prefix, FieldSpec field, boolean required, List<String> errors) {
        if (field == null) {
            if (required) {
                errors.add(prefix + ": required");
            }
        } else if (sources(field) != 1 || Boolean.TRUE.equals(field.url())) {
            errors.add(prefix + ": exactly one of json-ld, row, selector is required");
        } else if (field.attribute() != null && field.selector() == null) {
            errors.add(prefix + ": attribute needs a selector");
        }
    }

    private static void validateLabels(String prefix, List<LabelRule> labels, List<String> errors) {
        if (labels == null || labels.isEmpty()) {
            errors.add(prefix + ".labels: at least one label is required");
            return;
        }
        Set<String> seen = new HashSet<>();
        for (LabelRule rule : labels) {
            String key = BrandSiteText.labelKey(rule.label());
            String where = prefix + ".labels['" + rule.label() + "']";
            if (key.isEmpty() || !seen.add(key)) {
                errors.add(where + ": the label must be set and unique");
            }
            if ((rule.key() == null) == (rule.name() == null)) {
                errors.add(where + ": exactly one of key and name is required");
            } else if (rule.key() != null && !KEY_PATTERN.matcher(rule.key()).matches()) {
                errors.add(where + ": the key must be an upper case catalog key");
            }
            if (WEIGHT_KEY.equals(rule.key()) && !key.matches(".*\\bnet\\b.*")) {
                errors.add(where + ": WEIGHT is mapped only from a label that says 'net'");
            }
        }
    }

    private static int sources(FieldSpec field) {
        int count = 0;
        count += field.jsonLd() == null ? 0 : 1;
        count += field.row() == null ? 0 : 1;
        count += field.selector() == null ? 0 : 1;
        count += Boolean.TRUE.equals(field.url()) ? 1 : 0;
        return count;
    }

    private static boolean blank(String text) {
        return text == null || text.isBlank();
    }

    private static URI parse(String text) {
        try {
            return text == null ? null : new URI(text);
        } catch (java.net.URISyntaxException e) {
            return null;
        }
    }
}
