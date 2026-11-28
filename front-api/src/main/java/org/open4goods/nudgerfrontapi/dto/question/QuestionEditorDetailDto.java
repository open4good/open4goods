package org.open4goods.nudgerfrontapi.dto.question;

import java.util.List;

import tools.jackson.databind.JsonNode;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Editor view of a request: includes the private question text. Never the email, the tracking token or the IP.
 */
public record QuestionEditorDetailDto(
        @Schema(description = "Request id.")
        String id,
        @Schema(description = "Vertical.")
        String verticalId,
        @Schema(description = "Question as typed by the visitor (private).")
        String question,
        @Schema(description = "Public reformulation.", nullable = true)
        String reformulation,
        @Schema(description = "Grill asked.", nullable = true)
        List<GrillQuestionDto> grill,
        @Schema(description = "Grill answers.", nullable = true)
        List<GrillAnswerDto> grillAnswers,
        @Schema(description = "Article JSON awaiting validation, absent until generated.", implementation = Object.class)
        JsonNode article,
        @Schema(description = "Slug of the future page.", nullable = true)
        String slug,
        @Schema(description = "Workflow status.")
        String status,
        @Schema(description = "Note given at the last regeneration.", nullable = true)
        String regenerationNote,
        @Schema(description = "Reason of the refusal.", nullable = true)
        String rejectionReason,
        @Schema(description = "Creation instant, epoch milliseconds.")
        long createdAt,
        @Schema(description = "Last change instant, epoch milliseconds.")
        long updatedAt,
        @Schema(description = "Why the run failed, present when the status is failed.", nullable = true)
        String failureReason,
        @Schema(description = "Number of run attempts made.", nullable = true)
        Integer runAttempt,
        @Schema(description = "Why the request waits in the queue: daily_cap or budget.", nullable = true)
        String queuedReason) {
}
