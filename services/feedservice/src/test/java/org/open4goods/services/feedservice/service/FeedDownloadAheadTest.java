package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.zip.GZIPOutputStream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.DownloadCancellation;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.LoggerFactory;

import com.sun.net.httpserver.HttpServer;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.classic.spi.ThrowableProxyUtil;
import ch.qos.logback.core.AppenderBase;

/**
 * Tests the download of the next feed file while the current one is processed (GOU-5247), with the real queue, worker
 * and downloader on a local HTTP server.
 */
class FeedDownloadAheadTest {

    private static final String SECRET = "secret-key";
    private static final Duration TIMEOUT = Duration.ofSeconds(10);
    /** Time left to an unexpected request to come. */
    private static final long QUIET_MS = 300;
    private static final long RESUMED_PASS = 1_000L;

    /** The log file of a datasource stays open under its name in the JVM: each test uses names of its own. */
    private static final AtomicInteger TESTS = new AtomicInteger();

    private final String suffix = "-ahead-" + TESTS.incrementAndGet();

    @TempDir
    Path tempDir;

    private HttpServer server;
    private ExecutorService serverThreads;

    /** Paths requested, in order. */
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final Map<String, byte[]> bodies = new ConcurrentHashMap<>();
    /** Answers HTTP 503 left to give before the file. */
    private final Map<String, AtomicInteger> unavailable = new ConcurrentHashMap<>();
    /** Date of the first request of each path. */
    private final Map<String, Long> firstRequests = new ConcurrentHashMap<>();

    /** Holds the answer of the first file until every feed is queued. */
    private final CountDownLatch queued = new CountDownLatch(1);
    /** Holds the end of the file {@code /stalled.csv}, whose first bytes are sent. */
    private final CountDownLatch stalledReleased = new CountDownLatch(1);

    /** The first offer is being processed, until released. */
    private final CountDownLatch processing = new CountDownLatch(1);
    private final CountDownLatch processingReleased = new CountDownLatch(1);
    private final List<String> offers = new CopyOnWriteArrayList<>();

    private final List<Read> reads = new CopyOnWriteArrayList<>();
    private final Map<String, Long> starts = new ConcurrentHashMap<>();
    /** Feeds a resumed pass had read before the stop of the api. */
    private final Set<String> readBeforeResume = ConcurrentHashMap.newKeySet();
    private final List<String> logs = new CopyOnWriteArrayList<>();
    private AppenderBase<ILoggingEvent> appender;
    private FeedIndexingService service;

