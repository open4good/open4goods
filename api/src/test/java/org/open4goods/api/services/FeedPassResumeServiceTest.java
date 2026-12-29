package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeast;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.config.FeedIndexingProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.DataFragmentCompletionService;
import org.open4goods.services.feedservice.service.FeedIndexingService;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedService;
import org.open4goods.services.remotefilecaching.config.RemoteFileCachingProperties;
import org.open4goods.services.remotefilecaching.service.RemoteFileCachingService;
import org.slf4j.LoggerFactory;

import com.sun.net.httpserver.HttpServer;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;

/**
 * Tests {@link FeedPassResumeService} (GOU-5539). The cuts in the middle of a file run the real queue, its worker and a
 * local HTTP server; the rules on what is finished run the real journal, read back from its file as a restart does, with
 * the queue mocked.
 */
@Timeout(60)
class FeedPassResumeServiceTest {

	private static final String SECRET = "secret-key";

	private static final Duration LIMIT = Duration.ofSeconds(20);

	/** The log file of a datasource stays open under its name in the JVM: each test uses names of its own. */
	private static final AtomicInteger TESTS = new AtomicInteger();

	private final String shop = "shop-resume-" + TESTS.incrementAndGet();

	private final String solo = "solo-resume-" + TESTS.get();

	@TempDir
	Path folder;

	/** Time added to the system clock. */
	private long ahead;

	/** Names of the files requested to the server, in order. */
	private final List<String> requests = new CopyOnWriteArrayList<>();

	private final FeedIndexingProperties.ResumePass settings = new FeedIndexingProperties.ResumePass();

	private final FeedIndexingService queue = mock(FeedIndexingService.class);

	private final FeedService feedService = mock(FeedService.class);

	private final ListAppender<ILoggingEvent> logs = new ListAppender<>();

	private final List<FeedIndexingService> services = new ArrayList<>();

	private HttpServer server;

	private ExecutorService serverThreads;

	private Path journalFile;

	private FeedReadJournalService journal;

	/** Feeds of the pass, in reading order: two of a merchant, the one of another, then the last of the first. */
	private DataSourceProperties a;
	private DataSourceProperties b;
	private DataSourceProperties c;
	private DataSourceProperties d;

