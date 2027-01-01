package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.open4goods.nudgerfrontapi.service.ProductDtoFixtures.MAPPER;


import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.ImpactScoreAuditTexts;
import org.open4goods.model.ai.ImpactScoreAiResult;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreGradeDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreCriterionSourceDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreCriterionConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.AttributeConfigDto;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ImpactScoreCriterionRationale;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScorePositionLabel;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ParticipatingScoreHelper;
import org.open4goods.model.vertical.ProductCategory;
import org.open4goods.model.vertical.ProductI18nElements;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.nudgerfrontapi.config.properties.ApiProperties;
import org.open4goods.nudgerfrontapi.dto.category.CategoryBreadcrumbItemDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreAuditDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreBrandSourceDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreConfigDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScorePositionLabelDto;
import org.open4goods.nudgerfrontapi.dto.category.ImpactScoreReservedPlacesDto;
import org.open4goods.nudgerfrontapi.dto.category.NudgeToolScoreDto;
import org.open4goods.nudgerfrontapi.dto.category.RefineGroupDto;
import org.open4goods.nudgerfrontapi.dto.category.VerticalConfigFullDto;
import org.open4goods.model.localization.Edition;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.GoogleTaxonomyService;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

class CategoryMappingServiceFullDtoTest {

    private CategoryMappingService service;
    private GoogleTaxonomyService googleTaxonomyService;

    @BeforeEach
    void setUp() throws Exception {
        ApiProperties apiProperties = new ApiProperties();
        googleTaxonomyService = mock(GoogleTaxonomyService.class);
        service = new CategoryMappingService(apiProperties, googleTaxonomyService,
                ImpactScoreBrandSourceServiceTest.service("2026-12-18"), mock(EditionIndexingService.class));
    }

    @Test
    void toVerticalConfigFullDtoBuildsFullBreadcrumbPaths() {
        ProductCategory electronics = new ProductCategory(1, "Appareils électroniques", "fr");

        ProductCategory video = new ProductCategory(2, "Vidéo", "fr");
        video.setParent(electronics);
        electronics.addChild(video);

        ProductCategory televisions = new ProductCategory(3, "Téléviseurs", "fr");
        televisions.setParent(video);
        video.addChild(televisions);

        when(googleTaxonomyService.byId(3)).thenReturn(televisions);

        VerticalConfig config = new VerticalConfig();
        config.setId("tv");
        config.setEnabled(true);
        config.setGoogleTaxonomyId(3);

        VerticalConfigFullDto dto = service.toVerticalConfigFullDto(config, Edition.FR_FR);

        assertThat(dto.breadCrumb())
                .extracting(CategoryBreadcrumbItemDto::title)
                .containsExactly("Appareils électroniques", "Vidéo", "Téléviseurs");
        assertThat(dto.breadCrumb())
                .extracting(CategoryBreadcrumbItemDto::link)
                .containsExactly(
                        "/categories/appareils-electroniques",
                        "/categories/appareils-electroniques/video",
                        "/categories/appareils-electroniques/video/televiseurs");
    }

    /** ADR 0025: a category without texts in the language has null texts, never the French ones (GOU-4376). */
    @Test
    void editionWithoutTranslationHasNullTexts() {
        ProductI18nElements french = new ProductI18nElements();
        french.setVerticalHomeTitle("Téléviseurs");
        french.setVerticalHomeDescription("Comparez les téléviseurs");
        french.setVerticalHomeUrl("televiseurs");
        VerticalConfig config = new VerticalConfig();
        config.setId("tv");
        config.setI18n(new HashMap<>(Map.of("fr", french, "default", french)));

        VerticalConfigFullDto inFrench = service.toVerticalConfigFullDto(config, Edition.FR_FR);
        assertThat(inFrench.verticalHomeTitle()).isEqualTo("Téléviseurs");
        assertThat(inFrench.verticalHomeUrl()).isEqualTo("televiseurs");

        VerticalConfigFullDto untranslated = service.toVerticalConfigFullDto(config, Edition.DE_AT);
        assertThat(untranslated.verticalHomeTitle()).isNull();
        assertThat(untranslated.verticalHomeDescription()).isNull();
        assertThat(untranslated.verticalHomeUrl()).isNull();
    }

