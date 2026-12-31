package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One capacity of a model.
 */
@Schema(description = "One capacity of a model: a line of the lists, whose variants differ by colour")
public record ProductVariantLineDto(
        @Schema(description = "Storage, in GB", example = "128", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Double storage,
        @Schema(description = "Memory, in GB. Present only when the model comes with several memories for this storage; "
                + "then absent on the variants whose memory is unknown", example = "8", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Double memory,
        @Schema(description = "Variants of this capacity, by colour")
        List<ProductVariantDto> variants
) {
}
