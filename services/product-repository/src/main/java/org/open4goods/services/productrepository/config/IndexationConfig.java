package org.open4goods.services.productrepository.config;

import java.time.Duration;

public class IndexationConfig {
	
	/**
	 * Max size of the blocking queue for products
	 */
	int productsQueueMaxSize = 5000;
	
	/**
	 * Max size of the blocking queue for partial products
	 */
	int partialProductsQueueMaxSize = 5000;

	/**
	 * Max size of the blocking queue for products
	 */
	int datafragmentQueueMaxSize = 20000;
	
	/**
	 * Bulk size  (applied for update of datafragments, means on fetching and processing in elastic cluster)
	 */
	
	int dataFragmentbulkPageSize = 200;

	int productsbulkPageSize = 200;

	int partialProductsbulkPageSize = 300;
	
	/**
	 * Number of conccurent workers for product (only save in es)
	 */
	int productWorkers = 2;
	
	int partialProductWorkers = 2;
	
	
	/**
	 * Number of concurent workers for datafragments aggregation (means retrieve from cluster, update and save bck)
	 */
	int dataFragmentworkers = 2;
	
	
	/**
	 * Duration of pause when no elements in the queue
	 */
	int pauseDuration = 4000;

	/**
	 * Number of retries Elasticsearch performs on a version conflict (409) of a scripted update.
	 * Several writers (partial and full workers, score cleanup) touch the same document.
	 */
	int updateRetryOnConflict = 3;

	/**
	 * Longest time the api takes at shutdown to empty the fragment and product queues (GOU-5092). It must stay below
	 * the time the deployment leaves before a SIGKILL, which also covers the running scheduled tasks and requests.
	 */
	private Duration shutdownTimeout = Duration.ofSeconds(25);

	/**
	 * Longest time a batch keeps its marker, once computed, for the products it queued to be written (GOU-5092).
	 */
	private Duration batchWriteTimeout = Duration.ofMinutes(10);

	public Duration getShutdownTimeout() {
		return shutdownTimeout;
	}
	public void setShutdownTimeout(Duration shutdownTimeout) {
		this.shutdownTimeout = shutdownTimeout;
	}
	public Duration getBatchWriteTimeout() {
		return batchWriteTimeout;
	}
	public void setBatchWriteTimeout(Duration batchWriteTimeout) {
		this.batchWriteTimeout = batchWriteTimeout;
	}
	public int getDataFragmentBulkPageSize() {
		return dataFragmentbulkPageSize;
	}
	public void setDataFragmentBulkPageSize(int dequeueSize) {
		this.dataFragmentbulkPageSize = dequeueSize;
	}
	public int getProductWorkers() {
		return productWorkers;
	}
	public void setProductWorkers(int workers) {
		this.productWorkers = workers;
	}
	public int getUpdateRetryOnConflict() {
		return updateRetryOnConflict;
	}
	public void setUpdateRetryOnConflict(int updateRetryOnConflict) {
		this.updateRetryOnConflict = updateRetryOnConflict;
	}
	public int getPauseDuration() {
		return pauseDuration;
	}
	public void setPauseDuration(int pauseDuration) {
		this.pauseDuration = pauseDuration;
	}
	public int getProductsQueueMaxSize() {
		return productsQueueMaxSize;
	}
	public void setProductsQueueMaxSize(int queueMaxSize) {
		this.productsQueueMaxSize = queueMaxSize;
	}
	public int getDataFragmentworkers() {
		return dataFragmentworkers;
	}
	public void setDataFragmentworkers(int dataFragmentworkers) {
		this.dataFragmentworkers = dataFragmentworkers;
	}
	public int getDatafragmentQueueMaxSize() {
		return datafragmentQueueMaxSize;
	}
	public void setDatafragmentQueueMaxSize(int datafragmentQueueMaxSize) {
		this.datafragmentQueueMaxSize = datafragmentQueueMaxSize;
	}
	public int getProductsbulkPageSize() {
		return productsbulkPageSize;
	}
	public void setProductsbulkPageSize(int productsbulkPageSize) {
		this.productsbulkPageSize = productsbulkPageSize;
	}
	public int getDataFragmentbulkPageSize() {
		return dataFragmentbulkPageSize;
	}
	public int getPartialProductsQueueMaxSize() {
		return partialProductsQueueMaxSize;
	}
	public void setPartialProductsQueueMaxSize(int partialProductsQueueMaxSize) {
		this.partialProductsQueueMaxSize = partialProductsQueueMaxSize;
	}
	public void setDataFragmentbulkPageSize(int dataFragmentbulkPageSize) {
		this.dataFragmentbulkPageSize = dataFragmentbulkPageSize;
	}
	public int getPartialProductsbulkPageSize() {
		return partialProductsbulkPageSize;
	}
	public void setPartialProductsbulkPageSize(int partialProductsbulkPageSize) {
		this.partialProductsbulkPageSize = partialProductsbulkPageSize;
	}
	public int getPartialProductWorkers() {
		return partialProductWorkers;
	}
	public void setPartialProductWorkers(int partialProductWorkers) {
		this.partialProductWorkers = partialProductWorkers;
	}
	


}