    /** GOU-1882: the category exposes the vertical's current ImpactScore methodology. */
    @Test
    void impactScoreConfigExposesTheCurrentMethodology() {
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        v2.setMinRealWeightCoverage(0.6);
        v2.setMinRealCriteriaCount(2);
        v2.setPositionLabels(List.of(new ImpactScorePositionLabel("excellent", 0.9),
                new ImpactScorePositionLabel("poor", 0.0)));
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 0.8, "DATA_QUALITY", 0.2)));
        impactScoreConfig.setV2(v2);
        VerticalConfig config = new VerticalConfig();
        config.setId("tv");
        config.setImpactScoreConfig(impactScoreConfig);

        ImpactScoreConfigDto v1 = service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig();
        assertThat(v1.methodologyVersion()).isEqualTo(1);
        assertThat(v1.criteriasPonderation()).containsOnlyKeys("ENERGY", "DATA_QUALITY");
        assertThat(v1.minRealWeightCoverage()).isNull();
        assertThat(v1.minRealCriteriaCount()).isNull();
        assertThat(v1.positionLabels()).isEmpty();

        impactScoreConfig.setMethodologyVersionOverride(2);
        ImpactScoreConfigDto v2Dto = service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig();
        assertThat(v2Dto.methodologyVersion()).isEqualTo(2);
        assertThat(v2Dto.criteriasPonderation()).containsOnlyKeys("ENERGY");
        assertThat(v2Dto.minRealWeightCoverage()).isEqualTo(0.6);
        assertThat(v2Dto.minRealCriteriaCount()).isEqualTo(2);
        assertThat(v2Dto.positionLabels()).containsExactly(new ImpactScorePositionLabelDto("excellent", 0.9),
                new ImpactScorePositionLabelDto("poor", 0.0));
    }

    /** GOU-4437: the method exposes the active brand criteria, and nothing while they are not active. */
    @Test
    void impactScoreConfigExposesTheBrandCriteriaOnlyWhenActive() {
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        v2.setBrandCriteriasPonderation(new HashMap<>(Map.of("BRAND_RELIABILITY", 0.05)));
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        impactScoreConfig.setV2(v2);
        impactScoreConfig.setMethodologyVersionOverride(2);
        VerticalConfig config = new VerticalConfig();
        config.setId("washing-machine");
        config.setImpactScoreConfig(impactScoreConfig);

        ImpactScoreConfigDto flagEmpty = service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig();
        assertThat(flagEmpty.brandCriteriaEnabled()).isNull();
        assertThat(flagEmpty.brandCriteriasPonderation()).isNull();
        Map<String, Object> json = MAPPER.convertValue(flagEmpty, Map.class);
        assertThat(json.keySet()).as("an old client sees no new field").containsExactlyInAnyOrder("criteriasPonderation",
                "methodologyVersion", "minRealWeightCoverage", "minRealCriteriaCount", "positionLabels",
                "methodologyRevision", "audit");

        impactScoreConfig.setBrandCriteriaEnabled(true);
        ImpactScoreConfigDto active = service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig();
        assertThat(active.brandCriteriaEnabled()).isTrue();
        assertThat(active.brandCriteriasPonderation()).containsExactly(Map.entry("BRAND_RELIABILITY", 0.05));
        assertThat(active.criteriasPonderation()).containsOnlyKeys("ENERGY", "BRAND_RELIABILITY");
        assertThat(active.methodologyRevision()).isNotEqualTo(flagEmpty.methodologyRevision());
        // GOU-4438: source, edition in force and weight of each active brand criterion
        assertThat(active.brandCriteria()).containsExactly(new ImpactScoreBrandSourceDto("BRAND_RELIABILITY",
                "FNAC_DARTY_SERVICE_BAROMETER", "2026", "2026-03-12", "https://example.org/barometre-2026", 0.05));

        impactScoreConfig.setMethodologyVersionOverride(1);
        ImpactScoreConfigDto v1 = service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig();
        assertThat(v1.brandCriteriaEnabled()).as("flag set, but V1 never takes the brand").isNull();
        assertThat(v1.brandCriteriasPonderation()).isNull();
        assertThat(v1.brandCriteria()).isNull();
    }

    /** GOU-5744: absent from the list and from the method while the environment does not list the vertical. */
    @Test
    void reservedPlacesAreExposedOnlyWhenTheyApply() {
        ImpactScoreReservedPlaces reserved = new ImpactScoreReservedPlaces();
        reserved.setPlaces(10);
        reserved.setMinRealWeightCoverage(0.8);
        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        v2.setReservedPlaces(reserved);
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setV2(v2);
        impactScoreConfig.setMethodologyVersionOverride(2);
        VerticalConfig config = new VerticalConfig();
        config.setId("tv");
        config.setImpactScoreConfig(impactScoreConfig);

        assertThat(MAPPER.convertValue(service.toVerticalConfigDto(config, Edition.FR_FR), Map.class))
                .doesNotContainKey("reservedPlaces");
        assertThat(MAPPER.convertValue(service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig(),
                Map.class)).doesNotContainKey("reservedPlaces");

        impactScoreConfig.setReservedPlacesEnabled(true);
        ImpactScoreReservedPlacesDto expected = new ImpactScoreReservedPlacesDto(10, 0.8);
        assertThat(service.toVerticalConfigDto(config, Edition.FR_FR).reservedPlaces()).isEqualTo(expected);
        assertThat(service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig().reservedPlaces())
                .isEqualTo(expected);
    }

    /** GOU-1901: the useful texts of the stored AI audit reach the method page, without the raw prompt. */
    @Test
    void impactScoreConfigExposesTheUsefulTextsOfTheAudit() {
        ImpactScoreAiResult aiResult = new ImpactScoreAiResult();
        ImpactScoreAiResult.Positioning positioning = new ImpactScoreAiResult.Positioning();
        positioning.whatItMeansForUsers = "Compare within the category.";
        positioning.notAnAbsoluteFootprint = true;
        aiResult.setPositioning(positioning);
        ImpactScoreAiResult.GapAnalysis gap = new ImpactScoreAiResult.GapAnalysis();
        gap.whatIsMissingVsFullLca = "Manufacturing is not measured.";
        gap.mitigations = List.of("Stay within the category.");
        aiResult.setGapAnalysis(gap);
        ImpactScoreAiResult.CriteriaWeight criterion = new ImpactScoreAiResult.CriteriaWeight();
        criterion.criterion = "ENERGY";
        criterion.weight = 0.8;
        criterion.directionality = "lower_is_better";
        criterion.rationale = "Use phase dominates.";
        aiResult.setCriteriaWeights(List.of(criterion));
        ImpactScoreAiResult.Source used = new ImpactScoreAiResult.Source();
        used.id = "S1";
        used.title = "Energy label";
        used.used = true;
        ImpactScoreAiResult.Source unused = new ImpactScoreAiResult.Source();
        unused.id = "S2";
        unused.used = false;
        aiResult.setSources(List.of(used, unused));
        ImpactScoreConfig impactScoreConfig = new ImpactScoreConfig();
        impactScoreConfig.setCriteriasPonderation(new HashMap<>(Map.of("ENERGY", 1.0)));
        impactScoreConfig.setAiResult(aiResult);
        VerticalConfig config = new VerticalConfig();
        config.setId("tv");
        config.setImpactScoreConfig(impactScoreConfig);

        ImpactScoreAuditDto audit = service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig().audit();

        assertThat(audit.whatItMeansForUsers()).isEqualTo("Compare within the category.");
        assertThat(audit.notAnAbsoluteFootprint()).isTrue();
        assertThat(audit.whatIsMissingVsFullLca()).isEqualTo("Manufacturing is not measured.");
        assertThat(audit.mitigations()).containsExactly("Stay within the category.");
        assertThat(audit.criteria()).singleElement().satisfies(c -> {
            assertThat(c.key()).isEqualTo("ENERGY");
            assertThat(c.rationale()).isEqualTo("Use phase dominates.");
        });
        assertThat(audit.sources()).extracting("id").containsExactly("S1");

        // GOU-5238: another edition has its own texts for what names a market, and no audit without them
        assertThat(service.toVerticalConfigFullDto(config, Edition.FR_BE).impactScoreConfig().audit()).isNull();
        ImpactScoreAuditTexts belgian = new ImpactScoreAuditTexts("UE/Belgique", "Comparer en Belgique.", null,
                null, null, Map.of("ENERGY", "Texte belge."));
        impactScoreConfig.setAuditTextsByEdition(Map.of("fr-BE", belgian, "de-AT", belgian));
        ImpactScoreAuditDto belgium = service.toVerticalConfigFullDto(config, Edition.FR_BE).impactScoreConfig()
                .audit();
        assertThat(belgium.whatItMeansForUsers()).isEqualTo("Comparer en Belgique.");
        assertThat(belgium.criteria()).singleElement().satisfies(c -> {
            assertThat(c.weight()).isEqualTo(0.8);
            assertThat(c.rationale()).isEqualTo("Texte belge.");
        });
        assertThat(belgium.whatIsMissingVsFullLca()).isEqualTo("Manufacturing is not measured.");
        assertThat(belgium.sources()).isEqualTo(audit.sources());
        assertThat(service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig().audit())
                .isEqualTo(audit);
        assertThat(service.toVerticalConfigFullDto(config, Edition.DE_AT).impactScoreConfig().audit())
                .as("GOU-4380: a text is missing, the French one never shows").isNull();
        impactScoreConfig.setAuditTextsByEdition(Map.of("de-AT", new ImpactScoreAuditTexts("EU/Österreich", "Bedeutung.",
                "Nutzen.", "Lücken.", List.of("Abhilfe."), Map.of("ENERGY", "Begründung."))));
        ImpactScoreAuditDto austria = service.toVerticalConfigFullDto(config, Edition.DE_AT).impactScoreConfig()
                .audit();
        assertThat(austria.whatItMeansForUsers()).isEqualTo("Bedeutung.");
        assertThat(austria.whyRelativeIsStillUseful()).isEqualTo("Nutzen.");
        assertThat(austria.whatIsMissingVsFullLca()).isEqualTo("Lücken.");
        assertThat(austria.mitigations()).containsExactly("Abhilfe.");
        assertThat(austria.criteria()).singleElement().satisfies(c -> {
            assertThat(c.weight()).isEqualTo(0.8);
            assertThat(c.rationale()).isEqualTo("Begründung.");
        });
        assertThat(austria.sources()).isEqualTo(audit.sources());

        impactScoreConfig.setAiResult(null);
        assertThat(service.toVerticalConfigFullDto(config, Edition.FR_FR).impactScoreConfig().audit()).isNull();
        assertThat(service.toVerticalConfigFullDto(config, Edition.FR_BE).impactScoreConfig().audit()).isNull();
    }

    /**
     * GOU-5454: on the real YAML of every vertical, the wizard offers exactly the composite scores the batch computes
     * ({@link ParticipatingScoreHelper}), else a choice finds no product (no oven has DURABILITY since GOU-5422, no air
     * conditioner has REPARABILITY). The expected list is written here so that a vertical that gains or loses a choice
     * is a visible change.
     */
    @Test
    void wizardOffersExactlyTheCompositeScoresTheBatchComputes() throws Exception {
        VerticalsConfigService verticals = new VerticalsConfigService(new SerialisationService(), googleTaxonomyService,
                new PathMatchingResourcePatternResolver());
        Map<String, List<String>> offered = new TreeMap<>();
        Map<String, Set<String>> computed = new TreeMap<>();
        for (VerticalConfig vertical : verticals.getConfigsWithoutDefault()) {
            offered.put(vertical.getId(), offeredScores(vertical));
            computed.put(vertical.getId(), ParticipatingScoreHelper.buildNormalizedParticipatingScores(vertical).keySet());
        }

        assertThat(offered).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
                Map.entry("air-conditioner", List.of("ENERGY_CONSUMPTION", "DURABILITY")),
                Map.entry("dishwasher", List.of("ENERGY_CONSUMPTION", "DURABILITY", "REPARABILITY")),
                Map.entry("freezer", List.of("ENERGY_CONSUMPTION", "DURABILITY")),
                Map.entry("laptop", List.of("REPARABILITY")),
                Map.entry("monitor", List.of("ENERGY_CONSUMPTION", "DURABILITY")),
                Map.entry("oven", List.of("ENERGY_CONSUMPTION")),
                Map.entry("refrigerator", List.of("ENERGY_CONSUMPTION", "DURABILITY")),
                Map.entry("smartphones", List.of("ENERGY_CONSUMPTION", "DURABILITY", "REPARABILITY")),
                Map.entry("tablet", List.of("ENERGY_CONSUMPTION", "DURABILITY", "REPARABILITY")),
                Map.entry("tv", List.of("ENERGY_CONSUMPTION", "DURABILITY", "REPARABILITY")),
                Map.entry("washing-machine", List.of("ENERGY_CONSUMPTION", "DURABILITY", "REPARABILITY")),
                Map.entry("wine-cooler", List.of("ENERGY_CONSUMPTION", "DURABILITY"))));
        assertThat(computed).allSatisfy((id, scores) -> assertThat(offered.get(id)).as("wizard scores of %s", id)
                .containsExactlyInAnyOrderElementsOf(scores));
    }

    /** A configuration the batch cannot compute offers no composite score, and the category is still served. */
    @Test
    void wizardHidesCompositeScoresTheConfigurationCannotCompute() throws Exception {
        VerticalConfig tv = new VerticalsConfigService(new SerialisationService(), googleTaxonomyService,
                new PathMatchingResourcePatternResolver()).getConfigById("tv");
        tv.getImpactScoreConfig().setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V1);
        assertThat(offeredScores(tv)).as("V1").contains("REPARABILITY");

        tv.getImpactScoreConfig().setCriteriasPonderation(Map.of());
        assertThat(offeredScores(tv)).as("V1 criteria without weight").isEmpty();
        tv.setImpactScoreConfig(null);
        assertThat(offeredScores(tv)).as("no ImpactScore").isEmpty();
    }

    private List<String> offeredScores(VerticalConfig vertical) {
        return service.toVerticalConfigFullDto(vertical, Edition.FR_FR).nudgeToolConfig().scores().stream()
                .filter(score -> !Boolean.TRUE.equals(score.disabled())).map(NudgeToolScoreDto::scoreName).toList();
    }

    /** GOU-5126: the column of the category page, as the real TV YAML gives it, in the language of the edition. */
    @Test
    void refineGroupsOfTheTvYamlAreExposedLocalised() throws Exception {
        VerticalConfig tv = new VerticalsConfigService(new SerialisationService(), googleTaxonomyService,
                new PathMatchingResourcePatternResolver()).getConfigById("tv");

        VerticalConfigFullDto fr = service.toVerticalConfigFullDto(tv, Edition.FR_FR);

        assertThat(fr.refineGroups()).extracting(RefineGroupDto::id)
                .containsExactly("size", "budget", "condition", "impactscore", "panel");
        RefineGroupDto size = fr.refineGroups().get(0);
        assertThat(size.type()).isEqualTo("options");
        assertThat(size.layout()).isEqualTo("tiles");
        assertThat(size.collapsed()).isFalse();
        assertThat(size.title()).isEqualTo("Taille d'écran");
        assertThat(size.helpLink()).isEqualTo(new RefineGroupDto.RefineHelpLinkDto("Quelle taille choisir ?",
                "/blog/quelle-taille-de-tv-choisir-pour-son-salon"));
        assertThat(size.options()).hasSize(6)
                .contains(new RefineGroupDto.RefineOptionDto("tv_55_inches", null, "55″", "139 cm"));
        assertThat(size.other()).isEqualTo(new RefineGroupDto.RefineOtherFilterDto("Autre taille", "DIAGONALE_POUCES"));
        RefineGroupDto condition = fr.refineGroups().get(2);
        assertThat(condition).isEqualTo(
                new RefineGroupDto("condition", "condition", "État", "tiles", false, null, List.of(), null));
        assertThat(fr.refineGroups().get(3).options().get(0))
                .isEqualTo(new RefineGroupDto.RefineOptionDto(null, "impact_low", "Mieux classés", "1er tiers"));
        assertThat(fr.refineFilters()).containsExactly("BRAND", "FREQUENCY_RATE", "HDMI_PORTS_QUANTITY");
        assertThat(fr.comparisonCriteria()).isEqualTo("le prix, la consommation et l'Impact Score");

        // Belgium reads the French texts of the catalogue, without the link to an article written for France
        VerticalConfigFullDto belgium = service.toVerticalConfigFullDto(tv, Edition.FR_BE);
        assertThat(belgium.refineGroups()).extracting(RefineGroupDto::title)
                .containsExactlyElementsOf(fr.refineGroups().stream().map(RefineGroupDto::title).toList());
        assertThat(belgium.refineGroups()).allSatisfy(group -> assertThat(group.helpLink()).isNull());
        assertThat(belgium.comparisonCriteria()).isEqualTo(fr.comparisonCriteria());

        // Same groups with their German texts, without the link to a French blog article (GOU-4381)
        VerticalConfigFullDto austria = service.toVerticalConfigFullDto(tv, Edition.DE_AT);
        assertThat(austria.refineGroups()).extracting(RefineGroupDto::id)
                .containsExactly("size", "budget", "condition", "impactscore", "panel");
        assertThat(austria.refineGroups()).allSatisfy(group -> {
            assertThat(group.title()).isNotBlank();
            assertThat(group.helpLink()).isNull();
            assertThat(group.options()).allSatisfy(option -> assertThat(option.label()).isNotBlank());
        });
        assertThat(austria.refineGroups().get(0).title()).isNotEqualTo(size.title());
        assertThat(austria.comparisonCriteria()).isNotBlank().isNotEqualTo(fr.comparisonCriteria());
    }

    // GOU-5825: ImpactScore version 3 in the category (docs/impactscore/v3-design.md)

    private static final List<String> RATED_VERTICALS = List.of("air-conditioner", "dishwasher", "freezer", "oven",
            "refrigerator", "smartphones", "tv", "washing-machine", "wine-cooler");

    /** The shipped verticals, the rated ones in version 3 on their provisional scale, as a test may load them. */
    private VerticalsConfigService versionThree(Set<String> brandVerticals) {
        return new VerticalsConfigService(new SerialisationService(), googleTaxonomyService,
                new PathMatchingResourcePatternResolver(), String.join(":3,", RATED_VERTICALS) + ":3", brandVerticals,
                Set.of(), true);
    }

    private static ImpactScoreCriterionRationale rationale(String french, String title, String url) {
        ImpactScoreCriterionRationale.Source source = new ImpactScoreCriterionRationale.Source();
        source.setTitle(title);
        source.setUrl(url);
        ImpactScoreCriterionRationale rationale = new ImpactScoreCriterionRationale();
        rationale.setSentence(new HashMap<>(Map.of("fr", french)));
        rationale.setSources(List.of(source));
        return rationale;
    }

    /**
     * The criterion that blocks the merge: while version 3 is off, the shipped {@code v3} block, even with the reason of
     * a weight written in it, changes no character of the category, in any edition.
     */
    @Test
    void dormantVersionThreeBlockChangesNoCharacterOfACategory() throws Exception {
        VerticalsConfigService shipped = new VerticalsConfigService(new SerialisationService(), googleTaxonomyService,
                new PathMatchingResourcePatternResolver());
        VerticalsConfigService without = new VerticalsConfigService(new SerialisationService(), googleTaxonomyService,
                new PathMatchingResourcePatternResolver());
        for (String id : RATED_VERTICALS) {
            ImpactScoreConfig config = shipped.getConfigById(id).getImpactScoreConfig();
            assertThat(config.getV3()).as("%s ships a v3 block", id).isNotNull();
            assertThat(config.isV3Active()).as("%s is not in version 3", id).isFalse();
            config.getV3().setCriteriaRationales(new HashMap<>(Map.of("WARRANTY",
                    rationale("Une phrase.", "Une source", "https://example.org/source"))));
            ImpactScoreConfig bare = without.getConfigById(id).getImpactScoreConfig();
            bare.setV3(null);
            for (Edition edition : Edition.values()) {
                String full = MAPPER.writeValueAsString(service.toVerticalConfigFullDto(shipped.getConfigById(id), edition));
                assertThat(full).as("%s %s", id, edition)
                        .isEqualTo(MAPPER.writeValueAsString(
                                service.toVerticalConfigFullDto(without.getConfigById(id), edition)))
                        .doesNotContain("scaleRevision", "scaleDate", "lowValueRule", "worstValue");
                assertThat(MAPPER.writeValueAsString(service.toVerticalConfigDto(shipped.getConfigById(id), edition)))
                        .as("%s %s, summary", id, edition).isEqualTo(MAPPER.writeValueAsString(
                                service.toVerticalConfigDto(without.getConfigById(id), edition)));
            }
        }
    }

    /**
     * Criterion of the card: for each rated criterion of each vertical, the scale of the API is the one of the engine.
     * The engine is asked for the note of each published value ({@link ImpactScoreConfig#relative}).
     */
    @Test
    void inVersionThreeTheScaleOfEachCriterionIsTheOneOfTheEngine() throws Exception {
        VerticalsConfigService verticals = versionThree(Set.of());
        int bounds = 0;
        int grades = 0;
        int audited = 0;
        for (String id : RATED_VERTICALS) {
            VerticalConfig vertical = verticals.getConfigById(id);
            ImpactScoreConfig config = vertical.getImpactScoreConfig();
            ImpactScoreConfigDto dto = service.toVerticalConfigFullDto(vertical, Edition.FR_FR).impactScoreConfig();

            assertThat(dto.methodologyVersion()).as(id).isEqualTo(3);
            assertThat(dto.scaleRevision()).as(id).isEqualTo(config.getScaleRevision()).matches("[0-9a-f]{8}");
            assertThat(dto.scaleDate()).as(id).isEqualTo(config.getScale().getExportDate());
            assertThat(dto.lowValueRule()).as(id).isEqualTo(config.getScale().getLowValueRule().name());
            assertThat(dto.criteria()).as("%s: one entry per weighted criterion, heaviest first", id)
                    .extracting(ImpactScoreCriterionConfigDto::criterion)
                    .containsExactlyInAnyOrderElementsOf(config.activeCriteriasPonderation().keySet());
            assertThat(dto.criteria()).extracting(ImpactScoreCriterionConfigDto::weight)
                    .isSortedAccordingTo(java.util.Comparator.reverseOrder());

            for (ImpactScoreCriterionConfigDto criterion : dto.criteria()) {
                String name = id + " " + criterion.criterion();
                AttributeConfig attribute = vertical.getAttributesConfig().getAttributeConfigByKey(criterion.criterion());
                ImpactScoreScale.Criterion frozen = config.frozenCriterion(criterion.criterion());
                assertThat(criterion.weight()).as(name)
                        .isEqualTo(config.activeCriteriasPonderation().get(criterion.criterion()));
                assertThat(criterion.type()).as(name).isNull();
                assertThat(criterion.lowValue()).as(name).isEqualTo(frozen.getLowValue());
                if ("grades".equals(criterion.scaleType())) {
                    grades++;
                    assertThat(criterion.worstValue()).as(name).isNull();
                    assertThat(criterion.bestValue()).as(name).isNull();
                    assertThat(criterion.grades()).as(name).extracting(ImpactScoreGradeDto::grade)
                            .containsExactlyInAnyOrderElementsOf(attribute.getNumericMapping().keySet());
                    for (ImpactScoreGradeDto grade : criterion.grades()) {
                        // What the batch stores for a product of this class: its number, then its note
                        assertThat(grade.value()).as("%s class %s", name, grade.grade())
                                .isEqualTo(attribute.getNumericMapping().get(grade.grade()));
                        assertThat(grade.relativeValue()).as("%s class %s", name, grade.grade())
                                .isEqualTo(config.relative(attribute, grade.value()));
                    }
                    assertThat(criterion.grades()).as("%s, best first", name)
                            .extracting(ImpactScoreGradeDto::relativeValue)
                            .isSortedAccordingTo(java.util.Comparator.reverseOrder());
                } else {
                    bounds++;
                    assertThat(criterion.scaleType()).as(name).isEqualTo("bounds");
                    assertThat(criterion.grades()).as(name).isNull();
                    assertThat(List.of(criterion.worstValue(), criterion.bestValue())).as("%s: the frozen bounds", name)
                            .containsExactlyInAnyOrder(frozen.getMin(), frozen.getMax());
                    assertThat(config.relative(attribute, criterion.worstValue())).as("%s worst", name).isZero();
                    assertThat(config.relative(attribute, criterion.bestValue())).as("%s best", name).isEqualTo(5.0);
                    assertThat(config.relative(attribute, (criterion.worstValue() + criterion.bestValue()) / 2))
                            .as("%s halfway", name).isCloseTo(2.5, org.assertj.core.api.Assertions.offset(1e-9));
                }
            }

            // The former scale of a rated criterion is not served beside the frozen one; the others keep theirs
            VerticalConfigFullDto full = service.toVerticalConfigFullDto(vertical, Edition.FR_FR);
            VerticalConfigFullDto versionTwo = service.toVerticalConfigFullDto(new VerticalsConfigService(
                    new SerialisationService(), googleTaxonomyService, new PathMatchingResourcePatternResolver())
                    .getConfigById(id), Edition.FR_FR);
            Map<String, AttributeConfigDto> before = new HashMap<>();
            versionTwo.attributesConfig().configs().forEach(attribute -> before.put(attribute.key(), attribute));
            for (AttributeConfigDto attribute : full.attributesConfig().configs()) {
                if (config.activeCriteriasPonderation().containsKey(attribute.key())) {
                    assertThat(attribute.scoring()).as("%s %s: former scale", id, attribute.key()).isNull();
                } else {
                    assertThat(MAPPER.writeValueAsString(attribute)).as("%s %s: not rated, unchanged", id, attribute.key())
                            .isEqualTo(MAPPER.writeValueAsString(before.get(attribute.key())));
                }
            }
            assertThat(full.popularAttributes())
                    .filteredOn(attribute -> config.activeCriteriasPonderation().containsKey(attribute.key()))
                    .as("%s: popular attributes", id).allSatisfy(attribute -> assertThat(attribute.scoring()).isNull());
            assertThat(service.toVerticalConfigDto(vertical, Edition.FR_FR).popularAttributes())
                    .filteredOn(attribute -> config.activeCriteriasPonderation().containsKey(attribute.key()))
                    .as("%s: popular attributes of the summary", id)
                    .allSatisfy(attribute -> assertThat(attribute.scoring()).isNull());

            // The audit of version 1 ("missing data is imputed to mean") is not served in version 3
            if (versionTwo.impactScoreConfig().audit() != null) {
                audited++;
            }
            assertThat(dto.audit()).as("%s: audit in version 3", id).isNull();
            assertThat(MAPPER.writeValueAsString(full)).as(id).doesNotContain("imputed");
        }
        assertThat(audited).as("verticals that serve their audit in version 2").isPositive();
        assertThat(bounds).as("criteria between two bounds").isPositive();
        assertThat(grades).as("criteria rated by class").isPositive();
    }

    /** The two cases the card names, on the washing machines. */
    @Test
    void inVersionThreeTheWarrantyRunsFromZeroToFiveYearsAndQuantilesAreNeverServedAsBounds() throws Exception {
        VerticalConfig washingMachine = versionThree(Set.of()).getConfigById("washing-machine");
        ImpactScoreConfig config = washingMachine.getImpactScoreConfig();
        Map<String, ImpactScoreCriterionConfigDto> criteria = new HashMap<>();
        service.toVerticalConfigFullDto(washingMachine, Edition.FR_FR).impactScoreConfig().criteria()
                .forEach(criterion -> criteria.put(criterion.criterion(), criterion));

        ImpactScoreCriterionConfigDto warranty = criteria.get("WARRANTY");
        assertThat(warranty.scaleType()).isEqualTo("bounds");
        assertThat(warranty.worstValue()).as("years worth 0").isZero();
        assertThat(warranty.bestValue()).as("years worth 5").isEqualTo(5.0);

        // Its bounds are chosen by quantiles (0.02 and 0.98) when the scale is generated: the API gives litres
        var chosen = config.getV3().getCriteriaScoring().get("WATER_CONSUMPTION").getNormalization();
        assertThat(chosen.getMethod()).isEqualTo(org.open4goods.model.vertical.scoring.ScoreNormalizationMethod.MINMAX_QUANTILE);
        ImpactScoreScale.Criterion frozen = config.frozenCriterion("WATER_CONSUMPTION");
        ImpactScoreCriterionConfigDto water = criteria.get("WATER_CONSUMPTION");
        assertThat(water.worstValue()).as("litres worth 0: the more water, the worse").isEqualTo(frozen.getMax())
                .isGreaterThan(10.0);
        assertThat(water.bestValue()).as("litres worth 5").isEqualTo(frozen.getMin()).isGreaterThan(10.0);
        assertThat(List.of(water.worstValue(), water.bestValue())).doesNotContain(chosen.getParams().getQuantileLow(),
                chosen.getParams().getQuantileHigh());

        // A class is read in its table: A to G for a washing machine
        ImpactScoreCriterionConfigDto energyClass = criteria.get("CLASSE_ENERGY");
        assertThat(energyClass.scaleType()).isEqualTo("grades");
        assertThat(energyClass.grades()).extracting(ImpactScoreGradeDto::grade)
                .containsExactly("A", "B", "C", "D", "E", "F", "G");
    }

    @Test
    void inVersionThreeAWeightGivesItsReasonInTheLanguageOfTheEditionAndABrandCriterionHasNoScale() throws Exception {
        VerticalConfig tv = versionThree(Set.of("tv")).getConfigById("tv");
        tv.getImpactScoreConfig().getV3().setCriteriaRationales(new HashMap<>(Map.of("WARRANTY",
                rationale("Le fabricant s'engage plus longtemps sur la tenue de l'appareil.", "Directive (UE) 2019/771",
                        "https://eur-lex.europa.eu/eli/dir/2019/771/oj"))));

        ImpactScoreConfigDto french = service.toVerticalConfigFullDto(tv, Edition.FR_BE).impactScoreConfig();
        ImpactScoreCriterionConfigDto warranty = french.criteria().stream()
                .filter(criterion -> "WARRANTY".equals(criterion.criterion())).findFirst().orElseThrow();
        assertThat(warranty.reason()).isEqualTo("Le fabricant s'engage plus longtemps sur la tenue de l'appareil.");
        assertThat(warranty.sources()).containsExactly(new ImpactScoreCriterionSourceDto("Directive (UE) 2019/771",
                "https://eur-lex.europa.eu/eli/dir/2019/771/oj"));
        assertThat(warranty.weight()).as("pro rata of the brand criterion")
                .isEqualTo(tv.getImpactScoreConfig().activeCriteriasPonderation().get("WARRANTY"));

        ImpactScoreCriterionConfigDto brand = french.criteria().stream()
                .filter(criterion -> "BRAND_RELIABILITY".equals(criterion.criterion())).findFirst().orElseThrow();
        assertThat(brand).isEqualTo(new ImpactScoreCriterionConfigDto("BRAND_RELIABILITY", 0.05, "brand", null, null,
                null, null, null, null, null));
        assertThat(MAPPER.writeValueAsString(brand)).as("absent, not null")
                .isEqualTo("{\"criterion\":\"BRAND_RELIABILITY\",\"weight\":0.05,\"type\":\"brand\"}");
        assertThat(french.criteria().stream().filter(criterion -> criterion.reason() == null)).as("nothing written")
                .hasSize(french.criteria().size() - 1);

        ImpactScoreCriterionConfigDto german = service.toVerticalConfigFullDto(tv, Edition.DE_AT).impactScoreConfig()
                .criteria().stream().filter(criterion -> "WARRANTY".equals(criterion.criterion())).findFirst()
                .orElseThrow();
        assertThat(german.reason()).as("never the French sentence in another language").isNull();
        assertThat(german.sources()).as("a source is a title and an address").isEqualTo(warranty.sources());

        // An empty sentence and a source without title are absent, never served empty
        tv.getImpactScoreConfig().getV3().setCriteriaRationales(new HashMap<>(Map.of("WARRANTY",
                rationale("  ", " ", "https://eur-lex.europa.eu/eli/dir/2019/771/oj"))));
        ImpactScoreCriterionConfigDto empty = service.toVerticalConfigFullDto(tv, Edition.FR_BE).impactScoreConfig()
                .criteria().stream().filter(criterion -> "WARRANTY".equals(criterion.criterion())).findFirst()
                .orElseThrow();
        assertThat(empty.reason()).isNull();
        assertThat(empty.sources()).isNull();
        assertThat(MAPPER.writeValueAsString(empty)).doesNotContain("\"reason\"", "\"sources\"", "\"\"");
    }

    /**
     * A criterion read in a value table (GOU-5825): the panel family of a TV is a code, 1 or 0, so the category gives the
     * note of each technology of the table and never "0 is worth 0, 1 or more are worth 5"; the GWP of a refrigerant is
     * a measure, so it stays between its two bounds.
     */
    @Test
    void inVersionThreeAValueTableOfCodesIsServedAsGradesAndATableOfMeasuresBetweenItsBounds() throws Exception {
        VerticalsConfigService verticals = versionThree(Set.of());
        VerticalConfig tv = verticals.getConfigById("tv");
        AttributeConfig family = weighPanelFamily(verticals, tv);
        ImpactScoreConfig config = tv.getImpactScoreConfig();
        ImpactScoreCriterionValueTable table = config.criterionValueTable("DISPLAY_PANEL_FAMILY");

        ImpactScoreCriterionConfigDto panel = criterion(tv, Edition.FR_FR, "DISPLAY_PANEL_FAMILY");
        assertThat(panel.scaleType()).isEqualTo("grades");
        assertThat(panel.worstValue()).isNull();
        assertThat(panel.bestValue()).isNull();
        assertThat(panel.lowValue()).isEqualTo(config.frozenCriterion("DISPLAY_PANEL_FAMILY").getLowValue());
        assertThat(panel.grades()).as("one grade per value of the table, labelled in French, best first")
                .extracting(ImpactScoreGradeDto::grade).containsExactly("LCD", "LED", "Mini LED", "NanoCell",
                        "Neo QLED", "QLED", "QNED", "OLED", "QD-OLED");
        assertThat(panel.grades()).as("neither Micro LED nor plasma: out of the table, so unknown")
                .extracting(ImpactScoreGradeDto::grade).doesNotContain("Micro LED", "Plasma");
        Map<String, ImpactScoreGradeDto> grades = new HashMap<>();
        panel.grades().forEach(grade -> grades.put(grade.grade(), grade));
        assertThat(grades.get("OLED")).isEqualTo(new ImpactScoreGradeDto("OLED", 0.0, 0.0));
        assertThat(grades.get("QD-OLED")).isEqualTo(new ImpactScoreGradeDto("QD-OLED", 0.0, 0.0));
        assertThat(grades.get("QLED")).isEqualTo(new ImpactScoreGradeDto("QLED", 1.0, 5.0));
        // What the batch stores for a TV of each technology, its number then its note, asked to the engine
        table.getValues().forEach((code, value) -> assertThat(grades.get(ImpactScoreV3Mapping.tableValueLabel(tv, table,
                code, Edition.FR_FR))).as(code).isEqualTo(new ImpactScoreGradeDto(ImpactScoreV3Mapping
                        .tableValueLabel(tv, table, code, Edition.FR_FR), value, config.relative(family, value))));
        // Several technologies are worth the same number: found by that number, the note is the same for all
        assertThat(panel.grades()).extracting(ImpactScoreGradeDto::value).containsOnly(0.0, 1.0);
        for (double number : List.of(0.0, 1.0)) {
            assertThat(panel.grades()).filteredOn(grade -> grade.value() == number).as("number %s", number)
                    .hasSizeGreaterThan(1).extracting(ImpactScoreGradeDto::relativeValue).containsOnly(
                            config.relative(family, number));
        }
        assertThat(ImpactScoreV3Mapping.tableValueLabel(tv, table, "CRT", Edition.FR_FR))
                .as("a value without label in the catalogue is named by its code").isEqualTo("CRT");
        assertThat(criterion(tv, Edition.DE_AT, "DISPLAY_PANEL_FAMILY").grades()).as("in German")
                .extracting(ImpactScoreGradeDto::grade).contains("Mini-LED", "QD-OLED").doesNotContain("Mini LED");
        assertThat(MAPPER.writeValueAsString(panel)).doesNotContain("worstValue", "bestValue");

        // A table of measures: R32 is worth 675, between the two bounds of the scale
        VerticalConfig airConditioner = verticals.getConfigById("air-conditioner");
        ImpactScoreConfig measures = airConditioner.getImpactScoreConfig();
        assertThat(measures.criterionValueTable("REFRIGERANT_GWP").getValues()).containsEntry("R32", 675.0);
        ImpactScoreCriterionConfigDto gwp = criterion(airConditioner, Edition.FR_FR, "REFRIGERANT_GWP");
        assertThat(gwp.scaleType()).isEqualTo("bounds");
        assertThat(gwp.grades()).isNull();
        assertThat(gwp.worstValue()).isEqualTo(measures.frozenCriterion("REFRIGERANT_GWP").getMax());
        assertThat(gwp.bestValue()).isEqualTo(measures.frozenCriterion("REFRIGERANT_GWP").getMin());

        // The bounds of a scale come from the products: a scale without the worst refrigerant puts every value of the
        // table on a bound, and the GWP is still a measure
        measures.frozenCriterion("REFRIGERANT_GWP").setMax(675.0);
        assertThat(criterion(airConditioner, Edition.FR_FR, "REFRIGERANT_GWP").scaleType()).isEqualTo("bounds");

        // Among the shipped categories, no other criterion is read in a value table
        for (String id : RATED_VERTICALS) {
            ImpactScoreConfig shipped = versionThree(Set.of()).getConfigById(id).getImpactScoreConfig();
            assertThat(shipped.activeCriteriasPonderation().keySet().stream()
                    .filter(key -> shipped.criterionValueTable(key) != null)).as(id)
                    .isSubsetOf("REFRIGERANT_GWP");
        }
    }

    private ImpactScoreCriterionConfigDto criterion(VerticalConfig vertical, Edition edition, String key) {
        return service.toVerticalConfigFullDto(vertical, edition).impactScoreConfig().criteria().stream()
                .filter(criterion -> key.equals(criterion.criterion())).findFirst().orElseThrow();
    }

    /**
     * Weighs the panel family of the TVs as a version would (attribute of the catalogue, weight, value table reading
     * the display technology, frozen bounds), in memory: no shipped version weighs it yet. The table is the planned
     * one (header of {@code attributes/DISPLAY_PANEL_FAMILY.yml}): seven LCD technologies worth 1, two OLED ones worth
     * 0, Micro LED and plasma left out, so unknown.
     */
    static AttributeConfig weighPanelFamily(VerticalsConfigService verticals, VerticalConfig tv) {
        AttributeConfig family = verticals.getCatalogAttributeConfig("DISPLAY_PANEL_FAMILY");
        List<AttributeConfig> attributes = new ArrayList<>(tv.getAttributesConfig().getConfigs());
        attributes.add(family);
        tv.setAttributesConfig(new AttributesConfig(attributes));
        ImpactScoreConfig config = tv.getImpactScoreConfig();
        config.getV3().getCriteriasPonderation().put("DISPLAY_PANEL_FAMILY", 0.05);
        ImpactScoreCriterionValueTable table = new ImpactScoreCriterionValueTable();
        table.setSource("DISPLAY_TECHNOLOGY");
        Map<String, Double> values = new TreeMap<>();
        List.of("LCD", "LED", "QLED", "NEO_QLED", "QNED", "MINI_LED", "NANOCELL").forEach(code -> values.put(code, 1.0));
        List.of("OLED", "QD_OLED").forEach(code -> values.put(code, 0.0));
        table.setValues(values);
        config.getV3().getCriteriaValueTables().put("DISPLAY_PANEL_FAMILY", table);
        ImpactScoreScale.Criterion frozen = new ImpactScoreScale.Criterion();
        frozen.setMin(0.0);
        frozen.setMax(1.0);
        frozen.setLowValue(5.0);
        config.getScale().getCriteria().put("DISPLAY_PANEL_FAMILY", frozen);
        config.refreshMethodologyRevision();
        config.refreshScaleRevision(tv.getAttributesConfig());
        return family;
    }
}
