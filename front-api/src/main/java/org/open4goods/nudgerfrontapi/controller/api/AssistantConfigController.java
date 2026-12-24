package org.open4goods.nudgerfrontapi.controller.api;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.open4goods.model.RolesConstants;
import org.open4goods.model.vertical.NudgeToolConfig;
import org.open4goods.model.vertical.NudgeToolScore;
import org.open4goods.model.vertical.NudgeToolSubsetGroup;
import org.open4goods.model.vertical.SubsetCriteria;
import org.open4goods.model.vertical.SubsetCriteriaOperator;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.nudgerfrontapi.controller.CacheControlConstants;
import org.open4goods.nudgerfrontapi.dto.assistant.AssistantConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.NudgeToolConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.NudgeToolScoreDto;
import org.open4goods.nudgerfrontapi.dto.category.NudgeToolSubsetGroupDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalSubsetDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.util.StringUtils;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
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
 * REST controller exposing assistant configurations derived from YAML resources.
 */
@RestController
@RequestMapping("/assistant-configs")
@Validated
@PreAuthorize("hasAnyAuthority('" + RolesConstants.ROLE_FRONTEND + "', '" + RolesConstants.ROLE_EDITOR + "')")
@Tag(name = "AssistantConfigs", description = "Expose YAML-based assistant configurations for the frontend.")
public class AssistantConfigController {

    private static final Logger LOGGER = LoggerFactory.getLogger(AssistantConfigController.class);

    private final VerticalsConfigService verticalsConfigService;

    public AssistantConfigController(VerticalsConfigService verticalsConfigService) {
        this.verticalsConfigService = verticalsConfigService;
    }

    /**
     * List all available assistant configurations.
     *
     * @param edition edition of the site
     * @return the assistant configurations with their identifiers
     */
    @GetMapping
    @Operation(
            summary = "List assistant configurations",
            operationId = "assistantConfigs",
            description = "Return YAML-based assistant configurations available for the nudge tool wizard.",
            parameters = {
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Assistant configurations returned",
                            content = @Content(mediaType = "application/json",
                                    array = @ArraySchema(schema = @Schema(implementation = AssistantConfigDto.class)))),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<List<AssistantConfigDto>> listAssistants(
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        LOGGER.info("Listing assistant configurations for {}", edition);
        List<AssistantConfigDto> body = verticalsConfigService.getAssistantConfigs().entrySet().stream()
                .sorted(Map.Entry.comparingByKey(Comparator.naturalOrder()))
                .map(entry -> new AssistantConfigDto(entry.getKey(), mapNudgeToolConfig(entry.getValue(), edition)))
                .filter(dto -> dto.config() != null)
                .toList();

        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.FIFTEEN_MINUTES_PUBLIC_CACHE)
                .body(body);
    }

    /**
     * Retrieve an assistant configuration by identifier.
     *
     * @param assistantId identifier of the assistant to retrieve
     * @param edition edition of the site
     * @return the assistant configuration, or 404 when missing
     */
    @GetMapping("/{assistantId}")
    @Operation(
            summary = "Get assistant configuration",
            operationId = "assistantConfig",
            description = "Return the assistant configuration identified by its id.",
            parameters = {
                    @Parameter(name = "assistantId", in = ParameterIn.PATH, required = true,
                            description = "Identifier of the assistant to retrieve.",
                            schema = @Schema(type = "string", example = "tv")),
                    @Parameter(name = "edition", in = ParameterIn.QUERY,
                            description = "Edition of the site: market and language. Without it, fr-FR.",
                            schema = @Schema(implementation = Edition.class, defaultValue = Edition.DEFAULT_TAG))
            },
            responses = {
                    @ApiResponse(responseCode = "200", description = "Assistant configuration returned",
                            content = @Content(mediaType = "application/json",
                                    schema = @Schema(implementation = NudgeToolConfigDto.class))),
                    @ApiResponse(responseCode = "400", description = "Invalid assistant id"),
                    @ApiResponse(responseCode = "404", description = "Assistant not found"),
                    @ApiResponse(responseCode = "500", description = "Internal server error")
            }
    )
    public ResponseEntity<NudgeToolConfigDto> getAssistant(
            @PathVariable("assistantId") String assistantId,
            @RequestParam(name = "edition", defaultValue = Edition.DEFAULT_TAG) Edition edition) {
        LOGGER.info("Fetching assistant configuration {} for {}", assistantId, edition);
        if (!StringUtils.hasText(assistantId)) {
            LOGGER.warn("Assistant id is required");
            return ResponseEntity.badRequest().build();
        }
        NudgeToolConfig config = verticalsConfigService.getAssistantConfigById(assistantId);
        if (config == null) {
            return ResponseEntity.notFound().build();
        }

        return ResponseEntity.ok()
                .cacheControl(CacheControlConstants.FIFTEEN_MINUTES_PUBLIC_CACHE)
                .body(mapNudgeToolConfig(config, edition));
    }

