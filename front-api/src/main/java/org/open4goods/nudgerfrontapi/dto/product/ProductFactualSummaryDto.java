package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Factual summary of a product page: a short text in two or three paragraphs, built by rules from the product data
 * (no AI), rendered in the server HTML (SEO lot I.8, GOU-2802; paragraphs since GOU-5104).
 */
@Schema(description = "Factual summary of the product page, built by rules from the product data. Absent when the "
        + "vertical flag is off or too few facts are known.")
public record ProductFactualSummaryDto(
        @Schema(description = "Paragraphs in plain text, in display order and in the language of the edition: ranking and "
                + "strong or weak points; consumption and lifespan; best price and usage advice. A paragraph without "
                + "any known fact is left out",
                example = "[\"Avec 14/20 à l'ImpactScore, ce téléviseur est deuxième sur 2 112 modèles notés.\"]")
        List<String> paragraphs,
        @Schema(description = "Number of product facts in the text (the usage advice is not a fact), at least 3",
                example = "6", minimum = "3")
        int factsCount,
        @Schema(description = "Fingerprint of the sentence templates used, to tell text versions apart in measures",
                example = "fs-3f9a1c2e")
        String templateVersion
) {
}
