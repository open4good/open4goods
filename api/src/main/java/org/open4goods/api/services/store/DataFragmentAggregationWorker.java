package org.open4goods.api.services.store;

import java.util.HashSet;
import java.util.List;

import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.services.productrepository.workers.IndexationQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
/**
 * Worker thread that asynchronously dequeue the DataFragments from the file queue. It
 * @author goulven
 *
 */
public class DataFragmentAggregationWorker implements Runnable {


	private static final Logger logger = LoggerFactory.getLogger(DataFragmentAggregationWorker.class);

	/** The service used to "atomically" fetch and store / update DataFragments **/
	private final DataFragmentStoreService  service;

	/** Partition of the queue this worker takes from (GOU-5665) **/
	private final int partition;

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
	 * @param dataFragmentStoreService
	 * @param partition the partition of the queue it takes from, alone
	 * @param dequeuePageSize
	 */
	public DataFragmentAggregationWorker(final DataFragmentStoreService dataFragmentStoreService, final int partition, final int dequeuePageSize, final int pauseDuration, String workerName) {
		service = dataFragmentStoreService;
		this.partition = partition;
		this.dequeuePageSize = dequeuePageSize;
		this.pauseDuration = pauseDuration;
		this.workerName = workerName;
	}

	@Override
	public void run() {
		final IndexationQueue<DataFragment> queue = service.getQueue();
		while (!queue.isFinished(partition)) {
			try {
				final IndexationQueue.Batch<DataFragment> batch = queue.take(partition, dequeuePageSize, 0);
				if (batch == null) {
					// A pause rather than a wait for the next fragment: the fragments gather into larger batches
					logger.debug("No DataFragments to dequeue. Will sleep {}ms",pauseDuration);
					queue.pause(pauseDuration + (int) (Math.random() * 1000));
					continue;
				}
				List<DataFragment> lost = batch.items();
				try {
					lost = service.aggregateAndstore(new HashSet<>(batch.items()));
				} finally {
					service.batchEnded(batch, lost);
				}
				logger.info("{} has handled {} DataFragments. {} Remaining in queue", workerName, batch.items().size(), queue.size());
			} catch (final Exception e) {
				logger.error("Error while dequeing DataFragments",e);
			}
		}
		logger.info("{} thread terminated", workerName);
	}
}
