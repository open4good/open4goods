package org.open4goods.nudgerfrontapi.dto.product;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Another page of the same brand and base model that the batch left separate from this one (ADR 0027, GOU-5753).
 */
@Schema(description = "Another page of the same brand and base model, that the last batch did not prove to be the same "
        + "product: a link to it, and the difference found when there is one.")
public record ProductNearModelDto(
        @Schema(description = "Verdict of the last batch on this page. UNPROVEN: no merchant confirms its exact model, "
                + "and nothing is compared. CONTRADICTED: something separates it from the other page.",
                example = "CONTRADICTED", allowableValues = {"UNPROVEN", "CONTRADICTED"})
        String confidence,
        @Schema(description = "GTIN of the other page", example = "7612345678901")
        long gtin,
        @Schema(description = "Best resolved name of the other page", example = "Hisense WFQP801418VM")
        String bestName,
        @Schema(description = "Canonical path of the other page in the edition, built like the fullSlug of a product. "
                + "Never empty: a page without path in the edition is not linked.",
                example = "/lave-linge/7612345678901-hisense-wfqp801418vm")
        String fullSlug,
        @Schema(description = "First difference found with the other page, only when CONTRADICTED. Absent when it cannot "
                + "be told: the pages differ, without anything to compare.", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ProductNearModelDifferenceDto difference
) {
}
