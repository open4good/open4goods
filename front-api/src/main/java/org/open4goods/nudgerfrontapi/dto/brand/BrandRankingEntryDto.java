package org.open4goods.nudgerfrontapi.dto.brand;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A ranked brand of a vertical.
 *
 * @param slug         stable slug of the brand
 * @param name         canonical brand name
 * @param average      mean ImpactScore of the brand's rated products, rounded to two decimals
 * @param productCount number of rated products of the brand in the vertical
 * @param rank         rank of the brand (1 is the best), shared by equal means
 */
@Schema(description = "Brand of the ranking of a category")
public record BrandRankingEntryDto(
        @Schema(description = "Stable slug of the brand", example = "samsung")
        String slug,

        @Schema(description = "Canonical brand name", example = "SAMSUNG")
        String name,

        @Schema(description = "Mean ImpactScore of the brand's rated products, on the ImpactScore scale (0 to 20), "
                + "rounded to two decimals", example = "12.34", minimum = "0", maximum = "20")
        double average,

        @Schema(description = "Number of rated products of the brand in the category", example = "42", minimum = "1")
        long productCount,

        @Schema(description = "Rank of the brand (1 is the best); equal means share the rank and the next one is "
                + "skipped (1, 2, 2, 4)", example = "3", minimum = "1")
        int rank) {
}
