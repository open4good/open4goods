package org.open4goods.nudgerfrontapi.dto.product;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * What one criterion gives to the ImpactScore of a product in methodology version 3 (GOU-5825, design
 * {@code docs/impactscore/v3-design.md}, section 7): read from the breakdown of the stored score, never computed again.
 */
@Schema(description = "What one criterion gives to the ImpactScore of the product, in methodology version 3. The "
        + "points of the criteria add up to the score. A field that does not apply is absent")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductImpactScoreCriterionDto(
        @Schema(description = "Criterion of the matrix", example = "WARRANTY")
        String criterion,
        @Schema(description = "known: the product has a value. unknown: it has none, and the criterion counts at the "
                + "low value of the category (relativeValue). notApplicable: the criterion does not concern this kind "
                + "of product and counts for nothing, neither in the score nor in the weights",
                example = "unknown", allowableValues = {"known", "unknown", "notApplicable"})
        String status,
        @Schema(description = "brand for a brand criterion, listed only when the brand has a value. Absent for a "
                + "criterion of the product", example = "brand", allowableValues = {"brand"}, nullable = true)
        String type,
        @Schema(description = "Value of the product, in the unit of the criterion; for a class, the number its class is "
                + "worth in the grading table; for a criterion read in a value table, the number of the table. Only "
                + "when known", example = "2", nullable = true)
        Double value,
        @Schema(description = "Class of the product, for a criterion rated by class. Only when known, and never for a "
                + "criterion read in a value table (valueLabel)", example = "B", nullable = true)
        String grade,
        @Schema(description = "For a criterion read in a value table, the value the table read for the product (its "
                + "refrigerant, its display technology): its label in the language of the edition, its code when it has "
                + "none, as in the grades of the category. Absent without value table, and unless known",
                example = "R32", nullable = true)
        String valueLabel,
        @Schema(description = "Note counted for the criterion, from 0 to 5, 5 for the best: the note of the value when "
                + "known, the low value of the category when unknown. Absent when notApplicable", example = "2.0",
                minimum = "0", maximum = "5", nullable = true)
        Double relativeValue,
        @Schema(description = "Weight of the criterion in the category's active matrix, between 0 and 1",
                example = "0.1136", minimum = "0", maximum = "1")
        double weight,
        @Schema(description = "Points the criterion gives to the score, out of 20: 4 x weight x relativeValue over the "
                + "weights of the criteria that count for this product. Not rounded. Absent when notApplicable",
                example = "0.91", minimum = "0", maximum = "20", nullable = true)
        Double points,
        @Schema(description = "Points the criterion would give with the best value. Absent when notApplicable",
                example = "2.27", minimum = "0", maximum = "20", nullable = true)
        Double maxPoints
) {
}
