package org.open4goods.nudgerfrontapi.dto.question;

import com.fasterxml.jackson.annotation.JsonProperty;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Submission of a visitor question. The text is private until reformulated and validated: never logged.
 */
public record QuestionSubmitRequestDto(
        @NotBlank
        @Size(max = 100)
        @Schema(description = "Identifier of an enabled vertical the question is about.", example = "lave-linge")
        String verticalId,

        @NotBlank
        @Size(max = 2_000)
        @Schema(description = "The buying question, in French (length bounds: front.questions.min/max-question-length).",
                example = "Quel lave-linge choisir pour une famille de quatre personnes ?")
        String question,

        @Email
        @Size(max = 255)
        @Schema(description = "Optional address notified once of the approval or the refusal, then deleted.",
                format = "email", nullable = true)
        String email,

        @NotBlank
        @JsonProperty("h-captcha-response")
        @Schema(name = "h-captcha-response", description = "Token returned by the hCaptcha widget.",
                example = "10000000-aaaa-bbbb-cccc-000000000001")
        String captchaResponse) {
}
