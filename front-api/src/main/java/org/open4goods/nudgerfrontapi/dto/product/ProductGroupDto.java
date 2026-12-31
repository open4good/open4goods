package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The Google product group of a smartphone line (ADR 0031, § 6, GOU-5765).
 */
@Schema(description = "The product group of the line of the page, for the ProductGroup of its JSON-LD: the pages of "
        + "one model and capacity, which differ by colour. Every page of the line carries the same group.")
public record ProductGroupDto(
        @Schema(description = "productGroupID: a stable hash of the line, 50 characters at most",
                example = "0dbab23384c209b2bbf20af98a95d23c")
        String id,
        @Schema(description = "Commercial name of the model, as a title writes it, without brand nor capacity: that "
                + "of the line head, the same on every page of the line",
                example = "Galaxy S25")
        String name,
        @Schema(description = "Storage of the line, in the unit of the vertical", example = "128", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Double storage,
        @Schema(description = "Memory of the line, in the unit of the vertical, absent when unknown", example = "12",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Double memory,
        @Schema(description = "The variant heads of the line, the page read included, two at least")
        List<ProductGroupVariantDto> variants
) {
}
