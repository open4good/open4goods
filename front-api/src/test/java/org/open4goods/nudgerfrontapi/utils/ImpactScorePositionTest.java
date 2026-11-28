package org.open4goods.nudgerfrontapi.utils;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * Position share and percent of {@link ImpactScorePosition} (design {@code docs/impactscore/v2-design.md}, 2.4).
 */
class ImpactScorePositionTest {

    @Test
    void percentIsRoundedDownOnIntegers() {
        assertThat(ImpactScorePosition.betterThanPercent(1135, 1266)).isEqualTo(89);
        assertThat(ImpactScorePosition.betterThanPercent(1139, 1266)).isEqualTo(90);
        assertThat(ImpactScorePosition.betterThanPercent(29, 101)).isEqualTo(29);
        assertThat(ImpactScorePosition.betterThanPercent(57, 101)).isEqualTo(57);
    }

    @Test
    void bestAndWorstProductsAreAtTheBounds() {
        assertThat(ImpactScorePosition.betterThanPercent(1265, 1266)).isEqualTo(100);
        assertThat(ImpactScorePosition.betterThanPercent(0, 1266)).isZero();
        assertThat(ImpactScorePosition.betterThan(1265, 1266)).isEqualTo(1.0);
        assertThat(ImpactScorePosition.betterThan(0, 1266)).isZero();
    }

    @Test
    void outOfRangeRanksAreClamped() {
        assertThat(ImpactScorePosition.betterThanPercent(-1, 10)).isZero();
        assertThat(ImpactScorePosition.betterThanPercent(20, 10)).isEqualTo(100);
        assertThat(ImpactScorePosition.betterThan(20, 10)).isEqualTo(1.0);
    }

    @Test
    void aProductAloneHasNoShare() {
        assertThat(ImpactScorePosition.betterThanPercent(0, 1)).isNull();
        assertThat(ImpactScorePosition.betterThan(0, 1)).isNull();
        assertThat(ImpactScorePosition.betterThanPercent(0, 0)).isNull();
    }

    @Test
    void theShareAndThePercentAgreeOnTheLabelThresholds() {
        // Thresholds of the verticals' positionLabels; every cohort up to 1500 rated products
        java.util.List<String> disagreements = new java.util.ArrayList<>();
        for (int count = 2; count <= 1500; count++) {
            for (int worse = 0; worse < count; worse++) {
                double share = ImpactScorePosition.betterThan(worse, count);
                int percent = ImpactScorePosition.betterThanPercent(worse, count);
                for (int threshold : new int[] { 10, 50, 90 }) {
                    if ((percent >= threshold) != (share >= threshold / 100.0)) {
                        disagreements.add(worse + "/" + count + "@" + threshold);
                    }
                }
            }
        }
        assertThat(disagreements).isEmpty();
    }
}
