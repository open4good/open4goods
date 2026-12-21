package org.open4goods.nudgerfrontapi.controller.api;

import java.util.List;

import org.open4goods.model.RolesConstants;
import org.open4goods.model.localization.DomainLanguage;
import org.open4goods.nudgerfrontapi.config.properties.BrandsProperties;
import org.open4goods.nudgerfrontapi.controller.CacheControlConstants;
import org.open4goods.nudgerfrontapi.dto.brand.BrandDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandRankingDto;
import org.open4goods.nudgerfrontapi.dto.brand.BrandSlugDto;
import org.open4goods.nudgerfrontapi.service.BrandPageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.headers.Header;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Brand pages (GOU-3433, lot 1): the brand score per category and the real manufacturer of a brand in each category;
 * since lot 2 (GOU-3732), the brand page adds the public commitments of these companies and the brand's product recalls,
 * as information only.
 * Since GOU-4660, {@code GET /brands/slugs} lists the brands whose page is served, for the sitemap and the links.
 * Every endpoint answers 404 while {@code front.brands.enabled} is {@code false}. The score is the mean ImpactScore of
 * the brand's rated products ({@link org.open4goods.nudgerfrontapi.service.BrandScoreService}); no brand criterion,
 * agency rating or xmeta enters it.
 */
@RestController
@RequestMapping("/brands")
@PreAuthorize("hasAnyAuthority('" + RolesConstants.ROLE_FRONTEND + "', '" + RolesConstants.ROLE_EDITOR + "')")
@Tag(name = "Brands", description = "Brand score per category (mean ImpactScore of the rated products) and real "
        + "manufacturer per category")
public class BrandsController {

    private static final Logger LOGGER = LoggerFactory.getLogger(BrandsController.class);

    private static final String LANGUAGE_DESC = "Language driving localisation of the category names and paths.";

    private final BrandPageService brandPageService;
    private final BrandsProperties properties;

    public BrandsController(BrandPageService brandPageService, BrandsProperties properties) {
        this.brandPageService = brandPageService;
        this.properties = properties;
    }

