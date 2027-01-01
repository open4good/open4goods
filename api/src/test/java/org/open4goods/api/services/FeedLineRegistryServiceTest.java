package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.dto.LineRegistryPassReport;
import org.open4goods.api.services.OfferExpiryByFeedRead.PassVerdict;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedLineColumns;
import org.open4goods.services.feedservice.service.FeedLineFingerprint;
import org.open4goods.services.feedservice.service.FeedLineRegistry.FeedLineRead;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.attribute.ReferentielKey;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.Currency;
import org.open4goods.model.price.Price;

/**
 * Tests the registry of the feed lines (GOU-5704, ADR 0030) on its files, with a real feed read journal: what a pass
 * counts, what it keeps and removes, and what survives a stop of the api, a corrupted state and concurrent reads.
 */
class FeedLineRegistryServiceTest {

	private static final long T0 = Instant.parse("2026-12-20T23:13:00Z").toEpochMilli();

	private static final long DAY = Duration.ofDays(1).toMillis();

	private static final long SEED = 42;

	@TempDir
	Path dir;

	private final AtomicLong now = new AtomicLong(T0);

	private final Clock clock = new Clock() {
		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return Instant.ofEpochMilli(now.get());
		}
	};

	private final BarcodeValidationService barcodes = new BarcodeValidationService();

	private Supplier<long[]> categories = () -> new long[0];

	private FeedReadJournalService journal;

	private FeedLineRegistryService registry;

	private final DataSourceProperties shop = datasource("shop.yml", "shop", "https://shop.example/a.csv",
			"https://shop.example/b.csv");

	@BeforeEach
	void setUp() {
		journal = new FeedReadJournalService(dir.resolve("journal.json"), clock);
		registry = newRegistry();
	}

	/** In off the registry is never told a read: its folder is not even created. */
	@Test
	void aRegistryNeverToldAReadWritesNothing() {
		assertThat(registry.reports()).isEmpty();
		assertThat(registry.reset("shop.yml")).isFalse();
		assertThat(registry.resetDatasource("shop")).isEmpty();
		assertThat(dir.resolve("registry")).doesNotExist();
	}

	@Test
	void aCompletePassComparesEachLineToThePreviousPass() {
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1),
				List.of(line(3, "price", "30"))));

		LineRegistryPassReport first = lastReport();
		assertThat(first.kind()).isEqualTo("PASS_COMPLETE");
		assertThat(first.startedFrom()).isEqualTo("missing");
		assertThat(first.files()).isEqualTo(2);
		assertThat(first.lines()).isEqualTo(3);
		assertThat(first.added()).isEqualTo(3);
		assertThat(first.entries()).isEqualTo(3);

		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "21"), Line.REFUSED, line(-1, "price", "5")),
				url(1), List.of(line(4, "price", "40"))));

		LineRegistryPassReport second = lastReport();
		assertThat(second.kind()).isEqualTo("PASS_COMPLETE");
		assertThat(second.startedFrom()).isEqualTo("state");
		assertThat(second.afterRestart()).isFalse();
		assertThat(second.lines()).isEqualTo(3);
		assertThat(second.gtins()).isEqualTo(3);
		assertThat(second.identical()).isEqualTo(1);
		assertThat(second.changed()).isEqualTo(1);
		assertThat(second.added()).isEqualTo(1);
		assertThat(second.absent()).isEqualTo(1);
		// A complete pass removes what it did not see
		assertThat(second.removed()).isEqualTo(2);
		assertThat(second.keptAbsent()).isZero();
		assertThat(second.entries()).isEqualTo(3);
		assertThat(second.linesRefused()).isEqualTo(1);
		assertThat(second.linesWithoutGtin()).isEqualTo(1);
		assertThat(second.sampledChanged()).isEqualTo(1);
		assertThat(second.changedColumns()).containsExactly(new LineRegistryPassReport.ColumnChange("price", 1));
		assertThat(second.stateBytes()).isEqualTo(FeedLineRegistryFiles.HEADER + 3L * FeedLineRegistryFiles.RECORD + 8);
		assertThat(registry.reports().get("shop.yml")).extracting(LineRegistryPassReport::runId).containsExactly(T0 + DAY,
				T0);
	}

	@Test
	void aProductMovedFromOneFileToTheOtherIsIdentical() {
		pass(Map.of(url(0), List.of(line(1, "price", "10")), url(1), List.of(line(2, "price", "20"))));
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(2, "price", "20")), url(1), List.of(line(1, "price", "10"))));

		assertThat(lastReport().identical()).isEqualTo(2);
		assertThat(lastReport().changed() + lastReport().added() + lastReport().absent()).isZero();
	}

	/** GOU-5704: a GTIN with two lines; one of them changes. Never skipped in V1, it is only counted. */
	@Test
	void aGtinWithTwoLinesIsCountedPartlyChanged() {
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(1, "price", "11"), line(2, "price", "20")), url(1),
				List.of()));
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1),
				List.of(line(1, "price", "12"))));

		LineRegistryPassReport report = lastReport();
		assertThat(report.multiLineGtins()).isEqualTo(1);
		assertThat(report.multiLineLines()).isEqualTo(2);
		assertThat(report.multiLinePartlyChanged()).isEqualTo(1);
		assertThat(report.identical()).isEqualTo(2);
		assertThat(report.changed()).isEqualTo(1);
		assertThat(report.entries()).isEqualTo(3);
		// Only GTINs with one line are compared column by column
		assertThat(report.sampledChanged()).isZero();
	}

	@Test
	void aChangedHeaderChangesEveryLine() {
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1), List.of()));
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "prix", "10"), line(2, "prix", "20")), url(1), List.of()));

		LineRegistryPassReport report = lastReport();
		assertThat(report.identical()).isZero();
		assertThat(report.changed()).isEqualTo(2);
		assertThat(report.sampledChanged()).isEqualTo(2);
		assertThat(report.changedColumns()).containsExactly(new LineRegistryPassReport.ColumnChange("price", 2),
				new LineRegistryPassReport.ColumnChange("prix", 2));
	}

	/** A pass cut (a failed feed): what it did not see stays 48 hours after it was last seen. */
	@Test
	void anIncompletePassKeepsTheUnseenEntriesFor48Hours() {
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1), List.of()));

		now.addAndGet(DAY);
		long second = pass(Map.of(url(0), List.of(line(1, "price", "10"))), url(1), FeedReadOutcome.FAILED);
		assertThat(journal.passes("shop.yml")).filteredOn(pass -> pass.startedAt() == second).singleElement()
				.satisfies(pass -> assertThat(pass.incompleteBy()).isNotNull());
		LineRegistryPassReport cut = lastReport();
		assertThat(cut.kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(cut.absent()).isEqualTo(1);
		assertThat(cut.keptAbsent()).isEqualTo(1);
		assertThat(cut.removed()).isZero();
		assertThat(cut.entries()).isEqualTo(2);

		// Last seen 3 days ago
		now.addAndGet(2 * DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "10"))), url(1), FeedReadOutcome.FAILED);
		assertThat(lastReport().removed()).isEqualTo(1);
		assertThat(lastReport().entries()).isEqualTo(1);
	}

	/** A read outside a pass updates the fingerprints of its file and removes nothing. */
	@Test
	void aReadOutsideAPassRemovesNothing() {
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1),
				List.of(line(3, "price", "30"))));

		now.addAndGet(DAY);
		read(url(0), now.get(), null, List.of(line(1, "price", "10"), line(2, "price", "21")), FeedReadOutcome.OK);

		LineRegistryPassReport report = lastReport();
		assertThat(report.kind()).isEqualTo("OFF_PASS");
		assertThat(report.identical()).isEqualTo(1);
		assertThat(report.changed()).isEqualTo(1);
		assertThat(report.absent() + report.removed()).isZero();
		// The new line of 2 joins its old one until a pass removes it
		assertThat(report.entries()).isEqualTo(4);
	}

	/**
	 * A stop of the api in the middle of a file, with a record cut by the stop: the resumed pass goes on with the lines
	 * already recorded, and counts each line once.
	 */
	@Test
	void aPassResumedAfterAStopInTheMiddleOfAFileCountsEachLineOnce() throws IOException {
		List<Line> lines = Stream.iterate(1L, i -> i + 1).limit(5_000).map(i -> line(i, "price", "10")).toList();
		pass(Map.of(url(0), lines, url(1), List.of(line(9_999, "price", "1"))));

		now.addAndGet(DAY);
		long second = journal.startPass(List.of(shop), List.of(shop));
		FeedLineRead cut = start(url(0), now.get(), second);
		// More than one buffer is written, the rest is lost with the stop
		lines.subList(0, 3_000).forEach(line -> line.tell(cut));
		Path observations;
		try (Stream<Path> files = Files.list(dir.resolve("registry"))) {
			observations = files.filter(file -> file.toString().endsWith(".obs")).findFirst().orElseThrow();
		}
		long recorded = Files.size(observations);
		assertThat(recorded).isGreaterThan(FeedLineRegistryFiles.HEADER);
		try (FileChannel channel = FileChannel.open(observations, StandardOpenOption.WRITE, StandardOpenOption.APPEND)) {
			channel.write(ByteBuffer.wrap(new byte[] { 1, 2, 3, 4, 5 }));
		}

		// Restart: new journal and registry on the same files
		journal = new FeedReadJournalService(dir.resolve("journal.json"), clock);
		registry = newRegistry();
		now.addAndGet(60_000);
		read(url(0), now.get(), second, lines, FeedReadOutcome.OK);
		read(url(1), now.get(), second, List.of(line(9_999, "price", "1")), FeedReadOutcome.OK);

		LineRegistryPassReport report = lastReport();
		// The journal counts a pass cut by a restart as incomplete: nothing unseen would be removed
		assertThat(report.kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(report.afterRestart()).isTrue();
		assertThat(report.lines()).isEqualTo(5_001);
		assertThat(report.identical()).isEqualTo(5_001);
		assertThat(report.changed() + report.added() + report.absent() + report.removed()).isZero();
		assertThat(report.entries()).isEqualTo(5_001);
	}

	/** A stop of the api, then a new pass: the cut run is committed incomplete at its start, then the pass runs. */
	@Test
	void theRunCutByAStopIsCommittedIncompleteByTheNextPass() {
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1), List.of()));

		now.addAndGet(DAY);
		long second = journal.startPass(List.of(shop), List.of(shop));
		FeedLineRead cut = start(url(0), now.get(), second);
		line(1, "price", "11").tell(cut);
		cut.ended(FeedReadOutcome.INTERRUPTED, 0);

		registry = newRegistry();
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "11"), line(2, "price", "20")), url(1), List.of()));

		List<LineRegistryPassReport> reports = registry.reports().get("shop.yml");
		assertThat(reports).extracting(LineRegistryPassReport::kind).containsExactly("PASS_COMPLETE", "PASS_INCOMPLETE",
				"PASS_COMPLETE");
		LineRegistryPassReport incomplete = reports.get(1);
		assertThat(incomplete.runId()).isEqualTo(second);
		assertThat(incomplete.afterRestart()).isTrue();
		assertThat(incomplete.changed()).isEqualTo(1);
		// The old line of 1 too: a pass cut keeps what it did not see for 48 hours
		assertThat(incomplete.keptAbsent()).isEqualTo(2);
		assertThat(reports.getFirst().identical()).isEqualTo(2);
	}

	@Test
	void aCorruptedStateIsStartedAgainFromNothing() throws IOException {
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1), List.of()));
		Path state = dir.resolve("registry").resolve(FeedLineRegistryFiles.safeName("shop.yml") + ".reg");
		try (FileChannel channel = FileChannel.open(state, StandardOpenOption.WRITE)) {
			channel.write(ByteBuffer.wrap(new byte[] { 7 }), FeedLineRegistryFiles.HEADER + 9);
		}

		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1), List.of()));

		LineRegistryPassReport report = lastReport();
		assertThat(report.startedFrom()).isEqualTo("checksum");
		assertThat(report.identical()).isZero();
		assertThat(report.added()).isEqualTo(2);
		assertThat(report.entries()).isEqualTo(2);

		// A state of another version, or cut, is not read either
		try (FileChannel channel = FileChannel.open(state, StandardOpenOption.WRITE)) {
			channel.truncate(FeedLineRegistryFiles.HEADER + 5);
		}
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "10")), url(1), List.of()));
		assertThat(lastReport().startedFrom()).isEqualTo("truncated");
		assertThat(lastReport().added()).isEqualTo(1);
	}

	/** GOU-5686: two files of a group read at the same time, each by its worker. */
	@Test
	void twoFilesOfAGroupReadAtTheSameTimeAreCommittedOnce() throws Exception {
		long pass = journal.startPass(List.of(shop), List.of(shop));
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService workers = Executors.newFixedThreadPool(2);
		try {
			List<Future<?>> reads = new ArrayList<>();
			for (int file = 0; file < 2; file++) {
				long first = 1 + file * 10_000L;
				String url = url(file);
				long startedAt = now.get() + file;
				reads.add(workers.submit(() -> {
					go.await();
					List<Line> lines = Stream.iterate(first, i -> i + 1).limit(10_000).map(i -> line(i, "price", "1"))
							.toList();
					read(url, startedAt, pass, lines, FeedReadOutcome.OK);
					return null;
				}));
			}
			go.countDown();
			for (Future<?> read : reads) {
				read.get(30, TimeUnit.SECONDS);
			}
		} finally {
			workers.shutdownNow();
		}

		assertThat(registry.reports().get("shop.yml")).singleElement().satisfies(report -> {
			assertThat(report.kind()).isEqualTo("PASS_COMPLETE");
			assertThat(report.files()).isEqualTo(2);
			assertThat(report.lines()).isEqualTo(20_000);
			assertThat(report.entries()).isEqualTo(20_000);
		});
	}

	/** The observations are sorted by chunks outside the heap: a run larger than a chunk is merged as one. */
	@Test
	void aRunLargerThanASortChunkIsMergedWhole() {
		int size = FeedLineRegistryMerge.CHUNK + 50_000;
		// Out of order, so that each chunk holds GTINs of every range
		List<Line> lines = Stream.iterate(0L, i -> i + 1).limit(size).map(i -> line(1 + (i * 7_919) % size, "p", "1"))
				.toList();
		pass(Map.of(url(0), lines, url(1), List.of()));
		assertThat(lastReport().added()).isEqualTo(size);

		now.addAndGet(DAY);
		List<Line> changed = Stream.iterate(0L, i -> i + 1).limit(size)
				.map(i -> line(1 + (i * 7_919) % size, "p", i % 1_000 == 0 ? "2" : "1")).toList();
		pass(Map.of(url(0), changed, url(1), List.of()));

		LineRegistryPassReport report = lastReport();
		assertThat(report.lines()).isEqualTo(size);
		assertThat(report.changed()).isEqualTo((size + 999) / 1_000);
		assertThat(report.identical()).isEqualTo(size - report.changed());
		assertThat(report.entries()).isEqualTo(size);
		try (Stream<Path> files = Files.list(dir.resolve("registry"))) {
			assertThat(files.map(file -> file.getFileName().toString()))
					.noneMatch(name -> name.contains(".sort-") || name.endsWith(".obs") || name.endsWith(".tmp"));
		} catch (IOException e) {
			throw new IllegalStateException(e);
		}
	}

	@Test
	void theLinesOfOurCategoriesAndOfTheOtherGroupsOfTheDatasourceAreCounted() {
		long inCategory = barcodes.toProductId(ean(1));
		categories = () -> new long[] { inCategory };
		registry = newRegistry();
		DataSourceProperties bis = datasource("shop-bis.yml", "shop", "https://shop.example/bis.csv");
		long bisPass = journal.startPass(List.of(bis), List.of(bis));
		read("https://shop.example/bis.csv", "shop-bis.yml", now.get(), bisPass, List.of(line(1, "price", "9")),
				FeedReadOutcome.OK);

		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20")), url(1), List.of()));
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "21")), url(1), List.of()));

		LineRegistryPassReport report = lastReport();
		assertThat(report.linesInCategory()).isEqualTo(1);
		assertThat(report.identicalInCategory()).isEqualTo(1);
		assertThat(report.otherGroupGtins()).isEqualTo(1);
		assertThat(report.otherGroupLines()).isEqualTo(1);
		assertThat(report.otherGroupChanged()).isZero();

		categories = () -> {
			throw new IllegalStateException("Elasticsearch down");
		};
		registry = newRegistry();
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "10")), url(1), List.of()));
		assertThat(lastReport().linesInCategory()).isNull();
		assertThat(lastReport().identicalInCategory()).isNull();
	}

	/**
	 * GOU-5714: among the changed lines of single-line GTINs, those where only the price, the stock, the URL or the date
	 * changed, and those where only the feedId of an Awin image changed; the changed lines of multi-line GTINs, over all
	 * the lines. In a category and out of it.
	 */
	@Test
	void theLinesWhereOnlyThePriceTheStockTheUrlOrTheDateChangeAreCounted() {
		long inCategory1 = barcodes.toProductId(ean(1));
		long inCategory2 = barcodes.toProductId(ean(2));
		categories = () -> inCategory1 < inCategory2 ? new long[] { inCategory1, inCategory2 }
				: new long[] { inCategory2, inCategory1 };
		registry = newRegistry();
		pass(Map.of(url(0), List.of(
				typed(1, "price", "10", "title", "TV"),
				typed(2, "price", "10", "title", "TV"),
				typed(3, "price", "10", "aw_image_url", awinImage("a", 1)),
				typed(4, "price", "10", "aw_image_url", awinImage("a", 1)),
				typed(5, "price", "10", "aw_image_url", awinImage("a", 1)),
				typed(6, "price", "10"), typed(6, "price", "11"),
				typed(7, "aw_deep_link", "https://shop.example/7?t=1", "stock_quantity", "3", "last_updated", "2026-12-29",
						"title", "TV"),
				typed(8, "price", "10", "title", "TV")), url(1), List.of()));
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(
				// Only the price
				typed(1, "price", "11", "title", "TV"),
				// The price and the title
				typed(2, "price", "11", "title", "TV 4K"),
				// Only the feedId of the Awin image
				typed(3, "price", "10", "aw_image_url", awinImage("a", 2)),
				// Another image
				typed(4, "price", "10", "aw_image_url", awinImage("b", 1)),
				// The price, and the feedId of the Awin image
				typed(5, "price", "12", "aw_image_url", awinImage("a", 2)),
				// One of the two lines changes
				typed(6, "price", "10"), typed(6, "price", "12"),
				// The link, the stock and the date
				typed(7, "aw_deep_link", "https://shop.example/7?t=2", "stock_quantity", "2", "last_updated", "2026-12-30",
						"title", "TV"),
				typed(8, "price", "10", "title", "TV")), url(1), List.of()));

		LineRegistryPassReport report = lastReport();
		assertThat(report.changed()).isEqualTo(7);
		assertThat(report.sampledChanged()).isEqualTo(6);
		assertThat(report.sampledChangedInCategory()).isEqualTo(2);
		assertThat(report.volatileOnly()).isEqualTo(3);
		assertThat(report.volatileOnlyInCategory()).isEqualTo(1);
		assertThat(report.awinImageFeedIdOnly()).isEqualTo(1);
		assertThat(report.awinImageFeedIdOnlyInCategory()).isZero();
		assertThat(report.singleLineChanged()).isEqualTo(6);
		assertThat(report.singleLineChangedInCategory()).isEqualTo(2);
		assertThat(report.multiLineChangedLines()).isEqualTo(1);
		assertThat(report.multiLineChangedInCategory()).isZero();
		// In a category: (0 + 1 / 2 × 2) / (0 + 2); out of it: (1 + 2 / 4 × 4) / (1 + 4)
		assertThat(report.volatileShareInCategory()).isEqualTo(0.5);
		assertThat(report.volatileShareOutOfCategory()).isEqualTo(0.6);
		// The top of the columns still counts every column whose value differs, the feedId of an image included
		assertThat(report.changedColumns()).contains(new LineRegistryPassReport.ColumnChange("price", 3),
				new LineRegistryPassReport.ColumnChange("aw_image_url", 3));

		// A new GTIN with two lines is new, not changed
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(typed(9, "price", "10"), typed(9, "price", "11")), url(1), List.of()));
		assertThat(lastReport().multiLineChangedLines()).isZero();
		assertThat(lastReport().volatileShareOutOfCategory()).isNull();

		categories = () -> null;
		registry = newRegistry();
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(typed(9, "price", "12")), url(1), List.of()));
		assertThat(lastReport().volatileOnlyInCategory()).isNull();
		assertThat(lastReport().multiLineChangedInCategory()).isNull();
		assertThat(lastReport().volatileShareInCategory()).isNull();
		assertThat(lastReport().volatileShareOutOfCategory()).isNull();
	}

	@Test
	void theVolatileShareIsUnknownWithoutAChangedLineOrASample() {
		assertThat(FeedLineRegistryService.volatileShare(0, 0, 0, 0)).isNull();
		assertThat(FeedLineRegistryService.volatileShare(0, 0, 0, 5)).isNull();
		assertThat(FeedLineRegistryService.volatileShare(3, 0, 0, 0)).isEqualTo(1.0);
		assertThat(FeedLineRegistryService.volatileShare(0, 1, 3, 3)).isEqualTo(0.3333);
	}

	/** A file that the network did not import again since its previous OK read. */
	@Test
	void aFileNotImportedAgainIsCounted() {
		long pass = journal.startPass(List.of(shop), List.of(shop));
		readImported(url(0), now.get(), pass, 1_000L);
		readImported(url(1), now.get(), pass, 1_000L);
		now.addAndGet(DAY);
		pass = journal.startPass(List.of(shop), List.of(shop));
		readImported(url(0), now.get(), pass, 1_000L);
		readImported(url(1), now.get(), pass, 2_000L);

		assertThat(lastReport().files()).isEqualTo(2);
		assertThat(lastReport().filesNotReimported()).isEqualTo(1);
	}

	@Test
	void theReportsAreKeptAcrossRestarts() {
		pass(Map.of(url(0), List.of(line(1, "price", "10")), url(1), List.of()));

		registry = newRegistry();

		assertThat(registry.reports()).containsOnlyKeys("shop.yml");
		assertThat(registry.reports().get("shop.yml")).singleElement()
				.satisfies(report -> assertThat(report.added()).isEqualTo(1));
	}

	@Test
	void aResetForgetsTheGroupAndAPurgeEveryGroupOfItsDatasource() throws IOException {
		DataSourceProperties bis = datasource("shop-bis.yml", "shop", "https://shop.example/bis.csv");
		DataSourceProperties other = datasource("other.yml", "other", "https://other.example/a.csv");
		pass(Map.of(url(0), List.of(line(1, "price", "10")), url(1), List.of()));
		long bisPass = journal.startPass(List.of(bis, other), List.of(bis, other));
		read("https://shop.example/bis.csv", "shop-bis.yml", now.get(), bisPass, List.of(line(1, "p", "1")),
				FeedReadOutcome.OK);
		read("https://other.example/a.csv", "other.yml", now.get(), bisPass, List.of(line(1, "p", "1")),
				FeedReadOutcome.OK);
		// A run left open by a read still running
		start(url(0), now.get() + 1, null);

		assertThat(registry.resetDatasource("shop")).containsExactly("shop-bis.yml", "shop.yml");

		assertThat(registry.reports()).containsOnlyKeys("other.yml");
		try (Stream<Path> files = Files.list(dir.resolve("registry"))) {
			assertThat(files.map(file -> file.getFileName().toString())).filteredOn(name -> name.startsWith("shop"))
					.isEmpty();
		}
		assertThat(registry.reset("shop.yml")).isFalse();
		assertThat(registry.reset("other.yml")).isTrue();
		assertThat(registry.reports()).isEmpty();

		// The next pass is compared to nothing
		now.addAndGet(DAY);
		pass(Map.of(url(0), List.of(line(1, "price", "10")), url(1), List.of()));
		assertThat(lastReport().startedFrom()).isEqualTo("missing");
		assertThat(lastReport().added()).isEqualTo(1);
	}

	// ---- Mode on (GOU-5707): the passes are hours apart in one day, so that no line is due for its weekly reread. No
	// aggregation here, write() confirms every line: which offers a product really shows is in FeedLineSkippingTest

	@Test
	void aLineWrittenAndUnchangedIsSkippedAndAChangedPriceIsSent() {
		skip();
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"), line(3, "price", "30"))).hasSize(3);
		assertThat(sent).extracting(DataFragment::getExpiresAt)
				.containsOnly(READ_AT + Duration.ofDays(8).toMillis());
		write();

		// A fall: a rise within 12 h would not be shown, so not confirmed
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "19"), line(3, "price", "30")))
				.containsExactly(ean(2));
		write();
		// The skipped lines are seen: entries kept, and counted as identical
		assertThat(lastReport().kind()).isEqualTo("PASS_COMPLETE");
		assertThat(lastReport().identical()).isEqualTo(2);
		assertThat(lastReport().changed()).isEqualTo(1);
		assertThat(lastReport().entries()).isEqualTo(3);

		assertThat(passSending(line(1, "price", "10"), line(2, "price", "19"), line(3, "price", "30"))).isEmpty();
	}

	/** The activity of the datasource moves with a skipped line only when it carries an offer, as for a line read. */
	@Test
	void aSkippedLineCountsInTheActivityOfItsDatasource() {
		skip();
		passSending(line(1, "price", "10"));
		write();
		activity = new DatasourceOfferActivityService(dir.resolve("activity.json"), clock);
		skip();
		passSending(line(1, "price", "10"));
		assertThat(activity.report().datasources()).singleElement().satisfies(offers -> {
			assertThat(offers.datasourceName()).isEqualTo("shop");
			assertThat(offers.market()).isEqualTo(Market.FR);
			assertThat(offers.lastOfferSeen()).isEqualTo(now.get());
		});
		write();

		activity = new DatasourceOfferActivityService(dir.resolve("other-activity.json"), clock);
		skip();
		offerOfFragments = false;
		passSending(line(2, "price", "20"));
		write();
		assertThat(passSending(line(2, "price", "20"))).isEmpty();
		assertThat(activity.report().datasources()).isEmpty();
	}

	/** A batch lost, or a document refused by Elasticsearch: neither is confirmed, the line comes back. */
	@Test
	void aLineWhoseWriteIsNotConfirmedIsSentAgain() {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write(ean(2));

		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"))).containsExactly(ean(2));
		write();
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"))).isEmpty();
	}

	@Test
	void aPassIsMergedOnceItsWritesHaveEndedAndTheNextOneSkipsNothingMeanwhile() {
		skip();
		passSending(line(1, "price", "10"));
		writesEnded.set(false);
		registry.commitWritten();
		assertThat(registry.reports()).isEmpty();

		assertThat(passSending(line(1, "price", "10"))).as("the former pass is not merged").containsExactly(ean(1));
		assertThat(registry.reports()).isEmpty();

		write();
		// The first one was merged while the second went on: it removed nothing (GOU-5708)
		assertThat(registry.reports().get("shop.yml")).extracting(LineRegistryPassReport::kind)
				.containsExactly("PASS_COMPLETE", "PASS_INCOMPLETE");
		assertThat(passSending(line(1, "price", "10"))).isEmpty();
		write();

		// The state still says 10 while the write of 11 waits: 10, back meanwhile, is not what the index will hold
		assertThat(passSending(line(1, "price", "11"))).containsExactly(ean(1));
		assertThat(passSending(line(1, "price", "10"))).containsExactly(ean(1));
	}

	/**
	 * The api is killed after Elasticsearch wrote a changed price, before the registry recorded its line: the former
	 * line, back at the next pass, must not be taken for the one in the index.
	 */
	@Test
	void aLineUnseenByARunCutByAStopIsSentAgain() {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();

		now.addAndGet(HOUR);
		long cut = journal.startPass(List.of(shop), List.of(shop));
		FeedLineRead read = start(url(0), now.get(), cut);
		assertThat(send(read, line(1, "price", "11"))).isTrue();
		sent.forEach(fragment -> fragment.getOnWritten().run());
		sent.clear();
		skip();

		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"))).containsExactly(ean(1), ean(2));
		write();
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"))).isEmpty();
	}

	/** The resumed pass goes on with the run of the killed api: it skips nothing. */
	@Test
	void aRunThatGoesOnAfterAStopSkipsNothing() {
		skip();
		passSending(line(1, "price", "10"));
		write();

		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		start(url(0), now.get(), pass);
		skip();
		assertThat(sending(url(0), now.get() + 1, pass, FeedReadOutcome.OK, line(1, "price", "10")))
				.containsExactly(ean(1));
	}

	@Test
	void aProductOfACategoryIsAlwaysSentFromTheFileAfterItsEntry() {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();

		// The product enters between the two files of the pass
		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		assertThat(sending(url(0), now.get(), pass, FeedReadOutcome.OK, line(1, "price", "10"))).isEmpty();
		categories = () -> new long[] { Long.parseLong(ean(1)) };
		assertThat(sending(url(1), now.get() + 1, pass, FeedReadOutcome.OK, line(1, "price", "10"), line(2, "price", "20")))
				.containsExactly(ean(1));
		assertThat(sent.getFirst().getExpiresAt()).as("2-day rule in a category").isNull();
		write();
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"))).containsExactly(ean(1));
		write();

		// Out of the category, its offer has no end of validity yet: sent once more, then skipped
		categories = () -> new long[0];
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"))).containsExactly(ean(1));
		write();
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"))).isEmpty();
	}

	@Test
	void withoutTheListOfTheProductsInACategoryNothingIsSkippedNorExtended() {
		skip();
		passSending(line(1, "price", "10"));
		write();
		categories = () -> null;
		assertThat(passSending(line(1, "price", "10"))).containsExactly(ean(1));
		assertThat(sent.getFirst().getExpiresAt()).isNull();
		assertThat(sent.getFirst().getOnWritten()).isNull();
	}

	@Test
	void aGtinWithSeveralLinesAtTheMerchantIsNeverSkipped() {
		skip();
		passSending(line(1, "price", "10"), line(1, "price", "11"), line(2, "price", "20"), line(3, "price", "30"));
		write();
		assertThat(passSending(line(1, "price", "10"), line(1, "price", "11"), line(2, "price", "20"),
				line(3, "price", "30"))).containsExactly(ean(1), ean(1));
		write();

		// Another group of the same datasource has the GTIN 2
		now.addAndGet(HOUR);
		sending("https://shop.example/c.csv", "shop-2.yml", now.get(), null, FeedReadOutcome.OK, line(2, "price", "22"));
		write();
		assertThat(passSending(line(2, "price", "20"), line(3, "price", "30"))).containsExactly(ean(2));
	}

	/** The offer of a line skipped while a second line appears leaves the product: both are sent at the next pass. */
	@Test
	void aSecondLineBringsTheFirstOneBackAtTheNextPass() {
		skip();
		passSending(line(1, "price", "10"));
		write();
		assertThat(passSending(line(1, "price", "10"), line(1, "price", "12"))).containsExactly(ean(1));
		write();
		assertThat(passSending(line(1, "price", "10"), line(1, "price", "12"))).containsExactly(ean(1), ean(1));
	}

	/** The cheaper line, sent last, leaves the state first: the other one is not taken for the offer of the product. */
	@Test
	void theLineLeftAloneByAnIncompletePassIsSentAgain() {
		skip();
		now.addAndGet(HOUR);
		long first = now.get();
		String gtin = ean(1);
		assertThat(FeedLineSkipIndex.dueForReread(Long.parseLong(gtin), FeedLineStamp.dayOf(first),
				FeedLineStamp.dayOf(first) + 2)).as("not due for its weekly reread").isFalse();
		long pass = journal.startPass(List.of(shop), List.of(shop));
		sending(url(0), first, pass, FeedReadOutcome.OK, line(1, "price", "8"));
		sending(url(1), first + 1, pass, FeedReadOutcome.OK, line(1, "price", "10"));
		write();

		now.set(first + 1 + FeedLineRegistryService.KEEP_UNSEEN.toMillis());
		pass = journal.startPass(List.of(shop), List.of(shop));
		sending(url(0), now.get(), pass, FeedReadOutcome.FAILED);
		sending(url(1), now.get() + 1, pass, FeedReadOutcome.FAILED);
		write();
		assertThat(lastReport().entries()).as("the line at 10 alone").isEqualTo(1);
		assertThat(passSending(line(1, "price", "10"))).containsExactly(gtin);
		write();
		assertThat(passSending(line(1, "price", "10"))).isEmpty();
	}

	@Test
	void tooManyLinesForTheIndexSkipNothing() throws IOException {
		assertThat(FeedLineSkipIndex.build(null, 44_739_243, List.of(), 0, dir.resolve("large.skip"))).isNull();
	}

	@Test
	void everyLineIsSentAgainWithinSevenDaysSpreadOverTheDays() {
		skip();
		Line[] lines = java.util.stream.LongStream.rangeClosed(1, 700).mapToObj(i -> line(i, "price", "10"))
				.toArray(Line[]::new);
		assertThat(passSending(lines)).hasSize(700);
		write();
		List<String> week = new ArrayList<>();
		for (int day = 1; day <= 7; day++) {
			now.addAndGet(DAY - HOUR);
			List<String> today = passSending(lines);
			assertThat(today).as("day %d", day).hasSizeBetween(60, 140);
			week.addAll(today);
			write();
		}
		assertThat(week).hasSize(700).doesNotHaveDuplicates();

		// No pass during two days: their lines are caught up by the next one
		now.addAndGet(3 * DAY - HOUR);
		assertThat(passSending(lines)).hasSizeBetween(240, 360);
	}

	@Test
	void aReadOutsideAPassSkipsTheUnchangedLinesAndForgetsTheFormerOnes() {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"), line(3, "price", "30"));
		write();

		now.addAndGet(HOUR);
		assertThat(sending(url(0), now.get(), null, FeedReadOutcome.OK, line(1, "price", "10"), line(2, "price", "19")))
				.containsExactly(ean(2));
		write();
		assertThat(lastReport().kind()).isEqualTo("OFF_PASS");
		assertThat(lastReport().entries()).as("nothing removed, one replaced").isEqualTo(3);

		// The price of the pass is back: it is no longer the one in the index
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"), line(3, "price", "30")))
				.containsExactly(ean(2));
	}

	/** A line of an incomplete pass replaces the former one too, which is not kept 48 h as a second line. */
	@Test
	void aLineChangedInAnIncompletePassIsSkippedAtTheNextOne() {
		skip();
		passSending(line(1, "price", "10"));
		write();
		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		sending(url(0), now.get(), pass, FeedReadOutcome.OK, line(1, "price", "9"));
		sending(url(1), now.get() + 1, pass, FeedReadOutcome.FAILED);
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(passSending(line(1, "price", "9"))).isEmpty();
	}

	/** Two runs overlap and see two prices: which write came last is unknown, the line is sent again. */
	@Test
	void aLineSeenChangedByAnOverlappingRunIsNotTrusted() {
		skip();
		passSending(line(1, "price", "10"));
		write();
		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		sending(url(0), now.get(), pass, FeedReadOutcome.OK, line(1, "price", "11"));
		sending(url(0), now.get() + 10, null, FeedReadOutcome.OK, line(1, "price", "12"));
		write();
		sending(url(1), now.get() + 20, pass, FeedReadOutcome.OK);
		write();
		assertThat(passSending(line(1, "price", "11"))).containsExactly(ean(1));
	}

	@Test
	void linesSentWithoutTheRegistryMakeTheUnseenEntriesUntrusted() {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();
		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		FeedLineRead read = start(url(0), now.get(), pass);
		assertThat(send(read, line(1, "price", "10"))).isFalse();
		read.abandoned();
		journal.readEnded(FeedKeys.of("shop.yml", url(0)), now.get(), FeedReadOutcome.OK, 2, 2, null);
		read.ended(FeedReadOutcome.FAILED, 0);
		sending(url(1), now.get() + 1, null, FeedReadOutcome.OK);
		sending(url(1), now.get() + 2, pass, FeedReadOutcome.FAILED);
		write();
		assertThat(passSending(line(1, "price", "10"), line(2, "price", "20"))).containsExactly(ean(2));
	}

	@Test
	void aFailedMergeSendsEverythingAgain() throws IOException {
		skip();
		passSending(line(1, "price", "10"));
		write();
		// The merge cannot write its new state; it removes this empty folder like a file cut short
		Files.createDirectory(Path.of(stateFile() + ".tmp"));
		passSending(line(1, "price", "10"));
		write();
		assertThat(stateFile()).doesNotExist();
		assertThat(passSending(line(1, "price", "10"))).containsExactly(ean(1));
	}

	/** The offers change without the registry out of the mode on: what it knew is not trusted when it comes back. */
	@Test
	void theStateOfAModeIsNeverTrustedByTheOther() {
		pass(Map.of(url(0), List.of(line(1, "price", "10"))));
		skip();
		assertThat(passSending(line(1, "price", "10"))).as("measured, never confirmed").containsExactly(ean(1));
		write();
		assertThat(passSending(line(1, "price", "10"))).isEmpty();
		write();

		registry = newRegistry();
		assertThat(stateFile()).as("dropped at the start in off or measure").doesNotExist();
		skip();
		assertThat(passSending(line(1, "price", "10"))).containsExactly(ean(1));
	}

	/** In measure the offers are those of off: nothing skipped, no end of validity, no write followed. */
	@Test
	void measureSkipsNothingAndLeavesTheFragments() {
		for (int i = 0; i < 2; i++) {
			assertThat(passSending(line(1, "price", "10"))).containsExactly(ean(1));
			assertThat(sent).allSatisfy(fragment -> {
				assertThat(fragment.getExpiresAt()).isNull();
				assertThat(fragment.getOnWritten()).isNull();
			});
			// Merged at the end of its last read, whatever the writes
			assertThat(lastReport().runId()).isEqualTo(now.get());
			sent.clear();
		}
	}

	// ---- Mode on, removal of the absent offers (GOU-5708): what the registry lets go, and when

	/** The journal alone proves no pass: a read cut or falling in volume is judged later, by the expiry by feed read. */
	@Test
	void aPassRemovesWhatItDidNotSeeOnlyOnceItIsProvenComplete() throws IOException {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();
		long seenAt = now.get();

		verdict = PassVerdict.PENDING;
		assertThat(passSending(line(1, "price", "10"))).isEmpty();
		long pass = now.get();
		write();
		assertThat(registry.reports().get("shop.yml")).as("not judged yet: not merged").hasSize(1);
		assertThat(registry.isMerging("shop.yml")).isTrue();
		assertThat(registry.isAbsent("shop.yml", id(2), seenAt)).isFalse();
		assertThat(handedOver()).isEmpty();

		verdict = PassVerdict.COMPLETE;
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_COMPLETE");
		assertThat(lastReport().removed()).isEqualTo(1);
		assertThat(lastReport().entries()).isEqualTo(1);
		assertThat(lastReport().skipped()).isEqualTo(1);
		assertThat(lastReport().identicalSent()).isZero();
		assertThat(lastReport().unfollowed()).isEqualTo(1);
		assertThat(handedOver()).containsExactly(id(2));
		assertThat(registry.isMerging("shop.yml")).isFalse();
		// Gone: an offer of the GTIN the registry no longer holds, seen before the start of the pass
		assertThat(registry.isAbsent("shop.yml", id(2), seenAt)).isTrue();
		assertThat(registry.isAbsent("shop.yml", id(2), pass)).as("seen since the pass started").isFalse();
		assertThat(registry.isAbsent("shop.yml", id(1), seenAt)).as("still held").isFalse();
		assertThat(registry.isAbsent("other.yml", id(2), seenAt)).as("another group").isFalse();

		// A restart keeps the answer, a reset forgets it
		skip();
		assertThat(registry.isAbsent("shop.yml", id(2), seenAt)).isTrue();
		assertThat(registry.isAbsent("shop.yml", id(1), seenAt)).isFalse();
		registry.reset("shop.yml");
		assertThat(registry.isAbsent("shop.yml", id(2), seenAt)).isFalse();
	}

	@Test
	void aPassNeverJudgedIsMergedAsIncompleteAfterFifteenMinutes() throws IOException {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();

		verdict = PassVerdict.PENDING;
		passSending(line(1, "price", "10"));
		write();
		now.addAndGet(Duration.ofMinutes(14).toMillis());
		write();
		assertThat(registry.reports().get("shop.yml")).hasSize(1);

		now.addAndGet(Duration.ofMinutes(1).toMillis());
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport().removed()).isZero();
		assertThat(lastReport().keptAbsent()).isEqualTo(1);
		assertThat(lastReport().unfollowed()).isZero();
		assertThat(handedOver()).isEmpty();
		assertThat(registry.isAbsent("shop.yml", id(2), T0)).isFalse();
	}

	/** A feed cut by its network, a volume that falls, offers that do not expire by feed read: 48 h after the last time seen. */
	@Test
	void aPassNotProvenRemovesItsUnseenEntries48HoursAfterTheyWereSeen() throws IOException {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();
		long seenAt = now.get();

		verdict = PassVerdict.INCOMPLETE;
		now.addAndGet(46 * HOUR);
		passSending(line(1, "price", "10"));
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport().keptAbsent()).isEqualTo(1);
		assertThat(lastReport().unfollowed()).isZero();
		assertThat(handedOver()).isEmpty();

		now.addAndGet(HOUR);
		passSending(line(1, "price", "10"));
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport().removed()).isEqualTo(1);
		assertThat(lastReport().unfollowed()).isEqualTo(1);
		assertThat(handedOver()).containsExactly(id(2));
		// No pass proven complete since its offer was seen: only the hand-over makes it go
		assertThat(registry.isAbsent("shop.yml", id(2), seenAt)).isFalse();
	}

	/** A line seen but not recorded would pass for absent: the run of a pass resumed after a stop removes nothing at once. */
	@Test
	void aRunThatDidNotRecordEveryLineRemovesNothingAtOnce() throws IOException {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();

		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		start(url(0), now.get(), pass);
		skip();
		sending(url(0), now.get() + 1, pass, FeedReadOutcome.OK, line(1, "price", "10"));
		sending(url(1), now.get() + 2, pass, FeedReadOutcome.OK);
		write();
		assertThat(lastReport().afterRestart()).isTrue();
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport().removed()).isZero();
		assertThat(handedOver()).isEmpty();
	}

	/**
	 * The api is stopped right after the merge of a pass, and the pass resumed reads its last file again (GOU-5539): the
	 * run opened again under the same id finds no observations, and holds this file alone. It did not read the other
	 * files of the pass: it removes nothing at once, although the journal still proves the pass.
	 */
	@Test
	void aPassResumedAfterItsMergeRemovesNothingAtOnce() throws IOException {
		skip();
		twoFilesSending();
		write();
		long seenAt = now.get() + 1;
		long pass = twoFilesSending();
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_COMPLETE");
		assertThat(lastReport().entries()).isEqualTo(3);

		skip();
		assertThat(sending(url(1), now.get() + 2, pass, FeedReadOutcome.OK, line(3, "price", "30"))).isEmpty();
		write();
		assertThat(registry.reports().get("shop.yml")).hasSize(3);
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport().removed()).isZero();
		assertThat(lastReport().entries()).isEqualTo(3);
		assertThat(handedOver()).isEmpty();
		assertThat(registry.isAbsent("shop.yml", id(1), seenAt)).isFalse();
	}

	/**
	 * A group reset between two files of a pass, or whose files were deleted: the run opened again holds the last file
	 * alone, and the lines of the first one were skipped. Their offers are not gone.
	 */
	@Test
	void aGroupResetBetweenTwoFilesOfAPassRemovesNothingAtOnce() throws IOException {
		skip();
		twoFilesSending();
		write();
		long seenAt = now.get() + 1;

		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		assertThat(sending(url(0), now.get(), pass, FeedReadOutcome.OK, line(1, "price", "10"), line(2, "price", "20")))
				.as("skipped: their offers keep the date of the first pass").isEmpty();
		assertThat(registry.reset("shop.yml")).isTrue();
		sending(url(1), now.get() + 1, pass, FeedReadOutcome.OK, line(3, "price", "30"));
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport().entries()).isEqualTo(1);
		assertThat(handedOver()).isEmpty();
		assertThat(registry.isAbsent("shop.yml", id(1), seenAt)).isFalse();
		assertThat(registry.isAbsent("shop.yml", id(2), seenAt)).isFalse();
	}

	/**
	 * The run of a pass that read each of its files itself stays complete: with a file read twice by the pass, with a
	 * file read again by hand and merged meanwhile.
	 */
	@Test
	void aPassThatReadEachOfItsFilesIsCompleteEvenWithAFileReadAgain() throws IOException {
		skip();
		twoFilesSending();
		write();

		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		sending(url(0), now.get(), pass, FeedReadOutcome.OK, line(1, "price", "10"));
		sending(url(0), now.get() + 1, pass, FeedReadOutcome.OK, line(1, "price", "10"));
		sending(url(0), now.get() + 2, null, FeedReadOutcome.OK, line(1, "price", "10"));
		write();
		assertThat(lastReport().kind()).isEqualTo("OFF_PASS");
		sending(url(1), now.get() + 3, pass, FeedReadOutcome.OK, line(3, "price", "30"));
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_COMPLETE");
		assertThat(lastReport().removed()).isEqualTo(1);
		assertThat(handedOver()).containsExactly(id(2));
	}

	/** A datasource of the group without URL: its pass is incomplete for the journal, as before, and still merged. */
	@Test
	void aPassOfAGroupWithAUrlMissingIsMergedAsIncomplete() throws IOException {
		skip();
		DataSourceProperties withoutUrl = datasource("shop.yml", "shop-2");
		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop, withoutUrl), List.of(shop, withoutUrl));
		sending(url(0), now.get(), pass, FeedReadOutcome.OK, line(1, "price", "10"));
		sending(url(1), now.get() + 1, pass, FeedReadOutcome.OK, line(3, "price", "30"));
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport().entries()).isEqualTo(2);
	}

	/** One hour later, a pass of shop.yml: two lines in its first file, one in the second. @return its start */
	private long twoFilesSending() {
		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		sending(url(0), now.get(), pass, FeedReadOutcome.OK, line(1, "price", "10"), line(2, "price", "20"));
		sending(url(1), now.get() + 1, pass, FeedReadOutcome.OK, line(3, "price", "30"));
		return pass;
	}

	/** Feed down, frozen or out of the configuration: no run merges its group any more, the clock does. */
	@Test
	void aGroupNoLongerReadLosesItsEntries48HoursAfterTheyWereSeen() throws IOException {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();

		now.addAndGet(47 * HOUR);
		registry.commitWritten();
		assertThat(registry.reports().get("shop.yml")).hasSize(1);
		assertThat(handedOver()).isEmpty();

		// Even after a restart, which knows no group before its first read
		now.addAndGet(2 * HOUR);
		skip();
		registry.commitWritten();
		assertThat(lastReport().kind()).isEqualTo("NO_READ");
		assertThat(lastReport().removed()).isEqualTo(2);
		assertThat(lastReport().entries()).isZero();
		assertThat(lastReport().unfollowed()).isEqualTo(2);
		assertThat(handedOver()).containsExactlyInAnyOrder(id(1), id(2));

		registry.commitWritten();
		assertThat(registry.reports().get("shop.yml")).as("nothing left to remove").hasSize(2);
	}

	/**
	 * A group no longer read is merged by the clock once per file, 48 h after each was read: these reports do not push
	 * out those of its passes, and the GTINs of each merge wait in their own file.
	 */
	@Test
	void theMergesByTheClockLeaveTheReportsOfThePassesAndTheGtinsStillWaiting() throws IOException {
		skip();
		for (int pass = 0; pass < 4; pass++) {
			twoFilesSending();
			write();
		}
		long lastRead = now.get();
		assertThat(registry.reports().get("shop.yml")).hasSize(4);

		now.set(lastRead + 48 * HOUR + 1);
		registry.commitWritten();
		assertThat(lastReport().kind()).isEqualTo("NO_READ");
		assertThat(lastReport().removed()).as("the first file, read 1 ms before the second").isEqualTo(2);
		now.addAndGet(1);
		registry.commitWritten();
		assertThat(lastReport().removed()).isEqualTo(1);
		assertThat(registry.reports().get("shop.yml")).extracting(LineRegistryPassReport::kind)
				.containsExactly("NO_READ", "PASS_COMPLETE", "PASS_COMPLETE", "PASS_COMPLETE", "PASS_COMPLETE");
		assertThat(handedOver()).containsExactlyInAnyOrder(id(1), id(2), id(3));

		// A stop left the GTINs of a merge not ended: dropped at the start, those handed over stay
		Path registryFolder = dir.resolve("registry");
		Path halfWritten = Files.createFile(registryFolder.resolve("shop.yml-0.1.2" + FeedLineAbsentOffers.SUFFIX + ".new"));
		skip();
		assertThat(halfWritten).doesNotExist();
		assertThat(handedOver()).containsExactlyInAnyOrder(id(1), id(2), id(3));
	}

	/**
	 * A run opened again under the id of its pass hands GTINs over in its turn: those of its first merge, still
	 * waiting, are not replaced. The files are named by their merge too.
	 */
	@Test
	void theGtinsHandedOverByARunStayWhenItIsOpenedAgainAndMerged() throws IOException {
		skip();
		twoFilesSending();
		write();
		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		sending(url(0), now.get(), pass, FeedReadOutcome.OK, line(1, "price", "10"));
		sending(url(1), now.get() + 1, pass, FeedReadOutcome.OK, line(3, "price", "30"));
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_COMPLETE");
		assertThat(handedOver()).containsExactly(id(2));

		// The api restarts, and the pass is resumed at its last file more than 48 h later: the line of the first file
		// was not seen for 48 h
		now.addAndGet(49 * HOUR);
		skip();
		sending(url(1), now.get(), pass, FeedReadOutcome.OK, line(3, "price", "30"));
		write();
		assertThat(lastReport().runId()).isEqualTo(pass);
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(handedOver()).containsExactlyInAnyOrder(id(2), id(1));
	}

	/**
	 * The GTINs of a merge are in place before its state: after a stop between the two they are handed over all the
	 * same, where the other order would leave a state that forgot them and a file never read. The folder is watched:
	 * nothing can stop the merge between its two moves.
	 */
	@Test
	@EnabledOnOs(OS.LINUX)
	void theGtinsOfAMergeAreInPlaceBeforeItsState() throws Exception {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();
		assertThat(passSending(line(1, "price", "10"))).isEmpty();

		List<String> moved = new ArrayList<>();
		try (WatchService watcher = dir.getFileSystem().newWatchService()) {
			dir.resolve("registry").register(watcher, StandardWatchEventKinds.ENTRY_CREATE);
			write();
			for (WatchKey key = watcher.poll(5, TimeUnit.SECONDS); key != null && moved.size() < 2; key = watcher.poll(1,
					TimeUnit.SECONDS)) {
				key.pollEvents().stream().map(event -> String.valueOf(event.context()))
						.filter(name -> name.endsWith(FeedLineAbsentOffers.SUFFIX) || name.endsWith(".reg")).forEach(moved::add);
				key.reset();
			}
		}
		assertThat(handedOver()).containsExactly(id(2));
		assertThat(moved).hasSize(2);
		assertThat(moved.get(0)).endsWith(FeedLineAbsentOffers.SUFFIX);
		assertThat(moved.get(1)).endsWith(".reg");
	}

	/** A read not merged yet may have skipped a line the pass did not see: nothing is removed while it goes on. */
	@Test
	void aPassMergedWhileAnotherRunGoesOnRemovesNothing() throws IOException {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();

		FeedLineRead byHand = start(url(0), now.get() + 5, null);
		assertThat(byHand.skips(line(2, "price", "20").fingerprint(), Market.FR)).isTrue();
		passSending(line(1, "price", "10"));
		write();
		assertThat(lastReport().kind()).isEqualTo("PASS_INCOMPLETE");
		assertThat(lastReport().removed()).isZero();
		assertThat(lastReport().unfollowed()).isZero();
		assertThat(handedOver()).isEmpty();
		assertThat(registry.isAbsent("shop.yml", id(2), T0)).isFalse();
	}

	/** Measure writes what it wrote before GOU-5708 and removes nothing by the clock: off and measure are left as they were. */
	@Test
	void measureKeepsItsFilesAndRemovesNothingByTheClock() throws IOException {
		pass(Map.of(url(0), List.of(line(1, "price", "10"), line(2, "price", "20"))));
		now.addAndGet(HOUR);
		pass(Map.of(url(0), List.of(line(1, "price", "10"))));
		assertThat(lastReport().kind()).isEqualTo("PASS_COMPLETE");
		assertThat(lastReport().removed()).isEqualTo(1);
		assertThat(lastReport().skipped()).isNull();
		assertThat(lastReport().identicalSent()).isNull();
		assertThat(lastReport().unfollowed()).isNull();
		byte[] state = Files.readAllBytes(stateFile());
		assertThat(ByteBuffer.wrap(state).getInt(4)).isEqualTo(FeedLineRegistryFiles.VERSION);
		for (int i = FeedLineRegistryFiles.HEADER - 24; i < FeedLineRegistryFiles.HEADER; i++) {
			assertThat(state[i]).as("byte %d of the header", i).isZero();
		}
		assertThat(handedOver()).isEmpty();

		now.addAndGet(72 * HOUR);
		registry.commitWritten();
		assertThat(Files.readAllBytes(stateFile())).isEqualTo(state);
		assertThat(registry.reports().get("shop.yml")).hasSize(2);
		assertThat(registry.isMerging("shop.yml")).isFalse();
		assertThat(registry.isAbsent("shop.yml", id(2), T0)).isFalse();
		assertThat(handedOver()).isEmpty();
	}

	/** Out of on, every offer lives 2 days again: what was left to take away from them is dropped with the states. */
	@Test
	void leavingOnDropsTheGtinsHandedOver() throws IOException {
		skip();
		passSending(line(1, "price", "10"), line(2, "price", "20"));
		write();
		passSending(line(1, "price", "10"));
		write();
		assertThat(handedOver()).containsExactly(id(2));

		registry = newRegistry();
		assertThat(handedOver()).isEmpty();
		assertThat(stateFile()).doesNotExist();
	}

	private long id(long gtin) {
		return barcodes.toProductId(ean(gtin));
	}

	/** GTINs the merges left for {@link FeedLineAbsentOffers}, no remover being given to the registry here. */
	private List<Long> handedOver() throws IOException {
		List<Long> gtins = new ArrayList<>();
		try (DirectoryStream<Path> files = Files.newDirectoryStream(dir.resolve("registry"), "*" + FeedLineAbsentOffers.SUFFIX)) {
			for (Path file : files) {
				try (FeedLineRegistryFiles.RecordReader reader = new FeedLineRegistryFiles.RecordReader(file,
						FeedLineRegistryFiles.HEADER, 0)) {
					while (reader.next()) {
						gtins.add(reader.gtin);
					}
				}
			}
		}
		return gtins;
	}

	private static final long HOUR = Duration.ofHours(1).toMillis();

	/** Date of the offers, given by the parsing. */
	private static final long READ_AT = T0 + 5;

	/** Fragments sent and not written yet. */
	private final List<DataFragment> sent = new ArrayList<>();

	private final AtomicBoolean writesEnded = new AtomicBoolean();

	private DatasourceOfferActivityService activity;

	/** What the reads of the passes prove, see {@link OfferExpiryByFeedRead#verdict}. */
	private PassVerdict verdict = PassVerdict.COMPLETE;

	private boolean offerOfFragments = true;

	/** Starts the api in mode on, over the files left by the former registry. */
	private void skip() {
		if (activity == null) {
			activity = new DatasourceOfferActivityService(dir.resolve("activity-0.json"), clock);
		}
		registry = new FeedLineRegistryService(dir.resolve("registry"), journal, barcodes, () -> categories.get(), clock,
				new FeedLineRegistryService.Skipping(() -> writesEnded::get, activity, (group, pass) -> verdict, null));
	}

	/** One hour later, a pass of shop.yml with these lines in its first file. @return the GTINs sent */
	private List<String> passSending(Line... lines) {
		now.addAndGet(HOUR);
		long pass = journal.startPass(List.of(shop), List.of(shop));
		List<String> gtins = sending(url(0), now.get(), pass, FeedReadOutcome.OK, lines);
		sending(url(1), now.get() + 1, pass, FeedReadOutcome.OK);
		return gtins;
	}

	private List<String> sending(String url, long startedAt, Long pass, FeedReadOutcome outcome, Line... lines) {
		return sending(url, "shop.yml", startedAt, pass, outcome, lines);
	}

	private List<String> sending(String url, String group, long startedAt, Long pass, FeedReadOutcome outcome,
			Line... lines) {
		String key = FeedKeys.of(group, url);
		journal.readStarted(key, group, startedAt, pass, null);
		FeedLineRead read = registry.readStarted(key, group, "shop", startedAt, pass, null);
		List<String> gtins = Stream.of(lines).filter(line -> send(read, line)).map(Line::gtin).toList();
		journal.readEnded(key, startedAt, outcome, lines.length, lines.length, null);
		read.ended(outcome, 0);
		return gtins;
	}

	/** Reads a line as the worker does. @return true when its fragment was sent */
	private boolean send(FeedLineRead read, Line line) {
		if (read.skips(line.fingerprint(), Market.FR)) {
			return false;
		}
		DataFragment fragment = new DataFragment();
		fragment.addReferentielAttribute(ReferentielKey.GTIN, line.gtin());
		fragment.setLastIndexationDate(READ_AT);
		if (offerOfFragments) {
			fragment.setPrice(new Price(10.0, Currency.EUR));
		}
		read.sending(fragment, line.fingerprint());
		sent.add(fragment);
		line.tell(read);
		return true;
	}

	/** Ends the writes of what was sent, all confirmed but these GTINs, then runs the scheduled merge. */
	private void write(String... notWritten) {
		sent.stream().filter(fragment -> fragment.getOnWritten() != null && !List.of(notWritten).contains(fragment.gtin()))
				.forEach(fragment -> fragment.getOnWritten().run());
		sent.clear();
		writesEnded.set(true);
		registry.commitWritten();
		writesEnded.set(false);
	}

	private Path stateFile() {
		return dir.resolve("registry").resolve(FeedLineRegistryFiles.safeName("shop.yml") + ".reg");
	}

	/**
	 * Heap of a registry of many entries, run by hand with a small heap (pull request of GOU-5704):
	 * {@code mvn -pl api test -Dtest=FeedLineRegistryServiceTest#theHeapDoesNotGrowWithTheEntries
	 * -Dfeed.line.registry.entries=5000000 -DargLine=-Xmx32m}. Two passes of distinct GTINs, the second one with a line in
	 * a hundred changed. Prints the peak of the heap used after each pass.
	 */
	@Test
	@EnabledIfSystemProperty(named = "feed.line.registry.entries", matches = "\\d+")
	void theHeapDoesNotGrowWithTheEntries() {
		long entries = Long.parseLong(System.getProperty("feed.line.registry.entries"));
		java.lang.management.MemoryMXBean memory = java.lang.management.ManagementFactory.getMemoryMXBean();
		for (int pass = 0; pass < 2; pass++) {
			long passStartedAt = journal.startPass(List.of(shop), List.of(shop));
			for (int file = 0; file < 2; file++) {
				String key = FeedKeys.of("shop.yml", url(file));
				long startedAt = now.get() + file;
				journal.readStarted(key, "shop.yml", startedAt, passStartedAt, null);
				FeedLineRead read = registry.readStarted(key, "shop.yml", "shop", startedAt, passStartedAt, null);
				for (long i = 1 + file; i <= entries; i += 2) {
					line(i, "price", pass == 1 && i % 100 == 0 ? "2" : "1", "name", "Product " + i).tell(read);
				}
				journal.readEnded(key, startedAt, FeedReadOutcome.OK, entries / 2, entries / 2, null);
				read.ended(FeedReadOutcome.OK, 0);
			}
			System.gc();
			LineRegistryPassReport report = lastReport();
			System.out.printf("Feed line registry, %d entries, max heap %d MB: pass %d, %d identical, %d changed, commit %d ms,"
					+ " state %d MB, heap used after GC %d MB%n", report.entries(),
					Runtime.getRuntime().maxMemory() >> 20, pass + 1, report.identical(), report.changed(),
					report.commitMs(), report.stateBytes() >> 20, memory.getHeapMemoryUsage().getUsed() >> 20);
			assertThat(report.entries()).isEqualTo(entries);
			now.addAndGet(DAY);
		}
	}

	/** A line of a feed: its GTIN (none below 1) and its columns; or a refused line. */
	private record Line(String gtin, FeedLineFingerprint.Line fingerprint) {

		static final Line REFUSED = new Line(null, null);

		void tell(FeedLineRead read) {
			if (fingerprint == null) {
				read.refused();
			} else {
				read.accepted(gtin, fingerprint);
			}
		}
	}

	private static Line line(long gtin, String... columns) {
		Map<String, String> values = new LinkedHashMap<>();
		values.put("ean", gtin < 1 ? "" : ean(gtin));
		for (int i = 0; i < columns.length; i += 2) {
			values.put(columns[i], columns[i + 1]);
		}
		return new Line(gtin < 1 ? null : ean(gtin), FeedLineFingerprint.of(SEED, values));
	}

	/** A line whose columns take the kinds the default columns of the parsing give them (GOU-5714). */
	private static Line typed(long gtin, String... columns) {
		Map<String, String> values = new LinkedHashMap<>();
		values.put("ean", ean(gtin));
		for (int i = 0; i < columns.length; i += 2) {
			values.put(columns[i], columns[i + 1]);
		}
		return new Line(ean(gtin), FeedLineFingerprint.of(SEED, values, FeedLineColumns.of(null)));
	}

	private static String awinImage(String image, int feedId) {
		return "https://images2.productserve.com/?w=200&h=200&url=ssl%3Awww.shop.example%2F" + image + ".jpg&feedId="
				+ feedId + "&k=0f1e2d";
	}

	/** A valid EAN-13 of a French prefix, its check digit computed. */
	private static String ean(long n) {
		String base = String.format("376%09d", n);
		int sum = 0;
		for (int i = 0; i < 12; i++) {
			sum += (base.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
		}
		return base + (10 - sum % 10) % 10;
	}

	/** A pass of shop.yml where every file is read OK. */
	private long pass(Map<String, List<Line>> files) {
		long pass = journal.startPass(List.of(shop), List.of(shop));
		for (int file = 0; file < 2; file++) {
			read(url(file), now.get() + file, pass, files.getOrDefault(url(file), List.of()), FeedReadOutcome.OK);
		}
		return pass;
	}

	/** A pass of shop.yml where a file ends with the given outcome. */
	private long pass(Map<String, List<Line>> files, String endingUrl, FeedReadOutcome ending) {
		long pass = journal.startPass(List.of(shop), List.of(shop));
		for (int file = 0; file < 2; file++) {
			String url = url(file);
			read(url, now.get() + file, pass, files.getOrDefault(url, List.of()),
					url.equals(endingUrl) ? ending : FeedReadOutcome.OK);
		}
		return pass;
	}

	private void read(String url, long startedAt, Long pass, List<Line> lines, FeedReadOutcome outcome) {
		read(url, "shop.yml", startedAt, pass, lines, outcome);
	}

	/** A read as the worker makes it: journal first, then the registry. */
	private void read(String url, String group, long startedAt, Long pass, List<Line> lines, FeedReadOutcome outcome) {
		String key = FeedKeys.of(group, url);
		journal.readStarted(key, group, startedAt, pass, null);
		FeedLineRead read = registry.readStarted(key, group, group.startsWith("other") ? "other" : "shop", startedAt,
				pass, null);
		lines.forEach(line -> line.tell(read));
		journal.readEnded(key, startedAt, outcome, lines.size(), lines.size(), null);
		read.ended(outcome, 0);
	}

	private void readImported(String url, long startedAt, long pass, long importedAt) {
		String key = FeedKeys.of("shop.yml", url);
		journal.readStarted(key, "shop.yml", startedAt, pass, importedAt);
		FeedLineRead read = registry.readStarted(key, "shop.yml", "shop", startedAt, pass, importedAt);
		line(1 + Math.abs(url.hashCode() % 100), "price", "1").tell(read);
		journal.readEnded(key, startedAt, FeedReadOutcome.OK, 1, 1, null);
		read.ended(FeedReadOutcome.OK, 0);
	}

	private FeedLineRead start(String url, long startedAt, Long pass) {
		String key = FeedKeys.of("shop.yml", url);
		journal.readStarted(key, "shop.yml", startedAt, pass, null);
		return registry.readStarted(key, "shop.yml", "shop", startedAt, pass, null);
	}

	private LineRegistryPassReport lastReport() {
		return registry.reports().get("shop.yml").getFirst();
	}

	private FeedLineRegistryService newRegistry() {
		return new FeedLineRegistryService(dir.resolve("registry"), journal, barcodes, () -> categories.get(), clock);
	}

	private static String url(int file) {
		return file == 0 ? "https://shop.example/a.csv" : "https://shop.example/b.csv";
	}

	private static DataSourceProperties datasource(String configName, String name, String... urls) {
		DataSourceProperties ds = new DataSourceProperties();
		ds.setName(name);
		ds.setDatasourceConfigName(configName);
		CsvDataSourceProperties csv = new CsvDataSourceProperties();
		csv.setDatasourceUrls(new LinkedHashSet<>(List.of(urls)));
		ds.setCsvDatasource(csv);
		return ds;
	}
}
