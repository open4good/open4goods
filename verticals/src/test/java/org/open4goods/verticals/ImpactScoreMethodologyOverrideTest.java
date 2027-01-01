package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.model.vertical.ImpactScoreLowValueRule;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

/**
 * GOU-1882: the environment override {@code impactscore.methodology-version-overrides} (design
 * {@code docs/impactscore/v2-design.md}, section 5.2), parsed and applied at load time.
 */
class ImpactScoreMethodologyOverrideTest {

    private static VerticalsConfigService load(String overrides) {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver(), overrides);
    }

    @Test
    void blankOrNoneForcesNothing() {
        assertThat(ImpactScoreMethodology.parseOverrides(null)).isEmpty();
        assertThat(ImpactScoreMethodology.parseOverrides("  ")).isEmpty();
        assertThat(ImpactScoreMethodology.parseOverrides("none")).isEmpty();
    }

    @Test
    void pairsAreParsed() {
        assertThat(ImpactScoreMethodology.parseOverrides(" tv:2 , oven:1 ")).containsExactly(
                Map.entry("tv", 2), Map.entry("oven", 1));
    }

    @Test
    void malformedOverridesAreRefused() {
        assertThatThrownBy(() -> ImpactScoreMethodology.parseOverrides("tv")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ImpactScoreMethodology.parseOverrides("tv:")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ImpactScoreMethodology.parseOverrides("tv:two")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ImpactScoreMethodology.parseOverrides("tv:4"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("not one of");
        assertThatThrownBy(() -> ImpactScoreMethodology.parseOverrides("tv:0")).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> ImpactScoreMethodology.parseOverrides("tv:1,tv:2"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("twice");
    }

    @Test
    void versionOneOverrideIsApplied() {
        // Documented rollback of wave 3 (GOU-3799): tv:1 brings the V1 matrix back
        VerticalsConfigService service = load("tv:1");
        var impactScore = service.getConfigById("tv").getImpactScoreConfig();
        assertThat(impactScore.getMethodologyVersionOverride()).isEqualTo(1);
        assertThat(impactScore.effectiveMethodologyVersion()).isEqualTo(1);
        assertThat(impactScore.activeCriteriasPonderation()).isEqualTo(impactScore.getCriteriasPonderation())
                .containsKey("DATA_QUALITY");
        assertThat(impactScore.getMethodologyRevision()).isNotEqualTo(
                load(null).getConfigById("tv").getImpactScoreConfig().getMethodologyRevision());
    }

    @Test
    void versionTwoOverrideSelectsTheV2Block() {
        // Since GOU-1880 every vertical has a v2 block; without one, forcing V2 is refused
        // (VerticalYamlValidationTest.versionTwoWithoutV2BlockIsRefused)
        var impactScore = load("tv:2").getConfigById("tv").getImpactScoreConfig();
        assertThat(impactScore.effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(impactScore.activeCriteriasPonderation()).isEqualTo(impactScore.getV2().getCriteriasPonderation())
                .doesNotContainKey("DATA_QUALITY");
        // TVs are in V2 by configuration since wave 3 (GOU-3799): forcing V2 changes nothing
        assertThat(impactScore.getMethodologyRevision()).isEqualTo(
                load(null).getConfigById("tv").getImpactScoreConfig().getMethodologyRevision())
                .isNotEqualTo(load("tv:1").getConfigById("tv").getImpactScoreConfig().getMethodologyRevision());
    }

    @Test
    void brandCriteriaVerticalsAreParsed() {
        // GOU-4408: one parser for the api and front-api
        assertThat(ImpactScoreMethodology.parseBrandCriteriaVerticals(null)).isEmpty();
        assertThat(ImpactScoreMethodology.parseBrandCriteriaVerticals(" ")).isEmpty();
        assertThat(ImpactScoreMethodology.parseBrandCriteriaVerticals("None")).isEmpty();
        assertThat(ImpactScoreMethodology.parseBrandCriteriaVerticals(" refrigerator, ,oven ")).containsExactly(
                "refrigerator", "oven");
    }

    @Test
    void brandCriteriaEnterOnlyTheV2MatrixOfTheListedVerticals() {
        // GOU-4406: impactscore.brand-reliability-verticals; empty, every vertical keeps the matrix of its file
        VerticalsConfigService off = load(null);
        off.getConfigsWithoutDefault().stream().map(vertical -> vertical.getImpactScoreConfig())
                .filter(impactScore -> impactScore.isAtLeastV2())
                .forEach(impactScore -> assertThat(impactScore.activeCriteriasPonderation())
                        .isSameAs(impactScore.getV2().getCriteriasPonderation()).doesNotContainKey("BRAND_RELIABILITY"));

        VerticalsConfigService on = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver(), null,
                Set.of("refrigerator", "air-conditioner"));
        var refrigerator = on.getConfigById("refrigerator").getImpactScoreConfig();
        assertThat(refrigerator.activeCriteriasPonderation()).containsEntry("BRAND_RELIABILITY", 0.05)
                .containsEntry("CLASSE_ENERGY", 0.6470588 * 0.95);
        assertThat(refrigerator.activeCriteriasPonderation().values().stream().mapToDouble(Double::doubleValue).sum())
                .isCloseTo(1.0, within(1e-6));
        assertThat(refrigerator.getMethodologyRevision())
                .isNotEqualTo(off.getConfigById("refrigerator").getImpactScoreConfig().getMethodologyRevision());
        for (String unchanged : List.of("air-conditioner", "tv")) {
            // air-conditioner: weight 0 until its family is checked; tv: not listed
            assertThat(on.getConfigById(unchanged).getImpactScoreConfig().getMethodologyRevision()).as(unchanged)
                    .isEqualTo(off.getConfigById(unchanged).getImpactScoreConfig().getMethodologyRevision());
        }
        assertThatThrownBy(() -> new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver(), null, Set.of("not-a-vertical")))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("brand-reliability-verticals");
    }

    @Test
    void placesAreReservedOnlyInTheListedVerticals() {
        // GOU-5744: impactscore.reserved-places-verticals; empty, no vertical reserves its first places
        VerticalsConfigService off = load(null);
        assertThat(off.getConfigsWithoutDefault()).allSatisfy(vertical ->
                assertThat(vertical.getImpactScoreConfig().reservedPlaces()).as(vertical.getId()).isNull());

        VerticalsConfigService on = loadReserving("tv:2", Set.of("tv", "oven"));
        var tv = on.getConfigById("tv").getImpactScoreConfig();
        assertThat(tv.reservedPlaces().getPlaces()).isEqualTo(10);
        assertThat(tv.reservedPlaces().getMinRealWeightCoverage()).isEqualTo(0.80);
        assertThat(on.getConfigById("refrigerator").getImpactScoreConfig().reservedPlaces()).isNull();
        // The order changes, no score does: the stored scores stay those of the current methodology
        assertThat(tv.getMethodologyRevision())
                .isEqualTo(off.getConfigById("tv").getImpactScoreConfig().getMethodologyRevision());
        // V1 has no coverage to compare
        assertThat(loadReserving("tv:1", Set.of("tv")).getConfigById("tv").getImpactScoreConfig().reservedPlaces()).isNull();

        // An hourly consumption EPREL does not give keeps the split air conditioners below the threshold
        for (String refused : List.of("air-conditioner", "not-a-vertical")) {
            assertThatThrownBy(() -> loadReserving(null, Set.of(refused))).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("reserved-places-verticals").hasMessageContaining(refused);
        }
    }

    @Test
    void productsWithoutOffersAreScoredOnlyInTheListedVerticalsInVersionThree() {
        // GOU-5820: impactscore.score-without-offers-verticals; empty, no vertical scores them
        assertThat(load(null).getConfigsWithoutDefault()).allSatisfy(vertical ->
                assertThat(vertical.getImpactScoreConfig().isScoredWithoutOffers()).as(vertical.getId()).isFalse());

        VerticalsConfigService on = loadScoringWithoutOffers("tv:3,oven:3", Set.of("tv"));
        var tv = on.getConfigById("tv").getImpactScoreConfig();
        assertThat(tv.isScoredWithoutOffers()).isTrue();
        assertThat(tv.requiredRevisionWithoutOffers()).isNull();
        var oven = on.getConfigById("oven").getImpactScoreConfig();
        assertThat(oven.isScoredWithoutOffers()).isFalse();
        assertThat(oven.requiredRevisionWithoutOffers()).as("shown until the batch, listed or not").isNull();
        // Neither the matrix nor the scale changes
        var off = loadScoringWithoutOffers("tv:3", Set.of()).getConfigById("tv").getImpactScoreConfig();
        assertThat(tv.getMethodologyRevision()).isEqualTo(off.getMethodologyRevision());
        assertThat(tv.getScaleRevision()).isEqualTo(off.getScaleRevision());

        // In version 2 the score would depend on the products of the batch: refused, as an unknown id
        for (String refused : List.of("oven", "not-a-vertical")) {
            assertThatThrownBy(() -> loadScoringWithoutOffers("tv:3", Set.of("tv", refused)))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("score-without-offers-verticals")
                    .hasMessageContaining(refused);
        }
    }

    private static VerticalsConfigService loadScoringWithoutOffers(String overrides, Set<String> verticals) {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver(), overrides, Set.of(), Set.of(), verticals, true);
    }

    private static VerticalsConfigService loadReserving(String overrides, Set<String> verticals) {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver(), overrides, Set.of(), verticals);
    }

    @Test
    void unknownVerticalFailsTheStartup() {
        assertThatThrownBy(() -> load("not-a-vertical:1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("not-a-vertical");
    }

    @Test
    void outOfRangeVersionFailsTheStartup() {
        assertThatThrownBy(() -> load("tv:4")).isInstanceOf(IllegalStateException.class);
    }

    @Test
    void versionThreeStartsOnlyWithAScaleGeneratedFromProduction() {
        // GOU-5820: the shipped scales come from the open data, so no environment can switch a vertical on them
        List<String> rated = load(null).getConfigsWithoutDefault().stream().map(VerticalConfig::getId)
                .filter(id -> !Set.of("laptop", "monitor", "tablet").contains(id)).sorted().toList();
        assertThat(rated).hasSize(9);
        for (String id : rated) {
            assertThatThrownBy(() -> load(id + ":3")).as(id).isInstanceOf(IllegalStateException.class)
                    .hasMessageEndingWith("is unusable: the scale is provisional: generate it from a production export");
        }
        assertThatThrownBy(() -> load("laptop:3")).as("not enough known values for a scale")
                .hasMessageContaining("requires the scale file scales/laptop.v3.yml");
        // GOU-5623, GOU-5916: no rated product yet, so neither a v3 matrix nor a scale
        for (String id : List.of("monitor", "tablet")) {
            assertThatThrownBy(() -> load(id + ":3")).isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining(id);
        }

        // A simulation or a test accepts them: each file is complete for its matrix
        VerticalsConfigService simulation = new VerticalsConfigService(new SerialisationService(),
                mock(GoogleTaxonomyService.class), new PathMatchingResourcePatternResolver(),
                String.join(":3,", rated) + ":3", Set.of(), Set.of(), true);
        for (String id : rated) {
            var config = simulation.getConfigById(id).getImpactScoreConfig();
            assertThat(config.effectiveMethodologyVersion()).as(id).isEqualTo(3);
            assertThat(config.getScale().getCriteria()).as(id)
                    .containsOnlyKeys(config.activeCriteriasPonderation().keySet().toArray(String[]::new));
            assertThat(config.getScaleRevision()).as(id).matches("[0-9a-f]{8}");
        }
    }

    @Test
    void waveOneVerticalsAreInVersionTwo() {
        VerticalsConfigService service = load(null);
        var fridge = service.getConfigById("refrigerator").getImpactScoreConfig();
        var dishwasher = service.getConfigById("dishwasher").getImpactScoreConfig();
        assertThat(fridge.effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(dishwasher.effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(fridge.isEprelRequired()).isFalse();
        assertThat(dishwasher.isEprelRequired()).isTrue();
        assertThat(service.getConfigById("tv").getImpactScoreConfig().effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(load("dishwasher:1").getConfigById("dishwasher").getImpactScoreConfig()
                .effectiveMethodologyVersion()).isEqualTo(1);
    }

    private static final String SCALES = "classpath:/verticals/impactscores/scales/";

    /** The shipped resources, the given ones replacing or completing them, and every scale file asked for. */
    private static final class Resources extends PathMatchingResourcePatternResolver {
        private final Map<String, String> replaced;
        private final List<String> scalesRead = new ArrayList<>();

        private Resources(Map<String, String> replaced) {
            this.replaced = replaced;
        }

        @Override
        public Resource getResource(String location) {
            if (location.startsWith(SCALES)) {
                scalesRead.add(location.substring(SCALES.length()));
            }
            String content = replaced.get(location);
            return content == null ? super.getResource(location) : named(location, content);
        }

        @Override
        public Resource[] getResources(String locationPattern) throws IOException {
            Resource[] resources = super.getResources(locationPattern);
            if (locationPattern.endsWith("/verticals/impactscores/*.yml")) {
                for (int i = 0; i < resources.length; i++) {
                    String added = replaced.get(resources[i].getFilename());
                    if (added != null) {
                        // The v3 block is the last one of a file: the given one replaces it
                        resources[i] = named(resources[i].getFilename(), resources[i]
                                .getContentAsString(StandardCharsets.UTF_8).split("(?m)^v3:", 2)[0] + added);
                    }
                }
            }
            return resources;
        }

        private static Resource named(String name, String content) {
            return new ByteArrayResource(content.getBytes(StandardCharsets.UTF_8)) {
                @Override
                public String getFilename() {
                    return name;
                }
            };
        }
    }

    private static VerticalsConfigService loadFrom(Resources resources) {
        return new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class), resources);
    }

    @Test
    void dormantV3BlockReadsNoScaleAndLeavesVersionTwoUnchanged() {
        // GOU-5820: merged dark, even invalid (weights not summing to 1), the block does not stop the startup
        Resources resources = new Resources(Map.of("tv.yml", """

                v3:
                  criteriasPonderation: {WARRANTY: 0.4, DIAGONALE_POUCES: 0.2}
                  criteriaValueTables:
                    DIAGONALE_POUCES: {source: DISPLAY_TECHNOLOGY, values: {LCD: 1, OLED: 0}}
                  notApplicable:
                    - {criterion: WARRANTY, attribute: TYPE, values: [OTHER]}
                """));
        var tv = loadFrom(resources).getConfigById("tv").getImpactScoreConfig();
        var shipped = load(null).getConfigById("tv").getImpactScoreConfig();

        assertThat(tv.getV3().getCriteriasPonderation()).as("the block is read").containsEntry("WARRANTY", 0.4);
        assertThat(tv.getV3().getNotApplicable()).singleElement()
                .satisfies(rule -> assertThat(rule.getValues()).containsExactly("OTHER"));
        assertThat(resources.scalesRead).as("with version 3 off, no scale file is needed").isEmpty();
        assertThat(tv.effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(tv.getMethodologyRevision()).isEqualTo(shipped.getMethodologyRevision());
        assertThat(tv.activeCriteriasPonderation()).isEqualTo(shipped.activeCriteriasPonderation());
        assertThat(tv.getScale()).isNull();
        assertThat(tv.getScaleRevision()).isNull();
    }

    @Test
    void emptyDormantV3BlockDoesNotStopTheStartup() {
        // Neither a matrix nor a rule filled in: a validation error, never an exception
        var tv = loadFrom(new Resources(Map.of("tv.yml", """

                v3:
                  criteriasPonderation:
                  criteriaScoring:
                    WARRANTY: {}
                  criteriaValueTables:
                    WARRANTY: {}
                  notApplicable:
                    - {attribute: TYPE, values: [OTHER]}
                    -
                """))).getConfigById("tv");

        assertThat(tv.getImpactScoreConfig().effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(ImpactScoreMethodology.validate(tv.getImpactScoreConfig(), tv)).contains(
                "v3.criteriasPonderation is empty", "v3.criteriaScoring WARRANTY has no normalization method",
                "v3.criteriaValueTables WARRANTY has no source", "v3.notApplicable has a rule without criterion",
                "v3.notApplicable has an empty rule");
    }

    @Test
    void scaleFileIsReadOrFailsTheStartup() {
        VerticalsConfigService service = loadFrom(new Resources(Map.of(
                SCALES + "tv.v3.yml", """
                        vertical: tv
                        provisional: true
                        source: open data 2026-12-27
                        exportDate: 2026-12-27
                        lowValueRule: P25
                        ratedCount: 1986
                        criteria:
                          WARRANTY: {min: 0.0, max: 5.0, lowValue: 2.0, knownCount: 17}
                        """,
                SCALES + "oven.v3.yml", "vertical: oven\nlowValueRule: MEDIAN\n")));

        ImpactScoreScale scale = service.readScale("tv");
        assertThat(scale.getVertical()).isEqualTo("tv");
        assertThat(scale.getProvisional()).isTrue();
        assertThat(scale.getExportDate()).isEqualTo("2026-12-27");
        assertThat(scale.getLowValueRule()).isEqualTo(ImpactScoreLowValueRule.P25);
        assertThat(scale.getCriteria().get("WARRANTY").getMax()).isEqualTo(5.0);
        assertThat(scale.getCriteria().get("WARRANTY").getLowValue()).isEqualTo(2.0);
        assertThat(service.readScale("laptop")).as("no file").isNull();
        assertThatThrownBy(() -> service.readScale("oven")).as("unknown rule").isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("oven");
    }

    @Test
    void criteriaRationalesAreReadAndNeverStopTheStartupNorChangeARevision() throws IOException {
        // GOU-5825: the shipped v3 block of the televisions, with the reasons of two weights, one of them unusable
        String shipped = new PathMatchingResourcePatternResolver().getResource("classpath:/verticals/impactscores/tv.yml")
                .getContentAsString(StandardCharsets.UTF_8).split("(?m)^v3:", 2)[1].split("(?m)^\\S", 2)[0];
        Resources resources = new Resources(Map.of("tv.yml", "v3:" + shipped + """
                  criteriaRationales:
                    WARRANTY:
                      sentence: {fr: "Le fabricant s'engage plus longtemps sur la tenue de l'appareil."}
                      sources:
                        - title: "Directive (UE) 2019/771"
                          url: "https://eur-lex.europa.eu/eli/dir/2019/771/oj"
                          quote: "Le vendeur répond de tout défaut de conformité"
                          celex: "32019L0771"
                    WEIGHT:
                      sources:
                        - {title: "A page without address"}
                """));

        var dormant = loadFrom(resources).getConfigById("tv").getImpactScoreConfig();
        assertThat(dormant.effectiveMethodologyVersion()).isEqualTo(2);
        assertThat(dormant.getMethodologyRevision())
                .isEqualTo(load(null).getConfigById("tv").getImpactScoreConfig().getMethodologyRevision());
        assertThat(dormant.criterionRationale("WARRANTY")).as("not read before version 3").isNull();

        var written = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                resources, "tv:3", Set.of(), Set.of(), true).getConfigById("tv").getImpactScoreConfig();
        var bare = new VerticalsConfigService(new SerialisationService(), mock(GoogleTaxonomyService.class),
                new PathMatchingResourcePatternResolver(), "tv:3", Set.of(), Set.of(), true).getConfigById("tv")
                .getImpactScoreConfig();
        assertThat(written.getMethodologyRevision()).isEqualTo(bare.getMethodologyRevision());
        assertThat(written.getScaleRevision()).isNotNull().isEqualTo(bare.getScaleRevision());

        var warranty = written.criterionRationale("WARRANTY");
        assertThat(warranty.getSentence()).containsEntry("fr",
                "Le fabricant s'engage plus longtemps sur la tenue de l'appareil.");
        assertThat(warranty.getSources()).singleElement().satisfies(source -> {
            assertThat(source.getTitle()).isEqualTo("Directive (UE) 2019/771");
            assertThat(source.getUrl()).isEqualTo("https://eur-lex.europa.eu/eli/dir/2019/771/oj");
            assertThat(source.getQuote()).isEqualTo("Le vendeur répond de tout défaut de conformité");
            assertThat(source.getCelex()).isEqualTo("32019L0771");
        });

        // A weight without sentence is a warning, never a refusal: the service above started
        assertThat(ImpactScoreMethodology.rationaleWarnings(written))
                .contains("v3.criteriaRationales CLASSE_ENERGY_SDR has no sentence in French",
                        "v3.criteriaRationales BRAND_RELIABILITY has no sentence in French",
                        "v3.criteriaRationales WEIGHT is not weighted above 0 by the v3 block",
                        "v3.criteriaRationales WEIGHT has a source without title or https address")
                .noneMatch(warning -> warning.contains("WARRANTY"));
        assertThat(ImpactScoreMethodology.rationaleWarnings(bare)).as("one per weighted criterion").hasSize(12);
    }
}
