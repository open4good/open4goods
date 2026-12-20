package org.open4goods.api.controller.api;

import org.open4goods.api.services.productindex.GlobalReindexService;
import org.open4goods.model.RolesConstants;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Admin endpoint of the clean reindex of the global products index (ADR 0026, section 6), run by Ops with
 * docs/operations/product-index-reindex.md.
 */
@RestController
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_ADMIN + "')")
@Tag(name = "Product index", description = "Clean reindex of the global products index (ADR 0026, section 6)")
public class ProductIndexReindexController {

	private final GlobalReindexService reindexService;

	public ProductIndexReindexController(GlobalReindexService reindexService) {
		this.reindexService = reindexService;
	}

	@PostMapping("/batch/product-index/replay")
	@Operation(summary = "Replay the products written during the copy on the new global index",
			description = "Once the _reindex copy is complete, and before the alias switch: each id recorded in "
					+ "products-next-replay (an update or a delete that missed a product not copied yet) is copied "
					+ "again from the global index, or deleted from products-next when the global index no longer "
					+ "holds it. Runs in the background, the result is logged; products-next-replay/_count is 0 at the "
					+ "end. This call answers 202.")
	@ApiResponses({
			@ApiResponse(responseCode = "202", description = "Replay started"),
			@ApiResponse(responseCode = "409", description = "No reindex configured, or a replay is running")
	})
	public ResponseEntity<Void> replay() {
		if (!reindexService.startReplay()) {
			throw new ResponseStatusException(HttpStatus.CONFLICT,
					"no product-index.reindex-target configured, or a replay is running");
		}
		return ResponseEntity.accepted().build();
	}
}
