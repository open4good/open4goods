package org.open4goods.api.services.impactscore;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.data.Offset.offset;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

/**
 * Median, interquartile range and share of weight moved of the weights vote (GOU-5819).
 */
class VoteStatisticsTest {

    private static final Set<String> CRITERIA = Set.of("A", "B");

    private static WeightsProposal proposal(String model, WeightsProposal.Status status, double a) {
        return new WeightsProposal("refrigerator", "2026-12-31", 1, status, model, null, "impactscore-generation",
                "f", 2, Map.of(), List.of(), List.of(), Map.of("A", a, "B", 1 - a), List.of(), null, null, null,
                0L, null, null, null);
    }

    @Test
    void spreadAndMovedWeightOfTheAcceptedRuns() {
        List<WeightsProposal> proposals = List.of(
                proposal("GEMINI:g", WeightsProposal.Status.ACCEPTED, 0.6),
                proposal("GEMINI:g", WeightsProposal.Status.ACCEPTED, 0.8),
                proposal("OPEN_AI:o", WeightsProposal.Status.ACCEPTED, 0.4),
                proposal("OPEN_AI:o", WeightsProposal.Status.ACCEPTED, 0.4),
                // A rejected run counts, but carries no weight
                proposal("OPEN_AI:o", WeightsProposal.Status.REJECTED, 0.0));

        VoteStatistics stats = VoteStatistics.of(proposals, CRITERIA, Map.of("A", 0.5, "B", 0.5));

        VoteStatistics.CriterionSpread a = stats.criteria().get("A");
        assertThat(a.n()).isEqualTo(4);
        assertThat(a.median()).isCloseTo(0.5, offset(1e-9));
        // Type 7 quartiles of 0.4 0.4 0.6 0.8
        assertThat(a.q1()).isCloseTo(0.4, offset(1e-9));
        assertThat(a.q3()).isCloseTo(0.65, offset(1e-9));
        assertThat(a.iqr()).isCloseTo(0.25, offset(1e-9));
        assertThat(a.min()).isEqualTo(0.4);
        assertThat(a.max()).isEqualTo(0.8);
        assertThat(stats.medianWeights().values().stream().mapToDouble(Double::doubleValue).sum())
                .isCloseTo(1.0, offset(1e-9));
        assertThat(stats.withinModel().get("GEMINI:g")).isCloseTo(0.2, offset(1e-9));
        assertThat(stats.withinModel().get("OPEN_AI:o")).isZero();
        // Gaps 0.2 and 0.4, twice each: mean 0.3
        assertThat(stats.betweenModels()).isCloseTo(0.3, offset(1e-9));
        assertThat(stats.movedVsActive()).isCloseTo(0.0, offset(1e-9));
        assertThat(stats.counts().get("OPEN_AI:o")).containsEntry(WeightsProposal.Status.ACCEPTED, 2)
                .containsEntry(WeightsProposal.Status.REJECTED, 1);
    }

    @Test
    void noAcceptedRunGivesNoMedian() {
        VoteStatistics stats = VoteStatistics.of(
                List.of(proposal("GEMINI:g", WeightsProposal.Status.INCOMPLETE, 0.5)), CRITERIA, Map.of("A", 1.0));

        assertThat(stats.criteria()).isEmpty();
        assertThat(stats.medianWeights()).isEmpty();
        assertThat(stats.betweenModels()).isNull();
        assertThat(stats.movedVsActive()).isNull();
    }

    @Test
    void movedIsHalfTheSumOfTheGaps() {
        assertThat(VoteStatistics.moved(Map.of("A", 1.0), Map.of("B", 1.0), CRITERIA)).isEqualTo(1.0);
        assertThat(VoteStatistics.moved(Map.of("A", 0.7, "B", 0.3), Map.of("A", 0.5, "B", 0.5), CRITERIA))
                .isCloseTo(0.2, offset(1e-9));
    }
}
