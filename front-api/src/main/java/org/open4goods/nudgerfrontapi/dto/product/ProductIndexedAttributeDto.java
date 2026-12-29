package org.open4goods.nudgerfrontapi.dto.product;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Indexed attribute representation used by the frontend.
 */
public record ProductIndexedAttributeDto(
        @Schema(description = "Attribute name", example = "color")
        String name,
        @Schema(description = "Attribute value", example = "black")
        String value,
        @Schema(description = "Numeric interpretation when available", nullable = true, example = "12.5")
        Double numericValue,
        @Schema(description = "Sourcing metadata attached to the indexed attribute")
        ProductAttributeSourceDto sourcing,
        @Schema(description = "Source, date and confidence of the value; null on a document aggregated before it",
                nullable = true)
        ProductValueProvenanceDto provenance,
        @Schema(description = "True when the confidence of the value is LOW, or below the scoreMinConfidence of the "
                + "attribute in the matrix: the value is shown as not verified. False when the confidence is unknown. Always set by the product "
                + "mapping; boxed so that a payload written before this field still reads back.")
        Boolean unverified,
        @Schema(description = "Label of the value code in the language of the edition, from the values block of "
                + "attributes/<KEY>.yml (ADR 0025, section 10). Absent when the code has no label in that language: "
                + "no fallback to another language, the value stays the code.", nullable = true, example = "Pose libre")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String label,
        @Schema(description = "GTIN of the other page of the same product the value comes from, in twinAttributes only. Absent for a value of the page itself",
                nullable = true, example = "7676716858490")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String twinGtin
) {
}
