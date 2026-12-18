package org.open4goods.nudgerfrontapi.dto.metriks;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Metriks schema 2.0 response (GOU-4498), the same JSON shape as api's {@code MetriksResponse}: the Metriks collector
 * of open4goods-config stores the events unchanged.
 *
 * @param schemaVersion always {@link #SCHEMA_VERSION}
 * @param period        day covered by the response
 * @param events        metric events
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MetriksResponse(
        @Schema(description = "Metriks schema version", example = "2.0") String schemaVersion,
        @Schema(description = "Day covered by the response") MetriksPeriod period,
        @Schema(description = "Metric events") List<MetriksEvent> events) {

    /** Version of the Metriks schema produced by front-api. */
    public static final String SCHEMA_VERSION = "2.0";

    /**
     * @param period day covered by the response
     * @param events metric events
     * @return a schema 2.0 response
     */
    public static MetriksResponse of(MetriksPeriod period, List<MetriksEvent> events) {
        return new MetriksResponse(SCHEMA_VERSION, period, events);
    }
}
