package org.open4goods.services.feedservice.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;

/**
 * Tests the feed queue of {@link FeedIndexingService} (GOU-4801): a datasource already queued or being read is not
 * queued again, and the read listener never stops an import.
 */
class FeedIndexingServiceTest {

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
