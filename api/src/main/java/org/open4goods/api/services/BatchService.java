package org.open4goods.api.services;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.time.Duration;
import java.time.Instant;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.Iterator;
import java.util.stream.Stream;


import org.apache.commons.lang3.StringUtils;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.model.helper.IdHelper;
import org.open4goods.api.services.aggregation.services.batch.scores.AppliedScale;
import org.open4goods.api.services.aggregation.services.batch.scores.EcoScoreAggregationService;
import org.open4goods.api.services.aggregation.services.batch.scores.ImpactScoreModels;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.api.services.metriks.ProductPageClicks;
import org.open4goods.model.product.EcoScoreRanking;
import org.open4goods.model.product.ImpactScoreMeta;
import org.open4goods.model.product.ProductDuplicateGroups;
import org.open4goods.model.product.SameProductGroups;
import org.open4goods.model.product.TwinAttributes;
import org.open4goods.model.product.TwinOffers;
import org.open4goods.model.product.VariantLines;
import org.open4goods.model.product.VariantSummaries;
import org.open4goods.model.localization.Market;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.Score;
import org.open4goods.model.rating.Cardinality;
import org.open4goods.model.vertical.ImpactScoreConfig;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.IndexationRejections;
import org.open4goods.services.serialisation.service.SerialisationService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.helpers.MessageFormatter;
import org.open4goods.model.impactscore.ImpactScoreSnapshot;
import org.open4goods.model.impactscore.ImpactScoreSnapshotBuilder;
import org.open4goods.services.productrepository.impactscore.ImpactScoreSnapshotRepository;
import org.springframework.scheduling.annotation.Scheduled;

import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.ExcludedBrandCleanupProperties;
import org.open4goods.api.config.yml.SameProductSettings;
import org.open4goods.api.config.yml.ScoreCleanupProperties;
import org.open4goods.commons.services.ResourceService;
import org.open4goods.model.resource.Resource;
import org.open4goods.model.resource.ResourceType;
import org.apache.commons.io.FileUtils;

/**
 * One batch to rule them all
 *
 * @author Goulven.Furet
 *
 *
 */
public class BatchService {

	protected static final Logger logger = LoggerFactory.getLogger(BatchService.class);

	/**
	 * Logger of the batch durations (per vertical, per phase and per completion service). Set to INFO in
	 * {@code application.yml}: beta and prod set {@code org.open4goods} to warn, which hid every INFO line of the
	 * batch (GOU-2099).
	 */
	public static final String TIMINGS_LOGGER = "org.open4goods.api.services.BatchService.timings";

	private static final Logger timings = LoggerFactory.getLogger(TIMINGS_LOGGER);

	private VerticalsConfigService verticalsConfigService;

	private CompletionFacadeService completionFacadeService;

	private AggregationFacadeService aggregationFacadeService;

	private FeedIndexingService feedIndexingService;

	private FeedService feedService;

	private ProductRepository dataRepository;

	private SerialisationService serialisationService;

	private ResourceService resourceService;

	private ApiProperties apiProperties;

	/** Post-scoring ImpactScore checks (GOU-1895). */
	private ImpactScoreBatchGuard impactScoreGuard;
	private EprelMatchMetrics eprelMatchMetrics = new EprelMatchMetrics(null);
	private SameProductSettings sameProduct = SameProductSettings.DEFAULT;

	/** Google clicks of the product pages, which elect the line heads (ADR 0031 section 4); none by default. */
	private ProductPageClicks pageClicks = new ProductPageClicks(null);

	/** Clicks read by the batch in progress; {@code null} until its first vertical with variants asks for them. */
	private ClicksOfRun clicksOfRun;

	/** Clicks of one batch by product id, {@code null} inside when Search Console gave none. */
	private record ClicksOfRun(Map<Long, Long> clicks) {
	}

	/** Storage of the monthly ImpactScore snapshots; {@code null} disables them. */
	private ImpactScoreSnapshotRepository impactScoreSnapshotRepository;

	/** ImpactScore history files (GOU-5818), {@code null} when disabled. */
	private ImpactScoreHistoryWriter impactScoreHistoryWriter;

	/** Index of the weekly points of the products, built from the files of the writer (GOU-5827). */
	private ImpactScoreHistoryIndexer impactScoreHistoryIndexer;

	/** File present while a batch runs, complete or of one vertical, read by the deployments (GOU-2106). */
	private BatchRunningMarker batchRunningMarker;

	/** Journal of the feed reads, giving the reading order of the feeds (GOU-4801); {@code null} keeps the order given. */
	private FeedReadJournalService feedReadJournal;

	/** Realtime offers written during the batch, merged into the batch products before they are queued. */
	private final BatchOfferMerger offerMerger;

	/** True during a clean reindex of the global index: the nightly batch does not run (ADR 0026, section 6). */
	private boolean frozenForReindex;

	/** One batch at a time, complete or of one vertical (GOU-5091). */
	private final BatchSlot slot = new BatchSlot();

	public BatchService(AggregationFacadeService aggregationFacadeService,
			CompletionFacadeService completionFacadeService, VerticalsConfigService verticalsConfigService, ProductRepository dataRepository, FeedIndexingService feedIndexingService, FeedService feedService, SerialisationService serialisationService, ResourceService resourceService, ApiProperties apiProperties) {
		super();
		this.aggregationFacadeService = aggregationFacadeService;
		this.completionFacadeService = completionFacadeService;
		this.verticalsConfigService = verticalsConfigService;
		this.dataRepository = dataRepository;
		this.feedIndexingService = feedIndexingService;
		this.feedService = feedService;
		this.serialisationService = serialisationService;
		this.resourceService = resourceService;
		this.apiProperties = apiProperties;
		this.impactScoreGuard = new ImpactScoreBatchGuard(apiProperties == null ? null : apiProperties.getImpactScoreGuard(), null, null);
		this.batchRunningMarker = new BatchRunningMarker(apiProperties == null ? null : apiProperties.getBatchRunningMarker());
		// Same expiry of offers by feed read as the realtime aggregation (GOU-4803)
		this.offerMerger = new BatchOfferMerger(dataRepository, new PriceAggregationService(
				LoggerFactory.getLogger(BatchOfferMerger.class), null,
				aggregationFacadeService == null ? null : aggregationFacadeService.getOfferExpiry()));
	}

	/**
	 * Replaces the marker with the instance shared with its other holders (two instances on one file would delete
	 * each other's marker).
	 *
	 * @param batchRunningMarker the shared marker
	 */
	public void setBatchRunningMarker(BatchRunningMarker batchRunningMarker) {
		this.batchRunningMarker = batchRunningMarker;
	}

	/**
	 * Sets the feed read journal that orders the feeds of a pass (GOU-4801).
	 *
	 * @param feedReadJournal the journal
	 */
	public void setFeedReadJournal(FeedReadJournalService feedReadJournal) {
		this.feedReadJournal = feedReadJournal;
	}

	/**
	 * Replaces the ImpactScore guard (shared with the health indicator and metrics in the application context).
	 *
	 * @param impactScoreGuard the guard to run after each vertical scoring
	 */
	/**
	 * Replaces the EPREL match metrics (shared with the metrics registry of the application context).
	 *
	 * @param eprelMatchMetrics the metrics recorded after each vertical scoring
	 */
	public void setEprelMatchMetrics(EprelMatchMetrics eprelMatchMetrics) {
		this.eprelMatchMetrics = eprelMatchMetrics;
	}

	/**
	 * Replaces the settings of the same product rule (ADR 0027), without environment list nor correction by default.
	 *
	 * @param sameProduct the environment list and the corrections table
	 */
	public void setSameProduct(SameProductSettings sameProduct) {
		this.sameProduct = sameProduct;
	}

	/**
	 * Replaces the reader of the Google clicks of the product pages, read once per batch for the line heads (ADR 0031
	 * section 4). Without it, the heads follow the master order alone.
	 *
	 * @param pageClicks the reader
	 */
	public void setPageClicks(ProductPageClicks pageClicks) {
		this.pageClicks = pageClicks;
	}

	/** The clicks of the batch in progress, read at the first call of the batch only. */
	synchronized Map<Long, Long> clicksOfRun() {
		if (clicksOfRun == null) {
			clicksOfRun = new ClicksOfRun(pageClicks.read(timings));
		}
		return clicksOfRun.clicks();
	}

	private synchronized void forgetClicksOfRun() {
		clicksOfRun = null;
	}

	/**
	 * Freezes the nightly batch during a clean reindex of the global index (ADR 0026, section 6): the score cleanup
	 * writes without the {@code ProductIndexWriter}, so the new index would miss its writes. The realtime ingestion
	 * and the price sweep keep running.
	 *
	 * @param frozenForReindex true when {@code product-index.reindex-target} is set
	 */
	public void setFrozenForReindex(boolean frozenForReindex) {
		this.frozenForReindex = frozenForReindex;
	}

	public void setImpactScoreGuard(ImpactScoreBatchGuard impactScoreGuard) {
		this.impactScoreGuard = impactScoreGuard;
	}

	/**
	 * Enables the monthly ImpactScore snapshots (GOU-1896).
	 *
	 * @param impactScoreSnapshotRepository the snapshot storage
	 */
	public void setImpactScoreSnapshotRepository(ImpactScoreSnapshotRepository impactScoreSnapshotRepository) {
		this.impactScoreSnapshotRepository = impactScoreSnapshotRepository;
	}

	/**
	 * Enables the ImpactScore history files written after each batch of a vertical (GOU-5818).
	 *
	 * @param impactScoreHistoryWriter the history writer, {@code null} to disable it
	 */
	public void setImpactScoreHistoryWriter(ImpactScoreHistoryWriter impactScoreHistoryWriter) {
		this.impactScoreHistoryWriter = impactScoreHistoryWriter;
	}

	/**
	 * Sets the index updated after the history files of each vertical (GOU-5827).
	 *
	 * @param impactScoreHistoryIndexer the indexer, {@code null} to disable it
	 */
	public void setImpactScoreHistoryIndexer(ImpactScoreHistoryIndexer impactScoreHistoryIndexer) {
		this.impactScoreHistoryIndexer = impactScoreHistoryIndexer;
	}

	/**
	 * Stores the ImpactScore snapshot of the vertical for the current month: on the 1st of the month, or when the
	 * month has none yet (batch missed on the 1st). The document id is the vertical and the month, so running it
	 * again never duplicates. A failure is logged and never stops the batch.
	 *
	 * @param vertical the vertical, already scored
	 * @param cohort   its products having offers, excluded ones included
	 */
	void snapshotImpactScore(VerticalConfig vertical, Collection<Product> cohort) {
		if (impactScoreSnapshotRepository == null) {
			return;
		}
		try {
			Instant now = Instant.now();
			YearMonth month = ImpactScoreSnapshotBuilder.monthOf(now);
			String id = ImpactScoreSnapshot.idOf(vertical.getId(), month.toString());
			boolean firstOfMonth = now.atZone(ZoneOffset.UTC).getDayOfMonth() == 1;
			if (!firstOfMonth && impactScoreSnapshotRepository.exists(id)) {
				return;
			}
			impactScoreSnapshotRepository.save(ImpactScoreSnapshotBuilder.build(vertical, cohort, month, now));
			logger.info("ImpactScore snapshot {} stored", id);
		} catch (Exception e) {
			logger.error("ImpactScore snapshot failed for vertical {}", vertical.getId(), e);
		}
	}

