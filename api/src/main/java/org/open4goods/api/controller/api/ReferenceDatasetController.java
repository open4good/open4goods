package org.open4goods.api.controller.api;

import java.util.List;

import org.open4goods.api.services.reference.LaptopCoverageService;
import org.open4goods.api.services.reference.ReferenceProjectionService;
import org.open4goods.api.services.reference.ReferenceProjectionService.SourceStatus;
import org.open4goods.model.RolesConstants;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.services.referencedatasets.config.yml.ReferenceDatasetsProperties;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Admin endpoints of the reference sources projection (P0-5, GOU-3308).
 */
@RestController
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_ADMIN + "')")
@Tag(name = "Reference datasets", description = "Project the open reference datasets (data.gouv indices...) onto "
		+ "existing products, and read the reports of the last passes.")
public class ReferenceDatasetController {

	private final ReferenceProjectionService projectionService;
	private final ReferenceDatasetsProperties properties;
	private final LaptopCoverageService laptopCoverageService;

	public ReferenceDatasetController(ReferenceProjectionService projectionService,
			ReferenceDatasetsProperties properties, LaptopCoverageService laptopCoverageService) {
		this.projectionService = projectionService;
		this.properties = properties;
		this.laptopCoverageService = laptopCoverageService;
	}

	@PostMapping("/reference-datasets/{id}/project")
	@Operation(summary = "Run a projection pass of a reference source",
			description = "Downloads and reads the source, diffs it against its state snapshot and projects the new, "
					+ "changed and pending records onto existing products (ENRICH_EXISTING, attributes only). "
					+ "Defaults to dryRun=true, which matches and counts without writing products nor the snapshot. "
					+ "A pass without dry run needs the source enabled. Passes run one at a time: this call answers "
					+ "202 once queued; read the report with GET /reference-datasets.")
	@ApiResponses({
			@ApiResponse(responseCode = "202", description = "Pass queued"),
			@ApiResponse(responseCode = "400", description = "Pass without dry run on a disabled source"),
			@ApiResponse(responseCode = "404", description = "No provider for this source"),
			@ApiResponse(responseCode = "409", description = "A pass of this source is already queued or running") })
	public ResponseEntity<Void> project(
			@Parameter(description = "Source identifier, e.g. fr-indice-durabilite") @PathVariable String id,
			@Parameter(description = "When true (default), nothing is written") @RequestParam(defaultValue = "true") boolean dryRun)
			throws ResourceNotFoundException {
		if (!projectionService.hasProvider(id)) {
			throw new ResourceNotFoundException("No reference source " + id);
		}
		if (!dryRun && !properties.source(id).isEnabled()) {
			return ResponseEntity.badRequest().build();
		}
		return ResponseEntity.status(projectionService.submit(id, dryRun) ? HttpStatus.ACCEPTED : HttpStatus.CONFLICT)
				.build();
	}

	@GetMapping("/reference-datasets")
	@Operation(summary = "Reference sources: settings, state and last reports",
			description = "For each source with a provider: enabled, cron, projection mode, project whitelist, state "
					+ "(IDLE, QUEUED, RUNNING) and the last 5 pass reports, newest first (kept in memory until the api "
					+ "restarts).")
	@ApiResponse(responseCode = "200", description = "Sources")
	public List<SourceStatus> sources() {
		return projectionService.statuses();
	}

	@PostMapping("/reference-datasets/laptop-coverage")
	@Operation(summary = "Run the coverage report of the laptop registries (P0-12, GOU-3861)",
			description = "Reads the laptops with an offer (vertical laptop, by pages) and the TCO Certified, ENERGY STAR "
					+ "and EPEAT files of the report folder, links them by family and counts, by brand and registry, "
					+ "products with a key, linked products, ambiguities and conflicts, with 20 sample links per "
					+ "registry. Writes nothing. Answers 202 once started; read the report with GET.")
	@ApiResponses({
			@ApiResponse(responseCode = "202", description = "Run started"),
			@ApiResponse(responseCode = "409", description = "A run is going on") })
	public ResponseEntity<Void> laptopCoverage() {
		return ResponseEntity.status(laptopCoverageService.submit() ? HttpStatus.ACCEPTED : HttpStatus.CONFLICT).build();
	}

	@GetMapping("/reference-datasets/laptop-coverage")
	@Operation(summary = "State and last report of the laptop registries coverage",
			description = "Whether a run is going on, and the last report, kept in memory until the api restarts.")
	@ApiResponse(responseCode = "200", description = "State and last report")
	public LaptopCoverageService.Status laptopCoverageStatus() {
		return laptopCoverageService.status();
	}
}
