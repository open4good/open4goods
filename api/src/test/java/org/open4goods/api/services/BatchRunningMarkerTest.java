package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;

import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.ApiProperties;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.model.vertical.VerticalConfig;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.service.DataFragmentCompletionService;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.productrepository.services.ProductRepository;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.open4goods.verticals.VerticalsConfigService;
import org.slf4j.LoggerFactory;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

import com.sun.net.httpserver.HttpServer;

/**
 * Marker read by the deployments to postpone the api restart during a batch, complete or of one vertical (GOU-2106).
 */
class BatchRunningMarkerTest {

	@TempDir
	Path dir;

	@Test
	void writesPidAndStartThenDeletesTheMarker() throws Exception {
		Path file = dir.resolve("run/api-batch.marker");
		BatchRunningMarker marker = new BatchRunningMarker(file.toString());

		marker.begin();

		assertThat(Files.readAllLines(file)).hasSize(2)
				.contains("pid=" + ProcessHandle.current().pid())
				.anyMatch(line -> line.startsWith("started="));
		assertThat(dir.resolve("run/api-batch.marker.tmp")).doesNotExist();

		marker.end();

		assertThat(file).doesNotExist();
	}

	@Test
	void keepsTheMarkerUntilTheLastOverlappingBatchEnds() {
		Path file = dir.resolve("api-batch.marker");
		BatchRunningMarker marker = new BatchRunningMarker(file.toString());

		marker.begin();
		marker.begin();
		marker.end();

		assertThat(file).exists();

		marker.end();

		assertThat(file).doesNotExist();
	}

	@Test
	void blankPathDisablesTheMarker() {
		BatchRunningMarker marker = new BatchRunningMarker(" ");

		marker.begin();
		marker.end();

		assertThat(marker.getFile()).isNull();
	}

	@Test
	void anUnwritablePathNeverFailsTheBatch() throws Exception {
		Path notADirectory = Files.writeString(dir.resolve("file"), "x");
		BatchRunningMarker marker = new BatchRunningMarker(notADirectory.resolve("api-batch.marker").toString());

		marker.begin();
		marker.end();

		assertThat(notADirectory).hasContent("x");
	}

	@Test
	void fullBatchHoldsTheMarkerAndRemovesItEvenOnFailure() {
		Path file = dir.resolve("api-batch.marker");
		VerticalConfig tv = new VerticalConfig();
		tv.setId("tv");
		VerticalsConfigService verticals = mock(VerticalsConfigService.class);
		when(verticals.getConfigsWithoutDefault()).thenReturn(List.of(tv));
		ApiProperties properties = mock(ApiProperties.class);
		when(properties.getBatchRunningMarker()).thenReturn(file.toString());
		BatchService service = spy(new BatchService(null, null, verticals, mock(ProductRepository.class), null, null,
				null, null, properties));

		List<Boolean> presentDuringVertical = new ArrayList<>();
		doAnswer(invocation -> {
			presentDuringVertical.add(Files.exists(file));
			return null;
		}).when(service).runVertical(any(VerticalConfig.class));

		service.batch();

		assertThat(presentDuringVertical).containsExactly(true);
		assertThat(file).doesNotExist();

		// A failing vertical is logged and skipped (GOU-2273): the batch ends normally
		doAnswer(invocation -> {
			throw new IllegalStateException("vertical failed");
		}).when(service).runVertical(any(VerticalConfig.class));

		service.batch();
		assertThat(file).doesNotExist();

		when(verticals.getConfigsWithoutDefault()).thenThrow(new IllegalStateException("config failed"));

		assertThatThrownBy(service::batch).isInstanceOf(IllegalStateException.class);
		assertThat(file).doesNotExist();
	}

	/** The batch of one vertical, run on demand, is not cut by a deployment either (GOU-5091). */
	@Test
	void verticalBatchHoldsTheMarkerAndRemovesItEvenOnFailure() {
		Path file = dir.resolve("api-batch.marker");
		VerticalConfig tv = new VerticalConfig();
		tv.setId("tv");
		BatchService service = spy(new BatchService(null, null, mock(VerticalsConfigService.class),
				mock(ProductRepository.class), null, null, null, null, null));
		service.setBatchRunningMarker(new BatchRunningMarker(file.toString()));
		List<Boolean> presentDuringVertical = new ArrayList<>();
		doAnswer(invocation -> {
			presentDuringVertical.add(Files.exists(file));
			return null;
		}).doAnswer(invocation -> {
			presentDuringVertical.add(Files.exists(file));
			throw new IllegalStateException("vertical failed");
		}).when(service).runVertical(tv);

		service.batch(tv);
		assertThat(file).doesNotExist();

		assertThatThrownBy(() -> service.batch(tv)).hasMessage("vertical failed");
		assertThat(file).doesNotExist();
		assertThat(presentDuringVertical).containsExactly(true, true);
	}