	/**
	 * Operate a clean on all verticals :
	 * > Select all products having a category
	 * > Rematch the vertical
	 * > Save
	 */
//	public void cleanVerticals() {
//
////		1 - Get all products having vertical
//
//		dataRepository.getAllHavingVertical().forEach(e -> {
//			VerticalConfig v = verticalsConfigService.getVerticalForCategories(e.getDatasourceCategories());
//
//			// Unassociating items where we have no mapped categories
//			if (e.getCategoriesByDatasources().size() == 0) {
//				logger.info("Unassociating vertical, no mapped categories for {}", e);
//				e.setVertical(null);
//				dataRepository.index(e);
//
//			} else {
//				if (null != v && v.getId().equals(e.getVertical())) {
//					logger.info("No vertical change for {}", e);
//				} else {
//					logger.info("Vertical changed from {} to {} for {}",e.getVertical(),v == null ? "null" : v.getId(),  e);
//					 e.setVertical(v == null ? null : v.getId());
//					 dataRepository.index(e);
//				}
//			}
//		});
//	}

	/**
	 * Depth of the hash shard hierarchy produced by {@link Resource#folderHashPrefix(String)},
	 * below which - and only below which - product resource files are stored.
	 */
	private static final int SHARD_DEPTH = 3;

	/** Most unknown words after a name written in the log of a vertical. */
	private static final int MAX_LOGGED_UNKNOWN_WORDS = 20;

	/**
	 * Product fields read to compute the cache keys of {@code cleanOrphanResources} (see {@code Resource.path}).
	 * {@code resources.url} is mandatory : {@code Resource.equals/hashCode} rely on it to rebuild the resources set.
	 */
	static final String[] RESOURCE_KEY_FIELDS = { "resources.url", "resources.cacheKey", "resources.resourceType",
			"resources.fileName", "resources.extension" };

	/** Page size of the product stream of {@code cleanOrphanResources}, far below the 100 MB ES response limit. */
	static final int RESOURCE_KEY_PAGE_SIZE = 1000;

	/**
	 * Products given the newest realtime offers, then queued, at once by {@link #batch(VerticalConfig)}: one index
	 * read per page, and a page waits in the full queue for at most the time the queue takes to drain.
	 */
	static final int INDEXATION_PAGE_SIZE = 500;

	/**
	 * Shard folder name used by {@link Resource#folderHashPrefix(String)} for cache keys too
	 * short to be sharded on their three last characters.
	 */
	private static final String UNKNOWN_SHARD = "UNKNOWN";

	/** Single threaded: two sweeps must never overlap, and one holds the whole key set in memory. */
	private final ExecutorService cleanupExecutor = Executors.newSingleThreadExecutor(r -> {
		Thread t = new Thread(r, "clean-resources");
		t.setDaemon(true);
		return t;
	});

	/** Runs the batches started by {@link #startBatch}, one at a time: a daemon thread, so it never holds the stop of the api. */
	final ExecutorService onDemandExecutor = Executors
			.newSingleThreadExecutor(Thread.ofPlatform().daemon().name("on-demand-batch").factory());

	/**
	 * Current or last batch started by {@link #startBatch}. Its lock covers the start (place, marker, state) and the end:
	 * a new batch never replaces the state of the previous one before its end is published.
	 */
	private final AtomicReference<OnDemandBatchStatus> onDemandStatus = new AtomicReference<>(OnDemandBatchStatus.idle());

	private final AtomicReference<ResourceCleanupStatus> cleanupStatus = new AtomicReference<>(ResourceCleanupStatus.idle());

	/**
	 * Starts {@link #cleanOrphanResources(ResourceCleanupMode)} in the background, a sweep of the prod cache
	 * lasting hours (GOU-1142). The sweep holds the batch running marker until its end, failure included, so a
	 * deployment does not cut it (GOU-5700).
	 *
	 * @return the RUNNING status of the new run, or the current status unchanged when a run is already in progress
	 */
	public ResourceCleanupStatus startCleanOrphanResources(ResourceCleanupMode mode) {
		ResourceCleanupStatus running = new ResourceCleanupStatus(ResourceCleanupStatus.State.RUNNING, mode, Instant.now(),
				null, null, null);
		while (true) {
			ResourceCleanupStatus current = cleanupStatus.get();
			if (current.state() == ResourceCleanupStatus.State.RUNNING) {
				return current;
			}
			if (cleanupStatus.compareAndSet(current, running)) {
				break;
			}
		}
		cleanupExecutor.execute(() -> {
			ResourceCleanupStatus done;
			batchRunningMarker.begin();
			try {
				ResourceCleanupReport report = cleanOrphanResources(mode);
				done = new ResourceCleanupStatus(ResourceCleanupStatus.State.COMPLETED, mode, running.startedAt(),
						Instant.now(), report, null);
			} catch (Throwable t) {
				logger.error("Orphan resource cleanup failed", t);
				done = new ResourceCleanupStatus(ResourceCleanupStatus.State.FAILED, mode, running.startedAt(),
						Instant.now(), null, String.valueOf(t));
			} finally {
				batchRunningMarker.end();
			}
			cleanupStatus.set(done);
			logger.info("Orphan resource cleanup finished: {}", done);
		});
		return running;
	}

	/** @return the status of the current or last background cleanup */
	public ResourceCleanupStatus getCleanupStatus() {
		return cleanupStatus.get();
	}

	/**
	 * Runs the orphan resource cleanup in report-only mode.
	 *
	 * @return the classification report, without any file having been touched
	 */
	public ResourceCleanupReport cleanOrphanResources() {
		return cleanOrphanResources(ResourceCleanupMode.DRY_RUN);
	}

	/**
	 * Scans the product resource shards of the local cache directory, compares the files
	 * against every resource reachable from the product repository, and reports, moves or
	 * deletes the orphans depending on the requested mode.
	 * <p>
	 * Two invariants keep this safe to run against production:
	 * <ul>
	 * <li>The product enumeration is validated against the index count taken beforehand. A
	 * truncated or empty stream aborts the run instead of declaring the whole cache orphaned.</li>
	 * <li>Only files laid out as {@code <shard>/<shard>/<shard>/<cacheKey>} are considered.
	 * The cache root is shared with unrelated caches (remote files and Icecat archives at the
	 * root, {@code geocode/}, {@code batch-ia/}) which must never be swept here.</li>
	 * </ul>
	 * <p>
	 * Shard scoping is a filter on layout, not on ownership: anything written through
	 * {@code ResourceService.getCacheFile(hash)} lands in the same shards and is swept too.
	 *
	 * @param mode action to apply to the orphans
	 * @return a report of what was classified and what was actually processed
	 */
	public ResourceCleanupReport cleanOrphanResources(ResourceCleanupMode mode) {
		logger.info("Starting orphan resource cleanup batch job in {} mode...", mode);

		String cachingFolder = resourceService.getRemoteCachingFolder();
		long gracePeriodMs = apiProperties.getResourceCleanupGracePeriodMs();

		File cacheDir = new File(cachingFolder);
		if (!cacheDir.exists() || !cacheDir.isDirectory()) {
			logger.warn("Cache directory does not exist or is not a directory: {}", cachingFolder);
			return ResourceCleanupReport.aborted(mode, "cache directory not found: " + cachingFolder, 0, 0);
		}

		// 1. Take the reference product count BEFORE streaming, to detect a truncated stream
		long indexedProductCount;
		try {
			Long count = dataRepository.countMainIndex();
			indexedProductCount = count == null ? 0L : count;
		} catch (Exception e) {
			logger.error("Cannot count indexed products, aborting resource cleanup", e);
			return ResourceCleanupReport.aborted(mode, "product count failed: " + e.getMessage(), 0, 0);
		}
		if (indexedProductCount == 0) {
			logger.error("Product index reports 0 documents, aborting resource cleanup");
			return ResourceCleanupReport.aborted(mode, "product index is empty", 0, 0);
		}

		// 2. Stream all products to extract active resource cache keys
		ActiveKeySet activeKeys = new ActiveKeySet();
		AtomicLong streamedCounter = new AtomicLong();
		try {
			collectActiveKeys(activeKeys, streamedCounter);
			activeKeys.seal();
		} catch (ActiveKeySet.InsufficientMemoryException | OutOfMemoryError e) {
			logger.error("Not enough heap to hold the active resource keys, aborting resource cleanup, no file touched", e);
			return ResourceCleanupReport.aborted(mode, "insufficient memory: " + e.getMessage(), indexedProductCount,
					streamedCounter.get());
		} catch (Exception e) {
			logger.error("Error streaming products from repository during resource cleanup", e);
			return ResourceCleanupReport.aborted(mode, "product stream failed: " + e.getMessage(), indexedProductCount,
					streamedCounter.get());
		}
		long streamedProductCount = streamedCounter.get();

		// 3. Safety floor : a silently truncated stream must never be read as "nothing is referenced"
		long floor = (long) Math.ceil(indexedProductCount * apiProperties.getResourceCleanupMinProductRatio());
		if (streamedProductCount < floor) {
			String reason = "streamed " + streamedProductCount + " products, below the safety floor of " + floor + " ("
					+ indexedProductCount + " indexed)";
			logger.error("Aborting resource cleanup, no file touched : {}", reason);
			return ResourceCleanupReport.aborted(mode, reason, indexedProductCount, streamedProductCount);
		}
		logger.info("Processed {} active products (of {} indexed). Found {} active resource cache keys.",
				streamedProductCount, indexedProductCount, activeKeys.size());

		// 4. Walk the product shards and act on the orphans, one file at a time
		OrphanSweep sweep = new OrphanSweep(mode, cacheDir, activeKeys, gracePeriodMs, System.currentTimeMillis());
		sweepShards(cacheDir, sweep);

		ResourceCleanupReport report = sweep.toReport(indexedProductCount, streamedProductCount, activeKeys.size());
		logger.info("Resource cleanup completed. Scanned {} files, preserved {} active, skipped {} within grace period.",
				report.scannedFileCount(), report.preservedCount(), report.gracePeriodCount());
		logger.info("Identified {} orphans totalling {} ; {} processed in {} mode, {} failures.", report.orphanCount(),
				report.reclaimableSize(), report.processedCount(), mode, report.failureCount());
		if (report.skippedOutOfScopeCount() > 0) {
			logger.info("Ignored {} files living outside the product resource shards (foreign caches).",
					report.skippedOutOfScopeCount());
		}
		return report;
	}

