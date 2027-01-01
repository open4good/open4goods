package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import java.lang.reflect.Field;
import java.io.IOException;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collection;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.function.Consumer;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.regex.MatchResult;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.model.vertical.ImpactScoreAuditTexts;
import org.open4goods.model.ai.ImpactScoreAiResult;
import org.open4goods.model.localization.Market;
import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.AttributeComparisonRule;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreCriterionCheck;
import org.open4goods.model.vertical.ImpactScoreCriterionRationale;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.ImpactScoreLowValueRule;
import org.open4goods.model.vertical.ImpactScoreNotApplicableRule;
import org.open4goods.model.vertical.ImpactScorePositionLabel;
import org.open4goods.model.vertical.ImpactScoreReservedPlaces;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.ImpactScoreV2Config;
import org.open4goods.model.vertical.ImpactScoreV3Config;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.matrix.AttributeMatrix;
import org.open4goods.model.vertical.matrix.AttributeScope;
import org.open4goods.model.vertical.matrix.AttributeUse;
import org.open4goods.model.vertical.matrix.MatrixAttribute;
import org.open4goods.model.vertical.matrix.MatrixRange;
import org.open4goods.model.vertical.matrix.MatrixSource;
import org.open4goods.model.vertical.matrix.MatrixStatus;
import org.open4goods.model.vertical.matrix.MatrixValueType;
import org.open4goods.model.vertical.matrix.SourceClass;
import org.open4goods.model.vertical.matrix.SourceConfidence;
import org.open4goods.model.vertical.matrix.SourceKind;
import org.open4goods.model.vertical.referential.IcecatReferential;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;
import org.open4goods.model.vertical.scoring.ScoreNormalizationMethod;
import org.open4goods.model.vertical.scoring.ScoreNormalizationParams;
import org.open4goods.model.vertical.scoring.ScoreScaleConfig;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.open4goods.model.vertical.scoring.ScoreTransform;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

import tools.jackson.core.type.TypeReference;

import static org.mockito.Mockito.mock;

/**
 * Validates that every vertical YAML file can be instantiated into a {@link VerticalConfig}
 * and that their impact score weights are well-defined.
 */
class VerticalYamlValidationTest {

    private static final String DEFAULT_CONFIG_FILENAME = "_default.yml";
    private static final String CLASSPATH_VERTICALS = "classpath:/verticals/*.yml";

    /**
     * Verticals without ImpactScore: they have no {@code impactscores/<id>.yml}. None since the laptop scoring layer
     * (GOU-4311).
     */
    private static final Set<String> WITHOUT_IMPACT_SCORE = Set.of();

    private static VerticalsConfigService verticalsConfigService;
    private static List<Resource> verticalResources;

    @BeforeAll
    static void setUp() throws Exception {
        SerialisationService serialisationService = new SerialisationService();
        GoogleTaxonomyService googleTaxonomyService = mock(GoogleTaxonomyService.class);
        ResourcePatternResolver resourceResolver = new PathMatchingResourcePatternResolver();

        verticalsConfigService = new VerticalsConfigService(serialisationService, googleTaxonomyService, resourceResolver);
        verticalResources = loadVerticalResources(resourceResolver);

        assertThat(verticalsConfigService.getDefaultConfig()).as("Default config must load").isNotNull();
        assertThat(verticalResources).as("At least one vertical YAML must be present").isNotEmpty();
    }

    private static List<Resource> loadVerticalResources(ResourcePatternResolver resolver) throws IOException {
        return Arrays.stream(resolver.getResources(CLASSPATH_VERTICALS))
            .filter(resource -> !DEFAULT_CONFIG_FILENAME.equals(resource.getFilename()))
            .collect(Collectors.toList());
    }

    /** The verticals that carry an ImpactScore, every real vertical but {@link #WITHOUT_IMPACT_SCORE}. */
    private static List<VerticalConfig> scoredVerticals() {
        return verticalsConfigService.getConfigsWithoutDefault().stream()
            .filter(config -> !WITHOUT_IMPACT_SCORE.contains(config.getId()))
            .toList();
    }

    @Test
    void shouldLoadSameNumberOfConfigsAsYamlFiles() {
        assertThat(scoredVerticals())
            .as("Each YAML file should be represented in VerticalsConfigService")
            //.hasSameSizeAs(verticalResources)
            .allSatisfy(config -> assertVerticalConfig(config, config.getId()));
    }

    @Test
    void shouldInstantiateEachYamlIndividually() throws Exception {
        for (Resource resource : verticalResources) {
            try (InputStream inputStream = resource.getInputStream()) {
                VerticalConfig config = verticalsConfigService.getConfig(inputStream, verticalsConfigService.getDefaultConfig());

                // Inject impact score config from the already loaded service instance
                // This simulates the loading process which now separates vertical and impact score configs
                VerticalConfig loadedConfig = verticalsConfigService.getConfigById(config.getId());
                if (loadedConfig != null) {
                    config.setImpactScoreConfig(loadedConfig.getImpactScoreConfig());
                    config.setAvailableImpactScoreCriterias(loadedConfig.getAvailableImpactScoreCriterias());
                }

                if (!WITHOUT_IMPACT_SCORE.contains(config.getId())) {
                    assertVerticalConfig(config, resource.getFilename());
                }
            }
        }
    }

    @Test
    void shouldResolveAttributesFromExternalCatalog() {
        VerticalConfig tvConfig = verticalsConfigService.getConfigById("tv");
        assertThat(tvConfig).isNotNull();

        AttributeConfig hdrClass = tvConfig.getAttributesConfig().getConfigs().stream()
            .filter(config -> "CLASSE_ENERGY_HDR".equals(config.getKey()))
            .findFirst()
            .orElse(null);

        assertThat(hdrClass)
            .as("HDR energy class must be loaded from the shared attribute catalog")
            .isNotNull();

        assertThat(hdrClass.getSynonyms().get("all"))
            .as("External attribute definitions must populate synonyms")
            .isNotEmpty();

        assertThat(hdrClass.eprelFeatureNames())
            .as("External attribute definitions must retain EPREL mapping")
            .contains("energyClassHDR");
    }

    @Test
    void shouldLoadIcecatReferentialsFromAttributeYaml() {
        VerticalConfig tvConfig = verticalsConfigService.getConfigById("tv");
        assertThat(tvConfig).isNotNull();

        AttributeConfig diagonal = tvConfig.getAttributesConfig().getConfigs().stream()
            .filter(c -> "DIAGONALE_POUCES".equals(c.getKey()))
            .findFirst()
            .orElseThrow();

        assertThat(diagonal.getReferentials())
            .as("DIAGONALE_POUCES must expose a referentials block")
            .isNotNull();
        assertThat(diagonal.icecatFeatureIds())
            .as("DIAGONALE_POUCES must expose Icecat feature ID via the new referentials block")
            .contains(944);
        assertThat(diagonal.eprelFeatureNames())
            .as("DIAGONALE_POUCES must expose EPREL feature via the new referentials block")
            .contains("diagonalInch");
    }

    @Test
    void shouldExposeEprelReferentialFromAttributeYaml() {
        VerticalConfig tvConfig = verticalsConfigService.getConfigById("tv");
        AttributeConfig sdr = tvConfig.getAttributesConfig().getConfigs().stream()
            .filter(c -> "POWER_CONSUMPTION_SDR".equals(c.getKey()))
            .findFirst()
            .orElseThrow();

        assertThat(sdr.eprelFeatureNames())
            .as("POWER_CONSUMPTION_SDR must expose EPREL mapping via the new referentials block")
            .contains("powerOnModeSDR");
    }

    @Test
    void shouldMergeDefaultAttributesAndImpactScoreCriterias() {
        VerticalConfig tvConfig = verticalsConfigService.getConfigById("tv");
        assertThat(tvConfig).isNotNull();

        assertThat(tvConfig.getAvailableImpactScoreCriterias())
            .as("Default impact score criteria should be merged into the TV config, unless overridden by JSON")
            .contains("DATA_QUALITY");

        List<String> attributeKeys = tvConfig.getAttributesConfig().getConfigs().stream()
            .map(AttributeConfig::getKey)
            .toList();

        assertThat(attributeKeys)
            .as("Default attributes should be merged into the TV config")
            .contains("ESG", "DATA_QUALITY");
    }

    @Test
    void shouldExposeEprelGroupNamesAsList()
    {
        VerticalConfig tvConfig = verticalsConfigService.getConfigById("tv");
        assertThat(tvConfig.getEprelGroupNames()).contains("televisions");
    }

