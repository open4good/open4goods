package org.open4goods.api.services.store;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.DatasourceOfferActivityService;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.commons.exceptions.AggregationSkipException;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.Standardisable;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.exceptions.ValidationException;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.services.ProductRepository.AggregationLookup;
import org.open4goods.services.productrepository.workers.FullProductIndexationWorker;
import org.open4goods.services.productrepository.workers.IndexationQueue;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.annotation.PreDestroy;

/**
 * This service is in charge of DataFragments update and persistence. All
 * indexation request are queued in a file. This queue is asynchronously read by
 * {@link FullProductIndexationWorker} in order to "bulk" and delay the
 * DataFragments update operations through {@link DataFragmentRepository} .<br/>
 *
 * It also provides mechanism to stop indexation (and keep data in the persisted
 * file), and to perform "direct" updates without giving up to the file buffer
 * @author Goulven.Furet
 *
 */

public class DataFragmentStoreService implements FragmentProgress, WriteProgress {

	private static final Logger logger = LoggerFactory.getLogger(DataFragmentStoreService.class);

	/**
	 * Longest wait of a fragment for the former write of its product (GOU-5665). A write normally ends within seconds;
	 * the full product queue holds a few thousand products at most.
	 */
	static final Duration WRITE_WAIT = Duration.ofMinutes(5);


	public StandardiserService standardiserService;

	//	// If false, dataFragments are store in the file queue but not sent to the
	//	// DataFragmentRepository
	//	private final AtomicBoolean dequeueEnabled = new AtomicBoolean(true);

	private final IndexationQueue<DataFragment> queue;

	private ProductRepository aggregatedDataRepository;

	private AggregationFacadeService generationService;

	private final BarcodeValidationService barcodeValidationService;

	/** Dates the last offer of each datasource (GOU-2037). */
	private final DatasourceOfferActivityService offerActivityService;

	/** Date of the last fragment of each feed lost, with a failed batch (GOU-4953) or at the shutdown (GOU-5092). */
	private final Map<String, Long> lostFragments = new ConcurrentHashMap<>();


	/**
	 * 
	 * @param barcodeValidationService computes the product id of a fragment GTIN, the same one the identity aggregation indexes it under
	 * @param indexationConfig 
	 */
	public DataFragmentStoreService(StandardiserService standardiserService, AggregationFacadeService generationService, ProductRepository aggregatedDataRepository, BarcodeValidationService barcodeValidationService, IndexationConfig indexationConfig, DatasourceOfferActivityService offerActivityService) {


		this.standardiserService = standardiserService;
		this.aggregatedDataRepository = aggregatedDataRepository;
		this.generationService=generationService;
		this.barcodeValidationService = barcodeValidationService;
		this.offerActivityService = offerActivityService;
		
		// One partition per worker, by product id: two fragments of a product are never aggregated at the same time (GOU-5665)
		int workers = indexationConfig.getDataFragmentworkers();
		this.queue = new IndexationQueue<>("data fragments", indexationConfig.getDatafragmentQueueMaxSize(),
				Math.max(1, workers), this::partitionKey);

		for (int i = 0; i < workers; i++) {
			logger.info("Starting file queue consumer thread {}, with bulk page size of {} items",i, indexationConfig.getDataFragmentBulkPageSize() );
			new Thread(new DataFragmentAggregationWorker(this, i, indexationConfig.getDataFragmentBulkPageSize(), indexationConfig.getPauseDuration(),"datafragment-worker-"+i)).start();
		}
	}

	
	/**
	 * @return the id of the product of a fragment, the one it is aggregated into; 0 when its GTIN is invalid, the
	 *         aggregation then skips it
	 */
	private long partitionKey(DataFragment df) {
		Long id = barcodeValidationService.toProductId(df.gtin());
		return id == null ? 0L : id;
	}

	/** Closes the queue, so that the workers end when the context stops without {@link #stopAggregation}. */
	public @PreDestroy void destroy() {
		queue.close();
	}
	
	
	/**
	 * Add multiple dataFragments to the indexing queue
	 *
	 * @param dataFragments
	 */
	public void queueDataFragments(final Set<DataFragment> dataFragments) {
		for (final DataFragment df : dataFragments) {
			try {
				queueDataFragment(df);
			} catch (ValidationException e) {
				logger.warn("Cannot add {} because of validation errors : {}",df,e.getMessage());
			}
		}
	}

