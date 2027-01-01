package org.open4goods.api.services.aggregation.services.batch.scores;

import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.open4goods.model.attribute.AttributeType;
import org.open4goods.model.attribute.IndexedAttribute;
import org.open4goods.model.eprel.OvenCavityEnergy;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.product.SourceAttribution;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.AttributesConfig;
import org.open4goods.model.vertical.ImpactScoreCriterionValueTable;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreDerivationMethod;
import org.slf4j.Logger;

/**
 * Aggregates product attributes into {@link Score} instances and prepares the
 * statistics required for relativisation.
 *
 * <p>A derived attribute ({@link AttributeConfig#getScoreSources()}) is never
 * scored from its own value: while it is weighted by the active ImpactScore
 * matrix, its score takes the raw value of the first source holding a
 * parseable value (no average), normalised with its own scoring, and records
 * that source in {@link #SCORE_SOURCE_METADATA}. Without any such source the
 * score stays absent (GOU-2041).
 *
 * <p>A {@link ScoreDerivationMethod#SCREEN_AREA_DENSITY} derived attribute
 * divides its first source by the screen area of its second source, a
 * diagonal in inches (GOU-1884): both must be real and positive, otherwise
 * the score stays absent.
 *
 * <p>A {@link ScoreDerivationMethod#OVEN_ELECTRIC_EQUIVALENT} derived attribute puts the consumption of a gas oven
 * on the electric reference of its volume (GOU-4622); an electric oven keeps its consumption, any other or a missing
 * energy type gives no score.
 *
 * <p>In ImpactScore V2, a criterion with a value table ({@code v2.criteriaValueTables}) is never scored from its
 * own value: its raw value is the table value of the source attribute, for example the reference GWP of the
 * refrigerant (GOU-3096). A source value missing from the table leaves the score absent.
 *
 * <p>In ImpactScore V3, a criterion that does not apply to a product ({@code v3.notApplicable}) gets no score.
 *
 * <p>With {@link ImpactScoreModels}, a criterion takes the value of its model, read on another page of the same product
 * when that page has the better one.
 */
public class Attribute2ScoreAggregationService extends AbstractScoreAggregationService {

        /** Metadata of a score: for an attribute score, the datasources of the retained value (GOU-2301); for a
         * derived score, the key of the source attribute its value was read from, or the keys of the sources it
         * combines; for a criterion read from a value table, the key of the table's source attribute. Comma
         * separated. */
        public static final String SCORE_SOURCE_METADATA = "source";

        /** Metadata of an attribute score: the last update, as stated by the source, of the record the retained value
         * comes from ({@code Product.sourceAttributions}, P0-5, GOU-3302). ISO-8601 instant; the most recent one when
         * several attributed sources hold the value; absent when none of them is attributed or dated. */
        public static final String SCORE_SOURCE_UPDATED_AT_METADATA = "sourceUpdatedAt";

        private final Map<Long, Map<String, Double>> absoluteValuesOverrides = new HashMap<>();

        /** Values the pages of one model share (GOU-5878). */
        private final ImpactScoreModels models;

        public Attribute2ScoreAggregationService(final Logger logger) {
                this(logger, ImpactScoreModels.NONE);
        }

        /**
         * @param models the models of the run: a criterion takes the value of its model, if another page gives it
         */
        public Attribute2ScoreAggregationService(final Logger logger, final ImpactScoreModels models) {
                super(logger);
                this.models = models;
        }

        @Override
        public void init(Collection<Product> datas) {
                super.init(datas);
                absoluteValuesOverrides.clear();
        }