	/**
	 * Streams every product and registers all cache keys reachable from its resources.
	 *
	 * Only the resource fields needed to compute the cache keys are fetched, in small pages, so that no
	 * Elasticsearch response approaches the client buffer limit (GOU-1134).
	 *
	 * @param activeKeys set to fill with the reachable cache keys (bounded memory, see {@link ActiveKeySet})
	 * @param streamedProductCount counter of products read so far, kept accurate if the stream fails midway
	 */
	private void collectActiveKeys(ActiveKeySet activeKeys, AtomicLong streamedProductCount) {
		List<Integer> allowedSuffixes = apiProperties.getAllowedImagesSizeSuffixes();

		try (Stream<Product> productStream = dataRepository.exportAll(RESOURCE_KEY_FIELDS, RESOURCE_KEY_PAGE_SIZE)) {
			Iterator<Product> iterator = productStream.iterator();
			while (iterator.hasNext()) {
				Product product = iterator.next();
				streamedProductCount.incrementAndGet();
				if (product.getResources() == null) {
					continue;
				}
				for (Resource r : product.getResources()) {
					if (r.getCacheKey() == null) {
						continue;
					}
					// Original file, stored under its raw cache key
					activeKeys.add(r.getCacheKey());

					// Images are also served as WebP variants generated by the resize interceptor,
					// which keys them on the request URI, ie on Resource.path()
					if (r.getResourceType() == ResourceType.IMAGE) {
						if (r.path() != null) {
							activeKeys.add(IdHelper.generateResourceId(r.path()) + ".cache.webp");
						}
						if (allowedSuffixes != null) {
							for (Integer suffix : allowedSuffixes) {
								String pathWithSuffix = r.path(suffix);
								if (pathWithSuffix != null) {
									activeKeys.add(IdHelper.generateResourceId(pathWithSuffix) + ".cache.webp");
								}
							}
						}
					}
				}
			}
		}
	}

	/**
	 * Walks the cache directory, descending only into the hash shard hierarchy holding
	 * product resources, and submits each file found there to the sweep.
	 */
	private void sweepShards(File cacheDir, OrphanSweep sweep) {
		File[] topLevel = cacheDir.listFiles();
		if (topLevel == null) {
			return;
		}
		for (File child : topLevel) {
			if (child.isDirectory() && isShardFolder(child.getName())) {
				sweepShards(child, sweep, 1);
			} else {
				// Foreign caches : favicons and remote files at the root, geocode/, batch-ia/, Icecat archives
				sweep.outOfScope();
			}
		}
	}

	/**
	 * Sweeps one shard folder and its sub shards.
	 *
	 * @return true when the folder held at least one entry before the sweep
	 */
	private boolean sweepShards(File folder, OrphanSweep sweep, int depth) {
		File[] children = folder.listFiles();
		if (children == null) {
			return false;
		}
		for (File child : children) {
			if (child.isDirectory()) {
				boolean hadEntries;
				if (depth < SHARD_DEPTH && isShardFolder(child.getName())) {
					hadEntries = sweepShards(child, sweep, depth + 1);
				} else {
					sweep.outOfScope();
					continue;
				}
				// Drop only the shards a DELETE run has just emptied. DRY_RUN and MOVE never touch
				// folders, and a shard already empty before the sweep may be one that
				// ResourceService.getCacheFile has just created for a download in flight.
				if (sweep.mode == ResourceCleanupMode.DELETE && hadEntries) {
					String[] remaining = child.list();
					if (remaining != null && remaining.length == 0) {
						child.delete();
					}
				}
			} else if (child.isFile()) {
				if (depth == SHARD_DEPTH) {
					sweep.accept(child);
				} else {
					sweep.outOfScope();
				}
			}
		}
		return children.length > 0;
	}

	/**
	 * @return true when the folder name is one of the shard names emitted by
	 *         {@link Resource#folderHashPrefix(String)}
	 */
	private static boolean isShardFolder(String name) {
		return name.length() == 1 || UNKNOWN_SHARD.equals(name);
	}

	/**
	 * Classifies cache files against the active keys and applies the requested mode,
	 * accumulating the counters of a single run. Files are handled one at a time so that
	 * a multi million file cache never has to be materialised in memory.
	 */
	private final class OrphanSweep {

		private final ResourceCleanupMode mode;
		private final File cacheDir;
		private final ActiveKeySet activeKeys;
		private final long gracePeriodMs;
		private final long startTime;

		private long scanned;
		private long outOfScope;
		private long preserved;
		private long withinGracePeriod;
		private long orphans;
		private long orphanBytes;
		private long processed;
		private long failures;

		private OrphanSweep(ResourceCleanupMode mode, File cacheDir, ActiveKeySet activeKeys, long gracePeriodMs,
				long startTime) {
			this.mode = mode;
			this.cacheDir = cacheDir;
			this.activeKeys = activeKeys;
			this.gracePeriodMs = gracePeriodMs;
			this.startTime = startTime;
		}

		private void outOfScope() {
			outOfScope++;
		}

		private void accept(File file) {
			scanned++;

			if (activeKeys.contains(file.getName())) {
				preserved++;
				return;
			}
			if (startTime - file.lastModified() <= gracePeriodMs) {
				withinGracePeriod++;
				return;
			}

			long fileSize = file.length();
			orphans++;
			orphanBytes += fileSize;

			if (mode == ResourceCleanupMode.DRY_RUN) {
				logger.debug("Would reclaim orphan resource {} ({} bytes)", file.getAbsolutePath(), fileSize);
				return;
			}

			try {
				if (mode == ResourceCleanupMode.DELETE) {
					java.nio.file.Files.delete(file.toPath());
				} else {
					move(file);
				}
				processed++;
				if (processed % 1000 == 0) {
					logger.info("Progression: {} orphaned resource files processed so far ({})...", processed,
							FileUtils.byteCountToDisplaySize(orphanBytes));
				}
			} catch (Exception e) {
				failures++;
				logger.error("Failed to {} orphan file {}", mode, file.getAbsolutePath(), e);
			}
		}

		private void move(File file) throws IOException {
			String relativePath = file.getAbsolutePath().substring(cacheDir.getAbsolutePath().length());
			if (relativePath.startsWith(File.separator)) {
				relativePath = relativePath.substring(1);
			}

			File destFile = new File(apiProperties.remoteCachingDeletionFolder(), relativePath);
			File destParent = destFile.getParentFile();
			if (destParent != null && !destParent.exists()) {
				destParent.mkdirs();
			}
			java.nio.file.Files.move(file.toPath(), destFile.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
		}

		private ResourceCleanupReport toReport(long indexedProductCount, long streamedProductCount, long activeKeyCount) {
			return new ResourceCleanupReport(mode, false, null, indexedProductCount, streamedProductCount, activeKeyCount,
					scanned, outOfScope, preserved, withinGracePeriod, orphans, orphanBytes, processed, failures);
		}
	}

	/**
	 * Deletes for real the files parked in the deletion folder by
	 * {@link ResourceCleanupMode#MOVE} once they are older than the configured retention.
	 * Moving between two directories of the same filesystem frees no space, so this is what
	 * actually reclaims the disk.
	 *
	 * @return the number of bytes reclaimed
	 */
	public long purgeDeletionFolder() {
		File deletionDir = new File(apiProperties.remoteCachingDeletionFolder());
		if (!deletionDir.exists() || !deletionDir.isDirectory()) {
			logger.info("Deletion folder {} does not exist, nothing to purge", deletionDir.getAbsolutePath());
			return 0;
		}

		long cutoff = System.currentTimeMillis() - apiProperties.getResourceDeletionFolderRetentionMs();
		AtomicLong reclaimed = new AtomicLong();
		AtomicInteger deleted = new AtomicInteger();

		purgeDeletionFolder(deletionDir, cutoff, reclaimed, deleted);

		logger.info("Purged {} files from the deletion folder, reclaiming {}.", deleted.get(),
				FileUtils.byteCountToDisplaySize(reclaimed.get()));
		return reclaimed.get();
	}

	private void purgeDeletionFolder(File folder, long cutoff, AtomicLong reclaimed, AtomicInteger deleted) {
		File[] children = folder.listFiles();
		if (children == null) {
			return;
		}
		for (File child : children) {
			if (child.isDirectory()) {
				purgeDeletionFolder(child, cutoff, reclaimed, deleted);
				// Drop the directory once emptied, listFiles() returning an empty array
				String[] remaining = child.list();
				if (remaining != null && remaining.length == 0) {
					child.delete();
				}
			} else if (child.isFile() && child.lastModified() < cutoff) {
				long size = child.length();
				if (child.delete()) {
					reclaimed.addAndGet(size);
					deleted.incrementAndGet();
				} else {
					logger.warn("Could not purge parked file {}", child.getAbsolutePath());
				}
			}
		}
	}

	/**
	 * Daily batch of every vertical ({@code batch.cron}, 13:00 by default), with an optional second start in the evening
	 * ({@code batch.evening-cron}, off by default, GOU-5869). It is never skipped because of another batch: it waits for
	 * its end, with a WARN, then runs (GOU-5091).
	 *
	 * <p>The marker is held from the wait on: a deployment postponed by the batch in progress would otherwise restart
	 * the api between the two batches, and the daily one would be lost.
	 */
	@Scheduled(cron = "${batch.cron:0 0 13 * * ?}")
	@Scheduled(cron = "${batch.evening-cron:-}")
	public void scheduledBatch() {
		if (skippedForReindex()) {
			return;
		}
		batchRunningMarker.begin();
		try {
			slot.waitAndClaim("scheduled full batch", timings);
			runAndRelease(this::runAllVerticals);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			timings.warn("Scheduled full batch not run: the api stopped while it waited for the batch in progress");
		} finally {
			batchRunningMarker.end();
		}
	}

	/**
	 * Runs the batch of every vertical on demand.
	 *
	 * @throws BatchAlreadyRunningException if a batch runs, complete or of one vertical: nothing is run
	 */
	public void batch() {
		if (skippedForReindex()) {
			return;
		}
		slot.claim("full batch");
		runAndRelease(this::runAllVerticals);
	}

	/**
	 * Runs the batch of one vertical on the calling thread. {@code POST /batch/{vertical}} uses {@link #startBatch}.
	 *
	 * @param vertical the vertical to batch
	 * @throws BatchAlreadyRunningException if a batch runs, complete or of one vertical: nothing is run
	 */
	public void batch(VerticalConfig vertical) {
		slot.claim(nameOf(vertical));
		runAndRelease(() -> runVertical(vertical));
	}

	private static String nameOf(VerticalConfig vertical) {
		return "batch of vertical " + vertical.getId();
	}