    /**
     * Map the backend nudge tool configuration to its DTO representation.
     *
     * @param nudgeToolConfig the configuration to map
     * @param edition edition of the site
     * @return mapped DTO or {@code null} if the input is null
     */
    private NudgeToolConfigDto mapNudgeToolConfig(NudgeToolConfig nudgeToolConfig, Edition edition) {
        if (nudgeToolConfig == null) {
            return null;
        }

        List<NudgeToolScoreDto> scores = defaultList(nudgeToolConfig.getScores()).stream()
                .map(score -> mapNudgeToolScore(score, edition))
                .filter(Objects::nonNull)
                .toList();

        return new NudgeToolConfigDto(scores,
                mapVerticalSubsets(nudgeToolConfig.getSubsets(), edition),
                mapNudgeToolSubsetGroups(nudgeToolConfig.getSubsetGroups(), edition));
    }

    /**
     * Map a score entry to the DTO used by the frontend.
     *
     * @param score the score configuration
     * @param edition edition of the site
     * @return mapped score DTO or {@code null} if the input is null
     */
    private NudgeToolScoreDto mapNudgeToolScore(NudgeToolScore score, Edition edition) {
        if (score == null) {
            return null;
        }
        return new NudgeToolScoreDto(
                score.getScoreName(),
                score.getScoreMinValue(),
                score.getFromPercent(),
                score.getToPercent(),
                score.getMdiIcon(),
                score.getDisabled(),
                edition.localise(score.getTitle()),
                edition.localise(score.getDescription()));
    }

    /**
     * Map subset group definitions to DTOs.
     *
     * @param subsetGroups configured groups
     * @param edition edition of the site
     * @return list of mapped group DTOs
     */
    private List<NudgeToolSubsetGroupDto> mapNudgeToolSubsetGroups(List<NudgeToolSubsetGroup> subsetGroups,
            Edition edition) {
        return defaultList(subsetGroups).stream()
                .map(group -> mapNudgeToolSubsetGroup(group, edition))
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * Map a subset group to the DTO used by the frontend.
     *
     * @param group group configuration
     * @param edition edition of the site
     * @return mapped group DTO or {@code null} if the input is null
     */
    private NudgeToolSubsetGroupDto mapNudgeToolSubsetGroup(NudgeToolSubsetGroup group, Edition edition) {
        if (group == null) {
            return null;
        }
        return new NudgeToolSubsetGroupDto(
                group.getId(),
                edition.localise(group.getTitle()),
                edition.localise(group.getDescription()),
                group.getMdiIcon(),
                group.getLayout(),
                edition.localise(group.getCtaLabel()));
    }

    /**
     * Map vertical subsets to DTOs.
     *
     * @param subsets configured subsets
     * @param edition edition of the site
     * @return list of mapped subset DTOs
     */
    private List<VerticalSubsetDto> mapVerticalSubsets(List<VerticalSubset> subsets, Edition edition) {
        return defaultList(subsets).stream()
                .map(subset -> mapVerticalSubset(subset, edition))
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * Map a single subset to its DTO, ensuring percentile operators are applied.
     *
     * @param subset the subset configuration
     * @param edition edition of the site
     * @return mapped subset DTO or {@code null} if the input is null
     */
    private VerticalSubsetDto mapVerticalSubset(VerticalSubset subset, Edition edition) {
        if (subset == null) {
            return null;
        }

        List<SubsetCriteria> criterias = defaultList(subset.getCriterias()).stream()
                .filter(Objects::nonNull)
                .peek(criteria -> {
                    if ((criteria.getFromPercent() != null || criteria.getToPercent() != null)
                            && criteria.getOperator() == null) {
                        criteria.setOperator(SubsetCriteriaOperator.RANKING_PERCENTILE);
                    }
                })
                .toList();

        return new VerticalSubsetDto(
                subset.getId(),
                subset.getGroup(),
                criterias,
                subset.getImage(),
                edition.localise(subset.getUrl()),
                edition.localise(subset.getCaption()),
                edition.localise(subset.getTitle()),
                edition.localise(subset.getDescription()));
    }

    /**
     * Ensure list values are never null.
     *
     * @param list input list
     * @param <T> list element type
     * @return a non-null list
     */
    private <T> List<T> defaultList(List<T> list) {
        return list == null ? List.of() : list;
    }
}