	@Override
	public void onProduct(Product data, VerticalConfig vConf) {

		Collection<IndexedAttribute> aggattrs = data.getAttributes().getIndexed().values();
		// Attributes of the product by configured key, read by the derived scores
		Map<String, IndexedAttribute> attributesByKey = new HashMap<>();
		Map<String, ImpactScoreModels.Value> taken = models.taken(data);
		for (IndexedAttribute aga : aggattrs) {
			// Scoring from attribute
			try {

				AttributeConfig attrConfig = attributeConfig(aga, vConf.getAttributesConfig());
				if (attrConfig == null) {
					dedicatedLogger.error("No attribute config for {}", aga);
					continue;
				}
				attributesByKey.put(attrConfig.getKey(), aga);
				if (attrConfig.isDerivedScore()) {
					// Scored from its sources only, see scoreDerivedAttributes()
					continue;
				}
				if (vConf.getImpactScoreConfig() != null
						&& vConf.getImpactScoreConfig().criterionValueTable(attrConfig.getKey()) != null) {
					// Scored from its value table only, see scoreTableCriteria()
					continue;
				}
				if (taken.containsKey(attrConfig.getKey())) {
					// Scored from another page of the model, see scoreTakenCriteria()
					continue;
				}

				if (attrConfig.isAsScore() && !isNotApplicable(attrConfig.getKey(), data, vConf)) {
					try {
						Double rawScore = generateScoresFromAttribute(attrConfig.getKey(), aga, vConf.getAttributesConfig());
						storeAttributeScore(data, vConf, attrConfig, rawScore, aga, data);
					} catch (ValidationException e) {
						handleMissingScore(data, attrConfig, aga, vConf, e);
					}

				}
			} catch (Exception e) {
				dedicatedLogger.error("Error while processing attribute {}", aga);
			}
		}
		scoreDerivedAttributes(data, vConf, attributesByKey, taken);
		scoreTableCriteria(data, vConf, attributesByKey, taken);
		scoreTakenCriteria(data, vConf, taken);
	}

	/**
	 * Scores the criteria whose value comes from another page of the same model (GOU-5878), as they would be on that
	 * page, and records where the value comes from ({@link Score#TWIN_GTIN_METADATA}).
	 *
	 * @param data  the product
	 * @param vConf the vertical configuration
	 * @param taken the values, by criterion
	 */
	private void scoreTakenCriteria(Product data, VerticalConfig vConf, Map<String, ImpactScoreModels.Value> taken) {
		taken.forEach((criterion, value) -> {
			AttributeConfig attribute = vConf.getAttributesConfig().getAttributeConfigByKey(criterion);
			try {
				Score score;
				if (value.attribute() == null) {
					score = storeScore(data, vConf, attribute, value.raw());
					score.getMetadatas().put(SCORE_SOURCE_METADATA, value.attributes());
				} else {
					score = storeAttributeScore(data, vConf, attribute, value.raw(), value.attribute(), value.page());
				}
				ImpactScoreModels.writeProvenance(score, value.page(), value.electedFrom());
			} catch (ValidationException e) {
				// Already read once to choose it: two pages of the model would not have the same score
				throw new IllegalStateException("Criterion " + criterion + " of " + value.page().getId(), e);
			}
		});
	}

	/**
	 * Stores the score of an attribute, recording the datasources of its value.
	 *
	 * @param data   the product to score
	 * @param aga    the attribute the value is read from
	 * @param holder the product that holds this attribute: {@code data}, or another page of its model
	 */
	private Score storeAttributeScore(Product data, VerticalConfig vConf, AttributeConfig attrConfig, Double rawScore,
			IndexedAttribute aga, Product holder) throws ValidationException {
		Score s = storeScore(data, vConf, attrConfig, rawScore);
		// The datasources of the retained value (GOU-2301)
		List<String> valueSources = aga.sourcesOfValue(aga.getValue());
		if (!valueSources.isEmpty()) {
			s.getMetadatas().put(SCORE_SOURCE_METADATA, String.join(",", valueSources));
		}
		String sourceUpdatedAt = sourceUpdatedAt(holder, valueSources);
		if (sourceUpdatedAt != null) {
			s.getMetadatas().put(SCORE_SOURCE_UPDATED_AT_METADATA, sourceUpdatedAt);
		}
		return s;
	}

	/** Stores the score of a raw value, before normalisation, and counts it in the statistics of the cohort. */
	private Score storeScore(Product data, VerticalConfig vConf, AttributeConfig attrConfig, Double rawScore)
			throws ValidationException {
		Double score = applyTransform(rawScore, attrConfig);
		storeAbsoluteOverride(data, attrConfig.getKey(), rawScore, score);
		incrementCardinality(attrConfig.getKey(), score, vConf);
		Score s = new Score(attrConfig.getKey(), score);
		s.setAbsolute(new Cardinality());
		s.getAbsolute().setValue(score);
		data.getScores().put(s.getName(), s);
		return s;
	}

