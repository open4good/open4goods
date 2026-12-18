package org.open4goods.nudgerfrontapi.controller.api;

import org.open4goods.model.RolesConstants;
import org.open4goods.nudgerfrontapi.dto.metriks.MetriksResponse;
import org.open4goods.nudgerfrontapi.service.css.CssMetriksService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Hidden;

/**
 * Metriks endpoints of front-api (GOU-4498), read by the Metriks collector of open4goods-config with the Metriks key
 * ({@code front.security.metriks-key}, {@code ROLE_METRIKS} only, see {@code MetriksKeyFilter}). Schema 2.0 events,
 * same shape as api's {@code /api/metriks/*}.
 * <p>
 * Machine endpoint, not used by the Nuxt frontend: {@link Hidden} keeps it out of the {@code front} OpenAPI contract
 * the frontend client is generated from, which is why it takes no {@code domainLanguage} and is not open to
 * {@code ROLE_FRONTEND} or {@code ROLE_EDITOR} (front-api AGENTS.md rules for frontend endpoints).
 */
@RestController
@RequestMapping("/api/metriks")
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_METRIKS + "')")
@Hidden
public class MetriksController {

    private static final Logger LOGGER = LoggerFactory.getLogger(MetriksController.class);

    private final CssMetriksService cssMetriksService;

    /**
     * @param cssMetriksService builds the CSS events from the persisted files
     */
    public MetriksController(CssMetriksService cssMetriksService) {
        this.cssMetriksService = cssMetriksService;
    }

    /**
     * Google CSS eligibility (last persisted dry run report) and synchronisation (state file, runs of the last 24 h).
     * Always 200: a missing report or a disabled synchronisation gives {@code ok} events marked in
     * {@code params.state}, a file that cannot be read gives {@code error} events with a fixed message. Aggregates
     * only, never a GTIN.
     *
     * @return the schema 2.0 response, never cached
     */
    @GetMapping("/css")
    public ResponseEntity<MetriksResponse> css() {
        LOGGER.info("Entering MetriksController.css()");
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(cssMetriksService.collect());
    }
}
