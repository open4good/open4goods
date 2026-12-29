package org.open4goods.api.controller.api;

import java.util.List;

import org.open4goods.api.services.brandsites.BrandSiteSessionService;
import org.open4goods.api.services.brandsites.BrandSiteSessionService.BrandStatus;
import org.open4goods.model.RolesConstants;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.services.brandsites.model.BrandSiteState;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Admin endpoints of the brand sites reader (ADR 0028, GOU-5534).
 */
@RestController
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_ADMIN + "')")
@Tag(name = "Brand sites", description = "Read the product pages of the brand sites into the brand-sites store, and "
		+ "read the state and the last report of each brand.")
public class BrandSiteController {

	private final BrandSiteSessionService sessionService;

	public BrandSiteController(BrandSiteSessionService sessionService) {
		this.sessionService = sessionService;
	}

	@PostMapping("/brand-sites/{brand}/read")
	@Operation(summary = "Run a reading session of a brand site",
			description = "Reads robots.txt, the sitemap and the pages due of the brand, one request per second at "
					+ "most, into <root-folder>/brand-sites/<brand>/. Writes no product. Needs "
					+ "brand-sites.<brand>.enabled. Sessions run one at a time: this call answers 202 once queued; "
					+ "read the report with GET /brand-sites.")
	@ApiResponses({
			@ApiResponse(responseCode = "202", description = "Session queued"),
			@ApiResponse(responseCode = "400", description = "The brand is disabled"),
			@ApiResponse(responseCode = "404", description = "No brand-sites file for this brand"),
			@ApiResponse(responseCode = "409", description = "A session of this brand is already queued or running") })
	public ResponseEntity<Void> read(@Parameter(description = "Brand identifier, e.g. bosch") @PathVariable String brand)
			throws ResourceNotFoundException {
		if (!sessionService.isKnown(brand)) {
			throw new ResourceNotFoundException("No brand-sites file for brand " + brand);
		}
		if (!sessionService.isEnabled(brand)) {
			return ResponseEntity.badRequest().build();
		}
		return ResponseEntity.status(sessionService.submit(brand) ? HttpStatus.ACCEPTED : HttpStatus.CONFLICT).build();
	}

	@PostMapping("/brand-sites/{brand}/enable")
	@Operation(summary = "Enable a suspended brand again",
			description = "Clears the suspension and the refusal counters, after a person checked the site and the "
					+ "reader. The next session is a full reading.")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "State after the change"),
			@ApiResponse(responseCode = "404", description = "No brand-sites file for this brand") })
	public BrandSiteState enableAgain(
			@Parameter(description = "Brand identifier, e.g. bosch") @PathVariable String brand)
			throws ResourceNotFoundException {
		if (!sessionService.isKnown(brand)) {
			throw new ResourceNotFoundException("No brand-sites file for brand " + brand);
		}
		return sessionService.enableAgain(brand);
	}

	@GetMapping("/brand-sites")
	@Operation(summary = "Brand sites: settings, state and last report",
			description = "For each brand with a file: enabled, cron, run state (QUEUED, RUNNING or null), stored state "
					+ "(refused sessions, probe, suspension, last session) and the report of the last session.")
	@ApiResponse(responseCode = "200", description = "Brands")
	public List<BrandStatus> brands() {
		return sessionService.statuses();
	}
}