	/**
	 * Scores the criteria of the active matrix that have a value table ({@code v2.criteriaValueTables}, V2 only):
	 * the raw value is the table value of the source attribute, normalised with the criterion's own scoring. The
	 * value declared for the criterion is ignored; a source value missing from the table gives no score, never a
	 * default one (GOU-3096).
	 *
	 * @param data            the product
	 * @param vConf           the vertical configuration
	 * @param attributesByKey the product attributes, by configured key
	 * @param taken           the criteria scored from another page of the model
	 */
	private void scoreTableCriteria(Product data, VerticalConfig vConf, Map<String, IndexedAttribute> attributesByKey,
			Map<String, ImpactScoreModels.Value> taken) {
		if (vConf.getAttributesConfig() == null || vConf.getImpactScoreConfig() == null) {
			return;
		}
		for (Map.Entry<String, Double> weight : vConf.getImpactScoreConfig().activeCriteriasPonderation().entrySet()) {
			ImpactScoreCriterionValueTable table = vConf.getImpactScoreConfig().criterionValueTable(weight.getKey());
			if (table == null || weight.getValue() == null || weight.getValue() <= 0.0
					|| taken.containsKey(weight.getKey()) || isNotApplicable(weight.getKey(), data, vConf)) {
				continue;
			}
			AttributeConfig criterion = vConf.getAttributesConfig().getAttributeConfigByKey(weight.getKey());
			if (criterion == null || !criterion.isAsScore()) {
				continue;
			}
			DerivedValue value = tableValue(table, attributesByKey, vConf.getAttributesConfig());
			if (value == null) {
				dedicatedLogger.debug("No table value for criterion {} of {}", weight.getKey(), data.getId());
				continue;
			}
			storeDerivedScore(data, vConf, criterion, value.raw(), value.source());
		}
	}

	/**
	 * The raw value of a criterion read from its value table: the table value of the indexed value of the source
	 * attribute ({@link ImpactScoreCriterionValueTable#valueFor(String, Map)}). Pure: shared by the scoring and the
	 * exclusion ({@link ImpactScoreCoverage}).
	 *
	 * @param table            the value table of the criterion
	 * @param attributesByKey  the product attributes, by configured key
	 * @param attributesConfig the attributes configuration of the vertical
	 * @return the value, with the source attribute key, {@code null} when the source is missing or not in the table
	 */
	static DerivedValue tableValue(ImpactScoreCriterionValueTable table, Map<String, IndexedAttribute> attributesByKey,
			AttributesConfig attributesConfig) {
		if (table.getSource() == null) {
			return null;
		}
		IndexedAttribute source = attributesByKey.get(table.getSource());
		if (source == null) {
			return null;
		}
		AttributeConfig sourceConfig = attributesConfig.getAttributeConfigByKey(table.getSource());
		Double value = table.valueFor(source.getValue(), sourceConfig == null ? null : sourceConfig.getMappings());
		if (value == null || value.isNaN() || value.isInfinite()) {
			return null;
		}
		return new DerivedValue(value, table.getSource());
	}

	/**
	 * Scores the derived attributes weighted by the active ImpactScore matrix, normalised with the derived
	 * attribute's own scoring. A derived attribute without the source values its method needs gets no score, never
	 * a default one.
	 *
	 * @param data            the product
	 * @param vConf           the vertical configuration
	 * @param attributesByKey the product attributes, by configured key
	 * @param taken           the criteria scored from another page of the model
	 */
	private void scoreDerivedAttributes(Product data, VerticalConfig vConf, Map<String, IndexedAttribute> attributesByKey,
			Map<String, ImpactScoreModels.Value> taken) {
		if (vConf.getAttributesConfig() == null || vConf.getImpactScoreConfig() == null) {
			return;
		}
		Map<String, Double> weights = vConf.getImpactScoreConfig().activeCriteriasPonderation();
		for (AttributeConfig derived : vConf.getAttributesConfig().getConfigs()) {
			if (!derived.isAsScore() || !derived.isDerivedScore()) {
				continue;
			}
			Double weight = weights.get(derived.getKey());
			if (weight == null || weight <= 0.0 || taken.containsKey(derived.getKey())
					|| isNotApplicable(derived.getKey(), data, vConf)) {
				continue;
			}
			DerivedValue value = derivedValue(derived, attributesByKey, vConf.getAttributesConfig());
			if (value == null) {
				dedicatedLogger.debug("No source value for derived score {} of {}", derived.getKey(), data.getId());
				continue;
			}
			storeDerivedScore(data, vConf, derived, value.raw(), value.source());
		}
	}

	/**
	 * Raw value of a derived score and the source attributes it was read from.
	 *
	 * @param raw    the raw value, before the derived attribute's transform
	 * @param source the key of the source attribute, or the keys of the sources it combines, comma separated
	 */
	record DerivedValue(double raw, String source) {
	}

