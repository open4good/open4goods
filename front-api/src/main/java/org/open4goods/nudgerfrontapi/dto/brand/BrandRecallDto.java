package org.open4goods.nudgerfrontapi.dto.brand;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A product recall attached to a brand, as published by its open-data source. The texts are the source's own; no
 * score, rating or severity is derived from them.
 */
@Schema(description = "Product recall of the brand, as published by its source (texts of the source, no score nor "
        + "severity derived)")
public record BrandRecallDto(
        @Schema(description = "Open-data source: RappelConso (French product recalls, Licence Ouverte 2.0) or Safety "
                + "Gate (EU rapid alert system for dangerous non-food products, CC0)", example = "RAPPELCONSO",
                allowableValues = { "RAPPELCONSO", "SAFETY_GATE" })
        String source,

        @Schema(description = "Identifier of the recall at its source (RappelConso fiche number, Safety Gate case "
                + "number)", example = "2026-11-0042")
        String reference,

        @Schema(description = "Publication date of the recall", type = "string", format = "date",
                example = "2026-11-28")
        LocalDate date,

        @Schema(description = "Recalled product, as titled by the source", example = "Bouilloire électrique KX-200")
        String productLabel,

        @Schema(description = "Product category given by the source; null when none", example = "Appareils électriques",
                nullable = true)
        String productCategory,

        @Schema(description = "Risks stated by the source, verbatim (RappelConso separates them with |); null when none",
                example = "Risque de brûlure", nullable = true)
        String risk,

        @Schema(description = "Public page of the recall at its source", format = "uri",
                example = "https://rappel.conso.gouv.fr/fiche-rappel/12345/Interne")
        String url) {
}
