package org.open4goods.services.feedservice.service;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.commons.helper.GenericFileLogger;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;
import org.open4goods.services.feedservice.model.QueuedFeedSummary;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.context.event.ContextClosedEvent;
import org.springframework.context.event.EventListener;

import ch.qos.logback.classic.Level;
import jakarta.annotation.PreDestroy;
import tools.jackson.dataformat.csv.CsvSchema;

/**
 * Owns CSV feed indexing queues, dialect detection, and worker health.
 */
public class FeedIndexingService implements HealthIndicator {

    private static final Logger LOGGER = LoggerFactory.getLogger(FeedIndexingService.class);
    private static final int JOBS_QUEUE_CAPACITY = 1000;

    private final CsvDialectDetector csvDialectDetector = new CsvDialectDetector();
    private final BlockingQueue<QueuedFeed> queue = new LinkedBlockingQueue<>(JOBS_QUEUE_CAPACITY);
    private final AtomicLong feedNoUrls = new AtomicLong(0L);
    private final Set<String> brokenCsvFiles = Collections.synchronizedSet(new HashSet<>());
    private final List<FeedIndexingWorker> feedWorkers = new ArrayList<>();
    /** Queue keys ({@link #queueKey}) of the datasources queued or being read (GOU-4801). */
    private final Set<String> queuedOrRead = ConcurrentHashMap.newKeySet();
    private volatile FeedIndexingActivityListener activityListener = FeedIndexingActivityListener.NONE;
    private volatile FeedReadListener readListener = FeedReadListener.NONE;
    private volatile FeedLineRegistry lineRegistry = FeedLineRegistry.NONE;
    /** Set by {@link #contextClosed()} and {@link #destroy()}: workers take no new feed, and reads ending afterwards are INTERRUPTED (GOU-4801). */
    private volatile boolean stopping;
    private final FeedIndexingProperties.PresumedStock presumedStock;
    /** Number of workers taking feeds from the queue. */
    private final int workers;

    public FeedIndexingService(FeedIndexingProperties properties, DataFragmentCompletionService completionService,
            DataFragmentIndexer dataFragmentIndexer, RemoteFileCachingService remoteFileCachingService,
            String logsFolder) {
        this(properties, completionService, dataFragmentIndexer, remoteFileCachingService, logsFolder,
                Math.max(1, properties.getConcurrentFetcherTask()));
    }

    /**
     * Creates the service with the given number of worker threads, none in tests that take the queued feeds
     * themselves.
     */
    FeedIndexingService(FeedIndexingProperties properties, DataFragmentCompletionService completionService,
            DataFragmentIndexer dataFragmentIndexer, RemoteFileCachingService remoteFileCachingService,
            String logsFolder, int workers) {
        presumedStock = properties.getPresumedStock();
        this.workers = workers;
        for (int i = 0; i < workers; i++) {
            FeedIndexingWorker worker = new FeedIndexingWorker(this, completionService, dataFragmentIndexer,
                    properties.getWorkerPauseDurationMs(), logsFolder, remoteFileCachingService,
                    properties.isDownloadAhead());
            feedWorkers.add(worker);
            Thread thread = new Thread(worker);
            thread.setName("feed-indexing-worker-" + i);
            thread.start();
        }
    }

    /**
     * Registers the listener told when feeds are queued and when their import ends (GOU-3118). Feeds queued
     * before the registration are not reported.
     *
     * @param activityListener the listener, {@code null} to remove it
     */
    public void setActivityListener(FeedIndexingActivityListener activityListener) {
        this.activityListener = activityListener == null ? FeedIndexingActivityListener.NONE : activityListener;
    }

    /**
     * Registers the listener told when the read of each feed URL starts and ends (GOU-4801).
     *
     * @param readListener the listener, {@code null} to remove it
     */
    public void setReadListener(FeedReadListener readListener) {
        this.readListener = readListener == null ? FeedReadListener.NONE : readListener;
    }

    /**
     * Registers the registry told the lines of each feed URL read (GOU-5704), none when the registry is off.
     *
     * @param lineRegistry the registry, {@code null} to remove it
     */
    public void setLineRegistry(FeedLineRegistry lineRegistry) {
        this.lineRegistry = lineRegistry == null ? FeedLineRegistry.NONE : lineRegistry;
    }

