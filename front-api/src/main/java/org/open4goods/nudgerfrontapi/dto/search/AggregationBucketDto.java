package org.open4goods.nudgerfrontapi.dto.search;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Represents a single bucket produced by a search aggregation.
 */
public record AggregationBucketDto(
        @Schema(description = "Bucket identifier. For numeric histograms this is the lower bound.")
        String key,
        @Schema(description = "Upper bound when the bucket represents a numeric range.")
        Double to,
        @Schema(description = "Number of matching products contained in the bucket.")
        long count,
        @Schema(description = "Whether this bucket corresponds to documents missing the aggregated field.")
        boolean missing,
        @Schema(description = "Label of the value code of an indexed attribute in the language of the edition, from the "
                + "values block of attributes/<KEY>.yml (ADR 0025, section 10). Absent when the code has no label in "
                + "that language: no fallback to another language.", nullable = true, example = "Pose libre")
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String label) {

    /**
     * Bucket without label.
     *
     * @param key     bucket identifier
     * @param to      upper bound of a numeric range, or {@code null}
     * @param count   number of matching products
     * @param missing whether the bucket holds the documents missing the field
     */
    public AggregationBucketDto(String key, Double to, long count, boolean missing) {
        this(key, to, count, missing, null);
    }

    /**
     * @param valueLabel label of the code, may be {@code null}
     * @return this bucket carrying that label
     */
    public AggregationBucketDto withLabel(String valueLabel) {
        return new AggregationBucketDto(key, to, count, missing, valueLabel);
    }
}