    private record Read(String feedKey, FeedReadOutcome outcome, long offers) {
    }

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            String name = exchange.getRequestURI().getPath().substring(1);
            requests.add(name);
            firstRequests.putIfAbsent(name, System.currentTimeMillis());
            await(queued);
            if (unavailable.containsKey(name) && unavailable.get(name).getAndDecrement() > 0) {
                exchange.sendResponseHeaders(503, -1);
                exchange.close();
                return;
            }
            byte[] body = bodies.get(name);
            if (body == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
                if (name.startsWith("stalled")) {
                    out.flush();
                    await(stalledReleased);
                    out.write(body);
                }
            }
        });
        server.start();
        for (String name : List.of("a", "b", "c", "stalled")) {
            bodies.put(name + ".csv", csv(name));
        }
        appender = new AppenderBase<>() {
            @Override
            protected void append(ILoggingEvent event) {
                logs.add(event.getFormattedMessage() + ThrowableProxyUtil.asString(event.getThrowableProxy()));
            }
        };
        appender.start();
        ((Logger) LoggerFactory.getLogger("org.open4goods")).addAppender(appender);
    }

    @AfterEach
    void tearDown() {
        queued.countDown();
        stalledReleased.countDown();
        processingReleased.countDown();
        if (service != null) {
            service.destroy();
        }
        ((Logger) LoggerFactory.getLogger("org.open4goods")).detachAppender(appender);
        server.stop(0);
        serverThreads.shutdownNow();
    }

    /** Between the URLs of one datasource, and between datasources: networks give one datasource per feed. */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void theNextFileIsDownloadedWhileTheCurrentOneIsProcessedOneFileAhead(boolean oneDatasource) throws Exception {
        start(true);
        if (oneDatasource) {
            queue(datasource("shop", url("a.csv"), url("b.csv"), url("c.csv")));
        } else {
            queue(datasource("a", url("a.csv")), datasource("b", url("b.csv")), datasource("c", url("c.csv")));
        }

        assertThat(processing.await(10, TimeUnit.SECONDS)).isTrue();
        waitFor(() -> workFiles().size() == 2 && workFiles().stream().allMatch(file -> file.length() == csv("a").length));
        long downloadedAhead = System.currentTimeMillis();
        Thread.sleep(QUIET_MS);
        // File 2 is there, file 3 is not asked for, and nothing of file 2 is processed nor reported
        assertThat(requests).containsExactly("a.csv", "b.csv");
        assertThat(workFiles()).hasSize(2);
        assertThat(offers).isEmpty();
        assertThat(starts).hasSize(1);

        processingReleased.countDown();
        waitFor(() -> reads.size() == 3);
        waitFor(() -> workFiles().isEmpty());
        assertThat(requests).containsExactly("a.csv", "b.csv", "c.csv");
        assertThat(offers).containsExactly("a1", "a2", "b1", "b2", "c1", "c2");
        assertThat(reads).extracting(Read::feedKey).containsExactlyElementsOf(oneDatasource
                ? List.of(key("shop", "a.csv"), key("shop", "b.csv"), key("shop", "c.csv"))
                : List.of(key("a", "a.csv"), key("b", "b.csv"), key("c", "c.csv")));
        assertThat(reads).extracting(Read::outcome).containsOnly(FeedReadOutcome.OK);
        // The read is dated from the download, not from the processing
        assertThat(starts.get(reads.get(1).feedKey())).isLessThanOrEqualTo(downloadedAhead);
        assertThat(feedLogs()).contains("ahead=false").contains("ahead=true").containsPattern(
                "Feed timings: download=\\d+ms wait=\\d+ms processing=\\d+ms ahead=true - http://127.0.0.1:\\d+/<redacted> #\\w+");
        assertNoSecretLogged();
    }

    @Test
    void offByDefaultTheNextFileWaitsForTheEndOfTheCurrentOne() throws Exception {
        assertThat(new FeedIndexingProperties().isDownloadAhead()).isFalse();
        start(false);
        queue(datasource("shop", url("a.csv"), url("b.csv")), datasource("c", url("c.csv")));

        assertThat(processing.await(10, TimeUnit.SECONDS)).isTrue();
        Thread.sleep(QUIET_MS);
        assertThat(requests).containsExactly("a.csv");

        processingReleased.countDown();
        waitFor(() -> reads.size() == 3);
        assertThat(offers).containsExactly("a1", "a2", "b1", "b2", "c1", "c2");
        waitFor(() -> workFiles().isEmpty());
    }

    @Test
    void aFailedDownloadAheadFailsItsFeedOnly() throws Exception {
        processingReleased.countDown();
        start(true);
        queue(datasource("a", url("a.csv")), datasource("missing", url("missing.csv")), datasource("c", url("c.csv")));

        waitFor(() -> reads.size() == 3);
        assertThat(reads).containsExactly(new Read(key("a", "a.csv"), FeedReadOutcome.OK, 2),
                new Read(key("missing", "missing.csv"), FeedReadOutcome.FAILED, 0),
                new Read(key("c", "c.csv"), FeedReadOutcome.OK, 2));
        // Not asked twice
        assertThat(requests).containsExactly("a.csv", "missing.csv", "c.csv");
        assertThat(feedLogs()).contains("Exception while downloading feed");
        waitFor(() -> workFiles().isEmpty());
        assertNoSecretLogged();
    }

    /** GOU-5870: downloaded ahead or not, a feed whose server was unavailable is read, at the date of its first attempt. */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void aPassingFailureIsTriedAgainAtTheDateOfTheFirstAttempt(boolean downloadAhead) throws Exception {
        unavailable.put("b.csv", new AtomicInteger(2));
        processingReleased.countDown();
        start(downloadAhead, downloader(Duration.ofMillis(200)));
        queue(datasource("a", url("a.csv")), datasource("b", url("b.csv")));

        waitFor(() -> reads.size() == 2);
        assertThat(reads).extracting(Read::outcome).containsOnly(FeedReadOutcome.OK);
        assertThat(requests).containsExactly("a.csv", "b.csv", "b.csv", "b.csv");
        assertThat(starts.get(key("b", "b.csv"))).isLessThanOrEqualTo(firstRequests.get("b.csv"));
        assertThat(logs).filteredOn(line -> line.contains(" of 3 in 200 ms"))
                .hasSize(2).allMatch(line -> line.contains(FeedIndexingWorker.loggableFeedUrl(url("b.csv"))));
        waitFor(() -> workFiles().isEmpty());
        assertNoSecretLogged();
    }

    /** GOU-5870: the end of the context ends the pause before the next attempt, well before the beans are destroyed. */
    @ParameterizedTest
    @ValueSource(booleans = { true, false })
    void theShutdownEndsThePauseBeforeTheNextAttempt(boolean downloadAhead) throws Exception {
        unavailable.put("b.csv", new AtomicInteger(3));
        processingReleased.countDown();
        start(downloadAhead, downloader(Duration.ofHours(1)));
        queue(datasource("shop", url("a.csv"), url("b.csv"), url("c.csv")));
        waitFor(() -> starts.containsKey(key("shop", "b.csv"))
                && logs.stream().anyMatch(line -> line.contains("attempt 2 of 3")));

        service.contextClosed();

        waitFor(() -> reads.size() == 2 && noThreadLeft());
        service.destroy();
        assertThat(reads).containsExactly(new Read(key("shop", "a.csv"), FeedReadOutcome.OK, 2),
                new Read(key("shop", "b.csv"), FeedReadOutcome.INTERRUPTED, 0));
        assertThat(requests).containsExactly("a.csv", "b.csv");
        assertThat(workFiles()).isEmpty();
        assertThat(logs).filteredOn(line -> line.startsWith("Feed import interrupted by the api shutdown")).isNotEmpty();
        assertThat(feedLogs()).doesNotContain("Exception while downloading feed");
        assertNoSecretLogged();
    }

    /** An Error (out of memory...) once the file is written: the file is deleted, and only its feed fails. */
    @Test
    void anErrorOfTheDownloadThreadLeavesNoFile() throws Exception {
        List<File> written = new CopyOnWriteArrayList<>();
        processingReleased.countDown();
        start(true, new RemoteFileCachingService(tempDir.resolve("cache").toString(), new RemoteFileCachingProperties(),
                tempDir.resolve("feeds").toFile()) {
            @Override
            public File downloadToTmpFile(String url, String safeName, DownloadCancellation cancellation)
                    throws IOException {
                File file = super.downloadToTmpFile(url, safeName, cancellation);
                if (url.contains("/b.csv")) {
                    assertThat(file).isNotEmpty();
                    written.add(file);
                    throw new OutOfMemoryError("test");
                }
                return file;
            }
        });
        queue(datasource("a", url("a.csv")), datasource("b", url("b.csv")), datasource("c", url("c.csv")));

        waitFor(() -> reads.size() == 3);
        assertThat(reads).extracting(Read::outcome).containsExactly(FeedReadOutcome.OK, FeedReadOutcome.FAILED,
                FeedReadOutcome.OK);
        assertThat(written).hasSize(1);
        assertThat(written.getFirst()).doesNotExist();
        waitFor(() -> workFiles().isEmpty());
        assertNoSecretLogged();
    }

    /** Gzip files are decompressed ahead; one that is not gzip is a broken feed, as without the download ahead. */
    @Test
    void gzipFilesAreDecompressedAheadAndABrokenOneFailsItsFeedOnly() throws Exception {
        bodies.put("b.gz", gzip(csv("b")));
        bodies.put("broken.gz", csv("broken"));
        DataSourceProperties gzip = datasource("gzip", url("b.gz"));
        gzip.getCsvDatasource().setGzip(true);
        DataSourceProperties broken = datasource("broken", url("broken.gz"));
        broken.getCsvDatasource().setGzip(true);
        processingReleased.countDown();
        start(true);
        queue(datasource("a", url("a.csv")), gzip, broken, datasource("c", url("c.csv")));

        waitFor(() -> reads.size() == 4);
        assertThat(reads).extracting(Read::outcome).containsExactly(FeedReadOutcome.OK, FeedReadOutcome.OK,
                FeedReadOutcome.FAILED, FeedReadOutcome.OK);
        assertThat(offers).containsExactly("a1", "a2", "b1", "b2", "c1", "c2");
        assertThat(service.health().getDetails().get("invalid_csv_files").toString())
                .isEqualTo(FeedIndexingWorker.loggableFeedUrl(url("broken.gz")));
        waitFor(() -> workFiles().isEmpty());
    }

    /** Zip files share one extraction folder: the next one is not extracted next to the file being processed. */
    @Test
    void zipFilesAreExtractedInTheirTurn() throws Exception {
        bodies.put("a.zip", zip(csv("a")));
        bodies.put("b.zip", zip(csv("b")));
        DataSourceProperties zips = datasource("zips", url("a.zip"), url("b.zip"));
        zips.getCsvDatasource().setZiped(true);
        start(true);
        queue(zips);

        assertThat(processing.await(10, TimeUnit.SECONDS)).isTrue();
        waitFor(() -> requests.size() == 2 && workFiles().size() == 1);
        processingReleased.countDown();
        waitFor(() -> reads.size() == 2);
        assertThat(reads).extracting(Read::outcome).containsOnly(FeedReadOutcome.OK);
        assertThat(offers).containsExactly("a1", "a2", "b1", "b2");
    }

    @Test
    void theShutdownStopsTheDownloadAheadAndDoesNotReportItsFeed() throws Exception {
        start(true);
        queue(datasource("a", url("a.csv")), datasource("stalled", url("stalled.csv")), datasource("c", url("c.csv")));
        assertThat(processing.await(10, TimeUnit.SECONDS)).isTrue();
        // The first bytes of the next file are written, the server says nothing more
        waitFor(() -> workFiles().size() == 2 && workFiles().stream().allMatch(file -> file.length() > 0));

        long stop = System.nanoTime();
        service.destroy();

        // Without waiting for the silent server; only the file being processed remains, deleted by the worker
        assertThat(Duration.ofNanos(System.nanoTime() - stop)).isLessThan(Duration.ofSeconds(5));
        assertThat(workFiles()).hasSize(1);
        assertThat(reads).containsExactly(new Read(key("a", "a.csv"), FeedReadOutcome.INTERRUPTED, 0));

        stalledReleased.countDown();
        processingReleased.countDown();
        waitFor(() -> workFiles().isEmpty() && noThreadLeft());
        assertThat(workFiles()).isEmpty();
        assertThat(requests).containsExactly("a.csv", "stalled.csv");
        assertThat(starts).containsOnlyKeys(key("a", "a.csv"));
        assertThat(reads).hasSize(1);
        assertNoSecretLogged();
    }

    /** The worker has nothing left to process and waits for the file downloaded ahead when the api stops. */
    @Test
    void theShutdownInterruptsTheReadThatWaitsForItsDownload() throws Exception {
        processingReleased.countDown();
        start(true);
        queue(datasource("shop", url("a.csv"), url("stalled.csv"), url("c.csv")));
        waitFor(() -> starts.containsKey(key("shop", "stalled.csv")) && workFiles().stream().anyMatch(f -> f.length() > 0));

        service.destroy();

        assertThat(workFiles()).isEmpty();
        stalledReleased.countDown();
        waitFor(this::noThreadLeft);
        assertThat(workFiles()).isEmpty();
        assertThat(reads).containsExactly(new Read(key("shop", "a.csv"), FeedReadOutcome.OK, 2),
                new Read(key("shop", "stalled.csv"), FeedReadOutcome.INTERRUPTED, 0));
        assertThat(starts).doesNotContainKey(key("shop", "c.csv"));
    }

    /** The feed downloaded ahead is not the one read next: its file is deleted and it is not reported. */
    @Test
    void aFileDownloadedAheadForAnotherFeedIsDeleted() throws Exception {
        queued.countDown();
        processingReleased.countDown();
        DataSourceProperties next = datasource("b", url("b.csv"));
        FeedIndexingService queue = mock(FeedIndexingService.class);
        when(queue.createDatasourceLogger(anyString(), any(), anyString())).thenReturn(LoggerFactory.getLogger("ahead-test"));
        when(queue.detectSchema(any(), any())).thenAnswer(call -> new CsvDialectDetector().detectSchema(call.getArgument(0),
                call.getArgument(1)));
        when(queue.nextQueuedFeed()).thenReturn(new FeedIndexingService.QueuedFeed(next, FeedIndexingActivityListener.NONE,
                next.getDatasourceConfigName(), List.of(key("b", "b.csv")), 0, null), (FeedIndexingService.QueuedFeed) null);
        FeedIndexingWorker worker = new FeedIndexingWorker(queue, new DataFragmentCompletionService(),
                (fragment, name) -> offers.add(name.replace(suffix, "")), 10, tempDir.resolve("logs").toString(), downloader(), true);

        worker.fetch(datasource("a", url("a.csv")));
        waitFor(() -> workFiles().size() == 1 && workFiles().get(0).length() > 0);
        worker.fetch(datasource("c", url("c.csv")));

        assertThat(offers).containsExactly("a", "a", "c", "c");
        waitFor(() -> workFiles().isEmpty());
    }

    /**
     * GOU-5539: a datasource cut between its URLs. The URLs read before the stop are neither read nor downloaded, whether
     * it is the current datasource or the next one; outside the resumed pass, every URL is.
     */
    @Test
    void theUrlsAResumedPassHadReadAreNotDownloadedAgain() throws Exception {
        processingReleased.countDown();
        start(true);
        readBeforeResume.addAll(List.of(key("first", "a.csv"), key("second", "a.csv"), key("other", "a.csv")));
        service.start(datasource("first", url("a.csv"), url("b.csv")), "first", RESUMED_PASS);
        service.start(datasource("second", url("a.csv"), url("c.csv")), "second", RESUMED_PASS);
        service.start(datasource("other", url("a.csv")), "other", RESUMED_PASS + 1);
        queued.countDown();

        waitFor(() -> reads.size() == 3 && !service.isBusy());
        assertThat(requests).containsExactly("b.csv", "c.csv", "a.csv");
        assertThat(reads).extracting(Read::feedKey)
                .containsExactly(key("first", "b.csv"), key("second", "c.csv"), key("other", "a.csv"));
    }

    /** With several workers, another one could take the queued feed. */
    @Test
    void onlyASingleWorkerLooksAtTheQueue() {
        FeedIndexingProperties properties = new FeedIndexingProperties();
        DataSourceProperties next = datasource("a", url("a.csv"));
        FeedIndexingService single = new FeedIndexingService(properties, new DataFragmentCompletionService(),
                (fragment, name) -> { }, downloader(), tempDir.resolve("logs").toString(), 0);
        assertThat(single.nextQueuedFeed()).isNull();
        single.start(next, "a");
        assertThat(single.nextQueuedFeed().datasource()).isSameAs(next);
        assertThat(single.queuedFeeds()).hasSize(1);

        properties.setWorkerPauseDurationMs(60_000);
        properties.setDownloadAhead(true);
        FeedIndexingService several = new FeedIndexingService(properties, new DataFragmentCompletionService(),
                (fragment, name) -> { }, downloader(), tempDir.resolve("logs").toString(), 2);
        try {
            several.start(next, "a");
            assertThat(several.nextQueuedFeed()).isNull();
        } finally {
            several.destroy();
        }
    }

    private void start(boolean downloadAhead) {
        start(downloadAhead, downloader());
    }

    private void start(boolean downloadAhead, RemoteFileCachingService downloader) {
        FeedIndexingProperties properties = new FeedIndexingProperties();
        properties.setWorkerPauseDurationMs(10);
        properties.setDownloadAhead(downloadAhead);
        service = new FeedIndexingService(properties, new DataFragmentCompletionService(), (fragment, name) -> {
            processing.countDown();
            await(processingReleased);
            offers.add(fragment.getNames().iterator().next());
        }, downloader, tempDir.resolve("logs").toString());
        service.setReadListener(new FeedReadListener() {
            @Override
            public void readStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt,
                    Long importedAt) {
                starts.put(feedKey, startedAt);
            }

            @Override
            public void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead,
                    long offersIndexed, FeedStockValues stockValues) {
                assertThat(startedAt).isEqualTo(starts.get(feedKey));
                reads.add(new Read(feedKey, outcome, offersIndexed));
            }

            @Override
            public boolean readBeforeResume(String feedKey, Long passStartedAt) {
                return Long.valueOf(RESUMED_PASS).equals(passStartedAt) && readBeforeResume.contains(feedKey);
            }
        });
    }

    /** Queues the feeds, then lets the server answer: the first file is ready once all of them are queued. */
    private void queue(DataSourceProperties... datasources) {
        for (DataSourceProperties datasource : datasources) {
            assertThat(service.start(datasource, datasource.getDatasourceConfigName())).isTrue();
        }
        queued.countDown();
    }

    private RemoteFileCachingService downloader() {
        return downloader(Duration.ofMillis(10));
    }

    private RemoteFileCachingService downloader(Duration retryPause) {
        RemoteFileCachingProperties properties = new RemoteFileCachingProperties();
        properties.setFirstRetryPause(retryPause);
        properties.setNextRetryPause(retryPause);
        return new RemoteFileCachingService(tempDir.resolve("cache").toString(), properties,
                tempDir.resolve("feeds").toFile());
    }

    private DataSourceProperties datasource(String name, String... urls) {
        DataSourceProperties ds = new DataSourceProperties();
        ds.setName(name + suffix);
        ds.setDatasourceConfigName(name + suffix);
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.setDatasourceUrls(new LinkedHashSet<>(List.of(urls)));
        ds.setCsvDatasource(csv);
        return ds;
    }

    private String url(String file) {
        return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + file + "?key=" + SECRET;
    }

    private String key(String name, String file) {
        return FeedKeys.of(name + suffix, url(file));
    }

    private static byte[] csv(String name) {
        return ("name;price;productURL\n" + name + "1;10;https://shop.example/1\n" + name + "2;11;https://shop.example/2\n")
                .getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] gzip(byte[] content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(content);
        }
        return bytes.toByteArray();
    }

    private static byte[] zip(byte[] content) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ZipOutputStream out = new ZipOutputStream(bytes)) {
            out.putNextEntry(new ZipEntry("feed-" + content.length + ".csv"));
            out.write(content);
        }
        return bytes.toByteArray();
    }

    private List<File> workFiles() {
        File[] files = tempDir.resolve("feeds").toFile().listFiles(File::isFile);
        return files == null ? List.of() : List.of(files);
    }

    private String feedLogs() throws IOException {
        List<String> content = new ArrayList<>();
        try (var files = Files.walk(tempDir.resolve("logs"))) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                content.add(Files.readString(file));
            }
        }
        return String.join("\n", content);
    }

    private void assertNoSecretLogged() throws IOException {
        assertThat(logs).isNotEmpty().noneMatch(line -> line.contains(SECRET));
        assertThat(feedLogs()).isNotEmpty().doesNotContain(SECRET);
    }

    private boolean noThreadLeft() {
        return Thread.getAllStackTraces().keySet().stream()
                .noneMatch(thread -> thread.getName().equals("feed-download-ahead"));
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(20, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static void waitFor(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + TIMEOUT.toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) {
            Thread.sleep(10);
        }
        assertThat(condition.getAsBoolean()).isTrue();
    }
}
