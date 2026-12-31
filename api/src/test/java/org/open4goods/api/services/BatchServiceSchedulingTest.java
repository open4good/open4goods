package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.lang.reflect.Method;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.IndexationQueue;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.ClassPathResource;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.AppenderBase;

/**
 * Verifies the schedules of the api: the batch and the feed indexation remain externally configurable, the brand
 * referential is reloaded outside the batch, and the scheduled batch waits for a batch already running (GOU-5091).
 */
class BatchServiceSchedulingTest {

    private static final long TIMEOUT_S = 30;

    private final Logger timings = (Logger) LoggerFactory.getLogger(BatchService.TIMINGS_LOGGER);

    private final ExecutorService threads = Executors.newCachedThreadPool();

    /** Marker holders and batches, in the order they start and end. */
    private final List<String> events = Collections.synchronizedList(new ArrayList<>());

    private final List<String> warnings = Collections.synchronizedList(new ArrayList<>());

    /** Released by the WARN written when the scheduled batch starts to wait. */
    private final CountDownLatch waiting = new CountDownLatch(1);

    private final CountDownLatch verticalStarted = new CountDownLatch(1);

    private final CountDownLatch endOfVertical = new CountDownLatch(1);

    private final VerticalConfig tv = new VerticalConfig();

    private final AppenderBase<ILoggingEvent> appender = new AppenderBase<>() {
        @Override
        protected void append(ILoggingEvent event) {
            if (event.getLevel() == Level.WARN) {
                warnings.add(event.getFormattedMessage());
                waiting.countDown();
            }
        }
    };

    private BatchService service;

