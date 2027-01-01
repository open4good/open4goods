package org.open4goods.nudgerfrontapi.dto.product;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What separates a page from the one of {@link ProductNearModelDto}, ready to display (GOU-5753).
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
@Schema(description = "What separates two pages of the same brand and base model. An absent field is unknown or does not "
        + "apply to the kind.")
public record ProductNearModelDifferenceDto(
        @Schema(description = "Origin of the difference. MEASURE: read in the merchant titles. LABEL: value of the energy "
                + "label. TITLE: at least one of the pages sells the appliance with another one, without telling which. "
                + "CORRECTION: checked by the Nudger team.",
                example = "MEASURE", allowableValues = {"MEASURE", "LABEL", "TITLE", "CORRECTION"})
        String kind,
        @Schema(description = "MEASURE: INCHES, LITRES, KILOGRAMS, PLACE_SETTINGS, or COLOR when the pages differ by their "
                + "colour only. LABEL: attribute key. TITLE: BUNDLE. CORRECTION: SEPARATE.", example = "KILOGRAMS")
        String key,
        @Schema(description = "Name of the measure or of the attribute in the language of the edition. Always set for "
                + "MEASURE and LABEL, absent otherwise", nullable = true, example = "Capacité")
        String name,
        @Schema(description = "Value of this page, without its unit; a number is in the format of the edition. For TITLE, "
                + "a merchant title of this page. Set together with otherValue: always for MEASURE and LABEL, never for "
                + "CORRECTION", nullable = true, example = "9")
        String value,
        @Schema(description = "Value of the other page, like value", nullable = true, example = "8")
        String otherValue,
        @Schema(description = "Unit of both values, absent when they have none", nullable = true, example = "kg")
        String unit
) {
}
