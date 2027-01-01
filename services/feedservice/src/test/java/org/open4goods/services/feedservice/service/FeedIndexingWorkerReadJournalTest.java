package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.CALLS_REAL_METHODS;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.mockStatic;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.IntFunction;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.mockito.ArgumentCaptor;
import org.mockito.MockedStatic;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.model.product.InStock;
import org.open4goods.services.feedservice.config.FeedIndexingProperties.PresumedStock;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.LoggerFactory;

import com.sun.net.httpserver.HttpServer;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import tools.jackson.dataformat.csv.CsvSchema;

/**
 * Ensures {@link FeedIndexingWorker} reports the start and the outcome of each feed URL read to the feed read journal
 * (GOU-4801), by its {@link FeedKeys} key.
 */
class FeedIndexingWorkerReadJournalTest {

    private static final String SECRET = "secret-key";

    /** Summary of an earlier read where every line says in stock. */
    private static final FeedStockValues CONSTANT = new FeedStockValues(1_000, 1, 1);

    @TempDir
    Path tempDir;

    private HttpServer server;

    private FeedIndexingService csvService;

    private final AtomicInteger stockFeeds = new AtomicInteger();

    /** Download of {@code /slow/} requested. */
    private final CountDownLatch slowRequested = new CountDownLatch(1);

