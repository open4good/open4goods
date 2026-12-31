package org.open4goods.nudgerfrontapi.dto.impactscore;

import java.util.List;

import org.open4goods.model.impactscore.ImpactScoreHistory;
import org.open4goods.nudgerfrontapi.utils.ImpactScorePosition;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * ImpactScore of one product over time.
 */
@Schema(name = "ImpactScoreHistory", description = "ImpactScore of a product over time: one point per week, and the last change of the displayed score with its cause.")
public record ImpactScoreHistoryDto(
        @Schema(description = "One point per ISO week where the product was rated (its last rated day), oldest first. Empty when the product has no history. Scores of two methodology versions do not compare.",
                requiredMode = Schema.RequiredMode.REQUIRED)
        List<PointDto> points,
        @Schema(description = "First day of the current displayed score (one decimal) under the current methodology version, yyyy-MM-dd. Null without history.",
                example = "2026-12-30", nullable = true)
        String noteSince,
        @Schema(description = "Last change of the displayed score, on noteSince. Null when the score never moved since the first point, or since the last methodology version.",
                nullable = true)
        ChangeDto lastChange) {

    private static final ImpactScoreHistoryDto EMPTY = new ImpactScoreHistoryDto(List.of(), null, null);

    /** One week of the product. */
    @Schema(name = "ImpactScoreHistoryPoint")
    public record PointDto(
            @Schema(description = "Day of the score, yyyy-MM-dd.", example = "2026-12-30",
                    requiredMode = Schema.RequiredMode.REQUIRED) String date,
            @Schema(description = "ImpactScore, 0 to 20.", example = "12.4",
                    requiredMode = Schema.RequiredMode.REQUIRED) double score,
            @Schema(description = "Whole percent of the other rated products of the category placed after it that day, rounded down. Null when it was not ranked.",
                    example = "72", minimum = "0", maximum = "100", nullable = true) Integer betterThanPercent,
            @Schema(description = "Methodology version of the score.", example = "2",
                    requiredMode = Schema.RequiredMode.REQUIRED) int methodologyVersion,
            @Schema(description = "Fingerprint of the scale of the day. Null when not known.", example = "3f9a1c2e",
                    nullable = true) String scaleId) {
    }

    /** A change of the displayed score. */
    @Schema(name = "ImpactScoreHistoryChange")
    public record ChangeDto(
            @Schema(description = "First day of the new score, yyyy-MM-dd.", example = "2027-01-12",
                    requiredMode = Schema.RequiredMode.REQUIRED) String date,
            @Schema(description = "ImpactScore before, 0 to 20.", example = "12.4",
                    requiredMode = Schema.RequiredMode.REQUIRED) double previousScore,
            @Schema(description = "ImpactScore after, 0 to 20.", example = "11.8",
                    requiredMode = Schema.RequiredMode.REQUIRED) double score,
            @Schema(description = "PRODUCT_DATA: same version and same scale, the data of the product changed. NEW_VERSION: the methodology version changed. UNKNOWN: the scale moved or is not known, the product may not have changed at all.",
                    requiredMode = Schema.RequiredMode.REQUIRED) ImpactScoreHistory.Cause cause,
            @Schema(description = "Methodology version after the change.", example = "3",
                    requiredMode = Schema.RequiredMode.REQUIRED) int methodologyVersion) {
    }

    /**
     * The answer for a product without history.
     *
     * @return no point, no change
     */
    public static ImpactScoreHistoryDto empty() {
        return EMPTY;
    }

    /**
     * Maps a stored history.
     *
     * @param h the stored history
     * @return the DTO
     */
    public static ImpactScoreHistoryDto from(ImpactScoreHistory h) {
        ImpactScoreHistory.Change c = h.lastChange();
        return new ImpactScoreHistoryDto(h.points().stream().map(ImpactScoreHistoryDto::point).toList(), h.noteSince(),
                c == null ? null
                        : new ChangeDto(c.date(), c.previousScore(), c.score(), c.cause(), c.methodologyVersion()));
    }

    private static PointDto point(ImpactScoreHistory.Point p) {
        Integer percent = p.placedAfter() == null || p.ratedCount() == null ? null
                : ImpactScorePosition.betterThanPercent(p.placedAfter(), p.ratedCount());
        return new PointDto(p.date(), p.score(), percent, p.methodologyVersion(), p.scaleId());
    }
}
