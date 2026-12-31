package org.open4goods.nudgerfrontapi.dto.category;

import java.util.List;
import java.util.Map;

import org.open4goods.model.vertical.ImpactScoreTexts;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * DTO exposing the impact score configuration with localised explanatory texts.
 */
public record ImpactScoreConfigDto(
        @Schema(description = "Weight applied to each impact score criterion, in the vertical's current methodology.")
        Map<String, Double> criteriasPonderation,
        @Schema(description = "Current ImpactScore methodology version of the vertical.", example = "1")
        int methodologyVersion,
        @Schema(description = "Share of the matrix weight the criteria filled in must reach for a product to be rated; null in methodology version 1.",
                example = "0.6", minimum = "0", maximum = "1", nullable = true)
        Double minRealWeightCoverage,
        @Schema(description = "Smallest number of criteria filled in for a product to be rated; null when there is no minimum, and in methodology version 1.",
                example = "2", minimum = "1", nullable = true)
        Integer minRealCriteriaCount,
        @Schema(description = "Position labels, best first; empty in methodology version 1.")
        List<ImpactScorePositionLabelDto> positionLabels,
        @Schema(description = "Fingerprint of the active methodology: version, weights, value tables. In version 3 the bounds and the low values have their own fingerprint, scaleRevision.", example = "0123abcd", nullable = true)
        String methodologyRevision,
        @Schema(description = "Useful texts of the stored AI audit of methodology version 1; null when the vertical has no audit, and in methodology version 3, whose rules it does not describe.", nullable = true)
        ImpactScoreAuditDto audit,
        @Schema(description = "True when a brand criterion is active for the vertical: listed by impactscore.brand-reliability-verticals, in methodology version 2, weighted above 0 (GOU-4406). Absent otherwise, so that the JSON is unchanged",
                example = "true", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Boolean brandCriteriaEnabled,
        @Schema(description = "Weight of each active brand criterion, also in criteriasPonderation, whose other weights are taken pro rata. Out of the coverage: it never makes a product rated, and a product without value carries its weight over to its own criteria. Absent when brandCriteriaEnabled is absent",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Map<String, Double> brandCriteriasPonderation,
        @Schema(description = "Source and weight of each active brand criterion (GOU-4438), in the order of brandCriteriasPonderation. Absent when brandCriteriaEnabled is absent",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<ImpactScoreBrandSourceDto> brandCriteria,
        @Schema(description = "First places reserved to the products whose criteria are filled in enough: the ranking and the lists sorted by descending ImpactScore start with them, then resume the order of the scores. Absent when the vertical reserves none (impactscore.reserved-places-verticals), so that the JSON is unchanged",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ImpactScoreReservedPlacesDto reservedPlaces,
        @Schema(description = "Fingerprint of the frozen scale of methodology version 3: bounds, low values, \"not applicable\" rules and thresholds. A product explains its score only when its own scaleRevision equals this one. Absent before version 3, so that the JSON is unchanged",
                example = "3f9a1c2e", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String scaleRevision,
        @Schema(description = "Date of the data the frozen scale was computed from, ISO date. Absent before version 3",
                example = "2026-12-27", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String scaleDate,
        @Schema(description = "Rule that gave the low value of each criterion, counted for a product whose value is unknown. P25: the first quartile of the notes of the rated products; WORST_QUARTER_MEAN: the mean of their lowest quarter; P25_ELSE_MEAN: P25, or the mean of the lowest quarter when P25 equals the best note. Absent before version 3",
                example = "P25", allowableValues = {"P25", "WORST_QUARTER_MEAN", "P25_ELSE_MEAN"}, nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String lowValueRule,
        @Schema(description = "The weighted criteria in methodology version 3, heaviest first: weight, reason, and the scale the scores are computed with. Absent before version 3",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<ImpactScoreCriterionConfigDto> criteria
) {
}