    @BeforeEach
    void setUp() {
        appender.start();
        timings.addAppender(appender);
        tv.setId("tv");
        service = spy(new BatchService(null, null, mock(VerticalsConfigService.class), mock(ProductRepository.class), null,
                null, null, null, null));
        BatchRunningMarker marker = mock(BatchRunningMarker.class);
        doAnswer(call -> events.add("marker+")).when(marker).begin();
        doAnswer(call -> events.add("marker-")).when(marker).end();
        service.setBatchRunningMarker(marker);
        doAnswer(call -> {
            events.add("tv start");
            verticalStarted.countDown();
            assertThat(endOfVertical.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
            events.add("tv end");
            return null;
        }).when(service).runVertical(tv);
        doAnswer(call -> events.add("full")).when(service).runAllVerticals();
    }

    @AfterEach
    void tearDown() {
        endOfVertical.countDown();
        threads.shutdownNow();
        timings.detachAppender(appender);
    }

    @Test
    void batchUsesConfigurableCron() throws NoSuchMethodException {
        assertThat(batchSchedules()).extracting(Scheduled::cron)
                .containsExactly("${batch.cron:0 0 13 * * ?}", "${batch.evening-cron:-}");
    }

    /** GOU-5869: the second start of the evening exists in beta only. */
    @Test
    void theEveningBatchIsOffByDefaultAndInProd() throws Exception {
        String evening = batchSchedules()[1].cron();

        assertThat(applicationYml().resolveRequiredPlaceholders(evening)).isEqualTo(Scheduled.CRON_DISABLED);
        assertThat(applicationYml("prod").resolveRequiredPlaceholders(evening)).isEqualTo(Scheduled.CRON_DISABLED);
    }

    /** Not on Friday (no release on Saturday) nor on Saturday (open data generation at 20:00). */
    @Test
    void theEveningBatchStartsAt20FromSundayToThursdayInBeta() throws Exception {
        StandardEnvironment beta = applicationYml("beta");
        String evening = beta.resolveRequiredPlaceholders(batchSchedules()[1].cron());
        LocalDate monday = LocalDate.of(2027, 1, 4);

        List<LocalDateTime> starts = new ArrayList<>();
        for (LocalDateTime start = next(evening, monday.atStartOfDay()); start.isBefore(monday.plusWeeks(1).atStartOfDay());
                start = next(evening, start)) {
            starts.add(start);
        }

        assertThat(starts).containsExactly(monday.atTime(20, 0), monday.plusDays(1).atTime(20, 0),
                monday.plusDays(2).atTime(20, 0), monday.plusDays(3).atTime(20, 0), monday.plusDays(6).atTime(20, 0));
        assertThat(beta.resolveRequiredPlaceholders(batchSchedules()[0].cron())).isEqualTo("0 0 13 * * ?");
    }

    /** The marker is taken before the end of the first batch: no deployment restarts the api between the two. */
    @Test
    void scheduledBatchWaitsForTheVerticalThenRuns() throws Exception {
        Future<?> vertical = threads.submit(() -> service.batch(tv));
        assertThat(verticalStarted.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
        Future<?> scheduled = threads.submit(service::scheduledBatch);
        assertThat(waiting.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();

        verify(service, never()).runAllVerticals();
        assertThat(service.runningBatch()).isEqualTo("batch of vertical tv");
        assertThatThrownBy(service::batch).isInstanceOf(BatchAlreadyRunningException.class)
                .hasMessage("A batch is already running: batch of vertical tv");

        endOfVertical.countDown();
        vertical.get(TIMEOUT_S, TimeUnit.SECONDS);
        scheduled.get(TIMEOUT_S, TimeUnit.SECONDS);

        assertThat(warnings)
                .containsExactly("Batch waiting: scheduled full batch starts at the end of batch of vertical tv");
        assertThat(events).startsWith("marker+", "tv start", "marker+", "tv end", "marker-").contains("full")
                .endsWith("marker-", "marker-");
        assertThat(events).filteredOn("full"::equals).hasSize(1);
        assertThat(service.runningBatch()).isNull();
        assertThat(events).filteredOn("marker+"::equals).hasSameSizeAs(
                events.stream().filter("marker-"::equals).toList());
        service.batch();
        verify(service, times(2)).runAllVerticals();
    }

    /** Stop of the api: the wait ends without a batch, and leaves neither the place nor the marker taken. */
    @Test
    void scheduledBatchInterruptedWhileItWaitsDoesNotRun() throws Exception {
        Future<?> vertical = threads.submit(() -> service.batch(tv));
        assertThat(verticalStarted.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
        Thread scheduled = new Thread(service::scheduledBatch);
        scheduled.start();
        assertThat(waiting.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();

        scheduled.interrupt();
        scheduled.join(TimeUnit.SECONDS.toMillis(TIMEOUT_S));

        assertThat(scheduled.isAlive()).isFalse();
        verify(service, never()).runAllVerticals();
        endOfVertical.countDown();
        vertical.get(TIMEOUT_S, TimeUnit.SECONDS);
        assertThat(events).containsExactly("marker+", "tv start", "marker+", "marker-", "tv end", "marker-");
        service.batch();
        verify(service).runAllVerticals();
    }

    /**
     * GOU-5092: the marker and the place are kept until the products of the batch are written, not until the queue is
     * empty, and a failed batch waits for what it queued too.
     */
    @ParameterizedTest
    @ValueSource(booleans = { false, true })
    void theMarkerIsKeptUntilTheProductsOfTheBatchAreWritten(boolean failed) throws Exception {
        ProductRepository repository = queueingBatch(Duration.ofSeconds(TIMEOUT_S), failed);
        Future<?> batch = threads.submit(() -> service.batch(tv));
        IndexationQueue<Product> queue = repository.getFullProductQueue();
        IndexationQueue.Batch<Product> beforeTheBatch = queue.take(1, TimeUnit.SECONDS.toMillis(TIMEOUT_S));
        assertThat(verticalStarted.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
        endOfVertical.countDown();
        await().atMost(Duration.ofSeconds(TIMEOUT_S)).until(() -> queue.size() == 2);
        IndexationQueue.Batch<Product> ofTheBatch = queue.take(2, 0);
        // The feeds go on
        repository.index(new Product(4L));
        queue.done(ofTheBatch, 0);
        Thread.sleep(200);

        assertThat(events).containsExactly("marker+", "tv end");
        assertThatThrownBy(service::batch).isInstanceOf(BatchAlreadyRunningException.class);
        assertThat(service.runningBatch()).isEqualTo("batch of vertical tv");

        repository.index(new Product(5L));
        queue.done(beforeTheBatch, 0);
        if (failed) {
            assertThatThrownBy(() -> batch.get(TIMEOUT_S, TimeUnit.SECONDS)).hasRootCauseMessage("vertical failed");
        } else {
            batch.get(TIMEOUT_S, TimeUnit.SECONDS);
        }
        assertThat(events).containsExactly("marker+", "tv end", "marker-");
        assertThat(service.runningBatch()).isNull();
        assertThat(queue).hasSize(2);
        assertThat(warnings).isEmpty();
    }

    @Test
    void theMarkerIsRemovedWithAWarningWhenTheProductsAreNotWrittenInTime() throws Exception {
        queueingBatch(Duration.ofMillis(100), false);
        endOfVertical.countDown();

        service.batch(tv);

        assertThat(events).containsExactly("marker+", "tv end", "marker-");
        assertThat(warnings).singleElement().asString()
                .startsWith("Batch over, but up to 3 products queued before its end are not written");
        service.batch();
    }

    /** A batch whose vertical queues two products, behind one of the feeds, on a repository whose worker is the test. */
    private ProductRepository queueingBatch(Duration writeTimeout, boolean failed) {
        IndexationConfig config = new IndexationConfig();
        config.setProductWorkers(0);
        config.setPartialProductWorkers(0);
        config.setBatchWriteTimeout(writeTimeout);
        ApiProperties properties = mock(ApiProperties.class);
        when(properties.getIndexationConfig()).thenReturn(config);
        ProductRepository repository = new ProductRepository(config);
        repository.index(new Product(1L));
        service = spy(new BatchService(null, null, mock(VerticalsConfigService.class), repository, null, null, null, null,
                properties));
        BatchRunningMarker marker = mock(BatchRunningMarker.class);
        doAnswer(call -> events.add("marker+")).when(marker).begin();
        doAnswer(call -> events.add("marker-")).when(marker).end();
        service.setBatchRunningMarker(marker);
        doAnswer(call -> {
            verticalStarted.countDown();
            assertThat(endOfVertical.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
            repository.addToFullindexationQueue(List.of(new Product(2L), new Product(3L)));
            events.add("tv end");
            if (failed) {
                throw new IllegalStateException("vertical failed");
            }
            return null;
        }).when(service).runVertical(tv);
        return repository;
    }

    @Test
    void aFailedBatchLetsTheNextOneStart() {
        doThrow(new IllegalStateException("vertical failed")).when(service).runVertical(any());
        doThrow(new IllegalStateException("full failed")).when(service).runAllVerticals();

        assertThatThrownBy(() -> service.batch(tv)).hasMessage("vertical failed");
        assertThat(service.runningBatch()).isNull();
        assertThatThrownBy(service::batch).hasMessage("full failed");
        assertThat(service.runningBatch()).isNull();
        assertThatThrownBy(service::scheduledBatch).hasMessage("full failed");
        assertThatThrownBy(() -> service.batch(tv)).hasMessage("vertical failed");
    }

    /** GOU-5871: a feed read, a backup or a cleanup holds the marker only, it is not a batch. */
    @Test
    void theMarkerAloneIsNotABatch(@TempDir Path folder) {
        BatchRunningMarker marker = new BatchRunningMarker(folder.resolve("batch.running").toString());
        service.setBatchRunningMarker(marker);

        marker.begin();

        assertThat(folder.resolve("batch.running")).exists();
        assertThat(service.runningBatch()).isNull();
    }

    /**
     * The place just released goes to the waiting batch: requests in a row never delay the daily batch, and a work
     * paused by the first batch does not slip in between the two (GOU-5871).
     */
    @Test
    void theWaitingBatchGoesBeforeALaterRequest() throws Exception {
        BatchSlot slot = new BatchSlot();
        slot.claim("batch of vertical tv");
        Future<?> scheduled = threads.submit(() -> {
            slot.waitAndClaim("scheduled full batch", timings);
            return null;
        });
        assertThat(waiting.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();

        // The monitor keeps the waiting thread from waking up between the release and the request
        synchronized (slot) {
            slot.release();
            assertThat(slot.running()).isEqualTo("scheduled full batch");
            assertThatThrownBy(() -> slot.claim("batch of vertical oven"))
                    .hasMessage("A batch is already running: scheduled full batch");
        }

        scheduled.get(TIMEOUT_S, TimeUnit.SECONDS);
        assertThatThrownBy(() -> slot.claim("batch of vertical oven")).isInstanceOf(BatchAlreadyRunningException.class);
    }

    @Test
    void fetchFeedsUsesConfigurableCron() throws NoSuchMethodException {
        Method method = BatchService.class.getMethod("fetchFeeds");

        Scheduled scheduled = method.getAnnotation(Scheduled.class);

        assertThat(scheduled).isNotNull();
        assertThat(scheduled.cron()).isEqualTo("${feed.indexation.cron:19 13 23 * * ?}");
    }

    /** A batch must read a single referential: the reload runs shortly before it, so long after the previous one. */
    @Test
    void brandReferentialIsReloadedEveryDayShortlyBeforeTheBatch() throws Exception {
        Scheduled reload = BrandService.class.getMethod("reloadReferential").getAnnotation(Scheduled.class);
        Scheduled batch = batchSchedules()[0];
        LocalDateTime midnight = LocalDate.of(2026, 12, 24).atStartOfDay();

        LocalDateTime reloadAt = next(applicationYml().resolveRequiredPlaceholders(reload.cron()), midnight);
        LocalDateTime batchAt = next(applicationYml().resolveRequiredPlaceholders(batch.cron()), midnight);

        assertThat(Duration.between(reloadAt, batchAt)).isBetween(Duration.ofHours(1), Duration.ofHours(4));
        assertThat(next(applicationYml().resolveRequiredPlaceholders(reload.cron()), reloadAt))
                .isEqualTo(reloadAt.plusDays(1));
        assertThat(reload.zone()).isEqualTo(batch.zone());
    }

    private static LocalDateTime next(String cron, LocalDateTime from) {
        return CronExpression.parse(cron).next(from);
    }

    /** The daily start, then the evening one: the annotation is repeated. */
    private static Scheduled[] batchSchedules() throws NoSuchMethodException {
        return BatchService.class.getMethod("scheduledBatch").getAnnotationsByType(Scheduled.class);
    }

    /** {@code application.yml}, under the files of the given profiles. */
    private static StandardEnvironment applicationYml(String... profiles) throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        List<String> files = new ArrayList<>();
        for (String profile : profiles) {
            files.add("application-" + profile + ".yml");
        }
        files.add("application.yml");
        for (String file : files) {
            new YamlPropertySourceLoader().load(file, new ClassPathResource(file))
                    .forEach(environment.getPropertySources()::addLast);
        }
        return environment;
    }
}
