package org.open4goods.api.services.aggregation.aggregator;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.open4goods.api.services.aggregation.AbstractAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.AbstractScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.AppliedScale;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreModels;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Batch-mode aggregator that drives the scoring pipeline for a collection of products.
 *
 * <p>For each registered {@link AbstractAggregationService}, the aggregator runs the
 * full lifecycle in order:
 * <ol>
 *   <li>{@link AbstractAggregationService#init(Collection)} — reset cardinalities and state</li>
 *   <li>{@link AbstractAggregationService#onProduct(Product, VerticalConfig)} for every product</li>
 *   <li>{@link AbstractAggregationService#done(Collection, VerticalConfig)} — post-compute
 *       (relativisation, ranking, etc.)</li>
 * </ol>
 *
 * <p>Services are executed sequentially; each service's {@code done()} output is visible
 * to the next service's {@code init()}.
 *
 * <p>Scoring services hold run-scoped state ({@code init} resets it): a new aggregator and new
 * services are built for each scoring run, unlike the shared {@link StandardAggregator}.
 */
public class ScoringBatchedAggregator extends AbstractAggregator {

	private static final Logger logger = LoggerFactory.getLogger(ScoringBatchedAggregator.class);

	private final ImpactScoreModels models;

	/**
	 * Creates a new aggregator with the given ordered list of scoring services.
	 *
	 * @param services ordered list of {@link AbstractAggregationService} implementations
	 */
	public ScoringBatchedAggregator(final List<AbstractAggregationService> services) {
		this(services, ImpactScoreModels.NONE);
	}

	/**
	 * Creates an aggregator that counts each model once.
	 *
	 * @param services ordered list of {@link AbstractAggregationService} implementations
	 * @param models   the models of the run, those the services got
	 */
	public ScoringBatchedAggregator(final List<AbstractAggregationService> services, final ImpactScoreModels models) {
		super(services);
		this.models = models;
	}

	/**
	 * Runs every registered scoring service through its full lifecycle against the
	 * provided product collection.
	 *
	 * <p>An {@link AggregationSkipException} thrown for one product is logged and skips that
	 * product for that service only: the remaining products and services continue.
	 *
	 * <p>Any other exception stops the whole scoring run, on purpose: services such as
	 * {@code CleanScoreAggregationService} clear the scores in {@code init}, so going on would
	 * leave products without scores. The id of the product and the name of the service are
	 * logged, then the exception is rethrown; {@code BatchService} then indexes nothing for the
	 * vertical (GOU-2273). An exception in the {@code init} or {@code done} of a service stops the
	 * run the same way, and the log names the service and the vertical (GOU-2280).
	 *
	 * <p>With {@link ImpactScoreModels}, one page per model enters the statistics and the ranks; the others are scored as
	 * {@link #scoreOutsideCohort} does, then take the ranks of their model (GOU-5878).
	 *
	 * @param datas products to score; modified in-place
	 * @param vConf vertical configuration driving score definitions and weights
	 * @return the normalization applied to each score, merged over the scoring services (a later service wins);
	 *         written to the ImpactScore scale file (GOU-5818)
	 */
	public Map<String, AppliedScale> score(final Collection<Product> datas, final VerticalConfig vConf) {

		Collection<Product> counted = models.counted(datas);
		Map<String, AppliedScale> appliedScales = scoreCounted(counted, vConf);
		if (counted != datas) {
			Set<Product> notCounted = new HashSet<>(datas);
			counted.forEach(notCounted::remove);
			scoreOutsideCohort(notCounted, vConf);
			models.shareRanks(counted, notCounted);
		}
		return appliedScales;
	}

	private Map<String, AppliedScale> scoreCounted(final Collection<Product> datas, final VerticalConfig vConf) {
		Map<String, AppliedScale> appliedScales = new HashMap<>();
		int count = datas.size();
		for (final AbstractAggregationService service : services) {
			String name = service.getClass().getSimpleName();

			logger.info("Batching {} products using {} service", count, name);

			runStep("Initialisation", name, vConf, () -> service.init(datas));

			logger.info("Processing {} products using {} service", count, name);

			processProducts(service, name, datas, vConf);

			logger.info("Post computing {} products using {} service", count, name);

			runStep("Post computing", name, vConf, () -> service.done(datas, vConf));
			if (service instanceof AbstractScoreAggregationService scoreService) {
				appliedScales.putAll(scoreService.getAppliedScales());
			}
		}
		return appliedScales;
	}

	/**
	 * Scores products outside the cohort with the scales {@link #score} has just applied to it: same services, same
	 * order, but these products enter neither the statistics nor the ranks (GOU-5912). To be called after
	 * {@link #score}, on the same aggregator: the services hold the statistics of the cohort. The cohort is already
	 * final, this call changes nothing on it. An exception stops the run, as in {@link #score}.
	 *
	 * @param products products outside the cohort; modified in-place
	 * @param vConf    vertical configuration, the one of the cohort
	 */
	public void scoreOutsideCohort(final Collection<Product> products, final VerticalConfig vConf) {
		for (final AbstractAggregationService service : services) {
			if (service instanceof AbstractScoreAggregationService scoreService) {
				String name = service.getClass().getSimpleName();
				runStep("Initialisation outside the cohort", name, vConf, () -> scoreService.initOutsideCohort(products));
				processProducts(service, name, products, vConf);
				runStep("Post computing outside the cohort", name, vConf,
						() -> scoreService.doneOutsideCohort(products, vConf));
			}
		}
	}

	private static void processProducts(final AbstractAggregationService service, final String name,
			final Collection<Product> products, final VerticalConfig vConf) {
		for (Product p : products) {
			try {
				service.onProduct(p, vConf);
			} catch (AggregationSkipException e) {
				logger.info("Product {} skipped during batch scoring by {}: {}", p.getId(), name, e.getMessage());
			} catch (RuntimeException e) {
				// Callers log the stack trace
				logger.error("Scoring of product {} failed in {}, the scoring run stops: {}",
						p.getId(), name, e.toString());
				throw e;
			}
		}
	}

	/**
	 * Runs the {@code init} or {@code done} step of a scoring service. A failure is logged with the
	 * name of the service and the vertical, then rethrown: the scoring run stops.
	 */
	private static void runStep(final String step, final String serviceName, final VerticalConfig vConf,
			final Runnable call) {
		try {
			call.run();
		} catch (RuntimeException e) {
			// Callers log the stack trace
			logger.error("{} of the scoring service {} failed for vertical {}, the scoring run stops: {}", step,
					serviceName, vConf == null ? null : vConf.getId(), e.toString());
			throw e;
		}
	}

}
