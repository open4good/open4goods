package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * The calculation file of the ImpactScore of a product in methodology version 3 (GOU-5825): the values, the scales,
 * the weights and the rule, so that anyone computes the score again with this file alone. Served only for a score that
 * its breakdown explains ({@code docs/impactscore/v3-design.md}, section 7).
 */
@Schema(description = "Everything needed to compute the ImpactScore of a product again, in methodology version 3: its "
        + "values, the scale and the weight of each criterion, and the rule")
public record ImpactScoreCalculationDto(
        @Schema(description = "GTIN of the product", example = "8806095491998")
        long gtin,
        @Schema(description = "Category of the product", example = "washing-machine")
        String vertical,
        @Schema(description = "ImpactScore of the product, from 0 to 20, not rounded: the sum of the points",
                example = "12.84", minimum = "0", maximum = "20")
        double score,
        @Schema(description = "Methodology version of the score", example = "3")
        int methodologyVersion,
        @Schema(description = "Fingerprint of the methodology: version, weights, value tables", example = "0123abcd")
        String methodologyRevision,
        @Schema(description = "Fingerprint of the scale: bounds, low values, \"not applicable\" rules, thresholds",
                example = "3f9a1c2e")
        String scaleRevision,
        @Schema(description = "Date of the data the scale was computed from, ISO date", example = "2026-12-27",
                nullable = true)
        String scaleDate,
        @Schema(description = "Rule that gave the low values: P25, WORST_QUARTER_MEAN or P25_ELSE_MEAN", example = "P25",
                nullable = true)
        String lowValueRule,
        @Schema(description = "Instant the score was computed, epoch milliseconds", example = "1794163200000",
                nullable = true)
        Long scoredAt,
        @Schema(description = "The rule, written with the names of the fields of this file")
        String formula,
        @Schema(description = "Sum of the weights of the criteria that count for this product: those with a "
                + "relativeValue", example = "0.95")
        double countedWeight,
        @Schema(description = "Score the product would have with the worst value for each unknown criterion",
                example = "11.2", minimum = "0", maximum = "20")
        double possibleMin,
        @Schema(description = "Score the product would have with the best value for each unknown criterion",
                example = "14.2", minimum = "0", maximum = "20")
        double possibleMax,
        @Schema(description = "The criteria, heaviest first. A brand criterion without value for the brand does not "
                + "count and is not listed")
        List<ImpactScoreCalculationCriterionDto> criteria
) {

    /** The rule of methodology version 3, with the field names of the file. */
    public static final String FORMULA = "score = sum of points. points = 4 x weight x relativeValue / countedWeight. "
            + "countedWeight = sum of weight over the criteria that have a relativeValue. relativeValue: with status "
            + "known and scaleType bounds, 5 x (value - worstValue) / (bestValue - worstValue), kept between 0 and 5; "
            + "with status known and scaleType grades, the relativeValue of the entry of grades whose value is value "
            + "(several entries may share a value: they have the same relativeValue); with status unknown, lowValue; "
            + "for a criterion of type brand, as given. A criterion with status notApplicable does not count.";
}
