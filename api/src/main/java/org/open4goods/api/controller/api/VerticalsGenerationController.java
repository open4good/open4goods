

package org.open4goods.api.controller.api;

import java.io.IOException;
import java.time.LocalDate;
import java.util.List;

import org.open4goods.api.dto.AttributeSuggestionDto;
import org.open4goods.api.dto.CategorySuggestionsDto;
import org.open4goods.api.dto.DatasourceCoverageDto;
import org.open4goods.api.dto.LeakageWarningDto;
import org.open4goods.api.dto.SignificantCategoryDto;
import org.open4goods.api.dto.UnmappedCategoryDto;
import org.open4goods.api.model.VerticalAttributesStats;
import org.open4goods.api.services.VerticalsGenerationService;
import org.open4goods.api.services.impactscore.WeightsProposalService;
import org.open4goods.model.RolesConstants;
import org.open4goods.model.constants.CacheConstants;
import org.open4goods.model.exceptions.ResourceNotFoundException;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.prompt.config.PromptConfig;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.responses.ApiResponses;
import io.swagger.v3.oas.annotations.tags.Tag;

/**
 * Vertical generation and suggestion endpoints. No endpoint writes a YAML file: YAML mutations are performed by
 * agents via their file tools, using the data returned here. The ImpactScore weights vote writes only its proposal
 * files, beside the method in force.
 */
@RestController
@PreAuthorize("hasAuthority('" + RolesConstants.ROLE_ADMIN + "')")
@Tag(name = "Verticals", description = "Generate category mappings, attribute suggestions, scoring config and impact-score "
        + "weights proposals for verticals. No endpoint writes a YAML file; YAML writes are performed by AI agents using "
        + "their file tools. The weights vote writes only its proposal files.")
public class VerticalsGenerationController {

    private final VerticalsGenerationService verticalsGenService;
    private final VerticalsConfigService verticalsConfigService;
    private final WeightsProposalService weightsProposalService;

    public VerticalsGenerationController(VerticalsGenerationService verticalsGenService,
            VerticalsConfigService verticalsConfigService, WeightsProposalService weightsProposalService) {
        this.verticalsGenService = verticalsGenService;
        this.verticalsConfigService = verticalsConfigService;
        this.weightsProposalService = weightsProposalService;
    }

    // -----------------------------------------------------------------------
    // Legacy read-only fragments (YAML strings)
    // -----------------------------------------------------------------------

