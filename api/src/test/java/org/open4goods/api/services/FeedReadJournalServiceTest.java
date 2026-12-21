package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.dto.FeedReadJournalReport;
import org.open4goods.api.model.FeedRead;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;

/**
 * Tests {@link FeedReadJournalService} (GOU-4801).
 */
class FeedReadJournalServiceTest {

	private static final String SECRET = "secret-key";

	private static final String URL = "https://productdata.awin.com/datafeed/download/apikey/" + SECRET + "/fid/1/feed.csv";

	private static final String KEY = FeedKeys.of("darty.yml", URL);

	private static final Instant NOW = Instant.parse("2026-12-21T08:00:00Z");

	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	private static final long HOUR = 3_600_000L;

	@TempDir
	Path folder;

	@Test
	void recordsTheLastReadAndTheLastOkReadsNewestFirst() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);

		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);
		read(journal, KEY, 2 * HOUR, FeedReadOutcome.FAILED, 0);
		read(journal, KEY, 3 * HOUR, FeedReadOutcome.OK, 110);
		read(journal, KEY, 4 * HOUR, FeedReadOutcome.OK, 120);
		read(journal, KEY, 5 * HOUR, FeedReadOutcome.OK, 130);
		read(journal, KEY, 6 * HOUR, FeedReadOutcome.OK, 140);

		assertThat(journal.lastRead(KEY)).contains(new FeedRead(6 * HOUR, NOW.toEpochMilli(), FeedReadOutcome.OK, 140, 140));
		// The journal keeps 4 OK reads: the last one and the 3 before it, whose median judges its volume (GOU-4803)
		assertThat(journal.okReads(KEY)).extracting(FeedRead::startedAt).containsExactly(6 * HOUR, 5 * HOUR, 4 * HOUR, 3 * HOUR);
		assertThat(journal.previousOkReads(KEY)).extracting(FeedRead::startedAt).containsExactly(5 * HOUR, 4 * HOUR, 3 * HOUR);
	}

	@Test
	void failedAndInterruptedReadsAreNotOkReads() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);

		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);
		read(journal, KEY, 2 * HOUR, FeedReadOutcome.INTERRUPTED, 40);

		assertThat(journal.lastRead(KEY)).hasValueSatisfying(read -> assertThat(read.outcome()).isEqualTo(FeedReadOutcome.INTERRUPTED));
		assertThat(journal.okReads(KEY)).extracting(FeedRead::startedAt).containsExactly(1 * HOUR);
		// The last read is not OK: the OK reads before it are all the OK reads
		assertThat(journal.previousOkReads(KEY)).extracting(FeedRead::startedAt).containsExactly(1 * HOUR);
	}

	@Test
	void aRunningReadHasNoOutcomeYet() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);

		journal.readStarted(KEY, "darty.yml", 2 * HOUR);

		assertThat(journal.lastRead(KEY)).contains(new FeedRead(2 * HOUR, null, null, 0, 0));
		assertThat(journal.lastRead(KEY).orElseThrow().running()).isTrue();
		assertThat(journal.previousOkReads(KEY)).extracting(FeedRead::startedAt).containsExactly(1 * HOUR);
	}

	@Test
	void theJournalSurvivesARestart() {
		Path file = folder.resolve("sub/journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);
		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);
		read(journal, KEY, 2 * HOUR, FeedReadOutcome.OK, 90);

		assertThat(file).exists();
		assertThat(file.resolveSibling("journal.json.tmp")).doesNotExist();
		FeedReadJournalService restarted = new FeedReadJournalService(file, Clock.offset(CLOCK, java.time.Duration.ofDays(1)));

		assertThat(restarted.histories()).isEqualTo(journal.histories());
		assertThat(restarted.lastRead(KEY)).contains(new FeedRead(2 * HOUR, NOW.toEpochMilli(), FeedReadOutcome.OK, 90, 90));
	}

	/**
	 * A read cut by the api shutdown is written INTERRUPTED, and its end, still reached by the worker, is ignored.
	 */
	@Test
	void aReadInterruptedByTheShutdownStaysInterrupted() {
		Path file = folder.resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);
		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);
		journal.readStarted(KEY, "darty.yml", 2 * HOUR);

		journal.readEnded(KEY, 2 * HOUR, FeedReadOutcome.INTERRUPTED, 30, 25);
		journal.readEnded(KEY, 2 * HOUR, FeedReadOutcome.OK, 100, 100);

		FeedReadJournalService restarted = new FeedReadJournalService(file, CLOCK);
		assertThat(restarted.lastRead(KEY)).contains(new FeedRead(2 * HOUR, NOW.toEpochMilli(), FeedReadOutcome.INTERRUPTED, 30, 25));
		assertThat(restarted.okReads(KEY)).extracting(FeedRead::startedAt).containsExactly(1 * HOUR);
	}

	/**
	 * A JVM killed during a read never reports it: the read still running in the file is read back INTERRUPTED.
	 */
	@Test
	void aReadRunningWhenTheJvmStoppedIsReadBackInterrupted() {
		Path file = folder.resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);
		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);
		journal.readStarted(KEY, "darty.yml", 2 * HOUR);

		FeedReadJournalService restarted = new FeedReadJournalService(file, CLOCK);

		assertThat(restarted.lastRead(KEY)).contains(new FeedRead(2 * HOUR, null, FeedReadOutcome.INTERRUPTED, 0, 0));
		// Its end, from a worker of the stopped JVM, can no longer change it
		restarted.readEnded(KEY, 2 * HOUR, FeedReadOutcome.OK, 100, 100);
		assertThat(restarted.lastRead(KEY).orElseThrow().outcome()).isEqualTo(FeedReadOutcome.INTERRUPTED);
	}

	@Test
	void theEndOfAnUnknownReadIsIgnored() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);

		journal.readEnded(KEY, 1 * HOUR, FeedReadOutcome.OK, 100, 100);

		assertThat(journal.lastRead(KEY)).isEmpty();
		assertThat(folder.resolve("journal.json")).doesNotExist();
	}

	@Test
	void theReportGivesTheGapBetweenTheTwoLastOkReadsAndItsMaximum() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		String fnac = FeedKeys.of("fnac.yml", "https://fnac.example/feed.csv");
		String once = FeedKeys.of("once.yml", "https://once.example/feed.csv");
		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);
		read(journal, KEY, 25 * HOUR, FeedReadOutcome.OK, 100);
		read(journal, KEY, 49 * HOUR, FeedReadOutcome.FAILED, 0);
		read(journal, fnac, 2 * HOUR, FeedReadOutcome.OK, 10);
		read(journal, fnac, 37 * HOUR, FeedReadOutcome.OK, 10);
		read(journal, once, 3 * HOUR, FeedReadOutcome.OK, 10);

		FeedReadJournalReport report = journal.report();

		assertThat(report.generatedAt()).isEqualTo(NOW.toEpochMilli());
		assertThat(report.feeds()).extracting(FeedReadJournalReport.Feed::feedKey).containsExactly(KEY, fnac, once);
		assertThat(report.feeds()).extracting(FeedReadJournalReport.Feed::okGapMs).containsExactly(24 * HOUR, 35 * HOUR, null);
		assertThat(report.maxOkGapMs()).isEqualTo(35 * HOUR);
		assertThat(report.maxOkGapFeedKey()).isEqualTo(fnac);
	}

	@Test
	void theJournalNeverHoldsTheFeedUrl() throws Exception {
		Path file = folder.resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);

		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);

		assertThat(Files.readString(file, StandardCharsets.UTF_8)).contains("darty.yml | https://productdata.awin.com/<redacted> #")
				.doesNotContain(SECRET).doesNotContain("/apikey/");
		assertThat(journal.report().toString()).doesNotContain(SECRET);
	}

	@Test
	void anUnreadableFileStartsAnEmptyJournal() throws Exception {
		Path file = folder.resolve("journal.json");
		Files.writeString(file, "not json", StandardCharsets.UTF_8);

		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);

		assertThat(journal.histories()).isEmpty();
	}

	private static void read(FeedReadJournalService journal, String key, long startedAt, FeedReadOutcome outcome, long indexed) {
		journal.readStarted(key, key.substring(0, key.indexOf(' ')), startedAt);
		journal.readEnded(key, startedAt, outcome, indexed, indexed);
	}
}
