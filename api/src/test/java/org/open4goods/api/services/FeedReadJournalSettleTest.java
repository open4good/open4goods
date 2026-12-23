package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.model.FeedRead;
import org.open4goods.api.services.FeedReadJournalService.SettledRead;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;

/**
 * GOU-4803: an {@code OK} read of the feed read journal is settled once the fragments queued before its end are
 * aggregated, never before, and never after a restart that lost them.
 */
class FeedReadJournalSettleTest {

	private static final String KEY = FeedKeys.of("darty.yml", "https://feeds.example.org/darty.csv?key=secret");

	private static final long NOW = Instant.parse("2026-12-21T08:00:00Z").toEpochMilli();

	private static final Clock CLOCK = Clock.fixed(Instant.ofEpochMilli(NOW), ZoneOffset.UTC);

	@TempDir
	Path folder;

	private long queued;

	private long aggregated;

	private final FragmentProgress progress = new FragmentProgress() {
		@Override
		public long queuedFragments() {
			return queued;
		}

		@Override
		public long aggregatedThrough() {
			return aggregated;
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
		journal.readStarted(KEY, "darty.yml", 1_000L, null);
		journal.readEnded(KEY, 1_000L, FeedReadOutcome.FAILED, 0, 0);

		journal.settleReads();

		assertThat(journal.lastRead(KEY)).hasValueSatisfying(read -> assertThat(read.settledAt()).isNull());
	}

	/**
	 * A journal file written before GOU-4803 and GOU-4952, without {@code settledAt} nor passes, is read back with
	 * unsettled reads and no pass.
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
		assertThat(journal.drainSettledReads()).isEmpty();

		// The next read settles and is drained once
		queued = 150;
		okRead(journal, 2_000L);
		aggregated = 150;
		journal.settleReads();
		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsExactly(now[0], null);
		assertThat(journal.drainSettledReads()).containsExactly(new SettledRead(KEY, 2_000L, null));
		assertThat(journal.drainSettledReads()).isEmpty();
	}

	@Test
	void theSettledReadsNobodyDrainsAreCapped() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		journal.setFragmentProgress(progress);
		for (long start = 1; start <= 1_001; start++) {
			okRead(journal, start);
			journal.settleReads();
		}

		assertThat(journal.drainSettledReads()).hasSize(1_000).first().isEqualTo(new SettledRead(KEY, 2L, null));
	}

	private static void okRead(FeedReadJournalService journal, long startedAt) {
		journal.readStarted(KEY, "darty.yml", startedAt, null);
		journal.readEnded(KEY, startedAt, FeedReadOutcome.OK, 100, 100);
	}
}
