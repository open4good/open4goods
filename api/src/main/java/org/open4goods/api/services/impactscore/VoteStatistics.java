package org.open4goods.api.services.impactscore;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Statistics of a weights vote (GOU-5819): per criterion, the median and the interquartile range of the accepted
 * proposals; the share of weight moved between two runs of the same model and between two models.
 *
 * @param criteria       per criterion, its spread over the accepted proposals
 * @param medianWeights  the medians rescaled to a sum of 1, the candidate matrix of the vote
 * @param withinModel    per model, the mean share of weight moved between two of its runs (null under two runs)
 * @param betweenModels  the mean share of weight moved between two runs of different models (null under two models)
 * @param movedVsActive  the share of weight moved from the active matrix to {@code medianWeights}
 * @param counts         per model, the number of accepted, rejected and incomplete runs
 */
public record VoteStatistics(Map<String, CriterionSpread> criteria, Map<String, Double> medianWeights,
        Map<String, Double> withinModel, Double betweenModels, Double movedVsActive,
        Map<String, Map<WeightsProposal.Status, Integer>> counts) {

    /**
     * @param n      accepted proposals
     * @param median median weight
     * @param q1     first quartile
     * @param q3     third quartile
     * @param iqr    {@code q3 - q1}
     * @param min    lowest weight
     * @param max    highest weight
     */
    public record CriterionSpread(int n, double median, double q1, double q3, double iqr, double min, double max) {
    }

    /**
     * @param proposals all the proposals of the vote, accepted or not
     * @param criteria  the criteria of the vote
     * @param active    the active matrix (product criteria)
     * @return the statistics of the accepted proposals
     */
    public static VoteStatistics of(Collection<WeightsProposal> proposals, Set<String> criteria,
            Map<String, Double> active) {
        Map<String, Map<WeightsProposal.Status, Integer>> counts = new LinkedHashMap<>();
        Map<String, List<Map<String, Double>>> byModel = new LinkedHashMap<>();
        for (WeightsProposal proposal : proposals) {
            counts.computeIfAbsent(proposal.modelSpec(), k -> new LinkedHashMap<>())
                    .merge(proposal.status(), 1, Integer::sum);
            if (proposal.status() == WeightsProposal.Status.ACCEPTED) {
                byModel.computeIfAbsent(proposal.modelSpec(), k -> new ArrayList<>()).add(proposal.weights());
            }
        }
        List<Map<String, Double>> accepted = byModel.values().stream().flatMap(List::stream).toList();
        Map<String, CriterionSpread> spreads = new LinkedHashMap<>();
        Map<String, Double> medians = new LinkedHashMap<>();
        for (String key : criteria) {
            double[] values = accepted.stream().mapToDouble(w -> w.getOrDefault(key, 0.0)).sorted().toArray();
            if (values.length == 0) {
                continue;
            }
            double q1 = quantile(values, 0.25);
            double q3 = quantile(values, 0.75);
            double median = quantile(values, 0.5);
            spreads.put(key, new CriterionSpread(values.length, median, q1, q3, q3 - q1, values[0],
                    values[values.length - 1]));
            medians.put(key, median);
        }
        double medianSum = medians.values().stream().mapToDouble(Double::doubleValue).sum();
        if (medianSum > 0) {
            medians.replaceAll((k, v) -> v / medianSum);
        }
        Map<String, Double> within = new LinkedHashMap<>();
        byModel.forEach((model, runs) -> within.put(model, meanMoved(runs)));
        Double between = null;
        List<Double> cross = new ArrayList<>();
        List<String> models = new ArrayList<>(byModel.keySet());
        for (int i = 0; i < models.size(); i++) {
            for (int j = i + 1; j < models.size(); j++) {
                for (Map<String, Double> a : byModel.get(models.get(i))) {
                    for (Map<String, Double> b : byModel.get(models.get(j))) {
                        cross.add(moved(a, b, criteria));
                    }
                }
            }
        }
        if (!cross.isEmpty()) {
            between = cross.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        }
        Double vsActive = medians.isEmpty() ? null : moved(medians, active, criteria);
        return new VoteStatistics(spreads, medians, within, between, vsActive, counts);
    }

    /**
     * The share of weight moved from one matrix to another: half the sum of the absolute gaps, between 0 (same
     * matrix) and 1 (no common weight).
     */
    static double moved(Map<String, Double> a, Map<String, Double> b, Set<String> criteria) {
        double gap = 0;
        for (String key : criteria) {
            gap += Math.abs(a.getOrDefault(key, 0.0) - b.getOrDefault(key, 0.0));
        }
        return gap / 2;
    }

    private static Double meanMoved(List<Map<String, Double>> runs) {
        List<Double> values = new ArrayList<>();
        for (int i = 0; i < runs.size(); i++) {
            for (int j = i + 1; j < runs.size(); j++) {
                Set<String> keys = new java.util.LinkedHashSet<>(runs.get(i).keySet());
                keys.addAll(runs.get(j).keySet());
                values.add(moved(runs.get(i), runs.get(j), keys));
            }
        }
        return values.isEmpty() ? null : values.stream().mapToDouble(Double::doubleValue).average().orElse(0);
    }

    /** Linear interpolation between the closest ranks (type 7, the R and NumPy default). */
    static double quantile(double[] sorted, double p) {
        double rank = p * (sorted.length - 1);
        int low = (int) Math.floor(rank);
        int high = (int) Math.ceil(rank);
        return sorted[low] + (rank - low) * (sorted[high] - sorted[low]);
    }
}