	/**
	 * Starts the batch of one vertical in the background (GOU-5867). The place and the deployment marker are taken before
	 * this method returns, and released before the final state is published: a caller that reads it can start the next
	 * batch at once.
	 *
	 * <p>The state is in memory only. When the api stops during the batch, it does not wait for it: the products queued
	 * afterwards are refused, the marker left on disk names a dead process, and the {@code runId} is unknown after the
	 * restart. The caller must then read the batch as failed.
	 *
	 * @param vertical    the vertical to batch
	 * @param eprelReplay true to search EPREL again for the products with offers of the vertical and write them before
	 *                    the batch, which does not run when this replay fails
	 * @return the RUNNING state of the batch, with its {@code runId}
	 * @throws BatchAlreadyRunningException if a batch runs, complete or of one vertical: nothing is started, and the state
	 *                                      of the last batch on demand is kept
	 */
	public OnDemandBatchStatus startBatch(VerticalConfig vertical, boolean eprelReplay) {
		synchronized (onDemandStatus) {
			slot.claim(nameOf(vertical));
			OnDemandBatchStatus previous = onDemandStatus.get();
			try {
				batchRunningMarker.begin();
				OnDemandBatchStatus started = OnDemandBatchStatus.running(UUID.randomUUID().toString(), vertical.getId(),
						eprelReplay, Instant.now());
				onDemandStatus.set(started);
				onDemandExecutor.execute(() -> {
					OnDemandBatchStatus ended = null;
					try {
						ended = runOnDemand(started, vertical);
					} finally {
						endOnDemand(ended == null ? started.failed("Batch stopped, see the log of the api") : ended);
					}
				});
				return started;
			} catch (RuntimeException | Error e) {
				endOnDemand(previous);
				throw e;
			}
		}
	}

	/** Releases the marker, then the place, then publishes the state: whoever reads it can start the next batch. */
	private void endOnDemand(OnDemandBatchStatus status) {
		synchronized (onDemandStatus) {
			try {
				batchRunningMarker.end();
			} finally {
				slot.release();
				onDemandStatus.set(status);
			}
		}
	}

	/** @return the current or last batch started by {@link #startBatch} since the start of the api */
	public OnDemandBatchStatus getOnDemandStatus() {
		return onDemandStatus.get();
	}

	/**
	 * Runs a batch started by {@link #startBatch}, until its products are written. It first makes what was queued before
	 * it readable, by a reference projection or by the previous batch: it writes its products whole, so an older version
	 * loaded would erase that write. When this fails, or the EPREL replay, the batch does not run.
	 */
	private OnDemandBatchStatus runOnDemand(OnDemandBatchStatus started, VerticalConfig vertical) {
		long start = System.nanoTime();
		try {
			IndexationRejections.Snapshot rejectionsAtStart = rejections();
			makeQueuedProductsReadable(vertical, "its start");
			if (started.eprelReplay()) {
				replayEprel(vertical);
			}
			AtomicReference<VerticalOutcome> outcome = new AtomicReference<>();
			BatchWrites writes = runUntilWritten(() -> outcome.set(runVertical(vertical)), rejectionsAtStart);
			return started.ended(outcome.get(), writes.rejected(), writes.notWritten());
		} catch (Throwable t) {
			logger.error("Batch of vertical {} on demand failed", vertical.getId(), t);
			timings.info("Batch of vertical {} : failed, {} s", vertical.getId(), seconds(start));
			return started.failed(String.valueOf(t));
		}
	}

	/**
	 * Waits until the products queued so far are written, then makes them visible to the searches a batch loads its
	 * products with.
	 *
	 * @param moment what they were queued before, for the message
	 * @throws IllegalStateException if they are not written in time; a failure of the refresh is thrown too
	 */
	private void makeQueuedProductsReadable(VerticalConfig vertical, String moment) {
		String notWritten = awaitQueuedProducts(moment);
		if (notWritten != null) {
			throw new IllegalStateException("Batch not run: " + notWritten);
		}
		dataRepository.refreshVertical(vertical.getId());
	}

	/**
	 * Searches EPREL again for every product with offers of the vertical, excluded ones included, whatever the date of
	 * its last search, then waits until they are written and readable by the batch that follows. Like the batch, each
	 * page gets the realtime offers written since the load just before it is queued.
	 *
	 * <p>The products Elasticsearch refuses do not stop it: they cannot be told apart from those of the feeds, and are
	 * counted with those of the batch. Any failure of the read, of an EPREL search, of the wait or of the refresh is
	 * thrown.
	 */
	private void replayEprel(VerticalConfig vertical) {
		long start = System.nanoTime();
		List<Product> products;
		try (Stream<Product> stream = dataRepository.getProductsMatchingVerticalId(vertical)) {
			products = stream.filter(product -> offeredInCohort(product, vertical)).toList();
		}
		try {
			for (int from = 0; from < products.size(); from += INDEXATION_PAGE_SIZE) {
				List<Product> page = products.subList(from, Math.min(from + INDEXATION_PAGE_SIZE, products.size()));
				Map<Product, Long> loadedVersions = new IdentityHashMap<>();
				page.forEach(product -> loadedVersions.put(product, product.getLastChange()));
				completionFacadeService.replayEprel(page, vertical);
				offerMerger.apply(page, loadedVersions);
				dataRepository.addToFullindexationQueue(page);
			}
		} catch (RuntimeException e) {
			// The place and the marker are held until the pages already queued are written
			String notWritten = awaitQueuedProducts("its end");
			if (notWritten != null) {
				timings.warn("EPREL replay of vertical {} stopped, but {}", vertical.getId(), notWritten);
			}
			throw e;
		}
		makeQueuedProductsReadable(vertical, "the end of the EPREL replay");
		timings.info("EPREL replay of vertical {} : {} products in {} s", vertical.getId(), products.size(), seconds(start));
	}

	private boolean skippedForReindex() {
		if (frozenForReindex) {
			timings.info("Batch skipped: clean reindex of the global index in progress (product-index.reindex-target)");
		}
		return frozenForReindex;
	}

	/**
	 * @return the name of the batch in progress, complete or of one vertical, {@code null} without one
	 */
	public String runningBatch() {
		return slot.running();
	}

	/**
	 * Runs a batch that holds the {@link #slot}, under the marker, then releases both, failure included: a failed batch
	 * must neither refuse the next ones nor hold the deployments until the marker gets stale.
	 *
	 * <p>Both are held until the products queued by the batch are written (GOU-5092): the marker so that a deployment
	 * does not stop the api on them, the place so that the next batch does not load, then score, their previous version.
	 * The products refused by Elasticsearch are logged after that wait, so that the last ones are counted.
	 */
	private void runAndRelease(Runnable batch) {
		try {
			batchRunningMarker.begin();
			try {
				runUntilWritten(batch, rejections());
			} finally {
				batchRunningMarker.end();
			}
		} finally {
			slot.release();
		}
	}

	/**
	 * How the products of a batch were written.
	 *
	 * @param rejected   products Elasticsearch refused since the start of the batch, those of the feeds included
	 * @param notWritten why some of its products may not be written, {@code null} when they all left the queue
	 */
	private record BatchWrites(long rejected, String notWritten) {
	}

	/**
	 * Runs a batch, then waits for the write of its products, failure included. The caller holds the place and the marker.
	 *
	 * @param rejectionsAtStart the rejections counted at the start of the run
	 */
	private BatchWrites runUntilWritten(Runnable batch, IndexationRejections.Snapshot rejectionsAtStart) {
		forgetClicksOfRun();
		try {
			String notWritten;
			long rejected;
			try {
				batch.run();
			} finally {
				notWritten = awaitProductsWritten();
				rejected = logRejections(rejectionsAtStart);
			}
			return new BatchWrites(rejected, notWritten);
		} finally {
			forgetClicksOfRun();
		}
	}

	/**
	 * Waits for the products of a batch that ran, see {@link #awaitQueuedProducts}.
	 *
	 * @return {@code null} once they are written, else the reason, also logged in WARN
	 */
	private String awaitProductsWritten() {
		String notWritten = awaitQueuedProducts("its end");
		if (notWritten != null) {
			timings.warn(Thread.currentThread().isInterrupted() ? "Batch over, {}" : "Batch over, but {}", notWritten);
		}
		return notWritten;
	}

	/**
	 * Waits until the products queued so far are written, without those the feeds queue meanwhile, at most
	 * {@code indexation-config.batch-write-timeout}.
	 *
	 * @param moment what they were queued before, for the message
	 * @return {@code null} once they are, else the reason
	 */
	private String awaitQueuedProducts(String moment) {
		IndexationConfig conf = apiProperties == null ? null : apiProperties.getIndexationConfig();
		Duration timeout = (conf == null ? new IndexationConfig() : conf).getBatchWriteTimeout();
		try {
			long left = dataRepository.awaitQueuedProductsWritten(timeout);
			return left == 0 ? null : "up to " + left + " products queued before " + moment + " are not written (wait of "
					+ timeout.toSeconds() + " s at most)";
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return "wait for the write of its products interrupted: the api stops";
		}
	}

	/**
	 * Batch of every vertical, then the score cleanup outside verticals. A vertical that fails is logged (ERROR, and a
	 * {@code failed} line on the {@link #TIMINGS_LOGGER}) and skipped: the next verticals and the cleanup still run
	 * (GOU-2273). The caller holds the {@link #slot} and the marker.
	 */
	void runAllVerticals() {
		long start = System.nanoTime();
		timings.info("Start of batch");
		/////////////////////////////////////////////
		// On each vertical, products are in memory loaded
		/////////////////////////////////////////////
		for (VerticalConfig vertical : verticalsConfigService.getConfigsWithoutDefault()) {
			// A failing vertical (loading, completion, aggregation) must not stop the next ones nor the
			// score cleanup outside verticals (GOU-2273)
			long verticalStart = System.nanoTime();
			try {
				runVertical(vertical);
			} catch (RuntimeException e) {
				logger.error("Batch of vertical {} failed, moving on to the next vertical", vertical.getId(), e);
				timings.info("Batch of vertical {} : failed, {} s", vertical.getId(), seconds(verticalStart));
			}
		}

		clearScoresOutsideVerticals();
		sanitizeExcludedBrandsOutsideVerticals();

		timings.info("End of batch in {} s", seconds(start));
	}

	/** The rejections of the full indexation counted so far; none if the repository has no counter (a mock). */
	private IndexationRejections.Snapshot rejections() {
		IndexationRejections rejections = dataRepository.getFullIndexationRejections();
		return rejections == null ? IndexationRejections.Snapshot.NONE : rejections.snapshot();
	}

	/**
	 * Logs in WARN on the {@link #TIMINGS_LOGGER} the products Elasticsearch refused to index since the start of the
	 * batch, by cause (GOU-4535): a refused bulk item is not retried, the product keeps its previous version in the
	 * index. Called once the products of the batch are written: only those left by a wait that ran out are missing.
	 *
	 * @param atStart the rejections counted at the start of the batch
	 * @return the products refused since then
	 */
	private long logRejections(IndexationRejections.Snapshot atStart) {
		IndexationRejections.Snapshot rejected = rejections().since(atStart);
		if (rejected.total() > 0) {
			timings.warn("Batch : {} products rejected by Elasticsearch since the start of batch, not written : {}",
					rejected.total(), rejected.byCause());
		}
		return rejected.total();
	}

