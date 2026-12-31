package org.open4goods.nudgerfrontapi.service;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.BuyingGuide;
import org.open4goods.model.vertical.FeatureGroup;
import org.open4goods.model.vertical.ImpactScoreAuditTexts;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ProductCategory;
import org.open4goods.model.vertical.NudgeToolConfig;
import org.open4goods.model.vertical.SubsetCriteria;
import org.open4goods.model.vertical.SubsetCriteriaOperator;
import org.open4goods.model.vertical.NudgeToolScore;
import org.open4goods.model.vertical.NudgeToolSubsetGroup;
import org.open4goods.model.vertical.ParticipatingScoreHelper;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.SiteNaming;
import org.open4goods.model.vertical.RefineGroup;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.VerticalSubCategory;
import org.open4goods.model.vertical.VerticalSubset;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.dto.category.CategoryBreadcrumbItemDto;
import org.open4goods.nudgerfrontapi.dto.category.AttributeConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.AttributesConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.CategoryNavigationDto;
import org.open4goods.nudgerfrontapi.dto.category.FeatureGroupDto;
import org.open4goods.nudgerfrontapi.dto.category.GoogleCategoryDto;
import org.open4goods.model.ai.ImpactScoreAiResult;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreAuditCriterionDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreAuditDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreAuditSourceDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScorePositionLabelDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreReservedPlacesDto;
import org.open4goods.nudgerfrontapi.dto.category.NudgeToolConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.NudgeToolScoreDto;
import org.open4goods.nudgerfrontapi.dto.category.NudgeToolSubsetGroupDto;
import org.open4goods.nudgerfrontapi.dto.category.ScoreNormalizationConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.ScoreNormalizationParamsDto;
import org.open4goods.nudgerfrontapi.dto.category.ScoreScaleDto;
import org.open4goods.nudgerfrontapi.dto.category.ScoreScoringConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.SiteNamingDto;
import org.open4goods.nudgerfrontapi.dto.category.RefineGroupDto;
import org.open4goods.nudgerfrontapi.dto.category.RefineGroupDto.RefineHelpLinkDto;
import org.open4goods.nudgerfrontapi.dto.category.RefineGroupDto.RefineOptionDto;
import org.open4goods.nudgerfrontapi.dto.category.RefineGroupDto.RefineOtherFilterDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalConfigFullDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalSubCategoryDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalSubCategoryHeroBlockDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalSubCategoryReadMoreDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalSubsetDto;
import org.open4goods.nudgerfrontapi.dto.product.ProductDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

/**
 * Mapping utilities converting {@link VerticalConfig} domain objects into transport DTOs.
 * <p>
 * The service centralises every projection required by the category endpoints: localisation of texts,
 * fallback rules for optional data and construction of image URLs relying on {@link ApiProperties}.
 * </p>
 */
@Service
public class CategoryMappingService {

    private static final Logger LOGGER = LoggerFactory.getLogger(CategoryMappingService.class);

    private static final String IMAGE_PREFIX = "/images/verticals/";
    private static final String CATEGORY_PATH_PREFIX = "/categories/";

    private final ApiProperties apiProperties;
    private final GoogleTaxonomyService googleTaxonomyService;
    private final ImpactScoreBrandSourceService impactScoreBrandSourceService;
    private final EditionIndexingService editionIndexingService;

    public CategoryMappingService(ApiProperties apiProperties, GoogleTaxonomyService googleTaxonomyService,
            ImpactScoreBrandSourceService impactScoreBrandSourceService,
            EditionIndexingService editionIndexingService) {
        this.apiProperties = apiProperties;
        this.googleTaxonomyService = googleTaxonomyService;
        this.impactScoreBrandSourceService = impactScoreBrandSourceService;
        this.editionIndexingService = editionIndexingService;
    }

    /**
     * Convert a {@link VerticalConfig} into its summary DTO representation.
     *
     * @param verticalConfig domain object loaded from the configuration service
     * @param edition edition of the site
     * @return DTO exposing the summary view or {@code null} when the source is {@code null}
     */
    public VerticalConfigDto toVerticalConfigDto(VerticalConfig verticalConfig, Edition edition) {
        if (verticalConfig == null) {
            return null;
        }

        ProductI18nElements i18n = edition.localise(verticalConfig.getI18n());

        return new VerticalConfigDto(
                verticalConfig.getId(),
                verticalConfig.isEnabled(),
                verticalConfig.isPopular(),
                verticalConfig.getGoogleTaxonomyId(),
                verticalConfig.getIcecatTaxonomyId(),
                verticalConfig.getOrder(),
                verticalConfig.getAverageHoursPerDay(),
                verticalConfig.getMdiIcon(),
                mapVerticalImageSmall(verticalConfig),
                mapVerticalImageMedium(verticalConfig),
                mapVerticalImageLarge(verticalConfig),
                i18n == null ? null : i18n.getVerticalHomeTitle(),
                i18n == null ? null : i18n.getVerticalHomeDescription(),
                i18n == null ? null : i18n.getVerticalHomeUrl(),
                guides(verticalConfig, edition),
                guideTitles(verticalConfig, edition),
                mapPopularAttributes(verticalConfig, edition),
                defaultSet(verticalConfig.getAggregatedScores()),
                mapNudgeToolConfig(verticalConfig.getNudgeToolConfig(), verticalConfig, edition),
                mapVerticalSubCategories(verticalConfig.getSubCategories(), edition),
                editionIndexingService.categoryAlternates(verticalConfig, edition),
                mapReservedPlaces(verticalConfig.getImpactScoreConfig()));
    }

