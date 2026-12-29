package org.open4goods.api.services.store;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.net.ConnectException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.locks.LockSupport;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.LongStream;
import java.util.stream.Stream;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.mockito.stubbing.Answer;
import org.open4goods.api.services.AggregationFacadeService;
import org.open4goods.api.services.DatasourceOfferActivityService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.StandardiserService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.product.Product;
import org.open4goods.model.product.ProductPartialUpdateField;
import org.open4goods.model.product.ProductPartialUpdateHolder;
import org.open4goods.services.productrepository.config.IndexationConfig;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.support.AbstractApplicationContext;
import org.springframework.context.support.DefaultLifecycleProcessor;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.data.elasticsearch.BulkFailureException;
import org.springframework.data.elasticsearch.BulkFailureException.FailureDetails;
import org.springframework.data.elasticsearch.core.ElasticsearchOperations;
import org.springframework.data.elasticsearch.core.MultiGetItem;
import org.springframework.data.elasticsearch.core.mapping.IndexCoordinates;
import org.springframework.data.elasticsearch.core.query.IndexQuery;
import org.springframework.data.elasticsearch.core.query.Query;
import org.springframework.data.elasticsearch.core.query.UpdateQuery;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * GOU-5092: the stop of a real Spring context empties the indexation queues, on the workers of the api and a scripted
 * Elasticsearch.
 */
@Timeout(60)
class IndexationShutdownTest {

	private static final int FRAGMENTS = 25;

	private static final Duration LONG = Duration.ofSeconds(30);

	private final ElasticsearchOperations elasticsearch = mock(ElasticsearchOperations.class);

	/** Ids written, then the beans destroyed, in order. */
	private final List<String> events = Collections.synchronizedList(new ArrayList<>());

	/** Holds the answers of Elasticsearch, so that the queues are not empty when the context closes. */
	private final CountDownLatch answers = new CountDownLatch(1);

	/** Stops told to the feed read journal as having lost nothing (GOU-5539). */
	private final AtomicInteger stopsWithoutLoss = new AtomicInteger();

	private final Logger logger = (Logger) LoggerFactory.getLogger(IndexationShutdown.class);

	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

	private final IndexationConfig config = new IndexationConfig();

	private ProductRepository repository;

	private DataFragmentStoreService fragments;

	@BeforeEach
	void setUp() {
		logs.start();
		logger.addAppender(logs);
		config.setProductWorkers(1);
		config.setPartialProductWorkers(1);
		config.setDataFragmentworkers(1);
		config.setProductsbulkPageSize(10);
		config.setPartialProductsbulkPageSize(10);
		config.setDataFragmentBulkPageSize(10);
		when(elasticsearch.getIndexCoordinatesFor(Product.class)).thenReturn(IndexCoordinates.of(Product.DEFAULT_REPO));
		when(elasticsearch.multiGet(any(Query.class), eq(Product.class), any(IndexCoordinates.class))).thenAnswer(call -> {
			answers.await();
			return call.getArgument(0, Query.class).getIds().stream().map(id -> MultiGetItem.<Product>of(null, null)).toList();
		});
		when(elasticsearch.bulkIndex(anyList(), any(IndexCoordinates.class))).thenAnswer(call -> {
			answers.await();
			call.<List<IndexQuery>>getArgument(0).forEach(query -> events.add("full " + query.getId()));
			return List.of();
		});
		doAnswer(call -> {
			answers.await();
			call.<List<UpdateQuery>>getArgument(0).forEach(query -> events.add("partial " + query.getId()));
			return null;
		}).when(elasticsearch).bulkUpdate(anyList(), any(IndexCoordinates.class));
	}

	@AfterEach
	void tearDown() {
		answers.countDown();
		logger.detachAppender(logs);
	}