    @Test
    void shouldFailWhenAttributeDefinitionIsMissing() throws Exception {
        Resource tvResource = verticalResources.stream()
            .filter(resource -> "tv.yml".equals(resource.getFilename()))
            .findFirst()
            .orElseThrow();

        Map<String, AttributeConfig> originalCatalog = snapshotAttributeCatalog();
        try (InputStream inputStream = tvResource.getInputStream()) {
            setAttributeCatalog(Map.of());

            assertThatThrownBy(() -> verticalsConfigService.getConfig(inputStream, verticalsConfigService.getDefaultConfig()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Missing attribute definition for key");
        } finally {
            setAttributeCatalog(originalCatalog);
        }
    }

    @Test
    void everyMatrixFollowsTheRulesOfItsStatus() throws Exception {
        // ADR 0024, section 4: the 9 migrated verticals are legacy, laptop and the next ones governed
        Resource[] matrices = new PathMatchingResourcePatternResolver().getResources("classpath*:/matrices/*.yml");
        assertThat(matrices).isNotEmpty();
        Map<String, AttributeConfig> catalog = snapshotAttributeCatalog();
        Set<String> catalogKeys = catalog.keySet();
        for (Resource resource : matrices) {
            String id = resource.getFilename().replace(".yml", "");
            try (InputStream inputStream = resource.getInputStream()) {
                AttributeMatrix matrix = new SerialisationService().getYamlMapper().readValue(inputStream,
                        AttributeMatrix.class);
                assertThat(AttributeMatrixRules.violations(matrix, id, catalogKeys)).as("matrices/%s.yml", id)
                        .isEmpty();
                assertThat(AttributeMatrixRules.catalogUnitViolations(matrix, catalog)).as("units of matrices/%s.yml", id)
                        .isEmpty();
            }
        }
        assertThat(verticalsConfigService.getConfigsWithoutDefault()).extracting(VerticalConfig::getId)
            .allSatisfy(id -> assertThat(new PathMatchingResourcePatternResolver()
                .getResource("classpath:/matrices/" + id + ".yml").exists()).as("matrix of %s", id).isTrue());
    }

    /**
     * ADR 0025, section 10: an attribute that declares {@code values} names only its codes (mappings, admitted values,
     * criteria of subsets and sub-categories), each labelled in French and German.
     */
    @Test
    void everyLabelledAttributeNamesOnlyItsCodes() {
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .allSatisfy(vertical -> assertThat(AttributeValueRules.violations(vertical)).as("values of %s",
                vertical.getId()).isEmpty());
    }

    /**
     * GOU-4417: every canonical value a vertical names is a code of the catalogue, labelled in French and German; no
     * attribute is left with French values.
     */
    @Test
    void everyNamedValueIsALabelledCode() {
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .allSatisfy(vertical -> assertThat(AttributeValueRules.unlabelledAttributes(vertical)).as(
                "attributes of %s without values", vertical.getId()).isEmpty());
    }

    /**
     * GOU-4311: laptop stays hidden, its matrix is governed (ADR 0024), and its hidden scoring layer is V2 from its own
     * file, not from {@code IMPACTSCORE_METHODOLOGY_OVERRIDES}. Only the criteria kept by section 3 of the plan of
     * GOU-4297 are weighted: neither the discarded ones nor those that only a LOW source projects.
     */
    @Test
    void laptopIsHiddenGovernedAndRatedOnItsRetainedCriteriaOnly() throws IOException {
        VerticalConfig laptop = verticalsConfigService.getConfigById("laptop");
        assertThat(laptop.isEnabled()).isFalse();
        ImpactScoreConfig impactScore = laptop.getImpactScoreConfig();
        assertThat(impactScore.getMethodologyVersion()).isEqualTo(2);
        assertThat(impactScore.getMethodologyVersionOverride()).isNull();
        assertThat(impactScore.effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(impactScore.getV2().getCriteriasPonderation()).containsOnlyKeys("REPAIRABILITY_INDEX",
            "TCO_CERTIFIED", "RAM_UPGRADEABLE", "WEIGHT");
        assertThat(impactScore.getV2().getMinRealCriteriaCount()).isEqualTo(3);
        assertThat(impactScore.getV2().getMinRealWeightCoverage()).isEqualTo(0.5);
        assertThat(laptop.getEprelRequired()).isFalse();
        // GOU-5928: an unrated laptop is excluded before the opening; no vertical lifts the coverage rule
        assertThat(verticalsConfigService.getConfigsWithoutDefault()).extracting(VerticalConfig::getLowCoverageExclusion)
            .as("lowCoverageExclusion").containsOnlyNulls();
        Set<String> discarded = Set.of("EPEAT_TIER", "PCF_TOTAL_KGCO2E", "USB_C_CHARGING", "ENERGY_STAR_CERTIFIED",
            "BATTERY_CAPACITY_WH", "WARRANTY", "BATTERY_USER_REPLACEABLE", "MINAVAILABILITYSPAREPARTSYEARS",
            "MINAVAILABILITYSOFTWAREUPDATESYEARS", "DATA_QUALITY");
        assertThat(impactScore.getV2().getCriteriasPonderation()).doesNotContainKeys(discarded.toArray(String[]::new));
        assertThat(impactScore.getCriteriasPonderation()).containsOnlyKeys("REPAIRABILITY_INDEX", "TCO_CERTIFIED",
            "RAM_UPGRADEABLE", "WEIGHT", "DATA_QUALITY");
        assertThat(laptop.getAvailableImpactScoreCriterias()).containsExactlyInAnyOrder("REPAIRABILITY_INDEX",
            "TCO_CERTIFIED", "RAM_UPGRADEABLE", "WEIGHT", "DATA_QUALITY");
        assertThat(laptop.getAttributesConfig().getAttributeConfigByKey("EPEAT_TIER").isAsScore()).isFalse();
        assertThat(laptop.getAttributesConfig().getAttributeConfigByKey("RAM_UPGRADEABLE").getNumericMapping())
            .containsExactlyInAnyOrderEntriesOf(Map.of("YES", 1.0, "NO", 0.0));
        assertThat(laptop.getAttributesConfig().getAttributeConfigByKey("TCO_CERTIFIED").getNumericMapping())
            .containsExactlyInAnyOrderEntriesOf(Map.of("10", 2.0, "9", 1.0));
        try (InputStream inputStream = new PathMatchingResourcePatternResolver()
            .getResource("classpath:/matrices/laptop.yml").getInputStream()) {
            AttributeMatrix matrix = new SerialisationService().getYamlMapper().readValue(inputStream,
                AttributeMatrix.class);
            assertThat(matrix.getStatus()).isEqualTo(MatrixStatus.GOVERNED);
            assertThat(matrix.getIcecatCategoryId()).isEqualTo(151);
            assertThat(matrix.getMatrixVersion()).isEqualTo(7);
        }
        assertThat(laptop.getAttributesConfig().getConfigs()).extracting(AttributeConfig::getKey)
            .contains("RAM_UPGRADEABLE", "GPU_MODEL", "GPU_DEDICATED", "BATTERY_CAPACITY_WH");
    }

    /**
     * GOU-4311 (plan of GOU-4297, section 4.3): the engine reads neither {@code scoreMinConfidence} nor the confidence
     * of a value, so the matrix itself must hold it. Each weighted criterion of a governed matrix has the {@code SCORE} use and at
     * least one source whose confidence reaches its {@code scoreMinConfidence}, of a class that projects values today:
     * {@code TITLE_AI} has no datasource yet, and no brand site of ADR 0028 covers the laptops.
     */
    @ParameterizedTest
    @ValueSource(strings = { "laptop", "monitor", "tablet" })
    void everyWeightedCriterionOfAGovernedMatrixHasAnAdmittedSourceReachingItsMinimumConfidence(String id)
            throws IOException {
        AttributeMatrix matrix;
        try (InputStream inputStream = new PathMatchingResourcePatternResolver()
            .getResource("classpath:/matrices/" + id + ".yml").getInputStream()) {
            matrix = new SerialisationService().getYamlMapper().readValue(inputStream, AttributeMatrix.class);
        }
        Map<String, MatrixAttribute> byKey = matrix.getAttributes().stream()
            .collect(Collectors.toMap(MatrixAttribute::getKey, attribute -> attribute));
        ImpactScoreConfig impactScore = verticalsConfigService.getConfigById(id).getImpactScoreConfig();
        Set<String> weighted = new java.util.TreeSet<>(impactScore.getCriteriasPonderation().keySet());
        weighted.addAll(impactScore.getV2().getCriteriasPonderation().keySet());
        weighted.remove("DATA_QUALITY");
        assertThat(weighted).isNotEmpty().allSatisfy(key -> {
            MatrixAttribute attribute = byKey.get(key);
            assertThat(attribute).as("matrix entry of %s", key).isNotNull();
            assertThat(attribute.getUses()).as("uses of %s", key).contains(AttributeUse.SCORE);
            SourceConfidence minimum = attribute.getScoreMinConfidence();
            assertThat(minimum).as("scoreMinConfidence of %s", key).isNotNull();
            assertThat(attribute.getSources()).as("sources of %s reaching %s", key, minimum).anySatisfy(source -> {
                assertThat(source.getConfidence().ordinal()).isLessThanOrEqualTo(minimum.ordinal());
                assertThat(source.sourceClass().kind()).isNotIn(SourceKind.MANUFACTURER, SourceKind.TITLE_AI);
            });
        });
    }

    /**
     * GOU-5623: monitor is hidden, governed (ADR 0024) and rated on the weights and thresholds of its card. The shared
     * catalogue gives it the "not certified" generation, 0, which laptop does not admit.
     */
    @Test
    void monitorIsHiddenGovernedAndRatedOnTheWeightsOfItsCard() throws IOException {
        VerticalConfig monitor = verticalsConfigService.getConfigById("monitor");
        assertThat(monitor.isEnabled()).isFalse();
        assertThat(monitor.isUnclassifiedProductsOnly()).isTrue();
        assertThat(monitor.getEprelGroupNames()).containsExactly("electronicdisplays");
        ImpactScoreConfig impactScore = monitor.getImpactScoreConfig();
        assertThat(impactScore.getMethodologyVersion()).isEqualTo(2);
        assertThat(impactScore.getV2().getCriteriasPonderation()).containsExactlyInAnyOrderEntriesOf(Map.of(
            "CLASSE_ENERGY_SDR", 0.20, "POWER_CONSUMPTION_SDR", 0.15, "POWER_DENSITY_SDR", 0.10,
            "MINGUARANTEEDSUPPORTYEARS", 0.15, "WARRANTY", 0.15, "TCO_CERTIFIED", 0.25));

        AttributesConfig attributes = monitor.getAttributesConfig();
        assertThat(attributes.getAttributeConfigByKey("TCO_CERTIFIED").getNumericMapping())
            .containsExactlyInAnyOrderEntriesOf(Map.of("10", 2.0, "9", 1.0, "0", 0.0));
        assertThat(attributes.getAttributeConfigByKey("TCO_CERTIFIED").getValues().get("0"))
            .containsEntry("fr", "Non certifié");
        assertThat(attributes.getConfigs()).extracting(AttributeConfig::getKey).as("displayed, not rated").contains(
            "TCO_CERTIFIED_VALID_UNTIL", "MINAVAILABILITYSPAREPARTSYEARS", "MINAVAILABILITYSOFTWAREUPDATESYEARS",
            "CLASSE_ENERGY_HDR", "POWER_CONSUMPTION_OFF", "POWER_CONSUMPTION_STANDBY", "DIAGONALE_POUCES",
            "DISPLAY_TECHNOLOGY", "FREQUENCY_RATE");
        try (InputStream inputStream = new PathMatchingResourcePatternResolver()
            .getResource("classpath:/matrices/monitor.yml").getInputStream()) {
            assertThat(new SerialisationService().getYamlMapper().readValue(inputStream, AttributeMatrix.class)
                .getStatus()).isEqualTo(MatrixStatus.GOVERNED);
        }
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .filteredOn(VerticalConfig::isUnclassifiedProductsOnly).extracting(VerticalConfig::getId)
            .as("the other verticals take part in the vote as before").containsExactlyInAnyOrder("monitor", "tablet");
    }

    /**
     * GOU-5916: tablet is hidden, governed (ADR 0024) and rated on the weights and thresholds of its card. It shares the
     * EPREL group of the smartphones, sorted by {@code deviceType}, and their warranty rules.
     */
    @Test
    void tabletIsHiddenGovernedAndRatedOnTheWeightsOfItsCard() throws IOException {
        VerticalConfig tablet = verticalsConfigService.getConfigById("tablet");
        assertThat(tablet.isEnabled()).isFalse();
        assertThat(tablet.isUnclassifiedProductsOnly()).isTrue();
        assertThat(tablet.getEprelGroupNames()).containsExactly("smartphonestablets20231669");
        assertThat(tablet.getEprelExcludedApplianceTypes()).containsExactly("SMARTPHONE");
        ImpactScoreConfig impactScore = tablet.getImpactScoreConfig();
        assertThat(impactScore.getMethodologyVersion()).isEqualTo(2);
        assertThat(impactScore.getV2().getCriteriasPonderation()).containsExactlyInAnyOrderEntriesOf(Map.of(
            "EU_REPAIRABILITY_INDEX", 0.35, "CLASSE_ENERGY", 0.25, "BATTERY_ENDURANCE_CYCLES", 0.15,
            "WARRANTY", 0.15, "FREE_FALL_RELIABILITY_CLASS", 0.10));
        assertThat(tablet.getAttributesConfig().getConfigs()).extracting(AttributeConfig::getKey)
            .as("displayed, not rated").contains("MINAVAILABILITYSOFTWAREUPDATESYEARS", "BATTERY_ENDURANCE_PER_CYCLE",
                "BATTERY_USER_REPLACEABLE", "IP_RATING", "OPERATING_SYSTEM", "DIAGONALE_POUCES", "STORAGE_CAPACITY",
                "RAM_CAPACITY", "MOBILE_NETWORK_GENERATION");
        try (InputStream inputStream = new PathMatchingResourcePatternResolver()
            .getResource("classpath:/matrices/tablet.yml").getInputStream()) {
            assertThat(new SerialisationService().getYamlMapper().readValue(inputStream, AttributeMatrix.class)
                .getStatus()).isEqualTo(MatrixStatus.GOVERNED);
        }
    }

    /**
     * GOU-5623, GOU-5916: no merchant category of a vertical for unclassified products is claimed by another vertical,
     * under the same datasource, {@code all} or, for a category of the hidden vertical under {@code all}, any datasource.
     * The loader itself only refuses it for two merchants.
     */
    @ParameterizedTest
    @ValueSource(strings = { "monitor", "tablet" })
    void noMerchantCategoryOfAHiddenVerticalIsClaimedByAnotherVertical(String id) {
        VerticalConfig hidden = verticalsConfigService.getConfigById(id);
        for (VerticalConfig other : verticalsConfigService.getConfigsWithoutDefault()) {
            if (other == hidden) {
                continue;
            }
            other.getMatchingCategories().forEach((datasource, categories) -> {
                Set<String> claimed = categories.stream()
                    .map(category -> VerticalsConfigService.matchingKey(datasource, category))
                    .collect(Collectors.toSet());
                hidden.getMatchingCategories().forEach((hiddenDatasource, hiddenCategories) -> {
                    if (datasource.equals(hiddenDatasource) || "all".equals(datasource)
                            || "all".equals(hiddenDatasource)) {
                        String format = "all".equals(hiddenDatasource) ? datasource : hiddenDatasource;
                        assertThat(hiddenCategories).extracting(c -> VerticalsConfigService.matchingKey(format, c))
                            .as("%s categories of %s", datasource, other.getId()).filteredOn(claimed::contains).isEmpty();
                    }
                });
            });
        }
    }

    /**
     * SHA-256 of the files that the hidden laptop scoring layer must not touch (GOU-4311, criterion 1 of the plan of
     * GOU-4297): the other ImpactScore files and the shared WEIGHT and REPAIRABILITY_INDEX, whose laptop bounds are in
     * {@code v2.criteriaScoring} of {@code impactscores/laptop.yml}. Guard of the hidden phase, removed by the opening
     * PR of laptop; until then, a change of one of these files updates its fingerprint here, citing its decision.
     */
    private static final Map<String, String> FILES_OUT_OF_THE_LAPTOP_LAYER = Map.ofEntries(
        // Last change of every ImpactScore file below: GOU-4773, v2.criteriaChecks read by the post-batch guard only (no
        // score, no methodologyRevision change). Earlier changes are noted on their file.
        // GOU-5744: v2.reservedPlaces in every file but air-conditioner, which says why not (approval b4eb9aad, 30/12); the
        // order of the first places, no score, and off until impactscore.reserved-places-verticals lists the vertical.
        // GOU-5820: v3 block in every file, dormant: read only when the effective version is 3 (decisions of 31/12).
        // GOU-5385: dishwasher, tv and washing-machine, ranges and official sources of v2.criteriaChecks only.
        // GOU-5238: dishwasher, oven, refrigerator, tv and washing-machine take auditTextsByEdition, the published audit
        // texts of fr-BE (ADR 0025, D5: same method, same scores), then those of de-AT (GOU-4380).
        // GOU-4406 v2.brandCriteriasPonderation (BRAND_RELIABILITY, study GOU-3874, decision of 07/12), then GOU-4773
        Map.entry("verticals/impactscores/air-conditioner.yml", "61bcc215be25c8c2777b71a2a747d89d7720d831eaf3d544997a9f025b9d98c7"),
        // GOU-4668 comment only, the criterion reads the repairability index alone (decision of the CTO, 20/12), then
        // GOU-4773
        Map.entry("verticals/impactscores/dishwasher.yml", "0af14c43eb3d0fcc9a94064c3a79a93514964349ec7ad488ed8d589618d2a585"),
        Map.entry("verticals/impactscores/freezer.yml", "9b28b3498e9918ef2399b42f356c589b05ac1df85318de012844db2144589351"),
        // GOU-5623 creation of the monitor vertical, hidden
        Map.entry("verticals/impactscores/monitor.yml", "3f7d0157cc4caed1c30dfeaafb835d08108d0df2bbfa4610689440f3df80cfee"),
        // GOU-4622 OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT takes the V2 weight of the kWh (decision of 19/12), then
        // GOU-4773, then GOU-5422 WARRANTY out of the V2 matrix (decision of 28/12)
        Map.entry("verticals/impactscores/oven.yml", "e77753c5838866b648d56007024991600054f32e499d44c4ba8d205c24b4d593"),
        Map.entry("verticals/impactscores/refrigerator.yml", "8ec9d134a21df2772162215af5c822aa906af592a8f1772e86e890a40cf74099"),
        Map.entry("verticals/impactscores/smartphones.yml", "e0e9ac16aaf59d14a2a3a52504ea9325a6bfd59a1676a2f2c1bc5c5be2ac70a7"),
        // GOU-5916 creation of the tablet vertical, hidden
        Map.entry("verticals/impactscores/tablet.yml", "b9b5c2fdb40c4ea4ad06b60e16f9c2c0adf3a2cc1153cdbec8f209f5c040882e"),
        // GOU-5744 v2.excludedModels, the hotel televisions (decision of 30/12)
        Map.entry("verticals/impactscores/tv.yml", "bfdf32f1e648517a62d4e7faacad4f78adb08d20a6dc0f3401b68e556680ee03"),
        // GOU-5390 water maximum of v2.criteriaChecks from 200 to 100 L (approval 2fd9edf2, 28/12)
        Map.entry("verticals/impactscores/washing-machine.yml", "49521819f95ab51630d62ee9a3856628745bdf6056aee39d007b6b3ff9a5e8c8"),
        Map.entry("verticals/impactscores/wine-cooler.yml", "db7c1f43d55c889127680073ca8b4fe413a780504cb32a7289a0822151039ae0"),
        // GOU-4402: German synonym GEWICHT; GOU-4381: German texts of both files; GOU-5336: scoreUtility of WEIGHT;
        // GOU-5666: Boulanger excluded in smartphones only
        Map.entry("attributes/WEIGHT.yml", "2eb8bcc1eb688a546a991a6fe6fc61ff300e32bfe949de66479baa99dd030f33"),
        Map.entry("attributes/REPAIRABILITY_INDEX.yml", "53a351069183bf0d96fd46d26a4c5122df241248bcc4004b58e6f50850fb933a"));

    @Test
    void theLaptopScoringLayerLeavesTheOtherVerticalsAndTheSharedAttributesUnchanged() throws Exception {
        Resource[] impactScores = new PathMatchingResourcePatternResolver()
            .getResources("classpath:/verticals/impactscores/*.yml");
        assertThat(Arrays.stream(impactScores).map(Resource::getFilename)
            .filter(name -> !"laptop.yml".equals(name) && !"_default.yml".equals(name))
            .map(name -> "verticals/impactscores/" + name))
            .as("ImpactScore files other than laptop")
            .containsExactlyInAnyOrderElementsOf(FILES_OUT_OF_THE_LAPTOP_LAYER.keySet().stream()
                .filter(path -> path.startsWith("verticals/")).toList());
        java.security.MessageDigest sha256 = java.security.MessageDigest.getInstance("SHA-256");
        FILES_OUT_OF_THE_LAPTOP_LAYER.forEach((path, expected) -> {
            try (InputStream inputStream = new PathMatchingResourcePatternResolver().getResource("classpath:/" + path)
                .getInputStream()) {
                assertThat(java.util.HexFormat.of().formatHex(sha256.digest(inputStream.readAllBytes())))
                    .as("SHA-256 of %s", path).isEqualTo(expected);
            } catch (IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        });
    }

    @Test
    void aCompleteGovernedMatrixIsAccepted() {
        assertThat(AttributeMatrixRules.violations(governedMatrix(), "laptop", Set.of("WEIGHT"))).isEmpty();
    }

    @Test
    void aGovernedMatrixRequiresTheRulesOfSectionFour() {
        assertGovernedRefused(attribute -> attribute.setDefinition(null), "WEIGHT: no definition");
        assertGovernedRefused(attribute -> attribute.setType(null), "WEIGHT: no type");
        assertGovernedRefused(attribute -> attribute.setUnit(" "), "WEIGHT: NUMERIC without unit");
        assertGovernedRefused(attribute -> attribute.setUses(List.of()), "WEIGHT: no uses");
        assertGovernedRefused(attribute -> attribute.setScoreMinConfidence(null),
                "WEIGHT: SCORE use without scoreMinConfidence");
        assertGovernedRefused(attribute -> attribute.getSources().get(0).setConfidence(null),
                "WEIGHT: source ICECAT without confidence");
        assertGovernedRefused(attribute -> attribute.getSources().get(0).setEvidence(null),
                "WEIGHT: HIGH confidence of ICECAT without evidence");
        assertGovernedRefused(attribute -> attribute.getSources().get(1).setConfidence(SourceConfidence.VERIFIED),
                "WEIGHT: VERIFIED confidence on MERCHANT, which is not an official registry");
        assertGovernedRefused(attribute -> attribute.getSources().add(source("ANY", null)),
                "WEIGHT: ANY is only admitted in a legacy matrix");
        assertGovernedRefused(attribute -> attribute.getSources().get(1).setIcecatFeatureId(94),
                "WEIGHT: icecatFeatureId on a MERCHANT source");
        assertGovernedRefused(attribute -> attribute.setKey("POIDS"),
                "POIDS: missing attribute definition in attributes/*.yml");
    }

    /** A key migrated to a legacy matrix keeps ANY, or its values change unseen: every key without it is listed here. */
    @Test
    void onlyKeysAddedAfterTheMigrationLeaveAnyOutOfALegacyMatrix() throws IOException {
        Set<String> withoutAny = new TreeSet<>();
        for (Resource resource : new PathMatchingResourcePatternResolver().getResources("classpath*:/matrices/*.yml")) {
            try (InputStream inputStream = resource.getInputStream()) {
                AttributeMatrix matrix = new SerialisationService().getYamlMapper().readValue(inputStream,
                    AttributeMatrix.class);
                if (matrix.getStatus() != MatrixStatus.LEGACY) {
                    continue;
                }
                String id = resource.getFilename().replace(".yml", "");
                matrix.getAttributes().stream()
                    .filter(attribute -> attribute.getSources().stream()
                        .noneMatch(source -> source.sourceClass().kind() == SourceKind.ANY))
                    .forEach(attribute -> withoutAny.add(id + "." + attribute.getKey()));
            }
        }
        assertThat(withoutAny).containsExactly(
            "refrigerator.DEPTH", "refrigerator.HEIGHT", "refrigerator.WIDTH",
            "wine-cooler.DEPTH", "wine-cooler.HEIGHT", "wine-cooler.WIDTH");
        // Without ANY, a source is admitted by its class only: the brand is the one added since (GOU-5535)
        for (String id : List.of("refrigerator", "wine-cooler")) {
            for (String key : List.of("DEPTH", "HEIGHT", "WIDTH")) {
                assertThat(verticalsConfigService.getConfigById(id).getAttributesConfig().getAttributeConfigByKey(key)
                    .getGovernance().sources()).extracting(SourceClass::kind)
                    .containsExactly(SourceKind.EPREL, SourceKind.MANUFACTURER, SourceKind.ICECAT);
            }
        }
    }

    /**
     * ADR 0027, section 5 (GOU-5506): what may differ between two barcodes of a model is declared {@code VARIANT} in
     * every matrix that lists it, or a page would show the colour or the warranty of another one.
     */
    @Test
    void whatMayDifferBetweenTwoBarcodesOfAModelIsDeclaredVariant() {
        Set<String> everywhere = Set.of("COLOR", "COULEUR_EXTERIEURE", "YEAR", "WARRANTY", "DATA_QUALITY");
        Map<String, Set<String>> others = Map.of(
            "smartphones", Set.of("STORAGE_CAPACITY", "RAM_CAPACITY", "SIM_SLOTS"),
            "tablet", Set.of("STORAGE_CAPACITY", "RAM_CAPACITY", "MOBILE_NETWORK_GENERATION"),
            "laptop", Set.of("CPU_BRAND", "CPU_FAMILY", "CPU_MODEL", "CPU_CORES", "RAM_CAPACITY", "RAM_TYPE",
                "STORAGE_CAPACITY", "STORAGE_TYPE", "GPU_DEDICATED", "GPU_MODEL", "OPERATING_SYSTEM",
                "DISPLAY_RESOLUTION", "TOUCHSCREEN", "FREQUENCY_RATE", "BATTERY_CAPACITY_WH", "CHARGER_POWER_W",
                "WEIGHT", "DISPLAY_TECHNOLOGY", "DISPLAY_BRIGHTNESS", "KEYBOARD_BACKLIGHT"));
        List<VerticalConfig> verticals = new ArrayList<>(verticalsConfigService.getConfigsWithoutDefault());
        verticals.add(verticalsConfigService.getDefaultConfig());
        for (VerticalConfig vertical : verticals) {
            Set<String> expected = new TreeSet<>(everywhere);
            expected.addAll(others.getOrDefault(String.valueOf(vertical.getId()), Set.of()));
            expected.retainAll(vertical.getAttributesConfig().getConfigs().stream().map(AttributeConfig::getKey).toList());
            assertThat(vertical.getAttributesConfig().getConfigs().stream()
                .filter(attribute -> attribute.getGovernance().scope() == AttributeScope.VARIANT)
                .map(AttributeConfig::getKey)).as("%s", vertical.getId()).containsExactlyInAnyOrderElementsOf(expected);
        }
    }

    /**
     * GOU-5506: neither {@code matrixVersion} nor {@code scope} is read by the methodology or by the compiled attributes.
     * With other values of both, every vertical keeps its revision, so no score becomes out of date. The variant axes
     * (GOU-5759), allowed on {@code VARIANT} attributes only, go with the scopes and change no revision either.
     */
    @Test
    void theMatrixVersionAndTheScopesMakeNoScoreOutOfDate() throws Exception {
        List<String> rewritten = new ArrayList<>();
        VerticalsConfigService changed = new VerticalsConfigService(new SerialisationService(),
            Mockito.mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver() {
                @Override
                public Resource[] getResources(String pattern) throws IOException {
                    Resource[] resources = super.getResources(pattern);
                    for (int i = 0; pattern.endsWith("matrices/*.yml") && i < resources.length; i++) {
                        String name = resources[i].getFilename();
                        rewritten.add(name);
                        resources[i] = new ByteArrayResource(resources[i].getContentAsString(StandardCharsets.UTF_8)
                            .replaceFirst("(?m)^matrixVersion: \\d+", "matrixVersion: 999")
                            .replaceAll("(?m)^ +scope: .*\\R", "")
                            .replaceAll("(?m)^ +variantAxis: .*\\R", "").getBytes(StandardCharsets.UTF_8)) {
                            @Override
                            public String getFilename() {
                                return name;
                            }
                        };
                    }
                    return resources;
                }
            });

        assertThat(rewritten).hasSizeGreaterThan(10);
        for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault()) {
            VerticalConfig other = changed.getConfigById(vertical.getId());
            assertThat(other.getAttributesConfig().getAttributeConfigByKey("COLOR").getGovernance().scope())
                .as("the change of %s is read", vertical.getId()).isEqualTo(AttributeScope.MODEL);
            Product scored = new Product(1L);
            ImpactScoreMeta meta = new ImpactScoreMeta();
            meta.setMethodologyVersion(vertical.getImpactScoreConfig().effectiveMethodologyVersion());
            meta.setMethodologyRevision(vertical.getImpactScoreConfig().getMethodologyRevision());
            scored.setImpactScoreMeta(meta);
            assertThat(ImpactScoreConfig.isCurrentMethodology(other.getImpactScoreConfig(), scored))
                .as("a score of %s without offers", vertical.getId()).isTrue();
            assertThat(new SerialisationService().toJson(other.getAttributesConfig()))
                .isEqualTo(new SerialisationService().toJson(vertical.getAttributesConfig()));
        }
    }

    @Test
    void anyIsOptionalAndLastInALegacyMatrix() {
        AttributeMatrix matrix = governedMatrix();
        matrix.setStatus(MatrixStatus.LEGACY);
        assertThat(AttributeMatrixRules.violations(matrix, "laptop", Set.of("WEIGHT"))).isEmpty();
        matrix.getAttributes().get(0).getSources().add(0, source("ANY", null));
        assertThat(AttributeMatrixRules.violations(matrix, "laptop", Set.of("WEIGHT")))
            .contains("WEIGHT: ANY must be the last source");
    }

    @Test
    void aLegacyMatrixRefusesRangeAndAllowedValues() {
        AttributeMatrix matrix = governedMatrix();
        matrix.setStatus(MatrixStatus.LEGACY);
        matrix.getAttributes().get(0).getSources().add(source("ANY", null));
        assertThat(AttributeMatrixRules.violations(matrix, "laptop", Set.of("WEIGHT"))).isEmpty();
        matrix.getAttributes().get(0).setRange(new MatrixRange(0.5, 5.0));
        assertThat(AttributeMatrixRules.violations(matrix, "laptop", Set.of("WEIGHT")))
            .containsExactly("WEIGHT: range in the legacy matrix of laptop, admitted in a governed matrix only");
        matrix.getAttributes().get(0).setRange(null);
        matrix.getAttributes().get(0).setAllowedValues(List.of("LIGHT"));
        assertThat(AttributeMatrixRules.violations(matrix, "laptop", Set.of("WEIGHT")))
            .containsExactly("WEIGHT: allowedValues in the legacy matrix of laptop, admitted in a governed matrix only");
    }

    /** GOU-4167: the laptop matrix gave the dimensions in mm, the catalogue stores and shows them in cm. */
    @Test
    void aUnitDifferentFromTheStoredUnitIsRefused() throws Exception {
        AttributeMatrix matrix = governedMatrix();
        MatrixAttribute width = matrix.getAttributes().get(0);
        width.setKey("WIDTH");
        width.setUnit("mm");
        Map<String, AttributeConfig> catalog = snapshotAttributeCatalog();
        assertThat(catalog.get("WIDTH").getParser().getTargetUnit()).isEqualTo("cm");

        assertThat(AttributeMatrixRules.catalogUnitViolations(matrix, catalog)).containsExactly(
                "WIDTH: unit mm of the matrix differs from the stored unit cm (parser.targetUnit of attributes/WIDTH.yml)");
        width.setUnit("cm");
        assertThat(AttributeMatrixRules.catalogUnitViolations(matrix, catalog)).isEmpty();
        // WEIGHT has no targetUnit in the catalogue: its unit is not checked
        assertThat(AttributeMatrixRules.catalogUnitViolations(governedMatrix(), catalog)).isEmpty();
    }

    @Test
    void aRangeDifferentFromTheVerticalBoundsIsRefused() {
        AttributeMatrix matrix = governedMatrix();
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("laptop");
        matrix.getAttributes().get(0).setRange(new MatrixRange(0.5, 5.0));
        assertThat(AttributeMatrixRules.verticalViolations(matrix, vertical)).as("range only").isEmpty();
        vertical.getParsers().getBounds().put("WEIGHT", new VerticalConfig.NumericBoundsConfig(0.5, 5.0));
        assertThat(AttributeMatrixRules.verticalViolations(matrix, vertical)).as("same bounds").isEmpty();
        vertical.getParsers().getBounds().put("WEIGHT", new VerticalConfig.NumericBoundsConfig(0.5, 8.0));
        assertThat(AttributeMatrixRules.verticalViolations(matrix, vertical)).containsExactly(
                "WEIGHT: range [0.5, 5.0] of the matrix differs from parsers.bounds [0.5, 8.0] of the vertical laptop"
                        + " (the range prevails: remove or align the bounds)");
        matrix.getAttributes().get(0).setRange(null);
        assertThat(AttributeMatrixRules.verticalViolations(matrix, vertical)).as("bounds only").isEmpty();
    }

    @Test
    void anIcecatCategoryDifferentFromTheVerticalReferentialIsRefused() {
        AttributeMatrix matrix = governedMatrix();
        VerticalConfig vertical = new VerticalConfig();
        vertical.setId("laptop");
        assertThat(AttributeMatrixRules.verticalViolations(matrix, vertical)).as("no referential").isEmpty();
        vertical.getReferentials().getIcecat().add(new IcecatReferential(151, "Notebooks"));
        assertThat(AttributeMatrixRules.verticalViolations(matrix, vertical)).as("same category").isEmpty();
        vertical.getReferentials().getIcecat().set(0, new IcecatReferential(152, "Tablets"));
        assertThat(AttributeMatrixRules.verticalViolations(matrix, vertical))
            .containsExactly("icecatCategoryId 151 of the matrix differs from referentials.icecat [152] of the vertical laptop");
        matrix.setIcecatCategoryId(-1);
        assertThat(AttributeMatrixRules.verticalViolations(matrix, vertical)).as("no matrix category").isEmpty();
    }

    @Test
    void theLoaderRefusesAVerticalWhoseIcecatCategoryDiffersFromItsMatrix() throws Exception {
        String yaml = "id: \"tv\"\nreferentials:\n  icecat:\n    - categoryId: 999\n      name: \"Other\"\n";
        try (InputStream inputStream = new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8))) {
            assertThatThrownBy(() -> verticalsConfigService.getConfig(inputStream,
                    verticalsConfigService.getDefaultConfig()))
                .isInstanceOf(AttributeMatrixException.class)
                .hasMessageContaining("icecatCategoryId 1584 of the matrix differs from referentials.icecat [999]");
        }
    }

    @Test
    void aVerticalYamlStillDeclaringAttributesConfigIsRefused() throws Exception {
        for (String retired : List.of("attributesConfig:\n  configs:\n    - key: \"WEIGHT\"\n", "icecatTaxonomyId: 151\n")) {
            String yaml = "id: \"tv\"\n" + retired;
            try (InputStream inputStream = new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8))) {
                assertThatThrownBy(() -> verticalsConfigService.getConfig(inputStream,
                        verticalsConfigService.getDefaultConfig()))
                    .isInstanceOf(AttributeMatrixException.class)
                    .hasMessageContaining("matrices/<id>.yml");
            }
        }
    }

    @Test
    void aVerticalWithoutMatrixIsRefused() throws Exception {
        try (InputStream inputStream = new ByteArrayInputStream("id: \"no-matrix\"\n".getBytes(StandardCharsets.UTF_8))) {
            assertThatThrownBy(() -> verticalsConfigService.getConfig(inputStream, verticalsConfigService.getDefaultConfig()))
                .isInstanceOf(AttributeMatrixException.class)
                .hasMessageContaining("No attribute matrix matrices/no-matrix.yml");
        }
    }

    private static void assertGovernedRefused(Consumer<MatrixAttribute> breaker, String expected) {
        AttributeMatrix matrix = governedMatrix();
        breaker.accept(matrix.getAttributes().get(0));
        assertThat(AttributeMatrixRules.violations(matrix, "laptop", Set.of("WEIGHT")))
            .anySatisfy(violation -> assertThat(violation).startsWith(expected));
    }

    /** The WEIGHT entry of the laptop draft matrix (GOU-3826), with a HIGH Icecat source for the evidence rule. */
    private static AttributeMatrix governedMatrix() {
        MatrixAttribute weight = new MatrixAttribute();
        weight.setKey("WEIGHT");
        org.open4goods.model.Localisable<String, String> definition = new org.open4goods.model.Localisable<>();
        definition.put("fr", "Masse de l'ordinateur seul, batterie incluse, sans chargeur ni accessoire.");
        weight.setDefinition(definition);
        weight.setType(MatrixValueType.NUMERIC);
        weight.setUnit("kg");
        weight.setUses(new ArrayList<>(List.of(AttributeUse.DISPLAY, AttributeUse.FILTER, AttributeUse.SCORE)));
        weight.setScoreMinConfidence(SourceConfidence.HIGH);
        MatrixSource icecat = source("ICECAT", SourceConfidence.HIGH);
        icecat.setIcecatFeatureId(94);
        icecat.setEvidence("justesse-icecat: 11/11");
        weight.setSources(new ArrayList<>(List.of(icecat, source("MERCHANT", SourceConfidence.MEDIUM))));
        AttributeMatrix matrix = new AttributeMatrix();
        matrix.setVertical("laptop");
        matrix.setMatrixVersion(1);
        matrix.setStatus(MatrixStatus.GOVERNED);
        matrix.setIcecatCategoryId(151);
        matrix.setAttributes(new ArrayList<>(List.of(weight)));
        return matrix;
    }

    private static MatrixSource source(String sourceClass, SourceConfidence confidence) {
        MatrixSource source = new MatrixSource();
        source.setSource(sourceClass);
        source.setConfidence(confidence);
        return source;
    }

    @Test
    void shouldNotExposeScoreMetadataWhenAsScoreIsFalse() throws Exception {
        Map<String, AttributeConfig> catalog = snapshotAttributeCatalog();

        catalog.values().forEach(attribute -> {
            if (!attribute.isAsScore()) {
                assertThat(isLocalisableDefined(attribute.getScoreTitle()))
                    .as("scoreTitle must be absent when asScore is false for %s", attribute.getKey())
                    .isFalse();
                assertThat(isLocalisableDefined(attribute.getScoreDescription()))
                    .as("scoreDescription must be absent when asScore is false for %s", attribute.getKey())
                    .isFalse();
                assertThat(isLocalisableDefined(attribute.getScoreUtility()))
                    .as("scoreUtility must be absent when asScore is false for %s", attribute.getKey())
                    .isFalse();
                assertThat(isCollectionDefined(attribute.getParticipateInScores()))
                    .as("participateInScores must be empty when asScore is false for %s", attribute.getKey())
                    .isFalse();
                assertThat(isCollectionDefined(attribute.getParticipateInACV()))
                    .as("participateInACV must be empty when asScore is false for %s", attribute.getKey())
                    .isFalse();
                assertThat(attribute.getScoring())
                    .as("scoring must be absent when asScore is false for %s", attribute.getKey())
                    .isNull();
            } else {
                assertThat(attribute.getScoring())
                    .as("scoring must be defined when asScore is true for %s", attribute.getKey())
                    .isNotNull();
            }
        });
    }

    @Test
    void shouldReferenceExistingAttributesInTvConfiguration() {
        VerticalConfig tvConfig = verticalsConfigService.getConfigById("tv");
        assertThat(tvConfig).as("TV vertical must be available").isNotNull();

        Map<String, AttributeConfig> attributeConfigByKey = tvConfig.getAttributesConfig()
            .getConfigs()
            .stream()
            .collect(Collectors.toMap(AttributeConfig::getKey, attribute -> attribute));
        Set<String> attributeKeys = attributeConfigByKey.keySet();

        assertAttributeReferences(tvConfig.getPopularAttributes(), attributeKeys, "popularAttributes");
        assertAttributeReferences(tvConfig.getEcoFilters(), attributeKeys, "ecoFilters");
        assertAttributeReferences(tvConfig.getTechnicalFilters(), attributeKeys, "technicalFilters");
        assertAttributeReferences(tvConfig.getRequiredAttributes(), attributeKeys, "requiredAttributes");

        assertImpactScoreCriterias(attributeConfigByKey, tvConfig.getAvailableImpactScoreCriterias());
    }

    @Test
    void noPopularAttributeIsAYesNoAttribute() {
        // A listing card shows the value without the attribute name: a wine cooler read "Oui · 251 L · G" (GOU-4956)
        Collection<VerticalConfig> verticals = verticalsConfigService.getConfigsWithoutDefault();
        assertThat(verticals).as("Every vertical is checked, the hidden ones included").hasSameSizeAs(verticalResources);

        List<String> refused = new ArrayList<>();
        for (VerticalConfig vertical : verticals) {
            for (String key : vertical.getPopularAttributes()) {
                AttributeConfig attribute = vertical.getAttributesConfig().getAttributeConfigByKey(key);
                if (attribute == null || attribute.getFilteringType() == AttributeType.BOOLEAN) {
                    refused.add(vertical.getId() + ": " + key + (attribute == null ? " (unknown)" : ""));
                }
            }
        }

        assertThat(refused).as("popularAttributes must be known and readable without their name").isEmpty();
    }

    /** ADR 0027 (GOU-5502): off everywhere, and a misspelt label attribute would never separate two pages. */
    @Test
    void theSameProductViewIsOffAndItsLabelAttributesAreKnown() {
        List<String> unknown = new ArrayList<>();
        Set<String> declaring = new TreeSet<>();
        for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault()) {
            assertThat(vertical.getSameProduct().isEnabled()).as(vertical.getId()).isFalse();
            assertThat(vertical.getSameProduct().isNearModel()).as(vertical.getId()).isFalse();
            for (String key : vertical.getSameProduct().getLabelAttributes()) {
                declaring.add(vertical.getId());
                if (vertical.getAttributesConfig().getAttributeConfigByKey(key) == null) {
                    unknown.add(vertical.getId() + ": " + key);
                }
            }
        }

        assertThat(unknown).as("sameProduct.labelAttributes must be attributes of the vertical").isEmpty();
        assertThat(declaring).containsExactly("air-conditioner", "dishwasher", "freezer", "oven", "refrigerator", "tv",
                "washing-machine", "wine-cooler");
    }

    /**
     * GOU-5856: only the labels moved to the A to G scale list the attributes not compared across the two scales. Ovens
     * and air conditioners keep the A+++ to D scale, where A+ and A are two classes.
     */
    @Test
    void onlyTheVerticalsWithARescaledLabelIgnoreItsOldClasses() {
        Map<String, List<String>> rescaled = new TreeMap<>();
        for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault()) {
            List<String> keys = vertical.getSameProduct().getRescaledLabelAttributes();
            if (!keys.isEmpty()) {
                rescaled.put(vertical.getId(), keys);
                assertThat(vertical.getSameProduct().getLabelAttributes()).as(vertical.getId()).containsAll(keys);
            }
        }

        assertThat(rescaled).containsOnlyKeys("dishwasher", "freezer", "refrigerator", "tv", "washing-machine",
                "wine-cooler");
        assertThat(rescaled.get("tv")).containsExactly("CLASSE_ENERGY_SDR");
        assertThat(rescaled.get("washing-machine")).containsExactly("ENERGY_CONSUMPTION_100_CYCLES", "CLASSE_ENERGY");
    }

    /**
     * GOU-5890: the colours that separate two pages, by family. Merchants say grey, black or blue of the same
     * television, and {@code smartphones} reads its shades with its own rule (ADR 0031).
     */
    @Test
    void theColoursOfTheTitlesAreDeclaredByFamily() {
        Map<String, Map<String, List<String>>> colors = new TreeMap<>();
        for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault()) {
            if (!vertical.getSameProduct().getColors().isEmpty()) {
                colors.put(vertical.getId(), vertical.getSameProduct().getColors());
            }
        }

        assertThat(colors).containsOnlyKeys("dishwasher", "oven", "refrigerator", "tv", "washing-machine");
        assertThat(colors.remove("tv")).containsOnlyKeys("WHITE", "BLACK")
                .allSatisfy((family, terms) -> assertThat(terms).doesNotContain("gris", "anthracite", "bleu"));
        assertThat(colors).allSatisfy((id, families) -> {
            assertThat(families).containsKeys("WHITE", "GREY", "BLACK");
            assertThat(families.get("GREY")).contains("gris", "inox", "argent", "silver", "metal", "anthracite");
            assertThat(families.get("BLACK")).contains("noir", "anthracite");
            assertThat(families.values()).allSatisfy(terms -> assertThat(terms).isNotEmpty()
                    .allSatisfy(term -> assertThat(term).isNotBlank()));
        });
    }

    /**
     * GOU-5550: the oven bundle terms load, and a blank term would mark every title as a bundle. A combined microwave
     * oven is one appliance: "micro-ondes" is not a bundle term.
     */
    @Test
    void theOvenNamesTheAppliancesSoldWithIt() {
        assertThat(verticalsConfigService.getConfigById("oven").getSameProduct().getBundleTerms())
            .contains("hotte", "table de cuisson")
            .doesNotContain("micro-ondes")
            .allSatisfy(term -> assertThat(term).isNotBlank());
    }

    /**
     * GOU-5910: only the ovens exclude their bundles. Every term of the same product proof is read here too, and a
     * combined microwave oven stays one appliance.
     */
    @Test
    void onlyTheOvensExcludeTheirBundles() {
        Map<String, List<String>> declared = new TreeMap<>();
        for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault()) {
            if (!vertical.getBundleExclusionTerms().isEmpty()) {
                declared.put(vertical.getId(), vertical.getBundleExclusionTerms());
            }
        }

        assertThat(declared).containsOnlyKeys("oven");
        assertThat(declared.get("oven"))
            .containsAll(verticalsConfigService.getConfigById("oven").getSameProduct().getBundleTerms())
            .doesNotContain("micro-ondes")
            .allSatisfy(term -> assertThat(term).isNotBlank());
    }

    /**
     * The "read more" block of a sub-category shows its short text: languages indented beside {@code shortText} instead
     * of under it load as an empty text, without error (GOU-5217).
     */
    @Test
    void everyReadMoreBlockHasAShortText() {
        assertThat(verticalsConfigService.getConfigsWithoutDefault().stream()
                .flatMap(config -> config.getSubCategories().stream())
                .filter(subCategory -> subCategory.getReadMore() != null))
            .isNotEmpty()
            .allSatisfy(subCategory -> assertThat(subCategory.getReadMore().getShortText())
                .as("readMore.shortText of %s", subCategory.getId())
                .isNotNull()
                .containsKey("fr")
                .allSatisfy((language, text) -> assertThat(text).as(language).isNotBlank()));
    }

    @Test
    void loadingTypeIsAWashingMachineAttributeOnly() {
        // A copy of the washing-machine list gave dishwashers a TOP/FRONTAL filter (MCP audit, 28/11/2026)
        assertThat(attributeKeys("dishwasher")).doesNotContain("LOADING_TYPE");
        assertThat(attributeKeys("washing-machine")).contains("LOADING_TYPE");
    }

    private static List<String> attributeKeys(String verticalId) {
        return verticalsConfigService.getConfigById(verticalId).getAttributesConfig().getConfigs().stream()
                .map(AttributeConfig::getKey)
                .toList();
    }

    @Test
    void onlyRolledOutVerticalsAreSwitchedToTheV2Methodology() {
        // GOU-1889 wave 1: refrigerators and dishwashers; wave 2 (GOU-2605): washing machines, ovens, smartphones;
        // wine-cooler (GOU-2632) and freezer (GOU-2631) are V2 from their creation; air conditioners by the decision of
        // 29/11/2026 (GOU-3096); wave 3 (GOU-3799): TVs; laptop is V2 from its scoring layer (GOU-4311, hidden) and
        // monitor and tablet from their creation (GOU-5623, GOU-5916, hidden); any other vertical stays in V1
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .allSatisfy(config -> assertThat(config.getImpactScoreConfig().effectiveMethodologyVersion())
                .as("methodology version of %s", config.getId())
                .isEqualTo(java.util.Set.of("refrigerator", "dishwasher", "washing-machine", "oven", "smartphones", "wine-cooler", "freezer",
                    "air-conditioner", "tv", "laptop", "monitor", "tablet").contains(config.getId()) ? 2
                    : ImpactScoreConfig.METHODOLOGY_V1));
    }

    /**
     * V2 criteria that replace a V1 criterion with its weight, by vertical (GOU-2041, gate 2 of GOU-1877): V1
     * criterion to V2 criterion. Several V1 criteria replaced by the same V2 criterion add their weights: tv
     * functional unit (GOU-1884), the HDR watts go to the SDR class; the SDR watts weight is split in two by
     * {@link #V2_SPLIT_CRITERIA}. Decision 1 of 2026-11-29 (GOU-3095): the dishwasher and washing-machine energy block
     * is the EU energy efficiency index, in place of the kWh per 100 cycles. GOU-3309: the dishwasher repairability goes
     * through the derived criterion, as for tv and washing-machine.
     */
    private static final Map<String, Map<String, String>> V2_REPLACED_CRITERIA = Map.of(
        "tv", Map.of("REPAIRABILITY_INDEX", "REPAIRABILITY_OR_DURABILITY_INDEX",
            "POWER_CONSUMPTION_HDR", "CLASSE_ENERGY_SDR"),
        "dishwasher", Map.of("REPAIRABILITY_INDEX", "REPAIRABILITY_OR_DURABILITY_INDEX",
            "ENERGY_CONSUMPTION_100_CYCLES", "ENERGY_EFFICIENCY_INDEX"),
        "washing-machine", Map.of("REPAIRABILITY_INDEX", "REPAIRABILITY_OR_DURABILITY_INDEX",
            "POWER_CONSUMPTION_TYPICAL", "ENERGY_EFFICIENCY_INDEX"),
        "smartphones", Map.of("REPAIRABILITY_INDEX", "EU_REPAIRABILITY_INDEX"),
        // GOU-4622: gas ovens rated on the electric reference of their volume
        "oven", Map.of("OVEN_ENERGY_CONSUMPTION_CYCLE", "OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT"));

    /**
     * V1 criteria whose weight V2 splits in two equal halves, by vertical: V1 criterion to the V2 criterion that takes
     * the other half (gate 3 of GOU-1888, GOU-2186): the tv SDR watts keep half and give half to the screen area density.
     */
    private static final Map<String, Map<String, String>> V2_SPLIT_CRITERIA = Map.of(
        "tv", Map.of("POWER_CONSUMPTION_SDR", "POWER_DENSITY_SDR"));

    /**
     * V1 criteria removed from the V2 matrix, their weight spread pro rata, by vertical (gate 2 of GOU-1877; oven
     * warranty: GOU-5422).
     */
    private static final Map<String, Set<String>> V2_REMOVED_CRITERIA = Map.of(
        "air-conditioner", Set.of("REPAIRABILITY_INDEX"),
        "tv", Set.of("DIAGONALE_POUCES"),
        "oven", Set.of("WARRANTY"));

    /**
     * GOU-1880: every real vertical carries a valid {@code v2} block whose matrix is the V1 matrix without
     * {@code DATA_QUALITY}, renormalised to 1 pro rata (design {@code docs/impactscore/v2-design.md}, 1.2 and 2.3),
     * except the criteria {@link #V2_REPLACED_CRITERIA} replaces, weight unchanged, and the criteria
     * {@link #V2_REMOVED_CRITERIA} removes.
     */
    @Test
    void everyRealVerticalHasAV2MatrixWithoutDataQuality() {
        assertThat(scoredVerticals()).allSatisfy(config -> {
            ImpactScoreConfig impactScore = config.getImpactScoreConfig();
            assertThat(impactScore.getV2()).as("v2 block of %s", config.getId()).isNotNull();
            assertThat(ImpactScoreMethodology.validate(impactScore, config)).as("v2 errors of %s", config.getId()).isEmpty();
            Map<String, String> replaced = V2_REPLACED_CRITERIA.getOrDefault(config.getId(), Map.of());
            Map<String, Double> v1 = new HashMap<>();
            Set<String> removed = V2_REMOVED_CRITERIA.getOrDefault(config.getId(), Set.of());
            impactScore.getCriteriasPonderation().forEach((key, weight) -> {
                if (removed.contains(key)) {
                    return;
                }
                String split = V2_SPLIT_CRITERIA.getOrDefault(config.getId(), Map.of()).get(key);
                if (split != null) {
                    v1.merge(key, weight / 2, Double::sum);
                    v1.merge(split, weight / 2, Double::sum);
                } else {
                    v1.merge(replaced.getOrDefault(key, key), weight, Double::sum);
                }
            });
            Map<String, Double> v2 = impactScore.getV2().getCriteriasPonderation();
            assertThat(v2).as("v2 matrix of %s", config.getId()).doesNotContainKey("DATA_QUALITY");
            assertThat(v2.values().stream().mapToDouble(Double::doubleValue).sum())
                .as("sum of the v2 weights of %s", config.getId()).isCloseTo(1.0, within(1e-6));

            double withoutDataQuality = v1.entrySet().stream().filter(entry -> !"DATA_QUALITY".equals(entry.getKey()))
                .mapToDouble(Map.Entry::getValue).sum();
            assertThat(v2.keySet()).as("v2 criteria of %s", config.getId())
                .containsExactlyInAnyOrderElementsOf(v1.keySet().stream().filter(key -> !"DATA_QUALITY".equals(key)).toList());
            v2.forEach((key, weight) -> assertThat(weight).as("v2 weight of %s.%s", config.getId(), key)
                .isCloseTo(v1.get(key) / withoutDataQuality, within(1e-6)));
        });
    }

    /**
     * Gate 2 (GOU-1877, approval c81ef147): EPREL filter and coverage threshold by vertical. Gate 3 (GOU-2191):
     * the dishwasher keeps the EPREL filter. Refrigerators: threshold 0.70 (GOU-3059 option B, GOU-3258, approval 71edfb4b).
     */
    private static final Map<String, Object[]> GATE_TWO_FILTER = Map.ofEntries(
        Map.entry("refrigerator", new Object[] { false, 0.70 }),
        Map.entry("freezer", new Object[] { true, 0.50 }),
        Map.entry("dishwasher", new Object[] { true, 0.60 }),
        Map.entry("smartphones", new Object[] { true, 0.50 }),
        Map.entry("oven", new Object[] { true, 0.50 }),
        Map.entry("tv", new Object[] { true, 0.50 }),
        Map.entry("washing-machine", new Object[] { true, 0.40 }),
        Map.entry("air-conditioner", new Object[] { true, 0.50 }),
        Map.entry("wine-cooler", new Object[] { true, 0.50 }),
        Map.entry("laptop", new Object[] { false, 0.50 }),
        // GOU-5623, GOU-5916: thresholds of the cards
        Map.entry("monitor", new Object[] { true, 0.50 }),
        Map.entry("tablet", new Object[] { true, 0.50 }));

    /**
     * {@code minRealCriteriaCount} by vertical: 2 (GOU-3467), but laptop, 3 like its opening threshold, provisional while
     * it is hidden (plan of GOU-4297, section 3), monitor (GOU-5623) and tablet (GOU-5916), 3.
     */
    private static final Map<String, Integer> MIN_REAL_CRITERIA_COUNT = Map.of("laptop", 3, "monitor", 3,
        "tablet", 3);

    /** Gate 2 fixed bounds, by vertical: criterion to upper bound in W (lower bound 0). */
    private static final Map<String, Map<String, Double>> GATE_TWO_FIXED_BOUNDS = Map.of(
        "dishwasher", Map.of("POWER_CONSUMPTION_STANDBY", 1.0, "POWER_CONSUMPTION_OFF", 1.0),
        "tv", Map.of("POWER_CONSUMPTION_OFF", 1.0, "POWER_CONSUMPTION_STANDBY_NETWORKD", 2.0),
        "washing-machine", Map.of("POWER_CONSUMPTION_OFF", 1.0),
        // GOU-4311: the official 0-10 scale, the laptop indices lie between 8.7 and 10
        "laptop", Map.of("REPAIRABILITY_INDEX", 10.0));

    /**
     * GOU-2137: the v2 blocks carry the values of gate 2 (document {@code decision} of GOU-1877,
     * {@code docs/impactscore/decisions.md}), but the washing machine threshold, 0.40 since gate 3 (GOU-2186).
     */
    @Test
    void v2BlocksCarryTheGateTwoValues() {
        assertThat(scoredVerticals()).extracting(VerticalConfig::getId)
            .containsExactlyInAnyOrderElementsOf(GATE_TWO_FILTER.keySet());
        assertThat(scoredVerticals()).allSatisfy(config -> {
            ImpactScoreV2Config v2 = config.getImpactScoreConfig().getV2();
            Object[] filter = GATE_TWO_FILTER.get(config.getId());
            assertThat(v2.getEprelRequired()).as("eprelRequired of %s", config.getId()).isEqualTo(filter[0]);
            assertThat(v2.getMinRealWeightCoverage()).as("minRealWeightCoverage of %s", config.getId())
                .isEqualTo((Double) filter[1]);
            assertThat(v2.getMinRealCriteriaCount()).as("minRealCriteriaCount of %s (GOU-3467)", config.getId())
                .isEqualTo(MIN_REAL_CRITERIA_COUNT.getOrDefault(config.getId(), 2));
            assertThat(v2.getMinRatedForPositionLabel()).as("minRatedForPositionLabel of %s", config.getId())
                .isEqualTo(100);
            assertThat(v2.getPositionLabels()).as("positionLabels of %s", config.getId())
                .extracting(ImpactScorePositionLabel::getLevel, ImpactScorePositionLabel::getMinBetterThan)
                .containsExactly(tuple("excellent", 0.90), tuple("good", 0.50), tuple("fair", 0.10), tuple("poor", 0.0));

            Map<String, Double> fixedBounds = GATE_TWO_FIXED_BOUNDS.getOrDefault(config.getId(), Map.of());
            v2.getCriteriaScoring().forEach((key, scoring) -> {
                assertThat(v2.getCriteriasPonderation()).as("override of %s.%s on a weighted criterion", config.getId(), key)
                    .containsKey(key);
                ScoreNormalizationParams params = scoring.getNormalization().getParams();
                if (fixedBounds.containsKey(key)) {
                    assertThat(scoring.getNormalization().getMethod()).isEqualTo(ScoreNormalizationMethod.MINMAX_FIXED);
                    assertThat(params.getFixedMin()).as("lower bound of %s.%s", config.getId(), key).isEqualTo(0.0);
                    assertThat(params.getFixedMax()).as("upper bound of %s.%s", config.getId(), key)
                        .isEqualTo(fixedBounds.get(key));
                } else {
                    assertThat(scoring.getNormalization().getMethod()).as("method of %s.%s", config.getId(), key)
                        .isEqualTo(ScoreNormalizationMethod.MINMAX_QUANTILE);
                    assertThat(params.getQuantileLow()).isEqualTo(0.02);
                    assertThat(params.getQuantileHigh()).isEqualTo(0.98);
                }
            });
            assertThat(v2.getCriteriaScoring().keySet()).as("fixed bounds of %s", config.getId())
                .containsAll(fixedBounds.keySet());
        });
        assertThat(verticalsConfigService.getConfigById("washing-machine").getImpactScoreConfig().getV2()
            .getCriteriaScoring()).containsKey("ENERGY_EFFICIENCY_INDEX");
        assertThat(verticalsConfigService.getConfigById("air-conditioner").getImpactScoreConfig().getV2()
            .getCriteriaScoring()).as("air conditioners: bounds unchanged").isEmpty();
    }

    /**
     * Decision 1 of 2026-11-29 (GOU-3039, GOU-3095): the dishwasher and washing-machine V2 matrices rate energy on the
     * EU energy efficiency index, lower is better, with the weight and the bounds of the kWh per 100 cycles, which
     * leaves them. Washer-dryers declare the EEI of their washing cycle. Ovens are unchanged.
     */
    @Test
    void dishwasherAndWashingMachineV2RateEnergyOnTheEuEfficiencyIndex() {
        Map<String, Double> expectedWeights = Map.of("dishwasher", 0.3863636, "washing-machine", 0.25);
        expectedWeights.forEach((id, weight) -> {
            VerticalConfig config = verticalsConfigService.getConfigById(id);
            AttributeConfig attribute = config.getAttributesConfig().getAttributeConfigByKey("ENERGY_EFFICIENCY_INDEX");
            assertThat(attribute).as("ENERGY_EFFICIENCY_INDEX of %s", id).isNotNull();
            assertThat(attribute.isAsScore()).isTrue();
            assertThat(attribute.getImpactBetterIs()).isEqualTo(AttributeComparisonRule.LOWER);
            assertThat(attribute.getSynonyms().get("all")).contains("ENERGYEFFICIENCYINDEX", "ENERGYEFFICIENCYINDEXWASH");

            ImpactScoreV2Config v2 = config.getImpactScoreConfig().getV2();
            assertThat(v2.getCriteriasPonderation()).as("v2 matrix of %s", id)
                .containsEntry("ENERGY_EFFICIENCY_INDEX", weight)
                .doesNotContainKey("ENERGY_CONSUMPTION_100_CYCLES");
            assertThat(v2.getCriteriaScoring()).as("v2 bounds of %s", id)
                .containsKey("ENERGY_EFFICIENCY_INDEX")
                .doesNotContainKey("ENERGY_CONSUMPTION_100_CYCLES");
        });

        ImpactScoreV2Config oven = verticalsConfigService.getConfigById("oven").getImpactScoreConfig().getV2();
        assertThat(oven.getCriteriasPonderation()).as("oven: consumption, not the EEI (GOU-4622)")
            .containsKey("OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT")
            .doesNotContainKeys("OVEN_ENERGY_EFFICIENCY_INDEX", "ENERGY_EFFICIENCY_INDEX");
    }

    /**
     * GOU-5422: the warranty no longer rates ovens; it is still an attribute of the vertical, so still read, indexed and
     * displayed, and still in V1. The other verticals keep it (laptops never had it).
     */
    @Test
    void ovenWarrantyIsDisplayedButNotRated() {
        VerticalConfig oven = verticalsConfigService.getConfigById("oven");
        assertThat(oven.getImpactScoreConfig().activeCriteriasPonderation()).containsOnly(
            Map.entry("OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT", 0.5384615),
            Map.entry("CLASSE_ENERGY", 0.3076923), Map.entry("WEIGHT", 0.1538462));
        assertThat(oven.getAttributesConfig().getAttributeConfigByKey("WARRANTY")).isNotNull();
        assertThat(oven.getImpactScoreConfig().getCriteriasPonderation()).as("V1 matrix unchanged").containsKey("WARRANTY");
        assertThat(oven.getAvailableImpactScoreCriterias()).as("V1 list unchanged").contains("WARRANTY");

        assertThat(scoredVerticals()).filteredOn(config -> !config.getImpactScoreConfig().getV2()
                .getCriteriasPonderation().containsKey("WARRANTY"))
            .extracting(VerticalConfig::getId).containsExactlyInAnyOrder("oven", "laptop");
    }

    /**
     * GOU-4735: a derived criterion has no attribute of its key, its composite comes from its own
     * {@code participateInScores} only. Without it, the product page ranks it under "Divers"
     * ({@code OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT}, beta of 2026-12-20).
     */
    @Test
    void everyDerivedCriterionParticipatesInAComposite() {
        assertThat(scoredVerticals()).allSatisfy(config -> config.getAttributesConfig().getConfigs().stream()
            .filter(attribute -> attribute.isAsScore() && attribute.isDerivedScore())
            .forEach(attribute -> assertThat(attribute.getParticipateInScores())
                .as("participateInScores of the derived criterion %s.%s", config.getId(), attribute.getKey())
                .isNotEmpty()));

        AttributeConfig oven = verticalsConfigService.getConfigById("oven").getAttributesConfig()
            .getAttributeConfigByKey("OVEN_ENERGY_CONSUMPTION_ELECTRIC_EQUIVALENT");
        assertThat(oven.getParticipateInScores()).containsExactly("ENERGY_CONSUMPTION");
    }

    /**
     * GOU-1884, gate 3 (GOU-2186): the tv V2 matrix rates energy per screen area and in raw SDR watts.
     * {@code DIAGONALE_POUCES} and the HDR watts leave it (weights checked by {@link #everyRealVerticalHasAV2MatrixWithoutDataQuality()}); the energy block keeps its V1
     * weight, before renormalisation.
     */
    @Test
    void tvV2MatrixRatesEnergyPerScreenArea() {
        ImpactScoreConfig impactScore = verticalsConfigService.getConfigById("tv").getImpactScoreConfig();
        Map<String, Double> v1 = impactScore.getCriteriasPonderation();
        Map<String, Double> v2 = impactScore.getV2().getCriteriasPonderation();
        assertThat(v2).doesNotContainKeys("DIAGONALE_POUCES", "POWER_CONSUMPTION_HDR");

        double renormalisation = 1.0 - v1.get("DATA_QUALITY") - v1.get("DIAGONALE_POUCES");
        double v1Energy = v1.get("POWER_CONSUMPTION_SDR") + v1.get("POWER_CONSUMPTION_HDR")
            + v1.get("CLASSE_ENERGY_SDR") + v1.get("CLASSE_ENERGY_HDR");
        double v2Energy = v2.get("POWER_DENSITY_SDR") + v2.get("POWER_CONSUMPTION_SDR") + v2.get("CLASSE_ENERGY_SDR") + v2.get("CLASSE_ENERGY_HDR");
        assertThat(v2Energy * renormalisation).as("energy block, V1 units").isCloseTo(v1Energy, within(1e-6));
        assertThat(v2.get("POWER_DENSITY_SDR")).isCloseTo(v2.get("POWER_CONSUMPTION_SDR"), within(1e-9));
        assertThat(impactScore.getV2().getCriteriaScoring()).containsKeys("POWER_DENSITY_SDR", "POWER_CONSUMPTION_SDR")
            .doesNotContainKey("POWER_CONSUMPTION_HDR");
    }

    /** GOU-1884: the density reads the SDR watts and the diagonal, 16:9, and is never read from merchant data. */
    @Test
    void powerDensityCriterionReadsSdrWattsPerScreenArea() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        AttributeConfig density = tv.getAttributesConfig().getAttributeConfigByKey("POWER_DENSITY_SDR");
        assertThat(density).isNotNull();
        assertThat(density.isAsScore()).isTrue();
        assertThat(density.getImpactBetterIs()).isEqualTo(AttributeComparisonRule.LOWER);
        assertThat(density.getScoreSources()).containsExactly("POWER_CONSUMPTION_SDR", "DIAGONALE_POUCES");
        assertThat(density.scoreDerivationMethod()).isEqualTo(ScoreDerivationMethod.SCREEN_AREA_DENSITY);
        assertThat(density.getScoreDerivation().getAspectRatioWidth()).isEqualTo(16.0);
        assertThat(density.getScoreDerivation().getAspectRatioHeight()).isEqualTo(9.0);
        assertThat(density.getSynonyms()).as("never read from merchant data").isEmpty();
        assertThat(tv.getImpactScoreConfig().getCriteriasPonderation()).as("V1 matrix unchanged")
            .containsKeys("DIAGONALE_POUCES", "POWER_CONSUMPTION_SDR").doesNotContainKey("POWER_DENSITY_SDR");
        assertThat(tv.getAvailableImpactScoreCriterias()).as("V1 DATA_QUALITY unchanged")
            .doesNotContain("POWER_DENSITY_SDR");
    }

    @Test
    void v2ScreenAreaDensityWithoutTwoSourcesIsRefused() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        AttributeConfig density = tv.getAttributesConfig().getAttributeConfigByKey("POWER_DENSITY_SDR");
        List<String> sources = density.getScoreSources();
        try {
            density.setScoreSources(List.of("POWER_CONSUMPTION_SDR"));
            assertThat(ImpactScoreMethodology.validate(tv.getImpactScoreConfig(), tv))
                .anyMatch(error -> error.contains("POWER_DENSITY_SDR is a screen area density"));
        } finally {
            density.setScoreSources(sources);
        }
    }

    @Test
    void validV2BlockIsAccepted() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        assertThat(ImpactScoreMethodology.validate(impactScoreWithV2(tv, v2 -> { }), tv)).isEmpty();

        ImpactScoreConfig active = impactScoreWithV2(tv, v2 -> { });
        active.setMethodologyVersion(2);
        assertThat(ImpactScoreMethodology.blockingErrors(active, tv)).isEmpty();
    }

    @Test
    void unknownMethodologyVersionIsRefused() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV2(tv, v2 -> { });
        config.setMethodologyVersion(4);
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv))
            .containsExactly("methodologyVersion 4 is not one of [1, 2, 3]");
    }

    @Test
    void versionTwoWithoutV2BlockIsRefused() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = new ImpactScoreConfig();
        config.setCriteriasPonderation(tv.getImpactScoreConfig().getCriteriasPonderation());
        config.setMethodologyVersion(2);
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).containsExactly("methodology version 2 requires a v2 block");
        assertThat(config.activeCriteriasPonderation()).as("no fallback to the V1 matrix").isEmpty();
    }

    @Test
    void v2MatrixNotSummingToOneIsRefused() {
        assertV2Refused(v2 -> v2.getCriteriasPonderation().replaceAll((key, weight) -> weight / 2), "sums to");
    }

    @Test
    void v2MatrixWeightingDataQualityIsRefused() {
        assertV2Refused(v2 -> moveWeight(v2, "DATA_QUALITY"), "cannot weight DATA_QUALITY");
    }

    @Test
    void v2MatrixWeightingEcoscoreIsRefused() {
        assertV2Refused(v2 -> moveWeight(v2, "ECOSCORE"), "cannot weight ECOSCORE");
    }

    @Test
    void v2MatrixWeightingAnUnknownCriterionIsRefused() {
        assertV2Refused(v2 -> moveWeight(v2, "NOT_AN_ATTRIBUTE"), "not an asScore attribute");
    }

    @Test
    void v2BrandCriteriaOutsideTheRulesAreRefused() {
        // GOU-4406: BRAND_* keys only, out of the matrix, each weight in [0, 1[, the sum below 1
        assertV2Refused(v2 -> v2.setBrandCriteriasPonderation(Map.of("RELIABILITY", 0.05)), "is not a BRAND_* criterion");
        assertV2Refused(v2 -> v2.setBrandCriteriasPonderation(Map.of("WARRANTY", 0.05)), "is not a BRAND_* criterion");
        assertV2Refused(v2 -> v2.setBrandCriteriasPonderation(Map.of("BRAND_RELIABILITY", 1.0)), "must be in [0, 1[");
        assertV2Refused(v2 -> v2.setBrandCriteriasPonderation(Map.of("BRAND_A", 0.6, "BRAND_B", 0.5)), "not below 1");
        assertV2Refused(v2 -> {
            v2.getCriteriasPonderation().put("BRAND_RELIABILITY", 0.0);
            v2.setBrandCriteriasPonderation(Map.of("BRAND_RELIABILITY", 0.05));
        }, "is also in v2.criteriasPonderation");
    }

    @Test
    void v2DerivedCriterionWeightedWithItsSourceIsRefused() {
        assertV2Refused(v2 -> {
            moveWeight(v2, "REPAIRABILITY_OR_DURABILITY_INDEX");
            v2.getCriteriasPonderation().put("REPAIRABILITY_OR_DURABILITY_INDEX",
                v2.getCriteriasPonderation().get("REPAIRABILITY_OR_DURABILITY_INDEX") - 0.01);
            v2.getCriteriasPonderation().put("DURABILITY_INDEX", 0.01);
        }, "weights both REPAIRABILITY_OR_DURABILITY_INDEX and its source DURABILITY_INDEX");
    }

    /**
     * GOU-5285: a derived criterion has no indexed attribute of its key, so the score table of the product page reads
     * the value of its score, and only with a unit: without suffix it shows no value for a rated criterion.
     */
    @Test
    void everyDerivedNumericCriterionHasASuffix() {
        List<AttributeConfig> derived = verticalsConfigService.getConfigsWithoutDefault().stream()
            .flatMap(config -> config.getAttributesConfig().getConfigs().stream())
            .filter(attribute -> !attribute.getScoreSources().isEmpty()
                && attribute.getFilteringType() == AttributeType.NUMERIC)
            .toList();

        assertThat(derived).extracting(AttributeConfig::getKey).contains("REPAIRABILITY_OR_DURABILITY_INDEX");
        assertThat(derived).allSatisfy(attribute -> {
            assertThat(attribute.getSuffix()).as(attribute.getKey()).isNotNull();
            assertThat(attribute.getSuffix().get("default")).as(attribute.getKey()).isNotBlank();
        });
    }

    /**
     * GOU-4773: a post-batch check names a weighted criterion, checks something and has min up to max. Its errors are
     * never blocking: the checks feed the guard only, and a wrong one must not stop the api. They are not errors of a
     * dormant v2 block either, so the start-up log does not call an active V2 "not active".
     */
    @Test
    void invalidCriteriaChecksAreReportedWithoutBlocking() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV2(tv, v2 -> {
            ImpactScoreCriterionCheck inverted = new ImpactScoreCriterionCheck();
            inverted.setMin(3.0);
            inverted.setMax(1.0);
            v2.getCriteriaChecks().put("POWER_CONSUMPTION_SDR", inverted);
            v2.getCriteriaChecks().put("POWER_CONSUMPTION_OFF", new ImpactScoreCriterionCheck());
            ImpactScoreCriterionCheck official = new ImpactScoreCriterionCheck();
            official.setOfficialSource(true);
            v2.getCriteriaChecks().put("NOT_WEIGHTED", official);
        });
        config.setMethodologyVersion(2);
        assertThat(ImpactScoreMethodology.validate(config, tv)).containsExactlyInAnyOrder(
            "v2.criteriaChecks POWER_CONSUMPTION_SDR: min 3.0 is above max 1.0",
            "v2.criteriaChecks POWER_CONSUMPTION_OFF checks nothing",
            "v2.criteriaChecks NOT_WEIGHTED is not weighted by v2.criteriasPonderation nor by v3.criteriasPonderation");
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).isEmpty();
        assertThat(ImpactScoreMethodology.dormantV2Errors(config, tv)).isEmpty();
        assertThat(ImpactScoreMethodology.criteriaCheckErrors(config))
            .containsExactlyInAnyOrderElementsOf(ImpactScoreMethodology.validate(config, tv));
    }

    @Test
    void v2DerivedCriterionReadingAnUnknownSourceIsRefused() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        AttributeConfig derived = tv.getAttributesConfig().getAttributeConfigByKey("REPAIRABILITY_OR_DURABILITY_INDEX");
        List<String> sources = derived.getScoreSources();
        try {
            derived.setScoreSources(List.of("NOT_AN_ATTRIBUTE"));
            assertThat(ImpactScoreMethodology.validate(tv.getImpactScoreConfig(), tv))
                .anyMatch(error -> error.contains("reads NOT_AN_ATTRIBUTE, which is not an attribute"));
        } finally {
            derived.setScoreSources(sources);
        }
    }

    /**
     * GOU-3096: the air-conditioner V2 reads one GWP per refrigerant, the values of Annex I of Regulation (EU)
     * 517/2014, from the canonical refrigerant names (GOU-2999); the coverage threshold stays at 0.50.
     */
    @Test
    void airConditionerV2ReadsOneGwpPerRefrigerant() {
        VerticalConfig airConditioner = verticalsConfigService.getConfigById("air-conditioner");
        ImpactScoreConfig impactScore = airConditioner.getImpactScoreConfig();
        assertThat(impactScore.isAtLeastV2()).isTrue();
        assertThat(impactScore.minRealWeightCoverage()).isEqualTo(0.50);
        assertThat(ImpactScoreMethodology.validate(impactScore, airConditioner)).isEmpty();

        ImpactScoreCriterionValueTable gwp = impactScore.criterionValueTable("REFRIGERANT_GWP");
        assertThat(gwp).isNotNull();
        assertThat(gwp.getSource()).isEqualTo("REFRIGERANT_NAME");
        assertThat(gwp.getValues()).containsExactlyInAnyOrderEntriesOf(Map.of("R32", 675.0, "R290", 3.0, "R410A", 2088.0));

        Map<String, String> mappings = airConditioner.getAttributesConfig().getAttributeConfigByKey("REFRIGERANT_NAME")
            .getMappings();
        assertThat(mappings.values()).as("every canonical refrigerant has a GWP").allMatch(gwp.getValues()::containsKey);
        assertThat(gwp.valueFor("R-32", mappings)).isEqualTo(675.0);
        assertThat(gwp.valueFor(" r 410 a ", mappings)).isEqualTo(2088.0);
        assertThat(gwp.valueFor("R290/90", mappings)).as("unknown refrigerant, nothing imputed").isNull();
        assertThat(gwp.keyFor(" r 410 a ", mappings)).as("the key the value is read at, as the table writes it")
            .isEqualTo("R410A");
        assertThat(gwp.keyFor("R290/90", mappings)).isNull();
        assertThat(gwp.keyFor(null, mappings)).isNull();

        impactScore.setMethodologyVersionOverride(ImpactScoreConfig.METHODOLOGY_V1);
        try {
            assertThat(impactScore.criterionValueTable("REFRIGERANT_GWP")).as("V1 keeps the declared GWP").isNull();
        } finally {
            impactScore.setMethodologyVersionOverride(null);
        }
    }

    /**
     * GOU-5825: the planned value table of the panel family of a TV (header of
     * {@code attributes/DISPLAY_PANEL_FAMILY.yml}), not shipped yet, read with the shipped mappings of the display
     * technology: each of the eleven technologies of the catalogue, written as on a page, is read at its key or not at
     * all.
     */
    @Test
    void thePlannedPanelFamilyTableReadsEachDisplayTechnologyAtItsKey() {
        Map<String, Double> planned = new LinkedHashMap<>();
        List.of("LCD", "LED", "QLED", "NEO_QLED", "QNED", "MINI_LED", "NANOCELL").forEach(code -> planned.put(code, 1.0));
        List.of("OLED", "QD_OLED").forEach(code -> planned.put(code, 0.0));
        ImpactScoreCriterionValueTable table = valueTable("DISPLAY_TECHNOLOGY", planned);
        AttributeConfig technology = verticalsConfigService.getConfigById("tv").getAttributesConfig()
            .getAttributeConfigByKey("DISPLAY_TECHNOLOGY");
        Map<String, String> mappings = technology.getMappings();

        Map<String, String> keys = new LinkedHashMap<>();
        keys.put("LCD", "LCD");
        keys.put("LED", "LED");
        keys.put("QLED", "QLED");
        keys.put("NEO QLED", "NEO_QLED");
        keys.put("QNED", "QNED");
        keys.put("Mini LED", "MINI_LED");
        keys.put("NANOCELL", "NANOCELL");
        keys.put("OLED", "OLED");
        keys.put("QD-OLED", "QD_OLED");
        keys.put("MICRO LED", null);
        keys.put("PLASMA", null);
        keys.forEach((written, key) -> {
            assertThat(table.keyFor(written, mappings)).as(written).isEqualTo(key);
            assertThat(table.valueFor(written, mappings)).as(written).isEqualTo(key == null ? null : planned.get(key));
        });
        assertThat(table.keyFor("OLED EVO", mappings)).isEqualTo("OLED");
        assertThat(table.keyFor("QD_OLED", mappings)).as("the canonical code too").isEqualTo("QD_OLED");
        // Each key of the table, and the two technologies left out, has a French label for the API to serve
        Stream.concat(planned.keySet().stream(), Stream.of("MICRO_LED", "PLASMA"))
            .forEach(code -> assertThat(technology.valueLabel(code, "fr")).as(code).isNotBlank());
    }

    @Test
    void v2ValueTableOfAnUnweightedCriterionIsRefused() {
        assertV2Refused(v2 -> v2.getCriteriaValueTables().put("NOT_WEIGHTED", valueTable("CLASSE_ENERGY_SDR", Map.of("A", 1.0))),
            "v2.criteriaValueTables NOT_WEIGHTED is not weighted");
    }

    @Test
    void v2ValueTableWithoutSourceIsRefused() {
        assertV2Refused(v2 -> v2.getCriteriaValueTables().put("WARRANTY", valueTable(" ", Map.of("A", 1.0))),
            "v2.criteriaValueTables WARRANTY has no source");
    }

    @Test
    void v2ValueTableReadingAnUnknownSourceIsRefused() {
        assertV2Refused(v2 -> v2.getCriteriaValueTables().put("WARRANTY", valueTable("NOT_AN_ATTRIBUTE", Map.of("A", 1.0))),
            "reads NOT_AN_ATTRIBUTE, which is not an attribute");
    }

    @Test
    void v2ValueTableWithoutValueIsRefused() {
        assertV2Refused(v2 -> v2.getCriteriaValueTables().put("WARRANTY", valueTable("CLASSE_ENERGY_SDR", Map.of())),
            "v2.criteriaValueTables WARRANTY has no value");
    }

    @Test
    void v2ValueTableWithANonFiniteValueIsRefused() {
        assertV2Refused(v2 -> v2.getCriteriaValueTables().put("WARRANTY", valueTable("CLASSE_ENERGY_SDR", Map.of("A", Double.NaN))),
            "A has no finite value");
    }

    private static ImpactScoreCriterionValueTable valueTable(String source, Map<String, Double> values) {
        ImpactScoreCriterionValueTable table = new ImpactScoreCriterionValueTable();
        table.setSource(source);
        table.setValues(new LinkedHashMap<>(values));
        return table;
    }

    /**
     * GOU-2041: the derived criterion reads the durability index first, never from merchant data itself; GOU-3309
     * extends it to the dishwasher V2, where the durability index is not legal: the dishwasher matrix does not list
     * it, so its criterion reads the repairability index only (GOU-4668).
     */
    @Test
    void repairabilityOrDurabilityCriterionReadsDurabilityFirst() {
        for (String id : List.of("tv", "washing-machine", "dishwasher")) {
            VerticalConfig vertical = verticalsConfigService.getConfigById(id);
            AttributeConfig derived = vertical.getAttributesConfig()
                .getAttributeConfigByKey("REPAIRABILITY_OR_DURABILITY_INDEX");
            assertThat(derived).as("derived criterion of %s", id).isNotNull();
            assertThat(derived.isAsScore()).isTrue();
            if ("dishwasher".equals(id)) {
                assertThat(vertical.getAttributesConfig().getAttributeConfigByKey("DURABILITY_INDEX")).isNull();
                assertThat(derived.getScoreSources()).containsExactly("REPAIRABILITY_INDEX");
            } else {
                assertThat(derived.getScoreSources()).containsExactly("DURABILITY_INDEX", "REPAIRABILITY_INDEX");
            }
            assertThat(derived.getSynonyms()).as("never read from merchant data").isEmpty();
            assertThat(derived.getScoring().getNormalization().getMethod().name()).isEqualTo("MINMAX_FIXED");
            assertThat(derived.getScoring().getNormalization().getParams().getFixedMin()).isEqualTo(0.0);
            assertThat(derived.getScoring().getNormalization().getParams().getFixedMax()).isEqualTo(10.0);
            assertThat(vertical.getImpactScoreConfig().getV2().getCriteriasPonderation())
                .as("V2 matrix of %s", id).containsKey("REPAIRABILITY_OR_DURABILITY_INDEX")
                .doesNotContainKey("REPAIRABILITY_INDEX");
            assertThat(vertical.getImpactScoreConfig().getCriteriasPonderation())
                .as("V1 matrix of %s unchanged", id).containsKey("REPAIRABILITY_INDEX")
                .doesNotContainKey("REPAIRABILITY_OR_DURABILITY_INDEX");
            assertThat(vertical.getAvailableImpactScoreCriterias()).as("V1 DATA_QUALITY of %s unchanged", id)
                .doesNotContain("REPAIRABILITY_OR_DURABILITY_INDEX");
            assertThat(vertical.getAttributesConfig().getAttributeConfigByKey("REPAIRABILITY_INDEX").getScoring()
                .getNormalization().getMethod().name()).as("V1 REPAIRABILITY_INDEX scale").isEqualTo("MINMAX_OBSERVED");
        }
    }

    @Test
    void reservedPlacesNeedAPlaceAndAShare() {
        // GOU-5744: every vertical but the air conditioners carries the block, 10 places at 80 % of the weight
        assertThat(scoredVerticals()).allSatisfy(config -> {
            ImpactScoreReservedPlaces reserved = config.getImpactScoreConfig().getV2().getReservedPlaces();
            if ("air-conditioner".equals(config.getId())) {
                assertThat(reserved).isNull();
            } else {
                assertThat(reserved).as(config.getId()).isNotNull();
                assertThat(reserved.getPlaces()).as(config.getId()).isEqualTo(10);
                assertThat(reserved.getMinRealWeightCoverage()).as(config.getId()).isEqualTo(0.80);
            }
        });
        assertV2Refused(v2 -> v2.setReservedPlaces(reservedPlaces(0, 0.8)), "reservedPlaces.places");
        assertV2Refused(v2 -> v2.setReservedPlaces(reservedPlaces(10, 80.0)), "reservedPlaces.minRealWeightCoverage");
        assertV2Refused(v2 -> v2.setReservedPlaces(new ImpactScoreReservedPlaces()), "reservedPlaces");
    }

    private static ImpactScoreReservedPlaces reservedPlaces(int places, double minRealWeightCoverage) {
        ImpactScoreReservedPlaces reserved = new ImpactScoreReservedPlaces();
        reserved.setPlaces(places);
        reserved.setMinRealWeightCoverage(minRealWeightCoverage);
        return reserved;
    }

    @Test
    void v2CoverageThresholdOutsideZeroOneIsRefused() {
        assertV2Refused(v2 -> v2.setMinRealWeightCoverage(0.0), "minRealWeightCoverage");
        assertV2Refused(v2 -> v2.setMinRealWeightCoverage(1.2), "minRealWeightCoverage");
        assertV2Refused(v2 -> v2.setMinRealWeightCoverage(null), "minRealWeightCoverage");
    }

    @Test
    void v2MinRealCriteriaCountOutsideTheMatrixIsRefused() {
        assertV2Refused(v2 -> v2.setMinRealCriteriaCount(0), "minRealCriteriaCount");
        assertV2Refused(v2 -> v2.setMinRealCriteriaCount(v2.getCriteriasPonderation().size() + 1), "minRealCriteriaCount");
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        assertThat(ImpactScoreMethodology.validate(impactScoreWithV2(tv, v2 -> v2.setMinRealCriteriaCount(null)), tv))
            .as("no minimum").noneMatch(error -> error.contains("minRealCriteriaCount"));
        assertThat(ImpactScoreMethodology.validate(impactScoreWithV2(tv, v2 -> v2.setMinRealCriteriaCount(2)), tv))
            .as("minimum of 2").noneMatch(error -> error.contains("minRealCriteriaCount"));
    }

    @Test
    void v2BlankExcludedEprelCategoryIsRefused() {
        assertV2Refused(v2 -> v2.setExcludedEprelCategories(Arrays.asList("MONITOR", " ")),
            "excludedEprelCategories");
    }

    /**
     * GOU-2165: the tv vertical excludes the monitors and professional displays EPREL files apart from televisions;
     * OTHER holds no consumer television (GOU-3536). GOU-5623: monitor excludes televisions and signage, not
     * PROFESSIONAL_DISPLAY, where EPREL files gaming monitors. GOU-5916: tablet excludes the phones of the group they
     * share. No other vertical excludes a category.
     */
    @Test
    void onlyTvMonitorAndTabletExcludeEprelCategories() {
        assertThat(scoredVerticals()).allSatisfy(config -> {
            List<String> excluded = config.getImpactScoreConfig().getV2().getExcludedEprelCategories();
            if ("tv".equals(config.getId())) {
                assertThat(excluded).containsExactly("MONITOR", "PROFESSIONAL_DISPLAY", "SIGNAGE", "OTHER");
            } else if ("monitor".equals(config.getId())) {
                assertThat(excluded).containsExactly("TELEVISION", "SIGNAGE", "OTHER");
            } else if ("tablet".equals(config.getId())) {
                assertThat(excluded).containsExactly("SMARTPHONE");
            } else {
                assertThat(excluded).as("excludedEprelCategories of %s", config.getId()).isEmpty();
            }
        });
    }

    @Test
    void v2BlankExcludedModelIsRefused() {
        assertV2Refused(v2 -> v2.setExcludedModels(Map.of("LG", Arrays.asList("55AM960H0LD", " "))), "excludedModels");
        assertV2Refused(v2 -> v2.setExcludedModels(Map.of("LG", List.of())), "excludedModels");
        assertV2Refused(v2 -> v2.setExcludedModels(Map.of(" ", List.of("55AM960H0LD"))), "excludedModels");
    }

    /** GOU-5744: only the tv vertical excludes models, the hotel televisions, by full reference and without double. */
    @Test
    void onlyTvExcludesModels() {
        assertThat(scoredVerticals()).allSatisfy(config -> {
            Map<String, List<String>> excluded = config.getImpactScoreConfig().excludedModels();
            if ("tv".equals(config.getId())) {
                assertThat(excluded).containsOnlyKeys("LG", "PHILIPS", "SAMSUNG");
                assertThat(excluded.values()).allSatisfy(models -> assertThat(models).doesNotHaveDuplicates()
                    .allMatch(model -> model.length() >= 8, "full reference"));
            } else {
                assertThat(excluded).as("excludedModels of %s", config.getId()).isEmpty();
            }
        });
    }

    /** GOU-5744: only the tv vertical leaves out a value not above the one of another attribute. */
    @Test
    void onlyTvIgnoresValuesNotAboveTheirReference() {
        assertThat(verticalsConfigService.getConfigsWithoutDefault()).allSatisfy(config -> {
            Map<String, String> ignored = config.getParsers().getIgnoredUnlessAbove();
            if ("tv".equals(config.getId())) {
                assertThat(ignored)
                    .isEqualTo(Map.of("POWER_CONSUMPTION_STANDBY_NETWORKD", "POWER_CONSUMPTION_STANDBY"));
            } else {
                assertThat(ignored).as("ignoredUnlessAbove of %s", config.getId()).isEmpty();
            }
        });
    }

    @Test
    void v2MinRatedForPositionLabelBelowOneIsRefused() {
        assertV2Refused(v2 -> v2.setMinRatedForPositionLabel(0), "minRatedForPositionLabel");
    }

    @Test
    void v2PositionLabelsNotStrictlyDecreasingAreRefused() {
        assertV2Refused(v2 -> v2.setPositionLabels(List.of(
            new ImpactScorePositionLabel("excellent", 0.5),
            new ImpactScorePositionLabel("good", 0.5),
            new ImpactScorePositionLabel("poor", 0.0))), "strictly decrease");
    }

    @Test
    void v2PositionLabelsNotEndingAtZeroAreRefused() {
        assertV2Refused(v2 -> v2.setPositionLabels(List.of(
            new ImpactScorePositionLabel("excellent", 0.9),
            new ImpactScorePositionLabel("good", 0.5))), "last threshold must be 0");
    }

    @Test
    void invalidV2BlockFailsOnlyOnceActive() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV2(tv, v2 -> v2.setMinRealWeightCoverage(null));
        // Merged dark: refused by this test, not blocking at startup while V1 is active
        assertThat(ImpactScoreMethodology.validate(config, tv)).isNotEmpty();
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).isEmpty();

        config.setMethodologyVersionOverride(2);
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).isNotEmpty();
    }

    @Test
    void freezerCategoriesMatchForAnyDatasource() {
        // GOU-2631: the categories are declared under `all`, the only key the lookup reads for any datasource
        assertThat(verticalsConfigService.getVerticalForCategories(Map.of("any-merchant", "GROS ELECTROMENAGER | CONGELATEUR")))
            .extracting(VerticalConfig::getId)
            .isEqualTo("freezer");
    }

    @Test
    void versionThreeRequiresItsBlockAndItsScale() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV3(tv);
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).isEmpty();

        config.setScale(null);
        assertThat(ImpactScoreMethodology.activeBlockErrors(config, tv, false))
            .containsExactly("methodology version 3 requires the scale file scales/tv.v3.yml");

        config.setV3(null);
        assertThat(ImpactScoreMethodology.activeBlockErrors(config, tv, false))
            .containsExactly("methodology version 3 requires a v3 block");

        config.setV2(null);
        assertThat(ImpactScoreMethodology.activeBlockErrors(config, tv, false))
            .contains("methodology version 3 requires a v2 block");
    }

    @Test
    void provisionalScaleIsRefusedOutsideASimulation() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV3(tv);
        config.getScale().setProvisional(true);
        assertThat(ImpactScoreMethodology.activeBlockErrors(config, tv, false)).singleElement().asString()
            .contains("provisional");
        assertThat(ImpactScoreMethodology.activeBlockErrors(config, tv, true)).isEmpty();

        config.getScale().setProvisional(null);
        assertThat(ImpactScoreMethodology.activeBlockErrors(config, tv, true)).as("never silent").singleElement()
            .asString().contains("provisional");
    }

    @Test
    void incompleteScaleIsRefused() {
        assertV3Refused(config -> config.getScale().setVertical("oven"), "belongs to vertical oven");
        assertV3Refused(config -> config.getScale().setLowValueRule(null), "lowValueRule");
        assertV3Refused(config -> config.getScale().getCriteria().remove("WARRANTY"), "no criterion WARRANTY");
        assertV3Refused(config -> config.getScale().getCriteria().get("WARRANTY").setMin(10.0), "min below max");
        assertV3Refused(config -> config.getScale().getCriteria().get("WARRANTY").setMax(null), "min below max");
        assertV3Refused(config -> config.getScale().getCriteria().get("WARRANTY").setLowValue(5.1), "lowValue in [0.0, 5.0]");
        assertV3Refused(config -> config.getScale().getCriteria().get("WARRANTY").setLowValue(Double.NaN), "lowValue in");

        // The brand barometer gives its own scale: weighted, a brand criterion needs none in the file
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig branded = impactScoreWithV3(tv);
        branded.getV3().setBrandCriteriasPonderation(Map.of("BRAND_RELIABILITY", 0.05));
        branded.setBrandCriteriaEnabled(true);
        assertThat(ImpactScoreMethodology.activeBlockErrors(branded, tv, false)).isEmpty();
    }

    @Test
    void invalidV3BlockIsRefused() {
        assertV3Refused(config -> config.getV3().getCriteriasPonderation().replaceAll((key, weight) -> weight / 2),
            "v3.criteriasPonderation sums to");
        assertV3Refused(config -> config.getV3().setBrandCriteriasPonderation(Map.of("WARRANTY", 0.05)),
            "v3.brandCriteriasPonderation WARRANTY is also in v3.criteriasPonderation");
        assertV3Refused(config -> config.getV3().setCriteriaScoring(Map.of("NOISE_LEVEL", new ScoreScoringConfig())),
            "v3.criteriaScoring NOISE_LEVEL");
        assertV3Refused(config -> config.getV2().setMinRealCriteriaCount(
            config.getV3().getCriteriasPonderation().size() + 1), "criteria weighted by v3.criteriasPonderation");
        assertV3Refused(config -> config.getV3().setNotApplicable(List.of(notApplicable("NOISE_LEVEL", "TYPE", "OTHER"))),
            "v3.notApplicable NOISE_LEVEL is not weighted");
        assertV3Refused(config -> config.getV3().setNotApplicable(List.of(notApplicable("WARRANTY", "ductedType", "OTHER"))),
            "not a raw attribute name");
        assertV3Refused(config -> config.getV3().setNotApplicable(List.of(notApplicable("WARRANTY", "TYPE", " "))),
            "no value or a blank value");
        assertV3Refused(config -> config.getV3().setNotApplicable(List.of(notApplicable(null, "TYPE", "OTHER"))),
            "v3.notApplicable has a rule without criterion");
        assertV3Refused(config -> config.getV3().setCriteriaValueTables(Map.of("NOISE_LEVEL", panelTable())),
            "v3.criteriaValueTables NOISE_LEVEL is not weighted by v3.criteriasPonderation");
    }

    @Test
    void aCriterionWhoseBoundsCannotBePublishedAsTheyAreIsRefusedInV3() throws Exception {
        // Its own configuration: the shared one keeps its attributes
        VerticalConfig tv = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
            new PathMatchingResourcePatternResolver()).getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV3(tv);
        ScoreScoringConfig scoring = tv.getAttributesConfig().getAttributeConfigByKey("POWER_CONSUMPTION_SDR").getScoring();
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).isEmpty();

        scoring.setTransform(ScoreTransform.LOG);
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).singleElement().asString()
            .contains("POWER_CONSUMPTION_SDR has a transform, LOG");

        scoring.setTransform(ScoreTransform.NONE);
        ScoreScaleConfig tenPoints = new ScoreScaleConfig();
        tenPoints.setMin(0.0);
        tenPoints.setMax(10.0);
        scoring.setScale(tenPoints);
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).singleElement().asString()
            .contains("POWER_CONSUMPTION_SDR is rated from 0.0 to 10.0");
        config.setMethodologyVersion(2);
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).as("version 2 accepts both").isEmpty();
    }

    @Test
    void dormantV3TableChangesNeitherTheLoadingNorTheRevisionOfVersionTwo() {
        // GOU-5821: a criterion rated only from version 3 (the TV panel) has its table in the v3 block
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV3(tv);
        double kept = 1.0 - config.getV2().getCriteriasPonderation().remove("DIAGONALE_POUCES");
        config.getV2().getCriteriasPonderation().replaceAll((key, weight) -> weight / kept);
        config.setMethodologyVersion(2);
        String revision = config.getMethodologyRevision();

        config.getV3().setCriteriaValueTables(Map.of("DIAGONALE_POUCES", panelTable()));
        config.refreshMethodologyRevision();
        assertThat(config.getMethodologyRevision()).isEqualTo(revision);
        assertThat(config.criterionValueTable("DIAGONALE_POUCES")).isNull();
        // Its post-batch check too is written in advance, and read once version 3 is active
        ImpactScoreCriterionCheck check = new ImpactScoreCriterionCheck();
        check.setOfficialSource(true);
        config.getV2().getCriteriaChecks().put("DIAGONALE_POUCES", check);
        assertThat(config.criteriaChecks()).doesNotContainKey("DIAGONALE_POUCES");
        assertThat(ImpactScoreMethodology.validate(config, tv)).isEmpty();

        config.setMethodologyVersion(3);
        assertThat(config.criterionValueTable("DIAGONALE_POUCES")).isNotNull();
        assertThat(config.criteriaChecks()).containsEntry("DIAGONALE_POUCES", check);
        assertThat(ImpactScoreMethodology.activeBlockErrors(config, tv, false)).isEmpty();

        config.setMethodologyVersion(2);
        config.getV2().setCriteriaValueTables(Map.of("DIAGONALE_POUCES", panelTable()));
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).as("the same table in the v2 block")
            .containsExactly("v2.criteriaValueTables DIAGONALE_POUCES is not weighted by v2.criteriasPonderation");
    }

    @Test
    void invalidV3BlockFailsOnlyOnceActive() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV3(tv);
        config.setMethodologyVersion(2);
        config.getV3().getCriteriasPonderation().clear();
        assertThat(ImpactScoreMethodology.blockingErrors(config, tv)).isEmpty();
        assertThat(ImpactScoreMethodology.validate(config, tv)).containsExactly("v3.criteriasPonderation is empty");
    }

    private static void assertV3Refused(Consumer<ImpactScoreConfig> breaker, String expectedError) {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV3(tv);
        breaker.accept(config);
        assertThat(ImpactScoreMethodology.activeBlockErrors(config, tv, false))
            .as("v3 block or scale broken by the case expecting '%s'", expectedError)
            .anyMatch(error -> error.contains(expectedError));
    }

    private static ImpactScoreNotApplicableRule notApplicable(String criterion, String attribute, String value) {
        ImpactScoreNotApplicableRule rule = new ImpactScoreNotApplicableRule();
        rule.setCriterion(criterion);
        rule.setAttribute(attribute);
        rule.setValues(List.of(value));
        return rule;
    }

    private static ImpactScoreCriterionValueTable panelTable() {
        ImpactScoreCriterionValueTable table = new ImpactScoreCriterionValueTable();
        table.setSource("DISPLAY_TECHNOLOGY");
        table.setValues(Map.of("LCD", 1.0, "OLED", 0.0));
        return table;
    }

    /** {@link #impactScoreWithV2} in version 3: a {@code v3} block with the same weights, and a complete scale. */
    private static ImpactScoreConfig impactScoreWithV3(VerticalConfig vertical) {
        ImpactScoreConfig config = impactScoreWithV2(vertical, v2 -> { });
        ImpactScoreV3Config v3 = new ImpactScoreV3Config();
        v3.setCriteriasPonderation(new LinkedHashMap<>(config.getV2().getCriteriasPonderation()));
        config.setV3(v3);
        config.setMethodologyVersion(3);

        ImpactScoreScale scale = new ImpactScoreScale();
        scale.setVertical(vertical.getId());
        scale.setProvisional(false);
        scale.setLowValueRule(ImpactScoreLowValueRule.P25);
        v3.getCriteriasPonderation().keySet().forEach(key -> {
            ImpactScoreScale.Criterion bounds = new ImpactScoreScale.Criterion();
            bounds.setMin(0.0);
            bounds.setMax(10.0);
            bounds.setLowValue(2.0);
            scale.getCriteria().put(key, bounds);
        });
        config.setScale(scale);
        return config;
    }

    private static void assertV2Refused(Consumer<ImpactScoreV2Config> breaker, String expectedError) {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");
        ImpactScoreConfig config = impactScoreWithV2(tv, breaker);
        assertThat(ImpactScoreMethodology.validate(config, tv))
            .as("v2 block broken by the case expecting '%s'", expectedError)
            .anyMatch(error -> error.contains(expectedError));
    }

    /**
     * A V1 configuration of the vertical with a valid {@code v2} block (V1 matrix without DATA_QUALITY, normalised),
     * then changed by {@code customizer}.
     */
    private static ImpactScoreConfig impactScoreWithV2(VerticalConfig vertical, Consumer<ImpactScoreV2Config> customizer) {
        Map<String, Double> v1 = vertical.getImpactScoreConfig().getCriteriasPonderation();
        Map<String, Double> v2Weights = new LinkedHashMap<>();
        v1.forEach((key, weight) -> {
            if (!"DATA_QUALITY".equals(key)) {
                v2Weights.put(key, weight);
            }
        });
        double sum = v2Weights.values().stream().mapToDouble(Double::doubleValue).sum();
        v2Weights.replaceAll((key, weight) -> weight / sum);

        ImpactScoreV2Config v2 = new ImpactScoreV2Config();
        v2.setCriteriasPonderation(v2Weights);
        v2.setMinRealWeightCoverage(0.6);
        v2.setPositionLabels(new ArrayList<>(List.of(
            new ImpactScorePositionLabel("excellent", 0.9),
            new ImpactScorePositionLabel("good", 0.67),
            new ImpactScorePositionLabel("fair", 0.33),
            new ImpactScorePositionLabel("poor", 0.0))));
        customizer.accept(v2);

        ImpactScoreConfig config = new ImpactScoreConfig();
        config.setCriteriasPonderation(new HashMap<>(v1));
        config.setV2(v2);
        return config;
    }

    /** Moves the weight of the first criterion of the v2 matrix to {@code key}, keeping the sum at 1. */
    private static void moveWeight(ImpactScoreV2Config v2, String key) {
        String first = v2.getCriteriasPonderation().keySet().iterator().next();
        v2.getCriteriasPonderation().put(key, v2.getCriteriasPonderation().remove(first));
    }

    private static void assertAttributeReferences(Collection<String> attributes, Set<String> definedKeys, String section) {
        List<String> missing = attributes == null ? List.of() : attributes.stream()
            .filter(key -> !definedKeys.contains(key))
            .collect(Collectors.toList());

        assertThat(missing)
            .as("All attributes referenced in %s must be defined in attributesConfig", section)
            .isEmpty();
    }

    private static void assertImpactScoreCriterias(Map<String, AttributeConfig> attributesByKey, Collection<String> criterias) {
        if (criterias == null) {
            return;
        }

        List<String> missingAttributes = criterias.stream()
            .filter(key -> !attributesByKey.containsKey(key))
            .collect(Collectors.toList());

        assertThat(missingAttributes)
            .as("All availableImpactScoreCriterias must reference existing attributes")
            .isEmpty();

        List<String> nonScoreable = criterias.stream()
            .filter(key -> attributesByKey.containsKey(key) && !attributesByKey.get(key).isAsScore())
            .collect(Collectors.toList());

        assertThat(nonScoreable)
            .as("availableImpactScoreCriterias must reference attributes with asScore=true")
            .isEmpty();
    }

    private static void assertVerticalConfig(VerticalConfig config, String sourceName) {
        assertThat(config).as("Vertical config should not be null for %s", sourceName).isNotNull();
        assertThat(config.getId()).as("Each vertical needs an ID (%s)", sourceName).isNotBlank();
        assertThat(config.getImpactScoreConfig())
            .as("Impact score configuration is required (%s)", sourceName)
            .isNotNull();

        Map<String, Double> weights = config.getImpactScoreConfig().getCriteriasPonderation();
        assertThat(weights)
            .as("Impact score weights must be defined (%s)", sourceName)
            .isNotNull()
            .isNotEmpty();

        assertThat(weights.entrySet())
            .as("Impact score weights must contain names and values (%s)", sourceName)
            .allSatisfy(entry -> {
                assertThat(entry.getKey()).as("Criterion name should be provided (%s)", sourceName).isNotBlank();
                assertThat(entry.getValue()).as("Criterion weight must be provided (%s)", sourceName).isNotNull();
            });

        double total = weights.values().stream()
            .filter(Objects::nonNull)
            .mapToDouble(Double::doubleValue)
            .sum();

        assertThat(total)
            .as("Impact score weights must sum to 1 (%s)", sourceName)
            .isCloseTo(1.0d, within(1e-6));

        assertParticipatingScoresAreWeighted(config, sourceName, weights.keySet());

        assertThat(ImpactScoreMethodology.validate(config.getImpactScoreConfig(), config))
            .as("ImpactScore methodology version and v2 block must be valid (%s)", sourceName)
            .isEmpty();
        assertThat(config.getImpactScoreConfig().getMethodologyRevision())
            .as("Methodology revision is computed at load time (%s)", sourceName)
            .matches("[0-9a-f]{8}");
    }

    @SuppressWarnings("unchecked")
    private static Map<String, AttributeConfig> snapshotAttributeCatalog() throws Exception {
        Field field = VerticalsConfigService.class.getDeclaredField("attributeCatalog");
        field.setAccessible(true);
        return new HashMap<>((Map<String, AttributeConfig>) field.get(verticalsConfigService));
    }

    private static void setAttributeCatalog(Map<String, AttributeConfig> catalog) throws Exception {
        Field field = VerticalsConfigService.class.getDeclaredField("attributeCatalog");
        field.setAccessible(true);
        field.set(verticalsConfigService, catalog);
    }

    private static boolean isLocalisableDefined(org.open4goods.model.Localisable<String, String> value) {
        return value != null && !value.isEmpty();
    }

    private static boolean isCollectionDefined(Collection<?> values) {
        return values != null && !values.isEmpty();
    }

    private static void assertParticipatingScoresAreWeighted(VerticalConfig config, String sourceName, Set<String> weights) {
        List<String> targetingImpactScore = config.getAttributesConfig().getConfigs().stream()
            .filter(attribute -> attribute.getParticipateInScores() != null
                && attribute.getParticipateInScores().contains("ECOSCORE"))
            .map(AttributeConfig::getKey)
            .toList();

        assertThat(targetingImpactScore)
            .as("ECOSCORE is computed from criteriasPonderation and cannot be a composite (%s)", sourceName)
            .isEmpty();

        Collection<String> availableImpactScoreCriterias = config.getAvailableImpactScoreCriterias();
        if (availableImpactScoreCriterias == null || availableImpactScoreCriterias.isEmpty()) {
            return;
        }

        List<String> missing = config.getAttributesConfig().getConfigs().stream()
            .filter(AttributeConfig::isAsScore)
            .filter(attribute -> attribute.getParticipateInScores() != null && !attribute.getParticipateInScores().isEmpty())
            .map(AttributeConfig::getKey)
            .filter(availableImpactScoreCriterias::contains)
            .filter(key -> !weights.contains(key))
            .toList();

        assertThat(missing)
            .as("Participating scores must have ponderation defined in impactScoreConfig (%s)", sourceName)
            .isEmpty();
    }

    /** GOU-5238, GOU-4380: the Belgian and Austrian prices come from the default configuration, the French one stays as it was. */
    @Test
    void electricityPriceIsSetByMarket() {
        VerticalConfig tv = verticalsConfigService.getConfigById("tv");

        assertThat(tv.kwhCost(Market.FR)).isEqualTo(0.194);
        assertThat(tv.usageCostFactor(Market.FR)).isEqualTo(1.0);
        assertThat(tv.kwhCost(Market.BE)).isEqualTo(0.3575);
        assertThat(tv.usageCostFactor(Market.BE)).isCloseTo(0.3575 / 0.194, within(1e-9));
        assertThat(tv.kwhCost(Market.AT)).isEqualTo(0.326);
        assertThat(tv.usageCostFactor(Market.AT)).isCloseTo(0.326 / 0.194, within(1e-9));
    }

    /**
     * GOU-5238: every audit has its Belgian texts, and no text shown in Belgium presents France as the market. The
     * French index may be cited, named as French.
     */
    @Test
    void everyAuditHasItsBelgianTexts() {
        List<VerticalConfig> audited = scoredVerticals().stream()
            .filter(config -> config.getImpactScoreConfig().getAiResult() != null).toList();
        assertThat(audited).isNotEmpty();

        for (VerticalConfig config : audited) {
            ImpactScoreConfig impactScore = config.getImpactScoreConfig();
            ImpactScoreAuditTexts belgian = impactScore.getAuditTextsByEdition().get("fr-BE");
            assertThat(belgian).as(config.getId()).isNotNull();
            assertThat(belgian.geoScope()).as(config.getId()).isEqualTo("UE/Belgique");

            ImpactScoreAiResult audit = impactScore.getAiResult();
            Set<String> criteria = audit.getCriteriaWeights().stream().map(c -> c.criterion)
                .collect(Collectors.toSet());
            assertThat(criteria).as(config.getId()).containsAll(belgian.rationales().keySet());

            List<String> shown = new ArrayList<>();
            audit.getCriteriaWeights().forEach(c -> shown.add(belgian.rationales().getOrDefault(c.criterion,
                c.rationale)));
            shown.add(Objects.requireNonNullElse(belgian.whatItMeansForUsers(), audit.getPositioning().whatItMeansForUsers));
            shown.add(Objects.requireNonNullElse(belgian.whyRelativeIsStillUseful(),
                audit.getGapAnalysis().whyRelativeIsStillUseful));
            shown.add(Objects.requireNonNullElse(audit.getGapAnalysis().whatIsMissingVsFullLca, ""));
            shown.addAll(Objects.requireNonNullElse(audit.getGapAnalysis().mitigations, List.of()));
            assertThat(shown).as(config.getId()).noneMatch(text -> text.contains("France"));
        }
    }

    /**
     * GOU-4380: every audit has all its texts in German, with the sources cited by the shared text, and none presents
     * France as the market.
     */
    @Test
    void everyAuditIsCompleteInGerman() {
        for (VerticalConfig config : scoredVerticals()) {
            ImpactScoreAiResult audit = config.getImpactScoreConfig().getAiResult();
            if (audit == null) {
                continue;
            }
            ImpactScoreAuditTexts german = config.getImpactScoreConfig().getAuditTextsByEdition().get("de-AT");
            assertThat(german).as(config.getId()).isNotNull();
            assertThat(german.geoScope()).as(config.getId()).isEqualTo("EU/Österreich");
            assertThat(german.isComplete(audit.getCriteriaWeights().stream().map(c -> c.criterion).toList()))
                .as(config.getId()).isTrue();
            assertThat(german.rationales()).as(config.getId()).hasSameSizeAs(audit.getCriteriaWeights());
            assertThat(german.mitigations()).as(config.getId()).hasSameSizeAs(audit.getGapAnalysis().mitigations);

            audit.getCriteriaWeights().forEach(c -> assertThat(citedSources(german.rationales().get(c.criterion)))
                .as("%s %s", config.getId(), c.criterion).isEqualTo(citedSources(c.rationale)));
            assertThat(Stream.concat(german.rationales().values().stream(),
                    Stream.of(german.whatItMeansForUsers(), german.whyRelativeIsStillUseful())))
                .as(config.getId()).noneMatch(text -> text.contains("France") || text.contains("Frankreich"));
        }
    }

    /**
     * GOU-5825: a {@code v3.criteriaRationales} block of the wrong shape (a text where a table is expected) makes the
     * loader drop the whole ImpactScore configuration of the vertical, methodology 2 included, with one line in the
     * logs. Each shipped block is read here as the loader reads it, and a wrong one names its file and the shape.
     */
    @Test
    void everyCriteriaRationalesBlockHasTheShapeTheLoaderReads() throws Exception {
        Resource[] impactScores = new PathMatchingResourcePatternResolver()
            .getResources("classpath:/verticals/impactscores/*.yml");
        assertThat(impactScores).isNotEmpty();
        for (Resource resource : impactScores) {
            try (InputStream inputStream = resource.getInputStream()) {
                Map<?, ?> file = new SerialisationService().getYamlMapper().readValue(inputStream, Map.class);
                Object v3 = file == null ? null : file.get("v3");
                Object block = v3 instanceof Map<?, ?> map ? map.get("criteriaRationales") : null;
                assertThat(criteriaRationalesShapeError(resource.getFilename(), block)).isNull();
            }
        }

        // The check itself, on the mistakes it is there for
        assertThat(criteriaRationalesShapeError("tv.yml", null)).as("no block").isNull();
        assertThat(criteriaRationalesShapeError("tv.yml", Map.of("WARRANTY", Map.of(
                "sentence", Map.of("fr", "Le fabricant s'engage plus longtemps."),
                "sources", List.of(Map.of("title", "Directive (UE) 2019/771", "url", "https://example.org/771"))))))
            .as("the documented shape").isNull();
        assertThat(criteriaRationalesShapeError("tv.yml", "Le fabricant s'engage plus longtemps."))
            .as("a text instead of the table of criteria")
            .startsWith("v3.criteriaRationales of impactscores/tv.yml cannot be read")
            .contains("CRITERION: {sentence: {fr: text}, sources: [{title: text, url: text}]}")
            .contains("drops the whole ImpactScore configuration");
        assertThat(criteriaRationalesShapeError("tv.yml", Map.of("WARRANTY", "Le fabricant s'engage plus longtemps.")))
            .as("a text instead of the table of a criterion").contains("cannot be read");
        assertThat(criteriaRationalesShapeError("tv.yml", Map.of("WARRANTY", Map.of("sentence", "Le fabricant."))))
            .as("a sentence without its language").contains("cannot be read");
        assertThat(criteriaRationalesShapeError("tv.yml", Map.of("WARRANTY", Map.of("sources", "https://example.org"))))
            .as("an address instead of the list of sources").contains("cannot be read");
    }

    /**
     * @param file  name of the ImpactScore file
     * @param block its raw {@code v3.criteriaRationales}, {@code null} when it has none
     * @return {@code null} when the loader reads the block, else what to fix
     */
    private static String criteriaRationalesShapeError(String file, Object block) {
        if (block == null) {
            return null;
        }
        try {
            new SerialisationService().getYamlMapper().convertValue(block,
                new TypeReference<Map<String, ImpactScoreCriterionRationale>>() { });
            return null;
        } catch (RuntimeException e) {
            return "v3.criteriaRationales of impactscores/" + file + " cannot be read: expected "
                + "`CRITERION: {sentence: {fr: text}, sources: [{title: text, url: text}]}`. As it is, the loader "
                + "drops the whole ImpactScore configuration of the vertical. " + e.getMessage();
        }
    }

    private static Set<String> citedSources(String text) {
        return Pattern.compile("\\[S\\d+]").matcher(text).results().map(MatchResult::group)
            .collect(Collectors.toSet());
    }
}
