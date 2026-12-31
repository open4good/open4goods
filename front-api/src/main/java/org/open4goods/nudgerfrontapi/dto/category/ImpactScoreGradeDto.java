package org.open4goods.nudgerfrontapi.dto.category;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One line of the grading table of an ImpactScore criterion rated by class (GOU-5825): the note a class is worth.
 */
public record ImpactScoreGradeDto(
        @Schema(description = "Class, as the product declares it", example = "B")
        String grade,
        @Schema(description = "Note of the class, from 0 to 5, 5 for the best", example = "4.1667", minimum = "0",
                maximum = "5")
        double relativeValue
) {
}
