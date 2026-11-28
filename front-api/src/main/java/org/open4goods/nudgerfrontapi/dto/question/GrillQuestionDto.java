package org.open4goods.nudgerfrontapi.dto.question;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One grill question shown to the visitor.
 */
public record GrillQuestionDto(
        @Schema(description = "Identifier of the question inside the request.", example = "q1")
        String id,
        @Schema(description = "Question text.", example = "Quel budget maximum ?")
        String text,
        @Schema(description = "Proposed answers.")
        List<String> options,
        @Schema(description = "Whether several options may be selected.")
        boolean multiple) {
}
