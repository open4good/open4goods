package org.open4goods.api.services.aggregation.services.batch.scores;

import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributeComparisonRule;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.ImpactScoreScale;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationMethod;
import org.open4goods.model.vertical.scoring.ScoreNormalizationParams;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.slf4j.Logger;
import org.springframework.beans.BeanUtils;

import org.open4goods.api.services.aggregation.services.batch.scores.normalization.NormalizationContext;
import org.open4goods.api.services.aggregation.services.batch.scores.normalization.NormalizationResult;
import org.open4goods.api.services.aggregation.services.batch.scores.normalization.NormalizationStrategy;
import org.open4goods.api.services.aggregation.services.batch.scores.normalization.NormalizationStrategyFactory;
import org.open4goods.api.services.aggregation.services.batch.scores.normalization.ScaleBounds;

/**
 * Base class for all batch score aggregation services.
 *
 * <p>Manages the full lifecycle:
 * <ol>
 *   <li>{@link #init} — clears per-batch cardinality and frequency maps.</li>
 *   <li>{@link #onProduct} — subclass hook; called once per product.</li>
 *   <li>{@link #done} — generates virtual scores for products missing a score
 *       (methodology V1 only, none in V2), relativises all scores to the
 *       configured scale, ranks products, and records the best/worst product
 *       ids per score.</li>
 * </ol>
 *
 * <p>Subclasses are responsible for calling {@link #incrementCardinality} for
 * each score value they emit so that relative bounds are available in
 * {@code done()}.
 */
public abstract class AbstractScoreAggregationService extends AbstractAggregationService {

        /** Relative cardinality map: key = score name, value = distribution across the batch. */
        protected Map<String, Cardinality> batchDatas = new HashMap<>();

        /** Absolute cardinality map: key = score name, value = raw-value distribution. */
        protected Map<String, Cardinality> absoluteCardinalities = new HashMap<>();

        /** Value-frequency map used by percentile/quantile normalization strategies. */
        protected Map<String, Map<Double, Integer>> valueFrequencies = new HashMap<>();

        /** Normalization applied to each score of the run, recorded by {@link #done} for the scale file (GOU-5818). */
        private final Map<String, AppliedScale> appliedScales = new HashMap<>();

        private final Set<String> legacyScoringLogged = ConcurrentHashMap.newKeySet();

        /** True once {@link #initOutsideCohort} is called: the statistics of the cohort no longer move. */
        private boolean cohortFrozen;

        /**
         * Scores met outside the cohort that no product of the cohort holds: the day has no scale for them, except in V3
         * for those normalised between fixed bounds ({@link #hasScaleWithoutCohort}).
         */
        private final Set<String> unscaledScores = new HashSet<>();

        public AbstractScoreAggregationService(Logger logger) {
                super(logger);
        }


        @Override
        public void init(Collection<Product> datas) {
                super.init(datas);
                batchDatas.clear();
                absoluteCardinalities.clear();
                valueFrequencies.clear();
                appliedScales.clear();
                legacyScoringLogged.clear();
                cohortFrozen = false;
                unscaledScores.clear();
        }

        /**
         * Prepares the scoring of products outside the cohort (rated, without offers), once {@link #done} has run on the
         * cohort: from now on {@link #incrementCardinality} leaves the statistics of the cohort as they are, so these
         * products are measured against the scales of the day without moving them (GOU-5912).
         *
         * @param products the products outside the cohort
         */
        public void initOutsideCohort(Collection<Product> products) {
                cohortFrozen = true;
                unscaledScores.clear();
        }

        /**
         * Normalises the scores of products outside the cohort with the statistics of the cohort, like {@link #done}
         * but without ranking. A score no product of the cohort holds is removed when it has no scale this day.
         *
         * @param products the products outside the cohort, after {@code onProduct}
         * @param vConf    the vertical configuration
         */
        public void doneOutsideCohort(Collection<Product> products, VerticalConfig vConf) {
                for (Product product : products) {
                        product.getScores().keySet().removeAll(unscaledScores);
                }
                attachAbsolutes(products, vConf);
                relativizeScores(products, vConf);
        }


