package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreGradeDto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One criterion of the calculation file of a product (GOU-5825): what the product holds, the scale that turns it into
 * a note, and the points it gives. Everything needed to compute the points again is in the entry.
 */
@Schema(description = "One criterion of the calculation file: the value of the product, the scale that turns it into a "
        + "note from 0 to 5, its weight and its points. A field that does not apply is absent")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ImpactScoreCalculationCriterionDto(
        @Schema(description = "Criterion of the matrix", example = "WARRANTY")
        String criterion,
        @Schema(description = "Name of the criterion, in the language of the edition", example = "Garantie",
                nullable = true)
        String name,
        @Schema(description = "Unit of value, worstValue and bestValue, in the language of the edition",
                example = "an(s)", nullable = true)
        String unit,
        @Schema(description = "known, unknown (counted at lowValue) or notApplicable (not counted)", example = "known",
                allowableValues = {"known", "unknown", "notApplicable"})
        String status,
        @Schema(description = "brand for a brand criterion: its relativeValue comes from its own source, without "
                + "scale here", example = "brand", allowableValues = {"brand"}, nullable = true)
        String type,
        @Schema(description = "Value of the product, in the unit of the criterion; for a class, the number its class is "
                + "worth; for a criterion read in a value table, the number of the table. Only when known",
                example = "2", nullable = true)
        Double value,
        @Schema(description = "Class of the product, for a criterion rated by class. Only when known, and never for a "
                + "criterion read in a value table (valueLabel)", example = "B", nullable = true)
        String grade,
        @Schema(description = "For a criterion read in a value table, the value the table read for the product (its "
                + "refrigerant, its display technology): its label in the language of the edition, its code when it has "
                + "none, as in the grades of the category. Absent without value table, and unless known",
                example = "R32", nullable = true)
        String valueLabel,
        @Schema(description = "Note counted, from 0 to 5: the note of value on the scale when known, lowValue when "
                + "unknown. Absent when notApplicable", example = "2.0", minimum = "0", maximum = "5", nullable = true)
        Double relativeValue,
        @Schema(description = "Weight of the criterion, between 0 and 1", example = "0.1136", minimum = "0",
                maximum = "1")
        double weight,
        @Schema(description = "Points given to the score, out of 20. Absent when notApplicable", example = "0.91",
                nullable = true)
        Double points,
        @Schema(description = "Points the best value would give. Absent when notApplicable", example = "2.27",
                nullable = true)
        Double maxPoints,
        @Schema(description = "bounds or grades. Absent for a brand criterion and when notApplicable",
                example = "bounds", allowableValues = {"bounds", "grades"}, nullable = true)
        String scaleType,
        @Schema(description = "Value worth 0. Only with scaleType bounds", example = "0", nullable = true)
        Double worstValue,
        @Schema(description = "Value worth 5. Only with scaleType bounds", example = "5", nullable = true)
        Double bestValue,
        @Schema(description = "Number and note of each class, or of each value of a value table of codes, best "
                + "first: the note of the product is the one of the entry whose value is value. Only with scaleType "
                + "grades", nullable = true)
        List<ImpactScoreGradeDto> grades,
        @Schema(description = "Note counted when the value is unknown, from 0 to 5. Absent for a brand criterion and "
                + "when notApplicable", example = "2.0", nullable = true)
        Double lowValue
) {
}
