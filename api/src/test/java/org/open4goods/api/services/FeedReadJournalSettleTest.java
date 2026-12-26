package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.model.FeedRead;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;

/**
 * GOU-4803: an {@code OK} read of the feed read journal is settled once the fragments queued before its end are
 * aggregated, never before, and never after a restart that lost them.
 */
class FeedReadJournalSettleTest {

	private static final String URL = "https://feeds.example.org/darty.csv?key=secret";
	private static final String KEY = FeedKeys.of("darty.yml", URL);
	private static final String OTHER_URL = "https://feeds.example.org/darty-2.csv";
	private static final String OTHER_KEY = FeedKeys.of("darty.yml", OTHER_URL);

	private static final long NOW = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();

	private static final Clock CLOCK = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC);

	@TempDir
	Path folder;

	private long queued;

	private long aggregated;

	/** Feed of the last fragment lost with a failed batch, and the date it was read. */
	private String lostFeed;

	private long lostAt;

	private final FragmentProgress progress = new FragmentProgress() {
		@Override
		public long queuedFragments() {
			return queued;
		}

		@Override
		public long aggregatedThrough() {
			return aggregated;
		}

		@Override
		public boolean lostSince(String feedKey, long since) {
			return feedKey.equals(lostFeed) && since <= lostAt;
		}
	};

	@Test
	void anOkReadIsSettledOnceTheFragmentsQueuedBeforeItsEndAreAggregated() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		journal.setFragmentProgress(progress);
		queued = 120;
		aggregated = 20;
		okRead(journal, 1_000L);

		journal.settleReads();
		assertThat(journal.lastRead(KEY)).hasValueSatisfying(read -> assertThat(read.settledAt()).isNull());

		aggregated = 119;
		journal.settleReads();
		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsOnlyNulls();

		aggregated = 120;
		journal.settleReads();
		assertThat(journal.lastRead(KEY)).hasValueSatisfying(read -> assertThat(read.settledAt()).isEqualTo(NOW));
		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsExactly(NOW);

		// Written to the journal file
		FeedReadJournalService reloaded = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		assertThat(reloaded.okReads(KEY)).extracting(FeedRead::settledAt).containsExactly(NOW);
	}

	/** GOU-5190: the import date of the feed stays with its read once ended, settled and read back from the file. */
	@Test
	void theImportDateStaysWithTheRead() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		journal.setFragmentProgress(progress);
		journal.readStarted(KEY, "darty.yml", 1_000L, null, 500L);
		journal.readEnded(KEY, 1_000L, FeedReadOutcome.OK, 100, 100, null);
		journal.settleReads();

		FeedReadJournalService reloaded = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		assertThat(reloaded.okReads(KEY)).singleElement().satisfies(read -> {
			assertThat(read.settledAt()).isEqualTo(NOW);
			assertThat(read.importedAt()).isEqualTo(500L);
		});
		assertThat(reloaded.lastRead(KEY)).isEqualTo(journal.lastRead(KEY));
	}

	@Test
	void aReadNotSettledBeforeARestartNeverSettles() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		journal.setFragmentProgress(progress);
		queued = 50;
		okRead(journal, 1_000L);

		// The api restarts: the queued fragments are lost, the counters start again
		FeedReadJournalService restarted = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		restarted.setFragmentProgress(progress);
		queued = 0;
		aggregated = 1_000;
		restarted.settleReads();

		assertThat(restarted.okReads(KEY)).extracting(FeedRead::settledAt).containsOnlyNulls();
	}

	@Test
	void withoutFragmentProgressNoReadSettles() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		okRead(journal, 1_000L);

		journal.settleReads();

		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsOnlyNulls();
	}

	@Test
	void failedReadsAreNeverSettled() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		journal.setFragmentProgress(progress);
		journal.readStarted(KEY, "darty.yml", 1_000L, null, null);
		journal.readEnded(KEY, 1_000L, FeedReadOutcome.FAILED, 0, 0, null);

		journal.settleReads();

		assertThat(journal.lastRead(KEY)).hasValueSatisfying(read -> assertThat(read.settledAt()).isNull());
	}

	/**
	 * A journal file written before GOU-4803, GOU-4952 and GOU-5190, without {@code settledAt}, passes nor import dates,
	 * is read back with unsettled reads, no pass and no import date.
	 */
	@Test
	void aJournalFileWrittenBeforeIsReadBack() throws Exception {
		Path file = folder.resolve("journal.json");
		String read = "{\"startedAt\": 1000, \"endedAt\": 2000, \"outcome\": \"OK\", \"linesRead\": 120, \"offersIndexed\": 100}";
		Files.writeString(file, "{\"feeds\": [{\"feedKey\": \"" + KEY + "\", \"datasourceConfigName\": \"darty.yml\", "
				+ "\"lastRead\": " + read + ", \"okReads\": [" + read + "]}]}");

		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);

		assertThat(journal.lastRead(KEY)).contains(new FeedRead(1000, 2000L, FeedReadOutcome.OK, 120, 100));
		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsExactly((Long) null);
		assertThat(journal.okReads(KEY)).extracting(FeedRead::importedAt).containsExactly((Long) null);
		assertThat(journal.passes("darty.yml")).isEmpty();
		assertThat(folder.toFile().list()).containsExactly("journal.json");
	}

	@Test
	void aReadNotSettledWithinTheTimeoutIsDeferredToTheNextRead() {
		long[] now = { NOW };
		Clock clock = new Clock() {
			@Override
			public long millis() {
				return now[0];
			}

			@Override
			public Instant instant() {
				return Instant.ofEpochMilli(now[0]);
			}

			@Override
			public ZoneOffset getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(java.time.ZoneId zone) {
				return this;
			}
		};
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), clock);
		journal.setFragmentProgress(progress);
		journal.setSettleTimeout(Duration.ofHours(1));
		queued = 100;
		okRead(journal, 1_000L);

		now[0] = NOW + Duration.ofMinutes(59).toMillis();
		journal.settleReads();
		now[0] = NOW + Duration.ofMinutes(61).toMillis();
		journal.settleReads();
		// Given up: aggregated too late, it stays unsettled
		aggregated = 100;
		journal.settleReads();
		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsOnlyNulls();

		// The next read settles
		queued = 150;
		okRead(journal, 2_000L);
		aggregated = 150;
		journal.settleReads();
		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsExactly(now[0], null);
	}

	/** GOU-4953: a read is not settled when a batch holding one of its fragments failed; the next read is. */
	@Test
	void aReadWithALostBatchNeverSettles() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		journal.setFragmentProgress(progress);
		long pass = startPass(journal);
		lostFeed = KEY;
		lostAt = pass + 10;
		okRead(journal, KEY, pass + 1, pass);
		okRead(journal, OTHER_KEY, pass + 1, pass);

		journal.settleReads();

		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsOnlyNulls();
		assertThat(journal.okReads(OTHER_KEY)).extracting(FeedRead::settledAt).containsExactly(NOW);
		assertThat(journal.incompletePasses("darty.yml")).isEqualTo(Map.of(PassIncompleteCause.BATCH_FAILED, 1L));

		okRead(journal, KEY, pass + 20, null);
		journal.settleReads();
		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsExactly(NOW, null);
	}

	/**
	 * GOU-4953: a pass cut by a restart (read waiting to settle, feed not read yet) stays incomplete, its cause is
	 * counted and kept by the next restarts. A pass whose reads were all settled is not.
	 */
	@Test
	void aRestartLeavesThePassIncompleteAndCountsIt() {
		Path file = folder.resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);
		journal.setFragmentProgress(progress);
		long pass = startPass(journal);
		okRead(journal, KEY, pass + 1, pass);
		okRead(journal, OTHER_KEY, pass + 1, pass);
		journal.settleReads();
		assertThat(new FeedReadJournalService(file, CLOCK).incompletePasses("darty.yml")).isEmpty();

		queued = 50;
		okRead(journal, KEY, pass + 2, pass);
		journal.settleReads();
		// The settled read of the pass is still there: the pass stays complete
		assertThat(new FeedReadJournalService(file, CLOCK).incompletePasses("darty.yml")).isEmpty();

		FeedReadJournalService nextNight = new FeedReadJournalService(file,
				Clock.offset(CLOCK, Duration.ofDays(1)));
		nextNight.setFragmentProgress(progress);
		long nextPass = startPass(nextNight);
		okRead(nextNight, KEY, nextPass + 1, nextPass);
		nextNight.settleReads();
		assertThat(nextNight.incompletePasses("darty.yml")).isEmpty();

		FeedReadJournalService restarted = new FeedReadJournalService(file, CLOCK);
		assertThat(restarted.incompletePasses("darty.yml")).isEqualTo(Map.of(PassIncompleteCause.RESTART, 1L));
		assertThat(restarted.passes("darty.yml").getFirst().incompleteBy()).isEqualTo(PassIncompleteCause.RESTART);
		okRead(restarted, KEY, nextPass + 5, null);
		assertThat(new FeedReadJournalService(file, CLOCK).passes("darty.yml")).isEqualTo(restarted.passes("darty.yml"));
	}

	/** GOU-4953: the first cause is kept; a pass replaced while a feed had no read of it counts as not read. */
	@Test
	void incompletePassesAreCountedByCause() {
		long[] now = { NOW };
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), new Clock() {
			@Override
			public Instant instant() {
				return Instant.ofEpochMilli(now[0]);
			}

			@Override
			public ZoneOffset getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(java.time.ZoneId zone) {
				return this;
			}
		});
		journal.setFragmentProgress(progress);
		journal.setSettleTimeout(Duration.ofHours(1));
		long failed = startPass(journal);
		journal.readStarted(KEY, "darty.yml", failed + 1, failed, null);
		journal.readEnded(KEY, failed + 1, FeedReadOutcome.FAILED, 0, 0, null);
		journal.readStarted(OTHER_KEY, "darty.yml", failed + 1, failed, null);
		journal.readEnded(OTHER_KEY, failed + 1, FeedReadOutcome.INTERRUPTED, 0, 0, null);
		now[0] += Duration.ofDays(1).toMillis();
		long late = startPass(journal);
		queued = 10;
		okRead(journal, KEY, late + 1, late);
		now[0] += Duration.ofHours(2).toMillis();
		journal.settleReads();
		now[0] += Duration.ofDays(1).toMillis();
		startPass(journal);
		// Still running: not counted
		assertThat(journal.incompletePasses("darty.yml")).isEqualTo(
				Map.of(PassIncompleteCause.READ_FAILED, 1L, PassIncompleteCause.SETTLE_TIMEOUT, 1L));

		now[0] += Duration.ofDays(1).toMillis();
		startPass(journal);
		assertThat(journal.incompletePasses("darty.yml")).isEqualTo(Map.of(PassIncompleteCause.READ_FAILED, 1L,
				PassIncompleteCause.SETTLE_TIMEOUT, 1L, PassIncompleteCause.NOT_READ, 1L));
	}

	/** GOU-5035: a feed cut at a round number of lines keeps its pass incomplete, by its own cause, written in the file. */
	@Test
	void aPassWithACutFeedIsIncompleteByItsOwnCause() {
		Path file = folder.resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);
		journal.setFragmentProgress(progress);
		okRead(journal, KEY, NOW - 2_000, null);
		okRead(journal, OTHER_KEY, NOW - 2_000, null);
		long pass = startPass(journal);
		okRead(journal, KEY, pass + 1, pass);
		journal.readStarted(OTHER_KEY, "darty.yml", pass + 1, pass, null);
		// Its volume also falls: the cut comes first
		journal.readEnded(OTHER_KEY, pass + 1, FeedReadOutcome.OK, 999_999, 50, null);
		journal.settleReads();

		new OfferExpiryByFeedRead(Mode.DRY_RUN, 0.7, journal).recordInvalidReads("darty.yml", Long.MIN_VALUE);

		assertThat(journal.incompletePasses("darty.yml")).isEqualTo(Map.of(PassIncompleteCause.NOT_EXHAUSTIVE, 1L));
		assertThat(new FeedReadJournalService(file, CLOCK).passes("darty.yml")).isEqualTo(journal.passes("darty.yml"));
	}

	/**
	 * GOU-5035: the journal drops the cut read of the third night when the eighth one, also cut, ends. The passes in
	 * between stay incomplete, and the expiry starts again at the fifth OK read after that cut.
	 */
	@Test
	void aPassIncompleteByACutStaysSoOnceTheJournalDroppedTheCutRead() {
		long[] now = { NOW };
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), new Clock() {
			@Override
			public Instant instant() {
				return Instant.ofEpochMilli(now[0]);
			}

			@Override
			public ZoneOffset getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(java.time.ZoneId zone) {
				return this;
			}
		});
		journal.setFragmentProgress(progress);
		OfferExpiryByFeedRead expiry = new OfferExpiryByFeedRead(Mode.ON, 0.7, journal);
		long lastComplete = 0;
		int night = 0;
		for (long lines : new long[] { 499_800, 499_800, 500_000, 499_812, 499_812, 499_812, 499_812, 500_000,
				499_812, 499_812, 499_812, 499_812, 499_812 }) {
			night++;
			long pass = startPass(journal);
			okRead(journal, KEY, pass + 1, pass);
			journal.readStarted(OTHER_KEY, "darty.yml", pass + 1, pass, null);
			journal.readEnded(OTHER_KEY, pass + 1, FeedReadOutcome.OK, lines, 400_000, null);
			journal.settleReads();
			expiry.recordInvalidReads("darty.yml", lastComplete);
			// The fifth OK read after the last cut one makes the feed count again
			if (night == 2 || night == 13) {
				lastComplete = pass;
				assertThat(expiry.expiredBefore("darty.yml")).hasValue(pass);
			}
			assertThat(expiry.expiredBefore("darty.yml").orElse(0)).as("night %s", night).isLessThanOrEqualTo(lastComplete);
			if (night == 8) {
				assertThat(journal.okReads(OTHER_KEY)).filteredOn(FeedRead::capped).hasSize(1);
				assertThat(expiry.expiredBefore("darty.yml")).isEmpty();
			}
			now[0] += Duration.ofDays(1).toMillis();
		}
		assertThat(night).isEqualTo(13);
	}

	/** A pass over the two feeds of darty.yml. */
	private static long startPass(FeedReadJournalService journal) {
		DataSourceProperties datasource = new DataSourceProperties();
		datasource.setDatasourceConfigName("darty.yml");
		datasource.setCsvDatasource(new CsvDataSourceProperties());
		datasource.getCsvDatasource().setDatasourceUrls(Set.of(URL, OTHER_URL));
		return journal.startPass(List.of(datasource), List.of(datasource));
	}

	private static void okRead(FeedReadJournalService journal, long startedAt) {
		okRead(journal, KEY, startedAt, null);
	}

	private static void okRead(FeedReadJournalService journal, String feedKey, long startedAt, Long pass) {
		journal.readStarted(feedKey, "darty.yml", startedAt, pass, null);
		journal.readEnded(feedKey, startedAt, FeedReadOutcome.OK, 100, 100, null);
	}
}