    /** First places the vertical reserves in this environment (GOU-5744), {@code null} for none. */
    private static ImpactScoreReservedPlacesDto mapReservedPlaces(ImpactScoreConfig config) {
        ImpactScoreReservedPlaces reserved = config == null ? null : config.reservedPlaces();
        return reserved == null ? null
                : new ImpactScoreReservedPlacesDto(reserved.getPlaces(), reserved.getMinRealWeightCoverage());
    }

    /**
     * Convert a {@link VerticalConfig} into its detailed DTO representation.
     *
     * @param verticalConfig domain object loaded from the configuration service
     * @param edition edition of the site
     * @return DTO exposing the full vertical configuration or {@code null} when the source is {@code null}
     */
    public VerticalConfigFullDto toVerticalConfigFullDto(VerticalConfig verticalConfig,
                                                        Edition edition) {
        if (verticalConfig == null) {
            return null;
        }

        ProductI18nElements i18n = edition.localise(verticalConfig.getI18n());

        return new VerticalConfigFullDto(
                verticalConfig.getId(),
                verticalConfig.isEnabled(),
                verticalConfig.isPopular(),
                verticalConfig.getGoogleTaxonomyId(),
                verticalConfig.getIcecatTaxonomyId(),
                verticalConfig.getOrder(),
                verticalConfig.getAverageHoursPerDay(),
                verticalConfig.getMdiIcon(),
                mapVerticalImageSmall(verticalConfig),
                mapVerticalImageMedium(verticalConfig),
                mapVerticalImageLarge(verticalConfig),
                i18n == null ? null : i18n.getVerticalHomeTitle(),
                i18n == null ? null : i18n.getVerticalHomeDescription(),
                i18n == null ? null : i18n.getVerticalHomeUrl(),
                i18n == null ? null : i18n.getVerticalMetaTitle(),
                i18n == null ? null : i18n.getVerticalMetaDescription(),
                i18n == null ? null : i18n.getVerticalMetaOpenGraphTitle(),
                i18n == null ? null : i18n.getVerticalMetaOpenGraphDescription(),
                mapCategoryBreadcrumb(verticalConfig.getGoogleTaxonomyId(), edition),
                defaultList(i18n == null || edition != Edition.DEFAULT ? null : i18n.getWikiPages()),
                guides(verticalConfig, edition),
                i18n == null ? null : i18n.getAiConfigs(),
                defaultList(verticalConfig.getEcoFilters()),
                defaultList(verticalConfig.getTechnicalFilters()),
                defaultList(verticalConfig.getGlobalTechnicalFilters()),
                defaultMap(verticalConfig.getMatchingCategories()),
                defaultSet(verticalConfig.getExcludingTokensFromCategoriesMatching()),
                defaultSet(verticalConfig.getGenerationExcludedFromCategoriesMatching()),
                defaultSet(verticalConfig.getGenerationExcludedFromAttributesMatching()),
                defaultSet(verticalConfig.getRequiredAttributes()),
                verticalConfig.isForceNameGeneration(),
                defaultMap(verticalConfig.getBrandsAlias()),
                defaultSet(verticalConfig.getBrandsExclusion()),
                verticalConfig.getResourcesConfig(),
                mapAttributesConfig(verticalConfig, edition),
                mapPopularAttributes(verticalConfig, edition),
                defaultList(verticalConfig.getAvailableImpactScoreCriterias()),
                defaultSet(verticalConfig.getAggregatedScores()),
                mapImpactScoreConfig(verticalConfig, edition),
                mapVerticalSubCategories(verticalConfig.getSubCategories(), edition),
                mapVerticalSubsets(verticalConfig.getSubsets(), edition),
                mapNudgeToolConfig(verticalConfig.getNudgeToolConfig(), verticalConfig, edition),
                verticalConfig.getBarcodeConfig(),
                verticalConfig.getRecommandationsConfig(),
                verticalConfig.getDescriptionsAggregationConfig(),
                verticalConfig.getScoringAggregationConfig(),
                mapFeatureGroups(verticalConfig.getFeatureGroups(), edition),
                defaultList(verticalConfig.getRefineGroups()).stream()
                        .map(group -> mapRefineGroup(group, edition))
                        .toList(),
                defaultList(verticalConfig.getRefineFilters()),
                edition.localise(verticalConfig.getComparisonCriteria()),
                editionIndexingService.categoryAlternates(verticalConfig, edition));
    }

