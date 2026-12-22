package org.open4goods.services.productrepository.workers;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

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

		// TODO : exit thread condition
		while (true) {
			try {
				indexNextPage();
			} catch (final Exception e) {
				logger.error("Error while dequeing DataFragments",e);
			}
		}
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
		Product firstItem = service.getFullProductQueue().poll(pauseDuration, TimeUnit.MILLISECONDS);
		if (firstItem == null) {
			return;
		}
		// A list keeps the queue order: two updates of a product in one bulk apply in the order they were queued
		final List<Product> buffer = new ArrayList<>();
		buffer.add(firstItem);
		service.getFullProductQueue().drainTo(buffer, dequeuePageSize - 1);

		try {
			service.store(buffer);
			logger.info ("{} has indexed {} products. {} Remaining in queue",workerName,  buffer.size(), service.getFullProductQueue().size());
		} catch (final BulkFailureException e) {
			int rejected = service.getFullIndexationRejections().record(e);
			// No stack: the ids and the reasons tell enough
			logger.error("{}: {} of {} products rejected by Elasticsearch, not written: {}", workerName, rejected,
					buffer.size(), e.getFailedDocuments());
		} catch (final RuntimeException e) {
			service.getFullIndexationRejections().record(buffer.size(), e);
			logger.error("Error while dequeing DataFragments, {}: up to {} products not written", workerName,
					buffer.size(), e);
		}
	}
}