	/**
	 * Add an element to the indexing queue.
	 *
	 * <p>Returns silently (without throwing) when the fragment lacks a numeric GTIN or is a brand
	 * fragment — these are the most common rejection reasons and using exceptions for control flow
	 * there caused significant stack-trace allocation overhead under high-throughput ingestion.
	 *
	 * @param data the fragment to enqueue
	 * @throws ValidationException when the fragment fails deeper validation in {@link #preHandle}
	 */
//	@Timed(value = "queueDataFragment", description = "Validation, standardisation and addding to queue a DataFragment")
	public void queueDataFragment(final DataFragment data) throws ValidationException {

		if (data.isBrandFragment()) {
			logger.debug("Skipping brand fragment classical indexation {}", data);
			return;
		}

		// Fast-path rejection: fragments without a numeric GTIN are extremely common
		// (e.g. rows without an EAN in the feed). Using a guard return instead of
		// throwing ValidationException avoids stack-trace allocation for each such row.
		if (!StringUtils.isNumeric(data.gtin())) {
			logger.debug("Skipping fragment with no numeric gtin: {}", data);
			return;
		}

		preHandle(data);
		logger.debug("Queuing datafragment {}", data);
		enqueue(data);
	}

	/**
	 * Validates and standardises a data fragment before it enters the queue.
	 *
	 * <p>Note: the GTIN numeric check has been moved to the caller ({@link #queueDataFragment})
	 * to avoid expensive exception construction for the common no-GTIN case.
	 *
	 * @param data the fragment to validate
	 * @throws ValidationException when the fragment fails validation
	 */
	private void preHandle(final DataFragment data) throws ValidationException {

		/////////////////////////////////////////
		// Validating
		/////////////////////////////////////////

		data.validate();

		////////////////////////////////////////////////////////
		// Standardisation (currencies, ratings scales, ...)
		////////////////////////////////////////////////////////

		for (final Standardisable s : data.standardisableChildren()) {
			s.standardize(standardiserService, StandardiserService.DEFAULT_CURRENCY);
		}

	}




	/**
	 * Add an element to the persisted queue
	 *
	 * @param df
	 */
	void enqueue(final DataFragment df) {
		try {
			if (!queue.put(df)) {
				// The api stops: counted by the queue, logged once at its end (GOU-5092)
				recordLost(df);
			}
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			recordLost(df);
			logger.error("Interrupted while adding a fragment to the queue: {} is lost", df);
		}
	}

	/**
	 * Ends a batch taken from the queue: its fragments no longer wait. The reads its lost fragments come from, whose
	 * aggregation failed (GOU-4953), are never settled.
	 *
	 * @param batch the batch
	 * @param lost  its fragments lost
	 */
	void batchEnded(IndexationQueue.Batch<DataFragment> batch, Collection<DataFragment> lost) {
		// Before the position passes the batch: see FragmentProgress.lostSince
		lost.forEach(this::recordLost);
		queue.done(batch, lost.size());
	}

	private void recordLost(DataFragment df) {
		if (df.getFeedKey() != null) {
			long readAt = df.getLastIndexationDate() == null ? System.currentTimeMillis() : df.getLastIndexationDate();
			lostFragments.merge(df.getFeedKey(), readAt, Math::max);
		}
	}

	@Override
	public boolean lostSince(String feedKey, long since) {
		Long lost = lostFragments.get(feedKey);
		return lost != null && lost >= since;
	}

	@Override
	public long queuedFragments() {
		return queue.queued();
	}

	@Override
	public long aggregatedThrough() {
		return queue.settledThrough();
	}

	/** The products of a fragment are queued before its batch ends: their writes are known once the fragments are aggregated. */
	@Override
	public BooleanSupplier writesEnded() {
		long fragments = queue.queued();
		AtomicReference<BooleanSupplier> products = new AtomicReference<>();
		return () -> {
			if (products.get() == null) {
				if (queue.settledThrough() < fragments) {
					return false;
				}
				products.set(aggregatedDataRepository.writesEnded());
			}
			return products.get().getAsBoolean();
		};
	}

	/**
	 * Stops the aggregation (GOU-5092): the queue refuses any further fragment, then the workers aggregate what it holds
	 * into the product queues and stop.
	 *
	 * @param timeout longest wait; the fragments still waiting after it are dropped
	 * @param grace   longest wait, after it, for the batches being aggregated
	 * @return what was lost
	 */
	public IndexationQueue.Drained stopAggregation(Duration timeout, Duration grace) {
		return queue.drain(timeout, grace);
	}


