package org.open4goods.nudgerfrontapi.dto.product;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Factual summary of a product page: a 80 to 150 word text built by rules from the product data (no AI), rendered
 * in the server HTML under the hero (SEO lot I.8, GOU-2802).
 */
@Schema(description = "Factual summary of the product page, built by rules from the product data (position in the "
        + "category, strong and weak criteria, yearly energy use, repairability, warranty, best price against the "
        + "category median, usage advice). Absent when the vertical flag is off or fewer than 4 facts are known.")
public record ProductFactualSummaryDto(
        @Schema(description = "Plain text of 80 to 150 words, one sentence per fact, in the language of the edition",
                example = "Avec un ImpactScore de 13,3/20, ce téléviseur se classe 707e sur 2 133 téléviseurs notés.")
        String text,
        @Schema(description = "Number of product facts in the text (the usage advice is not a fact), at least 4",
                example = "6", minimum = "4")
        int factsCount,
        @Schema(description = "Fingerprint of the sentence templates used, to tell text versions apart in measures",
                example = "fs-3f9a1c2e")
        String templateVersion
) {
}
