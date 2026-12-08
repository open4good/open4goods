package org.open4goods.nudgerfrontapi.dto.product;

import org.open4goods.model.vertical.matrix.SourceConfidence;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Where the displayed value of an indexed attribute comes from (GOU-3942, ADR 0024 "Per-value provenance"). A field
 * the aggregation does not know stays {@code null}.
 */
public record ProductValueProvenanceDto(
        @Schema(description = "Source class in the matrix notation: ICECAT, MERCHANT, REGISTRY:<id>, TITLE_RULES, COMPUTED",
                nullable = true, example = "ICECAT")
        String sourceClass,
        @Schema(description = "Date of the source, epoch milliseconds", nullable = true, example = "1765180800000")
        Long date,
        @Schema(description = "Confidence the attribute matrix declares for this source", nullable = true,
                example = "HIGH")
        SourceConfidence confidence
) {
}
