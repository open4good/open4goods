package org.open4goods.nudgerfrontapi.dto.product;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Entry representing a price history point.
 *
 * <p>{@code datasourceName} is left out of the JSON when unknown: a history holds up to two years of entries, most
 * recorded before GOU-3000, and a {@code null} on each would only weigh on the product response.
 */
public record ProductPriceHistoryEntryDto(
        @Schema(description = "Timestamp of the history entry in epoch milliseconds")
        Long timestamp,
        @Schema(description = "Price recorded at the given timestamp")
        Double price,
        @JsonInclude(JsonInclude.Include.NON_NULL)
        @Schema(description = "Datasource (merchant) of the offer that gave this price. Absent for entries recorded "
                + "before the merchant was stored (GOU-3000): their merchant is unknown.",
                example = "e.leclerc")
        String datasourceName
) {
}
