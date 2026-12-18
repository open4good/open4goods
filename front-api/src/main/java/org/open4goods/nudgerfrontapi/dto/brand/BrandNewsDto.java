package org.open4goods.nudgerfrontapi.dto.brand;

import java.time.Instant;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A press article about the brand, validated by a human before publication (GOU-3727, lot 4). Only the title, link,
 * domain and collection date are exposed: the review, language, collection source and brand of the referential never
 * are. An article is never a controversy and never part of a score.
 */
@Schema(description = "Press article about the brand, validated by a human before publication; information only, "
        + "never a controversy nor part of a score")
public record BrandNewsDto(
        @Schema(description = "Original title of the article, plain text", example = "Samsung ouvre un centre de "
                + "réparation en France")
        String title,

        @Schema(description = "Article page, always https", format = "uri",
                example = "https://www.example.fr/article")
        String url,

        @Schema(description = "Host of the article URL, lower case, without www.", example = "example.fr")
        String domain,

        @Schema(description = "When the article was collected (GDELT seendate, not its publication date), ISO 8601 "
                + "UTC", type = "string", format = "date-time", example = "2026-12-15T08:30:00Z")
        Instant seenAt) {
}
