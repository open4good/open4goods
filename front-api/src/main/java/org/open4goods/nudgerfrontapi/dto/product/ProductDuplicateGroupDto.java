package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Group of the pages of the same product under several GTINs, with its master page (SEO lot I.7, GOU-2733).
 */
@Schema(description = "Pages of the same product under several GTINs (same brand and base model). The master page "
        + "keeps its own canonical and lists the other GTINs; every other page of the group points its rel=canonical "
        + "to the master page, stays served and is never noindex. Absent when the product is alone, when its group "
        + "has no indexable page or when the vertical does not enable masterCanonical. Also the exact duplicates of a "
        + "smartphone line, in a category whose variants go to Google: the variant head is the master page, when it "
        + "is indexable in the edition; otherwise the page keeps its own canonical.")
public record ProductDuplicateGroupDto(
        @Schema(description = "Whether this page is the master page of its group", example = "false")
        boolean master,
        @Schema(description = "GTIN of the master page", example = "8806094000000")
        String masterGtin,
        @Schema(description = "Canonical path of the master page, built like fullSlug: the rel=canonical of the "
                + "other pages of the group", example = "/lave-linges/8806094000000-lave-linge-samsung-ww90t")
        String masterFullSlug,
        @Schema(description = "GTINs of the other pages of the group, by increasing value. In an answer that may hold "
                + "a nearModel, only those proven to be the same product",
                example = "[\"3666749000000\"]")
        List<String> alternativeGtins
) {
}
