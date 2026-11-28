package org.open4goods.nudgerfrontapi.dto.question;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * Answer of the visitor to one grill question.
 */
public record GrillAnswerDto(
        @NotBlank
        @Size(max = 50)
        @Schema(description = "Identifier of the answered question.", example = "q1")
        String questionId,
        @NotEmpty
        @Size(max = 10)
        @Schema(description = "Selected options, each one of the proposed options.")
        List<@NotBlank @Size(max = 300) String> choices) {
}
