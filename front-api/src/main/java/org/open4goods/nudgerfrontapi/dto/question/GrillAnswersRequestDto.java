package org.open4goods.nudgerfrontapi.dto.question;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

/**
 * Answers to the whole grill: every question must be answered.
 */
public record GrillAnswersRequestDto(
        @NotEmpty
        @Size(max = 5)
        @Valid
        @Schema(description = "One answer per grill question.")
        List<GrillAnswerDto> answers) {
}
