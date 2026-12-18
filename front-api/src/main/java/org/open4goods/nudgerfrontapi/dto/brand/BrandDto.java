package org.open4goods.nudgerfrontapi.dto.brand;

import java.util.List;

import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A brand page: the brand and, for each vertical where it has rated products, its manufacturer, group and score; the
 * public commitments of these companies and the product recalls of the brand (GOU-3433, lot 2); its Fnac Darty
 * Baromètre SAV notes (GOU-3725); the press articles about the brand validated by a human (GOU-3727, lot 4). Commitments,
 * recalls, barometer notes and articles are information only: they never enter the ImpactScore nor the brand score.
 */
@Schema(description = "Brand with its manufacturer, group and score in each category where it has rated products, "
        + "the public commitments of these companies, the product recalls, the Baromètre SAV notes and the validated press articles of the brand")
public record BrandDto(
        @Schema(description = "Stable slug derived from the canonical brand name of the referential",
                example = "continental-edison")
        String slug,

        @Schema(description = "Canonical brand name", example = "CONTINENTAL EDISON")
        String name,

        @ArraySchema(arraySchema = @Schema(description = "Categories where the brand has rated products, "
                + "in the order of the categories"), schema = @Schema(implementation = BrandVerticalDto.class))
        List<BrandVerticalDto> verticals,

        @ArraySchema(arraySchema = @Schema(description = "Public commitments of the manufacturers and groups of the "
                + "categories above, each company once, in the order of the categories (manufacturer before group); "
                + "empty when none is known. Information only, never part of a score"),
                schema = @Schema(implementation = BrandCommitmentDto.class))
        List<BrandCommitmentDto> commitments,

        @ArraySchema(arraySchema = @Schema(description = "Most recent product recalls of the brand, all sources merged, "
                + "most recent first, at most front.brands.max-recalls (20 by default); empty when none is known or "
                + "the recall sources are unavailable"), schema = @Schema(implementation = BrandRecallDto.class))
        List<BrandRecallDto> recalls,

        @Schema(description = "Total number of known product recalls of the brand; recalls lists the most recent ones",
                example = "3", minimum = "0")
        int recallCount,

        @ArraySchema(arraySchema = @Schema(description = "Fnac Darty Baromètre SAV notes of the brand, one entry per "
                + "edition and product family, most recent edition first then by family; empty when the brand has "
                + "none. Information only, never part of a score"),
                schema = @Schema(implementation = BrandServiceBarometerDto.class))
        List<BrandServiceBarometerDto> serviceBarometer,

        @Schema(description = "Whether the brand belongs to the distributor that publishes the Baromètre SAV (e.g. "
                + "Darty's Proline), to be mentioned next to its notes", example = "false")
        boolean barometerPublisherBrand,

        @ArraySchema(arraySchema = @Schema(description = "Press articles about the brand validated by a human, seen "
                + "in the last 12 months, most recent first, at most 5; empty when there is none, never null. "
                + "Information only, never a controversy nor part of a score"),
                schema = @Schema(implementation = BrandNewsDto.class))
        List<BrandNewsDto> news) {
}
