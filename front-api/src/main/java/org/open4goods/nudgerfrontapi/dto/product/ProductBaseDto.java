package org.open4goods.nudgerfrontapi.dto.product;

import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Basic product metadata facet aggregating immutable identifiers and lifecycle
 * timestamps.
 */
public record ProductBaseDto(
        @Schema(description = "Product GTIN as stored in the catalogue", example = "7612345678901")
        long gtin,
        @Schema(description = "Creation timestamp expressed in epoch milliseconds", example = "1693000000000")
        long creationDate,
        @Schema(description = "Last modification timestamp expressed in epoch milliseconds", example = "1693590000000")
        long lastChange,
        @Schema(description = "Associated vertical identifier", example = "electronics")
        String vertical,
        @Schema(description = "External identifiers assigned to the product")
        ProductExternalIdsDto externalIds,
        @Schema(description = "Google taxonomy identifier", example = "123")
        Integer googleTaxonomyId,
        @Schema(description = "Whether the product is excluded from vertical representation")
        boolean excluded,
        @Schema(description = "Reasons explaining why the product is excluded")
        Set<String> excludedCauses,
        @Schema(description = "Information inferred from the GTIN itself")
        ProductGtinInfoDto gtinInfo,
        @Schema(description = "Absolute URL of the preferred cover image when available", example = "https://cdn.example.org/covers/123.jpg", nullable = true)
        String coverImagePath,
        @Schema(description = "Best human readable name derived from brand/model or offer data", example = "Fairphone 4")
        String bestName,
        @Schema(description = "Value of the ECOSCORE when available", example = "15.5", nullable = true)
        Double ecoscoreValue,
        @Schema(description = "Whether the product page may be indexed by search engines: the product has a fresh offer or an ImpactScore of the vertical's current methodology, the rule of the product sitemap. Otherwise the page is served noindex, follow.",
                example = "true")
        boolean indexable,
        @Schema(description = "Absolute URLs of this page in the editions where it exists and is indexable, by edition "
                + "tag, this page included (hreflang). Absent when no other edition has it.",
                example = "{\"fr-FR\": \"https://site.example/televiseurs/tv-55\", \"de-AT\": \"https://site.example.at/fernseher/tv-55\"}",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_EMPTY)
        Map<String, String> alternates,
        @Schema(description = "Pages of the same product under several GTINs and their master page, when the vertical "
                + "enables the canonical to the master page. A page that is not the master points its rel=canonical "
                + "to masterFullSlug and is not noindex, whatever indexable says. Absent otherwise, so that a "
                + "vertical without masterCanonical serves the same page as before. In a category whose variants go to "
                + "Google, also present on a page joined as the same product as another colour page and that is not "
                + "its head: master false, the head as master page.", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ProductDuplicateGroupDto duplicateGroup,
        @Schema(description = "Another page of the same brand and base model that the last batch left separate from this "
                + "one. Present on the page of a product only, with joinedOffers, in a category that enables it, when "
                + "there is one. Absent otherwise.", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ProductNearModelDto nearModel,
        @Schema(description = "The product group of the line of the page, for the ProductGroup of its JSON-LD. Present "
                + "on the page of a product only, with joinedOffers, in a category whose variants go to Google, on a "
                + "page whose model and capacity are proven, when its line has two variant heads at least. Absent "
                + "otherwise.", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ProductGroupDto productGroup,
        @Schema(description = "The variants of the model of the page, for its swatches and its price grid. Present on "
                + "the page of a product only, with joinedOffers, in a category whose variants are on, on a page whose "
                + "model and capacity are proven, when its model has another variant. Absent otherwise.",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ProductVariantsDto variants
) {
}
