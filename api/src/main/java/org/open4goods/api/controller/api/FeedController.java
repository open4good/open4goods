package org.open4goods.api.controller.api;

import java.util.List;
import java.util.Map;

import org.open4goods.api.dto.FeedReadJournalReport;
import org.open4goods.api.dto.GroupExpiryReport;
import org.open4goods.api.dto.LineRegistryPassReport;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.FeedLineRegistryService;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.FeedReadSweepService;
import org.open4goods.commons.model.dto.api.IndexationResponse;
import org.open4goods.model.RolesConstants;
import org.open4goods.services.feedservice.model.QueuedFeedSummary;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.constraints.NotBlank;

/**
 * Admin endpoints for triggering feed fetching and monitoring the indexation queue.
 * Affiliation program/promotion/transaction data is in {@link AffiliationController}.
 */
@RestController
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_ADMIN + "')")
@Tag(name = "Feeds", description = "Manually trigger feed fetching and inspect the indexation queue. "
        + "Feeds can be triggered globally or filtered by provider, feed key, datasource name or URL.")
public class FeedController {

    private final FeedIndexingService feedIndexingService;
    private final BatchService batchService;
    private final FeedService feedService;
    private final FeedReadJournalService feedReadJournalService;
    /** Sweep of the offers by feed read (GOU-4803), absent in off. */
    private final ObjectProvider<FeedReadSweepService> feedReadSweepService;
    /** Registry of the feed lines read (GOU-5704). */
    private final FeedLineRegistryService feedLineRegistryService;

    public FeedController(BatchService batchService, FeedIndexingService feedIndexingService, FeedService feedService,
            FeedReadJournalService feedReadJournalService, ObjectProvider<FeedReadSweepService> feedReadSweepService,
            FeedLineRegistryService feedLineRegistryService) {
        this.batchService = batchService;
        this.feedIndexingService = feedIndexingService;
        this.feedService = feedService;
        this.feedReadJournalService = feedReadJournalService;
        this.feedReadSweepService = feedReadSweepService;
        this.feedLineRegistryService = feedLineRegistryService;
    }

    @PostMapping("/feeds")
    @Operation(
            summary = "Trigger indexation of all feeds",
            description = "Fetches and indexes all registered product feeds from all active providers, "
                    + "or from a single provider when the optional provider parameter is supplied. "
                    + "Returns an IndexationResponse immediately; the actual fetch runs asynchronously.")
    @ApiResponse(responseCode = "200", description = "Feed indexation triggered; response contains request metadata")
    public IndexationResponse indexFeeds(
            @Parameter(description = "Provider key to restrict fetching to a single network (e.g. 'awin', 'tradetracker'). "
                    + "When omitted, all active providers are triggered.")
            @RequestParam(required = false) final String provider) {
        batchService.fetchFeeds(provider);
        return new IndexationResponse();
    }

    @GetMapping("/feed/queue")
    @Operation(
            summary = "Inspect the feed indexation queue",
            description = "Returns the datasources waiting in the feed indexation queue, in queue order (the feeds being "
                    + "read are no longer queued): datasource configuration name, key of each feed URL (datasource "
                    + "configuration, then scheme, host and a hash of the URL, as in /feeds/reads) and date queued in "
                    + "milliseconds. Never a feed URL, which can carry an API key.")
    @ApiResponse(responseCode = "200", description = "Datasources waiting in the feed indexation queue")
    public List<QueuedFeedSummary> getQueue() {
        return feedIndexingService.queuedFeeds();
    }

    @GetMapping("/feeds/reads")
    @Operation(
            summary = "Read the feed read journal",
            description = "Returns, per feed URL, its last read (start, end, outcome OK / FAILED / INTERRUPTED, lines read, "
                    + "offers indexed; outcome null while it runs) and its last OK reads, newest first, with the time "
                    + "between the starts of its two last OK reads (okGapMs), the largest such time over its kept OK "
                    + "reads (maxOkGapMs) and the time since the start of its last OK read (lastOkAgeMs); the journal "
                    + "gives the largest maxOkGapMs and lastOkAgeMs with their feed, and the last feed passes of each "
                    + "datasource configuration (passes: start and feeds to read; a read carries the start of its pass "
                    + "in passStartedAt, absent for a feed read by hand; importedAt is the last import of the feed "
                    + "by its network, absent when unknown (GOU-5190); incompleteBy is the first cause that keeps a pass "
                    + "incomplete). Dates and durations are in "
                    + "milliseconds. A feed is identified by its key: datasource configuration, then scheme, host and a "
                    + "hash of the URL, never the URL itself.")
    @ApiResponse(responseCode = "200", description = "Feed read journal, sorted by feed key")
    public FeedReadJournalReport feedReads() {
        return feedReadJournalService.report();
    }

