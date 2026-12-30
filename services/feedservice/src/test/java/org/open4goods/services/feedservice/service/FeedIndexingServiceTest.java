package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;
import org.open4goods.services.feedservice.model.QueuedFeedSummary;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.event.ContextClosedEvent;

/**
 * Tests the feed queue of {@link FeedIndexingService} (GOU-4801): a datasource already queued or being read is not
 * queued again, and the read listener never stops an import. The queue is served and the reads are reported by
 * feed key, never by URL nor by configuration name alone (GOU-4819).
 */
class FeedIndexingServiceTest {

    @TempDir
    Path logs;

    private FeedIndexingService service;

    private final AtomicInteger queuedNotifications = new AtomicInteger();

    private final AtomicInteger endedNotifications = new AtomicInteger();

    @BeforeEach
    void setUp() {
        // No worker: the test takes the queued feeds itself
        service = new FeedIndexingService(new FeedIndexingProperties(), mock(DataFragmentCompletionService.class),
                mock(DataFragmentIndexer.class), mock(RemoteFileCachingService.class), "logs", 0);
        service.setActivityListener(new FeedIndexingActivityListener() {
            @Override
            public void feedQueued() {
                queuedNotifications.incrementAndGet();
            }

            @Override
            public void feedEnded() {
                endedNotifications.incrementAndGet();
            }
        });
    }

    @Test
    void aDatasourceAlreadyQueuedOrBeingReadIsNotQueuedAgain() throws Exception {
        DataSourceProperties darty = datasource("darty.yml", "https://darty.example/feed.csv");
        DataSourceProperties fnac = datasource("fnac.yml", "https://fnac.example/feed.csv");

        assertThat(service.isBusy()).isFalse();
        assertThat(service.start(darty, "darty.yml")).isTrue();
        assertThat(service.isBusy()).isTrue();
        assertThat(service.start(fnac, "fnac.yml")).isTrue();
        // Queued: not doubled
        assertThat(service.start(fnac, "fnac.yml")).isFalse();
        assertThat(queuedNames()).containsExactly("darty.yml", "fnac.yml");

        FeedIndexingService.QueuedFeed reading = service.take();
        assertThat(reading.datasource()).isSameAs(darty);
        // Being read: not queued again, even as another instance of the same datasource (next load of the feeds)
        assertThat(service.start(datasource("darty.yml", "https://darty.example/feed.csv"), "darty.yml")).isFalse();
        assertThat(queuedNames()).containsExactly("fnac.yml");

        service.ended(reading);
        assertThat(service.start(darty, "darty.yml")).isTrue();
        assertThat(queuedNames()).containsExactly("fnac.yml", "darty.yml");
        // Busy until the end of the last read, not only while a feed waits
        service.ended(service.take());
        FeedIndexingService.QueuedFeed last = service.take();
        assertThat(service.isQueueEmpty()).isTrue();
        assertThat(service.isBusy()).isTrue();
        service.ended(last);
        assertThat(service.isBusy()).isFalse();
        // The deployment marker counts each queued feed once, and the end of each read
        assertThat(queuedNotifications).hasValue(3);
        assertThat(endedNotifications).hasValue(3);
    }

    /**
     * Networks give one datasource per feed of a merchant, under the same configuration name: their URLs tell them
     * apart, so none is dropped.
     */
    @Test
    void datasourcesSharingAConfigurationNameWithOtherUrlsAreAllQueued() {
        String firstUrl = "https://productdata.awin.com/datafeed/fid/1/feed.csv";
        String secondUrl = "https://productdata.awin.com/datafeed/fid/2/feed.csv";
        assertThat(service.isQueueEmpty()).isTrue();

        assertThat(service.start(datasource("Darty", firstUrl), "Darty")).isTrue();
        assertThat(service.start(datasource("Darty", secondUrl), "Darty")).isTrue();

        assertThat(service.isQueueEmpty()).isFalse();
        assertThat(service.queuedFeeds()).extracting(QueuedFeedSummary::feedKeys)
                .containsExactly(List.of(FeedKeys.of("Darty", firstUrl)), List.of(FeedKeys.of("Darty", secondUrl)));
    }

