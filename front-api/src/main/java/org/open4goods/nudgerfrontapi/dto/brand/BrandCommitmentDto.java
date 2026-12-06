package org.open4goods.nudgerfrontapi.dto.brand;

import java.time.LocalDate;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A sourced public commitment (SBTi, CDP, CSRD, B Corp) of a company behind a brand: its manufacturer or group in a
 * category. Display only: no score or rating is derived from it, and it never enters the ImpactScore.
 */
@Schema(description = "Sourced public commitment of a company behind the brand (manufacturer or group in a category). "
        + "Information only: it never enters the ImpactScore nor the brand score.")
public record BrandCommitmentDto(
        @Schema(description = "Identifier of the company holding the commitment in the brand referential; null when "
                + "only a name is known", example = "robert-bosch-gmbh", nullable = true)
        String companyId,

        @Schema(description = "Name of the company holding the commitment; null when the referential only gives an id",
                example = "Robert Bosch GmbH", nullable = true)
        String companyName,

        @Schema(description = "Kind of commitment: targets validated by the Science Based Targets initiative, score "
                + "published by CDP, CSRD sustainability report, B Corp certification", example = "sbti_validated",
                allowableValues = { "sbti_validated", "cdp_score", "csrd_report", "bcorp" })
        String type,

        @Schema(description = "Whether the company holds the commitment, as stated by the source; null when not stated",
                example = "true", nullable = true)
        Boolean value,

        @Schema(description = "Short text of the source, e.g. the published CDP grade; null when none", example = "A-",
                nullable = true)
        String detail,

        @Schema(description = "Source of the commitment", format = "uri",
                example = "https://sciencebasedtargets.org/target-dashboard")
        String url,

        @Schema(description = "Date the source was read; null when the referential gives no valid date",
                type = "string", format = "date", example = "2026-12-04", nullable = true)
        LocalDate retrievedAt,

        @Schema(description = "Expiry date of the commitment given by the source; null when none", type = "string",
                format = "date", example = "2027-06-30", nullable = true)
        LocalDate validUntil) {
}