	/**
	 * Clears the scores, ranking and ImpactScore assessment metadata of the products outside the batched verticals
	 * (GOU-2133): without a vertical, or of a vertical the batch does not run. The vertical batches never load them,
	 * so {@link #clearObsoleteScores} cannot reach them, and their old ImpactScore stayed on the product page, the
	 * global search and the comparator. Same rule as {@link #clearObsoleteScores} for a product leaving its vertical.
	 *
	 * <p>Disabled by default ({@code score-cleanup.enabled}): it then only counts the products it would clear. When
	 * enabled, it clears at most {@code score-cleanup.max-products} products per run, by partial bulk updates of
	 * those three fields only. A cleared product no longer matches, so a second run touches nothing. Both outcomes
	 * are logged in INFO by the {@link #TIMINGS_LOGGER}, with the duration. A failure is logged and never stops the
	 * batch.
	 */
	void clearScoresOutsideVerticals() {
		ScoreCleanupProperties conf = apiProperties == null ? null : apiProperties.getScoreCleanup();
		if (conf == null) {
			return;
		}
		long start = System.nanoTime();
		Set<String> batchedVerticals = verticalsConfigService.getConfigsWithoutDefault().stream()
				.map(VerticalConfig::getId)
				.collect(Collectors.toSet());
		if (batchedVerticals.isEmpty()) {
			// Every scored product would be outside the verticals: never clear the whole index on a missing config
			logger.error("Score cleanup skipped: no batched vertical");
			return;
		}
		try {
			long targeted = dataRepository.countScoredOutsideVerticals(batchedVerticals);
			if (!conf.isEnabled()) {
				timings.info("Score cleanup outside verticals : disabled, {} products would be cleared", targeted);
				return;
			}
			int bulkSize = Math.max(1, conf.getBulkSize());
			List<Long> page = new ArrayList<>(bulkSize);
			long cleared = 0;
			long failed = 0;
			try (Stream<Long> ids = dataRepository.exportIdsScoredOutsideVerticals(batchedVerticals)) {
				Iterator<Long> iterator = ids.limit(Math.max(0, conf.getMaxProducts())).iterator();
				while (iterator.hasNext()) {
					page.add(iterator.next());
					if (page.size() == bulkSize || !iterator.hasNext()) {
						try {
							dataRepository.clearScores(page, batchedVerticals);
							cleared += page.size();
						} catch (RuntimeException e) {
							failed += page.size();
							logger.error("Score cleanup: bulk of {} products failed", page.size(), e);
						}
						page.clear();
					}
				}
			}
			timings.info("Score cleanup outside verticals : {} products cleared, {} failed, of {} targeted, in {} s",
					cleared, failed, targeted, seconds(start));
		} catch (RuntimeException e) {
			logger.error("Score cleanup outside verticals failed", e);
		}
	}

	/**
	 * Re-aggregates the products without vertical that still hold a brand of the {@code brandsExclusion} of
	 * {@code _default.yml} (GOU-4179): no vertical batch loads them and an unchanged offer only gets a partial update,
	 * which never replays the brand election, so an exclusion added later never reached them.
	 *
	 * <p>Disabled by default ({@code excluded-brand-cleanup.enabled}): it then only counts the products it would
	 * re-aggregate. When enabled, it re-aggregates at most {@code excluded-brand-cleanup.max-products} products per
	 * run ({@link AggregationFacadeService#sanitizeExcludedBrandsOutsideVerticals}). Both outcomes are logged in INFO
	 * by the {@link #TIMINGS_LOGGER}, with the duration. A failure is logged and never stops the batch.
	 */
	void sanitizeExcludedBrandsOutsideVerticals() {
		ExcludedBrandCleanupProperties conf = apiProperties == null ? null : apiProperties.getExcludedBrandCleanup();
		VerticalConfig defaults = verticalsConfigService.getDefaultConfig();
		if (conf == null || defaults == null || defaults.getBrandsExclusion() == null
				|| defaults.getBrandsExclusion().isEmpty()) {
			return;
		}
		long start = System.nanoTime();
		try {
			if (!conf.isEnabled()) {
				long targeted = defaults.getBrandsExclusion().stream()
						.filter(StringUtils::isNotBlank)
						.map(Product::normalizeBrand)
						.distinct()
						.mapToLong(dataRepository::countWithoutVerticalByBrand)
						.sum();
				timings.info("Excluded brands outside verticals : disabled, {} products would be re-aggregated", targeted);
				return;
			}
			long queued = aggregationFacadeService.sanitizeExcludedBrandsOutsideVerticals(defaults.getBrandsExclusion(),
					conf.getMaxProducts());
			timings.info("Excluded brands outside verticals : {} products re-aggregated in {} s", queued, seconds(start));
		} catch (RuntimeException e) {
			logger.error("Re-aggregation of the products without vertical holding an excluded brand failed", e);
		}
	}

	private static long seconds(long startNanos) {
		return (System.nanoTime() - startNanos) / 1_000_000_000L;
	}

	/**
	 * Batch a specific vertical: loads its products, classifies, completes, aggregates and scores them, then
	 * queues them for full indexation.
	 *
	 * <p>Only the products still in this vertical after the classification, and again after the aggregation, are
	 * completed and scored with its configuration and cohort. A product moved to another vertical is indexed with
	 * its scores untouched: the batch of its new vertical scores it (GOU-2273).
	 *
	 * <p>The products are those of the vertical, plus the products without vertical holding one of its
	 * {@code matchingCategories}: its classification moves them in when the category rule gives this vertical, so
	 * the stock indexed before the vertical existed, or before a category was added to it, joins it. A hidden
	 * vertical ({@code enabled: false}) always loads them (GOU-3413); a published one when
	 * {@code batchUnclassifiedStock} is on, the value of {@code _default.yml} (GOU-3675). The others are indexed
	 * again without vertical.
	 *
	 * <p>The realtime indexation keeps running meanwhile. The full queue is not flushed, and each page of
	 * products gets the offers written in realtime since its load ({@link BatchOfferMerger}) just before being
	 * queued: an offer update indexed or queued during the batch is never overwritten by the offers loaded at its
	 * start (GOU-1709). The completions move {@code lastChange}, so the realtime states are compared with the
	 * {@code lastChange} read at load time; offers added by the batch (by a completion) are merged with the
	 * realtime ones.
	 *
	 * <p>The {@code end} line of the timings ends with {@code rejected=N}: the products Elasticsearch refused to index
	 * from the full queue since the start of this vertical (GOU-4535). The queue being asynchronous, the tail of a
	 * vertical can be counted on the next one; {@link #logRejections} warns of the total, once all are written.
	 *
	 * <p>The caller holds the {@link #slot} and the marker.
	 *
	 * @param vertical the vertical to batch
	 * @return whether its products were queued for indexation, and the ImpactScore alerts of this batch
	 */
	VerticalOutcome runVertical(VerticalConfig vertical) {
		Set<Product> allProducts = new HashSet<>();
		long start = System.nanoTime();
		timings.info("Batch of vertical {} : start", vertical.getId());
		long rejectedAtStart = rejections().total();

		logger.info("Loading products in memory for vertical {}", vertical);

		// We take all products that are typed with the given vertical. The read fails rather than return part of them;
		// the count taken just before keeps a gap with the index visible in the timings (GOU-3417)
		long counted = dataRepository.countItemsByVertical(vertical.getId());
		try (java.util.stream.Stream<Product> stream = dataRepository.getProductsMatchingVerticalId(vertical)) {
			allProducts = stream.collect(Collectors.toSet());
		}
		timings.info("Batch of vertical {} : {} products loaded, {} counted in the index before the load",
				vertical.getId(), allProducts.size(), counted);
		// The products without vertical of its categories are classified too: the stock indexed before the vertical
		// existed, or before a category was added to it, only gets partial offer updates, which never replay the
		// taxonomy (GOU-3413 for a hidden vertical, GOU-3675 for a published one)
		if (!vertical.isEnabled() || vertical.isBatchUnclassifiedStock()) {
			int typed = allProducts.size();
			long unclassifiedStart = System.nanoTime();
			try (java.util.stream.Stream<Product> stream = dataRepository.getUnclassifiedProductsMatchingCategories(vertical)) {
				stream.forEach(allProducts::add);
			}
			timings.info("Batch of vertical {} : {} products without vertical of its categories added to its {} products in {} s",
					vertical.getId(), allProducts.size() - typed, typed, seconds(unclassifiedStart));
		}
		// The completions move lastChange: realtime offers written during the batch are compared with this version
		Map<Product, Long> loadedVersions = new IdentityHashMap<>();
		allProducts.forEach(product -> loadedVersions.put(product, product.getLastChange()));

		logger.info("Sanitisation of {} products for vertical {}", allProducts.size(), vertical.getId());

		////////////////////
		// We apply simple classification to unmatch products from verticals if needed
		////////////////////
		aggregationFacadeService.classificationAggregator(vertical, allProducts);
		long loaded = System.nanoTime();

		// The living products: with offers on a market of the cohort (impactScoreCohortMarkets, GOU-4375), and still in
		// this vertical after the classification. A product moved to another vertical is indexed without being scored
		// here, its own vertical batch will score it (GOU-2273)
		Set<Product> products = allProducts.stream()
				.filter(e -> offeredInCohort(e, vertical))
				.filter(e -> belongsTo(e, vertical))
				.collect(Collectors.toSet());

		logger.info("Will complete {} products of {}", products.size(), allProducts.size() );

		////////////////////
		//  Launch completion on this products
		////////////////////
		completionFacadeService.processAll(products, vertical);
		long completed = System.nanoTime();

		logger.info("Will aggregate {} products", products.size());
		//////////////////////////////////
		// Launch aggregation, (now will complete on more Datas (eg API ones)
		/////////////////////////////////
		aggregationFacadeService.aggregateProducts(vertical, allProducts);
		long aggregated = System.nanoTime();


		////////////////////
		//  Scoring
		////////////////////

		List<ImpactScoreBatchGuard.Violation> alerts = List.of();
		boolean scoredByModel = sameProduct.isScoredByModel(vertical);
		SameProductGroups.Report proof = null;

		try {
			// The aggregation replays the taxonomy after the EPREL completion: the vertical can change again
			Set<Product> cohort = products.stream().filter(e -> belongsTo(e, vertical)).collect(Collectors.toSet());
			// We only score the products that are not excluded
			Set<Product> scorable = cohort.stream().filter(e-> !e.isExcluded()).collect(Collectors.toSet());
			logger.info("Will score {} products on a total of {}", scorable.size(), cohort.size());
			Set<Product> withoutOffers = ratedWithoutOffers(allProducts, scorable, vertical);
			ImpactScoreModels models = ImpactScoreModels.NONE;
			Map<String, AppliedScale> scales = score(vertical, allProducts, scorable, withoutOffers, models);
			if (scoredByModel) {
				// The proof reads the ImpactScore each page has alone, to elect the master page that is judged first: a
				// shared one would change which pages are joined (GOU-5878)
				groupDuplicates(allProducts, vertical);
				proof = proveSameProducts(allProducts, vertical, sameProduct, System.currentTimeMillis());
				models = ImpactScoreModels.of(allProducts, vertical);
				timings.info("Batch of vertical {} : scored again with one value per model, {} models of {} pages, {} "
						+ "groups where another order of the pages would join others", vertical.getId(), models.size(),
						models.pageCount(), proof.ambiguous());
				scales = scoreByModel(vertical, allProducts, scorable, withoutOffers, models);
			}
			ImpactScoreBatchGuard.Report checks = impactScoreChecks(vertical, scorable);
			alerts = checks.violations();
			if (checks.blocking()) {
				timings.info("Batch of vertical {} : not indexed, ImpactScore checks failed, {} s", vertical.getId(), seconds(start));
				return VerticalOutcome.notIndexed("ImpactScore checks failed", alerts);
			}
			snapshotImpactScore(vertical, cohort);
			if (impactScoreHistoryWriter != null) {
				impactScoreHistoryWriter.write(vertical, cohort, scales, models);
			}
			if (impactScoreHistoryIndexer != null) {
				impactScoreHistoryIndexer.index(vertical.getId());
			}
		} catch (Exception e) {
			// Scores are cleared before being rebuilt: indexing now would persist partial results
			logger.error("Scoring failed for vertical {} : nothing is indexed for this run", vertical.getId(), e);
			timings.info("Batch of vertical {} : not indexed, scoring failed, {} s", vertical.getId(), seconds(start));
			return VerticalOutcome.notIndexed("scoring failed: " + e, alerts);
		}
		long scored = System.nanoTime();

		if (scoredByModel) {
			joinSameProducts(allProducts, vertical, sameProduct, proof);
		} else {
			assignDuplicateGroups(allProducts, vertical);
			assignSameProductGroups(allProducts, vertical, sameProduct, this::clicksOfRun);
		}

		////////////////////
		//  Persisting
		////////////////////

		logger.info("Adding {} ({} completed) products to indexation",allProducts.size(), products.size());
		// The queue is never flushed: realtime updates queued during the batch are indexed before the batch
		// products, which get the realtime offers written since their load just before being queued (GOU-1709)
		List<Product> toIndex = new ArrayList<>(allProducts);
		int refreshed = 0;
		int merged = 0;
		for (int from = 0; from < toIndex.size(); from += INDEXATION_PAGE_SIZE) {
			List<Product> page = toIndex.subList(from, Math.min(from + INDEXATION_PAGE_SIZE, toIndex.size()));
			BatchOfferMerger.Result result = offerMerger.apply(page, loadedVersions);
			refreshed += result.refreshed();
			merged += result.merged();
			dataRepository.addToFullindexationQueue(page);
		}
		logger.info("{} products of vertical {} got offers updated in realtime during the batch, {} of them merged with "
				+ "offers added by the batch", refreshed, vertical.getId(), merged);
		// Every product of the vertical is rewritten: its index drops those that left it (ADR 0026)
		try {
			dataRepository.reconcileVerticalIndex(vertical.getId());
		} catch (RuntimeException e) {
			logger.error("Reconciliation of the index of vertical {} failed, retried at the next batch", vertical.getId(), e);
		}
		long end = System.nanoTime();
		String endLine = MessageFormatter.arrayFormat("Batch of vertical {} : end in {} s ({} products, {} completed) ; "
				+ "load and classification {} s, completion {} s, aggregation {} s, scoring {} s, indexation queue {} s, "
				+ "rejected={}", new Object[] { vertical.getId(),
				(end - start) / 1_000_000_000L, allProducts.size(), products.size(), (loaded - start) / 1_000_000_000L,
				(completed - loaded) / 1_000_000_000L, (aggregated - completed) / 1_000_000_000L,
				(scored - aggregated) / 1_000_000_000L, (end - scored) / 1_000_000_000L,
				rejections().total() - rejectedAtStart }).getMessage();
		timings.info("{}", endLine);
		return new VerticalOutcome(endLine, null, alerts);
	}

