package org.open4goods.nudgerfrontapi.dto.category;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Brand part of a vertical's ImpactScore (GOU-4438): one active brand criterion, its weight and the source edition the
 * api batch reads in that vertical. A brand datum, out of the coverage: never derived from the ImpactScore.
 */
@Schema(description = "Active brand criterion of the category: its weight and its source. A brand datum, out of the "
        + "coverage: it never makes a product rated, and a product without value carries its weight over to its own "
        + "criteria")
public record ImpactScoreBrandSourceDto(
        @Schema(description = "Brand criterion of the matrix", example = "BRAND_RELIABILITY")
        String criterion,
        @Schema(description = "Source of the values: FNAC_DARTY_SERVICE_BAROMETER, the reliability note (0 to 200) of the "
                + "Fnac Darty Baromètre SAV for the brand and the barometer family of the product",
                example = "FNAC_DARTY_SERVICE_BAROMETER", allowableValues = {"FNAC_DARTY_SERVICE_BAROMETER"})
        String source,
        @Schema(description = "Edition in force (the last published, at most 24 months old) when one of its families "
                + "covers the category; null otherwise, and then no product of the category has a value",
                example = "2026", nullable = true)
        String edition,
        @Schema(description = "Publication date of the edition, ISO date; null when edition is null or the date is unknown",
                example = "2026-11-20", nullable = true)
        String publishedAt,
        @Schema(description = "Link to the edition; null when edition is null or the link is unknown", format = "uri",
                example = "https://www.fnacdarty.com/barometre-sav", nullable = true)
        String url,
        @Schema(description = "Weight of the criterion in the category's active matrix, between 0 and 1", example = "0.05",
                minimum = "0", maximum = "1")
        double weight
) {
}
