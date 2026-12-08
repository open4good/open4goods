package org.open4goods.nudgerfrontapi.dto.brand;

import java.time.LocalDate;
import java.util.List;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Notes of the brand for one product family in one edition of the Fnac Darty Baromètre SAV (GOU-3725, criterion 3).
 * The three notes are kept separately, each optional: a note not published is {@code null}, never {@code 0}. Display
 * only: no aggregated note is derived from them, and they never enter the ImpactScore nor the brand score.
 */
@Schema(description = "Notes of the brand for one product family in one edition of the Fnac Darty Baromètre SAV, as "
        + "published. The three notes are separate and each optional (null when not published, never 0). Information "
        + "only: no aggregated note, never part of the ImpactScore nor the brand score.")
public record BrandServiceBarometerDto(
        @Schema(description = "Edition identifier", example = "2026")
        String edition,

        @Schema(description = "Ordinal number of the edition; null when the referential does not describe the edition",
                example = "9", nullable = true)
        Integer editionNumber,

        @Schema(description = "Publication date of the edition; null when unknown", type = "string", format = "date",
                example = "2026-03-12", nullable = true)
        LocalDate publishedAt,

        @Schema(description = "Product family of the barometer", example = "lave-linge-hublot")
        String family,

        @ArraySchema(arraySchema = @Schema(description = "Category identifiers covered by the family; empty when the "
                + "referential does not map the family"), schema = @Schema(example = "washing-machine"))
        List<String> verticalIds,

        @Schema(description = "Reliability note, from 0 to 200; null when not published", example = "160",
                minimum = "0", maximum = "200", nullable = true)
        Integer reliability,

        @Schema(description = "Repairability note, from 0 to 200; null when not published", example = "142",
                minimum = "0", maximum = "200", nullable = true)
        Integer repairability,

        @Schema(description = "Durability note, from 0 to 200; null when not published", example = "151",
                minimum = "0", maximum = "200", nullable = true)
        Integer durability,

        @Schema(description = "Source of the notes", format = "uri",
                example = "https://www.fnacdarty.com/barometre-sav-2026")
        String url,

        @Schema(description = "Date the source was read; null when the referential gives no valid date",
                type = "string", format = "date", example = "2026-12-07", nullable = true)
        LocalDate retrievedAt) {
}