	/**
	 * Groups the pages of the same product under several GTINs and elects their master page (GOU-2733,
	 * {@link ProductDuplicateGroups}), once the scores are rebuilt. The pages are those still in the vertical and not
	 * excluded, with or without offers; an excluded page loses its group, a page moved to another vertical keeps it
	 * until the batch of its new vertical. The groups are computed in every vertical, whatever its
	 * {@code masterCanonical} flag, so that the master is already stable when the flag is turned on. A failure keeps
	 * the groups of the previous batch and never stops the indexation.
	 *
	 * @param products every product of the vertical, after scoring
	 * @param vertical the vertical being batched
	 */
	static void assignDuplicateGroups(Collection<Product> products, VerticalConfig vertical) {
		try {
			groupDuplicates(products, vertical);
		} catch (RuntimeException e) {
			logger.error("Duplicate groups could not be computed for vertical {} : previous groups kept",
					vertical.getId(), e);
		}
	}

	/** {@link #assignDuplicateGroups}, a failure left to the caller. */
	private static void groupDuplicates(Collection<Product> products, VerticalConfig vertical) {
		List<Product> cohort = new ArrayList<>();
		for (Product product : products) {
			if (!belongsTo(product, vertical)) {
				continue;
			}
			if (product.isExcluded()) {
				product.setDuplicateGroup(null);
			} else {
				cohort.add(product);
			}
		}
		ProductDuplicateGroups.Report report = ProductDuplicateGroups.assign(cohort, vertical,
				System.currentTimeMillis(), Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION));
		timings.info("Duplicate groups of vertical {} (canonical to the master {}) : {} groups, {} pages, {} pages "
				+ "canonicalised, {} groups without indexable page, {} master changes, {} pending challengers, "
				+ "{} pages left out of a group (bundle, other product)",
				vertical.getId(), ProductDuplicateGroups.isEnabled(vertical, null) ? "enabled" : "disabled",
				report.groups(), report.groupedPages(), report.canonicalisedPages(), report.groupsWithoutMaster(),
				report.masterChanges(), report.pendingChallengers(), report.outsiders());
	}

	/**
	 * Judges the pages of the duplicate groups one by one and stores the verdict ({@link SameProductGroups}, ADR 0027),
	 * once the groups of this batch are known. Computed in every vertical, whatever its {@code sameProduct} flag, so
	 * that the proof is measured before a vertical is turned on. An excluded page loses its link, a page moved to
	 * another vertical keeps it until the batch of its new vertical. In a vertical whose joined view is on, the joined
	 * pages also get the offers of their twins ({@link TwinOffers}, GOU-5504) and their values for the attributes they
	 * lack ({@link TwinAttributes}, GOU-5506), after the scoring, which must not see them. A failure on the
	 * attributes of a group leaves the other groups and every offer in place; any other one leaves the pages not judged
	 * yet without link. None stops the indexation.
	 *
	 * @param products every product of the vertical, with its duplicate group
	 * @param vertical the vertical being batched
	 * @param settings environment list and corrections table
	 */
	static void assignSameProductGroups(Collection<Product> products, VerticalConfig vertical,
			SameProductSettings settings) {
		assignSameProductGroups(products, vertical, settings, () -> null);
	}

