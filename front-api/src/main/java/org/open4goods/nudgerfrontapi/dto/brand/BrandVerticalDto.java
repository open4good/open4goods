package org.open4goods.nudgerfrontapi.dto.brand;

import java.util.List;

import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreBrandSourceDto;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A vertical where a brand has rated products: real manufacturer, group, brand score and, since GOU-4412, the
 * manufacturing sites to display; since GOU-4438, the brand part of the category's ImpactScore (source, edition,
 * weight), while a brand criterion is active there; since GOU-5589, links to its best rated products.
 */
@Schema(description = "Category where the brand has rated products, with its real manufacturer, group and score")
public record BrandVerticalDto(
        @Schema(description = "Vertical identifier", example = "tv")
        String verticalId,

        @Schema(description = "Localised name of the category", example = "Téléviseurs", nullable = true)
        String verticalName,

        @Schema(description = "Localised path segment of the category page", example = "televiseurs", nullable = true)
        String verticalHomeUrl,

        @Schema(description = "Real manufacturer of the brand in this category (category entry of the referential, "
                + "otherwise the brand-wide company); null when the referential gives none", nullable = true)
        BrandCompanyDto manufacturer,

        @Schema(description = "Group (parent company) of the manufacturer; null when it declares none",
                nullable = true)
        BrandCompanyDto group,

        @Schema(description = "Number of rated products of the brand in the category", example = "42", minimum = "1")
        long productCount,

        @Schema(description = "Raw values of attributes.referentielAttributes.BRAND merged into this brand in the "
                + "category, sorted: the category page filtered on all of them shows the productCount rated products")
        List<String> brandValues,

        @Schema(description = "Brand score; null when the brand has fewer rated products than minRatedProducts "
                + "(insufficient data)", nullable = true)
        BrandVerticalScoreDto score,

        @Schema(description = "Mean ImpactScore of every rated product of the category, rounded to two decimals",
                example = "11.02", nullable = true)
        Double verticalAverage,

        @Schema(description = "Number of rated products a brand needs to hold a score", example = "5")
        int minRatedProducts,

        @Schema(description = "Manufacturing sites of the manufacturer in the category, otherwise of its group, each "
                + "with its licensed sources; empty when unknown (never guessed). Information only, without "
                + "coordinates: it never enters the ImpactScore nor the brand score")
        List<BrandManufacturingSiteDto> manufacturing,

        @Schema(description = "Brand part of the category's ImpactScore: source, edition and weight of each active "
                + "brand criterion, as in the category's impactScoreConfig.brandCriteria. Absent while no brand "
                + "criterion is active in the category. The brand score above stays the mean ImpactScore of the "
                + "brand's rated products", nullable = true)
        @JsonInclude(JsonInclude.Include.NON_NULL)
        List<ImpactScoreBrandSourceDto> brandCriteria,

        @Schema(description = "Best rated products of the brand in the category, at most 5: rated products listed on "
                + "the category page, with an active offer and a page in the product sitemap, one per model, by "
                + "decreasing ImpactScore then GTIN. Empty when none qualifies")
        List<BrandTopProductDto> topProducts) {
}