    /**
     * Opens the record of the lines of a feed URL read (GOU-5704). The registry never stops an import: a registry that
     * fails is no longer told the lines of the read.
     *
     * @return the record, {@code null} when nothing is recorded
     */
    FeedLineRegistry.FeedLineRead feedLineReadStarted(String feedKey, String datasourceConfigName, String datasourceName,
            long startedAt, Long passStartedAt, Long importedAt) {
        try {
            FeedLineRegistry.FeedLineRead read = lineRegistry.readStarted(feedKey, datasourceConfigName, datasourceName,
                    startedAt, passStartedAt, importedAt);
            return read == null ? null : new SafeLineRead(feedKey, read);
        } catch (RuntimeException e) {
            LOGGER.error("Feed line registry failed at the start of {}", feedKey, e);
            return null;
        }
    }

    /** Record of the lines of a read whose failures are logged once, never thrown to the worker. */
    private final class SafeLineRead implements FeedLineRegistry.FeedLineRead {

        private final String feedKey;

        private final FeedLineRegistry.FeedLineRead read;

        /** Set at the first failure: the next calls are skipped, the end is still told. */
        private boolean failed;

        private SafeLineRead(String feedKey, FeedLineRegistry.FeedLineRead read) {
            this.feedKey = feedKey;
            this.read = read;
        }

        /** A registry that failed skips nothing: the line is sent. */
        @Override
        public boolean skips(FeedLineFingerprint.Line line, Market market) {
            if (!failed) {
                try {
                    return read.skips(line, market);
                } catch (RuntimeException e) {
                    failed(e);
                }
            }
            return false;
        }

        @Override
        public void sending(DataFragment fragment, FeedLineFingerprint.Line line) {
            if (!failed) {
                try {
                    read.sending(fragment, line);
                } catch (RuntimeException e) {
                    failed(e);
                }
            }
        }

        @Override
        public void accepted(String gtin, FeedLineFingerprint.Line line) {
            if (!failed) {
                try {
                    read.accepted(gtin, line);
                } catch (RuntimeException e) {
                    failed(e);
                }
            }
        }

        @Override
        public void refused() {
            if (!failed) {
                try {
                    read.refused();
                } catch (RuntimeException e) {
                    failed(e);
                }
            }
        }

        @Override
        public void ended(FeedReadOutcome outcome, long fingerprintNanos) {
            // Like the read journal: a read ending once the api stops is INTERRUPTED. A failed record is cut
            FeedReadOutcome ending = stopping ? FeedReadOutcome.INTERRUPTED : outcome;
            try {
                read.ended(failed && ending == FeedReadOutcome.OK ? FeedReadOutcome.FAILED : ending, fingerprintNanos);
            } catch (RuntimeException e) {
                LOGGER.error("Feed line registry failed at the end of {}", feedKey, e);
            }
        }

        private void failed(RuntimeException e) {
            failed = true;
            read.abandoned();
            LOGGER.error("Feed line registry failed during {}: its next lines are not recorded", feedKey, e);
        }
    }

