package org.open4goods.nudgerfrontapi.dto.brand;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Brand score of a brand in a vertical: the mean ImpactScore of its rated products and its rank among the brands of
 * the vertical holding a score.
 */
@Schema(description = "Brand score in a category: mean ImpactScore of the brand's rated products and its rank. "
        + "Only given from the minimum number of rated products.")
public record BrandVerticalScoreDto(
        @Schema(description = "Mean ImpactScore of the brand's rated products, on the ImpactScore scale (0 to 20), "
                + "rounded to two decimals", example = "12.34", minimum = "0", maximum = "20")
        double average,

        @Schema(description = "Number of rated products of the brand in the category", example = "42", minimum = "0")
        long productCount,

        @Schema(description = "Rank of the brand among the brands of the category holding a score (1 is the best); "
                + "equal means share the rank and the next one is skipped (1, 2, 2, 4)", example = "3", minimum = "1")
        int rank,

        @Schema(description = "Number of brands of the category holding a score", example = "17", minimum = "1")
        int rankedBrandCount) {
}
