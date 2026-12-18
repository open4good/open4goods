package org.open4goods.api.services.aggregation.services.batch.scores;

import java.time.LocalDate;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.TreeMap;

import org.open4goods.api.config.yml.BrandReliabilityFlag;
import org.open4goods.api.services.aggregation.services.batch.scores.BrandReliabilityResolver.BrandReliability;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;

/**
 * Sets the {@value #SCORE_NAME} score of the products of the verticals of the {@link BrandReliabilityFlag} (none by
 * default), with the value of the {@link BrandReliabilityResolver}; elsewhere it writes nothing (GOU-4405).
 *
 * <p>The score is never imputed, whatever the methodology version. It is in no ImpactScore matrix: no weight reads it
 * until a separate change wires it in.
 */
public class BrandReliabilityAggregationService extends AbstractScoreAggregationService {

	public static final String SCORE_NAME = "BRAND_RELIABILITY";

	/** Metadata keys of the score: the source of the value. */
	public static final String EDITION = "edition";
	public static final String PUBLISHED_AT = "publishedAt";
	public static final String FAMILY = "family";
	public static final String URL = "url";
	public static final String RETRIEVED_AT = "retrievedAt";

	private final BrandService brandService;
	private final BrandReliabilityFlag flag;

	/** Resolver of this run, set by {@link #init} when the flag lists a vertical. */
	private BrandReliabilityResolver resolver;
	/** Products per outcome in this run, logged by {@link #done}. */
	private final Map<String, Integer> outcomes = new TreeMap<>();

	public BrandReliabilityAggregationService(Logger logger, BrandService brandService, BrandReliabilityFlag flag) {
		super(logger);
		this.brandService = brandService;
		this.flag = flag;
	}

	@Override
	public void init(Collection<Product> datas) {
		super.init(datas);
		outcomes.clear();
		resolver = flag.verticals().isEmpty() ? null
				: new BrandReliabilityResolver(brandService, flag.excludedBrands(), LocalDate.now());
	}

	@Override
	public void onProduct(Product data, VerticalConfig vConf) {
		if (resolver == null || vConf == null || !flag.isActive(vConf.getId())) {
			return;
		}
		BrandReliability reliability = resolver.resolve(data, vConf.getId());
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
		data.getScores().put(SCORE_NAME, score);
	}

	@Override
	public void done(Collection<Product> datas, VerticalConfig vConf) {
		if (resolver != null && vConf != null && flag.isActive(vConf.getId())) {
			dedicatedLogger.info("{} of vertical {}: {}", SCORE_NAME, vConf.getId(), outcomes);
		}
		super.done(datas, vConf);
	}

	/** Never imputed: a product without a value keeps none (study GOU-3874, section 5). */
	@Override
	protected boolean imputesMissingScores(VerticalConfig vConf) {
		return false;
	}
}