	/**
	 * Aggregates datafragments to already known aggregatedDatas, then store the results.
	 *
	 * <p>Existing products are looked up by the same key the aggregation indexes them
	 * under: {@link BarcodeValidationService#toProductId(String)}, the numeric value of
	 * the sanitised GTIN, never the raw GTIN string of the fragment. A feed GTIN with
	 * leading zeros ({@code 07333394145372}) and the product referential GTIN
	 * ({@code 7333394145372}) designate the same document (GOU-1700), and so do an
	 * ISBN-10 ({@code 2726862217}) and its ISBN-13 ({@code 9782726862216}, GOU-1841).
	 * A fragment whose GTIN is not a valid barcode is skipped, as the identity
	 * aggregation would reject it. A product is only created when Elasticsearch
	 * reports it absent; a fragment whose lookup failed is skipped, so that an
	 * existing product is never rewritten from a single fragment (GOU-1700).
	 *
	 * <p>A product whose former write still waits in an indexation queue would be read
	 * in its former version, and the offers that write brings would be lost (GOU-5665).
	 * Its fragments are aggregated after the others of the buffer, once that write has
	 * ended, written or not; after {@link #WRITE_WAIT} they are lost.
	 *
	 * @param buffer the fragments
	 * @return the fragments lost: all of them when the aggregation failed (GOU-4953)
	 */
	public List<DataFragment> aggregateAndstore(Collection<DataFragment> buffer) {
		// Keying fragments by the id the aggregation will index them under
		Map<DataFragment, Long> ready = new IdentityHashMap<>();
		Map<DataFragment, Long> afterWrite = new IdentityHashMap<>();
		try {
			for (DataFragment df : buffer) {
				Long id = barcodeValidationService.toProductId(df.gtin());
				if (null == id) {
					logger.info("Skipping datafragment {} from {} : not a valid GTIN/ISBN barcode", df.gtin(), df.getDatasourceName());
				} else {
					ready.put(df, id);
				}
			}
			// Their products are read once their former write has ended, the others of the buffer go first
			Set<Long> unwritten = aggregatedDataRepository.pendingWrites(new HashSet<>(ready.values()));
			for (DataFragment df : buffer) {
				Long id = ready.get(df);
				if (id != null && unwritten.contains(id)) {
					afterWrite.put(df, ready.remove(df));
				}
			}
		} catch (final Exception e) {
			logger.error("Error while dequeing DataFragments : up to {} datafragments lost", buffer.size(), e);
			return List.copyOf(buffer);
		}

		List<DataFragment> lost = new ArrayList<>();
		if (!aggregate(ready)) {
			lost.addAll(ready.keySet());
		}
		if (!afterWrite.isEmpty()) {
			Set<Long> unwritten = new HashSet<>(afterWrite.values());
			logger.info("{} datafragments wait for the write of their {} products", afterWrite.size(), unwritten.size());
			boolean written = false;
			try {
				written = aggregatedDataRepository.awaitWritten(unwritten, WRITE_WAIT);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			if (!written) {
				logger.error("{} datafragments lost : the write of their products {} did not end within {}", afterWrite.size(), unwritten, WRITE_WAIT);
				lost.addAll(afterWrite.keySet());
			} else if (!aggregate(afterWrite)) {
				lost.addAll(afterWrite.keySet());
			}
		}
		return lost;
	}

	/**
	 * Reads the products of the fragments, aggregates the fragments into them, then queues their writes.
	 *
	 * @param ids the fragments, with the id of their product
	 * @return false when the aggregation failed: the fragments are lost (GOU-4953)
	 */
	private boolean aggregate(Map<DataFragment, Long> ids) {
		if (ids.isEmpty()) {
			return true;
		}
		try {
			// Retrieving datafragments
			AggregationLookup lookup = aggregatedDataRepository.multiGetForAggregation(new HashSet<>(ids.values()));
			Map<Long, Product> aggDatas = lookup.found();

			// Storing for full updates
			Set<Product> fullItemsResults = new HashSet<Product>();
			// Products to update partially, written once with their final state
			Map<Long, Product> partialItems = new LinkedHashMap<>();
			// Fragments to tell once their product is written (GOU-5707); one skipped below never is
			Map<Long, List<DataFragment>> followed = new HashMap<>();

			for (Map.Entry<DataFragment, Long> entry : ids.entrySet()) {
				DataFragment df = entry.getKey();
				Long id = entry.getValue();
				if (lookup.failedIds().contains(id)) {
					logger.error("Skipping datafragment {} from {} : product lookup failed, it may exist", df.gtin(), df.getDatasourceName());
					continue;
				}
				Product data = aggDatas.get(id);
				if (null == data) {
					if (BarcodeValidationService.Verdict.RESTRICTED.equals(barcodeValidationService.verdict(df.gtin()))) {
						logger.info("Skipping datafragment {} from {} : restricted barcode class, no product creation", df.gtin(), df.getDatasourceName());
						continue;
					}
					// This is a first product
					logger.info("Creating product {} from {}", id, df.getDatasourceName());
					data = new Product();
					data.setCreationDate(System.currentTimeMillis());
					// Next fragments of this buffer must enrich it, not recreate it
					aggDatas.put(id, data);
				}

				/////////////////////////////
				// Updating the datasources
				/////////////////////////////

				// Fastening, by checking if exaclty same datafragment than previously
				Long hash = data.getDatasourceCodes().get(df.getDatasourceName());
				if (null != hash && hash.equals(Long.valueOf(df.getFragmentHashCode()))) {
					// We can proceed to partial update, we just update lasttimechange and prices
					logger.info("Proceeding to partial update for {}",data.getId());
					// Updating price
					generationService.updatePrices(df, data);
					// Updating lastChange
					data.setLastChange(System.currentTimeMillis());
					partialItems.put(id, data);
					follow(followed, id, df);
					recordOfferActivity(df);

				} else {
					// Item has changed, we proceed to full update
					logger.info("Proceeding to full update for {}",data.getId());
					data.getDatasourceCodes().put(df.getDatasourceName(), Long.valueOf(df.getFragmentHashCode()));

					// Proceeding to aggregation pipeline
					try {
						Product newP = generationService.updateOne(df,data);

						fullItemsResults.add(newP);
						follow(followed, id, df);
						recordOfferActivity(df);
					} catch (AggregationSkipException e1) {
						logger.warn("Aggregation skipped for {} : {}",df,e1.getMessage());
					}
				}
			}

			// One partial update per product, with its state once every fragment is aggregated. A product also written in
			// full carries it: a partial update written after it, by another queue, would bring back an older price
			for (Product product : fullItemsResults) {
				partialItems.values().removeIf(partial -> partial == product);
			}
			Set<ProductPartialUpdateHolder> partialItemsResults = new HashSet<ProductPartialUpdateHolder>();
			for (Product data : partialItems.values()) {
				ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(data.getId(), data.getVertical());
				partial.addChange(ProductPartialUpdateField.LAST_CHANGE, data.getLastChange());
				partial.addChange(ProductPartialUpdateField.PRICE, data.getPrice());
				partial.addChange(ProductPartialUpdateField.OFFERS_COUNT, data.getOffersCount());
				partialItemsResults.add(partial);
			}

			// Only now: until the last fragment, the offer of one can be replaced by the offer of another
			Map<Long, Runnable> onWritten = new HashMap<>();
			followed.forEach((id, fragments) -> onWritten.put(id, onWritten(fragments, aggDatas.get(id))));

			// Saving the result

			if (fullItemsResults.size() > 0) {
				logger.info("Will submit {} full products for indexation (datafragment queue size is now {})",  fullItemsResults.size(),queue.size());
				// With the vertical each product had in the index at this read: the writer does not read it again (GOU-5711)
				aggregatedDataRepository.addToFullindexationQueue(fullItemsResults, lookup,
						product -> onWritten.get(product.getId()));
				logger.info("Submitted {} full products for indexation (datafragment queue size is now {})",  fullItemsResults.size(),queue.size());
			}


			if (partialItemsResults.size() > 0) {
				logger.info("Will submit {} partial products for indexation (datafragment queue size is now {})", partialItemsResults.size(), queue.size());
				aggregatedDataRepository.addToPartialIndexationQueue(partialItemsResults, partial -> onWritten.get(partial.getProductId()));
				logger.info("Submitted {} partial products for indexation (datafragment queue size is now {})", partialItemsResults.size(), queue.size());
			}
			return true;
		} catch (final Exception e) {
			// Not queued again: the next read of their feeds brings them back (GOU-4852)
			logger.error("Error while dequeing DataFragments : up to {} datafragments lost", ids.size(), e);
			return false;
		}
	}


	private static void follow(Map<Long, List<DataFragment>> followed, Long id, DataFragment df) {
		if (df.getOnWritten() != null) {
			followed.computeIfAbsent(id, key -> new ArrayList<>(1)).add(df);
		}
	}

	/**
	 * What to run once a product is written: the callbacks of the fragments its prices show
	 * ({@link PriceAggregationService#showsFragment}). One whose offer gave way to another is not told, so its line is sent
	 * again. The fragments themselves are not held until the write.
	 */
	private static Runnable onWritten(List<DataFragment> fragments, Product product) {
		List<Runnable> shown = fragments.stream().filter(df -> PriceAggregationService.showsFragment(df, product))
				.map(DataFragment::getOnWritten).toList();
		return () -> shown.forEach(Runnable::run);
	}

	/**
	 * Dates the datasource's last offer once the fragment's offer has been aggregated into its product.
	 *
	 * @param df the aggregated fragment, ignored when it carries no offer
	 */
	private void recordOfferActivity(DataFragment df) {
		if (PriceAggregationService.isOffer(df)) {
			offerActivityService.record(df.getDatasourceName(), df.getMarket(), df.getLastIndexationDate());
		}
	}


	public IndexationQueue<DataFragment> getQueue() {
		return queue;
	}
}
