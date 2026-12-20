package org.open4goods.nudgerfrontapi.dto.brand;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A brand whose page is served (GOU-4660), for the sitemap and the links to the brand pages.
 *
 * @param slug stable slug of the brand, the path of its page
 * @param name canonical brand name served on its page
 */
@Schema(description = "Brand whose page is served: GET /brands/{slug} answers 200 for this slug")
public record BrandSlugDto(
        @Schema(description = "Stable slug of the brand, derived from its canonical name", example = "samsung")
        String slug,

        @Schema(description = "Canonical brand name served on its page", example = "SAMSUNG")
        String name) {
}
