package org.open4goods.services.productrepository.workers;

import java.util.List;
import java.util.function.Predicate;

import org.open4goods.model.product.Product;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.BulkFailureException;
/**
 * Worker thread that asynchronously dequeue the DataFragments from the file queue. It
 * @author goulven
 *
 */
public class FullProductIndexationWorker implements Runnable {


	private static final Logger logger = LoggerFactory.getLogger(FullProductIndexationWorker.class);

	/** The service used to "atomically" fetch and store / update DataFragments **/
	private final ProductRepository service;

	/** Size of pages that will be bulked to the DataFragmentStore**/
	private final int dequeuePageSize;

	/** The duration of the worker thread pause when nothing to get from the queue **/
	private final int pauseDuration;

	/**
	 * The worker name
	 */
	private final String workerName;

	/**
	 * Constructor
	 * @param owningService
	 * @param dequeuePageSize
	 */
	public FullProductIndexationWorker(final ProductRepository owningService, final int dequeuePageSize, final int pauseDuration, String workerName) {
		service = owningService;
		this.dequeuePageSize = dequeuePageSize;
		this.pauseDuration = pauseDuration;
		this.workerName = workerName;
	}

	@Override
	public void run() {

		while (!service.getFullProductQueue().isFinished()) {
			try {
				indexNextPage();
			} catch (final Exception e) {
				logger.error("Error while dequeing DataFragments",e);
			}
		}
		logger.info("{} thread terminated", workerName);
	}

	/**
	 * Indexes the next page of the queue, waiting at most {@code pauseDuration} for its first product. The
	 * documents Elasticsearch refuses are counted in {@link ProductRepository#getFullIndexationRejections()}
	 * (GOU-4535): the others of the bulk are written. When the write fails as a whole, all its products are counted
	 * there (GOU-4852): they are not queued again.
	 *
	 * @throws InterruptedException if interrupted while waiting for a product
	 */
	void indexNextPage() throws InterruptedException {
		final IndexationQueue<Product> queue = service.getFullProductQueue();
		// The batch keeps the queue order: two updates of a product in one bulk apply in the order they were queued
		final IndexationQueue.Batch<Product> batch = queue.take(dequeuePageSize, pauseDuration);
		if (batch == null) {
			return;
		}
		final List<Product> buffer = batch.items();
		int notWritten = buffer.size();
		Predicate<Product> written = product -> false;
		try {
			service.store(buffer);
			notWritten = 0;
			written = product -> true;
			logger.info ("{} has indexed {} products. {} Remaining in queue",workerName,  buffer.size(), queue.size());
		} catch (final BulkFailureException e) {
			int rejected = service.getFullIndexationRejections().record(e);
			notWritten = rejected;
			written = IndexationRejections.writtenDespite(e, Product::getId);
			// No stack: the ids and the reasons tell enough
			logger.error("{}: {} of {} products rejected by Elasticsearch, not written: {}", workerName, rejected,
					buffer.size(), e.getFailedDocuments());
		} catch (final RuntimeException e) {
			service.getFullIndexationRejections().record(buffer.size(), e);
			logger.error("Error while dequeing DataFragments, {}: up to {} products not written", workerName,
					buffer.size(), e);
		} finally {
			queue.done(batch, notWritten, written);
		}
	}
}