        @Override
        public void done(Collection<Product> datas, VerticalConfig vConf) {
                super.done(datas, vConf);

                dedicatedLogger.info("{} -> Scores relativisation for {} products", this.getClass().getSimpleName(), datas.size());

                attachAbsolutes(datas, vConf);
                relativizeScores(datas, vConf);

		for (String scoreName : batchDatas.keySet()) {
			appliedScales.put(scoreName, appliedScale(scoreName, vConf));
		}

		////////////////////////
		// Setting the ranking and worse / best bags
		////////////////////////

		for (String scoreName : batchDatas.keySet()) {
			// Only rank real, fully relativized scores. Virtual scores are imputed values: ranking them
			// would compare a product with the batch mean, and mix their positions with absolute.count,
			// which only counts real values (rank 0 = lowest, count - 1 = highest).
			final String sn = scoreName;
			List<Product> sorted = datas.stream()
				.filter(p -> {
					Score s = p.getScores().get(sn);
					return s != null && !Boolean.TRUE.equals(s.getVirtual())
							&& s.getRelativ() != null && s.getRelativ().getValue() != null;
				})
				.sorted(rankingOrder(sn, vConf))
				.toList();

			if (sorted.isEmpty()) {
				dedicatedLogger.warn("{} -> No products with a relativized score for '{}', skipping ranking", this.getClass().getSimpleName(), scoreName);
				continue;
			}

			Long worseGtin = sorted.getFirst().getId();
			Long bestGtin = sorted.getLast().getId();

			for (int i = 0 ; i < sorted.size(); i ++ ) {
				Product d = sorted.get(i);
				d.getScores().get(scoreName).setRanking(i);
				d.getScores().get(scoreName).setLowestScoreId(worseGtin);
				d.getScores().get(scoreName).setHighestScoreId(bestGtin);
			}
		}
        }

        /** Gives each score the absolute statistics of the cohort, and a virtual score to the products without one in V1. */
        private void attachAbsolutes(Collection<Product> datas, VerticalConfig vConf) {
                //////////////////////////
                // Virtual scores computing
                // Operated on absolute values
                // In methodology V2 a missing score stays absent: no imputation (design GOU-1878, 2.1)
                //////////////////////////
                boolean imputeMissingScores = imputesMissingScores(vConf);
                for (Product p : datas) {
                        for (String scoreName : absoluteCardinalities.keySet()) {
                                Score s = p.getScores().get(scoreName);
                                Cardinality source = absoluteCardinalities.get(scoreName);
                                Cardinality virtual = new Cardinality(source);
                                if (s == null) {
                                        if (!imputeMissingScores) {
                                                continue;
                                        }

                                        // Need a virtual score
                                        s = new Score(scoreName, source.getAvg());
                                        s.setName(scoreName);
                                        s.setVirtual(true);

                                }
                                virtual.setValue(resolveAbsoluteValue(p, scoreName, s));
                                s.setAbsolute(virtual);
                                p.getScores().put(scoreName, s);
                        }
                }
        }

        /** Normalises each score of the service with the statistics of the cohort. */
        private void relativizeScores(Collection<Product> datas, VerticalConfig vConf) {
                ////////////////////////
                // Scores relativisation
                // Create a relativized cardinality in each product
                ////////////////////////
                for (Product p : datas) {
                        for (String scoreName : batchDatas.keySet()) {
                                Score s = p.getScores().get(scoreName);
				if (s != null) {
					try {
						relativize(s, vConf);
					} catch (ValidationException e) {
						String msg = String.format("%s -> Relativization of score %s failed for product %s. Abort.", this.getClass().getSimpleName(), scoreName, p.getId());
						dedicatedLogger.error(msg, e);
						throw new RuntimeException(msg, e);
					}
				}
			}
		}

	}
	
