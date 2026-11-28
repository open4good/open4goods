package org.open4goods.nudgerfrontapi.dto.question;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Row of the editor list of questions to validate.
 */
public record QuestionEditorSummaryDto(
        @Schema(description = "Request id.")
        String id,
        @Schema(description = "Vertical.")
        String verticalId,
        @Schema(description = "Public reformulation.", nullable = true)
        String reformulation,
        @Schema(description = "Article title.", nullable = true)
        String title,
        @Schema(description = "Slug of the future page.", nullable = true)
        String slug,
        @Schema(description = "Workflow status.")
        String status,
        @Schema(description = "Last change instant, epoch milliseconds.")
        long updatedAt,
        @Schema(description = "Why the run failed, present when the status is failed.", nullable = true)
        String failureReason,
        @Schema(description = "Number of run attempts made.", nullable = true)
        Integer runAttempt) {
}