	/** Criterion 1, with a phase timeout of Spring far below the time the queues need. */
	@Test
	void everyQueuedElementIsWrittenBeforeAnyBeanIsDestroyed() throws Exception {
		AbstractApplicationContext context = context(LONG);
		queue();
		Thread closing = close(context);
		// Closed while Elasticsearch still answers nothing: Spring must not go on without the queues
		Thread.sleep(500);
		assertThat(events).isEmpty();
		answers.countDown();
		closing.join();

		List<String> expected = new ArrayList<>();
		LongStream.rangeClosed(1, 35).forEach(id -> expected.add("full " + id));
		LongStream.rangeClosed(101, 135).forEach(id -> expected.add("partial " + id));
		IntStream.range(0, FRAGMENTS).forEach(i -> expected.add("full " + gtin(i)));
		assertThat(events.subList(0, expected.size())).containsExactlyInAnyOrderElementsOf(expected);
		assertThat(events.subList(expected.size(), events.size()))
				.containsExactlyInAnyOrder("feed readers destroyed", "Elasticsearch client destroyed");
		assertThat(levels()).doesNotContain(Level.ERROR, Level.WARN);
		assertThat(stopsWithoutLoss).hasValue(1);
	}

	/** Criterion 2: the workers empty the queues in errors, each lost element is counted. */
	@Test
	void anUnreachableElasticsearchIsCountedAsLost() throws Exception {
		RuntimeException down = new DataAccessResourceFailureException("down", new ConnectException("Connection refused"));
		when(elasticsearch.multiGet(any(Query.class), eq(Product.class), any(IndexCoordinates.class))).thenAnswer(failing(down));
		when(elasticsearch.bulkIndex(anyList(), any(IndexCoordinates.class))).thenAnswer(failing(down));
		// Elasticsearch refuses the odd ids only: 18 of the 35 partial products
		doAnswer(call -> {
			answers.await();
			throw new BulkFailureException("refused", call.<List<UpdateQuery>>getArgument(0).stream().map(UpdateQuery::getId)
					.filter(id -> Long.parseLong(id) % 2 == 1)
					.collect(Collectors.toMap(id -> id, id -> new FailureDetails(429, "busy"))));
		}).when(elasticsearch).bulkUpdate(anyList(), any(IndexCoordinates.class));
		AbstractApplicationContext context = context(LONG);
		queue();
		Thread closing = close(context);
		IndexationShutdown shutdown = context.getBean(IndexationShutdown.class);
		await().atMost(LONG).until(() -> !shutdown.isRunning() && closing.getState() == Thread.State.TIMED_WAITING);
		answers.countDown();
		closing.join();

		assertThat(errors()).containsExactly(
				"Api shutdown: 25 elements of the data fragments queue lost, 0 not handled in time (limit of PT30S for all the queues) and 25 in error",
				"Api shutdown: 35 elements of the full products queue lost, 0 not handled in time (limit of PT30S for all the queues) and 35 in error",
				"Api shutdown: 18 elements of the partial products queue lost, 0 not handled in time (limit of PT30S for all the queues) and 18 in error");
		assertThat(fragments.lostSince("shop.yml | feed", 1_000L)).isTrue();
		assertThat(stopsWithoutLoss).hasValue(0);
	}

	/** Criterion 2: Elasticsearch never answers. The batches held by the workers are counted too. */
	@Test
	void aSilentElasticsearchDoesNotHoldTheStopBeyondItsLimit() throws Exception {
		AbstractApplicationContext context = context(Duration.ofMillis(1_200));
		queue();
		long start = System.nanoTime();
		context.close();

		assertThat(Duration.ofNanos(System.nanoTime() - start)).isBetween(Duration.ofMillis(1_000), Duration.ofSeconds(4));
		assertThat(errors()).hasSize(3);
		assertThat(errors().get(0)).startsWith("Api shutdown: 25 elements of the data fragments queue lost, 25 not handled in time");
		assertThat(errors().get(1)).startsWith("Api shutdown: 35 elements of the full products queue lost, 35 not handled in time");
		assertThat(errors().get(2)).startsWith("Api shutdown: 35 elements of the partial products queue lost, 35 not handled in time");
		// Dropped fragments are never settled: no offer expires from their read
		assertThat(fragments.aggregatedThrough()).isLessThan(fragments.queuedFragments());
		assertThat(stopsWithoutLoss).hasValue(0);
	}