	/**
	 * Whether the vertical applies ImpactScore methodology V2 or a later one ({@link ImpactScoreConfig#isAtLeastV2()}):
	 * no missing score is imputed; V1 stays unchanged.
	 *
	 * @param vConf the vertical configuration, may be {@code null}
	 * @return {@code true} when the effective methodology version is 2 or more
	 */
	protected static boolean isMethodologyAtLeastV2(VerticalConfig vConf) {
		return vConf != null && vConf.getImpactScoreConfig() != null && vConf.getImpactScoreConfig().isAtLeastV2();
	}

	/**
	 * Whether {@link #done} gives a virtual score (the batch mean) to the products without one: in methodology V1
	 * only by default.
	 *
	 * @param vConf the vertical configuration, may be {@code null}
	 * @return {@code true} to impute the missing scores of this service
	 */
	protected boolean imputesMissingScores(VerticalConfig vConf) {
		return !isMethodologyAtLeastV2(vConf);
	}

	/**
	 * Whether a score holds a real value: present, not virtual, with a readable relative value
	 * ({@link #resolveRelativeValue(String, Score)}).
	 *
	 * @param scoreName the score identifier
	 * @param score     the score, may be {@code null}
	 * @return {@code true} for a real score
	 */
	protected boolean isRealScore(String scoreName, Score score) {
		return score != null && !Boolean.TRUE.equals(score.getVirtual()) && resolveRelativeValue(scoreName, score) != null;
	}

	/////////////////////////////////////////
	// Private methods
	/////////////////////////////////////////
	/**
	 * Computes relativ values for the provided score while preserving
	 * absolute count/sum statistics. Relative scale is only applied to value,
	 * min, max and average to ensure comparisons remain meaningful without
	 * mutating occurrence information.
	 *
	 * @param score the score to relativize
	 * @param vConf the vertical configuration to check for inversion rules
	 * @throws ValidationException if required absolute values are missing
	 */
	protected void relativize(Score score, VerticalConfig vConf) throws ValidationException {

		// Substracting unused min

		if (score.getAbsolute() == null) {
			dedicatedLogger.warn("Empty value for Score {} ! Consider normalizing in a future export/import phase",score);
			return ;
		}
		
		Cardinality cardinality =  batchDatas.get(score.getName());

		if (cardinality == null) {
			dedicatedLogger.warn("No source cardinality found for score {}",score);
			return ;
		}
		
		Cardinality ret = new Cardinality();
		if (cardinality.getCount() > 0) {
			ret.setMax(relativizeScoreValue(score.getName(), cardinality.getMax(), score.getAbsolute(), vConf));
			ret.setMin(relativizeScoreValue(score.getName(), cardinality.getMin(), score.getAbsolute(), vConf));
			ret.setAvg(relativizeScoreValue(score.getName(), cardinality.getAvg(), score.getAbsolute(), vConf));
		}
		// Keep occurrence statistics absolute to avoid distorting
		// aggregation insights while still scaling comparable values.
		ret.setCount(cardinality.getCount());
		ret.setSum(cardinality.getSum());
		ret.setSumOfSquares(cardinality.getSumOfSquares());
		
		boolean hasAttributes = vConf != null && vConf.getAttributesConfig() != null;
		AttributeConfig attrConfig = hasAttributes ? effectiveScoring(score.getName(), vConf) : null;
		Double relValue;
		if (attrConfig != null && hasFrozenScale(score.getName(), vConf)) {
			// Direction included: the function a reader of the stored product shares
			relValue = vConf.getImpactScoreConfig().relative(attrConfig, score.getValue());
		} else {
			relValue = relativizeScoreValue(score.getName(), score.getValue(), score.getAbsolute(), vConf);
			if (attrConfig != null && AttributeComparisonRule.LOWER.equals(attrConfig.getImpactBetterIs())) {
				relValue = resolveScaleMax(attrConfig) + resolveScaleMin(attrConfig) - relValue;
			} else if (attrConfig == null && hasAttributes && !isCompositeScore(score.getName(), vConf)) {
				dedicatedLogger.warn("Scoring inversion check failed: No AttributeConfig found for score '{}'. Check vertical config.", score.getName());
			}
		}

		ret.setValue(relValue);

		score.setRelativ(ret);
		
	}

