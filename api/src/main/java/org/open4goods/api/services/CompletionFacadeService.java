
package org.open4goods.api.services;

import java.io.IOException;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.open4goods.api.services.completion.EprelCompletionService;
import org.open4goods.api.services.completion.IcecatCompletionService;
import org.open4goods.api.services.completion.ResourceCompletionService;
import org.open4goods.api.services.completion.WikidataCompletionService;
import org.open4goods.commons.services.AbstractCompletionService;
import org.open4goods.model.exceptions.InvalidParameterException;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * This service is in charge of building Product in realtime mode
 *
 * @author goulven
 *
 */

import org.open4goods.api.config.yml.ApiProperties;

public class CompletionFacadeService {

	protected static final Logger logger = LoggerFactory.getLogger(CompletionFacadeService.class);

	/** Batch timings, logged at INFO in prod (GOU-2099). */
	private static final Logger TIMINGS = LoggerFactory.getLogger(BatchService.TIMINGS_LOGGER);

	/** Number of completed products between two progress lines. */
	static final int PROGRESS_INTERVAL = 1000;

	private final ResourceCompletionService resourceCompletionService;
	private final IcecatCompletionService icecatCompletionService;
	private final EprelCompletionService eprelCompletionService;
	private final WikidataCompletionService wikidataCompletionService;
	private final ApiProperties apiProperties;

	public CompletionFacadeService(
			ResourceCompletionService resourceCompletionService,
			IcecatCompletionService icecatCompletionService,
			EprelCompletionService eprelCompletionService,
			WikidataCompletionService wikidataCompletionService,
			ApiProperties apiProperties) {
		this.resourceCompletionService = resourceCompletionService;
		this.icecatCompletionService = icecatCompletionService;
		this.eprelCompletionService = eprelCompletionService;
		this.wikidataCompletionService = wikidataCompletionService;
		this.apiProperties = apiProperties;
	}

	/**
	 * Complete the provided products with all completors.
	 *
	 * <p>Logs on the batch timings logger ({@link BatchService#TIMINGS_LOGGER}, INFO in prod) the progress every
	 * {@link #PROGRESS_INTERVAL} products and, at the end, the time spent and the products processed and skipped
	 * by each completion service (GOU-2099).
	 *
	 * @param products the products to enrich
	 * @param vertical the vertical context
	 * @return the counters of the pass
	 */
	public CompletionTimings processAll(Set<Product> products, VerticalConfig vertical) {
		logger.info("Completing {} products", products.size());
		String verticalId = vertical == null ? null : vertical.getId();
		CompletionTimings timings = new CompletionTimings();
		WikidataCompletionService.Outcomes wikidataBefore = wikidataCompletionService.outcomes();
		ResourceCompletionService.ImageOutcomes imagesBefore = resourceCompletionService.imageOutcomes();
		long start = System.nanoTime();
		int concurrency = apiProperties.getCompletionConcurrency();
		if (concurrency <= 1) {
			products.forEach(product -> complete(vertical, product, timings, products.size(), start));
		} else {
			java.util.concurrent.Semaphore semaphore = new java.util.concurrent.Semaphore(concurrency);
			try (var executor = java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()) {
				for (Product product : products) {
					executor.submit(() -> {
						try {
							semaphore.acquire();
							try {
								complete(vertical, product, timings, products.size(), start);
							} finally {
								semaphore.release();
							}
						} catch (InterruptedException e) {
							Thread.currentThread().interrupt();
							logger.error("Product completion interrupted for product {}", product.getId(), e);
						}
					});
				}
			}
		}
		TIMINGS.info("Completion of vertical {} : {} products in {} s, concurrency {} ; {}{}{}", verticalId,
				products.size(), (System.nanoTime() - start) / 1_000_000_000L, concurrency, timings.summary(),
				wikidataOutcomes(wikidataBefore), imageOutcomes(imagesBefore));
		return timings;
	}

	/**
	 * Outcomes of the Wikidata completion during this pass, to measure the yield of its brand+model fallback
	 * (GOU-3242). The verticals of the batch run one after another: the difference is that of the vertical.
	 *
	 * @param before the counts taken at the start of the pass
	 * @return {@code " ; Wikidata outcomes: ..."}, or empty when no count is available
	 */
	private String wikidataOutcomes(WikidataCompletionService.Outcomes before) {
		WikidataCompletionService.Outcomes after = wikidataCompletionService.outcomes();
		if (before == null || after == null) {
			return "";
		}
		return " ; Wikidata outcomes: " + after.minus(before).summary();
	}