	/**
	 * A feed holds the marker from its entry in the queue to the end of its import, so a release defers the api restart
	 * instead of cutting the download, as on 29/11 for Carrefour marketplace (GOU-3118). An api shutdown during the
	 * import is logged.
	 */
	@Test
	void feedImportsHoldTheMarkerFromTheQueueToTheEndOfTheImport() throws Exception {
		Path file = dir.resolve("run/api-batch.marker");
		BatchRunningMarker marker = new BatchRunningMarker(file.toString());
		CountDownLatch requested = new CountDownLatch(1);
		CountDownLatch released = new CountDownLatch(1);
		HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		server.createContext("/", exchange -> {
			requested.countDown();
			try {
				released.await(10, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			byte[] body = "name;price\nproduct without url;12.5\n".getBytes(StandardCharsets.UTF_8);
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
		server.start();
		Logger workerLogger = (Logger) LoggerFactory.getLogger("org.open4goods.services.feedservice.service.FeedIndexingWorker");
		ListAppender<ILoggingEvent> appender = new ListAppender<>();
		appender.start();
		workerLogger.addAppender(appender);
		try {
			FeedIndexingProperties properties = new FeedIndexingProperties();
			properties.setWorkerPauseDurationMs(10);
			FeedIndexingService feeds = new FeedIndexingService(properties, new DataFragmentCompletionService(),
					(fragment, datasource) -> { }, new RemoteFileCachingService(dir.resolve("cache").toString(),
							new RemoteFileCachingProperties(), dir.resolve("feeds").toFile()), dir.resolve("logs").toString());
			feeds.setActivityListener(marker.feedIndexingActivity());
			String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/feed.csv";

			assertThat(file).doesNotExist();
			feeds.start(feedDatasource("first", url), "first.yml");
			feeds.start(feedDatasource("second", url), "second.yml");
			assertThat(file).exists();
			assertThat(requested.await(10, TimeUnit.SECONDS)).isTrue();
			assertThat(file).exists();

			feeds.destroy();
			assertThat(appender.list).anySatisfy(event -> assertThat(event.getFormattedMessage())
					.startsWith("Feed import interrupted by the api shutdown: first.yml - "));

			released.countDown();
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
			while (Files.exists(file) && System.nanoTime() < deadline) {
				Thread.sleep(20);
			}
			assertThat(file).doesNotExist();
			assertThat(feeds.isQueueEmpty()).isTrue();
		} finally {
			workerLogger.detachAppender(appender);
			released.countDown();
			server.stop(0);
		}
	}

	private static DataSourceProperties feedDatasource(String name, String url) {
		DataSourceProperties ds = new DataSourceProperties();
		ds.setName(name);
		ds.setDatasourceConfigName(name + ".yml");
		CsvDataSourceProperties csv = new CsvDataSourceProperties();
		csv.getDatasourceUrls().add(url);
		ds.setCsvDatasource(csv);
		return ds;
	}

	@Test
	void sharedMarkerSurvivesUntilTheLastHolderEnds() {
		Path file = dir.resolve("api-batch.marker");
		BatchRunningMarker marker = new BatchRunningMarker(file.toString());

		marker.begin(); // batch
		marker.begin(); // open data pass
		assertThat(file).exists();
		marker.end();
		assertThat(file).exists();
		marker.end();
		assertThat(file).doesNotExist();
	}

	/**
	 * Open data pass at 22:08, then the batch 15 h later: the deployment judges the marker stale after 20 h by its mtime,
	 * so each entry and each non-final exit rewrites it (GOU-3328).
	 */
	@Test
	void eachEntryAndNonFinalExitRefreshesTheMarker() throws Exception {
		Path file = dir.resolve("api-batch.marker");
		BatchRunningMarker marker = new BatchRunningMarker(file.toString());
		Instant old = Instant.now().minus(15, ChronoUnit.HOURS);

		marker.begin(); // open data pass
		age(file, old);

		marker.begin(); // batch, 15 h later
		assertRefreshedAfter(file, old);

		marker.begin(); // feed import
		age(file, old);

		marker.end(); // feed import ends, the batch and the open data pass still run
		assertRefreshedAfter(file, old);

		age(file, old);
		marker.end(); // open data pass ends, the batch still runs
		assertRefreshedAfter(file, old);

		marker.end(); // batch ends
		assertThat(file).doesNotExist();
		assertThat(dir.resolve("api-batch.marker.tmp")).doesNotExist();
	}

	private static void age(Path file, Instant instant) throws Exception {
		Files.writeString(file, "pid=1\nstarted=" + instant + "\n");
		Files.setLastModifiedTime(file, FileTime.from(instant));
	}

	private static void assertRefreshedAfter(Path file, Instant old) throws Exception {
		Instant limit = old.plus(1, ChronoUnit.HOURS);
		assertThat(Files.getLastModifiedTime(file).toInstant()).isAfter(limit);
		List<String> lines = Files.readAllLines(file);
		assertThat(lines).contains("pid=" + ProcessHandle.current().pid());
		assertThat(lines).filteredOn(line -> line.startsWith("started=")).singleElement()
				.satisfies(line -> assertThat(Instant.parse(line.substring("started=".length()))).isAfter(limit));
	}
}
