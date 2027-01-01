package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * ImpactScore status of a product: whether it is rated under the vertical's current methodology, why not, and the
 * data behind the score (coverage, position, date, methodology). Design: {@code docs/impactscore/v2-design.md},
 * sections 4.1 and 4.2; brand part: section 2.11.
 */
public record ProductImpactScoreStatusDto(
        @Schema(description = "RATED when the product holds an ImpactScore that the methodology of its category accepts, NOT_RATED otherwise",
                example = "RATED", allowableValues = {"RATED", "NOT_RATED"})
        String status,
        @Schema(description = "Why the product is not rated: LOW_COVERAGE (not enough criteria weight filled in), FEW_CRITERIA (fewer criteria filled in than the minimum), NO_REAL_CRITERIA (none filled in), OUTDATED_METHOD (score computed with a methodology that the category no longer accepts), NOT_SCORED (never assessed)",
                example = "OUTDATED_METHOD", allowableValues = {"LOW_COVERAGE", "FEW_CRITERIA", "NO_REAL_CRITERIA", "OUTDATED_METHOD", "NOT_SCORED"},
                nullable = true)
        String notRatedReason,
        @Schema(description = "Methodology version of the last assessment, the one of the score when one is shown: the product's own, never the category's (currentMethodologyVersion), and the two can differ. Null when never assessed with a recorded version (legacy score, treated as version 1)",
                example = "1", nullable = true)
        Integer methodologyVersion,
        @Schema(description = "Fingerprint of the ImpactScore matrix of the last assessment", example = "3f9a1c2e", nullable = true)
        String methodologyRevision,
        @Schema(description = "Instant of the last assessment, epoch milliseconds", example = "1794163200000", nullable = true)
        Long scoredAt,
        @Schema(description = "Current methodology version of the vertical", example = "1")
        int currentMethodologyVersion,
        @Schema(description = "Weight of the criteria filled in over the weight of the matrix, between 0 and 1. In methodology version 3, over the weight of the criteria that apply to the product, without the brand criteria", example = "0.82",
                minimum = "0", maximum = "1", nullable = true)
        Double realWeightCoverage,
        @Schema(description = "Criteria of the matrix filled in. In methodology version 3: known criteria that apply to the product, without the brand criteria", example = "11", nullable = true)
        Integer realCriteriaCount,
        @Schema(description = "Criteria of the matrix. In methodology version 3: weighted criteria that apply to the product, without the brand criteria", example = "13", nullable = true)
        Integer totalCriteriaCount,
        @Schema(description = "Position among the products rated by the vertical's last scoring run, 1 = best. Tied products share a position: 1 plus the number of rated products strictly better, or placed before it when the vertical reserves its first places. Null when not rated, and for a rated product that the last run did not rank (no offer at that run: it keeps its score, not its rank)",
                example = "4", nullable = true)
        Long position,
        @Schema(description = "Number of products rated by the vertical's last scoring run, the population of position; null when position is null. Counted at that run, so it may differ from ratedCount of /category/{id}/impact-score-stats, which counts the rated products with a fresh offer now",
                example = "250", nullable = true)
        Long ratedCount,
        @Schema(description = "Whole percent of the other rated products strictly worse than this product (ties are not counted), or placed after it when the vertical reserves its first places, rounded down so that it agrees with level; null when position is null or the product is alone",
                example = "97", minimum = "0", maximum = "100", nullable = true)
        Integer betterThanPercent,
        @Schema(description = "Position label key (for example excellent): level of the product's position among the rated products of its vertical, from the thresholds of the vertical's position labels, in every methodology version; null when not rated, when position is null, or when the vertical has fewer rated products than its minRatedForPositionLabel (100 by default)",
                example = "excellent", nullable = true)
        String level,
        @Schema(description = "Brand part of the ImpactScore: the brand criteria of the vertical's active matrix (BRAND_RELIABILITY, GOU-4406), each with its value and source, or NO_VALUE. Out of the coverage: never counted in realWeightCoverage nor in the criteria counts. Absent when no brand criterion is active for the vertical, so that the JSON is unchanged",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<ProductImpactScoreBrandCriterionDto> brandCriteria,
        @Schema(description = "How the reserved places of the vertical (reservedPlaces of its impact score configuration, GOU-5744) move this product from the order of the scores: RESERVED when it comes before at least one product with a strictly better score, HELD_BACK when at least one product with a strictly lower score comes before it. Absent otherwise, for a product placed behind others of the same score only too, so that the JSON is unchanged",
                example = "HELD_BACK", allowableValues = {"RESERVED", "HELD_BACK"}, nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String placement,
        @Schema(description = "Fingerprint of the scale the score was computed with, in methodology version 3 (design docs/impactscore/v3-design.md, section 5); also in scores.ECOSCORE.metadatas.scaleRevision. Between a deployment that changes the scale and the next scoring run, it differs from scaleRevision of the category: the score is then shown without its detail. Absent before version 3 and when not rated, so that the JSON is unchanged",
                example = "3f9a1c2e", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String scaleRevision,
        @Schema(description = "Score the product would have, from 0 to 20, with the worst value for each criterion whose value is unknown. Equal to the score when no value is unknown. Only on GET /products/{gtin}, in methodology version 3, with criteria",
                example = "11.2", minimum = "0", maximum = "20", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Double possibleMin,
        @Schema(description = "Score the product would have with the best value for each criterion whose value is unknown. Same conditions as possibleMin",
                example = "14.2", minimum = "0", maximum = "20", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Double possibleMax,
        @Schema(description = "What each criterion gives to the score, heaviest first, in methodology version 3. Only on GET /products/{gtin}, never in a list. Absent when the stored score cannot be explained: product not rated, score of another methodology or scale revision than the category's, or a score its own criteria no longer add up to (a value completed since the last scoring run). The score is then shown without its detail; status still says whether the product is rated",
                nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<ProductImpactScoreCriterionDto> criteria
) {
}
