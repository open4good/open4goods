package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.LoggerFactory;

import com.sun.net.httpserver.HttpServer;

import tools.jackson.dataformat.csv.CsvSchema;

/**
 * Ensures {@link FeedIndexingWorker} reports the start and the outcome of each feed URL read to the feed read journal
 * (GOU-4801), by its {@link FeedKeys} key.
 */
class FeedIndexingWorkerReadJournalTest {

    private static final String SECRET = "secret-key";

    @TempDir
    Path tempDir;

    private HttpServer server;

    private FeedIndexingService csvService;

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
        verify(csvService).feedReadEnded(key, started.getValue(), FeedReadOutcome.OK, 2, 2);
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
                eq(0L));
    }

    @Test
    void aFileWithoutAnyLineIsFailed() {
        String url = baseUrl() + "/header/feed.csv";

        newWorker().fetch(datasource(url));

        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.FAILED), eq(0L),
                eq(0L));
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
                lines.capture(), eq(2L));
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
                eq(0L));
    }

    @Test
    void aReadStoppedByAnExceptionIsFailed() throws IOException {
        String url = baseUrl() + "/ok/feed.csv";
        when(csvService.detectSchema(any(File.class), any(Charset.class))).thenThrow(new IOException("unreadable"));

        newWorker().fetch(datasource(url));

        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", url)), anyLong(), eq(FeedReadOutcome.FAILED), eq(0L),
                eq(0L));
    }

    @Test
    void eachUrlOfADatasourceIsReportedUnderItsOwnKey() {
        String ok = baseUrl() + "/ok/feed.csv";
        String header = baseUrl() + "/header/feed.csv";
        DataSourceProperties ds = datasource(ok);
        ds.getCsvDatasource().setDatasourceUrls(new LinkedHashSet<>(List.of(ok, header)));

        newWorker().fetch(ds);

        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", ok)), anyLong(), eq(FeedReadOutcome.OK), eq(2L), eq(2L));
        verify(csvService).feedReadEnded(eq(FeedKeys.of("shop.yml", header)), anyLong(), eq(FeedReadOutcome.FAILED), eq(0L),
                eq(0L));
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
        verify(csvService, times(0)).feedReadEnded(anyString(), anyLong(), any(), anyLong(), anyLong());

        Thread fetch = new Thread(() -> worker.fetch(datasource(url)));
        fetch.start();
        assertThat(slowRequested.await(10, TimeUnit.SECONDS)).isTrue();

        worker.logImportInterruptedByShutdown();

        ArgumentCaptor<Long> started = ArgumentCaptor.forClass(Long.class);
        verify(csvService).feedReadStarted(eq(key), eq("shop.yml"), started.capture(), isNull(), isNull());
        verify(csvService).feedReadEnded(key, started.getValue(), FeedReadOutcome.INTERRUPTED, 0, 0);

        slowReleased.countDown();
        fetch.join(10_000);
        assertThat(fetch.isAlive()).isFalse();
        verify(csvService, times(1)).feedReadEnded(anyString(), anyLong(), any(), anyLong(), anyLong());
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
                    eq(2L), eq(1L));
        } finally {
            released.countDown();
            fetch.join(10_000);
        }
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
