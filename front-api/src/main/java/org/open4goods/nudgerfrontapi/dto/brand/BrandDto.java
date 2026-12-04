package org.open4goods.nudgerfrontapi.dto.brand;

import java.util.List;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A brand page: the brand and, for each vertical where it has rated products, its manufacturer, group and score.
 */
@Schema(description = "Brand with its manufacturer, group and score in each category where it has rated products")
public record BrandDto(
        @Schema(description = "Stable slug derived from the canonical brand name of the referential",
                example = "continental-edison")
        String slug,

        @Schema(description = "Canonical brand name", example = "CONTINENTAL EDISON")
        String name,

        @ArraySchema(arraySchema = @Schema(description = "Categories where the brand has rated products, "
                + "in the order of the categories"), schema = @Schema(implementation = BrandVerticalDto.class))
        List<BrandVerticalDto> verticals) {
}
