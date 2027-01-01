package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;

import org.open4goods.model.price.Currency;
import org.open4goods.model.product.ProductCondition;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Line that the product of a list stands for (ADR 0031 section 4, GOU-5763): the pages of one model and capacity, which
 * differ by colour.
 */
@Schema(description = "Line that this product stands for in a list: the pages of one model and capacity, which differ by "
        + "colour. Its price and its number of offers are those that the list sorts, filters and counts: show them "
        + "instead of the offers of the page.")
@JsonInclude(JsonInclude.Include.NON_NULL)
public record ProductLineDto(
        @Schema(description = "Number of fresh offers of the line, of the condition that the filters ask for when there "
                + "is one", example = "60")
        int offersCount,
        @Schema(description = "Lowest price of the line, of the condition that the filters ask for when there is one",
                nullable = true)
        Price bestPrice,
        @Schema(description = "Lowest new price of the line", nullable = true)
        Price newPrice,
        @Schema(description = "Lowest second-hand price of the line, refurbished included", nullable = true)
        Price usedPrice,
        @Schema(description = "Colours of the line, one entry per label, each with its cheapest page. Empty when no colour "
                + "is known")
        List<Color> colors
) {

    /** Lowest price of the line in one condition. */
    @Schema(name = "ProductLinePriceDto", description = "Lowest price of a line in one condition, without its merchant.")
    public record Price(
            @Schema(description = "NEW, or OCCASION for every second-hand condition", example = "NEW")
            ProductCondition condition,
            @Schema(description = "Price value", example = "424.98")
            Double price,
            @Schema(description = "Currency of the price")
            Currency currency,
            @Schema(description = "Canonical path of the page of the line that has this price",
                    example = "/smartphones/8806095000001-samsung-galaxy-s25")
            String fullSlug
    ) {
    }

    /** One colour of the line. */
    @Schema(name = "ProductLineColorDto", description = "One colour of a line, or one of its shades, and the page to "
            + "open for it.")
    public record Color(
            @Schema(description = "GTIN of the page", example = "8806095000001")
            String gtin,
            @Schema(description = "Colour code of the attribute catalogue", example = "BLACK")
            String color,
            @Schema(description = "Shade of the titles, in French, when it says more than the colour. Two entries may "
                    + "have the same colour and another shade. Absent when the pages of the label have several", example = "bleu nuit", nullable = true)
            @JsonInclude(JsonInclude.Include.NON_NULL)
            String shade,
            @Schema(description = "Label of the shade on a French edition, else of the colour in the language of the "
                    + "edition, or its code", example = "Bleu nuit")
            String label,
            @Schema(description = "Canonical path of the page", example = "/smartphones/8806095000001-samsung-galaxy-s25")
            String fullSlug
    ) {
    }
}