    /**
     * Map a group of the "Refine your choice" column.
     */
    private RefineGroupDto mapRefineGroup(RefineGroup group, Edition edition) {
        RefineGroup.Type type = group.type() == null ? RefineGroup.Type.OPTIONS : group.type();
        RefineGroup.HelpLink helpLink = group.helpLink();
        // The URL is a page of the default edition (blog, guide), not translated: no link in the other editions
        String helpLabel = helpLink == null || edition != Edition.DEFAULT ? null : edition.localise(helpLink.label());
        RefineGroup.OtherFilter other = group.other();

        return new RefineGroupDto(
                group.id(),
                type.name().toLowerCase(Locale.ROOT),
                edition.localise(group.title()),
                group.layout() == null ? null : group.layout().name().toLowerCase(Locale.ROOT),
                Boolean.TRUE.equals(group.collapsed()),
                helpLabel == null ? null : new RefineHelpLinkDto(helpLabel, helpLink.url()),
                defaultList(group.options()).stream()
                        .map(option -> new RefineOptionDto(option.subCategory(), option.subset(),
                                edition.localise(option.label()), edition.localise(option.hint())))
                        .toList(),
                other == null ? null
                        : new RefineOtherFilterDto(edition.localise(other.label()), other.field()));
    }

    /**
     * Build the navigation DTO describing the taxonomy tree around the provided
     * category. The structure mirrors what the legacy Thymeleaf template expects
     * to render the breadcrumbs, the first level navigation cards and the list of
     * leaf verticals.
     *
     * @param category       taxonomy node selected by the caller
     * @param edition edition of the site
     * @param havingVertical replicate the legacy flag filtering children with
     *                       verticals in their hierarchy
     * @param topNewProducts     top ranked new products associated with the category
     * @param topOccasionProducts top ranked occasion products associated with the category
     * @return navigation DTO or {@code null} when the category is {@code null}
     */
    public CategoryNavigationDto toCategoryNavigationDto(ProductCategory category,
                                                         Edition edition,
                                                         boolean havingVertical,
                                                         List<ProductDto> topNewProducts,
                                                         List<ProductDto> topOccasionProducts) {
        if (category == null) {
            return null;
        }

        GoogleCategoryDto current = toGoogleCategoryDto(category, edition, 0, havingVertical);

        List<ProductCategory> directChildren = havingVertical
                ? category.children(true)
                : defaultList(category.getChildren());

        List<GoogleCategoryDto> childCategories = directChildren.stream()
                .map(child -> toGoogleCategoryDto(child, edition, 1, havingVertical))
                .filter(Objects::nonNull)
                .toList();

        LinkedHashSet<Integer> excludedIds = directChildren.stream()
                .map(ProductCategory::getGoogleCategoryId)
                .filter(Objects::nonNull)
                .collect(Collectors.toCollection(LinkedHashSet::new));

        List<GoogleCategoryDto> descendantVerticals = category.verticals().stream()
                .filter(node -> node.getGoogleCategoryId() != null)
                .filter(node -> !excludedIds.contains(node.getGoogleCategoryId()))
                .map(node -> toGoogleCategoryDto(node, edition, 0, havingVertical))
                .filter(Objects::nonNull)
                .toList();

        List<GoogleCategoryDto> popularCategories = category.verticals().stream()
                .filter(node -> node != null && node.getVertical() != null && node.getVertical().isPopular())
                .filter(node -> !Objects.equals(node.getGoogleCategoryId(), category.getGoogleCategoryId()))
                .map(node -> toGoogleCategoryDto(node, edition, 0, havingVertical))
                .filter(Objects::nonNull)
                .filter(dto -> dto.googleCategoryId() != null)
                .collect(Collectors.collectingAndThen(
                        Collectors.toMap(GoogleCategoryDto::googleCategoryId,
                                dto -> dto,
                                (left, right) -> left,
                                LinkedHashMap::new),
                        map -> new ArrayList<>(map.values())));

        return new CategoryNavigationDto(
                current,
                mapBreadcrumbs(category, edition),
                childCategories,
                descendantVerticals,
                popularCategories,
                defaultList(topNewProducts),
                defaultList(topOccasionProducts));
    }

    /**
     * Map a product category to the DTO structure used by the API. Children are
     * mapped recursively until {@code depth} reaches zero.
     */
    public GoogleCategoryDto toGoogleCategoryDto(ProductCategory category,
                                                 Edition edition,
                                                 int depth,
                                                 boolean havingVertical) {
        if (category == null) {
            return null;
        }

        String title = edition.localise(category.getGoogleNames());
        String slug = category.getGoogleCategoryId() != null && category.getGoogleCategoryId() == 0
                ? ""
                : edition.localise(category.getUrls());

        List<GoogleCategoryDto> childrenDtos = Collections.emptyList();
        if (depth > 0) {
            List<ProductCategory> children = havingVertical
                    ? category.children(true)
                    : defaultList(category.getChildren());
            childrenDtos = children.stream()
                    .map(child -> toGoogleCategoryDto(child, edition, depth - 1, havingVertical))
                    .filter(Objects::nonNull)
                    .toList();
        }

        return new GoogleCategoryDto(
                category.getGoogleCategoryId(),
                title,
                slug,
                computeCategoryPath(category, edition),
                category.isLeaf(),
                category.getVertical() != null,
                category.isHasVerticals(),
                category.getVertical() == null ? null : toVerticalConfigDto(category.getVertical(), edition),
                childrenDtos);
    }

