package org.open4goods.api.services.store;

import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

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

public class DataFragmentStoreService implements FragmentProgress {

	private static final Logger logger = LoggerFactory.getLogger(DataFragmentStoreService.class);


	public StandardiserService standardiserService;

	//	// If false, dataFragments are store in the file queue but not sent to the
	//	// DataFragmentRepository
	//	private final AtomicBoolean dequeueEnabled = new AtomicBoolean(true);

	// Queue worker shutdown condition
	private final AtomicBoolean serviceShutdown = new AtomicBoolean(false);

	// The queue implementation
	private BlockingQueue<DataFragment> queue;

	private ProductRepository aggregatedDataRepository;

	private AggregationFacadeService generationService;

	private final BarcodeValidationService barcodeValidationService;

	/** Dates the last offer of each datasource (GOU-2037). */
	private final DatasourceOfferActivityService offerActivityService;

	/** Fragments queued, counted before they enter the queue (GOU-4803). */
	private final AtomicLong queuedFragments = new AtomicLong();

	/** Fragments taken from the queue, guarded by {@link #batchesInFlight}. */
	private long takenFragments;

	/** Queue position of the first fragment of each batch being aggregated, guarded by itself. */
	private final TreeSet<Long> batchesInFlight = new TreeSet<>();

	/** Date of the last fragment of each feed lost with a failed batch (GOU-4953), guarded by {@link #batchesInFlight}. */
	private final Map<String, Long> lostFragments = new HashMap<>();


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
		
		this.queue =  new LinkedBlockingQueue<>(indexationConfig.getDatafragmentQueueMaxSize());
		
