package org.open4goods.nudgerfrontapi.dto.category;

import java.util.List;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Group of the "Refine your choice" column of a category page.
 */
public record RefineGroupDto(
        @Schema(description = "Identifier of the group, unique in the category.", example = "size")
        String id,
        @Schema(description = "What the group offers: the choices listed in options, or the conditions of the offers "
                + "(price.conditions), which lists no option.",
                allowableValues = { "options", "condition" })
        String type,
        @Schema(description = "Localised title of the group.", example = "Taille d'écran")
        String title,
        @Schema(description = "Display of the choices.", allowableValues = { "tiles", "rows" })
        String layout,
        @Schema(description = "True when the group is closed on arrival.", example = "false")
        boolean collapsed,
        @Schema(description = "Help link shown with the title, null when the group has none.")
        RefineHelpLinkDto helpLink,
        @Schema(description = "Choices in display order, empty for the condition group.")
        List<RefineOptionDto> options,
        @Schema(description = "Last choice, opening a filter for the values no option covers. Null when the group has none.")
        RefineOtherFilterDto other
) {

    /**
     * Choice of a group: a sub-category or a subset, never both.
     */
    public record RefineOptionDto(
            @Schema(description = "Identifier of the targeted entry of subCategories, null when the choice is a subset.",
                    example = "tv_55_inches")
            String subCategory,
            @Schema(description = "Identifier of the targeted entry of subsets, null when the choice is a sub-category.",
                    example = "price_lower_500")
            String subset,
            @Schema(description = "Short localised label.", example = "55″")
            String label,
            @Schema(description = "Localised detail shown with the label, null when there is none.", example = "139 cm")
            String hint
    ) {
    }

    /**
     * Help link of a group.
     */
    public record RefineHelpLinkDto(
            @Schema(description = "Localised text of the link.", example = "Quelle taille choisir ?")
            String label,
            @Schema(description = "Path on the site, without locale prefix.",
                    example = "/blog/quelle-taille-de-tv-choisir-pour-son-salon")
            String url
    ) {
    }

    /**
     * Choice opening a filter.
     */
    public record RefineOtherFilterDto(
            @Schema(description = "Localised label.", example = "Autre taille")
            String label,
            @Schema(description = "Attribute key of the filter to open.", example = "DIAGONALE_POUCES")
            String field
    ) {
    }
}