	@BeforeEach
	void setUp() throws IOException {
		server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
		serverThreads = Executors.newCachedThreadPool();
		server.setExecutor(serverThreads);
		server.createContext("/", exchange -> {
			String name = exchange.getRequestURI().getPath().substring(1);
			requests.add(name);
			exchange.sendResponseHeaders(200, 0);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(("name;price;productURL\n" + name + "1;10;https://shop.example/1\n" + name
						+ "2;11;https://shop.example/2\n").getBytes(StandardCharsets.UTF_8));
			}
		});
		server.start();
		a = datasource(shop, "a");
		b = datasource(shop, "b");
		c = datasource(solo, "c");
		d = datasource(shop, "d");
		configured(a, b, c, d);
		settings.setEnabled(true);
		when(queue.start(any(), anyString(), anyLong())).thenReturn(true);
		journalFile = folder.resolve("journal.json");
		journal = openJournal();
		logs.start();
		((Logger) LoggerFactory.getLogger(FeedPassResumeService.class)).addAppender(logs);
	}

	@AfterEach
	void tearDown() {
		((Logger) LoggerFactory.getLogger(FeedPassResumeService.class)).detachAppender(logs);
		services.forEach(FeedIndexingService::destroy);
		server.stop(0);
		serverThreads.shutdownNow();
	}

	/**
	 * Criteria 1 and 3: the api stops while it reads the file b, the file c being downloaded ahead. The next api reads b
	 * again first, then c and d, never a.
	 */
	@Test
	void theFileCutByTheStopIsReadAgainFirstThenTheOnesNotStarted() {
		nightBefore(a, b, c, d);
		RunningApi first = new RunningApi(key(b));
		long pass = first.startPass();
		first.waitUntilHeld();
		await().atMost(LIMIT).until(() -> requests.contains("c.csv"));

		first.stopCleanly();
		assertThat(journal.lastRead(key(b)).orElseThrow().outcome()).isEqualTo(FeedReadOutcome.INTERRUPTED);
		// Downloaded ahead, not read: nothing of this pass in the journal
		assertThat(journal.lastRead(key(c)).orElseThrow().passStartedAt()).isLessThan(pass);
		requests.clear();
		journal = openJournal();
		assertThat(journal.incompletePasses(shop)).containsEntry(PassIncompleteCause.RESTART, 1L);
		RunningApi second = new RunningApi(null);
		new FeedPassResumeService(settings, feedService, second.service, journal, true, false).resumeAtStartup();

		await().atMost(LIMIT).until(() -> readOk(pass, a, b, c, d));
		assertThat(second.feedsRead).containsExactly(key(b), key(c), key(d));
		assertThat(requests).containsExactly("b.csv", "c.csv", "d.csv");
		journal.settleReads();
		assertThat(journal.incompletePasses(shop)).isEmpty();
		assertThat(journal.incompletePasses(solo)).isEmpty();
		assertThat(resumeLog()).contains("Feed pass resumed", "started at " + Instant.ofEpochMilli(pass), "resume 1 of 3",
				"1 feeds finished", "3 put back in the queue", "0 not accepted", "0 absent");
	}

	/** Criterion 7: a datasource cut between its two files reads the second one only. */
	@Test
	void theUrlReadBeforeTheStopIsNotReadAgain() {
		DataSourceProperties two = datasource(shop, "one", "two");
		configured(two);
		nightBefore(two);
		RunningApi first = new RunningApi(key(shop, "two"));
		long pass = first.startPass();
		first.waitUntilHeld();
		first.stopCleanly();
		requests.clear();
		journal = openJournal();
		RunningApi second = new RunningApi(null);

		new FeedPassResumeService(settings, feedService, second.service, journal, true, false).resume();

		await().atMost(LIMIT).until(() -> readOk(pass, two));
		assertThat(requests).containsExactly("two.csv");
		assertThat(resumeLog()).contains("1 feeds finished", "1 put back in the queue");
	}

	/** Criterion 2: no read was running, nothing says in the journal that c and d were waiting but the pass itself. */
	@Test
	void aStopBetweenTwoFilesResumesAtTheNextOne() {
		nightBefore(a, b, c, d);
		long pass = fullPass();
		ok(a, pass);
		ok(b, pass);
		journal.stoppedWithoutLoss(true);

		journal = openJournal();
		resume();

		assertThat(queued(pass)).containsExactly(c, d);
		assertThat(resumeLog()).contains("2 feeds finished", "2 put back in the queue");
	}

	/**
	 * Criterion 4: the api is killed. A read whose fragments were still queued, or whose products may still have been, is
	 * read again; the one settled long enough before the last trace of the api is not.
	 */
	@Test
	void afterAKillOnlyTheReadsSurelyInTheIndexAreFinished() {
		nightBefore(a, b, c, d);
		long pass = fullPass();
		ok(a, pass);
		journal.settleReads();
		ahead += Duration.ofMinutes(11).toMillis();
		ok(b, pass);
		journal.settleReads();
		ok(c, pass);
		// The last file kept on disk by the kill
		journal = openJournal();
		assertThat(journal.lastRead(key(b)).orElseThrow().settledAt()).isNotNull();

		resume();

		// d first: never read in this pass, its last OK read is the oldest
		assertThat(queued(pass)).containsExactly(d, b, c);
		// Until b is read again, its settled read must not complete the pass
		assertThat(journal.lastRead(key(b)).orElseThrow().settledAt()).isNull();
		assertThat(journal.lastRead(key(a)).orElseThrow().settledAt()).isNotNull();
		int before = journal.okReads(key(b)).size();
		ok(b, pass);
		// Read twice by one pass, it counts once in the median
		assertThat(journal.okReads(key(b))).hasSize(before);
	}

	/** An api alone after its last read writes the date that proves it outlived the writes of this read. */
	@Test
	void aQuietApiProvesThatItsLastReadIsInTheIndex() {
		nightBefore(a, b);
		configured(a, b);
		long pass = fullPass();
		ok(a, pass);
		journal.settleReads();
		ahead += Duration.ofMinutes(11).toMillis();
		journal.settleReads();

		journal = openJournal();
		resume();

		assertThat(queued(pass)).containsExactly(b);
	}

	/** Without expiry by feed read, no read is ever settled: an OK read is finished. */
	@Test
	void withoutSettlingAnOkReadIsFinished() {
		nightBefore(a, b, c, d);
		long pass = fullPass();
		ok(a, pass);
		ok(b, pass);
		ok(c, pass);

		journal = openJournal();
		new FeedPassResumeService(settings, feedService, queue, journal, false, false).resume();

		assertThat(queued(pass)).containsExactly(d);
	}

	/** A failed file waits for the next pass as in a pass without stop, and still keeps its merchant incomplete. */
	@Test
	void aFailedFileIsNotReadAgainAndItsCauseStays() {
		nightBefore(a, b, c, d);
		long pass = fullPass();
		journal.readStarted(key(a), shop, now(), pass, null);
		long started = journal.lastRead(key(a)).orElseThrow().startedAt();
		journal.readEnded(key(a), started, FeedReadOutcome.FAILED, 0, 0, null);

		journal = openJournal();
		resume();

		assertThat(queued(pass)).containsExactly(b, c, d);
		assertThat(cause(shop, pass)).isEqualTo(PassIncompleteCause.READ_FAILED);
		assertThat(cause(solo, pass)).isNull();
	}

	/** Criterion 8: the count is kept in the file, and the start never moves. */
	@Test
	void eachCutOfAPassIsResumedFromItsFirstStartThreeTimesAtMost() {
		nightBefore(a, b, c, d);
		long pass = fullPass();
		List<DataSourceProperties> left = new ArrayList<>(List.of(a, b, c, d));
		for (int resume = 1; resume <= 3; resume++) {
			ahead += Duration.ofHours(1).toMillis();
			journal = openJournal();
			resume();
			assertThat(resumeLog()).contains("resume " + resume + " of 3", "started at " + Instant.ofEpochMilli(pass));
			logs.list.clear();
			ok(left.removeFirst(), pass);
			journal.stoppedWithoutLoss(true);
		}
		verify(queue, atLeast(1)).start(any(), anyString(), eq(pass));

		journal = openJournal();
		FeedIndexingService last = mock(FeedIndexingService.class);
		new FeedPassResumeService(settings, feedService, last, journal, true, false).resume();

		verify(last, never()).start(any(), anyString(), anyLong());
		assertThat(resumeLog()).contains("not resumed", "already resumed 3 times");
	}

	/** Criterion 5. */
	@ParameterizedTest
	@ValueSource(strings = { "reindex", "too old", "finished", "old file", "no journal", "provider pass", "newer provider pass",
			"no feed left", "file not writable" })
	void aRefusedResumeQueuesNothingAndSaysWhy(String refusal) throws IOException {
		nightBefore(a, b, c, d);
		if (refusal.equals("provider pass")) {
			// As written by an api that only ever read one provider
			long pass = journal.startPass(List.of(a, b, c, d), List.of(a, b));
			ok(a, pass);
		} else {
			long pass = fullPass();
			ok(a, pass);
			if (refusal.equals("finished")) {
				ok(b, pass);
				ok(c, pass);
				ok(d, pass);
			}
		}
		journal.stoppedWithoutLoss(true);
		String expected = switch (refusal) {
			case "reindex" -> "clean reindex";
			case "too old" -> {
				ahead += Duration.ofHours(16).plusMinutes(1).toMillis();
				yield "is older than PT16H";
			}
			case "finished" -> "is finished";
			case "old file" -> {
				String content = Files.readString(journalFile);
				String old = content.replaceFirst("\"fullPass\"\\s*:\\s*\\{[^}]*}\\s*,", "");
				assertThat(old).isNotEqualTo(content);
				Files.writeString(journalFile, old);
				yield "no full pass in the journal";
			}
			case "no journal" -> {
				Files.delete(journalFile);
				yield "no full pass in the journal";
			}
			case "provider pass" -> "no full pass in the journal";
			case "newer provider pass" -> {
				ahead += 1000;
				journal.startPass(List.of(a, b, c, d), List.of(c));
				yield "a newer pass started since";
			}
			case "no feed left" -> {
				configured(a);
				yield "none of its 3 unfinished feeds is in the feed list";
			}
			default -> "the journal cannot be written";
		};
		journal = openJournal();
		if (refusal.equals("file not writable")) {
			// A folder that is not empty cannot be replaced by the file
			Files.delete(journalFile);
			Files.createFile(Files.createDirectory(journalFile).resolve("file"));
		}

		new FeedPassResumeService(settings, feedService, queue, journal, true, refusal.equals("reindex")).resume();

		verify(queue, never()).start(any(), anyString(), anyLong());
		assertThat(resumeLog()).contains("Feed pass not resumed", expected);
	}

	/** Criterion 5: off, the restart leaves the pass as it did before GOU-5539, in silence. */
	@Test
	void offNothingChanges() throws IOException {
		nightBefore(a, b, c, d);
		long pass = fullPass();
		ok(a, pass);
		journal = openJournal();
		String file = Files.readString(journalFile);
		settings.setEnabled(false);
		clearInvocations(feedService);

		FeedPassResumeService service = new FeedPassResumeService(settings, feedService, queue, journal, true, false);
		service.resumeAtStartup();
		service.resume();

		verify(queue, never()).start(any(), anyString(), anyLong());
		verify(feedService, never()).getFeedsUrl(any());
		assertThat(Files.readString(journalFile)).isEqualTo(file);
		assertThat(cause(shop, pass)).isEqualTo(PassIncompleteCause.RESTART);
		assertThat(logs.list).isEmpty();
	}

	/** A network whose list is missing at startup: its merchants are not complete, the others are resumed. */
	@Test
	void aMerchantWithAFeedAbsentFromTheListStaysIncomplete() {
		nightBefore(a, b, c, d);
		long pass = fullPass();
		ok(a, pass);
		journal.stoppedWithoutLoss(true);
		configured(a, b, c);

		journal = openJournal();
		resume();

		assertThat(queued(pass)).containsExactly(b, c);
		assertThat(cause(shop, pass)).isEqualTo(PassIncompleteCause.RESTART);
		assertThat(cause(solo, pass)).isNull();
		assertThat(resumeLog()).contains("2 put back in the queue", "1 absent from the feed list");
	}

	/** A pass started by hand while the resumed feeds are queued: the rest is left to it. */
	@Test
	void aPassStartedMeanwhileTakesOver() {
		nightBefore(a, b, c, d);
		long pass = fullPass();
		journal = openJournal();
		when(queue.start(eq(b), anyString(), anyLong())).thenAnswer(call -> {
			ahead += 1000;
			journal.startFullPass(List.of(a, b, c, d));
			return true;
		});

		resume();

		assertThat(queued(pass)).containsExactly(a, b);
		assertThat(cause(solo, pass)).isEqualTo(PassIncompleteCause.RESTART);
		assertThat(resumeLog()).contains("2 put back in the queue", "2 not accepted by the queue");
	}

	private void resume() {
		new FeedPassResumeService(settings, feedService, queue, journal, true, false).resume();
	}

	/** Datasources queued with the start of the pass, in order. */
	private List<DataSourceProperties> queued(long pass) {
		ArgumentCaptor<DataSourceProperties> queued = ArgumentCaptor.forClass(DataSourceProperties.class);
		verify(queue, atLeast(1)).start(queued.capture(), anyString(), eq(pass));
		return queued.getAllValues();
	}

	/** The only line logged, at the level beta and prod keep. */
	private String resumeLog() {
		assertThat(logs.list).hasSize(1);
		assertThat(logs.list.getFirst().getLevel()).isEqualTo(Level.WARN);
		String line = logs.list.getFirst().getFormattedMessage();
		assertThat(line).doesNotContain("http").doesNotContain(SECRET);
		return line;
	}

	private void configured(DataSourceProperties... datasources) {
		when(feedService.getFeedsUrl(null)).thenReturn(new LinkedHashSet<>(Arrays.asList(datasources)));
	}

	private long fullPass() {
		return journal.startFullPass(feedService.getFeedsUrl(null));
	}

	/** A complete pass the night before, which gives the reading order of the next one. */
	private void nightBefore(DataSourceProperties... datasources) {
		ahead -= Duration.ofHours(24).toMillis();
		long pass = journal.startPass(List.of(datasources), List.of(datasources));
		for (DataSourceProperties datasource : datasources) {
			ahead += 1000;
			ok(datasource, pass);
		}
		journal.settleReads();
		ahead = 0;
	}

	private void ok(DataSourceProperties datasource, long pass) {
		for (String key : FeedReadJournalService.feedKeys(datasource)) {
			long started = now();
			journal.readStarted(key, datasource.getDatasourceConfigName(), started, pass, null);
			journal.readEnded(key, started, FeedReadOutcome.OK, 100, 100, null);
		}
	}

	private boolean readOk(long pass, DataSourceProperties... datasources) {
		return Arrays.stream(datasources).flatMap(ds -> FeedReadJournalService.feedKeys(ds).stream())
				.map(key -> journal.lastRead(key).orElseThrow())
				.allMatch(read -> read.outcome() == FeedReadOutcome.OK && Long.valueOf(pass).equals(read.passStartedAt()));
	}

	private PassIncompleteCause cause(String group, long pass) {
		return journal.passes(group).stream().filter(known -> known.startedAt() == pass).findFirst().orElseThrow()
				.incompleteBy();
	}

	private long now() {
		return System.currentTimeMillis() + ahead;
	}

	/** Opens the journal, reading back its file as a start of the api does. Every fragment is aggregated at once. */
	private FeedReadJournalService openJournal() {
		FeedReadJournalService opened = new FeedReadJournalService(journalFile, new Clock() {
			@Override
			public Instant instant() {
				return Instant.ofEpochMilli(now());
			}

			@Override
			public ZoneId getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(ZoneId zone) {
				return this;
			}
		});
		opened.setFragmentProgress(new FragmentProgress() {
			@Override
			public long queuedFragments() {
				return 0;
			}

			@Override
			public long aggregatedThrough() {
				return 0;
			}

			@Override
			public boolean lostSince(String feedKey, long since) {
				return false;
			}
		});
		return opened;
	}

	private DataSourceProperties datasource(String name, String... files) {
		DataSourceProperties datasource = new DataSourceProperties();
		datasource.setName(name);
		datasource.setDatasourceConfigName(name);
		CsvDataSourceProperties csv = new CsvDataSourceProperties();
		csv.setDatasourceUrls(new LinkedHashSet<>(Arrays.stream(files).map(this::url).toList()));
		datasource.setCsvDatasource(csv);
		return datasource;
	}

	private String url(String file) {
		return "http://127.0.0.1:" + server.getAddress().getPort() + "/" + file + ".csv?key=" + SECRET;
	}

	private String key(String name, String file) {
		return FeedKeys.of(name, url(file));
	}

	private static String key(DataSourceProperties datasource) {
		return FeedReadJournalService.feedKeys(datasource).getFirst();
	}

	/** The queue of an api with its worker, reporting to the journal opened when it starts, as in beta and prod. */
	private final class RunningApi {

		private final FeedReadJournalService ownJournal = journal;

		private final CountDownLatch held = new CountDownLatch(1);

		private final CountDownLatch released = new CountDownLatch(1);

		/** Feeds whose offers were indexed, in order, each once. */
		private final List<String> feedsRead = new CopyOnWriteArrayList<>();

		private final FeedIndexingService service;

		/** @param holdAt feed whose first offer is not indexed before the api stops, {@code null} for none */
		private RunningApi(String holdAt) {
			FeedIndexingProperties properties = new FeedIndexingProperties();
			properties.setWorkerPauseDurationMs(10);
			properties.setDownloadAhead(true);
			Path work = folder.resolve("api-" + services.size());
			service = new FeedIndexingService(properties, new DataFragmentCompletionService(), (fragment, name) -> {
				if (!feedsRead.contains(fragment.getFeedKey())) {
					feedsRead.add(fragment.getFeedKey());
				}
				if (fragment.getFeedKey().equals(holdAt)) {
					held.countDown();
					waitFor(released);
				}
			}, new RemoteFileCachingService(work.resolve("cache").toString(), new RemoteFileCachingProperties(),
					work.resolve("feeds").toFile()), folder.resolve("logs").toString());
			service.setReadListener(ownJournal);
			services.add(service);
		}

		/** As {@code BatchService.fetchFeeds(null)}. */
		private long startPass() {
			List<DataSourceProperties> order = ownJournal.readOrder(feedService.getFeedsUrl(null));
			long pass = ownJournal.startFullPass(order);
			order.forEach(ds -> assertThat(service.start(ds, ds.getDatasourceConfigName(), pass)).isTrue());
			return pass;
		}

		private void waitUntilHeld() {
			waitFor(held);
			assertThat(held.getCount()).isZero();
		}

		/** In the order of the context: the event, the indexation queues emptied, then the beans destroyed. */
		private void stopCleanly() {
			service.contextClosed();
			ownJournal.stoppedWithoutLoss(true);
			service.destroy();
			released.countDown();
		}
	}

	private static void waitFor(CountDownLatch latch) {
		try {
			latch.await(LIMIT.toSeconds(), TimeUnit.SECONDS);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
	}
}
