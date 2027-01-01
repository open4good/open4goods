package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The variants of the model of a product page, for its swatches and its price grid (ADR 0031, § 5, GOU-5764).
 */
@Schema(description = "The variants of the model of the page: every page of the same brand and commercial name, by "
        + "capacity then colour, for the swatches and the price grid")
public record ProductVariantsDto(
        @Schema(description = "Variants of the model", example = "18")
        int count,
        @Schema(description = "Whether the model has too many variants for the grid, which then shows one price per "
                + "capacity. The list then holds the first variants only: its lowest price may not be that of the "
                + "capacity.", example = "false")
        boolean linesOnly,
        @Schema(description = "Capacities of the model, by storage then memory")
        List<ProductVariantLineDto> lines
) {
}
