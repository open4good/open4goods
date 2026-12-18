package org.open4goods.nudgerfrontapi.dto.metriks;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One Metriks schema 2.0 event (GOU-4498), the same fields as api's {@code MetriksEvent}. {@code params} is free-form
 * by schema 2.0 (the collector stores it as is), hence a map, as in api; the endpoint is hidden from the frontend
 * contract. {@code status} is {@link #STATUS_OK} or {@link #STATUS_ERROR}, the only values the {@code /metriks} page
 * knows.
 *
 * @param id           stable identifier of the series
 * @param name         label shown on the {@code /metriks} card
 * @param description  tooltip of the card
 * @param value        measured value, null when unknown
 * @param unit         unit ({@code count} here)
 * @param status       {@code ok} or {@code error}
 * @param errorMessage fixed message of an {@code error} event, null otherwise
 * @param url          optional link, null here
 * @param params       free-form details (aggregates only)
 * @param groups       groups of the event
 * @param tags         tags of the event
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record MetriksEvent(
        @Schema(description = "Stable identifier of the series", example = "css.eligibility.eligible") String id,
        @Schema(description = "Label shown on the Metriks page") String name,
        @Schema(description = "Tooltip of the Metriks card") String description,
        @Schema(description = "Measured value, null when unknown", nullable = true) Number value,
        @Schema(description = "Unit", example = "count") String unit,
        @Schema(description = "Collection status", allowableValues = { "ok", "error" }) String status,
        @Schema(description = "Fixed message of an error event", nullable = true) String errorMessage,
        @Schema(description = "Optional link", nullable = true) String url,
        @Schema(description = "Free-form details, aggregates only") Map<String, Object> params,
        @Schema(description = "Groups of the event") List<String> groups,
        @Schema(description = "Tags of the event") List<String> tags) {

    /** Status of a collected event. */
    public static final String STATUS_OK = "ok";

    /** Status of an event whose source could not be read. */
    public static final String STATUS_ERROR = "error";
}
