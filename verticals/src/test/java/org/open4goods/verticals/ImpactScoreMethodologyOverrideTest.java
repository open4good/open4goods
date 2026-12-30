package org.open4goods.verticals;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.mockito.Mockito.mock;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.open4goods.services.serialisation.service.SerialisationService;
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
        assertThatThrownBy(() -> ImpactScoreMethodology.parseOverrides("tv:3"))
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
                .filter(impactScore -> impactScore.isV2Active())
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
        assertThatThrownBy(() -> load("tv:3")).isInstanceOf(IllegalStateException.class);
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
}
