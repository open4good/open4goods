package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.core.io.support.ResourcePatternResolver;

/**
 * Regression tests for specific vertical configuration issues.
 */
class VerticalsConfigServiceRegressionTest {

    private static VerticalsConfigService verticalsConfigService;

    @BeforeAll
    static void setUp() throws Exception {
        SerialisationService serialisationService = new SerialisationService();
        GoogleTaxonomyService googleTaxonomyService = mock(GoogleTaxonomyService.class);
        ResourcePatternResolver resourceResolver = new PathMatchingResourcePatternResolver();

        verticalsConfigService = new VerticalsConfigService(serialisationService, googleTaxonomyService, resourceResolver);
    }

    @Test
    void shouldInheritAsScoreAndNameFromGlobalConfig() {
        // This test verifies that attributes defined in vertical YAMLs without full details
        // correctly inherit 'asScore', 'name', and other properties from the global attributes/*.yml files.
        // Previously, adding 'asScore: true' to the vertical YAML caused the name to be lost.

        checkAttributeInheritance("dishwasher", "WARRANTY");
        checkAttributeInheritance("refrigerator", "WARRANTY");
        checkAttributeInheritance("refrigerator", "REPAIRABILITY_INDEX");
        checkAttributeInheritance("oven", "WARRANTY");
        checkAttributeInheritance("tv", "WARRANTY");
        checkAttributeInheritance("washing-machine", "CLASSE_ENERGY");
        checkAttributeInheritance("washing-machine", "DATA_QUALITY");
    }

    @Test
    void everyVerticalBatchesItsUnclassifiedStock() {
        // GOU-3675: the flag of _default.yml reaches every vertical, so that a category added to a published
        // vertical reaches the products indexed without vertical at the next batch
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .isNotEmpty()
            .allSatisfy(config -> assertThat(config.isBatchUnclassifiedStock())
                .as("batchUnclassifiedStock of " + config.getId())
                .isTrue());
    }

    @Test
    void onlySmartphonesTakeTheEprelRecordModelAsIs() {
        // GOU-4249: turned on for smartphones only; every other vertical keeps the model rules until its own PR
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .isNotEmpty()
            .allSatisfy(config -> assertThat(config.isEprelRecordModelAsIs())
                .as("eprelRecordModelAsIs of " + config.getId())
                .isEqualTo("smartphones".equals(config.getId())));
    }

    @Test
    void onlyCheckedVerticalsListTheMasterPageOfDuplicatesAlone() {
        // GOU-2860, then GOU-5494: a vertical is turned on by its own PR, once its groups have been read
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .filteredOn(config -> config.getMasterCanonical().isEnabled())
            .extracting(VerticalConfig::getId)
            .containsExactlyInAnyOrder("washing-machine", "dishwasher", "tv", "refrigerator");
    }

    @Test
    void onlyLaptopsTakeTheModelFamilyAsModel() {
        // GOU-4688: the families of ModelFamilyRules are laptop families
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .isNotEmpty()
            .allSatisfy(config -> assertThat(config.isModelFamilyAsModelFallback())
                .as("modelFamilyAsModelFallback of " + config.getId())
                .isEqualTo("laptop".equals(config.getId())));
    }

    @Test
    void onlyLaptopsListBrandsWithoutModelReference() {
        // GOU-5187: another brand or vertical needs a reading of its models first
        assertThat(verticalsConfigService.getDefaultConfig().getBrandsWithoutModelReference()).isEmpty();
        assertThat(verticalsConfigService.getConfigsWithoutDefault())
            .isNotEmpty()
            .allSatisfy(config -> assertThat(config.getBrandsWithoutModelReference())
                .as("brandsWithoutModelReference of " + config.getId())
                .containsExactlyInAnyOrderElementsOf(
                    "laptop".equals(config.getId()) ? Set.of("VANWIN", "MICREAR") : Set.of()));
    }

    private void checkAttributeInheritance(String verticalId, String attributeKey) {
        VerticalConfig config = verticalsConfigService.getConfigById(verticalId);
        assertThat(config).as("Config for " + verticalId).isNotNull();

        Optional<AttributeConfig> attr = config.getAttributesConfig().getConfigs().stream()
                .filter(c -> attributeKey.equals(c.getKey()))
                .findFirst();

        assertThat(attr).as("Attribute " + attributeKey + " in " + verticalId).isPresent();
        
        // Verify asScore is true (inherited from global config)
        assertThat(attr.get().isAsScore())
            .as(attributeKey + " should have asScore=true in " + verticalId)
            .isTrue();

        // Verify name is present (inherited from global config)
        // If the merge logic is broken (e.g. by overriding with a partial config), this is often null.
        assertThat(attr.get().getName())
            .as(attributeKey + " name should be present in " + verticalId)
            .isNotNull();
            
        // Verify localized name exists (spot check)
        assertThat(attr.get().getName().get("fr"))
            .as(attributeKey + " FR name should be present in " + verticalId)
            .isNotBlank();
    }