	/**
	 * The configuration of an indexed attribute, resolved through the synonyms of {@link AttributesConfig} like the
	 * scoring does.
	 *
	 * @param aga              the indexed attribute
	 * @param attributesConfig the attributes configuration of the vertical
	 * @return its configuration, {@code null} when none
	 */
	static AttributeConfig attributeConfig(IndexedAttribute aga, AttributesConfig attributesConfig) {
		String attributeKey = attributesConfig.getKeyForValue(aga.getName());
		if (attributeKey == null) {
			attributeKey = aga.getName();
		}
		return attributesConfig.getConfigFor(attributeKey);
	}

	/**
	 * The indexed attributes of a product by configured key, the attributes without configuration left out.
	 *
	 * @param product          the product
	 * @param attributesConfig the attributes configuration of the vertical
	 * @return the attributes, by key
	 */
	static Map<String, IndexedAttribute> attributesByKey(Product product, AttributesConfig attributesConfig) {
		Map<String, IndexedAttribute> attributesByKey = new HashMap<>();
		for (IndexedAttribute aga : product.getAttributes().getIndexed().values()) {
			AttributeConfig attrConfig = attributeConfig(aga, attributesConfig);
			if (attrConfig != null) {
				attributesByKey.put(attrConfig.getKey(), aga);
			}
		}
		return attributesByKey;
	}

	/**
	 * The raw value of a derived score: {@link ScoreDerivationMethod#FIRST_AVAILABLE} reads the first source holding
	 * a parseable value, never an average (GOU-2041); {@link ScoreDerivationMethod#SCREEN_AREA_DENSITY} divides the
	 * first source by the screen area, in square decimetres, of the second source, a diagonal in inches (GOU-1884),
	 * both real and strictly positive; {@link ScoreDerivationMethod#OVEN_ELECTRIC_EQUIVALENT} puts a gas oven
	 * consumption on the electric reference (GOU-4622). Pure: shared by the scoring and the exclusion ({@link ImpactScoreCoverage}).
	 *
	 * @param derived          the derived attribute
	 * @param attributesByKey  the product attributes, by configured key
	 * @param attributesConfig the attributes configuration of the vertical
	 * @return the value, {@code null} when the sources do not hold what the method needs
	 */
	static DerivedValue derivedValue(AttributeConfig derived, Map<String, IndexedAttribute> attributesByKey,
			AttributesConfig attributesConfig) {
		List<String> sources = derived.getScoreSources();
		if (derived.scoreDerivationMethod() == ScoreDerivationMethod.SCREEN_AREA_DENSITY) {
			if (sources.size() != 2) {
				return null;
			}
			Double value = positiveSourceValue(sources.get(0), attributesByKey, attributesConfig);
			Double diagonal = positiveSourceValue(sources.get(1), attributesByKey, attributesConfig);
			if (value == null || diagonal == null) {
				return null;
			}
			return new DerivedValue(value / derived.getScoreDerivation().screenAreaSquareDecimetres(diagonal),
					String.join(",", sources));
		}
		if (derived.scoreDerivationMethod() == ScoreDerivationMethod.OVEN_ELECTRIC_EQUIVALENT) {
			return ovenElectricEquivalent(sources, attributesByKey, attributesConfig);
		}
		for (String source : sources) {
			IndexedAttribute aga = attributesByKey.get(source);
			if (aga == null) {
				continue;
			}
			try {
				Double raw = rawValue(source, aga, attributesConfig);
				if (raw != null) {
					return new DerivedValue(raw, source);
				}
			} catch (ValidationException e) {
				// Not parseable: next source
			}
		}
		return null;
	}

	/**
	 * The consumption of an oven on the electric reference of its volume: sources consumption, volume and energy type.
	 * An electric oven keeps its consumption, a gas one gets {@link OvenCavityEnergy#electricEquivalentKwh}.
	 */
	private static DerivedValue ovenElectricEquivalent(List<String> sources, Map<String, IndexedAttribute> attributesByKey,
			AttributesConfig attributesConfig) {
		if (sources.size() != 3) {
			return null;
		}
		Double kwh = positiveSourceValue(sources.get(0), attributesByKey, attributesConfig);
		IndexedAttribute energy = attributesByKey.get(sources.get(2));
		if (kwh == null || energy == null) {
			return null;
		}
		if (OvenCavityEnergy.ELECTRIC.equals(energy.getValue())) {
			return new DerivedValue(kwh, sources.get(0));
		}
		Double volume = positiveSourceValue(sources.get(1), attributesByKey, attributesConfig);
		Double equivalent = volume == null ? null : OvenCavityEnergy.electricEquivalentKwh(kwh, energy.getValue(), volume);
		return equivalent == null ? null : new DerivedValue(equivalent, String.join(",", sources));
	}

