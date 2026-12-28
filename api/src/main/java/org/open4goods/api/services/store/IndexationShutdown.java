package org.open4goods.api.services.store;

import java.time.Duration;

import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.IndexationQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Empties the indexation queues when the api stops (GOU-5092): first the fragments, whose aggregation feeds the product
 * queues, then the products. Each queue refuses any further element once its turn comes.
 *
 * <p>Spring stops the lifecycle beans before it destroys any bean: the Elasticsearch client, the feed workers and the
 * scheduler are still up. {@link #stop()} blocks until the queues are empty or the timeout is over, so
 * {@code spring.lifecycle.timeout-per-shutdown-phase}, which only bounds the asynchronous stops, never cuts it.
 */
public class IndexationShutdown implements SmartLifecycle {

	/**
	 * Below the scheduler ({@code DEFAULT_PHASE}) and the web server ({@code DEFAULT_PHASE - 1024} and {@code - 2048}):
	 * what the last scheduled tasks and requests queue is still written.
	 */
	static final int PHASE = DEFAULT_PHASE - 4096;

	private static final Logger logger = LoggerFactory.getLogger(IndexationShutdown.class);

	private final DataFragmentStoreService fragments;

	private final ProductRepository products;

	private final Duration timeout;

	private volatile boolean running;

	/**
	 * @param timeout longest time to empty all the queues
	 */
	public IndexationShutdown(DataFragmentStoreService fragments, ProductRepository products, Duration timeout) {
		this.fragments = fragments;
		this.products = products;
		this.timeout = timeout;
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
		log(fragments.stopAggregation(timeout.multipliedBy(2).dividedBy(3), timeout.dividedBy(6)));
		Duration left = timeout.minusNanos(System.nanoTime() - start);
		products.stopIndexation(left.isNegative() ? Duration.ZERO : left).forEach(this::log);
		logger.info("Indexation queues stopped in {} ms", (System.nanoTime() - start) / 1_000_000);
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
