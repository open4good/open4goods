package org.open4goods.services.brandsites.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.Extraction;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.FieldSpec;
import org.open4goods.services.brandsites.config.yml.BrandSiteDefinition.RowsSpec;
import org.open4goods.services.brandsites.model.PageRow;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads a product page with the generic modes of the YAML (ADR 0028, section 2): a property of the schema.org
 * {@code Product} node of the JSON-LD, a table row, or a CSS selector. It reads the table rows only: no name, no
 * description, no price.
 */
public class PageExtractor {

    private static final String PRODUCT_TYPE = "Product";

    private final JsonMapper mapper = JsonMapper.builder().build();

    /**
     * @param site the site of the page
     * @param html the page
     * @param url the final address of the page
     * @return the values read
     */
    public ExtractedPage extract(BrandSite site, String html, String url) {
        Document document = Jsoup.parse(html, url);
        Extraction extraction = site.definition().extraction();
        List<PageRow> rows = rows(document, extraction.rows());
        Optional<JsonNode> product = product(document);
        String gtin = text(document, product, rows, extraction.gtin());
        String reference = text(document, product, rows, extraction.reference());
        String category = site.categoryFromUrl() ? null : text(document, product, rows, site.definition().category());
        List<String> images = extraction.images() == null ? List.of() : images(document, product, extraction.images());
        return new ExtractedPage(gtin, reference, category, rows, images);
    }

    private static List<PageRow> rows(Document document, RowsSpec spec) {
        List<PageRow> rows = new ArrayList<>();
        for (Element row : document.select(spec.row())) {
            if (spec.ignore() != null && !spec.ignore().isBlank()) {
                row.select(spec.ignore()).remove();
            }
            Element label = row.selectFirst(spec.label());
            Element value = row.selectFirst(spec.value());
            if (label == null || value == null) {
                continue;
            }
            String labelText = BrandSiteText.collapse(label.text());
            String valueText = BrandSiteText.collapse(value.text());
            while (labelText.endsWith(":")) {
                labelText = labelText.substring(0, labelText.length() - 1).strip();
            }
            if (!labelText.isEmpty() && !valueText.isEmpty() && labelText.length() <= BrandSiteText.MAX_TEXT_LENGTH
                    && valueText.length() <= BrandSiteText.MAX_TEXT_LENGTH) {
                rows.add(new PageRow(labelText, valueText));
            }
        }
        return rows;
    }

    private static String text(Document document, Optional<JsonNode> product, List<PageRow> rows, FieldSpec spec) {
        if (spec == null) {
            return null;
        }
        if (spec.row() != null) {
            String key = BrandSiteText.labelKey(spec.row());
            return rows.stream().filter(row -> BrandSiteText.labelKey(row.label()).equals(key)).map(PageRow::value)
                    .findFirst().orElse(null);
        }
        if (spec.selector() != null) {
            Element element = document.selectFirst(spec.selector());
            if (element == null) {
                return null;
            }
            String value = spec.attribute() == null ? element.text() : element.attr(spec.attribute());
            return value.isBlank() ? null : BrandSiteText.collapse(value);
        }
        return product.map(node -> node.get(spec.jsonLd())).map(PageExtractor::scalar).orElse(null);
    }

    private static List<String> images(Document document, Optional<JsonNode> product, FieldSpec spec) {
        Set<String> images = new LinkedHashSet<>();
        if (spec.selector() != null) {
            for (Element element : document.select(spec.selector())) {
                String url = spec.attribute() == null ? element.absUrl("src") : element.absUrl(spec.attribute());
                if (!url.isBlank()) {
                    images.add(url);
                }
            }
        } else if (spec.jsonLd() != null) {
            JsonNode node = product.map(p -> p.get(spec.jsonLd())).orElse(null);
            if (node != null) {
                for (JsonNode item : node.isArray() ? node.values() : List.of(node)) {
                    JsonNode url = item.isObject() ? (item.has("contentUrl") ? item.get("contentUrl") : item.get("url")) : item;
                    String value = scalar(url);
                    if (value != null && value.startsWith("http")) {
                        images.add(value);
                    }
                }
            }
        }
        return List.copyOf(images);
    }

    /** First schema.org Product node of the JSON-LD scripts: top level, in an array, or in {@code @graph}. */
    private Optional<JsonNode> product(Document document) {
        for (Element script : document.select("script[type=application/ld+json]")) {
            try {
                Optional<JsonNode> product = findProduct(mapper.readTree(script.data()));
                if (product.isPresent()) {
                    return product;
                }
            } catch (JacksonException e) {
                // A broken JSON-LD script is skipped: the page may hold another one.
            }
        }
        return Optional.empty();
    }

    private static Optional<JsonNode> findProduct(JsonNode node) {
        if (node == null) {
            return Optional.empty();
        }
        if (node.isArray()) {
            for (JsonNode item : node.values()) {
                Optional<JsonNode> product = findProduct(item);
                if (product.isPresent()) {
                    return product;
                }
            }
            return Optional.empty();
        }
        if (!node.isObject()) {
            return Optional.empty();
        }
        JsonNode type = node.get("@type");
        boolean isProduct = type != null && (PRODUCT_TYPE.equals(scalar(type))
                || type.isArray() && type.values().stream().anyMatch(t -> PRODUCT_TYPE.equals(scalar(t))));
        return isProduct ? Optional.of(node) : findProduct(node.get("@graph"));
    }

    private static String scalar(JsonNode node) {
        if (node == null || !(node.isString() || node.isNumber())) {
            return null;
        }
        String value = BrandSiteText.collapse(node.asString());
        return value.isEmpty() ? null : value;
    }
}