	/**
	 * Image analysis of this pass (GOU-5526): images analysed, images that took the analysis of an identical file, and
	 * images left out before their analysis as duplicates or as too small. Same difference as
	 * {@link #wikidataOutcomes}.
	 *
	 * @param before the counts taken at the start of the pass
	 * @return {@code " ; Image outcomes: ..."}, or empty when no count is available
	 */
	private String imageOutcomes(ResourceCompletionService.ImageOutcomes before) {
		ResourceCompletionService.ImageOutcomes after = resourceCompletionService.imageOutcomes();
		if (before == null || after == null) {
			return "";
		}
		return " ; Image outcomes: " + after.minus(before).summary();
	}

	/**
	 * Runs every completion service on a product, in order. A service that throws is logged and counted as
	 * failed, and the following ones still run for this product (GOU-2273).
	 */
	private void complete(VerticalConfig vertical, Product product, CompletionTimings timings, int total, long start) {
		for (AbstractCompletionService service : completionServices()) {
			String name = service.getClass().getSimpleName();
			long callStart = System.nanoTime();
			try {
				boolean processed = service.process(vertical, product);
				timings.record(name, processed, System.nanoTime() - callStart);
			} catch (Exception e) {
				timings.recordFailure(name, System.nanoTime() - callStart);
				logger.error("Error completing product {} with {}", product.getId(), name, e);
			}
		}
		long done = timings.productDone();
		if (done % PROGRESS_INTERVAL == 0) {
			TIMINGS.info("Completion of vertical {} : {}/{} products in {} s ; {}",
					vertical == null ? null : vertical.getId(), done, total,
					(System.nanoTime() - start) / 1_000_000_000L, timings.summary());
		}
	}

	/**
	 * @return the completion services, in the order they run on each product
	 */
	private List<AbstractCompletionService> completionServices() {
		return List.of(resourceCompletionService, icecatCompletionService, eprelCompletionService,
				wikidataCompletionService);
	}

	///////////////////////////////////
	// Resource completion
	///////////////////////////////////
	public void resourceCompletionAll() throws InvalidParameterException, IOException {
		logger.warn("Completing verticals with resources");
		resourceCompletionService.completeAll(false);
	}

	///////////////////////////////////
	// Genai completion
	///////////////////////////////////



	///////////////////////////////////
	// Eprel completion
	///////////////////////////////////
	public void eprelCompletionAll() throws InvalidParameterException, IOException {
		logger.warn("Completing verticals with eprel");
		eprelCompletionService.completeAll(true);
	}

	/**
	 * Searches EPREL again for these products, whatever the date of their last search, without writing them (GOU-5867).
	 * Unlike {@link #processAll}, the failure of one search fails the call: none of these products should then be written.
	 *
	 * @param products products of the vertical, completed in place by {@code api.completion-concurrency} threads
	 * @param vertical the vertical context
	 * @throws IllegalStateException if a search failed, or a read of the EPREL models of a brand: a product can then have
	 *                               lost a right match
	 */
	public void replayEprel(Collection<Product> products, VerticalConfig vertical) {
		long failedBefore = eprelCompletionService.failedBrandModelReads();
		List<Callable<Void>> searches = products.stream().<Callable<Void>>map(product -> () -> {
			eprelCompletionService.processProduct(vertical, product);
			return null;
		}).toList();
		try (ExecutorService executor = Executors.newFixedThreadPool(Math.max(1, apiProperties.getCompletionConcurrency()),
				Thread.ofPlatform().daemon().name("eprel-replay-", 0).factory())) {
			for (Future<Void> search : executor.invokeAll(searches)) {
				search.get();
			}
		} catch (ExecutionException e) {
			throw new IllegalStateException("EPREL search failed: " + e.getCause(), e.getCause());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("EPREL replay interrupted", e);
		}
		long failed = eprelCompletionService.failedBrandModelReads() - failedBefore;
		if (failed > 0) {
			throw new IllegalStateException("EPREL models of a brand not read, " + failed + " times");
		}
	}

	///////////////////////////////////
	// Icecat completion
	///////////////////////////////////
	public void icecatCompletionAll() throws InvalidParameterException, IOException {
		logger.warn("Completing verticals with icecat");
		icecatCompletionService.completeAll(true);
	}


}
