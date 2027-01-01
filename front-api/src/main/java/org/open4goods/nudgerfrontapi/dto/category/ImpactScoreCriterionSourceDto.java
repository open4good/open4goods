package org.open4goods.nudgerfrontapi.dto.category;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * A page that supports the weight of an ImpactScore criterion (GOU-5825), as written in the vertical's configuration.
 */
public record ImpactScoreCriterionSourceDto(
        @Schema(description = "Title of the page", example = "Directive (UE) 2019/771")
        String title,
        @Schema(description = "Address of the page", format = "uri",
                example = "https://eur-lex.europa.eu/eli/dir/2019/771/oj")
        String url
) {
}