	/**
	 * The parsed value of a source of a derived score, or {@code null} when it is missing, not parseable or not
	 * strictly positive: a zero power or diagonal is not a measure, and nothing is imputed.
	 */
	private static Double positiveSourceValue(String source, Map<String, IndexedAttribute> attributesByKey,
			AttributesConfig attributesConfig) {
		IndexedAttribute aga = attributesByKey.get(source);
		if (aga == null) {
			return null;
		}
		try {
			Double value = rawValue(source, aga, attributesConfig);
			if (value == null || value.isNaN() || value.isInfinite() || value <= 0.0) {
				return null;
			}
			return value;
		} catch (ValidationException e) {
			return null;
		}
	}

	/**
	 * The last update of the records the retained value comes from, as stated by their source (GOU-3302).
	 *
	 * @param data         the scored product
	 * @param valueSources the datasources holding the retained value
	 * @return the most recent {@code sourceUpdatedAt} of their attributions, ISO-8601, or {@code null} when none is
	 *         attributed or dated
	 */
	static String sourceUpdatedAt(Product data, List<String> valueSources) {
		Map<String, SourceAttribution> attributions = data.getSourceAttributions();
		if (attributions == null || attributions.isEmpty() || valueSources.isEmpty()) {
			return null;
		}
		return attributions.entrySet().stream()
				.filter(e -> e.getValue() != null && e.getValue().sourceUpdatedAt() != null)
				.filter(e -> valueSources.stream().anyMatch(source -> source.equalsIgnoreCase(e.getKey())))
				.map(e -> e.getValue().sourceUpdatedAt())
				.max(Long::compare)
				.map(epochMillis -> Instant.ofEpochMilli(epochMillis).toString())
				.orElse(null);
	}

	/**
	 * Stores a derived score computed from a raw value, recording the source attributes it was read from.
	 */
	private void storeDerivedScore(Product data, VerticalConfig vConf, AttributeConfig derived, Double rawScore,
			String source) {
		try {
			storeScore(data, vConf, derived, rawScore).getMetadatas().put(SCORE_SOURCE_METADATA, source);
		} catch (ValidationException e) {
			dedicatedLogger.warn("Derived score {} failed for {} from {}", derived.getKey(), data.getId(), source, e);
		}
	}

	/**
	 * Generate the score (min, max, value) from an aggregatedattribute
	 *
	 * @param attributeKey
	 * @param aga
	 * @return
	 */
	public Double generateScoresFromAttribute(String attributeKey, IndexedAttribute aga, AttributesConfig attributesConfig) throws ValidationException {
		return rawValue(attributeKey, aga, attributesConfig);
	}

	/**
	 * The raw value of an attribute: its numeric value, or its {@code numericMapping}. Pure: shared by the scoring
	 * and the exclusion ({@link ImpactScoreCoverage}).
	 *
	 * @param attributeKey     the configured key of the attribute
	 * @param aga              the indexed attribute
	 * @param attributesConfig the attributes configuration of the vertical
	 * @return the raw value
	 * @throws ValidationException when the value cannot be read
	 */
	static Double rawValue(String attributeKey, IndexedAttribute aga, AttributesConfig attributesConfig) throws ValidationException {

		AttributeConfig ac = attributesConfig.getAttributeConfigByKey(attributeKey);
		// transformation required

		if (ac == null) {
			throw new ValidationException("No attribute config for " + attributeKey);
		}

		if (ac.getFilteringType().equals(AttributeType.NUMERIC)) {
			try {
				return Double.valueOf(aga.getValue().replace(",", "."));
			} catch (Exception e) {
				throw new ValidationException("Cannot convert to numeric" + aga);
			}

		} else if (ac.getNumericMapping() != null && !ac.getNumericMapping().isEmpty()) {
			Double mapping = ac.getNumericMapping().get(aga.getValue());
			if (mapping == null || mapping.isInfinite() || mapping.isNaN()) {
				throw new ValidationException("Attribute to rating conversion failed " + aga);
			}
			return mapping;
		} else {
			throw new ValidationException("Was asking to  translate {} into rating, but no numericMapping definition nor numeric attribute found : " + aga);
		}

	}