    /**
     * Build the breadcrumb entries mirroring the legacy Thymeleaf template. The terminal
     * breadcrumb item points to the vertical landing page when available so the frontend
     * can jump directly to the curated vertical homepage.
     */
    private List<CategoryBreadcrumbItemDto> mapBreadcrumbs(ProductCategory category, Edition edition) {
        if (category == null) {
            return Collections.emptyList();
        }

        List<CategoryBreadcrumbItemDto> items = new ArrayList<>();
        items.add(new CategoryBreadcrumbItemDto(null, ""));

        List<ProductCategory> hierarchy = category.hierarchy();
        for (ProductCategory node : hierarchy) {
            if (node.getGoogleCategoryId() == null || node.getGoogleCategoryId() == 0) {
                continue;
            }
            String title = edition.localise(node.getGoogleNames());
            String link = resolveBreadcrumbLink(node,
                    hierarchy.get(hierarchy.size() - 1),
                    edition,
                    computeCategoryPath(node, edition));
            items.add(new CategoryBreadcrumbItemDto(title, link));
        }

        return items;
    }

    /**
     * Resolve the hyperlink associated with a breadcrumb node. For the terminal node the
     * vertical landing page URL takes precedence over the taxonomy path so the frontend
     * lands on the dedicated vertical homepage.
     *
     * @param node             breadcrumb node currently processed
     * @param terminal         last node in the breadcrumb hierarchy (the requested category)
     * @param edition   edition of the site
     * @param taxonomyPath     fallback taxonomy path computed for the node
     * @return fully qualified link or {@code null} when no link can be derived
     */
    private String resolveBreadcrumbLink(ProductCategory node,
                                         ProductCategory terminal,
                                         Edition edition,
                                         String taxonomyPath) {
        if (node != null && node.equals(terminal) && node.getVertical() != null) {
            ProductI18nElements verticalI18n = edition.localise(node.getVertical().getI18n());
            String verticalHomeUrl = verticalI18n == null ? null : verticalI18n.getVerticalHomeUrl();
            if (StringUtils.hasText(verticalHomeUrl)) {
                return verticalHomeUrl.startsWith("/") ? verticalHomeUrl : "/" + verticalHomeUrl;
            }
        }
        return StringUtils.hasText(taxonomyPath) ? CATEGORY_PATH_PREFIX + taxonomyPath : null;
    }

    /**
     * Build the hierarchical path used to address a taxonomy node.
     */
    private String computeCategoryPath(ProductCategory category, Edition edition) {
        if (category == null || category.getGoogleCategoryId() == null || category.getGoogleCategoryId() == 0) {
            return "";
        }

        ArrayDeque<String> segments = new ArrayDeque<>();
        ProductCategory current = category;
        while (current != null && current.getGoogleCategoryId() != null && current.getGoogleCategoryId() != 0) {
            String slug = edition.localise(current.getUrls());
            if (!StringUtils.hasText(slug)) {
                return null;
            }
            segments.addFirst(slug);
            current = current.getParent();
        }
        return String.join("/", segments);
    }

    /**
     * Map the Google taxonomy hierarchy into breadcrumb items matching the requested language.
     */
    private List<CategoryBreadcrumbItemDto> mapCategoryBreadcrumb(Integer googleTaxonomyId, Edition edition) {
        if (googleTaxonomyId == null) {
            return Collections.emptyList();
        }
        ProductCategory category = googleTaxonomyService.byId(googleTaxonomyId);
        if (category == null) {
            return Collections.emptyList();
        }

        List<ProductCategory> hierarchy = category.hierarchy();
        if (hierarchy.isEmpty()) {
            return Collections.emptyList();
        }

        ProductCategory terminal = hierarchy.get(hierarchy.size() - 1);

        return hierarchy.stream()
                .map(node -> mapBreadcrumbItem(node, terminal, edition))
                .filter(Objects::nonNull)
                .toList();
    }

    /**
     * Convert a single taxonomy node to a breadcrumb DTO.
     */
    private CategoryBreadcrumbItemDto mapBreadcrumbItem(ProductCategory category,
                                                       ProductCategory terminal,
                                                       Edition edition) {
        if (category == null) {
            return null;
        }
        String title = edition.localise(category.getGoogleNames());
        String path = computeCategoryPath(category, edition);
        String link = resolveBreadcrumbLink(category, terminal, edition, path);

        if (title == null && !StringUtils.hasText(path)) {
            return null;
        }
        return new CategoryBreadcrumbItemDto(title, link);
    }