	/**
	 * Order used to rank a score, from the worst product (index 0) to the best one. The relativ value comes first,
	 * but normalization clamps it to the scale bounds (beyond k standard deviations, or outside fixed bounds), so
	 * every clamped product shares the same relativ value. Ties are broken on the raw value, in the direction of the
	 * attribute's {@code impactBetterIs}, then on the GTIN so that the order never depends on the batch input order.
	 *
	 * @param scoreName the score to rank
	 * @param vConf the vertical configuration, which carries the attribute direction
	 * @return the worst-to-best comparator
	 */
	private Comparator<Product> rankingOrder(String scoreName, VerticalConfig vConf) {
		Comparator<Product> byRawValue = Comparator.comparingDouble(p -> rawValue(p.getScores().get(scoreName)));
		AttributeConfig attributeConfig = resolveAttributeConfig(scoreName, vConf);
		if (attributeConfig != null && AttributeComparisonRule.LOWER.equals(attributeConfig.getImpactBetterIs())) {
			byRawValue = byRawValue.reversed();
		}
		return Comparator.<Product>comparingDouble(p -> p.getScores().get(scoreName).getRelativ().getValue())
				.thenComparing(byRawValue)
				.thenComparing(Product::getId, Comparator.nullsFirst(Comparator.naturalOrder()));
	}

	private static double rawValue(Score score) {
		if (score.getAbsolute() != null && score.getAbsolute().getValue() != null) {
			return score.getAbsolute().getValue();
		}
		return score.getValue() != null ? score.getValue() : 0.0;
	}

	protected Double relativizeScoreValue(String scoreName, Double value, Cardinality abs, VerticalConfig vConf)
			throws ValidationException {
		AttributeConfig attributeConfig = effectiveScoring(scoreName, vConf);
		ScoreNormalizationMethod method = resolveNormalizationMethod(attributeConfig);
		if (method == null) {
			if (shouldUsePercentileScoring(scoreName, vConf)) {
				logLegacyScoring(scoreName);
				return relativizeUsingPercentile(scoreName, value, abs);
			}
			logLegacyScoring(scoreName);
			return relativize(value, abs);
		}

		NormalizationStrategy strategy = NormalizationStrategyFactory.strategyFor(method);
		if (strategy == null) {
			throw new ValidationException("Unknown normalization method for score " + scoreName);
		}

		NormalizationContext context = new NormalizationContext(abs, valueFrequencies.get(scoreName));
		NormalizationResult result = strategy.normalize(value, context, attributeConfig);
		if (result.legacy()) {
			logLegacyScoring(scoreName);
		}
		return result.value();
	}

	/**
	 * Normalization applied to each score by the last run ({@link #done}), keyed by score name. Read by the
	 * ImpactScore history writer (GOU-5818).
	 *
	 * @return an unmodifiable view, empty before {@link #done}
	 */
	public Map<String, AppliedScale> getAppliedScales() {
		return Collections.unmodifiableMap(appliedScales);
	}