	/** Producers blocked on a full queue are released by its closing, and what they still add is refused. */
	@Test
	void aProducerBlockedOnAFullQueueDoesNotBlockTheStop() throws Exception {
		config.setProductsQueueMaxSize(5);
		config.setDatafragmentQueueMaxSize(5);
		AbstractApplicationContext context = context(Duration.ofMillis(900));
		Thread batch = new Thread(() -> repository.addToFullindexationQueue(LongStream.rangeClosed(1, 40).mapToObj(Product::new).toList()));
		Thread feed = new Thread(() -> IntStream.range(0, 40).forEach(i -> fragments.enqueue(fragment(i))));
		Stream.of(batch, feed).forEach(Thread::start);
		await().atMost(LONG).until(() -> batch.getState() == Thread.State.WAITING
				&& feed.getState() == Thread.State.WAITING);

		context.close();
		batch.join(5_000);
		feed.join(5_000);

		assertThat(List.of(batch, feed)).noneMatch(Thread::isAlive);
		assertThat(fragments.getQueue()).isEmpty();
		assertThat(repository.getFullProductQueue()).isEmpty();
		assertThat(levels()).contains(Level.WARN);
		assertThat(fragments.lostSince("shop.yml | feed", 1_000L)).isTrue();
	}

	/** The scheduled task in progress ends first: every product it queues while the context closes is written. */
	@Test
	void aScheduledTaskEndingInItsPhaseTimeoutLosesNothing() throws Exception {
		answers.countDown();
		AbstractApplicationContext context = context(LONG, LONG.toMillis());
		CountDownLatch ended = scheduleProductsDuringTheClose(context);

		context.close();

		assertThat(ended.getCount()).isZero();
		assertThat(events).filteredOn(event -> event.startsWith("full")).containsExactlyElementsOf(
				LongStream.rangeClosed(1, 20).mapToObj(id -> "full " + id).toList());
		assertThat(events).endsWith("Elasticsearch client destroyed");
		assertThat(levels()).doesNotContain(Level.ERROR, Level.WARN);
	}

	/** The wait for the scheduled tasks is bounded by the phase timeout of Spring: beyond it, the queues refuse. */
	@Test
	void aScheduledTaskLongerThanItsPhaseTimeoutIsRefused() throws Exception {
		answers.countDown();
		AbstractApplicationContext context = context(LONG, 1);
		CountDownLatch ended = scheduleProductsDuringTheClose(context);

		context.close();

		assertThat(ended.await(10, TimeUnit.SECONDS)).isTrue();
		assertThat(events).filteredOn(event -> event.startsWith("full")).hasSizeLessThan(20);
	}

