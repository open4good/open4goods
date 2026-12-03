package org.open4goods.nudgerfrontapi.dto.brand;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Company of the brand referential (open4good/brands-company-mapping): the real manufacturer of a brand in a
 * vertical, or its group.
 */
@Schema(description = "Company of the brand referential: real manufacturer of a brand in a category, or its group")
public record BrandCompanyDto(
        @Schema(description = "Identifier of the company in the brand referential; null when only a name is known",
                example = "tp-vision", nullable = true)
        String companyId,

        @Schema(description = "Company name; null when the referential only gives an id", example = "TP Vision",
                nullable = true)
        String name) {
}
