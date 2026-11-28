package org.open4goods.nudgerfrontapi.dto.question;

import tools.jackson.databind.JsonNode;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Published question page: the validated article. The visitor's own text never appears here.
 */
public record QuestionPageDto(
        @Schema(description = "Vertical of the page.", example = "lave-linge")
        String verticalId,
        @Schema(description = "Slug of the page.")
        String slug,
        @Schema(description = "Public reformulation of the question.")
        String reformulation,
        @Schema(description = "Article, JSON validated against the article schema by the api.", implementation = Object.class)
        JsonNode article,
        @Schema(description = "Approval (validation) instant, epoch milliseconds.")
        long publishedAt) {
}
