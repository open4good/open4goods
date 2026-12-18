package org.open4goods.nudgerfrontapi.dto.brand;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A manufacturing site of the company behind a brand in a category (its manufacturer, otherwise its group), with its
 * licensed sources. Display only: it never enters the ImpactScore nor the brand score, and it carries no coordinates.
 */
@Schema(description = "Manufacturing site of the manufacturer (otherwise of its group) of the brand in the category, "
        + "with its licensed sources. Information only: it never enters the ImpactScore nor the brand score.")
public record BrandManufacturingSiteDto(
        @Schema(description = "Country of the site, ISO 3166-1 alpha-2", example = "DE", pattern = "^[A-Z]{2}$")
        String country,

        @Schema(description = "City of the site; null when only the country is known (always null for "
                + "merchant_declared_country)", example = "Dillingen an der Donau", nullable = true)
        String city,

        @Schema(description = "Nature of the site", example = "factory",
                allowableValues = { "factory", "assembly", "hq", "unknown" })
        String type,

        @Schema(description = "How the site is tied to the category: factory of the group for this category, or "
                + "only the country declared by the merchant", example = "group_factory",
                allowableValues = { "group_factory", "merchant_declared_country" })
        String confidence,

        @Schema(description = "Company operating the site when it differs from the manufacturer; null when not "
                + "stated (always null for merchant_declared_country)", example = "BSH Hausgeräte GmbH",
                nullable = true)
        String operator,

        @Schema(description = "Licensed sources of the site, at least one")
        List<BrandSourceDto> sources) {
}