    /**
     * Tells the read listener that the read of a feed URL starts. The listener never stops an import.
     */
    void feedReadStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt, Long importedAt) {
        try {
            readListener.readStarted(feedKey, datasourceConfigName, startedAt, passStartedAt, importedAt);
        } catch (RuntimeException e) {
            LOGGER.error("Feed read listener failed at the start of {}", feedKey, e);
        }
    }

    /**
     * Tells the read listener that the read of a feed URL ended. The listener never stops an import. A read that
     * ends once the api stops is {@link FeedReadOutcome#INTERRUPTED}: its offers may not reach the index.
     */
    void feedReadEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
            FeedStockValues stockValues) {
        FeedReadOutcome ending = stopping ? FeedReadOutcome.INTERRUPTED : outcome;
        try {
            readListener.readEnded(feedKey, startedAt, ending, linesRead, offersIndexed, stockValues);
        } catch (RuntimeException e) {
            LOGGER.error("Feed read listener failed at the end of {}", feedKey, e);
        }
    }

    /**
     * Stock values of the last {@link FeedReadOutcome#OK} read of a feed, {@code null} when unknown (GOU-5306). The
     * listener never stops an import.
     */
    FeedStockValues lastOkStockValues(String feedKey) {
        try {
            return readListener.lastOkStockValues(feedKey);
        } catch (RuntimeException e) {
            LOGGER.error("Feed read listener failed to give the previous stock values of {}", feedKey, e);
            return null;
        }
    }

    /**
     * Whether a resumed pass had already read a feed URL before the stop of the api (GOU-5539). The listener never stops an
     * import: the URL is read when it fails.
     */
    boolean readBeforeResume(String feedKey, Long passStartedAt) {
        try {
            return readListener.readBeforeResume(feedKey, passStartedAt);
        } catch (RuntimeException e) {
            LOGGER.error("Feed read listener failed to tell whether {} was already read", feedKey, e);
            return false;
        }
    }

    /**
     * @return what a constant stock column does to the in-stock offers of its feed (GOU-5306)
     */
    FeedIndexingProperties.PresumedStock presumedStock() {
        return presumedStock;
    }

    /**
     * Queues a datasource outside a feed pass, see {@link #start(DataSourceProperties, String, Long)}.
     */
    public boolean start(final DataSourceProperties config, final String datasourceConfName) {
        return start(config, datasourceConfName, null);
    }

    /**
     * Queues a datasource for indexing, unless it is already queued or being read (GOU-4801): a pass that starts
     * before the previous one ends does not read it twice.
     *
     * @param config             the datasource
     * @param datasourceConfName its configuration name, used when the datasource has none
     * @param passStartedAt      start of the feed pass that queues it (epoch ms), given back to
     *                           {@link FeedReadListener#readStarted}; {@code null} outside a pass (GOU-4952)
     * @return true when queued, false when already queued or being read, when the api stops, or when interrupted
     */
    public boolean start(final DataSourceProperties config, final String datasourceConfName, final Long passStartedAt) {
        if (stopping) {
            LOGGER.info("Api shutdown: feed {} not queued", datasourceConfName);
            return false;
        }
        String name = configName(config, datasourceConfName);
        List<String> feedKeys = feedKeys(config, name);
        String queueKey = queueKey(name, feedKeys);
        if (!queuedOrRead.add(queueKey)) {
            LOGGER.info("Feed {} is already queued or being read, not queued again", datasourceConfName);
            return false;
        }
        FeedIndexingActivityListener listener = activityListener;
        notify(listener, true);
        try {
            queue.put(new QueuedFeed(config, listener, name, feedKeys, System.currentTimeMillis(), passStartedAt));
            return true;
        } catch (InterruptedException e) {
            queuedOrRead.remove(queueKey);
            notify(listener, false);
            Thread.currentThread().interrupt();
            LOGGER.error("Error while putting CSV feed indexing job in queue", e);
            return false;
        }
    }

    /**
     * Key of a datasource in the queue: its configuration name and the {@link FeedKeys} keys of its URLs. Several
     * datasources of a network can share a configuration name (one per feed of a merchant), their URLs tell them
     * apart.
     */
    static String queueKey(DataSourceProperties config, String datasourceConfName) {
        String name = configName(config, datasourceConfName);
        return queueKey(name, feedKeys(config, name));
    }

    private static String queueKey(String name, List<String> feedKeys) {
        return feedKeys.stream().collect(Collectors.joining("\n", String.valueOf(name) + "\n", ""));
    }

    private static String configName(DataSourceProperties config, String datasourceConfName) {
        return config.getDatasourceConfigName() != null ? config.getDatasourceConfigName() : datasourceConfName;
    }

    /**
     * {@link FeedKeys} keys of the URLs of a datasource, sorted, null and blank URLs left out.
     */
    private static List<String> feedKeys(DataSourceProperties config, String name) {
        Set<String> urls = config.getCsvDatasource() == null || config.getCsvDatasource().getDatasourceUrls() == null
                ? Set.of() : config.getCsvDatasource().getDatasourceUrls();
        return urls.stream().filter(StringUtils::isNotBlank).map(url -> FeedKeys.of(name, url)).sorted().toList();
    }

    /**
     * @return true once the api stops ({@link #contextClosed()}): workers leave their file and take no new feed
     */
    boolean isStopping() {
        return stopping;
    }

    /**
     * @return true while a feed is queued or being read
     */
    public boolean isBusy() {
        return !queuedOrRead.isEmpty();
    }

    /**
     * Takes the next queued feed, waiting for one.
     */
    QueuedFeed take() throws InterruptedException {
        return queue.take();
    }

    /**
     * Returns the feed {@link #take()} gives next, left in the queue, so that its file is downloaded ahead
     * (GOU-5247).
     *
     * @return {@code null} when the queue is empty, or with several workers: another one could take it
     */
    QueuedFeed nextQueuedFeed() {
        return workers > 1 ? null : queue.peek();
    }

    /**
     * Ends the import of a feed taken by {@link #take()}, whatever its outcome.
     */
    void ended(QueuedFeed feed) {
        queuedOrRead.remove(feed.queueKey());
        notify(feed.listener(), false);
    }

    private static void notify(FeedIndexingActivityListener listener, boolean queued) {
        // The listener never stops an import
        try {
            if (queued) {
                listener.feedQueued();
            } else {
                listener.feedEnded();
            }
        } catch (RuntimeException e) {
            LOGGER.error("Feed indexing activity listener failed", e);
        }
    }

    /**
     * @return true when no feed waits in the queue; the feeds being read are no longer in it
     */
    public boolean isQueueEmpty() {
        return queue.isEmpty();
    }

    /**
     * Returns the datasources waiting in the queue, by configuration name and {@link FeedKeys} keys, never by their
     * URLs, which can carry API keys (GOU-4819).
     *
     * @return the queued datasources, in queue order
     */
    public List<QueuedFeedSummary> queuedFeeds() {
        return queue.stream().map(feed -> new QueuedFeedSummary(feed.configName(), feed.feedKeys(), feed.queuedAt()))
                .toList();
    }

    public CsvSchema detectSchema(File file, Charset charset) throws IOException {
        LOGGER.info("Autodetecting CSV schema for file {} (charset {})", file.getAbsolutePath(), charset);
        CsvSchema schema = csvDialectDetector.detectSchema(file, charset);
        LOGGER.warn("Auto detected schema is quoteChar:{} separatorChar:{} escapeChar:none",
                schema.getQuoteChar() == -1 ? "none" : Character.toString((char) schema.getQuoteChar()),
                schema.getColumnSeparator() == -1 ? "none" : Character.toString((char) schema.getColumnSeparator()));
        return schema;
    }

    Logger createDatasourceLogger(final String datasourceConfigName, final DataSourceProperties datasourceConfig,
            final String logDir) {
        Level level = Level.toLevel(datasourceConfig.getDedicatedLogLevel(), Level.WARN);
        if (Level.toLevel(datasourceConfig.getDedicatedLogLevel(), Level.OFF).equals(Level.OFF)) {
            LOGGER.warn("Specific logging for {} is not or badly defined. Turned warn", datasourceConfigName);
            level = Level.toLevel(datasourceConfig.getDedicatedLogLevel(), Level.WARN);
        }
        return GenericFileLogger.initLogger(datasourceConfigName, level, logDir);
    }

    /**
     * Takes no new feed as soon as the api stops, well before {@link #destroy()}: the fragment queue then refuses the
     * fragments of the reads in progress, so none of these reads may end {@link FeedReadOutcome#OK} (GOU-5092). The
     * downloads stop as well: none is tried again while the queues are emptied (GOU-5870).
     */
    @EventListener(ContextClosedEvent.class)
    public void contextClosed() {
        stopping = true;
        feedWorkers.forEach(FeedIndexingWorker::stopDownloadsAtShutdown);
    }

    /**
     * Logs, in the main log and in the feed log, the imports cut by the api shutdown and the feeds left in the
     * queue: a stopped JVM never reaches the end of the import (GOU-3118). The read listener records the reads in
     * progress as {@link FeedReadOutcome#INTERRUPTED}, and so is any read ending afterwards; workers take no new feed
     * and the queued feeds are removed from the queue and ended (GOU-4801). A file being downloaded ahead is deleted and
     * its feed is not reported to the read listener (GOU-5247).
     */
    @PreDestroy
    public void destroy() {
        stopping = true;
        for (FeedIndexingWorker worker : feedWorkers) {
            worker.logImportInterruptedByShutdown();
            worker.stopDownloadsAtShutdown();
        }
        int queued = queue.size();
        if (queued > 0) {
            LOGGER.error("Api shutdown: {} queued feeds will not be imported before the next feed indexation", queued);
        }
        // No worker takes them any more: they end now, releasing the deployment marker (GOU-3118) and their queue key
        List<QueuedFeed> left = new ArrayList<>();
        queue.drainTo(left);
        left.forEach(this::ended);
    }

    /**
     * A queued feed, with the listener told when it was queued, its configuration name, the {@link FeedKeys} keys of
     * its URLs, the date it was queued (epoch ms) and the start of the pass that queued it, {@code null} outside a pass.
     */
    record QueuedFeed(DataSourceProperties datasource, FeedIndexingActivityListener listener, String configName,
            List<String> feedKeys, long queuedAt, Long passStartedAt) {

        /**
         * @return its key in the queue, see {@link FeedIndexingService#queueKey(DataSourceProperties, String)}
         */
        String queueKey() {
            return FeedIndexingService.queueKey(configName, feedKeys);
        }
    }

    public synchronized void incrementFeedNoUrls() {
        feedNoUrls.incrementAndGet();
    }

    /**
     * Records a feed that could not be parsed, reported in the {@code invalid_csv_files} health detail.
     *
     * @param feedLabel loggable label of the feed, never its URL: feed URLs can carry API keys
     */
    public synchronized void brokenCsv(String feedLabel) {
        brokenCsvFiles.add(feedLabel);
    }

    @Override
    public Health health() {
        return Health.up()
                .withDetail("feed_without_urls", feedNoUrls.get())
                .withDetail("invalid_csv_files", StringUtils.join(brokenCsvFiles, "\n"))
                .build();
    }
}
