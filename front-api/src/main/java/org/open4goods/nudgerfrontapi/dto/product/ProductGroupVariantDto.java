package org.open4goods.nudgerfrontapi.dto.product;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One variant head of a product group.
 */
@Schema(description = "One variant of a product group: a colour of the line, its head page when several pages sell it")
public record ProductGroupVariantDto(
        @Schema(description = "GTIN of the page of the variant", example = "8806095852393")
        String gtin,
        @Schema(description = "Canonical path of the page of the variant in the edition",
                example = "/smartphones/8806095852393-samsung-galaxy-s25")
        String fullSlug,
        @Schema(description = "COLOR value of the variant as indexed, a code and not a text to show, absent when "
                + "unknown", example = "BLUE", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String color,
        @Schema(description = "Shade read in the offer titles, upper case, absent when unknown", example = "BLEU NUIT",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String shade,
        @Schema(description = "Whether it is the product of the page read, or the head of its exact duplicates")
        boolean current
) {
}