	/**
	 * Describes how {@link #relativizeScoreValue} normalised a score in this run, with the same method resolution.
	 * A failure here only loses the bounds: it never stops the scoring run.
	 */
	private AppliedScale appliedScale(String scoreName, VerticalConfig vConf) {
		Cardinality abs = absoluteCardinalities.get(scoreName);
		AttributeConfig attributeConfig = effectiveScoring(scoreName, vConf);
		ScoreNormalizationMethod method = resolveNormalizationMethod(attributeConfig);
		String label;
		ScaleBounds bounds = null;
		try {
			if (method == null && shouldUsePercentileScoring(scoreName, vConf)) {
				label = "PERCENTILE_LEGACY";
			} else if (method == null) {
				label = "SIGMA_LEGACY";
				bounds = NormalizationStrategyFactory.strategyFor(ScoreNormalizationMethod.SIGMA)
						.bounds(new NormalizationContext(abs, null), null);
			} else {
				label = method.name();
				NormalizationStrategy strategy = NormalizationStrategyFactory.strategyFor(method);
				bounds = strategy == null ? null
						: strategy.bounds(new NormalizationContext(abs, valueFrequencies.get(scoreName)), attributeConfig);
			}
		} catch (RuntimeException e) {
			dedicatedLogger.warn("Applied bounds of score {} not resolved: {}", scoreName, e.toString());
			label = method == null ? "UNKNOWN" : method.name();
		}
		String betterIs = attributeConfig == null || attributeConfig.getImpactBetterIs() == null ? null
				: attributeConfig.getImpactBetterIs().name();
		return new AppliedScale(label, bounds == null ? null : bounds.lower(), bounds == null ? null : bounds.upper(),
				betterIs, abs == null ? null : abs.getCount(), abs == null ? null : abs.getAvg(),
				abs == null ? null : abs.getStdDev());
	}

	private boolean shouldUsePercentileScoring(String scoreName, VerticalConfig vConf) {
		if (vConf == null || vConf.getImpactScoreConfig() == null) {
			return false;
		}

		Integer minDistinctValues = vConf.getImpactScoreConfig().getMinDistinctValuesForSigma();
		if (minDistinctValues == null || minDistinctValues <= 0) {
			return false;
		}

		Map<Double, Integer> frequencies = valueFrequencies.get(scoreName);
		if (frequencies == null) {
			return false;
		}

		return frequencies.size() < minDistinctValues;
	}

	private Double relativizeUsingPercentile(String scoreName, Double value, Cardinality abs) throws ValidationException {
		if (value == null) {
			throw new ValidationException("Empty value in relativization");
		}

		Map<Double, Integer> frequencies = valueFrequencies.get(scoreName);
		if (frequencies == null || frequencies.isEmpty()) {
			return StandardiserService.DEFAULT_MAX_RATING / 2.0;
		}

		Integer totalCount = abs.getCount();
		if (totalCount == null || totalCount == 0) {
			return StandardiserService.DEFAULT_MAX_RATING / 2.0;
		}

		int countBelow = 0;
		int countAt = 0;

		for (Map.Entry<Double, Integer> entry : frequencies.entrySet()) {
			int comparison = Double.compare(entry.getKey(), value);
			if (comparison < 0) {
				countBelow += entry.getValue();
			} else if (comparison == 0) {
				countAt += entry.getValue();
			}
		}

		double percentile = (countBelow + (0.5 * countAt)) / totalCount;
		double scaled = percentile * StandardiserService.DEFAULT_MAX_RATING;

		return Math.max(0.0, Math.min(StandardiserService.DEFAULT_MAX_RATING, scaled));
	}


        /**
         * Hook used to let subclasses override the absolute value stored for a score.
         */
        protected Double resolveAbsoluteValue(Product product, String scoreName, Score score) {
                return score.getValue();
        }


