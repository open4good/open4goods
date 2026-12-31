package org.open4goods.nudgerfrontapi.dto.category;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One line of the grading table of an ImpactScore criterion rated by class (GOU-5825): the note a class is worth. For
 * a criterion whose value table gives a code (panel family of a TV), one line per value of the table.
 */
public record ImpactScoreGradeDto(
        @Schema(description = "Class, as the product declares it. For a criterion read in a value table, a value of "
                + "the table: its label in the language of the edition, its code when it has none", example = "B")
        String grade,
        @Schema(description = "Note of the class or of the value, from 0 to 5, 5 for the best", example = "4.1667", minimum = "0",
                maximum = "5")
        double relativeValue
) {
}
