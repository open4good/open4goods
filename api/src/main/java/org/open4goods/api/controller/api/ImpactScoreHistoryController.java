package org.open4goods.api.controller.api;

import java.io.IOException;

import org.open4goods.api.services.ImpactScoreHistoryIndexer;
import org.open4goods.model.RolesConstants;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Admin endpoint of the index of the ImpactScore history (GOU-5827), derived from the daily files.
 */
@RestController
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_ADMIN + "')")
@Tag(name = "ImpactScore history", description = "Index of the weekly ImpactScore points of each product")
public class ImpactScoreHistoryController {

	private final ImpactScoreHistoryIndexer indexer;

	public ImpactScoreHistoryController(ImpactScoreHistoryIndexer indexer) {
		this.indexer = indexer;
	}

	@PostMapping("/batch/impactscore-history/rebuild")
	@Operation(summary = "Rebuild the index of the ImpactScore history",
			description = "Drops the impactscore-history index and writes it again from all the daily files of the "
					+ "history folder. The product pages show no history until the end. Useful after a change of the "
					+ "mapping or an import of older files; each batch already updates the products of its vertical. "
					+ "Answers at the end, with the number of verticals, files and products.")
	@ApiResponses({
			@ApiResponse(responseCode = "200", description = "Index rebuilt"),
			@ApiResponse(responseCode = "500", description = "A daily file cannot be read, its name is in the logs: the "
					+ "index is incomplete")
	})
	public ImpactScoreHistoryIndexer.Rebuild rebuild() throws IOException {
		return indexer.rebuild();
	}
}