    /**
     * The queue is served by configuration name, feed keys and queue date (GOU-4819), never by the datasource, whose
     * URLs can carry API keys in their path or query.
     */
    @Test
    void queuedFeedsGiveTheFeedKeysAndTheQueueDateButNeverTheUrls() {
        String url = "https://api.effinity.fr/apiv3/secret-key/feed.csv?key=secret-query";
        String otherUrl = "https://shop.example/second.csv";
        DataSourceProperties shop = datasource("shop.yml", url);
        shop.getCsvDatasource().getDatasourceUrls().add(otherUrl);
        long before = System.currentTimeMillis();
        service.start(shop, "shop.yml");
        long after = System.currentTimeMillis();

        assertThat(service.queuedFeeds()).singleElement().satisfies(entry -> {
            assertThat(entry.datasourceConfigName()).isEqualTo("shop.yml");
            assertThat(entry.feedKeys()).containsExactlyElementsOf(
                    Stream.of(FeedKeys.of("shop.yml", url), FeedKeys.of("shop.yml", otherUrl)).sorted().toList());
            assertThat(entry.queuedAt()).isBetween(before, after);
            assertThat(entry.toString()).doesNotContain("secret").doesNotContain("apiv3").doesNotContain("second.csv");
        });
    }

    /**
     * Networks give one datasource per feed of a merchant under the same configuration name: the read of each
     * feed URL is reported under its own feed key (GOU-4819).
     */
    @Test
    void datasourcesSharingAConfigurationNameAreReadUnderOneKeyPerFeedUrl() {
        String firstUrl = "https://productdata.awin.com/datafeed/secret-key/fid/1/feed.csv";
        String secondUrl = "https://productdata.awin.com/datafeed/secret-key/fid/2/feed.csv";
        List<String> ended = new ArrayList<>();
        service.setReadListener(new FeedReadListener() {
            @Override
            public void readStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt, Long importedAt) {
            }

            @Override
            public void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
                    FeedStockValues stockValues) {
                ended.add(feedKey);
            }
        });
        // No file downloaded: each read still ends
        FeedIndexingWorker worker = new FeedIndexingWorker(service, mock(DataFragmentCompletionService.class),
                mock(DataFragmentIndexer.class), 10, logs.toString(), mock(RemoteFileCachingService.class));

        worker.fetch(datasource("Darty", firstUrl));
        worker.fetch(datasource("Darty", secondUrl));

        String firstKey = FeedKeys.of("Darty", firstUrl);
        String secondKey = FeedKeys.of("Darty", secondUrl);
        assertThat(firstKey).isNotEqualTo(secondKey);
        assertThat(ended).containsExactly(firstKey, secondKey).allSatisfy(key -> assertThat(key).doesNotContain("secret-key"));
    }

    @Test
    void theQueueKeyNeverHoldsTheUrl() {
        String key = FeedIndexingService.queueKey(
                datasource("shop.yml", "https://api.effinity.fr/apiv3/secret-key/feed.csv"), "shop.yml");

        assertThat(key).startsWith("shop.yml\n").doesNotContain("secret-key");
    }

    @Test
    void readsAreForwardedToTheReadListenerWhichNeverStopsAnImport() {
        List<String> events = new ArrayList<>();
        service.setReadListener(new FeedReadListener() {
            @Override
            public void readStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt, Long importedAt) {
                events.add("started " + feedKey + " " + startedAt + " pass " + passStartedAt + " imported " + importedAt);
                throw new IllegalStateException("journal down");
            }

            @Override
            public void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
                    FeedStockValues stockValues) {
                events.add("ended " + feedKey + " " + outcome + " " + linesRead + " " + offersIndexed);
                throw new IllegalStateException("journal down");
            }
        });

        service.feedReadStarted("shop.yml | https://shop.example #abc", "shop.yml", 12L, 10L, 5L);
        service.feedReadEnded("shop.yml | https://shop.example #abc", 12L, FeedReadOutcome.OK, 3, 2, null);

        assertThat(events).containsExactly("started shop.yml | https://shop.example #abc 12 pass 10 imported 5",
                "ended shop.yml | https://shop.example #abc OK 3 2");
    }

    /**
     * A datasource with a null URL (Awin line without the URL column) or without URL set is still queued.
     */
    @Test
    void datasourcesWithANullUrlOrNoUrlSetAreQueued() {
        DataSourceProperties nullUrl = datasource("null-url.yml", "https://shop.example/feed.csv");
        nullUrl.getCsvDatasource().setDatasourceUrls(new HashSet<>(Arrays.asList(null, " ", "https://shop.example/feed.csv")));
        DataSourceProperties noUrlSet = datasource("no-url-set.yml", "https://shop.example/feed.csv");
        noUrlSet.getCsvDatasource().setDatasourceUrls(null);

        assertThat(service.start(nullUrl, "null-url.yml")).isTrue();
        assertThat(service.start(noUrlSet, "no-url-set.yml")).isTrue();

        assertThat(queuedNames()).containsExactly("null-url.yml", "no-url-set.yml");
        assertThat(FeedIndexingService.queueKey(nullUrl, "null-url.yml"))
                .isEqualTo("null-url.yml\n" + FeedKeys.of("null-url.yml", "https://shop.example/feed.csv"));
    }

    /**
     * Once the api stops, a read that still ends is INTERRUPTED: its offers may never reach the index.
     */
    @Test
    void aReadEndingOnceTheApiStopsIsInterrupted() {
        List<FeedReadOutcome> outcomes = new ArrayList<>();
        service.setReadListener(new FeedReadListener() {
            @Override
            public void readStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt, Long importedAt) {
            }

            @Override
            public void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
                    FeedStockValues stockValues) {
                outcomes.add(outcome);
            }
        });
        service.feedReadEnded("shop.yml | https://shop.example #abc", 1L, FeedReadOutcome.OK, 3, 2, null);

        service.destroy();
        service.feedReadEnded("shop.yml | https://shop.example #abc", 2L, FeedReadOutcome.OK, 3, 2, null);
        service.feedReadEnded("shop.yml | https://shop.example #abc", 3L, FeedReadOutcome.FAILED, 0, 0, null);

        assertThat(outcomes).containsExactly(FeedReadOutcome.OK, FeedReadOutcome.INTERRUPTED, FeedReadOutcome.INTERRUPTED);
    }

    /** The end of the context counts as the stop of the api, before any bean is destroyed (GOU-5092). */
    @Test
    void aReadEndingOnceTheContextClosesIsInterrupted() {
        List<FeedReadOutcome> outcomes = new ArrayList<>();
        FeedReadListener listener = mock(FeedReadListener.class);
        doAnswer(ended -> outcomes.add(ended.getArgument(2))).when(listener)
                .readEnded(any(), anyLong(), any(), anyLong(), anyLong(), any());
        service.setReadListener(listener);
        try (AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext()) {
            context.registerBean(FeedIndexingService.class, () -> service);
            context.refresh();
            service.feedReadEnded("shop.yml | https://shop.example #abc", 1L, FeedReadOutcome.OK, 3, 2, null);

            context.publishEvent(new ContextClosedEvent(context));
            service.feedReadEnded("shop.yml | https://shop.example #abc", 2L, FeedReadOutcome.OK, 3, 2, null);
        }

        assertThat(outcomes).containsExactly(FeedReadOutcome.OK, FeedReadOutcome.INTERRUPTED);
    }

    /**
     * Once the api stops, the queued feeds end without being read (they release the deployment marker), and a worker
     * takes no new feed and ends.
     */
    @Test
    void noFeedIsReadOnceTheApiStops() throws Exception {
        DataSourceProperties darty = datasource("darty.yml", "https://darty.example/feed.csv");
        DataSourceProperties fnac = datasource("fnac.yml", "https://fnac.example/feed.csv");
        service.start(darty, "darty.yml");
        service.start(fnac, "fnac.yml");

        service.destroy();

        assertThat(service.isQueueEmpty()).isTrue();
        assertThat(queuedNotifications).hasValue(2);
        assertThat(endedNotifications).hasValue(2);
        RemoteFileCachingService downloads = mock(RemoteFileCachingService.class);
        FeedIndexingWorker worker = new FeedIndexingWorker(service, mock(DataFragmentCompletionService.class),
                mock(DataFragmentIndexer.class), 10, "logs", downloads);
        // No feed is queued during the shutdown
        assertThat(service.start(darty, "darty.yml")).isFalse();
        assertThat(service.isQueueEmpty()).isTrue();
        assertThat(queuedNotifications).hasValue(2);
        Thread thread = new Thread(worker);
        thread.start();
        thread.join(5_000);

        assertThat(thread.isAlive()).isFalse();
        org.mockito.Mockito.verifyNoInteractions(downloads);
    }

    /**
     * Each read is reported with the pass that queued it (GOU-4952): a feed still queued when the next pass starts
     * stays a read of the first one, a feed queued by hand belongs to none.
     */
    @Test
    void aReadIsReportedWithThePassThatQueuedIt() throws Exception {
        DataSourceProperties darty = datasource("darty.yml", "https://darty.example/feed.csv");
        DataSourceProperties fnac = datasource("fnac.yml", "https://fnac.example/feed.csv");
        List<String> started = new ArrayList<>();
        service.setReadListener(new FeedReadListener() {
            @Override
            public void readStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt, Long importedAt) {
                started.add(datasourceConfigName + " pass " + passStartedAt);
            }

            @Override
            public void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed,
                    FeedStockValues stockValues) {
                if (started.size() == 2) {
                    service.destroy();
                }
            }
        });
        assertThat(service.start(darty, "darty.yml", 100L)).isTrue();
        assertThat(service.start(darty, "darty.yml", 200L)).isFalse();
        assertThat(service.start(fnac, "fnac.yml")).isTrue();

        Thread thread = new Thread(new FeedIndexingWorker(service, mock(DataFragmentCompletionService.class),
                mock(DataFragmentIndexer.class), 10, logs.toString(), mock(RemoteFileCachingService.class)));
        thread.start();
        thread.join(5_000);

        assertThat(thread.isAlive()).isFalse();
        assertThat(started).containsExactly("darty.yml pass 100", "fnac.yml pass null");
    }

    /** Configuration names of the datasources waiting in the queue, in queue order. */
    private List<String> queuedNames() {
        return service.queuedFeeds().stream().map(QueuedFeedSummary::datasourceConfigName).toList();
    }

    private static DataSourceProperties datasource(String configName, String url) {
        DataSourceProperties ds = new DataSourceProperties();
        ds.setName(configName);
        ds.setDatasourceConfigName(configName);
        CsvDataSourceProperties csv = new CsvDataSourceProperties();
        csv.getDatasourceUrls().add(url);
        ds.setCsvDatasource(csv);
        return ds;
    }

    /** GOU-5704: off records nothing; a registry that fails never stops the import, it is told the end only. */
    @Test
    void theLineRegistryNeverStopsAnImport() {
        assertThat(service.feedLineReadStarted("shop.yml | https://shop.example #abc", "shop.yml", "shop", 1L, null,
                null)).isNull();

        service.setLineRegistry((feedKey, datasourceConfigName, datasourceName, startedAt, passStartedAt, importedAt) -> {
            throw new IllegalStateException("disk full");
        });
        assertThat(service.feedLineReadStarted("shop.yml | https://shop.example #abc", "shop.yml", "shop", 1L, null,
                null)).isNull();

        List<String> calls = new ArrayList<>();
        service.setLineRegistry((feedKey, datasourceConfigName, datasourceName, startedAt, passStartedAt,
                importedAt) -> new FeedLineRegistry.FeedLineRead() {
                    @Override
                    public void accepted(String gtin, FeedLineFingerprint.Line line) {
                        calls.add("accepted " + gtin);
                        throw new IllegalStateException("disk full");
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
        FeedLineRegistry.FeedLineRead read = service.feedLineReadStarted("shop.yml | https://shop.example #abc",
                "shop.yml", "shop", 1L, null, null);
        read.accepted("1", null);
        read.accepted("2", null);
        read.refused();
        read.ended(FeedReadOutcome.OK, 0);

        // The record is cut: the read is not complete for the registry
        assertThat(calls).containsExactly("accepted 1", "ended FAILED");

        calls.clear();
        read = service.feedLineReadStarted("shop.yml | https://shop.example #abc", "shop.yml", "shop", 2L, null, null);
        service.destroy();
        read.ended(FeedReadOutcome.OK, 0);
        assertThat(calls).containsExactly("ended INTERRUPTED");
    }
}
