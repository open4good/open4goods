package org.open4goods.nudgerfrontapi.dto.question;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Editor payload of the reject action.
 */
public record QuestionRejectRequestDto(
        @NotBlank
        @Size(max = 1_000)
        @Schema(description = "Refusal reason shown to the visitor.", example = "Les sources sont trop anciennes.")
        String motif) {
}
