package org.open4goods.nudgerfrontapi.dto.product;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * One variant of a model: a page, or the head of the pages joined as the same product.
 */
@Schema(description = "One variant of a model, with its best fresh prices on the market of the edition")
public record ProductVariantDto(
        @Schema(description = "GTIN of the page of the variant", example = "8806095852393")
        String gtin,
        @Schema(description = "Path of the page of the variant in the edition",
                example = "/smartphones/8806095852393-samsung-galaxy-s25", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String fullSlug,
        @Schema(description = "Code of the colour, absent when unknown", example = "BLUE", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String color,
        @Schema(description = "Shade of the titles, in French, when it says more than the colour. Two entries may "
                + "have the same colour and another shade", example = "bleu nuit", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String shade,
        @Schema(description = "Colour in the language of the edition, with its shade in French; absent when unknown",
                example = "Bleu nuit", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        String colorLabel,
        @Schema(description = "Best price of a new offer, in the currency of the edition, absent without any",
                example = "477.67", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Double newPrice,
        @Schema(description = "Best price of a second-hand or refurbished offer, in the currency of the edition, "
                + "absent without any", example = "380", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        Double usedPrice,
        @Schema(description = "Whether it is the product of the page read", example = "true")
        boolean current
) {
}
