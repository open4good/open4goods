package org.open4goods.api.services.aggregation.services.batch.scores;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.api.services.aggregation.services.batch.scores.BrandReliabilityResolver.BrandReliability;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.product.BrandReliabilityScore;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.AttributeConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationConfig;
import org.open4goods.model.vertical.scoring.ScoreNormalizationMethod;
import org.open4goods.model.vertical.scoring.ScoreNormalizationParams;
import org.open4goods.model.vertical.scoring.ScoreScoringConfig;
import org.slf4j.Logger;

/**
 * Sets the {@value #SCORE_NAME} score of the products of the verticals of the {@link BrandReliabilityFlag} (none by
 * default), with the value of the {@link BrandReliabilityResolver}; elsewhere it writes nothing (GOU-4405).
 *
 * <p>The score is never imputed, whatever the methodology version, nor counted at a low value. Only a matrix from V2
 * weights it, through the {@code brandCriteriasPonderation} of the {@code v2} or {@code v3} block in the same verticals,
 * out of the coverage (GOU-4406).
 */
public class BrandReliabilityAggregationService extends AbstractScoreAggregationService {

	public static final String SCORE_NAME = BrandReliabilityScore.SCORE_NAME;

	/** Metadata keys of the score: the source of the value, read by front-api ({@link BrandReliabilityScore}). */
	public static final String EDITION = BrandReliabilityScore.EDITION;
	public static final String PUBLISHED_AT = BrandReliabilityScore.PUBLISHED_AT;
	public static final String FAMILY = BrandReliabilityScore.FAMILY;
	public static final String URL = BrandReliabilityScore.URL;
	public static final String RETRIEVED_AT = BrandReliabilityScore.RETRIEVED_AT;

	private final BrandService brandService;
	private final BrandReliabilityFlag flag;

	/**
	 * Scoring of the score, which has no attribute: {@code MINMAX_FIXED} on the 0-200 scale of the barometer, onto
	 * 0-5, higher is better (study GOU-3874, section 6). The scale is the source's, the same in every vertical.
	 */
	static final AttributeConfig SCORING = scoring();

	/** Resolver of this run, set by {@link #init} when the flag lists a vertical. */
	private BrandReliabilityResolver resolver;
	/** Products per outcome in this run, logged by {@link #done}. */
	private final Map<String, Integer> outcomes = new TreeMap<>();

	/** Pages that share one value (GOU-5878). */
	private final ImpactScoreModels models;
	/** Value of each model of the run, by its list of pages. */
	private final Map<List<Product>, List<ImpactScoreModels.Value>> modelValues = new IdentityHashMap<>();

	public BrandReliabilityAggregationService(Logger logger, BrandService brandService, BrandReliabilityFlag flag) {
		this(logger, brandService, flag, ImpactScoreModels.NONE);
	}

	/**
	 * @param models the models of the run: their pages share one value, although only one of them may hold the attribute
	 *               that gives its family
	 */
	public BrandReliabilityAggregationService(Logger logger, BrandService brandService, BrandReliabilityFlag flag,
			ImpactScoreModels models) {
		super(logger);
		this.brandService = brandService;
		this.flag = flag;
		this.models = models;
	}

	@Override
	public void init(Collection<Product> datas) {
		super.init(datas);
		outcomes.clear();
		modelValues.clear();
		resolver = flag.verticals().isEmpty() ? null
				: new BrandReliabilityResolver(brandService, flag.excludedBrands(), LocalDate.now());
	}

	@Override
	public void onProduct(Product data, VerticalConfig vConf) {
		if (resolver == null || vConf == null || !flag.isActive(vConf.getId())) {
			return;
		}
		Product holder = holder(data, vConf.getId());
		BrandReliability reliability = resolver.resolve(holder, vConf.getId());
		outcomes.merge(reliability.outcome(), 1, Integer::sum);
		if (reliability.value() == null) {
			return;
		}
		double value = reliability.value();
		try {
			incrementCardinality(SCORE_NAME, value, vConf);
		} catch (ValidationException e) {
			throw new IllegalStateException(e);
		}
		Score score = new Score(SCORE_NAME, value);
		score.setAbsolute(new Cardinality());
		score.getAbsolute().setValue(value);
		Map<String, String> metadatas = new HashMap<>();
		metadatas.put(EDITION, reliability.edition().getEdition());
		metadatas.put(PUBLISHED_AT, reliability.edition().getPublishedAt());
		metadatas.put(FAMILY, reliability.family().getFamily());
		metadatas.put(URL, reliability.rating().getUrl());
		if (reliability.rating().getRetrievedAt() != null) {
			metadatas.put(RETRIEVED_AT, reliability.rating().getRetrievedAt());
		}
		score.setMetadatas(metadatas);
		if (holder != data) {
			ImpactScoreModels.writeProvenance(score, holder, "");
		}
		data.getScores().put(SCORE_NAME, score);
	}

	/** The page of the model whose value the product takes: the most frequent value, then the lowest; else itself. */
	private Product holder(Product data, String verticalId) {
		List<Product> pages = models.pages(data);
		if (pages.size() == 1) {
			return data;
		}
		List<ImpactScoreModels.Value> retained = modelValues.computeIfAbsent(pages, model -> {
			List<ImpactScoreModels.Value> values = new ArrayList<>();
			for (Product page : model) {
				Double value = resolver.resolve(page, verticalId).value();
				if (value != null) {
					values.add(new ImpactScoreModels.Value(page, value, new int[0], Set.of(), SCORE_NAME, "", null));
				}
			}
			return ImpactScoreModels.retained(values, SCORING);
		});
		return retained.isEmpty() ? data : ImpactScoreModels.giver(data, retained).page();
	}

	@Override
	public void done(Collection<Product> datas, VerticalConfig vConf) {
		if (resolver != null && vConf != null && flag.isActive(vConf.getId())) {
			dedicatedLogger.info("{} of vertical {}: {}", SCORE_NAME, vConf.getId(), outcomes);
		}
		super.done(datas, vConf);
	}

	@Override
	protected AttributeConfig effectiveScoring(String scoreName, VerticalConfig vConf) {
		return SCORE_NAME.equals(scoreName) ? SCORING : super.effectiveScoring(scoreName, vConf);
	}

	private static AttributeConfig scoring() {
		ScoreNormalizationParams params = new ScoreNormalizationParams();
		params.setFixedMin(0.0);
		params.setFixedMax(200.0);
		ScoreNormalizationConfig normalization = new ScoreNormalizationConfig();
		normalization.setMethod(ScoreNormalizationMethod.MINMAX_FIXED);
		normalization.setParams(params);
		ScoreScoringConfig scoring = new ScoreScoringConfig();
		scoring.setNormalization(normalization);
		AttributeConfig attribute = new AttributeConfig();
		attribute.setKey(SCORE_NAME);
		attribute.setAsScore(true);
		attribute.setScoring(scoring);
		return attribute;
	}

	/** Never imputed: a product without a value keeps none (study GOU-3874, section 5). */
	@Override
	protected boolean imputesMissingScores(VerticalConfig vConf) {
		return false;
	}
}
