package org.open4goods.api.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mockito;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.api.config.yml.OfferExpiryProperties;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.BatchPause;
import org.open4goods.api.services.BatchService;
import org.open4goods.api.services.DatasourceOfferActivityService;
import org.open4goods.api.services.FeedLineRegistryService;
import org.open4goods.api.services.FeedReadJournalService;
import org.open4goods.api.services.FeedReadSweepService;
import org.open4goods.api.services.OfferExpiryByFeedRead;
import org.open4goods.api.services.store.DataFragmentStoreService;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.price.AggregatedPrice;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.verticals.VerticalsConfigService;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.context.properties.source.MapConfigurationPropertySource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.TaskScheduler;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

import co.elastic.clients.elasticsearch.ElasticsearchClient;

/**
 * GOU-4803: the expiry of offers by feed read is off without configuration, and its three modes bind, including the
 * YAML {@code off} and {@code on} that YAML reads as booleans. The sweep by feed read exists in dry run and on only.
 */
class OfferExpiryConfigTest {

	@TempDir
	Path folder;

	private ApplicationContextRunner runner() {
		return new ApplicationContextRunner().withUserConfiguration(OfferExpiryConfig.class)
				.withBean(FeedReadJournalService.class,
						() -> new FeedReadJournalService(folder.resolve("journal.json"), Clock.systemUTC()))
				.withBean(ProductRepository.class, () -> Mockito.mock(ProductRepository.class))
				.withBean(ElasticsearchClient.class, () -> Mockito.mock(ElasticsearchClient.class));
	}

