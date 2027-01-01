package org.open4goods.services.brandsites.config.yml;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * One brand YAML file, {@code brand-sites/<brand>.yml} (ADR 0028, section 2). A brand can have more than one
 * site: each site is one entry of {@link #sites()}. Adding a brand needs no Java code.
 *
 * @param brand brand identifier, the name of the file
 * @param sites the sites of the brand, read in this order
 */
public record BrandSiteDefinition(String brand, List<Site> sites) {

    /**
     * One site of the brand.
     *
     * @param id short site identifier, for the logs and the report
     * @param hosts the origins (scheme, host and port) the reader may contact, redirects included
     * @param imageHosts the origins the images of the pages may be downloaded from, redirects included; none, the
     *        default, downloads no image of the site
     * @param sitemaps the sitemap addresses, on a declared host
     * @param productUrl regular expression of a product page address, with a named group {@code ref}
     * @param delayMs minimum delay between two requests to one host, at least 1000 ms
     * @param category where the category of a page comes from
     * @param categories the categories kept and their vertical; the other categories are out of scope
     * @param extraction where the GTIN, the reference, the images and the table rows are on a page
     * @param controlPageMarkers texts of a control page (captcha, bot check), checked when a page has no GTIN
     * @param labels the labels admitted for the projection
     * @param ranges plausible range of a numeric key, in the unit of the catalog, for the keys that the vertical
     *        does not bound (ADR 0028, section 6); a value outside is not projected
     */
    public record Site(String id, List<String> hosts, @JsonProperty("image-hosts") List<String> imageHosts,
            List<String> sitemaps,
            @JsonProperty("product-url") String productUrl,
            @JsonProperty("delay-ms") Long delayMs,
            FieldSpec category,
            List<CategoryRule> categories,
            Extraction extraction,
            @JsonProperty("control-page-markers") List<String> controlPageMarkers,
            List<LabelRule> labels,
            Map<String, ValueRange> ranges) {
    }

    /**
     * A plausible range, bounds included.
     *
     * @param min lowest value admitted
     * @param max highest value admitted
     */
    public record ValueRange(Double min, Double max) {

        /**
         * @param value a value in the unit of the catalog
         * @return {@code true} when the value is inside the range
         */
        public boolean contains(double value) {
            return value >= min && value <= max;
        }
    }

    /**
     * A category kept.
     *
     * @param match a path prefix of the page address when the category comes from the address, else the exact
     *        category text of the page (case and spaces ignored)
     * @param vertical the Nudger vertical of the category
     */
    public record CategoryRule(String match, String vertical) {
    }

    /**
     * The reading marks of a page.
     *
     * @param gtin where the GTIN is
     * @param reference where the reference is
     * @param images where the image addresses are
     * @param rows where the table rows are
     */
    public record Extraction(FieldSpec gtin, FieldSpec reference, FieldSpec images, RowsSpec rows) {
    }

    /**
     * Where one value is on a page. Exactly one source is set. A generic mode, never a brand class.
     *
     * @param jsonLd a property of the first schema.org {@code Product} node of the JSON-LD scripts
     * @param row the label of a table row
     * @param selector a CSS selector; the text of the element, or its {@link #attribute()}
     * @param attribute the attribute read with {@link #selector()}
     * @param url {@code true} to read the value from the page address (category only)
     */
    public record FieldSpec(@JsonProperty("json-ld") String jsonLd, String row, String selector, String attribute,
            Boolean url) {
    }

    /**
     * The table rows of a page.
     *
     * @param row CSS selector of one row
     * @param label CSS selector of the label, inside the row
     * @param value CSS selector of the value, inside the row
     * @param ignore CSS selector of the elements removed before the texts are read (footnotes, tooltips)
     */
    public record RowsSpec(String row, String label, String value, String ignore) {
    }

    /**
     * A label admitted for the projection. Exactly one of {@link #key()} and {@link #name()} is set. A label that
     * is not listed is stored but never projected.
     *
     * @param label the label of the page (case, spaces and the final colon ignored)
     * @param key a catalog attribute key ({@code verticals/src/main/resources/attributes/<KEY>.yml})
     * @param name a display name, for a value without a catalog key
     */
    public record LabelRule(String label, String key, String name) {
    }
}
