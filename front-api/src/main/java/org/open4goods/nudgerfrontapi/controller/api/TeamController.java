package org.open4goods.nudgerfrontapi.controller.api;

import org.open4goods.model.RolesConstants;
import org.open4goods.model.constants.CacheConstants;
import org.open4goods.nudgerfrontapi.config.properties.TeamProperties;
import org.open4goods.nudgerfrontapi.controller.CacheControlConstants;
import org.open4goods.model.localization.Edition;
import org.springframework.cache.annotation.Cacheable;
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
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Public controller exposing the eco-nudger team roster for the frontend.
 */
@RestController
@RequestMapping("/team")
@Validated
@PreAuthorize("hasAnyAuthority('" + RolesConstants.ROLE_FRONTEND + "', '" + RolesConstants.ROLE_EDITOR + "')")
@Tag(name = "Team", description = "Nudger team exposed to the frontend")
public class TeamController {

    private final TeamProperties teamProperties;

    public TeamController(TeamProperties teamProperties) {
        this.teamProperties = teamProperties;
    }

    /**
     * Expose the static team roster.
     *
     * @param edition edition of the site
     * @return configured team roster
     */
    @GetMapping
    @Operation(
            summary = "Get eco-nudger team roster",
            description = "Return the configured list of core team members and contributors.",
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Team roster returned",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = TeamProperties.class))),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    @Cacheable(cacheNames = CacheConstants.FOREVER_LOCAL_CACHE_NAME, keyGenerator = CacheConstants.KEY_GENERATOR)
    public ResponseEntity<TeamProperties> team(@RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.ONE_HOUR_PUBLIC_CACHE)
                .body(teamProperties);
    }
}
