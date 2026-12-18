package org.open4goods.nudgerfrontapi.dto.metriks;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Period of a Metriks response (GOU-4498), as api's {@code MetriksPeriod}.
 *
 * @param dateFrom first day, ISO-8601 date
 * @param dateTo   last day, ISO-8601 date
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MetriksPeriod(
        @Schema(description = "First day, ISO-8601", example = "2026-12-18") String dateFrom,
        @Schema(description = "Last day, ISO-8601", example = "2026-12-18") String dateTo) {
}
