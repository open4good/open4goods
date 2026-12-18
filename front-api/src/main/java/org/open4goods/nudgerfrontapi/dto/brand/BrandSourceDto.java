package org.open4goods.nudgerfrontapi.dto.brand;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Licensed source of a fact of the brand referential, shown next to that fact: its URL and licence are always known.
 */
@Schema(description = "Licensed source of a fact of the brand referential, to show next to the fact")
public record BrandSourceDto(
        @Schema(description = "Short title of the source; null when the referential gives none",
                example = "Bosch – Site de Dillingen", nullable = true)
        String label,

        @Schema(description = "Page of the source", format = "uri",
                example = "https://www.bosch-home.com/de/unternehmen/standorte")
        String url,

        @Schema(description = "Licence of the source, short text", example = "Données publiées par la société")
        String license,

        @Schema(description = "Page of the licence; null when the referential gives none", format = "uri",
                example = "https://www.etalab.gouv.fr/licence-ouverte-open-licence/", nullable = true)
        String licenseUrl,

        @Schema(description = "Date the source was read; null when the referential gives no valid date",
                type = "string", format = "date", example = "2026-12-16", nullable = true)
        LocalDate retrievedAt) {
}