    @GetMapping("/feeds/expiry")
    @Operation(
            summary = "Read the last sweep of each merchant by the expiry of offers by feed read",
            description = "GOU-4803, GOU-4952. Per datasource configuration (all the feeds of a merchant), its last sweep, "
                    + "kept across restarts, after a feed pass read all its feeds (api.offer-expiry.by-feed-read dry-run or on): "
                    + "date before which its offers have expired (expiredBefore), products and offers within 48 h, offers "
                    + "seen before that date (expired; those shown on the site), offers shown that a rule by feed would "
                    + "have made disappear although another feed of the merchant gives them (movedShown), products "
                    + "written, unchanged and failed in mode on, and how many products left without offer at the previous "
                    + "sweep got one again (cameBack). incompletePasses counts, by cause, the last passes that made nothing "
                    + "expire (RESTART, READ_FAILED, BATCH_FAILED, SETTLE_TIMEOUT, VOLUME_DROP, NO_REFERENCE, "
                    + "NOT_EXHAUSTIVE, NO_URL, "
                    + "NOT_READ); a merchant never swept only has them. Empty in off.")
    @ApiResponse(responseCode = "200", description = "Last sweep of each datasource configuration, sorted by name")
    public List<GroupExpiryReport> feedExpiry() {
        FeedReadSweepService sweep = feedReadSweepService.getIfAvailable();
        return sweep == null ? List.of() : sweep.report();
    }

    @GetMapping("/feeds/line-registry")
    @Operation(
            summary = "Read the measures of the feed line registry",
            description = "GOU-5704, ADR 0030. Per datasource configuration, its last runs (a feed pass, or a read outside "
                    + "a pass), newest first, kept across restarts (feed.indexation.line-registry measure): lines identical "
                    + "to the previous read, changed, added, absent and refused; identical lines in one of our categories; "
                    + "GTINs with several lines, in the group and in another group of the same datasource, and those of "
                    + "them partly changed; files the network did not import again since their previous read; columns "
                    + "that differ most on a bounded sample; time spent and size of the state file. Lines are counted by "
                    + "distinct fingerprint of a GTIN. Empty in off. The offers sent to indexation never depend on it.")
    @ApiResponse(responseCode = "200", description = "Last runs of each datasource configuration, sorted by name")
    public Map<String, List<LineRegistryPassReport>> feedLineRegistry() {
        return feedLineRegistryService.reports();
    }

    @DeleteMapping("/feeds/line-registry/{datasourceConfigName}")
    @Operation(
            summary = "Reset the feed line registry of a datasource configuration",
            description = "GOU-5704. Removes the state, the runs not committed, the sample and the reports of the group: its "
                    + "next read is compared to nothing. A purge of a datasource does the same for each of its groups.")
    @ApiResponse(responseCode = "200", description = "True when something was removed, false when the group held nothing")
    public boolean resetFeedLineRegistry(
            @Parameter(description = "Datasource configuration, e.g. darty.com.yml", required = true)
            @PathVariable @NotBlank final String datasourceConfigName) {
        return feedLineRegistryService.reset(datasourceConfigName);
    }

    @PostMapping("/feeds/by-key")
    @Operation(
            summary = "Trigger feeds matching a given feed key",
            description = "Fetches and indexes only the feeds whose key matches the supplied feedKey string. "
                    + "Feed keys are logical identifiers defined in the datasource configuration YAML (e.g. 'rakuten-fr'). "
                    + "The offers read replace those of the same feed only when api.offer-expiry.by-feed-read is dry-run "
                    + "or on; in off, they compete with the older ones, as those of a new pass. "
                    + "Optionally restrict to a single provider.")
    @ApiResponse(responseCode = "200", description = "Matching feeds triggered for indexation")
    public void feedByKey(
            @Parameter(description = "Feed key as defined in the datasource configuration", required = true)
            @RequestParam @NotBlank final String feedKey,
            @Parameter(description = "Provider key to further restrict results (optional)")
            @RequestParam(required = false) final String provider) {
        batchService.fetchFeedsByKey(feedKey, provider);
    }

    @PostMapping("/feeds/by-datasource")
    @Operation(
            summary = "Trigger feeds matching a datasource name",
            description = "Fetches and indexes only the feeds belonging to the datasource/provider whose registered name "
                    + "matches the supplied datasourceName. Useful when a specific provider's configuration has been "
                    + "updated and only those feeds need to be refreshed.")
    @ApiResponse(responseCode = "200", description = "Matching feeds triggered for indexation")
    public void feedByDatasourceName(
            @Parameter(description = "Registered datasource name (as it appears in /datasources)", required = true)
            @RequestParam @NotBlank final String datasourceName,
            @Parameter(description = "Provider key to further restrict results (optional)")
            @RequestParam(required = false) final String provider) {
        batchService.fetchFeedsByDatasourceName(datasourceName, provider);
    }

    @PostMapping("/feeds/by-url")
    @Operation(
            summary = "Trigger feeds matching a URL pattern",
            description = "Fetches and indexes only the feeds whose configured URL matches or contains the supplied "
                    + "url string. Useful for triggering a single known feed when its exact key is not remembered.")
    @ApiResponse(responseCode = "200", description = "Matching feeds triggered for indexation")
    public void feedByUrl(
            @Parameter(description = "URL string (or substring) to match against registered feed URLs", required = true)
            @RequestParam @NotBlank final String url,
            @Parameter(description = "Provider key to further restrict results (optional)")
            @RequestParam(required = false) final String provider) {
        batchService.fetchFeedsByUrl(url, provider);
    }
}
