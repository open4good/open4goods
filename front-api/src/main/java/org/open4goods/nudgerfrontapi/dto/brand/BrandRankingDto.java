package org.open4goods.nudgerfrontapi.dto.brand;

import java.util.List;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Ranking of the brands of a vertical: the brands holding a score, by rank.
 *
 * @param verticalId        vertical identifier
 * @param verticalName      localised name of the vertical
 * @param verticalHomeUrl   localised path segment of the vertical's category page
 * @param ratedProductCount number of rated products of the vertical
 * @param verticalAverage   mean ImpactScore of every rated product of the vertical
 * @param minRatedProducts  number of rated products a brand needs to hold a score
 * @param brands            brands holding a score, by rank then name
 */
@Schema(description = "Ranking of the brands of a category by mean ImpactScore of their rated products")
public record BrandRankingDto(
        @Schema(description = "Vertical identifier", example = "tv")
        String verticalId,

        @Schema(description = "Localised name of the category", example = "Téléviseurs", nullable = true)
        String verticalName,

        @Schema(description = "Localised path segment of the category page", example = "televiseurs", nullable = true)
        String verticalHomeUrl,

        @Schema(description = "Number of rated products of the category", example = "4349", minimum = "0")
        long ratedProductCount,

        @Schema(description = "Mean ImpactScore of every rated product of the category, brands below the threshold "
                + "included, rounded to two decimals; null without rated product", example = "11.02", nullable = true)
        Double verticalAverage,

        @Schema(description = "Number of rated products a brand needs to hold a score", example = "5")
        int minRatedProducts,

        @ArraySchema(arraySchema = @Schema(description = "Brands holding a score, by rank then name; the length is "
                + "the number of ranked brands"), schema = @Schema(implementation = BrandRankingEntryDto.class))
        List<BrandRankingEntryDto> brands) {
}
