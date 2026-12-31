package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.lang.reflect.Method;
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
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.InOrder;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.brand.service.BrandService;
import org.open4goods.model.product.Product;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.productrepository.workers.IndexationQueue;
import org.open4goods.services.productrepository.workers.IndexationRejections;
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
        service.setBatchRunningMarker(recordedMarker());
        answerOfTv(new VerticalOutcome("Batch of vertical tv : end", null, List.of()));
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
        Scheduled scheduled = BatchService.class.getMethod("scheduledBatch").getAnnotation(Scheduled.class);

        assertThat(scheduled.cron()).isEqualTo("${batch.cron:0 0 13 * * ?}");
    }

    /** The marker is taken before the end of the first batch: no deployment restarts the api between the two. */
    @Test
    void scheduledBatchWaitsForTheVerticalThenRuns() throws Exception {
        Future<?> vertical = threads.submit(() -> service.batch(tv));
        assertThat(verticalStarted.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
        Future<?> scheduled = threads.submit(service::scheduledBatch);
        assertThat(waiting.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();

        verify(service, never()).runAllVerticals();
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

        repository.index(new Product(5L));
        queue.done(beforeTheBatch, 0);
        if (failed) {
            assertThatThrownBy(() -> batch.get(TIMEOUT_S, TimeUnit.SECONDS)).hasRootCauseMessage("vertical failed");
        } else {
            batch.get(TIMEOUT_S, TimeUnit.SECONDS);
        }
        assertThat(events).containsExactly("marker+", "tv end", "marker-");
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
        service.setBatchRunningMarker(recordedMarker());
        doAnswer(call -> {
            verticalStarted.countDown();
            assertThat(endOfVertical.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
            repository.addToFullindexationQueue(List.of(new Product(2L), new Product(3L)));
            events.add("tv end");
            if (failed) {
                throw new IllegalStateException("vertical failed");
            }
            return new VerticalOutcome("Batch of vertical tv : end", null, List.of());
        }).when(service).runVertical(tv);
        return repository;
    }

    /** GOU-5867: the place and the marker are taken when the call returns, and free when the final state is read. */
    @Test
    void theBatchOnDemandHoldsThePlaceAndTheMarkerUntilItsFinalState() throws Exception {
        answerOfTv(new VerticalOutcome("Batch of vertical tv : end in 1 s", null, List.of()));

        OnDemandBatchStatus started = service.startBatch(tv, false);

        assertThat(events).startsWith("marker+");
        assertThat(started.state()).isEqualTo(OnDemandBatchStatus.State.RUNNING);
        assertThat(started.runId()).isNotBlank();
        assertThat(service.getOnDemandStatus()).isSameAs(started);
        assertThat(service.runningBatch()).isEqualTo("batch of vertical tv");
        VerticalConfig oven = new VerticalConfig();
        oven.setId("oven");
        assertThatThrownBy(() -> service.startBatch(oven, false)).isInstanceOf(BatchAlreadyRunningException.class)
                .hasMessage("A batch is already running: batch of vertical tv");
        assertThatThrownBy(service::batch).isInstanceOf(BatchAlreadyRunningException.class);
        assertThat(service.getOnDemandStatus()).as("a refused batch leaves no trace").isSameAs(started);
        assertThat(verticalStarted.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
        assertThat(events).containsExactly("marker+", "tv start");

        endOfVertical.countDown();
        OnDemandBatchStatus ended = endOfOnDemandBatch();

        assertThat(events).containsExactly("marker+", "tv start", "tv end", "marker-");
        assertThat(service.runningBatch()).isNull();
        assertThat(ended.state()).isEqualTo(OnDemandBatchStatus.State.COMPLETED);
        assertThat(ended.runId()).isEqualTo(started.runId());
        assertThat(ended.vertical()).isEqualTo("tv");
        assertThat(ended.startedAt()).isEqualTo(started.startedAt());
        assertThat(ended.finishedAt()).isAfterOrEqualTo(ended.startedAt());
        assertThat(ended.durationSeconds()).isNotNegative();
        assertThat(ended.rejected()).isZero();
        assertThat(ended.endLine()).isEqualTo("Batch of vertical tv : end in 1 s");
        assertThat(ended.error()).isNull();
        assertThat(service.startBatch(tv, false).runId()).isNotEqualTo(started.runId());
        assertThat(endOfOnDemandBatch().state()).isEqualTo(OnDemandBatchStatus.State.COMPLETED);
    }

    /** The daily batch waits for a batch on demand too, and a complete batch is named by the status. */
    @Test
    void theScheduledBatchWaitsForTheBatchOnDemand() throws Exception {
        answerOfTv(new VerticalOutcome("end", null, List.of()));
        CountDownLatch endOfFull = new CountDownLatch(1);
        doAnswer(call -> endOfFull.await(TIMEOUT_S, TimeUnit.SECONDS)).when(service).runAllVerticals();
        service.startBatch(tv, false);
        Future<?> scheduled = threads.submit(service::scheduledBatch);
        assertThat(waiting.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();

        endOfVertical.countDown();

        assertThat(endOfOnDemandBatch().state()).isEqualTo(OnDemandBatchStatus.State.COMPLETED);
        assertThat(service.runningBatch()).isEqualTo("scheduled full batch");
        endOfFull.countDown();
        scheduled.get(TIMEOUT_S, TimeUnit.SECONDS);
        assertThat(service.runningBatch()).isNull();
    }

    @Test
    void aFailedBatchOnDemandReleasesThePlaceAndTheMarker() {
        doThrow(new IllegalStateException("vertical failed")).when(service).runVertical(tv);

        service.startBatch(tv, false);
        OnDemandBatchStatus ended = endOfOnDemandBatch();

        assertThat(ended.state()).isEqualTo(OnDemandBatchStatus.State.FAILED);
        assertThat(ended.error()).contains("vertical failed");
        assertThat(ended.endLine()).isNull();
        assertThat(events).containsExactly("marker+", "marker-");
        assertThat(service.runningBatch()).isNull();
    }

    @Test
    void aBatchOnDemandRefusedByItsExecutorLeavesNoTrace() {
        OnDemandBatchStatus before = service.getOnDemandStatus();
        service.onDemandExecutor.shutdown();

        assertThatThrownBy(() -> service.startBatch(tv, false)).isInstanceOf(RejectedExecutionException.class);

        assertThat(before.state()).isEqualTo(OnDemandBatchStatus.State.IDLE);
        assertThat(service.getOnDemandStatus()).isSameAs(before);
        assertThat(events).containsExactly("marker+", "marker-");
        assertThat(service.runningBatch()).isNull();
    }

    /** The final state comes after the write of the products, and gives those Elasticsearch refused. */
    @Test
    void theFinalStateWaitsForTheProductsOfTheBatchAndCountsTheRefusedOnes() throws Exception {
        ProductRepository repository = queueingBatch(Duration.ofSeconds(TIMEOUT_S), false);
        IndexationQueue<Product> queue = repository.getFullProductQueue();
        endOfVertical.countDown();
        service.startBatch(tv, false);
        await().atMost(Duration.ofSeconds(TIMEOUT_S)).until(() -> queue.size() == 3);
        IndexationQueue.Batch<Product> products = queue.take(3, 0);
        Thread.sleep(200);

        assertThat(service.getOnDemandStatus().state()).isEqualTo(OnDemandBatchStatus.State.RUNNING);
        assertThat(events).containsExactly("marker+", "tv end");

        repository.getFullIndexationRejections().record(2, new IllegalStateException("refused"));
        queue.done(products, 2);

        OnDemandBatchStatus ended = endOfOnDemandBatch();
        assertThat(ended.state()).isEqualTo(OnDemandBatchStatus.State.COMPLETED);
        assertThat(ended.rejected()).isEqualTo(2);
    }

    @Test
    void aBatchOnDemandWhoseProductsAreNotWrittenInTimeHasFailed() {
        queueingBatch(Duration.ofMillis(100), false);
        endOfVertical.countDown();

        service.startBatch(tv, false);
        OnDemandBatchStatus ended = endOfOnDemandBatch();

        assertThat(ended.state()).isEqualTo(OnDemandBatchStatus.State.FAILED);
        assertThat(ended.error()).startsWith("up to 3 products queued before its end are not written");
        assertThat(ended.endLine()).isEqualTo("Batch of vertical tv : end");
        assertThat(events).endsWith("marker-");
    }

    /** The batch loads its products by a search: the EPREL ones must be written, then visible, before it. */
    @Test
    void theEprelReplayIsWrittenAndVisibleBeforeTheBatch() throws Exception {
        ProductRepository repository = mock(ProductRepository.class);
        CompletionFacadeService completion = replayingBatch(repository);
        endOfVertical.countDown();

        OnDemandBatchStatus started = service.startBatch(tv, true);
        OnDemandBatchStatus ended = endOfOnDemandBatch();

        assertThat(started.eprelReplay()).isTrue();
        assertThat(ended.state()).isEqualTo(OnDemandBatchStatus.State.COMPLETED);
        List<Product> offered = List.of(offered(1L));
        InOrder order = inOrder(completion, repository, service);
        order.verify(completion).replayEprel(offered, tv);
        order.verify(repository).newerOfferStates(eq(offered), any());
        order.verify(repository).addToFullindexationQueue(offered);
        order.verify(repository).awaitQueuedProductsWritten(any());
        order.verify(repository).refreshVertical("tv");
        order.verify(service).runVertical(tv);
        assertThat(events).containsExactly("marker+", "tv start", "tv end", "marker-");
    }

    @ParameterizedTest
    @ValueSource(strings = { "search", "write", "refusal", "refresh" })
    void aFailedEprelReplayStartsNoBatch(String failure) throws Exception {
        ProductRepository repository = mock(ProductRepository.class);
        CompletionFacadeService completion = replayingBatch(repository);
        switch (failure) {
            case "search" -> doThrow(new IllegalStateException("EPREL down")).when(completion).replayEprel(any(), any());
            case "write" -> when(repository.awaitQueuedProductsWritten(any())).thenReturn(1L, 0L);
            case "refusal" -> {
                IndexationRejections rejections = new IndexationRejections();
                rejections.record(4, new IllegalStateException("before the replay"));
                when(repository.getFullIndexationRejections()).thenReturn(rejections);
                doAnswer(call -> {
                    rejections.record(1, new IllegalStateException("refused"));
                    return null;
                }).when(repository).addToFullindexationQueue(any());
            }
            default -> doThrow(new IllegalStateException("no refresh")).when(repository).refreshVertical("tv");
        }

        service.startBatch(tv, true);
        OnDemandBatchStatus ended = endOfOnDemandBatch();

        assertThat(ended.state()).isEqualTo(OnDemandBatchStatus.State.FAILED);
        assertThat(ended.error()).contains(switch (failure) {
            case "search" -> "EPREL down";
            case "write" -> "up to 1 products queued before its end are not written";
            case "refusal" -> "1 products rejected by Elasticsearch";
            default -> "no refresh";
        });
        verify(service, never()).runVertical(any());
        verify(repository, times("search".equals(failure) ? 0 : 1)).addToFullindexationQueue(any());
        assertThat(events).containsExactly("marker+", "marker-");
        assertThat(service.runningBatch()).isNull();
    }

    /** A vertical of two products, one without offers, on a service whose EPREL replay and batch are recorded. */
    private CompletionFacadeService replayingBatch(ProductRepository repository) {
        when(repository.getProductsMatchingVerticalId(tv)).thenReturn(Stream.of(offered(1L), new Product(2L)));
        CompletionFacadeService completion = mock(CompletionFacadeService.class);
        service = spy(new BatchService(null, completion, mock(VerticalsConfigService.class), repository, null, null, null,
                null, null));
        service.setBatchRunningMarker(recordedMarker());
        answerOfTv(new VerticalOutcome("Batch of vertical tv : end", null, List.of()));
        return completion;
    }

    private static Product offered(long id) {
        Product product = new Product(id);
        product.setOffersCount(1);
        return product;
    }

    /** The batch of the vertical, held until {@link #endOfVertical}, with this outcome. */
    private void answerOfTv(VerticalOutcome outcome) {
        doAnswer(call -> {
            events.add("tv start");
            verticalStarted.countDown();
            assertThat(endOfVertical.await(TIMEOUT_S, TimeUnit.SECONDS)).isTrue();
            events.add("tv end");
            return outcome;
        }).when(service).runVertical(tv);
    }

    private OnDemandBatchStatus endOfOnDemandBatch() {
        return await().atMost(Duration.ofSeconds(TIMEOUT_S)).until(service::getOnDemandStatus,
                status -> status.state() != OnDemandBatchStatus.State.RUNNING);
    }

    private BatchRunningMarker recordedMarker() {
        BatchRunningMarker marker = mock(BatchRunningMarker.class);
        doAnswer(call -> events.add("marker+")).when(marker).begin();
        doAnswer(call -> events.add("marker-")).when(marker).end();
        return marker;
    }

    @Test
    void aFailedBatchLetsTheNextOneStart() {
        doThrow(new IllegalStateException("vertical failed")).when(service).runVertical(any());
        doThrow(new IllegalStateException("full failed")).when(service).runAllVerticals();

        assertThatThrownBy(() -> service.batch(tv)).hasMessage("vertical failed");
        assertThatThrownBy(service::batch).hasMessage("full failed");
        assertThatThrownBy(service::scheduledBatch).hasMessage("full failed");
        assertThatThrownBy(() -> service.batch(tv)).hasMessage("vertical failed");
    }

    /** The place just released goes to the waiting batch: requests in a row never delay the daily batch. */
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
        Scheduled batch = BatchService.class.getMethod("scheduledBatch").getAnnotation(Scheduled.class);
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

    private static StandardEnvironment applicationYml() throws IOException {
        StandardEnvironment environment = new StandardEnvironment();
        new YamlPropertySourceLoader().load("application.yml", new ClassPathResource("application.yml"))
                .forEach(environment.getPropertySources()::addLast);
        return environment;
    }
}