    /**
     * Map the attributes configuration block for a vertical.
     */
    private AttributesConfigDto mapAttributesConfig(VerticalConfig verticalConfig, Edition edition) {
        AttributesConfig attributesConfig = verticalConfig.getAttributesConfig();
        if (attributesConfig == null) {
            return null;
        }
        Set<String> frozen = ImpactScoreV3Mapping.frozenCriteria(verticalConfig.getImpactScoreConfig());
        List<AttributeConfigDto> configs = defaultList(attributesConfig.getConfigs()).stream()
                .map(attributeConfig -> mapAttributeConfig(attributeConfig, edition, frozen))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
        return new AttributesConfigDto(configs,
                defaultSet(attributesConfig.getFeaturedValues()));
    }

    /**
     * Map the configured popular attributes to their DTO representation.
     */
    private List<AttributeConfigDto> mapPopularAttributes(VerticalConfig verticalConfig, Edition edition) {
        if (verticalConfig == null || verticalConfig.getAttributesConfig() == null) {
            return Collections.emptyList();
        }

        Set<String> frozen = ImpactScoreV3Mapping.frozenCriteria(verticalConfig.getImpactScoreConfig());
        return defaultList(verticalConfig.getPopularAttributes()).stream()
                .map(verticalConfig.getAttributesConfig()::getAttributeConfigByKey)
                .map(attributeConfig -> mapAttributeConfig(attributeConfig, edition, frozen))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /**
     * Map a single attribute configuration entry.
     *
     * @param frozen the criteria rated on the frozen scale of methodology version 3
     *               ({@link ImpactScoreV3Mapping#frozenCriteria}): their {@code scoring} block is not the scale of the
     *               score any more, so it is left out (GOU-5825); {@code impactScoreConfig.criteria} gives the scale
     */
    private AttributeConfigDto mapAttributeConfig(AttributeConfig attributeConfig, Edition edition,
            Set<String> frozen) {
        if (attributeConfig == null) {
            return null;
        }
        return new AttributeConfigDto(
                attributeConfig.getKey(),
                attributeConfig.getFaIcon(),
                edition.localise(attributeConfig.getUnit()),
                edition.localise(attributeConfig.getSuffix()),
                edition.localise(attributeConfig.getName()),
                attributeConfig.getFilteringType(),
                defaultSet(attributeConfig.icecatFeatureIds()),
                attributeConfig.getReferentials(),
                attributeConfig.isAsScore(),
                edition.localise(attributeConfig.getScoreTitle()),
                edition.localise(attributeConfig.getScoreDescription()),
                edition.localise(attributeConfig.getScoreUtility()),
                defaultSet(attributeConfig.getParticipateInScores()),
                defaultSet(attributeConfig.getParticipateInACV()),
                attributeConfig.getUserBetterIs(),
                attributeConfig.getImpactBetterIs(),
                frozen.contains(attributeConfig.getKey()) ? null : mapScoreScoringConfig(attributeConfig),
                attributeConfig.getAttributeValuesOrdering(),
                attributeConfig.getAttributeValuesReverseOrder(),
                defaultMap(attributeConfig.getSynonyms()),
                attributeConfig.getParser(),
                defaultMap(attributeConfig.getNumericMapping()),
                defaultMap(attributeConfig.getMappings()));
    }

    private ScoreScoringConfigDto mapScoreScoringConfig(AttributeConfig attributeConfig) {
        if (attributeConfig == null || attributeConfig.getScoring() == null) {
            return null;
        }
        var scoring = attributeConfig.getScoring();
        var scale = scoring.getScale();
        ScoreScaleDto scaleDto = scale == null ? null : new ScoreScaleDto(scale.getMin(), scale.getMax());
        var normalization = scoring.getNormalization();
        ScoreNormalizationConfigDto normalizationDto = null;
        if (normalization != null) {
            var params = normalization.getParams();
            ScoreNormalizationParamsDto paramsDto = params == null
                    ? null
                    : new ScoreNormalizationParamsDto(
                            params.getSigmaK(),
                            params.getFixedMin(),
                            params.getFixedMax(),
                            params.getQuantileLow(),
                            params.getQuantileHigh(),
                            defaultMap(params.getMapping()),
                            params.getConstantValue(),
                            params.getThreshold(),
                            params.getGreaterIsPass());
            normalizationDto = new ScoreNormalizationConfigDto(normalization.getMethod(), paramsDto);
        }
        return new ScoreScoringConfigDto(
                scaleDto,
                normalizationDto,
                scoring.getTransform(),
                scoring.getMissingValuePolicy(),
                scoring.getDegenerateDistributionPolicy());
    }

    /**
     * Map the impact score configuration of the vertical's current methodology (weights, threshold, position
     * labels, active brand criteria). The generation prompt and raw AI response are internal and never exposed.
     * In methodology version 3 (GOU-5825) it also gives the frozen scale and the reason of each weight
     * ({@link ImpactScoreV3Mapping}), and no audit.
     */
    private ImpactScoreConfigDto mapImpactScoreConfig(VerticalConfig verticalConfig, Edition edition) {
        ImpactScoreConfig impactScoreConfig = verticalConfig.getImpactScoreConfig();
        if (impactScoreConfig == null) {
            return null;
        }
        List<ImpactScorePositionLabelDto> positionLabels = impactScoreConfig.positionLabels().stream()
                .filter(Objects::nonNull)
                .map(label -> new ImpactScorePositionLabelDto(label.getLevel(), label.getMinBetterThan()))
                .toList();
        // Brand criteria (GOU-4437): absent unless active for the vertical, so that the JSON is unchanged
        Map<String, Double> brandWeights = ImpactScoreBrandCriteriaMapping.activeWeights(impactScoreConfig);
        boolean v3 = impactScoreConfig.isV3Active();
        ImpactScoreScale scale = v3 ? impactScoreConfig.getScale() : null;
        return new ImpactScoreConfigDto(
                defaultMap(impactScoreConfig.activeCriteriasPonderation()),
                impactScoreConfig.effectiveMethodologyVersion(),
                impactScoreConfig.minRealWeightCoverage(),
                impactScoreConfig.minRealCriteriaCount(),
                positionLabels,
                impactScoreConfig.getMethodologyRevision(),
                // The stored audit describes version 1 ("missing data is imputed"): version 3 does not show it
                v3 ? null : mapImpactScoreAudit(impactScoreConfig, edition),
                brandWeights == null ? null : Boolean.TRUE,
                brandWeights,
                brandWeights == null ? null : impactScoreBrandSourceService.sources(verticalConfig),
                mapReservedPlaces(impactScoreConfig),
                impactScoreConfig.getScaleRevision(),
                scale == null ? null : scale.getExportDate(),
                scale == null || scale.getLowValueRule() == null ? null : scale.getLowValueRule().name(),
                ImpactScoreV3Mapping.criteria(verticalConfig, edition));
    }


    /**
     * Keep the useful texts of the stored AI audit (meaning, limits, criteria and their justifications, sources);
     * the raw prompt and response stay apart. It is written in French for the French market: another edition in French
     * reads its own version of the texts that name a market, and has no audit without them (GOU-5238). An edition in
     * another language needs all the texts in its language, and has no audit when one is missing (GOU-4380).
     */
    private ImpactScoreAuditDto mapImpactScoreAudit(ImpactScoreConfig impactScoreConfig, Edition edition) {
        ImpactScoreAiResult aiResult = impactScoreConfig.getAiResult();
        ImpactScoreAuditTexts texts = edition == Edition.DEFAULT
                ? new ImpactScoreAuditTexts(null, null, null, null, null, null)
                : edition.localiseForMarket(impactScoreConfig.getAuditTextsByEdition());
        if (aiResult == null || texts == null) {
            return null;
        }
        List<ImpactScoreAiResult.CriteriaWeight> weights = defaultList(aiResult.getCriteriaWeights()).stream()
                .filter(Objects::nonNull)
                .toList();
        if (!edition.isInCatalogueLanguage() && !texts.isComplete(weights.stream().map(c -> c.criterion).toList())) {
            return null;
        }
        ImpactScoreAiResult.Positioning positioning = aiResult.getPositioning();
        ImpactScoreAiResult.GapAnalysis gap = aiResult.getGapAnalysis();
        List<ImpactScoreAuditCriterionDto> criteria = weights.stream()
                .map(c -> new ImpactScoreAuditCriterionDto(c.criterion, c.weight, c.directionality,
                        texts.rationales().getOrDefault(c.criterion, c.rationale),
                        c.evidenceStrength == null ? null : c.evidenceStrength.level))
                .toList();
        List<ImpactScoreAuditSourceDto> sources = defaultList(aiResult.getSources()).stream()
                .filter(Objects::nonNull)
                .filter(source -> source.used)
                .map(source -> new ImpactScoreAuditSourceDto(source.id, source.type, source.title, source.authorsOrOrg,
                        source.year, source.url))
                .toList();
        return new ImpactScoreAuditDto(
                texts.whatItMeansForUsers() != null || positioning == null ? texts.whatItMeansForUsers()
                        : positioning.whatItMeansForUsers,
                positioning == null ? null : positioning.notAnAbsoluteFootprint,
                texts.whatIsMissingVsFullLca() != null || gap == null ? texts.whatIsMissingVsFullLca()
                        : gap.whatIsMissingVsFullLca,
                texts.whyRelativeIsStillUseful() != null || gap == null ? texts.whyRelativeIsStillUseful()
                        : gap.whyRelativeIsStillUseful,
                !texts.mitigations().isEmpty() || gap == null ? texts.mitigations() : defaultList(gap.mitigations),
                criteria,
                sources);
    }

    /**
     * Map the nudge tool configuration to its DTO representation.
     */
    private NudgeToolConfigDto mapNudgeToolConfig(NudgeToolConfig nudgeToolConfig, VerticalConfig verticalConfig, Edition edition) {
        if (nudgeToolConfig == null) {
            return null;
        }

        Set<String> computedScores = computedCompositeScores(verticalConfig);
        List<NudgeToolScoreDto> scores = defaultList(nudgeToolConfig.getScores()).stream()
                .map(score -> mapNudgeToolScore(score, verticalConfig, computedScores, edition))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());

        return new NudgeToolConfigDto(scores,
                mapVerticalSubsets(nudgeToolConfig.getSubsets(), edition),
                mapNudgeToolSubsetGroups(nudgeToolConfig.getSubsetGroups(), edition));
    }

