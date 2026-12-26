package org.open4goods.nudgerfrontapi.controller.api;

import java.util.List;

import org.open4goods.model.RolesConstants;
import org.open4goods.nudgerfrontapi.config.properties.EcosystemPartnersProperties;
import org.open4goods.nudgerfrontapi.config.properties.MentorPartnersProperties;
import org.open4goods.nudgerfrontapi.controller.CacheControlConstants;
import org.open4goods.nudgerfrontapi.dto.partner.AffiliationPartnerDto;
import org.open4goods.nudgerfrontapi.dto.partner.StaticPartnerDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.nudgerfrontapi.service.AffiliationPartnerService;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.enums.ParameterIn;
import io.swagger.v3.oas.annotations.media.ArraySchema;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * REST controller exposing affiliation partners consumed by the nudger frontend.
 */
@RestController
@RequestMapping("/partners")
@Validated
@PreAuthorize("hasAnyAuthority('" + RolesConstants.ROLE_FRONTEND + "', '" + RolesConstants.ROLE_EDITOR + "')")
@Tag(name = "Partner", description = "Expose partner directories consumed by the eco-nudger frontend.")
public class PartnerController {

    private final AffiliationPartnerService affiliationPartnerService;
    private final EcosystemPartnersProperties ecosystemPartnersProperties;
    private final MentorPartnersProperties mentorPartnersProperties;

    public PartnerController(AffiliationPartnerService affiliationPartnerService,
            EcosystemPartnersProperties ecosystemPartnersProperties,
            MentorPartnersProperties mentorPartnersProperties) {
        this.affiliationPartnerService = affiliationPartnerService;
        this.ecosystemPartnersProperties = ecosystemPartnersProperties;
        this.mentorPartnersProperties = mentorPartnersProperties;
    }

    /**
     * List the affiliation partners of the market of the edition.
     *
     * @param edition edition of the site
     * @return affiliation partner list enriched with computed assets
     */
    @GetMapping("/affiliation")
    @Operation(
            summary = "List affiliation partners",
            description = "Return the affiliation partners of the market of the edition, enriched with front-served logo and "
                    + "favicon URLs. Empty when the market has none.",
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Affiliation partners returned",
                            content = @Content(mediaType = "application/json",
                                    array = @ArraySchema(schema = @Schema(implementation = AffiliationPartnerDto.class)))),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<List<AffiliationPartnerDto>> affiliationPartners(
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        List<AffiliationPartnerDto> partnerDtos = affiliationPartnerService.getPartnerDtos(edition.market());
        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .body(partnerDtos);
    }

    /**
     * List ecosystem partners configured directly from application properties.
     *
     * @param edition edition of the site
     * @return ecosystem partner list enriched with static assets
     */
    @GetMapping("/ecosystem")
    @Operation(
            summary = "List ecosystem partners",
            description = "Return ecosystem partners configured from application properties.",
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Ecosystem partners returned",
                            content = @Content(mediaType = "application/json",
                                    array = @ArraySchema(schema = @Schema(implementation = StaticPartnerDto.class)))),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<List<StaticPartnerDto>> ecosystemPartners(
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        List<StaticPartnerDto> partners = ecosystemPartnersProperties.getPartners().stream()
                .map(partner -> new StaticPartnerDto(partner.getName(), partner.getBlocId(), partner.getUrl(),
                        partner.getImageUrl()))
                .toList();

        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .body(partners);
    }

    /**
     * List mentor partners configured directly from application properties.
     *
     * @param edition edition of the site
     * @return mentor partner list enriched with static assets
     */
    @GetMapping("/mentors")
    @Operation(
            summary = "List mentor partners",
            description = "Return mentor partners configured from application properties.",
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Mentor partners returned",
                            content = @Content(mediaType = "application/json",
                                    array = @ArraySchema(schema = @Schema(implementation = StaticPartnerDto.class)))),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<List<StaticPartnerDto>> mentorPartners(
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        List<StaticPartnerDto> partners = mentorPartnersProperties.getPartners().stream()
                .map(partner -> new StaticPartnerDto(partner.getName(), partner.getBlocId(), partner.getUrl(),
                        partner.getImageUrl()))
                .toList();

        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .body(partners);
    }
}