	/**
	 * GOU-5708: the feed line registry follows the offers in {@code feed.indexation.line-registry: on} only. In off and
	 * measure, an {@code expiresAt} is not honoured, no Elasticsearch client is asked for, the registry says no offer gone
	 * and its check of each minute neither reads nor writes a product, nor asks for the batch service. In on, the batch
	 * service is asked for at this check only (GOU-5871), and nothing is read while a batch runs.
	 */
	@ParameterizedTest
	@EnumSource(FeedIndexingProperties.LineRegistry.class)
	void theLineRegistryFollowsTheOffersInOnOnly(FeedIndexingProperties.LineRegistry mode) {
		ApiProperties properties = new ApiProperties();
		properties.setFeedLineRegistryFolder(folder.resolve("registry").toString());
		FeedIndexingProperties indexing = new FeedIndexingProperties();
		indexing.setLineRegistry(mode);
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), Clock.systemUTC());
		OfferExpiryByFeedRead expiry = new OfferExpiryByFeedRead(Mode.ON, 0.7, journal);
		@SuppressWarnings("unchecked")
		ObjectProvider<ElasticsearchClient> client = Mockito.mock(ObjectProvider.class);
		Mockito.when(client.getObject()).thenReturn(Mockito.mock(ElasticsearchClient.class));

		@SuppressWarnings("unchecked")
		ObjectProvider<BatchService> batch = Mockito.mock(ObjectProvider.class);
		BatchService batchService = Mockito.mock(BatchService.class);
		Mockito.when(batchService.runningBatch()).thenReturn("full batch");
		Mockito.when(batch.getObject()).thenReturn(batchService);

		ProductRepository products = Mockito.mock(ProductRepository.class);
		FeedLineRegistryService registry = new ApiConfig(properties).feedLineRegistryService(indexing, journal,
				new BarcodeValidationService(), products,
				Mockito.mock(VerticalsConfigService.class), Mockito.mock(DataFragmentStoreService.class),
				Mockito.mock(DatasourceOfferActivityService.class), expiry, client, "products", batch);

		boolean on = mode == FeedIndexingProperties.LineRegistry.ON;
		assertThat(expiry.honoursExpiresAt()).isEqualTo(on);
		AggregatedPrice offer = new AggregatedPrice();
		offer.setFeedKey("shop.yml | https://shop.example/feed.csv");
		offer.setTimeStamp(1L);
		offer.setExpiresAt(Long.MAX_VALUE);
		assertThat(expiry.follows(offer)).isEqualTo(on);
		assertThat(registry.isAbsent("shop.yml", 1L, 1L)).isFalse();
		Mockito.verify(client, Mockito.times(on ? 1 : 0)).getObject();
		Mockito.verifyNoInteractions(batch);
		registry.commitWritten();
		Mockito.verifyNoInteractions(products);
		Mockito.verify(batch, Mockito.times(on ? 1 : 0)).getObject();
	}

	/**
	 * GOU-5871: the batch service is built from the feed reads, which hold the feed line registry. The registry asks for
	 * it at its check of each minute only: the context starts, without cycle, and the check then follows the batch.
	 */
	@Test
	void theLineRegistryAndTheBatchServiceThatDependsOnItStartTogether() {
		new ApplicationContextRunner().withUserConfiguration(RegistryHeldByTheBatch.class)
				.withBean(Path.class, () -> folder).run(context -> {
					assertThat(context).hasNotFailed();
					BatchService batchService = context.getBean(BatchService.class);
					Mockito.verify(batchService, Mockito.never()).runningBatch();
					context.getBean(FeedLineRegistryService.class).commitWritten();
					Mockito.verify(batchService).runningBatch();
					Mockito.verifyNoInteractions(context.getBean(ProductRepository.class));
				});
	}

	/** The registry in mode on, as {@link ApiConfig} builds it, and a batch service that needs it to be built. */
	@Configuration
	static class RegistryHeldByTheBatch {

		@Bean
		ProductRepository productRepository() {
			return Mockito.mock(ProductRepository.class);
		}

		@Bean
		ElasticsearchClient elasticsearchClient() {
			return Mockito.mock(ElasticsearchClient.class);
		}

		@Bean
		FeedLineRegistryService feedLineRegistryService(Path folder, ProductRepository products,
				ObjectProvider<ElasticsearchClient> client, ObjectProvider<BatchService> batchService) {
			ApiProperties properties = new ApiProperties();
			properties.setFeedLineRegistryFolder(folder.resolve("registry").toString());
			FeedIndexingProperties indexing = new FeedIndexingProperties();
			indexing.setLineRegistry(FeedIndexingProperties.LineRegistry.ON);
			FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), Clock.systemUTC());
			return new ApiConfig(properties).feedLineRegistryService(indexing, journal, new BarcodeValidationService(),
					products, Mockito.mock(VerticalsConfigService.class), Mockito.mock(DataFragmentStoreService.class),
					Mockito.mock(DatasourceOfferActivityService.class), new OfferExpiryByFeedRead(Mode.ON, 0.7, journal),
					client, "products", batchService);
		}

		@Bean
		BatchService batchService(FeedLineRegistryService registry) {
			BatchService batchService = Mockito.mock(BatchService.class);
			Mockito.when(batchService.runningBatch()).thenReturn("full batch");
			return batchService;
		}
	}

	/** In off nothing runs: no sweep bean, whatever way off is written. */
	@Test
	void theSweepExistsInDryRunAndOnOnly() {
		runner().run(context -> assertThat(context).doesNotHaveBean(FeedReadSweepService.class));
		for (String off : new String[] { "off", "false", "OFF" }) {
			runner().withPropertyValues("api.offer-expiry.by-feed-read=" + off)
					.run(context -> assertThat(context).hasNotFailed().doesNotHaveBean(FeedReadSweepService.class));
		}
		for (String on : new String[] { "dry-run", "on", "true" }) {
			runner().withPropertyValues("api.offer-expiry.by-feed-read=" + on, "api.offer-expiry.sweep-page-size=200")
					.run(context -> assertThat(context).hasSingleBean(FeedReadSweepService.class));
		}
	}

	/**
	 * GOU-4953: the sweep runs on its own thread, the other scheduled methods and the injections keep the shared
	 * scheduler, and the scheduler of the sweep stops with the context.
	 */
	@Test
	void theSweepRunsOnItsOwnThread() {
		BlockingQueue<String> sweepThreads = new LinkedBlockingQueue<>();
		AtomicReference<ThreadPoolTaskScheduler> sweepScheduler = new AtomicReference<>();
		new ApplicationContextRunner().withUserConfiguration(OfferExpiryConfig.class, SharedScheduling.class)
				.withBean(FeedReadJournalService.class,
						() -> new FeedReadJournalService(folder.resolve("journal.json"), Clock.systemUTC()) {
							@Override
							public synchronized void settleReads() {
								sweepThreads.add(Thread.currentThread().getName());
							}
						})
				.withBean(ProductRepository.class, () -> Mockito.mock(ProductRepository.class))
				.withBean(ElasticsearchClient.class, () -> Mockito.mock(ElasticsearchClient.class))
				.withPropertyValues("api.offer-expiry.by-feed-read=dry-run", "api.offer-expiry.sweep-interval=PT0.05S")
				.run(context -> {
					assertThat(sweepThreads.poll(20, TimeUnit.SECONDS)).isEqualTo("feed-read-sweep-1");
					assertThat(context.getBean(SharedScheduling.class).threads.poll(20, TimeUnit.SECONDS)).startsWith("shared-");
					assertThat(context.getBean(TaskScheduler.class)).isSameAs(context.getBean("threadPoolTaskScheduler"));
					sweepScheduler.set(context.getBean(FeedReadSweepService.SCHEDULER, ThreadPoolTaskScheduler.class));
				});
		assertThat(sweepScheduler.get().getScheduledThreadPoolExecutor().isTerminated()).isTrue();
	}

	/** GOU-5871: the pause follows the batch of the batch service, asked for at the first check only (no cycle). */
	@Test
	void thePauseFollowsTheBatchService() {
		BatchService batchService = Mockito.mock(BatchService.class);
		Mockito.when(batchService.runningBatch()).thenReturn("full batch", (String) null);
		AtomicInteger created = new AtomicInteger();
		runner().withPropertyValues("api.offer-expiry.by-feed-read=on")
				.withBean(BatchService.class, () -> {
					created.incrementAndGet();
					return batchService;
				}, definition -> definition.setLazyInit(true)).run(context -> {
					assertThat(context).hasSingleBean(FeedReadSweepService.class);
					assertThat(created).hasValue(0);
					AtomicInteger checks = new AtomicInteger();
					assertThat(context.getBean(BatchPause.class).awaitNoBatch("Sweep", () -> false, checks::incrementAndGet))
							.isPositive();
					assertThat(checks).hasValue(1);
				});
	}

	/** GOU-4953: an unreadable measure starts empty, is kept aside, and never prevents the api from starting. */
	@ParameterizedTest
	@ValueSource(strings = { "", "{\"groups\": [{\"lastSweep\"", "[]" })
	void anUnreadableMeasureStartsEmpty(String content) throws Exception {
		Path measure = folder.resolve("offer-expiry-measure.json");
		Files.writeString(measure, content);

		runner().withPropertyValues("api.offer-expiry.by-feed-read=dry-run").run(context -> {
			assertThat(context).hasNotFailed();
			assertThat(context.getBean(FeedReadSweepService.class).report()).isEmpty();
		});

		assertThat(measure).doesNotExist();
		assertThat(folder.toFile().list()).singleElement().asString().startsWith("offer-expiry-measure.json.corrupt-");
	}

	/** The shared scheduler of the api, with a scheduled method that names no scheduler. */
	@Configuration
	@EnableScheduling
	static class SharedScheduling {

		final BlockingQueue<String> threads = new LinkedBlockingQueue<>();

		@Bean
		TaskScheduler threadPoolTaskScheduler() {
			ThreadPoolTaskScheduler scheduler = new ThreadPoolTaskScheduler();
			scheduler.setThreadNamePrefix("shared-");
			return scheduler;
		}

		@Scheduled(fixedDelay = 50)
		void other() {
			threads.add(Thread.currentThread().getName());
		}
	}

	@Test
	void offWithoutConfiguration() {
		runner().run(context -> {
			assertThat(context.getBean(OfferExpiryProperties.class).getByFeedRead()).isEqualTo(Mode.OFF);
			assertThat(context.getBean(OfferExpiryProperties.class).getMinVolumeRatio()).isEqualTo(0.7);
			assertThat(context.getBean(OfferExpiryProperties.class).getSettleTimeout()).isEqualTo(Duration.ofHours(6));
			assertThat(context.getBean(OfferExpiryProperties.class).getSweepInterval()).isEqualTo(Duration.ofMinutes(5));
			assertThat(context.getBean(OfferExpiryProperties.class).getSweepDelay()).isEqualTo(Duration.ofMinutes(5));
			assertThat(context.getBean(OfferExpiryProperties.class).getSweepPageSize()).isEqualTo(500);
			assertThat(context.getBean(OfferExpiryByFeedRead.class).storesOfferPerFeed()).isFalse();
		});
	}

	@Test
	void dryRunStoresOneOfferPerFeed() {
		runner().withPropertyValues("api.offer-expiry.by-feed-read=dry-run", "api.offer-expiry.min-volume-ratio=0.8")
				.run(context -> {
					assertThat(context.getBean(OfferExpiryProperties.class).getByFeedRead()).isEqualTo(Mode.DRY_RUN);
					assertThat(context.getBean(OfferExpiryProperties.class).getMinVolumeRatio()).isEqualTo(0.8);
					assertThat(context.getBean(OfferExpiryByFeedRead.class).storesOfferPerFeed()).isTrue();
				});
	}

	@Test
	void yamlBooleansBindAsOffAndOn() {
		assertThat(bind(Boolean.FALSE)).isEqualTo(Mode.OFF);
		assertThat(bind(Boolean.TRUE)).isEqualTo(Mode.ON);
		assertThat(bind("on")).isEqualTo(Mode.ON);
		assertThat(bind("dry-run")).isEqualTo(Mode.DRY_RUN);
	}

	private static Mode bind(Object value) {
		Binder binder = new Binder(new MapConfigurationPropertySource(Map.of("api.offer-expiry.by-feed-read", value)));
		return binder.bind("api.offer-expiry", OfferExpiryProperties.class).get().getByFeedRead();
	}
}
