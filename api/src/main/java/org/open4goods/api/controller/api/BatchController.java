package org.open4goods.api.controller.api;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.time.Instant;

import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.BatchStatus;
import org.open4goods.api.services.DatasourcePurgeScope;
import org.open4goods.api.services.DatasourcePurgeService;
import org.open4goods.api.services.DatasourcePurgeStatus;
import org.open4goods.api.services.OnDemandBatchStatus;
import org.open4goods.api.services.ResourceCleanupMode;
import org.open4goods.api.services.ResourceCleanupStatus;
import org.open4goods.model.RolesConstants;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.services.prompt.dto.openai.BatchJobResponse;
import org.open4goods.services.prompt.service.BatchPromptService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.info.GitProperties;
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
import jakarta.validation.constraints.NotBlank;

/**
 * Admin endpoints for batch operations (full-scan reprocessing, cleanup, AI batch job status).
 * Scoring runs only within the batch; on-demand aggregation without scoring is in {@link AggregationController}.
 */
@RestController
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_ADMIN + "')")
@Tag(name = "Batch", description = "Trigger the full scoring and aggregation batch pipeline, data-cleanup routines, "
        + "and monitor AI (OpenAI) batch job status. "
        + "Aggregation without scoring is in the Aggregation group.")
public class BatchController {

    private final VerticalsConfigService verticalConfigService;
    private final AggregationFacadeService aggregationFacadeService;
    private final BatchService batchService;
    private final BatchPromptService batchPromptService;
    private final DatasourcePurgeService datasourcePurgeService;
    private final ObjectProvider<GitProperties> gitProperties;

    public BatchController(BatchService batchService,
                           AggregationFacadeService aggregationFacadeService,
                           VerticalsConfigService verticalsConfigService,
                           BatchPromptService batchPromptService,
                           DatasourcePurgeService datasourcePurgeService,
                           ObjectProvider<GitProperties> gitProperties) {
        this.verticalConfigService = verticalsConfigService;
        this.aggregationFacadeService = aggregationFacadeService;
        this.batchService = batchService;
        this.batchPromptService = batchPromptService;
        this.datasourcePurgeService = datasourcePurgeService;
        this.gitProperties = gitProperties;
    }

    @PostMapping("/batch/clean-resources")
    @Operation(
            summary = "Run resource garbage collection",
            description = "Scans the product resource shards of the cache folder and classifies files no longer "
                    + "referenced by any product document in Elasticsearch. Foreign caches sharing the same root "
                    + "(favicons, remote files, geocode, batch-ia, Icecat) are never considered. "
                    + "The run aborts without touching a single file if the product stream comes back short of the "
                    + "configured safety floor. Defaults to DRY_RUN, which only reports: run it in that mode first and "
                    + "check the report (GET /batch/clean-resources) before switching to MOVE or DELETE. The run is asynchronous: this call answers 202 immediately.")
    @ApiResponse(responseCode = "202", description = "Cleanup started in the background (or already running: current status returned)")
    public ResponseEntity<ResourceCleanupStatus> cleanOrphanResources(
            @RequestParam(defaultValue = "DRY_RUN") ResourceCleanupMode mode) {
        return ResponseEntity.accepted().body(batchService.startCleanOrphanResources(mode));
    }

    @GetMapping("/batch/clean-resources")
    @Operation(
            summary = "Status and report of the resource garbage collection",
            description = "Returns IDLE, RUNNING, COMPLETED (with the report) or FAILED for the current or last "
                    + "clean-resources run. The run itself executes in the background.")
    @ApiResponse(responseCode = "200", description = "Current status")
    public ResourceCleanupStatus cleanOrphanResourcesStatus() {
        return batchService.getCleanupStatus();
    }

