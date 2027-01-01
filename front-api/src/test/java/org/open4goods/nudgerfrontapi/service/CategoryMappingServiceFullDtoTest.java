package org.open4goods.nudgerfrontapi.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.open4goods.nudgerfrontapi.service.ProductDtoFixtures.MAPPER;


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
}