		for (int i = 0; i < indexationConfig.getDataFragmentworkers(); i++) {					
			logger.info("Starting file queue consumer thread {}, with bulk page size of {} items",i, indexationConfig.getDataFragmentBulkPageSize() );
			//TODO(p3,perf) : Virtual threads, but ko with visualVM profiling
			new Thread(new DataFragmentAggregationWorker(this, indexationConfig.getDataFragmentBulkPageSize(), indexationConfig.getPauseDuration(),"datafragment-worker-"+i)).start();;
		}
	}

	
	public @PreDestroy void destroy() {
		serviceShutdown.set(true);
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
		// Counted first: the count is never below the position of a queued fragment (GOU-4803)
		queuedFragments.incrementAndGet();
		try {
			queue.put(df);
		} catch (Exception e) {
			queuedFragments.decrementAndGet();
			logger.error("Exception while adding in the queue, ",e);			
		}	
	}

	/**
	 * Takes a batch of fragments from the queue, to aggregate then end with {@link #batchAggregated(long)} or
	 * {@link #batchLost(long, Collection)}.
	 *
	 * @param buffer receives the fragments
	 * @param max    fragments taken at most
	 * @return the queue position of the batch, {@code -1} when the queue is empty
	 */
	long takeBatch(Collection<DataFragment> buffer, int max) {
		synchronized (batchesInFlight) {
			int taken = queue.drainTo(buffer, max);
			if (taken == 0) {
				return -1;
			}
			long position = takenFragments;
			takenFragments += taken;
			batchesInFlight.add(position);
			return position;
		}
	}

	/**
	 * Ends a batch taken by {@link #takeBatch} and aggregated: its fragments no longer wait.
	 *
	 * @param position queue position of the batch
	 */
	void batchAggregated(long position) {
		synchronized (batchesInFlight) {
			batchesInFlight.remove(position);
		}
	}

	/**
	 * Ends a batch taken by {@link #takeBatch} whose aggregation failed (GOU-4953): its fragments no longer wait, and
	 * the reads they come from are never settled.
	 *
	 * @param position queue position of the batch
	 * @param batch    fragments of the batch
	 */
	void batchLost(long position, Collection<DataFragment> batch) {
		synchronized (batchesInFlight) {
			for (DataFragment df : batch) {
				if (df.getFeedKey() != null) {
					long readAt = df.getLastIndexationDate() == null ? System.currentTimeMillis() : df.getLastIndexationDate();
					lostFragments.merge(df.getFeedKey(), readAt, Math::max);
				}
			}
			batchesInFlight.remove(position);
		}
	}

	@Override
	public boolean lostSince(String feedKey, long since) {
		synchronized (batchesInFlight) {
			Long lost = lostFragments.get(feedKey);
			return lost != null && lost >= since;
		}
	}

	@Override
	public long queuedFragments() {
		return queuedFragments.get();
	}

	@Override
	public long aggregatedThrough() {
		synchronized (batchesInFlight) {
			return batchesInFlight.isEmpty() ? takenFragments : batchesInFlight.first();
		}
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
	 * @param buffer the fragments
	 * @return false when the aggregation failed: fragments of the buffer are lost (GOU-4953)
	 */
	public boolean aggregateAndstore(Collection<DataFragment> buffer) {
		
		// Keying fragments by the id the aggregation will index them under
		Map<DataFragment, Long> ids = new IdentityHashMap<>();
		try {
			for (DataFragment df : buffer) {
				Long id = barcodeValidationService.toProductId(df.gtin());
				if (null == id) {
					logger.info("Skipping datafragment {} from {} : not a valid GTIN/ISBN barcode", df.gtin(), df.getDatasourceName());
				} else {
					ids.put(df, id);
				}
			}

			// Retrieving datafragments
			AggregationLookup lookup = aggregatedDataRepository.multiGetForAggregation(new HashSet<>(ids.values()));
			Map<Long, Product> aggDatas = lookup.found();


			// Storing for partial updates
			Set<Product> fullItemsResults = new HashSet<Product>();
			// Storing for full updates
			Set<ProductPartialUpdateHolder> partialItemsResults = new HashSet<ProductPartialUpdateHolder>();
			
			
			for (DataFragment df : buffer) {
				Long id = ids.get(df);
				if (null == id) {
					continue;
				}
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
					
					ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(data.getId(), data.getVertical());
					partial.addChange(ProductPartialUpdateField.LAST_CHANGE, data.getLastChange());
					partial.addChange(ProductPartialUpdateField.PRICE, data.getPrice());
					partial.addChange(ProductPartialUpdateField.OFFERS_COUNT, data.getOffersCount());
					
					partialItemsResults.add(partial);
					recordOfferActivity(df);
					
				} else {
					// Item has changed, we proceed to full update
					logger.info("Proceeding to full update for {}",data.getId());
					data.getDatasourceCodes().put(df.getDatasourceName(), Long.valueOf(df.getFragmentHashCode()));
					
					
					// Proceeding to aggregation pipeline
					try {
						Product newP = generationService.updateOne(df,data);
						
						fullItemsResults.add(newP);
						recordOfferActivity(df);
					} catch (AggregationSkipException e1) {
						logger.warn("Aggregation skipped for {} : {}",df,e1.getMessage());
					}
				}
			}

			// Saving the result
			
			if (fullItemsResults.size() > 0) {
				logger.info("Will submit {} full products for indexation (datafragment queue size is now {})",  fullItemsResults.size(),queue.size());
				aggregatedDataRepository.addToFullindexationQueue(fullItemsResults);
				logger.info("Submitted {} full products for indexation (datafragment queue size is now {})",  fullItemsResults.size(),queue.size());
			}
			
			
			if (partialItemsResults.size() > 0) {
				logger.info("Will submit {} partial products for indexation (datafragment queue size is now {})", partialItemsResults.size(), queue.size());
				aggregatedDataRepository.addToPartialIndexationQueue(partialItemsResults);
				logger.info("Submitted {} partial products for indexation (datafragment queue size is now {})", partialItemsResults.size(), queue.size());
			}
			return true;
		} catch (final Exception e) {
			// Not queued again: the next read of their feeds brings them back (GOU-4852)
			logger.error("Error while dequeing DataFragments : up to {} datafragments lost", ids.size(), e);
			return false;
		}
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


	public AtomicBoolean getServiceShutdown() {
		return serviceShutdown;
	}


	public BlockingQueue<DataFragment> getQueue() {
		return queue;
	}


	public void setQueue(BlockingQueue<DataFragment> queue) {
		this.queue = queue;
	}






}
