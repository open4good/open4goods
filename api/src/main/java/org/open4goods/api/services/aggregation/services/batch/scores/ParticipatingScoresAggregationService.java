package org.open4goods.api.services.aggregation.services.batch.scores;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.ParticipatingScoreHelper;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;

/**
 * Aggregates scores based on {@code participateInScores} declarations in
 * attribute configurations. The service computes a weighted sum (scaled to 1.0)
 * of participating scores for each aggregate key defined in the vertical.
 *
 * <p>In ImpactScore methodology V2 (design GOU-1878, 2.5) the weights are
 * redistributed over the real participating scores, without threshold, and the
 * aggregate is absent when none of them is real.
 */
public class ParticipatingScoresAggregationService extends AbstractScoreAggregationService {

	private final Map<String, Map<String, Map<String, Double>>> normalizedParticipations = new HashMap<>();
	private final Set<String> loggedMissingParticipatingScores = ConcurrentHashMap.newKeySet();
	private final Set<String> loggedSkippedAggregates = ConcurrentHashMap.newKeySet();

	public ParticipatingScoresAggregationService(Logger logger) {
		super(logger);
	}

	@Override
	public void init(Collection<Product> datas) {
		super.init(datas);
		normalizedParticipations.clear();
		loggedMissingParticipatingScores.clear();
		loggedSkippedAggregates.clear();
	}

	@Override
	public void onProduct(Product data, VerticalConfig vConf) {
		Map<String, Map<String, Double>> aggregates = normalizedParticipations.computeIfAbsent(vConf.getId(),
				key -> ParticipatingScoreHelper.buildNormalizedParticipatingScores(vConf));

		if (aggregates.isEmpty()) {
			return;
		}

		aggregates.forEach((aggregateName, participants) -> handleAggregate(data, aggregateName, participants, vConf));
	}

	private void handleAggregate(Product product, String aggregateName, Map<String, Double> participants, VerticalConfig vConf) {
		Double aggregatedValue = isMethodologyAtLeastV2(vConf)
				? computeV2AggregatedValue(product, participants)
				: computeAggregatedValue(product, participants);
		if (aggregatedValue == null) {
			String logKey = vConf.getId() + ":" + aggregateName;
			if (loggedSkippedAggregates.add(logKey)) {
				dedicatedLogger.warn("Skipping aggregate {} for vertical {} due to missing sub-scores", aggregateName,
						vConf.getId());
			}
			return;
		}

		try {
			incrementCardinality(aggregateName, aggregatedValue, vConf);
		} catch (ValidationException e) {
			dedicatedLogger.warn("Cannot increment cardinality for {}", aggregateName, e);
			return;
		}

		Score score = new Score(aggregateName, aggregatedValue);
		score.setAbsolute(new Cardinality());
		score.getAbsolute().setValue(aggregatedValue);
		score.setAggregates(new HashMap<>(participants));
		product.getScores().put(aggregateName, score);
	}

	/**
	 * V2 aggregate: {@code sum(w x rel) / sum(w)} over the real participating scores (present, not virtual, with a
	 * readable relative value).
	 *
	 * @param product      the product holding the participating scores
	 * @param participants the participating scores and their weights
	 * @return the aggregate, or {@code null} when no participating score is real
	 */
	private Double computeV2AggregatedValue(Product product, Map<String, Double> participants) {
		double weightedSum = 0d;
		double realWeight = 0d;
		for (Map.Entry<String, Double> entry : participants.entrySet()) {
			if (entry.getValue() == null || entry.getValue() <= 0d) {
				continue;
			}
			Score score = product.getScores().get(entry.getKey());
			if (isRealScore(entry.getKey(), score)) {
				weightedSum += resolveRelativeValue(entry.getKey(), score) * entry.getValue();
				realWeight += entry.getValue();
			}
		}
		return realWeight > 0d ? weightedSum / realWeight : null;
	}

	private Double computeAggregatedValue(Product product, Map<String, Double> participants) {
		double aggregateValue = 0d;

		for (Map.Entry<String, Double> entry : participants.entrySet()) {
			String scoreName = entry.getKey();
			Score score = product.getScores().get(scoreName);
			Double relativeValue = null;

			if (score != null) {
				relativeValue = resolveRelativeValue(scoreName, score);
			} else {
				// Fallback to batch average if score mechanism allows it (Virtualization by
				// mean)
				Cardinality batchStats = batchDatas.get(scoreName);
				if (batchStats != null && batchStats.getAvg() != null) {
					try {
						relativeValue = relativize(batchStats.getAvg(), batchStats);
						dedicatedLogger.debug("Using batch average fallback for missing score {} on {}", scoreName,
								product.getId());
					} catch (ValidationException e) {
						dedicatedLogger.warn("Fallback relativization failed for {}", scoreName, e);
					}
				}
			}

			if (relativeValue == null) {
				if (loggedMissingParticipatingScores.add(scoreName)) {
					dedicatedLogger.warn("Missing participating score {}; subsequent products will be logged at DEBUG",
							scoreName);
				} else {
					dedicatedLogger.debug("Missing participating score {} for product {}", scoreName, product.getId());
				}
				return null;
			}

			aggregateValue += relativeValue * entry.getValue();
		}

		return aggregateValue;
	}

}
