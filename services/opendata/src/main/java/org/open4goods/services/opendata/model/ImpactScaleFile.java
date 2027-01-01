package org.open4goods.services.opendata.model;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The scale file published next to the impact dataset of a vertical in version 3 of the ImpactScore methodology
 * ({@code impact-<vertical>-scale.json}, GOU-5828): what a reader needs, with the dataset, to compute each ImpactScore
 * again. Both files come from the same pass and carry the same revisions.
 *
 * <p>{@code impact_score = 4 x sum(weight x note) / sum(weight)}, over the criteria below. The note of a criterion is
 * its {@code <criterion>_score} column; when that column is empty, the criterion is left out if
 * {@code impact_score_not_applicable} lists it or if it is {@link Criterion#OUT_OF_TOTAL}, and counts at its
 * {@code lowValue} otherwise. {@code impact_score_coverage} is the weight of the criteria with a note over the weight of
 * those that apply, the {@link Criterion#OUT_OF_TOTAL} ones apart.
 *
 * @param vertical            vertical identifier
 * @param methodologyVersion  version of the methodology
 * @param methodologyRevision fingerprint of the methodology: version, weights, value tables
 * @param scaleRevision       fingerprint of what follows: bounds, low values, "not applicable" rules, thresholds
 * @param source              the data the bounds and the low values come from
 * @param exportDate          date of that data, {@code yyyy-MM-dd}
 * @param lowValueRule        rule that gave the low values
 * @param ratedCount          rated products the low values are taken from
 * @param thresholds          what a product needs to be rated
 * @param criteria            the weighted criteria, by key in alphabetical order
 * @param notApplicable       rules that tell a criterion does not apply to a product; the dataset gives their result
 *                            for each product in {@code impact_score_not_applicable}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ImpactScaleFile(String vertical, int methodologyVersion, String methodologyRevision, String scaleRevision,
        String source, String exportDate, String lowValueRule, Integer ratedCount, Thresholds thresholds,
        Map<String, Criterion> criteria, List<NotApplicable> notApplicable) {

    /**
     * @param minRealWeightCoverage lowest {@code impact_score_coverage} of a rated product
     * @param minRealCriteriaCount  lowest number of criteria with a note, the {@link Criterion#OUT_OF_TOTAL} ones apart
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Thresholds(Double minRealWeightCoverage, Integer minRealCriteriaCount) {
    }

    /**
     * @param weight      weight in the score
     * @param scoreColumn column of the dataset that holds the note of the criterion, from 0 to 5
     * @param unknown     what an empty note counts for: {@link #LOW_VALUE} or {@link #OUT_OF_TOTAL}
     * @param lowValue    note of a product whose value is unknown, from 0 to 5
     * @param betterIs    {@code GREATER} when a higher value gives a higher note, {@code LOWER} otherwise
     * @param min         value placed at one end of the notes, in the unit the criterion is scored in: for a class the
     *                    number its label stands for; a value below counts as this one
     * @param max         value placed at the other end; a value above counts as this one
     * @param knownCount  rated products of the source data whose value is known
     */
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Criterion(double weight, String scoreColumn, String unknown, Double lowValue, String betterIs,
            Double min, Double max, Integer knownCount) {

        /** An unknown value counts at {@code lowValue}. */
        public static final String LOW_VALUE = "LOW_VALUE";

        /** An unknown value leaves the criterion out of the score; known or not, it is out of the coverage. */
        public static final String OUT_OF_TOTAL = "OUT_OF_TOTAL";
    }

    /**
     * @param criterion the criterion that does not apply
     * @param attribute raw attribute of the product the rule reads
     * @param values    values of the attribute for which the criterion does not apply
     */
    public record NotApplicable(String criterion, String attribute, List<String> values) {
    }
}
