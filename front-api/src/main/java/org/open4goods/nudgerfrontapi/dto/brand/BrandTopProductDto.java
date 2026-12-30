package org.open4goods.nudgerfrontapi.dto.brand;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A best rated product of a brand in a vertical, linked from the brand page (GOU-5589).
 *
 * @param name        product name in the edition
 * @param fullSlug    canonical path of the product page
 * @param impactScore ImpactScore of the product
 */
@Schema(description = "Best rated product of the brand in the category, linked from the brand page")
public record BrandTopProductDto(
        @Schema(description = "Product name in the edition", example = "Bosch SMS4HVI33E")
        String name,

        @Schema(description = "Canonical path of the product page (ProductCanonicalUrl.fullSlug), as listed in the "
                + "product sitemap", example = "/lave-vaisselles/4242005312345-bosch-sms4hvi33e")
        String fullSlug,

        @Schema(description = "ImpactScore of the product, on the ImpactScore scale (0 to 20)", example = "15.2",
                minimum = "0", maximum = "20")
        double impactScore) {
}
