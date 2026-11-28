package org.open4goods.mcpserver.dto;

import java.util.List;

import org.springframework.ai.mcp.annotation.McpToolParam;

/**
 * Structured arguments of the MCP tools, besides plain strings and numbers.
 */
public final class ToolInputs {

    private ToolInputs() {
    }

    /**
     * One technical filter of {@code search_products}: a key from {@code list_category_filters}, with min and/or
     * max for a numeric filter, values for a keyword filter.
     *
     * @param key    filter key, as returned by {@code list_category_filters}
     * @param min    inclusive lower bound of a numeric filter
     * @param max    inclusive upper bound of a numeric filter
     * @param values accepted values of a keyword filter (any of them)
     */
    public record ProductFilter(
            @McpToolParam(description = "Clé du filtre, renvoyée par list_category_filters (par exemple WIDTH).")
            String key,
            @McpToolParam(description = "Borne basse incluse, pour un filtre numeric.", required = false)
            Double min,
            @McpToolParam(description = "Borne haute incluse, pour un filtre numeric.", required = false)
            Double max,
            @McpToolParam(description = "Valeurs acceptées (l'une ou l'autre), pour un filtre keyword.", required = false)
            List<String> values) {
    }

    /**
     * Criteria of {@code search_products}. Every field is optional; {@code query} or {@code categoryId} is needed.
     *
     * @param query           free text
     * @param categoryId      covered category identifier
     * @param subcategoryId   sub-category of {@code categoryId}, whose fixed filters are applied
     * @param maxPrice        maximum price in euros
     * @param condition       {@code neuf} or {@code occasion}
     * @param sortBy          {@code impact} (default) or {@code prix}
     * @param limit           number of products
     * @param minImpactScore  minimum ImpactScore out of 20
     * @param filters         technical filters of {@code list_category_filters}
     * @param activeOffersOnly only products with an active offer, default true
     * @param includeLinks    whether offers carry their {@code /contrib/} link, default true
     */
    public record SearchQuery(String query, String categoryId, String subcategoryId, Double maxPrice, String condition,
            String sortBy, Integer limit, Double minImpactScore, List<ProductFilter> filters, Boolean activeOffersOnly,
            Boolean includeLinks) {
    }
}