	/**
	 * Applies the {@code scoring.transform} of an attribute to a raw value. Pure: shared by the scoring and the
	 * exclusion ({@link ImpactScoreCoverage}).
	 *
	 * @param value           the raw value
	 * @param attributeConfig the attribute configuration
	 * @return the transformed value
	 * @throws ValidationException when the transform does not apply to the value
	 */
	static Double applyTransform(Double value, AttributeConfig attributeConfig) throws ValidationException {
		if (value == null) {
			return null;
		}
		if (attributeConfig == null || attributeConfig.getScoring() == null) {
			return value;
		}
		return switch (attributeConfig.getScoring().getTransform()) {
			case LOG -> {
				if (value < 0) {
					throw new ValidationException("Cannot apply LOG transform to negative value " + value);
				}
				yield Math.log1p(value);
			}
			case SQRT -> {
				if (value < 0) {
					throw new ValidationException("Cannot apply SQRT transform to negative value " + value);
				}
				yield Math.sqrt(value);
			}
			case NONE -> value;
		};
	}

	private void storeAbsoluteOverride(Product data, String scoreName, Double rawScore, Double transformedScore) {
		if (rawScore == null || transformedScore == null) {
			return;
		}
		if (!rawScore.equals(transformedScore)) {
			absoluteValuesOverrides.computeIfAbsent(data.getId(), id -> new HashMap<>()).put(scoreName, rawScore);
		}
	}

	/** Whether a criterion does not apply to a product, in V3 only: it then gets no score, even from a declared value. */
	private static boolean isNotApplicable(String criterion, Product data, VerticalConfig vConf) {
		return vConf.getImpactScoreConfig() != null && vConf.getImpactScoreConfig().isNotApplicable(criterion, data);
	}

	/**
	 * Handles a value that cannot be read, with the {@code missingValuePolicy} of the attribute. In V3 it is an unknown
	 * value like any other: no score, whatever the policy, and the criterion counts at its published low value.
	 */
	private void handleMissingScore(Product data, AttributeConfig attrConfig, IndexedAttribute aga, VerticalConfig vConf,
			ValidationException e) {
		if (attrConfig == null || attrConfig.getScoring() == null
				|| (vConf.getImpactScoreConfig() != null && vConf.getImpactScoreConfig().isV3Active())) {
			dedicatedLogger.warn("Attribute to score fail for {}", aga, e);
			return;
		}

		switch (attrConfig.getScoring().getMissingValuePolicy()) {
			case WORST, NEUTRAL -> {
				Double fallback = resolveMissingValueFallback(attrConfig);
				if (fallback == null) {
					dedicatedLogger.warn("Attribute to score fail for {}", aga, e);
					return;
				}
				try {
					incrementCardinality(attrConfig.getKey(), fallback, vConf);
					Score s = new Score(attrConfig.getKey(), fallback);
					s.setVirtual(true);
					s.setAbsolute(new Cardinality());
					s.getAbsolute().setValue(fallback);
					data.getScores().put(s.getName(), s);
				} catch (ValidationException validationException) {
					dedicatedLogger.warn("Attribute missing value fallback failed for {}", aga, validationException);
				}
			}
		}
	}

	private Double resolveMissingValueFallback(AttributeConfig attrConfig) {
		if (attrConfig == null || attrConfig.getScoring() == null || attrConfig.getScoring().getScale() == null) {
			return null;
		}
		Double min = attrConfig.getScoring().getScale().getMin();
		Double max = attrConfig.getScoring().getScale().getMax();
		if (min == null || max == null) {
			return null;
		}
		return switch (attrConfig.getScoring().getMissingValuePolicy()) {
			case WORST -> min;
			case NEUTRAL -> null;
		};
	}
	/**
	 * Reverses the configured scores (so that "lower is better" criteria can be
	 * compared) and recalculates the batch cardinalities before delegating to the
	 * standard relativisation process.
	 */
	@Override
	public void done(Collection<Product> datas, VerticalConfig vConf) {
                // Score relativisation is operated in the AbstactScoreAggService
                super.done(datas, vConf);
                absoluteValuesOverrides.clear();
	}

	@Override
	public void doneOutsideCohort(Collection<Product> products, VerticalConfig vConf) {
		super.doneOutsideCohort(products, vConf);
		absoluteValuesOverrides.clear();
	}

        @Override
        protected Double resolveAbsoluteValue(Product product, String scoreName, Score score) {
                Map<String, Double> overrides = absoluteValuesOverrides.get(product.getId());
                if (overrides != null && overrides.containsKey(scoreName)) {
                        return overrides.get(scoreName);
                }

                return super.resolveAbsoluteValue(product, scoreName, score);
        }

}
