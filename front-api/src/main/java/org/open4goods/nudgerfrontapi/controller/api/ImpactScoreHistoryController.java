package org.open4goods.nudgerfrontapi.controller.api;

import org.open4goods.model.RolesConstants;
import org.open4goods.nudgerfrontapi.controller.CacheControlConstants;
import org.open4goods.nudgerfrontapi.dto.impactscore.ImpactScoreHistoryDto;
import org.open4goods.services.productrepository.impactscore.ImpactScoreHistoryRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * ImpactScore history of a product (GOU-5827), for the sentence and the folded curve of the product page.
 */
@RestController
@PreAuthorize("hasAnyAuthority('" + RolesConstants.ROLE_FRONTEND + "', '" + RolesConstants.ROLE_EDITOR + "')")
@Tag(name = "ImpactScore", description = "Aggregated ImpactScore history per vertical")
public class ImpactScoreHistoryController {

    private final ImpactScoreHistoryRepository repository;

    public ImpactScoreHistoryController(ImpactScoreHistoryRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/products/{gtin}/impact-score-history")
    @Operation(
            summary = "ImpactScore history of a product",
            description = "One point per week, and the last change of the displayed score with its cause. A product without history, or not known, gets an empty list, never a 404.",
            responses = {
                    @ApiResponse(responseCode = "200", description = "History returned, possibly empty",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = ImpactScoreHistoryDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid GTIN"),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            })
    public ResponseEntity<ImpactScoreHistoryDto> impactScoreHistory(
            @Parameter(description = "Barcode of the product.", example = "8806091548818") @PathVariable long gtin) {
        return ResponseEntity.ok().cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .body(repository.findByGtin(gtin).map(ImpactScoreHistoryDto::from)
                        .orElseGet(ImpactScoreHistoryDto::empty));
    }
}