    @PostMapping("/batch/purge-resources-deletion-folder")
    @Operation(
            summary = "Purge the resource deletion folder",
            description = "Deletes for real the files parked in the deletion folder by a MOVE run, once they are older "
                    + "than the configured retention. Moving between two folders of the same filesystem frees no space, "
                    + "so this is the step that actually reclaims disk.")
    @ApiResponse(responseCode = "200", description = "Deletion folder purged, returns the number of bytes reclaimed")
    public long purgeResourcesDeletionFolder() {
        return batchService.purgeDeletionFolder();
    }

    @PostMapping("/batch/purge-datasource")
    @Operation(
            summary = "Purge the data of a retired datasource from the product index",
            description = "Scans the whole product index by pages and removes, from every product holding data of the "
                    + "datasource in the scope, its offers (price.offers), then recomputes the best offer, the offers "
                    + "count and the offer conditions from the remaining offers. scope=OFFERS (default, the least "
                    + "destructive) removes only the offers: it reads only the prices, writes only price and "
                    + "offersCount by partial updates, and keeps the attribute sources, descriptions, categories, brand "
                    + "aliases and datasource codes of the datasource. scope=ALL also removes the datasource code, brand "
                    + "alias, categories, description and attribute sources, and stores the complete product. Data of "
                    + "other datasources is never removed, and a product without data of the datasource in the scope is "
                    + "never written, so a second run touches nothing. Defaults to dryRun=true, which only counts the "
                    + "products and offers concerned and returns example GTINs: run it first and check the report "
                    + "(GET /batch/purge-datasource) before running with dryRun=false. The run is asynchronous: this "
                    + "call answers 202 immediately.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Purge started in the background (or already running: current status returned)"),
            @ApiResponse(responseCode = "400", description = "Missing or blank datasource, or unknown scope")
    })
    public ResponseEntity<DatasourcePurgeStatus> purgeDatasource(
            @Parameter(description = "Exact datasource name, as stored in price.offers[].datasourceName and in the "
                    + "datasourceCodes keys (the 'name' of the datasource YAML, e.g. 'rakuten.com'), not the YAML file name",
                    required = true)
            @RequestParam @NotBlank final String datasource,
            @Parameter(description = "OFFERS (default): only the offers of the datasource. ALL: also every other piece "
                    + "of data of the datasource (product sheet data)")
            @RequestParam(defaultValue = "OFFERS") final DatasourcePurgeScope scope,
            @Parameter(description = "When true (default), nothing is written")
            @RequestParam(defaultValue = "true") final boolean dryRun) {
        return ResponseEntity.accepted().body(datasourcePurgeService.start(datasource, scope, dryRun));
    }

    @GetMapping("/batch/purge-datasource")
    @Operation(
            summary = "Status and report of the datasource purge",
            description = "Returns IDLE, RUNNING (with the counters of the last progress step), COMPLETED (with the "
                    + "report: scanned, touched and saved products, removed offers, example GTINs), FAILED or INTERRUPTED "
                    + "for the current or last purge-datasource run, with its datasource, scope and dryRun. The status is persisted in a JSON file and read back "
                    + "at startup: a run still RUNNING when the api stopped is reported INTERRUPTED with its last counters "
                    + "(lastProgressAt). It is never resumed; a new POST starts a new run.")
    @ApiResponse(responseCode = "200", description = "Current status")
    public DatasourcePurgeStatus purgeDatasourceStatus() {
        return datasourcePurgeService.getStatus();
    }

    @PostMapping("/batch")
    @Operation(
            summary = "Run the full batch pipeline",
            description = "Executes scoring, aggregation and AI completion batch in the same order as the nightly "
                    + "@Scheduled run. Use this to trigger a full refresh outside the normal schedule "
                    + "(e.g. after a major configuration change or a manual data import). "
                    + "Prefer /batch/{vertical} to limit the scope to a single category. A single batch runs at a time, "
                    + "complete or of one vertical.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Full batch pipeline completed"),
            @ApiResponse(responseCode = "409", description = "A batch already runs, nothing is started: the detail of the "
                    + "problem names it")
    })
    public void batch() throws InvalidParameterException, IOException, InterruptedException {
        batchService.batch();
    }

    @PostMapping("/batch/{vertical}")
    @Operation(
            summary = "Run the full batch pipeline for a specific vertical",
            description = "Runs the 13:00 batch for the named vertical only: loads the products assigned to it, "
                    + "completes (resources, Icecat, EPREL, Wikidata), aggregates and scores them, runs the "
                    + "ImpactScore checks, then queues them for full indexation with the newest realtime offers. "
                    + "No feed is fetched. This is the on-demand way to recompute the scores of a vertical. A "
                    + "single batch runs at a time, complete or of one vertical; the 13:00 batch waits for the end of this "
                    + "one. It reads again what was in the full indexation queue when it started: it first waits until "
                    + "these products are written and visible to the searches, and does not run (FAILED) when they are not in "
                    + "time. The run is asynchronous: this call answers 202 immediately, with the runId of the run. Its end "
                    + "and its outcome are given by GET /batch/status.")
    @ApiResponses({
            @ApiResponse(responseCode = "202", description = "Batch started in the background: its RUNNING state, with its runId"),
            @ApiResponse(responseCode = "404", description = "Vertical not found"),
            @ApiResponse(responseCode = "409", description = "A batch already runs, nothing is started: the detail of the "
                    + "problem names it")
    })
    public ResponseEntity<OnDemandBatchStatus> batchVertical(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop', 'air-conditioner')", required = true)
            @PathVariable @NotBlank final String vertical,
            @Parameter(description = "When true, EPREL is first searched again for every product with offers of the "
                    + "vertical, whatever the date of its last search, and these products are written before the batch "
                    + "loads them. The batch does not run if this replay fails")
            @RequestParam(defaultValue = "false") final boolean eprelReplay) throws ResourceNotFoundException {
        return ResponseEntity.accepted()
                .body(batchService.startBatch(KnownVertical.of(verticalConfigService, vertical), eprelReplay));
    }

    @GetMapping("/batch/status")
    @Operation(
            summary = "Batch in progress, and outcome of the last batch started for one vertical",
            description = "Returns the full SHA and the start time of the running api, the name of the batch in progress "
                    + "(complete ones included), and in lastRun the current or last POST /batch/{vertical}: IDLE, RUNNING, "
                    + "COMPLETED, NOT_INDEXED (scoring failure or blocking ImpactScore check) or FAILED. A final state is "
                    + "given once the products are written and another batch can start. The state is in memory: after a "
                    + "restart, or once another vertical is started, the runId is no longer there. Null fields and empty "
                    + "lists are left out.")
    @ApiResponse(responseCode = "200", description = "Current status")
    public BatchStatus batchStatus() {
        // The last run first: once it is over, the batch in progress is another one
        OnDemandBatchStatus lastRun = batchService.getOnDemandStatus();
        GitProperties git = gitProperties.getIfAvailable();
        return new BatchStatus(git == null ? null : git.getCommitId(),
                Instant.ofEpochMilli(ManagementFactory.getRuntimeMXBean().getStartTime()), batchService.runningBatch(),
                lastRun);
    }

    @GetMapping("/batch/ai-job/{jobId}/status")
    @Operation(
            summary = "Check the status of an AI batch job",
            description = "Queries the AI provider (OpenAI Batch API) for the current status of the batch job "
                    + "identified by jobId. Returns a BatchJobResponse containing status, "
                    + "progress counters and result file references when the job has completed.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Batch job status returned"),
            @ApiResponse(responseCode = "404", description = "No batch job found for the given jobId")
    })
    public BatchJobResponse checkAiBatchJobStatus(
            @Parameter(description = "AI provider batch job identifier as returned by the review or scoring batch submission endpoint", required = true)
            @PathVariable String jobId) {
        return batchPromptService.checkStatus(jobId);
    }
}
