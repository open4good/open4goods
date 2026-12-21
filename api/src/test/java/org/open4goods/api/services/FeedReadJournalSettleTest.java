package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.model.FeedRead;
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
		journal.readStarted(KEY, "darty.yml", 1_000L);
		journal.readEnded(KEY, 1_000L, FeedReadOutcome.FAILED, 0, 0);

		journal.settleReads();

		assertThat(journal.lastRead(KEY)).hasValueSatisfying(read -> assertThat(read.settledAt()).isNull());
	}

	/** A journal file written before GOU-4803, without {@code settledAt}, is read back with unsettled reads. */
	@Test
	void aJournalFileWrittenBeforeIsReadBack() throws Exception {
		Path file = folder.resolve("journal.json");
		String read = "{\"startedAt\": 1000, \"endedAt\": 2000, \"outcome\": \"OK\", \"linesRead\": 120, \"offersIndexed\": 100}";
		Files.writeString(file, "{\"feeds\": [{\"feedKey\": \"" + KEY + "\", \"datasourceConfigName\": \"darty.yml\", "
				+ "\"lastRead\": " + read + ", \"okReads\": [" + read + "]}]}");

		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);

		assertThat(journal.lastRead(KEY)).contains(new FeedRead(1000, 2000L, FeedReadOutcome.OK, 120, 100));
		assertThat(journal.okReads(KEY)).extracting(FeedRead::settledAt).containsExactly((Long) null);
		assertThat(folder.toFile().list()).containsExactly("journal.json");
	}

	private static void okRead(FeedReadJournalService journal, long startedAt) {
		journal.readStarted(KEY, "darty.yml", startedAt);
		journal.readEnded(KEY, startedAt, FeedReadOutcome.OK, 100, 100);
	}
}
