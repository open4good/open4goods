package org.open4goods.nudgerfrontapi.dto.question;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Public card of a published question page, for the lists and the similar-question suggestion.
 */
public record QuestionSummaryDto(
        @Schema(description = "Vertical of the page.", example = "lave-linge")
        String verticalId,
        @Schema(description = "Slug of the page, unique inside its vertical.", example = "quel-lave-linge-pour-une-famille")
        String slug,
        @Schema(description = "Public reformulation of the question.")
        String reformulation,
        @Schema(description = "Article title.", nullable = true)
        String title,
        @Schema(description = "Approval instant, epoch milliseconds.")
        long publishedAt) {
}