	/**
	 * Relatives a number on a 0 - StandardiserService.DEFAULT_MAX_RATING scale, given the absolute min and max in the provided cardinality
	 * Uses a Sigma (Standard Deviation) approach to handle outliers:
     * Range is [Mean - 2*Sigma, Mean + 2*Sigma]
	 * @param value
	 * @param abs
	 * @return
	 * @throws ValidationException 
	 */
	public Double relativize(Double value, Cardinality abs) throws ValidationException {
		if (value == null) {
			throw new ValidationException("Empty value in relativization");
		}
        
        Double mean = abs.getAvg();
        Double sigma = abs.getStdDev();
        
        // Handle zero variance case (all values are identical)
        if (sigma == 0.0) {
            return StandardiserService.DEFAULT_MAX_RATING / 2.0; // Return middle score (2.5)
        }
        
        // Sigma Factor (Sensitivity). k=2 covers ~95% of distribution.
        double k = 2.0;
        
        double lowerBound = mean - (k * sigma);
        double upperBound = mean + (k * sigma);
        
        // Avoid division by zero if bounds are effectively equal (floating point safety)
        if (Math.abs(upperBound - lowerBound) < 0.000001) {
             return StandardiserService.DEFAULT_MAX_RATING / 2.0;
        }

        // Normalize to [0, 1] relative to the bounds
        double normalized = (value - lowerBound) / (upperBound - lowerBound);
        
        // Scale to [0, MaxRating]
        double scaled = normalized * StandardiserService.DEFAULT_MAX_RATING;
        
        // Clamp result to [0, MaxRating] to handle outliers
        return Math.max(0.0, Math.min(StandardiserService.DEFAULT_MAX_RATING, scaled));
    }
	
        /**
         * Computes and maintains cardinality for both absolute and relative views. Does nothing for a product outside
         * the cohort ({@link #initOutsideCohort}).
         * @param scoreName the score identifier
         * @param value the value to register
         */
        protected void incrementCardinality(String scoreName, Double value, VerticalConfig vConf) throws ValidationException {


                if (value == null) {
                        throw new ValidationException("Empty value for Score " + scoreName + " ! Consider normalizing in a future export/import phase");
                }

                if (cohortFrozen) {
                        if (!batchDatas.containsKey(scoreName)) {
                                if (hasScaleWithoutCohort(scoreName, vConf)) {
                                        absoluteCardinalities.put(scoreName, new Cardinality());
                                        batchDatas.put(scoreName, new Cardinality());
                                } else {
                                        unscaledScores.add(scoreName);
                                }
                        }
                        return;
                }

                Cardinality absolute = absoluteCardinalities.get(scoreName);
                if (absolute == null) {
                        absolute = new Cardinality();
                }

                Cardinality relative = batchDatas.get(scoreName);
                if (relative == null) {
                        relative = new Cardinality();
                }

                absolute.increment(value);
                relative.increment(value);
                if (shouldTrackFrequencies(scoreName, vConf)) {
                        incrementValueFrequency(scoreName, value);
                }

                absoluteCardinalities.put(scoreName, absolute);
                batchDatas.put(scoreName, relative);
        }

        /**
         * Whether a score has a scale although no product of the cohort holds it: in V3, one normalised between fixed
         * bounds (frozen criterion, brand criterion, attribute with its own fixed bounds). The note of a product then never depends on the cohort (GOU-5820).
         */
        private boolean hasScaleWithoutCohort(String scoreName, VerticalConfig vConf) {
                return vConf != null && vConf.getImpactScoreConfig() != null && vConf.getImpactScoreConfig().isV3Active()
                                && ScoreNormalizationMethod.MINMAX_FIXED
                                                .equals(resolveNormalizationMethod(effectiveScoring(scoreName, vConf)));
        }

        private void incrementValueFrequency(String scoreName, Double value) {
                valueFrequencies.computeIfAbsent(scoreName, key -> new HashMap<>())
                        .merge(value, 1, Integer::sum);
        }

        private boolean shouldTrackFrequencies(String scoreName, VerticalConfig vConf) {
                AttributeConfig attributeConfig = effectiveScoring(scoreName, vConf);
                ScoreNormalizationMethod method = resolveNormalizationMethod(attributeConfig);
                if (method == null) {
                        if (vConf == null || vConf.getImpactScoreConfig() == null) {
                                return false;
                        }
                        Integer minDistinctValues = vConf.getImpactScoreConfig().getMinDistinctValuesForSigma();
                        return minDistinctValues != null && minDistinctValues > 0;
                }
                return ScoreNormalizationMethod.PERCENTILE.equals(method)
                        || ScoreNormalizationMethod.MINMAX_QUANTILE.equals(method);
        }