    /** Lets the download of {@code /slow/} answer. */
    private final CountDownLatch slowReleased = new CountDownLatch(1);

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            exchange.sendResponseHeaders(404, -1);
            exchange.close();
        });
        server.createContext("/ok/", exchange -> answer(exchange, "name;price;productURL\n"
                + "a;10;https://shop.example/a\n"
                + "b;11;https://shop.example/b\n"));
        // Two offers with a GTIN, one refused, one without GTIN (GOU-5704)
        server.createContext("/gtin/", exchange -> answer(exchange, "name;price;productURL;ean;condition\n"
                + "a;10;https://shop.example/a;3760313249233;new\n"
                + "b;11;https://shop.example/b;3701741507403;ZORGLUB\n"
                + "c;12;https://shop.example/c;3701741507403;new\n"
                + "d;13;https://shop.example/d;;new\n"));
        server.createContext("/header/", exchange -> answer(exchange, "name;price;productURL\n"));
        // An opening quote never closed: the CSV reader stops at it, the next lines are lost
        server.createContext("/unclosed/", exchange -> answer(exchange, "name;price;productURL\n"
                + "a;10;https://shop.example/a\n"
                + "b;11;https://shop.example/b\n"
                + "\"c;12;https://shop.example/c\n"
                + "d;13;https://shop.example/d\n"
                + "e;14;https://shop.example/e\n"));
        // Lines, but no offer (here unknown conditions; an error page served with HTTP 200 alike)
        server.createContext("/no-offer/", exchange -> answer(exchange, "name;price;productURL;condition\n"
                + "a;10;https://shop.example/a;ZORGLUB\n"
                + "b;11;https://shop.example/b;ZORGLUB\n"));
        server.createContext("/slow/", exchange -> {
            slowRequested.countDown();
            try {
                slowReleased.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            answer(exchange, "name;price;productURL\na;10;https://shop.example/a\n");
        });
        server.start();

        csvService = mock(FeedIndexingService.class);
        when(csvService.createDatasourceLogger(anyString(), any(), anyString()))
                .thenReturn(LoggerFactory.getLogger("feed-read-journal-test"));
        when(csvService.detectSchema(any(File.class), any(Charset.class)))
                .thenReturn(CsvSchema.emptySchema().withHeader().withColumnSeparator(';'));
    }

    @AfterEach
    void tearDown() {
        slowReleased.countDown();
        server.stop(0);
    }

    @Test
    void aFeedReadToItsEndIsOkWithItsCounts() {
        String url = baseUrl() + "/ok/" + SECRET + "/feed.csv";

        newWorker().fetch(datasource(url));

        String key = FeedKeys.of("shop.yml", url);
        assertThat(key).doesNotContain(SECRET);
        ArgumentCaptor<Long> started = ArgumentCaptor.forClass(Long.class);
        verify(csvService).feedReadStarted(eq(key), eq("shop.yml"), started.capture(), isNull(), isNull());
        verify(csvService).feedReadEnded(key, started.getValue(), FeedReadOutcome.OK, 2, 2,
                new FeedStockValues(0, 0, 0));
    }

    /** GOU-5438: the fragments of a feed read outside a pass carry the start of the read, those of a pass nothing. */
    @Test
    void theFragmentsOfAFeedReadOutsideAPassCarryTheStartOfTheRead() {
        DataSourceProperties datasource = datasource(baseUrl() + "/ok/feed.csv");
        List<DataFragment> offers = new ArrayList<>();
        FeedIndexingWorker worker = newWorker((fragment, name) -> offers.add(fragment));

        worker.fetch(datasource);
        worker.fetch(datasource, 100L);

        ArgumentCaptor<Long> started = ArgumentCaptor.forClass(Long.class);
        verify(csvService, times(2)).feedReadStarted(anyString(), anyString(), started.capture(), any(), any());
        Long byHand = started.getAllValues().getFirst();
        assertThat(offers).extracting(DataFragment::getOffPassReadStartedAt).containsExactly(byHand, byHand, null, null);
    }

    /** GOU-5190: the import date of the feed goes with the read and with its offers. */
    @Test
    void theImportDateOfTheFeedGoesWithTheReadAndItsOffers() {
        long importedAt = 1_766_000_000_000L;
        String url = baseUrl() + "/ok/feed.csv";
        DataSourceProperties datasource = datasource(url);
        datasource.setImportedAt(importedAt);
        List<DataFragment> offers = new ArrayList<>();

        newWorker((fragment, name) -> offers.add(fragment)).fetch(datasource);

        verify(csvService).feedReadStarted(eq(FeedKeys.of("shop.yml", url)), eq("shop.yml"), anyLong(), isNull(),
                eq(importedAt));
        assertThat(offers).extracting(DataFragment::getImportedAt).containsExactly(importedAt, importedAt);
    }

    @Test
    void aDownloadFailureIsFailed() {
        String url = baseUrl() + "/missing/" + SECRET + "/feed.csv";

        newWorker().fetch(datasource(url));

        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.FAILED), eq(0L),
                eq(0L), any());
    }

    @Test
    void aFileWithoutAnyLineIsFailed() {
        String url = baseUrl() + "/header/feed.csv";

        newWorker().fetch(datasource(url));

        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.FAILED), eq(0L),
                eq(0L), any());
    }

    /**
     * The CSV reader stops at an unclosed quote in the middle of the file: the read is FAILED, not OK with the lines
     * read before.
     */
    @Test
    void aReadCutByAnUnclosedQuoteIsFailed() {
        String url = baseUrl() + "/unclosed/feed.csv";

        newWorker().fetch(datasource(url));

        ArgumentCaptor<Long> lines = ArgumentCaptor.forClass(Long.class);
        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.FAILED),
                lines.capture(), eq(2L), any());
        assertThat(lines.getValue()).isEqualTo(2L);
    }

    /**
     * A file read to its end without any offer gives no picture of the feed: FAILED, so that it never lowers the
     * median of the OK reads (GOU-4803).
     */
    @Test
    void aReadWithoutAnyOfferIsFailed() {
        String url = baseUrl() + "/no-offer/feed.csv";

        newWorker().fetch(datasource(url));

        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.FAILED), eq(2L),
                eq(0L), any());
    }

    @Test
    void aReadStoppedByAnExceptionIsFailed() throws IOException {
        String url = baseUrl() + "/ok/feed.csv";
        when(csvService.detectSchema(any(File.class), any(Charset.class))).thenThrow(new IOException("unreadable"));

        newWorker().fetch(datasource(url));

        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.FAILED), eq(0L),
                eq(0L), any());
    }

    @Test
    void eachUrlOfADatasourceIsReportedUnderItsOwnKey() {
        String ok = baseUrl() + "/ok/feed.csv";
        String header = baseUrl() + "/header/feed.csv";
        DataSourceProperties ds = datasource(ok);
        ds.getCsvDatasource().setDatasourceUrls(new LinkedHashSet<>(List.of(ok, header)));

        newWorker().fetch(ds);

        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", ok)), anyLong(), eq(FeedReadOutcome.OK), eq(2L), eq(2L), any());
        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", header)), anyLong(), eq(FeedReadOutcome.FAILED), eq(0L),
                eq(0L), any());
    }

    /**
     * The api shutdown reports the read in progress as INTERRUPTED; its own end, reached afterwards, is not reported:
     * a read ends once.
     */
    @Test
    void aReadCutByTheShutdownIsInterruptedOnce() throws Exception {
        String url = baseUrl() + "/slow/" + SECRET + "/feed.csv";
        String key = FeedKeys.of("shop.yml", url);
        FeedIndexingWorker worker = newWorker();
        worker.logImportInterruptedByShutdown();
        verify(csvService, times(0)).feedReadEnded(anyString(), anyLong(), any(), anyLong(), anyLong(), any());

        Thread fetch = new Thread(() -> worker.fetch(datasource(url)));
        fetch.start();
        assertThat(slowRequested.await(10, TimeUnit.SECONDS)).isTrue();

        worker.logImportInterruptedByShutdown();

        ArgumentCaptor<Long> started = ArgumentCaptor.forClass(Long.class);
        verify(csvService).feedReadStarted(eq(key), eq("shop.yml"), started.capture(), isNull(), isNull());
        verify(csvService).feedReadEnded(key, started.getValue(), FeedReadOutcome.INTERRUPTED, 0, 0, null);

        slowReleased.countDown();
        fetch.join(10_000);
        assertThat(fetch.isAlive()).isFalse();
        verify(csvService, times(1)).feedReadEnded(anyString(), anyLong(), any(), anyLong(), anyLong(), any());
    }

    /**
     * The api shutdown in the middle of a file reports the lines read and the offers indexed so far, read from
     * another thread than the worker's.
     */
    @Test
    void aReadCutInTheMiddleOfTheFileIsInterruptedWithItsCounts() throws Exception {
        String url = baseUrl() + "/ok/feed.csv";
        CountDownLatch secondOffer = new CountDownLatch(1);
        CountDownLatch released = new CountDownLatch(1);
        AtomicInteger offers = new AtomicInteger();
        FeedIndexingWorker worker = newWorker((fragment, datasource) -> {
            if (offers.incrementAndGet() == 2) {
                secondOffer.countDown();
                try {
                    released.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                }
            }
        });
        Thread fetch = new Thread(() -> worker.fetch(datasource(url)));
        fetch.start();
        try {
            assertThat(secondOffer.await(10, TimeUnit.SECONDS)).isTrue();

            worker.logImportInterruptedByShutdown();

            verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.INTERRUPTED),
                    eq(2L), eq(1L), any());
        } finally {
            released.countDown();
            fetch.join(10_000);
        }
    }

    /**
     * GOU-5092: once the api stops, the worker leaves the file, whose next offers would be refused, and says so once.
     * Neither the "Done" line of a complete import nor the next URL of the datasource follows.
     */
    @Test
    void aReadLeavesItsFileOnceTheApiStops() {
        String url = baseUrl() + "/ok/feed.csv";
        DataSourceProperties ds = datasource(url);
        ds.getCsvDatasource().setDatasourceUrls(new LinkedHashSet<>(List.of(url, baseUrl() + "/ok/next.csv")));
        AtomicInteger offers = new AtomicInteger();
        when(csvService.isStopping()).thenAnswer(call -> offers.get() > 0);
        FeedIndexingWorker worker = newWorker((fragment, datasource) -> offers.incrementAndGet());
        List<Logger> loggers = List.of((Logger) LoggerFactory.getLogger(FeedIndexingWorker.class),
                (Logger) LoggerFactory.getLogger("feed-read-journal-test"));
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        loggers.forEach(logger -> logger.addAppender(appender));
        try {
            worker.fetch(ds);
            // The shutdown, reached afterwards, finds nothing left to report
            worker.logImportInterruptedByShutdown();
        } finally {
            loggers.forEach(logger -> logger.detachAppender(appender));
        }

        assertThat(offers).hasValue(1);
        verify(csvService, times(1)).feedReadStarted(anyString(), anyString(), anyLong(), any(), any());
        verify(csvService, times(1)).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(),
                eq(FeedReadOutcome.INTERRUPTED), eq(1L), eq(1L), any());
        verify(csvService, times(1)).feedReadEnded(anyString(), anyLong(), any(), anyLong(), anyLong(), any());
        assertThat(appender.list).filteredOn(event -> event.getLevel() == Level.ERROR)
                .extracting(ILoggingEvent::getLoggerName, ILoggingEvent::getFormattedMessage)
                .allSatisfy(line -> assertThat(line.toList().get(1).toString())
                        .startsWith("Feed import interrupted by the api shutdown: shop.yml - ")
                        .contains("(1 rows read, 1 indexed)"))
                .extracting(line -> line.toList().get(0))
                .containsExactly(FeedIndexingWorker.class.getName(), "feed-read-journal-test");
        assertThat(appender.list).extracting(ILoggingEvent::getFormattedMessage)
                .noneMatch(line -> line.startsWith("Done: ") || line.startsWith("Read FAILED"));
    }

    /**
     * GOU-5704: in measure, the registry is told each offer with its GTIN and fingerprint, each refused line and the
     * end; the offers sent to indexation are those of off. In off, no fingerprint is computed.
     */
    @Test
    void theLineRegistryIsToldTheLinesWithoutChangingTheOffers() {
        DataSourceProperties datasource = datasource(baseUrl() + "/gtin/feed.csv");
        List<DataFragment> off = new ArrayList<>();
        try (MockedStatic<FeedLineFingerprint> fingerprints = mockStatic(FeedLineFingerprint.class, CALLS_REAL_METHODS)) {
            newWorker((fragment, name) -> off.add(fragment)).fetch(datasource, 100L);
            fingerprints.verifyNoInteractions();
        }

        List<String> calls = new ArrayList<>();
        List<FeedLineFingerprint.Line> lines = new ArrayList<>();
        when(csvService.feedLineReadStarted(anyString(), eq("shop.yml"), eq("shop"), anyLong(), eq(100L), isNull()))
                .thenReturn(new FeedLineRegistry.FeedLineRead() {
                    @Override
                    public void accepted(String gtin, FeedLineFingerprint.Line line) {
                        calls.add("accepted " + gtin);
                        lines.add(line);
                    }

                    @Override
                    public void refused() {
                        calls.add("refused");
                    }

                    @Override
                    public void ended(FeedReadOutcome outcome, long fingerprintNanos) {
                        calls.add("ended " + outcome);
                    }
                });
        List<DataFragment> measure = new ArrayList<>();
        newWorker((fragment, name) -> measure.add(fragment)).fetch(datasource, 100L);

        assertThat(calls).containsExactly("accepted 3760313249233", "refused", "accepted 3701741507403",
                "accepted null", "ended OK");
        assertThat(lines).extracting(FeedLineFingerprint.Line::fingerprint).doesNotHaveDuplicates();
        assertThat(measure).hasSize(3).usingRecursiveFieldByFieldElementComparatorIgnoringFields("lastIndexationDate",
                "creationDate").isEqualTo(off);
    }

    /**
     * GOU-5707: the lines the registry skips are neither parsed nor sent, and the read counts the same offers and stock
     * values as when they are. A line about to be sent is given to the registry before the queue.
     */
    @Test
    void aSkippedLineCountsLikeALineRead() {
        String url = stockFeed(4, i -> "1;" + i);
        List<DataFragment> read = new ArrayList<>();
        newWorker((fragment, name) -> read.add(fragment)).fetch(datasource(url));

        List<String> calls = new ArrayList<>();
        when(csvService.feedLineReadStarted(anyString(), anyString(), anyString(), anyLong(), isNull(), isNull()))
                .thenReturn(new FeedLineRegistry.FeedLineRead() {
                    private int lines;

                    @Override
                    public boolean skips(FeedLineFingerprint.Line line, Market market) {
                        assertThat(market).isEqualTo(Market.FR);
                        return ++lines != 2;
                    }

                    @Override
                    public void sending(DataFragment fragment, FeedLineFingerprint.Line line) {
                        calls.add("sending " + fragment.affiliatedUrlIfPossible());
                    }

                    @Override
                    public void accepted(String gtin, FeedLineFingerprint.Line line) {
                        calls.add("accepted");
                    }

                    @Override
                    public void refused() {
                        calls.add("refused");
                    }

                    @Override
                    public void ended(FeedReadOutcome outcome, long fingerprintNanos) {
                        calls.add("ended " + outcome);
                    }
                });
        newWorker((fragment, name) -> calls.add("sent")).fetch(datasource(url));

        assertThat(read).hasSize(4);
        assertThat(calls).containsExactly("sending https://shop.example/1", "sent", "accepted", "ended OK");
        // Same key, outcome, lines, offers and stock values at both reads
        verify(csvService, times(2)).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.OK),
                eq(4L), eq(4L), eq(new FeedStockValues(4, 4, 0.25)));
    }

    /** GOU-5306: only the mode on writes the presumed stock, and only on an offer in stock. */
    @ParameterizedTest
    @EnumSource(PresumedStock.class)
    void aConstantStockColumnMakesTheInStockOffersPresumedInOnOnly(PresumedStock mode) {
        when(csvService.presumedStock()).thenReturn(mode);
        when(csvService.lastOkStockValues(anyString())).thenReturn(CONSTANT);

        // In stock, no stock, out of stock by the quantity, unreadable, out of stock
        List<InStock> stocks = stocksOf("1;", ";", "1;0", "sur devis;", "0;");

        assertThat(stocks).containsExactly(mode == PresumedStock.ON ? InStock.PRESUMED : InStock.INSTOCK,
                InStock.UNKNOWN, InStock.OUTOFSTOCK, InStock.UNKNOWN, InStock.OUTOFSTOCK);
    }

    static List<FeedStockValues> earlierReadsThatProveTheStock() {
        return Arrays.asList(
                // No earlier OK read, or one written before the summary existed
                null,
                new FeedStockValues(0, 0, 0),
                // One line below the threshold
                new FeedStockValues(999, 1, 1),
                // A 0/1 mix, then a quantity that varies
                new FeedStockValues(500_000, 2, 0.99),
                new FeedStockValues(500_000, FeedStockValues.MAX_DISTINCT_VALUES, 0.1));
    }

    @ParameterizedTest
    @MethodSource("earlierReadsThatProveTheStock")
    void anEarlierReadThatIsNotConstantLeavesTheStock(FeedStockValues earlier) {
        when(csvService.presumedStock()).thenReturn(PresumedStock.ON);
        when(csvService.lastOkStockValues(anyString())).thenReturn(earlier);

        assertThat(stocksOf("1;", "1;")).containsExactly(InStock.INSTOCK, InStock.INSTOCK);
    }

    /** The read gives its own summary to the journal, in off too: it is the reference of the next read. */
    @Test
    void theReadSummarisesItsStockValues() {
        assertThat(summaryOf(1_000, i -> "1;")).isEqualTo(new FeedStockValues(1_000, 1, 1))
                .extracting(FeedStockValues::constant).isEqualTo(true);
        assertThat(summaryOf(999, i -> "1;").constant()).isFalse();
        // Lines without any stock value are not counted
        assertThat(summaryOf(1_001, i -> i == 0 ? ";" : "1;")).isEqualTo(new FeedStockValues(1_000, 1, 1));
        assertThat(summaryOf(1_000, i -> i < 250 ? "0;" : "1;")).isEqualTo(new FeedStockValues(1_000, 2, 0.75));
        // A constant availability beside a quantity that varies; the number of values is capped
        FeedStockValues quantities = summaryOf(1_000, i -> "1;" + (i + 1));
        assertThat(quantities.filledLines()).isEqualTo(1_000);
        assertThat(quantities.distinctValues()).isEqualTo(FeedStockValues.MAX_DISTINCT_VALUES);
        assertThat(quantities.constant()).isFalse();
    }

    /** The count of the dry run is in the log in WARN, the only level written in prod, without the feed URL. */
    @Test
    void theDryRunLogsTheOffersThatWouldBePresumed() {
        when(csvService.lastOkStockValues(anyString())).thenReturn(CONSTANT);
        Logger logger = (Logger) LoggerFactory.getLogger(FeedIndexingWorker.class);
        ListAppender<ILoggingEvent> appender = new ListAppender<>();
        appender.start();
        logger.addAppender(appender);
        try {
            when(csvService.presumedStock()).thenReturn(PresumedStock.OFF);
            stocksOf("1;", "1;", "1;", "0;");
            assertThat(appender.list).noneMatch(event -> event.getMessage().startsWith("Presumed stock"));

            when(csvService.presumedStock()).thenReturn(PresumedStock.DRY_RUN);
            stocksOf("1;", "1;", "1;", "0;");
        } finally {
            logger.detachAppender(appender);
        }

        assertThat(appender.list).filteredOn(event -> event.getMessage().startsWith("Presumed stock")).singleElement()
                .satisfies(event -> {
                    assertThat(event.getLevel()).isEqualTo(Level.WARN);
                    assertThat(event.getFormattedMessage()).contains("DRY_RUN", "shop.yml", "3 offers would be presumed",
                            "read OK: 4 filled lines", "2 distinct values", "most frequent 75.00%", "constant false",
                            "previous OK read: constant").doesNotContain(SECRET);
                });
    }

    /** @return the stock written in the offer of each line, given as {@code in_stock;stock_quantity} */
    private List<InStock> stocksOf(String... stocks) {
        List<InStock> written = new ArrayList<>();
        newWorker((fragment, name) -> written.add(new AggregatedPrice(fragment).getStockStatus()))
                .fetch(datasource(stockFeed(stocks.length, i -> stocks[i])));
        return written;
    }

    private FeedStockValues summaryOf(int lines, IntFunction<String> stock) {
        String url = stockFeed(lines, stock);
        newWorker().fetch(datasource(url));
        ArgumentCaptor<FeedStockValues> summary = ArgumentCaptor.forClass(FeedStockValues.class);
        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.OK),
                eq((long) lines), eq((long) lines), summary.capture());
        return summary.getValue();
    }

    /** Serves a feed of its own at each call. */
    private String stockFeed(int lines, IntFunction<String> stock) {
        String path = "/stock-" + stockFeeds.incrementAndGet() + "/";
        String content = IntStream.range(0, lines)
                .mapToObj(i -> "p" + i + ";10;https://shop.example/" + i + ";" + stock.apply(i) + "\n")
                .collect(Collectors.joining("", "name;price;productURL;in_stock;stock_quantity\n", ""));
        server.createContext(path, exchange -> answer(exchange, content));
        return baseUrl() + path + SECRET + "/feed.csv";
    }

    private static void answer(com.sun.net.httpserver.HttpExchange exchange, String content) throws IOException {
        byte[] body = content.getBytes(StandardCharsets.UTF_8);
        exchange.sendResponseHeaders(200, body.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(body);
        }
    }

    private FeedIndexingWorker newWorker() {
        return newWorker(mock(DataFragmentIndexer.class));
    }

    private FeedIndexingWorker newWorker(DataFragmentIndexer indexer) {
        return new FeedIndexingWorker(csvService, mock(DataFragmentCompletionService.class), indexer,
                10, tempDir.resolve("logs").toString(), new RemoteFileCachingService(tempDir.resolve("cache").toString(),
                        new RemoteFileCachingProperties(), tempDir.resolve("feeds").toFile()));
    }

    private DataSourceProperties datasource(String url) {
        DataSourceProperties ds = new DataSourceProperties();
        ds.setName("shop");
        ds.setDatasourceConfigName("shop.yml");
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.getDatasourceUrls().add(url);
        ds.setCsvDatasource(csv);
        return ds;
    }

    private String baseUrl() {
        return "http://127.0.0.1:" + server.getAddress().getPort();
    }
}