    /**
     * Brands whose page is served, for the sitemap and the links (GOU-4660).
     *
     * @param domainLanguage requested language (the list does not depend on it)
     * @return the brands, sorted by slug; 404 when the feature is disabled
     */
    @GetMapping("/slugs")
    @Operation(operationId = "getBrandSlugs", summary = "List the brands whose page is served",
            description = "Every brand whose page GET /brands/{slug} serves, once per slug, sorted by slug: the brands "
                    + "with at least one rated product in an enabled category (score or not). Same computation and "
                    + "same cache as the brand page, so a slug is listed if and only if its page answers 200. When two "
                    + "canonical names give the same slug, the name served by the brand page (first in alphabetical "
                    + "order) is given. Meant for the sitemap and the links to the brand pages.",
            parameters = {
                    @Parameter(name = "domainLanguage", in = ParameterIn.QUERY, required = true,
                            description = "Language of the request; the list does not depend on it",
                            schema = @Schema(implementation = DomainLanguage.class))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Brands whose page is served, empty when none",
                            headers = @Header(name = "X-Locale", description = "Resolved locale",
                                    schema = @Schema(type = "string", example = "fr")),
                            content = @Content(mediaType = "application/json",
                                    array = @ArraySchema(schema = @Schema(implementation = BrandSlugDto.class)))),
                    @ApiResponse(responseCode = "404", description = "Feature disabled"),
                    @ApiResponse(responseCode = "500", description = "Brand scores unavailable")
            })
    public ResponseEntity<List<BrandSlugDto>> slugs(
            @RequestParam(name = "domainLanguage") DomainLanguage domainLanguage) {
        if (!properties.isEnabled()) {
            return ResponseEntity.notFound().build();
        }
        LOGGER.info("Entering slugs(domainLanguage={})", domainLanguage);
        return ResponseEntity.ok().cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .header("X-Locale", domainLanguage.languageTag()).body(brandPageService.brandSlugs(domainLanguage));
    }

    /**
     * Brand page.
     *
     * @param slug           brand slug
     * @param domainLanguage language of the category names and paths
     * @return the brand, 404 when the feature is disabled or no brand with a rated product has this slug
     */
    @GetMapping("/{slug}")
    @Operation(operationId = "getBrand", summary = "Get a brand",
            description = "The brand and, for each category where it has rated products: its real manufacturer and "
                    + "group, its number of rated products, its score (mean ImpactScore, rank, number of ranked "
                    + "brands; null below the minimum number of rated products) and the mean of the category. Also "
                    + "the sourced public commitments (SBTi, CDP, CSRD, B Corp) of these manufacturers and groups, and "
                    + "the most recent product recalls of the brand (RappelConso, Safety Gate) with their total: "
                    + "information only, never part of a score; empty lists when nothing is known or a recall source "
                    + "is unavailable. Also the press articles about the brand validated by a human, seen in the last "
                    + "12 months, the 5 most recent: information only, never a controversy; empty list when none.",
            parameters = {
                    @Parameter(name = "slug", in = ParameterIn.PATH, required = true,
                            description = "Stable slug derived from the canonical brand name; the requested value is "
                                    + "normalized the same way (case, accents, separators) and the response carries the "
                                    + "canonical slug",
                            schema = @Schema(type = "string", example = "samsung")),
                    @Parameter(name = "domainLanguage", in = ParameterIn.QUERY, required = true,
                            description = LANGUAGE_DESC, schema = @Schema(implementation = DomainLanguage.class))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Brand found",
                            headers = @Header(name = "X-Locale", description = "Resolved locale",
                                    schema = @Schema(type = "string", example = "fr")),
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = BrandDto.class))),
                    @ApiResponse(responseCode = "404", description = "Unknown brand, or feature disabled"),
                    @ApiResponse(responseCode = "500", description = "Brand scores unavailable")
            })
    public ResponseEntity<BrandDto> brand(@PathVariable("slug") String slug,
            @RequestParam(name = "domainLanguage") DomainLanguage domainLanguage) {
        if (!properties.isEnabled()) {
            return ResponseEntity.notFound().build();
        }
        LOGGER.info("Entering brand(slug={}, domainLanguage={})", slug, domainLanguage);
        return brandPageService.brand(slug, domainLanguage)
                .map(brand -> ResponseEntity.ok().cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                        .header("X-Locale", domainLanguage.languageTag()).body(brand))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }

    /**
     * Ranking of the brands of a category.
     *
     * @param verticalId     vertical identifier
     * @param domainLanguage language of the category name and path
     * @return the ranked brands, 404 when the feature is disabled or the category is unknown or disabled
     */
    @GetMapping
    @Operation(operationId = "getBrandRanking", summary = "Rank the brands of a category",
            description = "Brands of the category holding a score (at least minRatedProducts rated products), by "
                    + "mean ImpactScore of their rated products, with the mean of the category.",
            parameters = {
                    @Parameter(name = "verticalId", in = ParameterIn.QUERY, required = true,
                            description = "Vertical identifier", schema = @Schema(type = "string", example = "tv")),
                    @Parameter(name = "domainLanguage", in = ParameterIn.QUERY, required = true,
                            description = LANGUAGE_DESC, schema = @Schema(implementation = DomainLanguage.class))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Ranking of the category",
                            headers = @Header(name = "X-Locale", description = "Resolved locale",
                                    schema = @Schema(type = "string", example = "fr")),
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = BrandRankingDto.class))),
                    @ApiResponse(responseCode = "400", description = "Missing verticalId"),
                    @ApiResponse(responseCode = "404", description = "Unknown or disabled category, or feature "
                            + "disabled"),
                    @ApiResponse(responseCode = "500", description = "Brand scores unavailable")
            })
    public ResponseEntity<BrandRankingDto> ranking(@RequestParam(name = "verticalId") String verticalId,
            @RequestParam(name = "domainLanguage") DomainLanguage domainLanguage) {
        if (!properties.isEnabled()) {
            return ResponseEntity.notFound().build();
        }
        LOGGER.info("Entering ranking(verticalId={}, domainLanguage={})", verticalId, domainLanguage);
        return brandPageService.ranking(verticalId, domainLanguage)
                .map(ranking -> ResponseEntity.ok().cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                        .header("X-Locale", domainLanguage.languageTag()).body(ranking))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