    @Test
    void shouldInheritCompositeScoresFromDefault() {
        VerticalConfig tvConfig = verticalsConfigService.getConfigById("tv");
        assertThat(tvConfig).isNotNull();
        
        assertThat(tvConfig.getCompositeScores())
            .as("TV vertical should inherit composite scores from _default.yml")
            .contains("ECOSCORE");
    }

    @Test
    void shouldInheritGlobalImpactScoreAggregationFromDefault() {
        // The Impact Score (ECOSCORE) histogram/slider scale is defined once in _default.yml and
        // must apply to every vertical, even those declaring their own aggregationConfiguration block.
        for (String verticalId : new String[] {"tv", "smartphones", "dishwasher", "oven"}) {
            VerticalConfig config = verticalsConfigService.getConfigById(verticalId);
            assertThat(config).as("Config for " + verticalId).isNotNull();

            var ecoscore = config.getAggregationConfigurationFor("scores.ECOSCORE.value");
            assertThat(ecoscore)
                .as(verticalId + " should inherit the global ECOSCORE aggregation config")
                .isNotNull();
            assertThat(ecoscore.getInterval())
                .as(verticalId + " ECOSCORE interval should come from _default.yml")
                .isEqualTo(0.2d);

            // Vertical-specific aggregation keys must survive the merge (default + own entries).
            assertThat(config.getAggregationConfiguration())
                .as(verticalId + " should keep its own aggregation keys alongside the inherited one")
                .hasSizeGreaterThan(1);
        }
    }

    @Test
    void shouldLoadExternalSubCategoriesByVerticalId() {
        VerticalConfig dishwasherConfig = verticalsConfigService.getConfigById("dishwasher");
        assertThat(dishwasherConfig).isNotNull();

        assertThat(dishwasherConfig.getSubCategories())
                .as("categories/dishwasher/*.yml files should populate dishwasher sub-categories")
                .anySatisfy(subCategory -> {
                    assertThat(subCategory.getId()).isEqualTo("dishwasher_builtin_60");
                    assertThat(subCategory.getDescription().i18n("fr"))
                            .contains("Comparez les **lave-vaisselles encastrables 60 cm**");
                    assertThat(subCategory.getMetaTitle().i18n("fr"))
                            .isEqualTo("Lave-vaisselle encastrable 60 cm | Nudger");
                    assertThat(subCategory.getMetaDescription().i18n("fr"))
                            .contains("Comparez les lave-vaisselles encastrables");
                    assertThat(subCategory.getHeroBlock()).isNotNull();
                    assertThat(subCategory.getHeroBlock().getTitle().i18n("fr")).isEqualTo("Vérifiez la niche");
                    assertThat(subCategory.getHeroBlock().getMdiIcon()).isEqualTo("mdi-ruler-square");
                    assertThat(subCategory.getReadMore()).isNotNull();
                    assertThat(subCategory.getReadMore().getShortText().i18n("fr"))
                            .contains("contrainte d'installation");
                    assertThat(subCategory.getReadMore().getLongText().i18n("fr"))
                            .contains("consommation");
                    assertThat(subCategory.getActivatedFilters()).hasSize(3);
                });

        assertThat(dishwasherConfig.getSubCategories())
                .as("dishwasher category should expose a sibling sub-category without a hero block")
                .anySatisfy(subCategory -> {
                    assertThat(subCategory.getId()).isEqualTo("dishwasher_freestanding");
                    assertThat(subCategory.getHeroBlock()).isNull();
                    assertThat(subCategory.getReadMore()).isNotNull();
                    assertThat(subCategory.getMetaOpenGraphTitle().i18n("fr"))
                            .isEqualTo("Comparer les lave-vaisselles pose libre");
                    assertThat(subCategory.getActivatedFilters()).hasSize(2);
                });
    }

