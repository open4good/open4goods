package org.open4goods.nudgerfrontapi.dto.category;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * First places of a vertical reserved to the products whose criteria are filled in enough (GOU-5744).
 */
public record ImpactScoreReservedPlacesDto(
        @Schema(description = "Number of reserved places. Products tied with the last one share it.", example = "10",
                minimum = "1")
        int places,
        @Schema(description = "Share of the matrix weight the criteria filled in must reach to hold one, compared with the exact share of the product.",
                example = "0.8", minimum = "0", maximum = "1")
        double minRealWeightCoverage
) {
}
