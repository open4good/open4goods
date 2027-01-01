package org.open4goods.nudgerfrontapi.dto.category;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One criterion of the ImpactScore of a category in methodology version 3 (GOU-5825): its weight and the reason of it,
 * and the frozen scale the scores are computed with, as {@code docs/impactscore/v3-design.md} defines it. The scale is
 * read from the engine, never from the {@code scoring} block of the attribute.
 */
@Schema(description = "A criterion of the category's ImpactScore in methodology version 3: its weight, why, and the "
        + "scale that turns a value into a note from 0 to 5. A field that does not apply is absent")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ImpactScoreCriterionConfigDto(
        @Schema(description = "Criterion of the matrix: the key of an attribute of attributesConfig, which gives its "
                + "name and its unit", example = "WARRANTY")
        String criterion,
        @Schema(description = "Weight of the criterion in the category's active matrix, between 0 and 1",
                example = "0.1136", minimum = "0", maximum = "1")
        double weight,
        @Schema(description = "brand for a brand criterion: counted when the brand has a value, left out of the score "
                + "otherwise, never at a low value, and without scale here (brandCriteria gives its source). Absent "
                + "for a criterion of the product", example = "brand", allowableValues = {"brand"}, nullable = true)
        String type,
        @Schema(description = "Why the criterion has this weight, in the language of the edition. Absent when nothing "
                + "is written in that language",
                example = "Le fabricant s'engage plus longtemps sur la tenue de l'appareil.", nullable = true)
        String reason,
        @Schema(description = "Pages that support the weight. Absent when none is written", nullable = true)
        List<ImpactScoreCriterionSourceDto> sources,
        @Schema(description = "bounds: the note is the place of the value between worstValue and bestValue. grades: "
                + "the note is read in grades, by class, or by value of a value table of codes (panel family of a "
                + "TV). Absent for a brand criterion", example = "bounds",
                allowableValues = {"bounds", "grades"}, nullable = true)
        String scaleType,
        @Schema(description = "Value worth 0, in the unit of the criterion, its direction applied: a value beyond it "
                + "is worth 0 too. Only with scaleType bounds", example = "0", nullable = true)
        Double worstValue,
        @Schema(description = "Value worth 5, in the unit of the criterion: a value beyond it is worth 5 too. Only "
                + "with scaleType bounds", example = "5", nullable = true)
        Double bestValue,
        @Schema(description = "Number and note of each class, or of each value of a value table of codes, best "
                + "first. Only with scaleType grades", nullable = true)
        List<ImpactScoreGradeDto> grades,
        @Schema(description = "Note counted, from 0 to 5, for a product whose value is unknown: a low value of the "
                + "category (lowValueRule). Absent for a brand criterion", example = "2.0", minimum = "0",
                maximum = "5", nullable = true)
        Double lowValue
) {
}