    @GetMapping(path = "/verticals/{vertical}/attributes")
    @Operation(
            summary = "Attribute coverage stats for a vertical",
            description = "Returns a VerticalAttributesStats object showing, for each product attribute in the vertical, "
                    + "how many products carry a value and the top values observed. "
                    + "Cached for one hour.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Attribute coverage statistics for the vertical"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
    public VerticalAttributesStats generateAttributesCoverage(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical)
            throws ResourceNotFoundException, IOException {
        return verticalsGenService.attributesStats(vertical);
    }

    @GetMapping(path = "/verticals/{vertical}/categories")
    @Operation(
            summary = "Suggested matchingCategories YAML fragment for a vertical",
            description = "Generates a YAML snippet that can be pasted into the vertical's matchingCategories block. "
                    + "Each entry lists a datasource category string with its observed offer count. "
                    + "Only categories with at least minOffersCount offers are included. Cached for one hour.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "YAML fragment string listing candidate matchingCategories entries"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
    public String generateCategoryMappingsFragment(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Minimum number of offers a datasource category must have to be included")
            @RequestParam(defaultValue = "5") Integer minOffersCount)
            throws ResourceNotFoundException, IOException {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        return verticalsGenService.generateMapping(vc, minOffersCount);
    }

    @GetMapping(path = "/verticals/{vertical}/impactscore-criterias")
    @Operation(
            summary = "Available impact-score criteria YAML fragment for a vertical",
            description = "Lists every product attribute that is sufficiently covered in the vertical's product set "
                    + "to be used as an impact-score criterion. Returns a YAML fragment that can be used as input "
                    + "when configuring the impactScore block. Cached for one hour.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "YAML fragment listing available impact-score criteria"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    @Cacheable(keyGenerator = CacheConstants.KEY_GENERATOR, cacheNames = CacheConstants.ONE_HOUR_LOCAL_CACHE_NAME)
    public String generateImpactScoreCriterias(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Minimum percentage of products in the vertical that must carry a value for an attribute to be included")
            @RequestParam(defaultValue = "10") Integer minCoveragePercent)
            throws ResourceNotFoundException, IOException {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        return verticalsGenService.generateAvailableImpactScoreCriteriasFragment(vc, minCoveragePercent);
    }

    @GetMapping(path = "/verticals/{vertical}/nudgetool/compute")
    @Operation(
            summary = "Compute nudge tool score thresholds for a vertical",
            description = "Analyses the current product distribution in the vertical and computes score thresholds "
                    + "and impact subsets for the nudge tool, returning the updated VerticalConfig. "
                    + "No file is written; the caller persists the result to YAML.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "VerticalConfig with computed nudge tool thresholds"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    public VerticalConfig computeNudgeTool(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical)
            throws ResourceNotFoundException, IOException {
        return verticalsGenService.computeNudgeToolThresholds(vertical);
    }

    // -----------------------------------------------------------------------
    // Structured suggestion endpoints (JSON, no disk writes)
    // -----------------------------------------------------------------------

    @GetMapping(path = "/verticals/{vertical}/suggestions/categories")
    @Operation(
            summary = "Category suggestions for a vertical",
            description = "Returns per-datasource category lists derived from indexed products. "
                    + "Use this to assemble the matchingCategories block of a VerticalConfig YAML "
                    + "without server-side file mutations."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Category suggestions grouped by datasource"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    public CategorySuggestionsDto suggestCategories(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Minimum number of offers a datasource category must have to be included")
            @RequestParam(defaultValue = "5") int minOffersCount) throws ResourceNotFoundException {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        if (vc == null) {
            throw new ResourceNotFoundException("Vertical not found: " + vertical);
        }
        return verticalsGenService.suggestCategories(vc, minOffersCount);
    }

    @GetMapping(path = "/verticals/{vertical}/datasources/stats/coverage")
    @Operation(
            summary = "Per-datasource category coverage for a vertical",
            description = "Returns how many products each datasource contributes to the vertical above the minVolume threshold, "
                    + "and which datasource categories are already mapped vs. unmapped.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Per-datasource coverage statistics"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    public List<DatasourceCoverageDto> datasourceCoverage(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Minimum offer volume threshold for a datasource category to be included")
            @RequestParam(defaultValue = "50") int minVolume) {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        if (vc == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vertical not found: " + vertical);
        }
        return verticalsGenService.datasourceCoverage(vc, minVolume);
    }

    @GetMapping(path = "/verticals/{vertical}/datasources/stats/unmapped")
    @Operation(
            summary = "Unmapped datasource category strings observed in a vertical",
            description = "Lists datasource category strings that appear in the vertical's products but are not "
                    + "yet mapped in matchingCategories, sorted by volume. "
                    + "Use this to discover which categories should be added to the vertical YAML.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "List of unmapped datasource category strings with volumes"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    public List<UnmappedCategoryDto> unmappedCategories(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Minimum offer volume threshold to include a category string")
            @RequestParam(defaultValue = "50") int minVolume,
            @Parameter(description = "Maximum number of unmapped category strings to return")
            @RequestParam(defaultValue = "200") int limit) {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        if (vc == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vertical not found: " + vertical);
        }
        return verticalsGenService.unmappedCategories(vc, minVolume, limit);
    }

    @GetMapping(path = "/verticals/{vertical}/datasources/stats/leakage")
    @Operation(
            summary = "Cross-vertical datasource category leakage warnings",
            description = "Detects datasource categories whose products are split across multiple verticals above "
                    + "the leakageThreshold ratio. Leaking categories can cause products to appear in the wrong vertical "
                    + "and should be reviewed or de-duplicated.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "List of leakage warnings for datasource categories shared across verticals"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    public List<LeakageWarningDto> categoryLeakage(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Minimum offer volume for a category to be included in leakage analysis")
            @RequestParam(defaultValue = "50") int minVolume,
            @Parameter(description = "Minimum fraction of a category's products that must appear in another vertical to flag a leakage warning")
            @RequestParam(defaultValue = "0.2") double leakageThreshold) {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        if (vc == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vertical not found: " + vertical);
        }
        return verticalsGenService.categoryLeakage(vertical, minVolume, leakageThreshold);
    }

    @GetMapping(path = "/verticals/{vertical}/datasources/stats/significant")
    @Operation(
            summary = "Most significant datasource category strings for a vertical",
            description = "Returns the datasource category strings with the highest offer volume in the vertical, "
                    + "regardless of whether they are already mapped. Useful for understanding the dominant "
                    + "categories in the current product set.")
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "List of significant datasource category strings sorted by volume"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    public List<SignificantCategoryDto> significantCategories(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Minimum offer volume for a category string to be included")
            @RequestParam(defaultValue = "50") int minVolume,
            @Parameter(description = "Maximum number of entries to return")
            @RequestParam(defaultValue = "50") int limit) {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        if (vc == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Vertical not found: " + vertical);
        }
        return verticalsGenService.significantCategories(vertical, minVolume, limit);
    }

    @GetMapping(path = "/verticals/{vertical}/suggestions/attributes")
    @Operation(
            summary = "Attribute suggestions for a vertical",
            description = "Returns attribute candidates with coverage stats and a ymlExists flag. "
                    + "Use this to assemble the attributes of the matrix matrices/<id>.yml (ADR 0024) "
                    + "without server-side file mutations."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "List of attribute suggestions with coverage and YAML status"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    public List<AttributeSuggestionDto> suggestAttributes(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Minimum percentage of products that must carry this attribute for it to be suggested")
            @RequestParam(defaultValue = "10") int minCoverage,
            @Parameter(description = "Optional substring filter on attribute key name")
            @RequestParam(defaultValue = "") String containing) throws ResourceNotFoundException {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        if (vc == null) {
            throw new ResourceNotFoundException("Vertical not found: " + vertical);
        }
        return verticalsGenService.suggestAttributes(vc, minCoverage, containing);
    }

    // -----------------------------------------------------------------------
    // ImpactScore weights proposals (GOU-5819): written beside the method, never in impactscores/*.yml
    // -----------------------------------------------------------------------

    @GetMapping(path = "/verticals/{vertical}/impactscore/proposal-prompt")
    @Operation(
            summary = "Resolved prompt of the ImpactScore weights proposal (dry run)",
            description = "Returns the resolved impactscore-generation prompt for the active criteria of the vertical, "
                    + "without the excluded ones, and the given candidates, with the JSON schema of the answer, "
                    + "without calling any model."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Resolved PromptConfig"),
            @ApiResponse(responseCode = "400", description = "Unknown candidate, or excluded key that is not active"),
            @ApiResponse(responseCode = "404", description = "Vertical not found")
    })
    public PromptConfig getWeightsProposalPrompt(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Candidate criteria to weight beside the active ones")
            @RequestParam(required = false) List<String> candidates,
            @Parameter(description = "Active criteria to take out of the vote; a key that is not active is refused")
            @RequestParam(required = false) List<String> excluded) throws Exception {
        try {
            return weightsProposalService.resolvePrompt(requireVertical(vertical), candidates, excluded);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }

    @PostMapping(path = "/verticals/{vertical}/impactscore/proposals")
    @Operation(
            summary = "Run the ImpactScore weights vote and write the proposals",
            description = "Asks each model runs times for the weights of the active criteria, "
                    + "without the excluded ones, and the candidates, "
                    + "checks every answer (JSON, criteria, sum, sources, EU texts in force, links, quotes) and writes "
                    + "proposals/{vertical}/{date}-{model}-{n}.json plus {date}-vote.json. Runs already written for "
                    + "that date are kept; incomplete ones are run again. No impactscores/*.yml file is written."
    )
    @ApiResponses({
            @ApiResponse(responseCode = "200", description = "Proposals and vote statistics"),
            @ApiResponse(responseCode = "400", description = "Unknown candidate, or excluded key that is not active: "
                    + "nothing is called"),
            @ApiResponse(responseCode = "404", description = "Vertical not found"),
            @ApiResponse(responseCode = "409", description = "A vote already runs for this vertical, nothing is called")
    })
    public WeightsProposalService.VoteResult runWeightsVote(
            @Parameter(description = "Vertical identifier (e.g. 'tv', 'laptop')", required = true)
            @PathVariable String vertical,
            @Parameter(description = "Candidate criteria to weight beside the active ones")
            @RequestParam(required = false) List<String> candidates,
            @Parameter(description = "Active criteria to take out of the vote; a key that is not active is refused")
            @RequestParam(required = false) List<String> excluded,
            @Parameter(description = "Models as PROVIDER:model (GEMINI, OPEN_AI, CLAUDE_CLI); configured list by default")
            @RequestParam(required = false) List<String> models,
            @Parameter(description = "Runs per model; configured count by default")
            @RequestParam(required = false) Integer runs,
            @Parameter(description = "Vote date (ISO), today by default; the same date resumes a vote")
            @RequestParam(required = false) String date) throws Exception {
        try {
            return weightsProposalService.vote(requireVertical(vertical), candidates, excluded, models, runs,
                    date == null ? LocalDate.now() : LocalDate.parse(date));
        } catch (WeightsProposalService.VoteAlreadyRunningException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage(), e);
        } catch (IllegalArgumentException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, e.getMessage(), e);
        }
    }

    private VerticalConfig requireVertical(String vertical) throws ResourceNotFoundException {
        VerticalConfig vc = verticalsConfigService.getConfigById(vertical);
        if (vc == null) {
            throw new ResourceNotFoundException("Vertical not found: " + vertical);
        }
        return vc;
    }
}
