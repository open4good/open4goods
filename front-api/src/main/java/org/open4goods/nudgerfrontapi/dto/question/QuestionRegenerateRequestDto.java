package org.open4goods.nudgerfrontapi.dto.question;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Editor payload of the regenerate action.
 */
public record QuestionRegenerateRequestDto(
        @NotBlank
        @Size(max = 1_000)
        @Schema(description = "Note handed to the next article run.", example = "Comparer aussi les modèles à 8 kg.")
        String note) {
}