	/**
	 * Same, the line heads of a vertical with variants being the pages with the most Google clicks (ADR 0031
	 * section 4).
	 *
	 * @param products every product of the vertical, with its duplicate group
	 * @param vertical the vertical being batched
	 * @param settings environment list and corrections table
	 * @param clicks   clicks by product id of the batch, asked only by a vertical with variants; {@code null} gives
	 *                 the master order alone
	 */
	static void assignSameProductGroups(Collection<Product> products, VerticalConfig vertical,
			SameProductSettings settings, Supplier<Map<Long, Long>> clicks) {
		long now = System.currentTimeMillis();
		try {
			if (VariantLines.isConcerned(vertical)) {
				assignVariantLines(judgedPages(products, vertical), vertical, settings, now,
						Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION), clicks.get());
				return;
			}
			joinTwins(products, vertical, settings, proveSameProducts(products, vertical, settings, now), now);
		} catch (RuntimeException e) {
			logger.error("Same product proof could not be computed for vertical {}", vertical.getId(), e);
		}
	}

	/** The pages to judge; an excluded page loses its link. */
	private static List<Product> judgedPages(Collection<Product> products, VerticalConfig vertical) {
		List<Product> cohort = new ArrayList<>();
		for (Product product : products) {
			if (!belongsTo(product, vertical)) {
				continue;
			}
			if (product.isExcluded()) {
				product.setModelGroup(null);
			} else {
				cohort.add(product);
			}
		}
		return cohort;
	}

	/** The proof of {@link #assignSameProductGroups}, without the twins; a failure is left to the caller. */
	private static SameProductGroups.Report proveSameProducts(Collection<Product> products, VerticalConfig vertical,
			SameProductSettings settings, long now) {
		return SameProductGroups.assign(judgedPages(products, vertical), vertical, settings.corrections(), now,
				Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION));
	}

	/**
	 * In a vertical scored by model, the end of {@link #assignSameProductGroups}: the offers and attributes of the
	 * twins, written once the pages have their final score, which must not see them. A failure stops nothing.
	 */
	private static void joinSameProducts(Collection<Product> products, VerticalConfig vertical,
			SameProductSettings settings, SameProductGroups.Report proof) {
		try {
			joinTwins(products, vertical, settings, proof, System.currentTimeMillis());
		} catch (RuntimeException e) {
			logger.error("Twins of the same products could not be joined for vertical {}", vertical.getId(), e);
		}
	}

	/** Joins the twins when the joined view of the vertical is on, then logs the proof. */
	private static void joinTwins(Collection<Product> products, VerticalConfig vertical, SameProductSettings settings,
			SameProductGroups.Report proof, long now) {
		boolean enabled = SameProductGroups.isEnabled(vertical, settings.enabledVerticals());
		if (enabled) {
			joinTwins(judgedPages(products, vertical), vertical, now,
					Duration.ofMillis(ProductRepository.VALID_UNTIL_DURATION));
		}
		timings.info("Same product proof of vertical {} (joined view {}) : {} certain pages, {} unproven, {} "
				+ "contradicted, {} corrected by the table, {} pages joined in {} groups", vertical.getId(),
				enabled ? "enabled" : "disabled",
				proof.certain(), proof.unproven(), proof.contradicted(), proof.corrected(),
				proof.joinedPages(), proof.groups());
	}

	/**
	 * Names, proof and lines of a vertical whose matrix declares variant axes (ADR 0031, GOU-5759), instead of the
	 * same product rule of the duplicate groups. Computed whatever {@code variants.enabled}; the exact duplicates of a
	 * line only get the offers and attributes of their twins once the flag or the environment list turns it on. The
	 * heads are the pages with the most clicks, then the master order; without clicks, the master order alone.
	 */
	private static void assignVariantLines(List<Product> cohort, VerticalConfig vertical, SameProductSettings settings,
			long now, Duration maxOfferAge, Map<Long, Long> clicks) {
		boolean enabled = VariantLines.isEnabled(vertical, settings.variantVerticals());
		VariantLines.Report report = VariantLines.assign(cohort, vertical, settings.corrections(), now, maxOfferAge,
				clicks);
		VariantSummaries.assign(cohort, vertical, now, maxOfferAge);
		if (enabled) {
			joinTwins(cohort, vertical, now, maxOfferAge);
		}
		timings.info("Variant lines of vertical {} (variants {}) : {} named pages, {} certain, {} unproven, {} "
				+ "contradicted, {} corrected by the table, {} pages in {} lines, {} pages joined as the same product, "
				+ "{} pages with an unknown word after the name {}", vertical.getId(),
				enabled ? "enabled" : "disabled", report.named(), report.certain(), report.unproven(),
				report.contradicted(), report.corrected(), report.linedPages(), report.lines(), report.samePages(),
				report.unknownWordPages(), report.unknownWords().entrySet().stream().limit(MAX_LOGGED_UNKNOWN_WORDS).toList());
	}

	/** The offers and missing attributes of their twins on the pages joined as one product (GOU-5504, GOU-5506). */
	private static void joinTwins(List<Product> cohort, VerticalConfig vertical, long now, Duration maxOfferAge) {
		TwinOffers.groups(cohort).values().forEach(group -> {
			group.forEach(page -> page.getModelGroup().setTwins(TwinOffers.of(page, group, now, maxOfferAge)));
			try {
				group.forEach(page -> page.getModelGroup().setTwinAttributes(
						TwinAttributes.of(page, group, vertical.getAttributesConfig())));
			} catch (RuntimeException e) {
				logger.error("Attributes of the twins could not be computed for the group {} of vertical {}",
						group.getFirst().getModelGroup().getGtins(), vertical.getId(), e);
			}
		});
	}

	/**
	 * Runs the ImpactScore checks (GOU-1895). A blocking violation forbids the indexation, like a scoring failure.
	 * A failure of the guard itself never blocks: the alert would then hide the data it is meant to protect.
	 *
	 * @param vertical the vertical being batched
	 * @param scorable the products just scored
	 * @return the report of the checks: a blocking one forbids the indexation
	 */
	private ImpactScoreBatchGuard.Report impactScoreChecks(VerticalConfig vertical, Collection<Product> scorable) {
		try {
			eprelMatchMetrics.record(vertical.getId(), scorable);
		} catch (RuntimeException e) {
			logger.error("EPREL match metrics could not be recorded for vertical {}", vertical.getId(), e);
		}
		try {
			ImpactScoreBatchGuard.Report report = impactScoreGuard.verify(vertical, scorable);
			if (report.blocking()) {
				logger.error("ImpactScore checks failed for vertical {} : nothing is indexed for this run", vertical.getId());
			}
			return report;
		} catch (RuntimeException e) {
			logger.error("ImpactScore checks could not run for vertical {}", vertical.getId(), e);
			return new ImpactScoreBatchGuard.Report(vertical.getId(), null, List.of(new ImpactScoreBatchGuard.Violation(
					ImpactScoreBatchGuard.Severity.WARNING, "CHECKS_NOT_RUN", "the checks could not run: " + e)));
		}
	}

	/**
	 * Removes the scores a scoring run cannot have refreshed and that must not stay published.
	 *
	 * <p>Excluded products and products unmatched from the vertical no longer belong to the scored cohort, so
	 * all their scores, their ranking and their ImpactScore assessment metadata are removed. Products without offers on
	 * a market of the cohort ({@code impactScoreCohortMarkets}) keep their score and its assessment metadata (they stay
	 * in the sitemap, GOU-1744), just recomputed on the scales of the day ({@link #ratedWithoutOffers}, GOU-5912), but
	 * lose the ranks of an earlier cohort (GOU-2071). In methodology V1 only, an ImpactScore still overwritten by a
	 * composite (only that defect sets aggregates on it) is recomputed from the sub-scores the product holds, and
	 * removed when it cannot be.
	 *
	 * <p>A product now in another vertical (moved by the classification or the aggregation) is left untouched: its
	 * scores are neither cleared nor recomputed with the weights of this vertical, the batch of its new vertical
	 * scores it (GOU-2273).
	 *
	 * @param products every product of the vertical, after scoring
	 * @param vertical the vertical configuration, for the ImpactScore weights
	 */
	static void clearObsoleteScores(Collection<Product> products, VerticalConfig vertical) {
		EcoScoreAggregationService impactScore = new EcoScoreAggregationService(logger);
		boolean v2 = vertical != null && vertical.getImpactScoreConfig() != null
				&& vertical.getImpactScoreConfig().isAtLeastV2();
		for (Product product : products) {
			if (movedToAnotherVertical(product, vertical)) {
				continue;
			}
			if (product.isExcluded() || product.getVertical() == null) {
				product.getScores().clear();
				product.setRanking(new EcoScoreRanking());
				product.setImpactScoreMeta(null);
			} else if (!v2 && hasCompositeImpactScore(product)) {
				Score recomputed = impactScore.recomputeFromStoredSubScores(product, vertical);
				if (recomputed == null) {
					product.getScores().remove(product.ecoscore().getName());
					product.setRanking(new EcoScoreRanking());
				} else {
					product.getScores().put(recomputed.getName(), recomputed);
				}
			}
			if (!product.isExcluded() && product.getVertical() != null
					&& !offeredInCohort(product, vertical)) {
				clearRanks(product);
			}
		}
	}

	/**
	 * Scores the products of a vertical: the cohort, then the rated products without offers on its scales, then the
	 * other products without offers of a listed vertical ({@link #scoreWithoutOffers}), and clears what this run could not
	 * refresh. Run twice, it gives the scores of the second run alone.
	 *
	 * @param vertical      the vertical being batched
	 * @param allProducts   every product loaded by the batch
	 * @param scorable      the cohort
	 * @param withoutOffers the rated products without offers, listed once per batch, before any score changes: a product
	 *                      rated thanks to its model alone must not leave the list after a run without the models
	 * @param models        the pages that share one value per criterion, {@link ImpactScoreModels#NONE} for none
	 * @return the normalization applied to each score
	 */
	private Map<String, AppliedScale> score(VerticalConfig vertical, Collection<Product> allProducts,
			Set<Product> scorable, Set<Product> withoutOffers, ImpactScoreModels models) {
		Map<String, AppliedScale> scales = score(vertical, scorable, withoutOffers, models);
		if (!withoutOffers.isEmpty()) {
			timings.info("Batch of vertical {} : {} rated products without offers rescored, {} no longer rated",
					vertical.getId(), withoutOffers.size(),
					withoutOffers.stream().filter(product -> product.ecoscore() == null).count());
		}
		scoreWithoutOffers(vertical, allProducts, scorable, withoutOffers, models);
		clearObsoleteScores(allProducts, vertical);
		return scales;
	}

	/**
	 * The second scoring of a vertical scored by model (GOU-5878). A product without offers that its model does not rate
	 * takes back the scores and the assessment it has alone: as without the models, the next batches no longer score it
	 * ({@link #ratedWithoutOffers}), and it would keep the values of its model even once it has left it.
	 */
	private Map<String, AppliedScale> scoreByModel(VerticalConfig vertical, Collection<Product> allProducts,
			Set<Product> scorable, Set<Product> withoutOffers, ImpactScoreModels models) {
		Map<Product, Map<String, Score>> scoresAlone = new IdentityHashMap<>();
		Map<Product, ImpactScoreMeta> assessmentsAlone = new IdentityHashMap<>();
		allProducts.stream().filter(product -> !scorable.contains(product)).forEach(product -> {
			scoresAlone.put(product, new HashMap<>(product.getScores()));
			assessmentsAlone.put(product, product.getImpactScoreMeta());
		});
		Map<String, AppliedScale> scales = score(vertical, allProducts, scorable, withoutOffers, models);
		scoresAlone.forEach((product, scores) -> {
			if (product.ecoscore() == null) {
				product.getScores().clear();
				product.getScores().putAll(scores);
				product.setImpactScoreMeta(assessmentsAlone.get(product));
			}
		});
		return scales;
	}

	private Map<String, AppliedScale> score(VerticalConfig vertical, Set<Product> cohort, Set<Product> outsideCohort,
			ImpactScoreModels models) {
		return models == ImpactScoreModels.NONE ? aggregationFacadeService.score(vertical, cohort, outsideCohort)
				: aggregationFacadeService.score(vertical, cohort, outsideCohort, models);
	}

	/**
	 * In a vertical of {@code impactscore.score-without-offers-verticals} (version 3, GOU-5820), scores the products of
	 * the vertical without offers that {@link #ratedWithoutOffers} leaves out: those that hold no ImpactScore, and all of
	 * them when the cohort is empty. A frozen scale gives them the criteria and the ImpactScore they would have in the
	 * cohort, with the same revisions. They get no rank, and the statistics of the cohort, which they do not enter. Their
	 * scores that no frozen scale gives (data quality, attributes out of the matrix) stay as stored; the composites,
	 * which would contradict the new criteria, are removed. Nothing is done, and no product changes, in any other
	 * vertical.
	 *
	 * @param vertical    the vertical being batched
	 * @param allProducts every product loaded by the batch
	 * @param cohort      the products with offers the batch has just scored: none of them changes
	 * @param rescored    the rated products without offers it has just rescored: none of them changes either
	 * @param models      the pages that share one value per criterion
	 */
	private void scoreWithoutOffers(VerticalConfig vertical, Collection<Product> allProducts,
			Set<Product> cohort, Set<Product> rescored, ImpactScoreModels models) {
		ImpactScoreConfig config = vertical.getImpactScoreConfig();
		if (config == null || !config.isScoredWithoutOffers()) {
			return;
		}
		long start = System.nanoTime();
		Map<Product, Map<String, Score>> stored = new IdentityHashMap<>();
		for (Product product : allProducts) {
			if (belongsTo(product, vertical) && !product.isExcluded() && !cohort.contains(product)
					&& !rescored.contains(product)) {
				stored.put(product, new HashMap<>(product.getScores()));
			}
		}
		score(vertical, new HashSet<>(stored.keySet()), Set.of(), models);

		Set<String> frozen = new HashSet<>(config.activeCriteriasPonderation().keySet());
		frozen.add(Product.ECOSCORE_NAME);
		Map<String, Score> ofCohort = new HashMap<>();
		cohort.forEach(product -> product.getScores().forEach(ofCohort::putIfAbsent));
		stored.forEach((product, before) -> {
			product.getScores().keySet().retainAll(frozen);
			product.getScores().forEach((name, score) -> {
				Score reference = ofCohort.get(name);
				score.setAbsolute(statistics(reference == null ? null : reference.getAbsolute(), score.getAbsolute()));
				score.setRelativ(statistics(reference == null ? null : reference.getRelativ(), score.getRelativ()));
			});
			before.keySet().removeAll(frozen);
			before.keySet().removeAll(vertical.getCompositeScores());
			product.getScores().putAll(before);
			clearRanks(product);
		});
		timings.info("Batch of vertical {} : {} other products without offers scored too, out of the ranking, in {} s",
				vertical.getId(), stored.size(), seconds(start));
	}

	/** The value of a product with the statistics of the cohort, none when no product of the cohort has the score. */
	private static Cardinality statistics(Cardinality ofCohort, Cardinality ofProduct) {
		if (ofProduct == null) {
			return null;
		}
		Cardinality ret = ofCohort == null ? new Cardinality() : new Cardinality(ofCohort);
		ret.setValue(ofProduct.getValue());
		return ret;
	}

	/**
	 * The rated products the cohort leaves out because they have no offer on its markets: the batch rescores them on
	 * the scales of the cohort, so that an offer coming back never shows a score of an older method (GOU-5912).
	 *
	 * <p>None when there is no scale to measure them on (empty cohort, vertical without ImpactScore weights): they keep
	 * their last score.
	 *
	 * <p>A product that is not rated but holds a value of its model (it had offers at the last batch) is scored once more,
	 * to lose that value (GOU-5878).
	 *
	 * @param products every product of the vertical, before scoring
	 * @param scorable the cohort
	 * @param vertical the batched vertical
	 * @return the products in the vertical, not excluded, without offers, holding an ImpactScore or a value of their model
	 */
	static Set<Product> ratedWithoutOffers(Collection<Product> products, Collection<Product> scorable,
			VerticalConfig vertical) {
		if (scorable.isEmpty() || vertical.getImpactScoreConfig() == null
				|| vertical.getImpactScoreConfig().activeCriteriasPonderation().isEmpty()) {
			return Set.of();
		}
		return products.stream()
				.filter(product -> belongsTo(product, vertical) && !product.isExcluded())
				.filter(product -> !offeredInCohort(product, vertical))
				.filter(product -> product.ecoscore() != null || product.getScores().values().stream()
						.anyMatch(score -> score.getMetadatas() != null
								&& score.getMetadatas().containsKey(Score.TWIN_GTIN_METADATA)))
				.collect(Collectors.toSet());
	}

	/**
	 * @return true when the product has offers on a market of the cohort of the vertical, France alone without
	 *         ImpactScore configuration
	 */
	private static boolean offeredInCohort(Product product, VerticalConfig vertical) {
		return vertical == null || vertical.getImpactScoreConfig() == null ? product.offersCount(Market.FR) > 0
				: vertical.getImpactScoreConfig().isInCohort(product);
	}

	/**
	 * @return true when the product is in the batched vertical
	 */
	private static boolean belongsTo(Product product, VerticalConfig vertical) {
		return vertical.getId().equals(product.getVertical());
	}

	/**
	 * @return true when the product is in another vertical than the batched one, false when either is unknown
	 */
	private static boolean movedToAnotherVertical(Product product, VerticalConfig vertical) {
		return product.getVertical() != null && vertical != null && vertical.getId() != null
				&& !vertical.getId().equals(product.getVertical());
	}

	/**
	 * Clears the ranks a product without offers holds from an earlier cohort, keeping score values and assessment
	 * metadata (GOU-2071).
	 */
	private static void clearRanks(Product product) {
		product.setRanking(new EcoScoreRanking());
		for (Score score : product.getScores().values()) {
			score.setRanking(null);
			score.setLowestScoreId(null);
			score.setHighestScoreId(null);
		}
	}

	private static boolean hasCompositeImpactScore(Product product) {
		Score impactScore = product.ecoscore();
		return impactScore != null && impactScore.getAggregates() != null && !impactScore.getAggregates().isEmpty();
	}





	///////////////////////
	///// Feeds retrieving
	///////////////////////
	///





	/**
     * Fetches all feeds by aggregating datasource properties from all feed services and orphan configurations,
     * then starting the fetching process for each datasource.
     */
    @Scheduled(cron = "${feed.indexation.cron:19 13 23 * * ?}")
    public void fetchFeeds() {
        fetchFeeds(null);
    }

    /**
     * Fetches feeds from a single affiliation provider when requested, or all feeds otherwise. The feeds are queued
     * from the oldest last successful read to the most recent, never read first ({@link FeedReadJournalService#readOrder},
     * GOU-4801), so each feed is read at a steady interval; a feed already queued or being read is not queued again.
     *
     * @param providerName optional affiliation provider name filter
     */
    public void fetchFeeds(String providerName) {
        logger.info("Initiating full feed fetching process.");
        Set<DataSourceProperties> datasources = feedService.getFeedsUrl(providerName);
        if (providerName == null) {
            feedService.warnUnusedExclusions();
        }

        List<DataSourceProperties> datasourceList;
        try {
            datasourceList = feedReadJournal == null ? new ArrayList<>(datasources) : feedReadJournal.readOrder(datasources);
        } catch (RuntimeException e) {
            // The pass must run whatever the journal holds
            logger.error("Cannot order the feeds by their last read, they are queued unordered", e);
            datasourceList = new ArrayList<>(datasources);
        }

        Long passStartedAt = startFeedPass(providerName, datasourceList);

        logger.info("Total feeds to fetch: {}", datasourceList.size());
        int queued = 0;
        for (DataSourceProperties ds : datasourceList) {
            try {
                logger.info("Fetching feed: {}", ds);
                if (feedIndexingService.start(ds, ds.getDatasourceConfigName(), passStartedAt)) {
                    queued++;
                }
            } catch (Exception e) {
                logger.error("Error fetching feed {}: ", ds, e);
            }
        }
        logger.info("Feeds queued: {} of {}, the others are already queued or being read", queued, datasourceList.size());
    }

    /**
     * Records in the feed read journal the start of a pass and the feeds it has to read (GOU-4952), before the first
     * one is queued.
     *
     * @return start of the pass, {@code null} without journal or when it fails: the feeds are then read outside a
     *         pass, and make no offer of a group of several feeds expire
     */
    private Long startFeedPass(String providerName, List<DataSourceProperties> datasources) {
        if (feedReadJournal == null) {
            return null;
        }
        try {
            // A merchant can have feeds at several providers: a pass over one of them does not read them all
            return providerName == null ? feedReadJournal.startFullPass(datasources)
                    : feedReadJournal.startPass(feedService.getFeedsUrl(null), datasources);
        } catch (RuntimeException e) {
            logger.error("Cannot record the feed pass in the journal, its reads make no offer expire", e);
            return null;
        }
    }



    /**
     * Fetches feeds that match the specified feed URL.
     *
     * @param url the feed URL to match
     */
    public void fetchFeedsByUrl(String url) {
        fetchFeedsByUrl(url, null);
    }

    /**
     * Fetches feeds that match the specified feed URL and optional provider.
     *
     * @param url the feed URL to match
     * @param providerName optional affiliation provider name filter
     */
    public void fetchFeedsByUrl(String url, String providerName) {
        // Feed URLs can carry API keys (Awin, Effinity): only the scheme and host are logged
        logger.info("Fetching feeds with URL: {}", RemoteFileCachingService.loggableUrl(url));
        Set<DataSourceProperties> datasources =  feedService.getFeedsUrl(providerName);
        logger.info("Found {} feeds for processing.", datasources.size());

        for (DataSourceProperties ds : datasources) {
            try {
                if (ds.getCsvDatasource().getDatasourceUrls().contains(url)) {
                    logger.info("Fetching feed: {}", ds);
                    feedIndexingService.start(ds, ds.getDatasourceConfigName());
                } else {
                    logger.debug("Skipping feed: {}", ds);
                }
            } catch (Exception e) {
                logger.error("Error fetching feed {}: ", ds, e);
            }
        }
    }

    /**
     * Fetches feeds that match the specified feed key.
     *
     * @param feedKey the feed key to match
     */
    public void fetchFeedsByKey(String feedKey) {
        fetchFeedsByKey(feedKey, null);
    }

    /**
     * Fetches feeds that match the specified feed key and optional provider.
     *
     * @param feedKey the feed key to match
     * @param providerName optional affiliation provider name filter
     */
    public void fetchFeedsByKey(String feedKey, String providerName) {
        logger.info("Fetching feeds with key: {}", feedKey);
        Set<DataSourceProperties> datasources = matchingKey(feedKey, providerName);
        for (DataSourceProperties ds : datasources) {
            try {
                logger.info("Fetching feed {}: {}", ds.getDatasourceConfigName(), ds);
                feedIndexingService.start(ds, ds.getDatasourceConfigName());
            } catch (Exception e) {
                logger.error("Error fetching feed {}: ", ds.getDatasourceConfigName(), e);
            }
        }
    }

    /**
     * Fetches feeds that match the specified datasource/provider name.
     *
     * @param datasourceName the datasource/provider name to match
     */
    public void fetchFeedsByDatasourceName(String datasourceName)
    {
        fetchFeedsByDatasourceName(datasourceName, null);
    }

    /**
     * Fetches feeds that match the specified datasource/provider name and optional provider.
     *
     * @param datasourceName the datasource/provider name to match
     * @param providerName optional affiliation provider name filter
     */
    public void fetchFeedsByDatasourceName(String datasourceName, String providerName)
    {
        logger.info("Fetching feeds with datasource name: {}", datasourceName);
        Set<DataSourceProperties> datasources = feedService.getFeedsByDatasourceName(datasourceName, providerName);
        logger.info("Found {} feeds for datasource name matching.", datasources.size());
        for (DataSourceProperties ds : datasources) {
            try {
                logger.info("Fetching feed {}: {}", ds.getDatasourceConfigName(), ds);
                feedIndexingService.start(ds, ds.getDatasourceConfigName());
            } catch (Exception e) {
                logger.error("Error fetching feed {}: ", ds.getDatasourceConfigName(), e);
            }
        }
    }



    private Set<DataSourceProperties> matchingKey(String feedKey, String providerName) {
        String cleanedKey = IdHelper.azCharAndDigits(feedKey).toLowerCase();
        Set<DataSourceProperties> result = new HashSet<>();
        for (DataSourceProperties ds : feedService.getFeedsUrl(providerName)) {
            try {
                String configName = IdHelper.azCharAndDigits(ds.getDatasourceConfigName()).toLowerCase();
                String dsName = IdHelper.azCharAndDigits(ds.getName()).toLowerCase();
                if (cleanedKey.equals(configName) || cleanedKey.equals(dsName)) {
                    result.add(ds);
                    logger.info("Matched feed: {}", ds);
                }
            } catch (Exception e) {
                logger.error("Error matching feed {}: ", ds, e);
            }
        }
        return result;
    }
}