        /**
         * Single resolver of the attribute configuration used to normalise a score (design GOU-1878, 2.6). It is the
         * attribute's own config; in methodology V2 only, a {@code v2.criteriaScoring.<key>} override with a
         * normalization method replaces the attribute's normalization block (method and params), the scale, the
         * transform and the policies staying those of the attribute. In V3, a criterion of the matrix is normalised
         * between the bounds of the frozen scale of the vertical, whatever the products of the batch. Used by both
         * {@link #relativizeScoreValue} and {@link #incrementCardinality}, so that the value frequencies a
         * {@code MINMAX_QUANTILE} needs are tracked.
         *
         * @param scoreName the score (criterion) key
         * @param vConf the vertical configuration
         * @return the attribute config, a merged copy when a V2 override or a frozen scale applies; {@code null}
         *         without attribute
         * @throws IllegalStateException in V3, when the scale has no bounds for a weighted criterion: the bounds of the
         *                               batch never replace them
         */
        protected AttributeConfig effectiveScoring(String scoreName, VerticalConfig vConf) {
                AttributeConfig attributeConfig = resolveAttributeConfig(scoreName, vConf);
                if (attributeConfig == null || !isMethodologyAtLeastV2(vConf)) {
                        return attributeConfig;
                }
                if (vConf.getImpactScoreConfig().isV3Active()) {
                        return hasFrozenScale(scoreName, vConf)
                                        ? withNormalization(attributeConfig, frozenNormalization(scoreName, vConf.getImpactScoreConfig()))
                                        : attributeConfig;
                }
                ScoreScoringConfig override = vConf.getImpactScoreConfig().criteriaScoring(scoreName);
                if (override == null || override.getNormalization() == null || override.getNormalization().getMethod() == null) {
                        return attributeConfig;
                }
                return withNormalization(attributeConfig, override.getNormalization());
        }

        /**
         * Whether a score is rated between the frozen bounds of V3: a criterion of its matrix, except a brand criterion,
         * which has its own scale. The other scores stay relative to the batch.
         *
         * @param scoreName the score identifier
         * @param vConf     the vertical configuration
         * @return {@code false} before V3
         */
        protected boolean hasFrozenScale(String scoreName, VerticalConfig vConf) {
                ImpactScoreConfig config = vConf.getImpactScoreConfig();
                if (config == null || !config.isV3Active()) {
                        return false;
                }
                Double weight = config.activeCriteriasPonderation().get(scoreName);
                return weight != null && weight > 0.0 && !config.isOutOfCoverage(scoreName);
        }

        /**
         * The frozen bounds of a criterion of the V3 matrix, always as a {@code MINMAX_FIXED} normalization, for the
         * statistics of the batch. The {@link ImpactScoreConfig#getScaleRevision()} hashes the bounds and not the
         * method: another method here would change the scores under the same revision.
         */
        private static ScoreNormalizationConfig frozenNormalization(String scoreName, ImpactScoreConfig config) {
                ImpactScoreScale.Criterion bounds = config.frozenCriterion(scoreName);
                ScoreNormalizationParams params = new ScoreNormalizationParams();
                params.setFixedMin(bounds.getMin());
                params.setFixedMax(bounds.getMax());
                ScoreNormalizationConfig normalization = new ScoreNormalizationConfig();
                normalization.setMethod(ScoreNormalizationMethod.MINMAX_FIXED);
                normalization.setParams(params);
                return normalization;
        }