    private NudgeToolScoreDto mapNudgeToolScore(NudgeToolScore score, VerticalConfig verticalConfig,
            Set<String> computedScores, Edition edition) {
        if (score == null) {
            return null;
        }

        Boolean disabled = score.getDisabled();

        // A composite score the batch does not compute for this vertical would filter out every product
        if (!Boolean.TRUE.equals(disabled) && verticalConfig != null && verticalConfig.getCompositeScores() != null
                && verticalConfig.getCompositeScores().contains(score.getScoreName())
                && !computedScores.contains(score.getScoreName())) {
            disabled = Boolean.TRUE;
        }

        return new NudgeToolScoreDto(
                score.getScoreName(),
                score.getScoreMinValue(),
                score.getFromPercent(),
                score.getToPercent(),
                score.getMdiIcon(),
                disabled,
                edition.localise(score.getTitle()),
                edition.localise(score.getDescription()));
    }

    /**
     * Composite scores the batch computes for a vertical, by its own rule ({@link ParticipatingScoreHelper}). None when
     * the configuration cannot be scored: the batch then computes none either, and the category stays served.
     */
    private Set<String> computedCompositeScores(VerticalConfig verticalConfig) {
        if (verticalConfig == null || verticalConfig.getAttributesConfig() == null
                || verticalConfig.getAttributesConfig().getConfigs() == null
                || verticalConfig.getImpactScoreConfig() == null) {
            return Set.of();
        }
        try {
            return ParticipatingScoreHelper.buildNormalizedParticipatingScores(verticalConfig).keySet();
        } catch (IllegalStateException e) {
            LOGGER.warn("No composite score offered for vertical {}: {}", verticalConfig.getId(), e.getMessage());
            return Set.of();
        }
    }

