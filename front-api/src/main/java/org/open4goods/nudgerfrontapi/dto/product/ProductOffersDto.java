package org.open4goods.nudgerfrontapi.dto.product;

import java.util.List;
import java.util.Map;

import org.open4goods.model.product.ProductCondition;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Pricing and offer information for a product.
 */
public record ProductOffersDto(
        @Schema(description = "Number of offers aggregated for this product", example = "12")
        Integer offersCount,
        @Schema(description = "Whether the catalogue exposes occasion offers for this product")
        boolean hasOccasions,
        @Schema(description = "Best price across all conditions", nullable = true)
        ProductAggregatedPriceDto bestPrice,
        @Schema(description = "Best price for new offers", nullable = true)
        ProductAggregatedPriceDto bestNewOffer,
        @Schema(description = "Best price for occasion offers", nullable = true)
        ProductAggregatedPriceDto bestOccasionOffer,
        @Schema(description = "Aggregated offers grouped by product condition")
        Map<ProductCondition, List<ProductAggregatedPriceDto>> offersByCondition,
        @Schema(description = "Price history for brand new products", nullable = true)
        ProductPriceHistoryDto newHistory,
        @Schema(description = "Price history for second hand products", nullable = true)
        ProductPriceHistoryDto occasionHistory,
        @Schema(description = "Price history of each merchant for brand new products (GOU-3211), whether it held the "
                + "best price or not, limited to the merchants with a current brand new offer. Each entry names its "
                + "merchant. Read the usual price of the shown offer's merchant here; newHistory stays the best "
                + "price (trend, lowest price, chart).", nullable = true)
        List<ProductPriceHistoryEntryDto> newMerchantHistory,
        @Schema(description = "Price history of each merchant for second hand products (GOU-3211), as "
                + "newMerchantHistory.", nullable = true)
        List<ProductPriceHistoryEntryDto> occasionMerchantHistory,
        @Schema(description = "Trend computed from brand new offers", nullable = true)
        ProductPriceTrendDto newTrend,
        @Schema(description = "Trend computed from occasion offers", nullable = true)
        ProductPriceTrendDto occasionTrend,
        @Schema(description = "Link to an Amazon search by EAN, through /contrib/ so the click is recorded. Only set "
                + "when the product has no offer and a valid GTIN. Not an offer: no price, never counted in "
                + "offersCount.", nullable = true, example = "/contrib/H4sIAAAAAAAA")
        String amazonSearchLink,
        @Schema(description = "When a brand new offer was last seen (epoch millis), even if no offer is current. "
                + "Dates the last known price of a product without offer: the price history only records price "
                + "changes.", nullable = true, example = "1793683753986")
        Long newLastOfferSeen,
        @Schema(description = "When an occasion offer was last seen (epoch millis), even if no offer is current.",
                nullable = true, example = "1793683753986")
        Long occasionLastOfferSeen,
        @Schema(description = "Headline offer (GOU-4562): the offer the top of the page puts forward, with its "
                + "condition. The cheapest second-hand offer (OCCASION or REFURBISHED) when there is one, otherwise "
                + "the cheapest new offer; stable at equal price. The page, the JSON-LD price range and the Google CSS "
                + "input all describe this offer and the offers of its condition bucket (NEW, or every second-hand "
                + "condition): never recompute it.", nullable = true)
        ProductAggregatedPriceDto headlineOffer,
        @Schema(description = "Line of the product in a list with one entry per model and capacity. Absent everywhere "
                + "else, and on a product whose line has no fresh price.", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        ProductLineDto line
) {
}
