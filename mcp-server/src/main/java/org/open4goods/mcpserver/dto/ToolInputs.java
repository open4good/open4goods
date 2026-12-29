package org.open4goods.mcpserver.dto;

import java.util.List;

import org.springframework.ai.mcp.annotation.McpToolParam;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Structured arguments of the MCP tools, besides plain strings and numbers.
 *
 * <p>The Spring AI schema generator (2.0.2) reads the swagger {@link Schema} and {@link ArraySchema} annotations
 * (shipped with {@code spring-ai-mcp-annotations}) on record components, so their bounds reach the
 * {@code inputSchema} and the SDK enforces them. It ignores them on the parameters of a tool method: the bounds of
 * those are checked by the services only ({@code InputLimits}).</p>
 */
public final class ToolInputs {

    private ToolInputs() {
    }

    /**
     * One technical filter of {@code search_products}: a key from {@code list_category_filters}, with min and/or
     * max for a numeric filter, values for a keyword filter. The schema bounds equal {@code InputLimits} and
     * {@code CategoryFilterService.MAX_VALUES} ({@code McpServerApplicationTest} checks them).
     *
     * @param key    filter key, as returned by {@code list_category_filters}
     * @param min    inclusive lower bound of a numeric filter
     * @param max    inclusive upper bound of a numeric filter
     * @param values accepted values of a keyword filter (any of them)
     */
    public record ProductFilter(
            @Schema(maxLength = 64)
            @McpToolParam(description = "Clé du filtre, renvoyée par list_category_filters (par exemple "
                    + "WIDTH).\n"
                    + "Filter key from list_category_filters (for example WIDTH).")
            String key,
            @McpToolParam(description = "Borne basse incluse, pour un filtre numeric.\n"
                    + "Inclusive lower bound, for a numeric filter.", required = false)
            Double min,
            @McpToolParam(description = "Borne haute incluse, pour un filtre numeric.\n"
                    + "Inclusive upper bound, for a numeric filter.", required = false)
            Double max,
            @ArraySchema(maxItems = 25, schema = @Schema(maxLength = 100))
            @McpToolParam(description = "Valeurs acceptées (l'une ou l'autre), pour un filtre keyword.\n"
                    + "Accepted values (any of them), for a keyword filter.", required = false)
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