    private List<NudgeToolSubsetGroupDto> mapNudgeToolSubsetGroups(List<NudgeToolSubsetGroup> subsetGroups,
            Edition edition) {
        return defaultList(subsetGroups).stream()
                .map(group -> mapNudgeToolSubsetGroup(group, edition))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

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
     * Map configured vertical subsets (curated selections) to DTOs.
     */
    private List<VerticalSubsetDto> mapVerticalSubsets(List<VerticalSubset> subsets, Edition edition) {
        return defaultList(subsets).stream()
                .map(subset -> mapVerticalSubset(subset, edition))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /**
     * Map configured vertical sub-categories (search-intent pages) to DTOs.
     */
    private List<VerticalSubCategoryDto> mapVerticalSubCategories(List<VerticalSubCategory> subCategories,
                                                                 Edition edition) {
        return defaultList(subCategories).stream()
                .map(subCategory -> mapVerticalSubCategory(subCategory, edition))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /**
     * Map an individual vertical sub-category entry.
     */
    private VerticalSubCategoryDto mapVerticalSubCategory(VerticalSubCategory subCategory,
                                                         Edition edition) {
        if (subCategory == null) {
            return null;
        }

        return new VerticalSubCategoryDto(
                subCategory.getId(),
                edition.localise(subCategory.getSlug()),
                edition.localise(subCategory.getH1Title()),
                edition.localise(subCategory.getDescription()),
                mapVerticalSubCategoryHeroBlock(subCategory, edition),
                mapVerticalSubCategoryReadMore(subCategory, edition),
                edition.localise(subCategory.getMetaTitle()),
                edition.localise(subCategory.getMetaDescription()),
                edition.localise(subCategory.getMetaOpenGraphTitle()),
                edition.localise(subCategory.getMetaOpenGraphDescription()),
                subCategory.getImage(),
                normalizeSubsetCriteria(subCategory.getActivatedFilters()));
    }

    /**
     * Map the optional sub-category hero block.
     *
     * @param subCategory source sub-category
     * @param edition edition of the site
     * @return localized hero block or {@code null}
     */
    private VerticalSubCategoryHeroBlockDto mapVerticalSubCategoryHeroBlock(VerticalSubCategory subCategory,
                                                                           Edition edition) {
        if (subCategory.getHeroBlock() == null) {
            return null;
        }

        return new VerticalSubCategoryHeroBlockDto(
                edition.localise(subCategory.getHeroBlock().getTitle()),
                edition.localise(subCategory.getHeroBlock().getBody()),
                subCategory.getHeroBlock().getMdiIcon());
    }

    /**
     * Map the optional sub-category read-more block.
     *
     * @param subCategory source sub-category
     * @param edition edition of the site
     * @return localized read-more block or {@code null}
     */
    private VerticalSubCategoryReadMoreDto mapVerticalSubCategoryReadMore(VerticalSubCategory subCategory,
                                                                         Edition edition) {
        if (subCategory.getReadMore() == null) {
            return null;
        }

        return new VerticalSubCategoryReadMoreDto(
                edition.localise(subCategory.getReadMore().getTitle()),
                edition.localise(subCategory.getReadMore().getShortText()),
                edition.localise(subCategory.getReadMore().getLongText()));
    }

    /**
     * Map an individual vertical subset entry.
     */
    private VerticalSubsetDto mapVerticalSubset(VerticalSubset subset, Edition edition) {
        if (subset == null) {
            return null;
        }
        List<SubsetCriteria> criterias = normalizeSubsetCriteria(subset.getCriterias());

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
     * Copy configured criteria and ensure percentile filters expose an operator.
     */
    private List<SubsetCriteria> normalizeSubsetCriteria(List<SubsetCriteria> criterias) {
        return defaultList(criterias).stream()
            .filter(Objects::nonNull)
            .map(criteria -> {
                SubsetCriteria copy = new SubsetCriteria();
                copy.setField(criteria.getField());
                copy.setOperator(criteria.getOperator());
                copy.setValue(criteria.getValue());
                copy.setFromPercent(criteria.getFromPercent());
                copy.setToPercent(criteria.getToPercent());

                if ((copy.getFromPercent() != null || copy.getToPercent() != null) && copy.getOperator() == null) {
                    copy.setOperator(SubsetCriteriaOperator.RANKING_PERCENTILE);
                }
                return copy;
            })
            .collect(Collectors.toList());
    }

    /**
     * Map feature group definitions used to organise characteristics in the UI.
     */
    private List<FeatureGroupDto> mapFeatureGroups(List<FeatureGroup> featureGroups, Edition edition) {
        return defaultList(featureGroups).stream()
                .map(featureGroup -> mapFeatureGroup(featureGroup, edition))
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    /**
     * Map a single feature group entry.
     */
    private FeatureGroupDto mapFeatureGroup(FeatureGroup featureGroup, Edition edition) {
        if (featureGroup == null) {
            return null;
        }
        return new FeatureGroupDto(
                featureGroup.getIcecatCategoryFeatureGroupId(),
                edition.localise(featureGroup.getName()),
                defaultList(featureGroup.getFeaturesId()));
    }

    /**
     * Defensive helper returning an empty map when the source is {@code null}.
     */
    private <K, V> Map<K, V> defaultMap(Map<K, V> map) {
        return map == null ? Collections.emptyMap() : map;
    }

    /**
     * Defensive helper returning an empty list when the source is {@code null}.
     */
    private <T> List<T> defaultList(List<T> list) {
        return list == null ? Collections.emptyList() : list;
    }

    /**
     * Defensive helper returning an empty set when the source is {@code null}.
     */
    private <T> Set<T> defaultSet(Set<T> set) {
        return set == null ? Collections.emptySet() : set;
    }

    /**
     * Slugs of the buying guides that the vertical has in this edition.
     */
    private List<String> guides(VerticalConfig verticalConfig, Edition edition) {
        return verticalConfig.guides(edition).stream().map(BuyingGuide::slug).toList();
    }

    /**
     * Titles of the buying guides that the vertical has in this edition, by slug.
     */
    private Map<String, String> guideTitles(VerticalConfig verticalConfig, Edition edition) {
        Map<String, String> titles = new LinkedHashMap<>();
        for (BuyingGuide guide : verticalConfig.guides(edition)) {
            if (guide.title() != null) {
                titles.put(guide.slug(), guide.title());
            }
        }
        return titles;
    }

    /**
     * Build the URL to the medium sized vertical illustration.
     */
    private String mapVerticalImageMedium(VerticalConfig verticalConfig) {
        return mapVerticalImage(verticalConfig, "-360.webp");
    }

    /**
     * Build the URL to the small sized vertical illustration.
     */
    private String mapVerticalImageSmall(VerticalConfig verticalConfig) {
        return mapVerticalImage(verticalConfig, "-100.webp");
    }

    /**
     * Build the URL to the large vertical illustration used on landing pages.
     */
    private String mapVerticalImageLarge(VerticalConfig verticalConfig) {
        return mapVerticalImage(verticalConfig, ".webp");
    }

    private String mapVerticalImage(VerticalConfig verticalConfig, String suffix) {
        if (verticalConfig == null) {
            return null;
        }

        String configuredImage = verticalConfig.getVerticalImage();
        if (!StringUtils.hasText(configuredImage)) {
            return null;
        }

        if (configuredImage.startsWith("/")) {
            // In case of relative path, assume the image is served by the frontend.
            return configuredImage;
        }

        if (!StringUtils.hasText(apiProperties.getResourceRootPath())) {
            return null;
        }

        // Else, a resource handled by the static server
        return apiProperties.getResourceRootPath() + IMAGE_PREFIX + verticalConfig.getId() + suffix;
    }
}