    /**
     * GOU-2225: sub-categories targeted by the product widgets of the blog
     * articles (spec GOU-2224) load from categories/{vertical}/*.yml.
     */
    @Test
    void shouldLoadBlogWidgetSubCategories() {
        assertSubCategory("tv", "tv_43_inches", "televiseur-43-pouces", "attributes.indexed.DIAGONALE_POUCES.value", "43");
        assertSubCategory("tv", "tv_65_inches", "televiseur-65-pouces", "attributes.indexed.DIAGONALE_POUCES.value", "65");
        assertSubCategory("oven", "oven_pyrolysis", "four-pyrolyse", "attributes.indexed.OVEN_CLEANING_MODE.value", "PYROLYSIS");
        // GOU-4241: widgets of the practical sheet "TV 60 Hz ou 120 Hz".
        assertSubCategory("tv", "tv_60_hz", "televiseur-60-hz", "attributes.indexed.FREQUENCY_RATE.value", "60");
        assertSubCategory("tv", "tv_120_hz", "televiseur-120-hz", "attributes.indexed.FREQUENCY_RATE.value", "120");
        // GOU-4299: widgets of the practical sheet "Smartphone IP68 ou IP54".
        assertSubCategory("smartphones", "smartphones_ip68", "smartphone-ip68", "attributes.indexed.IP_RATING.value", "IP68");
        assertSubCategory("smartphones", "smartphones_ip54", "smartphone-ip54", "attributes.indexed.IP_RATING.value", "IP54");
        // GOU-4485: widgets of the practical sheet "Combien de ports HDMI faut-il sur une TV".
        assertSubCategory("tv", "tv_hdmi_3_ports", "televiseur-3-ports-hdmi", "attributes.indexed.HDMI_PORTS_QUANTITY.value", "3");
        assertSubCategory("tv", "tv_hdmi_4_ports_and_more", "televiseur-4-ports-hdmi-et-plus",
                "attributes.indexed.HDMI_PORTS_QUANTITY.numericValue", "4");
    }

    private void assertSubCategory(String verticalId, String id, String frSlug, String field, String value) {
        VerticalConfig config = verticalsConfigService.getConfigById(verticalId);
        assertThat(config).isNotNull();
        assertThat(config.getSubCategories())
                .as("categories/" + verticalId + "/" + id + ".yml should be loaded")
                .anySatisfy(subCategory -> {
                    assertThat(subCategory.getId()).isEqualTo(id);
                    assertThat(subCategory.getSlug().i18n("fr")).isEqualTo(frSlug);
                    assertThat(subCategory.getActivatedFilters()).singleElement().satisfies(filter -> {
                        assertThat(filter.getField()).isEqualTo(field);
                        assertThat(filter.getValue()).isEqualTo(value);
                    });
                });
    }
    /**
     * GOU-1700, Hoover HLP610BL10UH47 (8059019130255): an aosom.fr row carrying
     * the GTIN is categorised as a shoe-care accessory. The ACCESSOIRE excluding
     * token used to drop the washing-machine vertical matched by darty.com, even
     * though the product EPREL group is washingmachines2019.
     */
    @Test
    void excludingTokenDoesNotDropAVerticalConfirmedByEprel() {
        Map<String, String> categories = new LinkedHashMap<>();
        categories.put("darty.com",
                "GROS ELECTROMENAGER | GROS ELECTROMENAGER>LAVE-LINGE>LAVE-LINGE HUBLOT | LAVE-LINGE | GROS ELECTROMENAGER");
        categories.put("aosom.fr",
                "MAISON ET JARDIN > PRODUITS MENAGERS > ENTRETIEN ET ACCESSOIRES POUR CHAUSSURES > KITS D'ENTRETIEN DE CHAUSSURES");

        assertThat(verticalsConfigService.getVerticalForCategories(categories))
                .as("without EPREL evidence the excluding token still applies")
                .isNull();
        assertThat(verticalsConfigService.getVerticalForCategories(categories, "ovens"))
                .as("an EPREL group of another vertical does not lift the exclusion")
                .isNull();

        VerticalConfig vertical = verticalsConfigService.getVerticalForCategories(categories, "washingmachines2019");
        assertThat(vertical).isNotNull();
        assertThat(vertical.getId()).isEqualTo("washing-machine");
    }

    @Test
    void eprelGroupAloneNeverAssignsAVertical() {
        Map<String, String> categories = new LinkedHashMap<>();
        categories.put("aosom.fr", "MAISON ET JARDIN > MEUBLES");

        assertThat(verticalsConfigService.getVerticalForCategories(categories, "washingmachines2019")).isNull();
        assertThat(verticalsConfigService.isConfirmedByEprel(
                verticalsConfigService.getConfigById("washing-machine"), "washingmachines2019")).isTrue();
        assertThat(verticalsConfigService.isConfirmedByEprel(
                verticalsConfigService.getConfigById("oven"), "washingmachines2019")).isFalse();
        assertThat(verticalsConfigService.isConfirmedByEprel(null, "washingmachines2019")).isFalse();
        assertThat(verticalsConfigService.isConfirmedByEprel(
                verticalsConfigService.getConfigById("washing-machine"), null)).isFalse();
    }
}
