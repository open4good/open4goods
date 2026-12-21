package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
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
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;

/**
 * Tests the feed queue of {@link FeedIndexingService} (GOU-4801): a datasource already queued or being read is not
 * queued again, and the read listener never stops an import. The queue is served and the stats are kept by feed key,
 * never by URL nor by configuration name alone (GOU-4819).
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

        assertThat(service.start(darty, "darty.yml")).isTrue();
        assertThat(service.start(fnac, "fnac.yml")).isTrue();
        // Queued: not doubled
        assertThat(service.start(fnac, "fnac.yml")).isFalse();
        assertThat(service.getQueue()).containsExactly(darty, fnac);

        FeedIndexingService.QueuedFeed reading = service.take();
        assertThat(reading.datasource()).isSameAs(darty);
        // Being read: not queued again, even as another instance of the same datasource (next load of the feeds)
        assertThat(service.start(datasource("darty.yml", "https://darty.example/feed.csv"), "darty.yml")).isFalse();
        assertThat(service.getQueue()).containsExactly(fnac);

        service.ended(reading);
        assertThat(service.start(darty, "darty.yml")).isTrue();
        assertThat(service.getQueue()).containsExactly(fnac, darty);
        // The deployment marker counts each queued feed once, and the end of each read
        assertThat(queuedNotifications).hasValue(3);
        assertThat(endedNotifications).hasValue(1);
    }

    /**
     * Networks give one datasource per feed of a merchant, under the same configuration name: their URLs tell them
     * apart, so none is dropped.
     */
    @Test
    void datasourcesSharingAConfigurationNameWithOtherUrlsAreAllQueued() {
        DataSourceProperties first = datasource("Darty", "https://productdata.awin.com/datafeed/fid/1/feed.csv");
        DataSourceProperties second = datasource("Darty", "https://productdata.awin.com/datafeed/fid/2/feed.csv");

        assertThat(service.start(first, "Darty")).isTrue();
        assertThat(service.start(second, "Darty")).isTrue();

        assertThat(service.getQueue()).containsExactly(first, second);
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
     * Networks give one datasource per feed of a merchant under the same configuration name: the stats of each feed
     * URL keep their own entry, by feed key, and stopping one leaves the other (GOU-4819).
     */
    @Test
    void datasourcesSharingAConfigurationNameKeepOneStatEntryPerFeedUrl() {
        String firstUrl = "https://productdata.awin.com/datafeed/secret-key/fid/1/feed.csv";
        String secondUrl = "https://productdata.awin.com/datafeed/secret-key/fid/2/feed.csv";
        // No file downloaded: each read still ends with its stats
        FeedIndexingWorker worker = new FeedIndexingWorker(service, mock(DataFragmentCompletionService.class),
                mock(DataFragmentIndexer.class), 10, logs.toString(), mock(RemoteFileCachingService.class));

        worker.fetch(datasource("Darty", firstUrl));
        worker.fetch(datasource("Darty", secondUrl));

        String firstKey = FeedKeys.of("Darty", firstUrl);
        String secondKey = FeedKeys.of("Darty", secondUrl);
        assertThat(firstKey).isNotEqualTo(secondKey);
        assertThat(service.stats()).containsOnlyKeys(firstKey, secondKey);
        assertThat(service.stats().get(firstKey).getUrl()).isEqualTo(FeedIndexingWorker.loggableFeedUrl(firstUrl));
        assertThat(service.stats().get(secondKey).getUrl()).isEqualTo(FeedIndexingWorker.loggableFeedUrl(secondUrl));

        service.stop(firstKey);
        assertThat(service.stats()).containsOnlyKeys(secondKey);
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
            public void readStarted(String feedKey, String datasourceConfigName, long startedAt) {
                events.add("started " + feedKey + " " + startedAt);
                throw new IllegalStateException("journal down");
            }

            @Override
            public void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed) {
                events.add("ended " + feedKey + " " + outcome + " " + linesRead + " " + offersIndexed);
                throw new IllegalStateException("journal down");
            }
        });

        service.feedReadStarted("shop.yml | https://shop.example #abc", "shop.yml", 12L);
        service.feedReadEnded("shop.yml | https://shop.example #abc", 12L, FeedReadOutcome.OK, 3, 2);

        assertThat(events).containsExactly("started shop.yml | https://shop.example #abc 12",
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

        assertThat(service.getQueue()).containsExactly(nullUrl, noUrlSet);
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
            public void readStarted(String feedKey, String datasourceConfigName, long startedAt) {
            }

            @Override
            public void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead, long offersIndexed) {
                outcomes.add(outcome);
            }
        });
        service.feedReadEnded("shop.yml | https://shop.example #abc", 1L, FeedReadOutcome.OK, 3, 2);

        service.destroy();
        service.feedReadEnded("shop.yml | https://shop.example #abc", 2L, FeedReadOutcome.OK, 3, 2);
        service.feedReadEnded("shop.yml | https://shop.example #abc", 3L, FeedReadOutcome.FAILED, 0, 0);

        assertThat(outcomes).containsExactly(FeedReadOutcome.OK, FeedReadOutcome.INTERRUPTED, FeedReadOutcome.INTERRUPTED);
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

        assertThat(service.getQueue()).isEmpty();
        assertThat(queuedNotifications).hasValue(2);
        assertThat(endedNotifications).hasValue(2);
        RemoteFileCachingService downloads = mock(RemoteFileCachingService.class);
        FeedIndexingWorker worker = new FeedIndexingWorker(service, mock(DataFragmentCompletionService.class),
                mock(DataFragmentIndexer.class), 10, "logs", downloads);
        // No feed is queued during the shutdown
        assertThat(service.start(darty, "darty.yml")).isFalse();
        assertThat(service.getQueue()).isEmpty();
        assertThat(queuedNotifications).hasValue(2);
        Thread thread = new Thread(worker);
        thread.start();
        thread.join(5_000);

        assertThat(thread.isAlive()).isFalse();
        org.mockito.Mockito.verifyNoInteractions(downloads);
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
}
