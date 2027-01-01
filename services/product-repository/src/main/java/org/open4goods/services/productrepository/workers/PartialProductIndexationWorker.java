package org.open4goods.services.productrepository.workers;

import java.util.function.Predicate;

import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.elasticsearch.BulkFailureException;
/**
 * Worker thread that asynchronously dequeue the DataFragments from the file queue. It
 * @author goulven
 *
 */
public class PartialProductIndexationWorker implements Runnable {


	private static final Logger logger = LoggerFactory.getLogger(PartialProductIndexationWorker.class);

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
	public PartialProductIndexationWorker(final ProductRepository owningService, final int dequeuePageSize, final int pauseDuration, String workerName) {
		service = owningService;
		this.dequeuePageSize = dequeuePageSize;
		this.pauseDuration = pauseDuration;
		this.workerName = workerName;
	}

	@Override
	public void run() {

		final IndexationQueue<ProductPartialUpdateHolder> queue = service.getPartialProductQueue();
		while (!queue.isFinished()) {
			try {
				// The batch keeps the queue order: two updates of a product in one bulk apply in the order they were queued
				final IndexationQueue.Batch<ProductPartialUpdateHolder> batch = queue.take(dequeuePageSize, pauseDuration);
				if (batch != null) {
					update(queue, batch);
				}
			} catch (final Exception e) {
				logger.error("Error while dequeing DataFragments",e);
			}
		}
		logger.info("{} thread terminated", workerName);
	}

	private void update(IndexationQueue<ProductPartialUpdateHolder> queue, IndexationQueue.Batch<ProductPartialUpdateHolder> batch) {
		int notWritten = batch.items().size();
		Predicate<ProductPartialUpdateHolder> written = update -> false;
		try {
			service.bulkUpdateDocument(batch.items());
			notWritten = 0;
			written = update -> true;
			logger.info ("{} has indexed {} products. {} Remaining in queue",workerName,  batch.items().size(), queue.size());
		} catch (final BulkFailureException e) {
			// Only the failed elements are lost: the others of the bulk are written. No stack, the ids tell enough
			notWritten = e.getFailedDocuments() == null ? 0 : e.getFailedDocuments().size();
			written = IndexationRejections.writtenDespite(e, ProductPartialUpdateHolder::getProductId);
			logger.warn("{}: {} products not written by the partial bulk (id={}), they stay stale until the next update",
					workerName, notWritten, e.getFailedDocuments());
		} finally {
			queue.done(batch, notWritten, written);
		}
	}
}
