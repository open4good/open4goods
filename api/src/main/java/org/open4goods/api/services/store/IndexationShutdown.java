package org.open4goods.api.services.store;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.IndexationQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;
import org.springframework.scheduling.concurrent.ExecutorConfigurationSupport;

/**
 * Empties the indexation queues when the api stops (GOU-5092): first the fragments, whose aggregation feeds the product
 * queues, then the products. Each queue refuses any further element once its turn comes.
 *
 * <p>Spring stops the lifecycle beans before it destroys any bean: the Elasticsearch client and the feed workers are
 * still up. {@link #stop()} blocks until the queues are empty or the timeout is over, so
 * {@code spring.lifecycle.timeout-per-shutdown-phase}, which only bounds the asynchronous stops, never cuts it.
 *
 * <p>That property does bound the phases before this one. A scheduled task still running at its end (a long batch) is
 * no longer waited for: the products it queues afterwards are refused. The threads the api starts outside Spring
 * (reference projection, batch of a vertical on demand) are not waited for either.
 */
public class IndexationShutdown implements SmartLifecycle {

	/**
	 * Just below the executors and schedulers of Spring, themselves far below the web server: phases stop from the
	 * highest to the lowest, so what the last requests and scheduled tasks queue is still written.
	 */
	static final int PHASE = ExecutorConfigurationSupport.DEFAULT_PHASE - 1;

	private static final Logger logger = LoggerFactory.getLogger(IndexationShutdown.class);

	private final DataFragmentStoreService fragments;

	private final ProductRepository products;

	private final Duration timeout;

	private final Runnable afterStopWithoutLoss;

	private volatile boolean running;

	/**
	 * @param timeout longest time to empty all the queues
	 */
	public IndexationShutdown(DataFragmentStoreService fragments, ProductRepository products, Duration timeout) {
		this(fragments, products, timeout, () -> { });
	}

	/**
	 * @param timeout              longest time to empty all the queues
	 * @param afterStopWithoutLoss called once the queues are empty, when none of their elements was lost: every fragment
	 *                             queued before the stop is written to the index (GOU-5539)
	 */
	public IndexationShutdown(DataFragmentStoreService fragments, ProductRepository products, Duration timeout,
			Runnable afterStopWithoutLoss) {
		this.fragments = fragments;
		this.products = products;
		this.timeout = timeout;
		this.afterStopWithoutLoss = afterStopWithoutLoss;
	}

	@Override
	public void start() {
		running = true;
	}

	@Override
	public void stop() {
		running = false;
		long start = System.nanoTime();
		products.beforeStopIndexation();
		// The last third is kept for the products: they hold work already done, the next feed read brings the fragments back
		List<IndexationQueue.Drained> drained = new ArrayList<>();
		drained.add(fragments.stopAggregation(timeout.dividedBy(2), timeout.dividedBy(6)));
		log(drained.getFirst());
		Duration left = timeout.minusNanos(System.nanoTime() - start);
		List<IndexationQueue.Drained> productQueues = products.stopIndexation(left.isNegative() ? Duration.ZERO : left);
		productQueues.forEach(this::log);
		drained.addAll(productQueues);
		logger.info("Indexation queues stopped in {} ms", (System.nanoTime() - start) / 1_000_000);
		if (drained.stream().allMatch(queue -> queue.lost() == 0)) {
			try {
				afterStopWithoutLoss.run();
			} catch (RuntimeException e) {
				logger.error("Api shutdown: the end of the indexation queues could not be recorded", e);
			}
		}
	}

	private void log(IndexationQueue.Drained drained) {
		if (drained.lost() > 0) {
			logger.error("Api shutdown: {} elements of the {} queue lost, {} not handled in time (limit of {} for all the "
					+ "queues) and {} in error", drained.lost(), drained.queue(), drained.pending(), timeout,
					drained.failed());
		}
		if (drained.refused() > 0) {
			logger.warn("Api shutdown: {} elements refused by the {} queue since it closed", drained.refused(),
					drained.queue());
		}
	}

	@Override
	public boolean isRunning() {
		return running;
	}

	/** A closed queue does not open again. */
	@Override
	public boolean isPauseable() {
		return false;
	}

	@Override
	public int getPhase() {
		return PHASE;
	}
}