        /**
         * A copy of an attribute configuration normalised another way: the scale, the transform and the policies stay
         * those of the attribute.
         */
        static AttributeConfig withNormalization(AttributeConfig attributeConfig, ScoreNormalizationConfig normalization) {
                ScoreScoringConfig base = attributeConfig.getScoring();
                ScoreScoringConfig merged = new ScoreScoringConfig();
                if (base != null) {
                        merged.setScale(base.getScale());
                        merged.setTransform(base.getTransform());
                        merged.setMissingValuePolicy(base.getMissingValuePolicy());
                        merged.setDegenerateDistributionPolicy(base.getDegenerateDistributionPolicy());
                }
                merged.setNormalization(normalization);
                AttributeConfig copy = new AttributeConfig();
                BeanUtils.copyProperties(attributeConfig, copy);
                copy.setScoring(merged);
                return copy;
        }

        private AttributeConfig resolveAttributeConfig(String scoreName, VerticalConfig vConf) {
                if (vConf == null || vConf.getAttributesConfig() == null) {
                        return null;
                }
                return vConf.getAttributesConfig().getAttributeConfigByKey(scoreName);
        }

        private ScoreNormalizationMethod resolveNormalizationMethod(AttributeConfig attributeConfig) {
                if (attributeConfig == null) {
                        return null;
                }
                ScoreScoringConfig scoring = attributeConfig.getScoring();
                if (scoring == null || scoring.getNormalization() == null) {
                        return null;
                }
                return scoring.getNormalization().getMethod();
        }

        private void logLegacyScoring(String scoreName) {
                if (legacyScoringLogged.add(scoreName)) {
                        dedicatedLogger.warn("Legacy scoring applied for score '{}'. Please migrate to scoring.normalization.method.", scoreName);
                }
        }

        /**
         * Determines whether a score is declared as composite for the provided vertical.
         *
         * @param scoreName score identifier to check
         * @param vConf vertical configuration containing composite score declarations
         * @return {@code true} when the score is listed as composite
         */
        private boolean isCompositeScore(String scoreName, VerticalConfig vConf) {
                if (vConf == null || vConf.getCompositeScores() == null || scoreName == null) {
                        return false;
                }
                return vConf.getCompositeScores().stream()
                        .anyMatch(name -> name != null && name.equalsIgnoreCase(scoreName));
        }

        private double resolveScaleMax(AttributeConfig attributeConfig) {
                if (attributeConfig == null || attributeConfig.getScoring() == null
                        || attributeConfig.getScoring().getScale() == null
                        || attributeConfig.getScoring().getScale().getMax() == null) {
                        return StandardiserService.DEFAULT_MAX_RATING;
                }
                return attributeConfig.getScoring().getScale().getMax();
        }

        private double resolveScaleMin(AttributeConfig attributeConfig) {
                if (attributeConfig == null || attributeConfig.getScoring() == null
                        || attributeConfig.getScoring().getScale() == null
                        || attributeConfig.getScoring().getScale().getMin() == null) {
                        return 0.0;
                }
                return attributeConfig.getScoring().getScale().getMin();
        }






        /**
         * Resolves the best available relative value for a score, falling back through
         * relativized → absolute (on-the-fly relativization) → raw.
         *
         * <p>Returns {@code null} when no value can be resolved, logging a warning in
         * each fallback step.
         *
         * @param scoreName score identifier used in warning messages
         * @param score     the score whose value is needed
         * @return resolved relative value, or {@code null} if unavailable
         */
        protected Double resolveRelativeValue(String scoreName, Score score) {
                if (score.getRelativ() != null && score.getRelativ().getValue() != null) {
                        return score.getRelativ().getValue();
                }
                if (score.getAbsolute() != null && score.getAbsolute().getValue() != null) {
                        try {
                                return relativize(score.getAbsolute().getValue(), score.getAbsolute());
                        } catch (ValidationException e) {
                                dedicatedLogger.warn("Relativization failed for {} : {}", scoreName, e.getMessage());
                                return null;
                        }
                }
                if (score.getValue() != null) {
                        dedicatedLogger.warn("Using raw value for {} due to missing cardinalities", scoreName);
                        return score.getValue();
                }
                dedicatedLogger.warn("Cannot resolve relative value for {}", scoreName);
                return null;
        }
}
