package org.open4goods.nudgerfrontapi.dto.product;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Brand part of a product's ImpactScore (GOU-4437): one brand criterion of the vertical's active matrix, its value
 * and source, or the state "no value, weight carried over to the product's criteria". The value is a brand datum,
 * not a product datum, read from the stored score: never derived from the ImpactScore (study GOU-3874, section 7).
 */
public record ProductImpactScoreBrandCriterionDto(
        @Schema(description = "Brand criterion of the matrix", example = "BRAND_RELIABILITY")
        String criterion,
        @Schema(description = "VALUED when the product holds a value for this criterion; NO_VALUE otherwise: the weight of the criterion is carried over to the product's criteria, nothing is imputed",
                example = "VALUED", allowableValues = {"VALUED", "NO_VALUE"})
        String status,
        @Schema(description = "Value as published by the source: for BRAND_RELIABILITY, the reliability note of the brand for its barometer family, 0 to 200; null when NO_VALUE",
                example = "162", minimum = "0", nullable = true)
        Double value,
        @Schema(description = "Value normalised on 0-20, as it enters the ImpactScore; null when NO_VALUE", example = "16.2",
                minimum = "0", maximum = "20", nullable = true)
        Double valueOn20,
        @Schema(description = "Barometer family of the product the value belongs to; null when NO_VALUE", example = "lave-linge hublot",
                nullable = true)
        String family,
        @Schema(description = "Edition of the source; null when NO_VALUE", example = "2026", nullable = true)
        String edition,
        @Schema(description = "Publication date of the edition, ISO date; null when NO_VALUE or unknown", example = "2026-11-20",
                nullable = true)
        String publishedAt,
        @Schema(description = "Link to the source; null when NO_VALUE or unknown", format = "uri",
                example = "https://www.fnacdarty.com/barometre-sav", nullable = true)
        String url,
        @Schema(description = "Weight of the criterion in the vertical's active matrix, between 0 and 1", example = "0.05",
                minimum = "0", maximum = "1")
        double weight,
        @Schema(description = "Share of this product's ImpactScore the value carries, between 0 and 1: the weight over the weight of the product's real criteria plus the brand criteria it has a value for. In methodology version 3, the weight over the weights counted in the score (the unknown criteria count, at their low value): the maxPoints of the criterion over 20. Null when NO_VALUE, when the product is not rated, and when its score was computed with another matrix revision or, in version 3, has no detail",
                example = "0.06", minimum = "0", maximum = "1", nullable = true)
        Double effectiveWeight
) {
}