	/** Runs a task of the scheduler that queues the products 1 to 20, one every 25 ms, once the context closes. */
	private CountDownLatch scheduleProductsDuringTheClose(AbstractApplicationContext context) throws InterruptedException {
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch ended = new CountDownLatch(1);
		context.getBean(ThreadPoolTaskScheduler.class).schedule(() -> {
			started.countDown();
			await().atMost(LONG).until(context::isClosed);
			LongStream.rangeClosed(1, 20).forEach(id -> {
				LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(25));
				repository.addToFullindexationQueue(List.of(new Product(id)));
			});
			ended.countDown();
		}, Instant.now());
		assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
		return ended;
	}

	/** Criterion 3: no wait for empty queues, idle workers (pause of 4 s) included, nor without queue (front-api, ui). */
	@Test
	void emptyQueuesDoNotDelayTheStop() {
		AbstractApplicationContext api = context(LONG);
		AnnotationConfigApplicationContext reader = new AnnotationConfigApplicationContext();
		ProductRepository withoutQueue = new ProductRepository(elasticsearch, List.of());
		reader.registerBean(ProductRepository.class, () -> withoutQueue);
		reader.refresh();

		for (AbstractApplicationContext context : List.of(api, reader)) {
			long start = System.nanoTime();
			context.close();
			assertThat(Duration.ofNanos(System.nanoTime() - start)).isLessThan(Duration.ofSeconds(1));
		}
		assertThat(withoutQueue.stopIndexation(LONG)).isEmpty();
		assertThat(levels()).doesNotContain(Level.ERROR, Level.WARN);
	}

	private Answer<Object> failing(RuntimeException error) {
		return call -> {
			answers.await();
			throw error;
		};
	}

	private void queue() {
		repository.addToFullindexationQueue(LongStream.rangeClosed(1, 35).mapToObj(Product::new).toList());
		repository.addToPartialIndexationQueue(LongStream.rangeClosed(101, 135).mapToObj(id -> {
			ProductPartialUpdateHolder partial = new ProductPartialUpdateHolder(id, null);
			partial.addChange(ProductPartialUpdateField.OFFERS_COUNT, 1);
			return partial;
		}).toList());
		IntStream.range(0, FRAGMENTS).forEach(i -> fragments.enqueue(fragment(i)));
	}

	/** The indexation beans of the api, wired as in ApiConfig, with a scheduler and the beans that must outlive them. */
	private AbstractApplicationContext context(Duration timeout) {
		return context(timeout, 1);
	}

	/** @param phaseTimeoutMs {@code spring.lifecycle.timeout-per-shutdown-phase} */
	private AbstractApplicationContext context(Duration timeout, long phaseTimeoutMs) {
		AnnotationConfigApplicationContext context = new AnnotationConfigApplicationContext();
		context.registerBean("lifecycleProcessor", DefaultLifecycleProcessor.class, () -> {
			DefaultLifecycleProcessor processor = new DefaultLifecycleProcessor();
			processor.setTimeoutPerShutdownPhase(phaseTimeoutMs);
			return processor;
		});
		context.registerBean(ThreadPoolTaskScheduler.class, ThreadPoolTaskScheduler::new);
		context.registerBean("elasticsearchClient", DisposableBean.class, () -> () -> events.add("Elasticsearch client destroyed"));
		context.registerBean(ProductRepository.class, () -> new ProductRepository(config, elasticsearch));
		context.registerBean(DataFragmentStoreService.class, () -> new DataFragmentStoreService(mock(StandardiserService.class),
				aggregation(), context.getBean(ProductRepository.class), new BarcodeValidationService(), config,
				mock(DatasourceOfferActivityService.class)));
		context.registerBean("feedReaders", DisposableBean.class, () -> () -> events.add("feed readers destroyed"));
		context.registerBean(IndexationShutdown.class, () -> new IndexationShutdown(
				context.getBean(DataFragmentStoreService.class), context.getBean(ProductRepository.class), timeout,
				stopsWithoutLoss::incrementAndGet));
		context.refresh();
		repository = context.getBean(ProductRepository.class);
		fragments = context.getBean(DataFragmentStoreService.class);
		return context;
	}

	private static AggregationFacadeService aggregation() {
		AggregationFacadeService aggregation = mock(AggregationFacadeService.class);
		try {
			when(aggregation.updateOne(any(), any())).thenAnswer(call -> {
				Product product = call.getArgument(1);
				product.setId(Long.valueOf(call.<DataFragment>getArgument(0).gtin()));
				return product;
			});
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
		return aggregation;
	}

	private static Thread close(AbstractApplicationContext context) {
		Thread closing = new Thread(context::close);
		closing.start();
		return closing;
	}

	private static DataFragment fragment(int i) {
		DataFragment fragment = new DataFragment();
		fragment.setUrl("https://shop.example/" + i);
		fragment.setDatasourceName("shop.example");
		fragment.setFeedKey("shop.yml | feed");
		fragment.setLastIndexationDate(1_000L);
		fragment.addReferentielAttribute(ReferentielKey.GTIN, gtin(i));
		fragment.setFragmentHashCode(42);
		return fragment;
	}

	/** A valid EAN-13. */
	private static String gtin(int i) {
		String digits = String.valueOf(733339414000L + i);
		int sum = IntStream.range(0, 12).map(at -> (digits.charAt(at) - '0') * (at % 2 == 0 ? 1 : 3)).sum();
		return digits + (10 - sum % 10) % 10;
	}

	private List<Level> levels() {
		return logs.list.stream().map(ILoggingEvent::getLevel).toList();
	}

	private List<String> errors() {
		return logs.list.stream().filter(event -> event.getLevel() == Level.ERROR).map(ILoggingEvent::getFormattedMessage).toList();
	}
}
