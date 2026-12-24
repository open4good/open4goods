package org.open4goods.nudgerfrontapi.dto.search;

import java.util.List;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Payload of {@code POST /products/counts}: the filter sets to count in one vertical (GOU-5127).
 *
 * @param counts filter sets to count, each with its own key
 */
@Schema(description = "Filter sets whose products are counted in one request.")
public record ProductCountsRequestDto(
        @ArraySchema(maxItems = ProductCountsRequestDto.MAX_COUNTS,
                arraySchema = @Schema(description = "Filter sets to count, 40 at most, each with a distinct key.",
                        requiredMode = Schema.RequiredMode.REQUIRED))
        List<Count> counts) {

    /** Maximum number of filter sets in one request: each one is a bucket of the Elasticsearch aggregation. */
    public static final int MAX_COUNTS = 40;

    /**
     * A filter set to count.
     *
     * @param key     name of the count in the response
     * @param filters complete filters, as sent to {@code POST /products/cards}; {@code null} counts the whole vertical
     */
    @Schema(name = "ProductCountDto", description = "Filter set to count.")
    public record Count(
            @Schema(description = "Name of the count in the response, chosen by the client.",
                    example = "price:0-550", requiredMode = Schema.RequiredMode.REQUIRED)
            String key,
            @Schema(description = "Complete filters of the count, as sent to POST /products/cards. When omitted, every product of the vertical is counted.")
            FilterRequestDto filters) {
    }
}
