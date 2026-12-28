package org.open4goods.api.services;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.open4goods.api.dto.FeedReadJournalReport;
import org.open4goods.api.config.yml.OfferExpiryProperties.Mode;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.api.model.FeedPass;
import org.open4goods.api.model.FeedRead;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.commons.config.yml.datasource.CsvDataSourceProperties;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;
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
		read(journal, KEY, 7 * HOUR, FeedReadOutcome.OK, 150);

		assertThat(journal.lastRead(KEY)).contains(new FeedRead(7 * HOUR, NOW.toEpochMilli(), FeedReadOutcome.OK, 150, 150));
		// The journal keeps 5 OK reads: the last two and the 3 before each, whose median judges its volume (GOU-4803)
		assertThat(journal.okReads(KEY)).extracting(FeedRead::startedAt)
				.containsExactly(7 * HOUR, 6 * HOUR, 5 * HOUR, 4 * HOUR, 3 * HOUR);
		assertThat(journal.previousOkReads(KEY)).extracting(FeedRead::startedAt).containsExactly(6 * HOUR, 5 * HOUR, 4 * HOUR);
	}

	/**
	 * A read judged later (deferred sweep), when a newer read already ended OK, is judged against the OK reads before
	 * it, never against itself.
	 */
	@Test
	void okReadsBeforeAReadExcludeThatRead() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		for (long hour = 1; hour <= 5; hour++) {
			read(journal, KEY, hour * HOUR, FeedReadOutcome.OK, 100 + hour);
		}

		assertThat(journal.okReadsBefore(KEY, 4 * HOUR)).extracting(FeedRead::startedAt).containsExactly(3 * HOUR, 2 * HOUR, 1 * HOUR);
		assertThat(journal.okReadsBefore(KEY, 5 * HOUR)).extracting(FeedRead::startedAt).containsExactly(4 * HOUR, 3 * HOUR, 2 * HOUR);
		assertThat(journal.okReadsBefore(KEY, 2 * HOUR)).extracting(FeedRead::startedAt).containsExactly(1 * HOUR);
		assertThat(journal.okReadsBefore("unknown", 5 * HOUR)).isEmpty();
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

		journal.readStarted(KEY, "darty.yml", 2 * HOUR, null, null);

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
		journal.readStarted(KEY, "darty.yml", 2 * HOUR, null, null);

		journal.readEnded(KEY, 2 * HOUR, FeedReadOutcome.INTERRUPTED, 30, 25, null);
		journal.readEnded(KEY, 2 * HOUR, FeedReadOutcome.OK, 100, 100, null);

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
		journal.readStarted(KEY, "darty.yml", 2 * HOUR, null, null);

		FeedReadJournalService restarted = new FeedReadJournalService(file, CLOCK);

		assertThat(restarted.lastRead(KEY)).contains(new FeedRead(2 * HOUR, null, FeedReadOutcome.INTERRUPTED, 0, 0));
		// Its end, from a worker of the stopped JVM, can no longer change it
		restarted.readEnded(KEY, 2 * HOUR, FeedReadOutcome.OK, 100, 100, null);
		assertThat(restarted.lastRead(KEY).orElseThrow().outcome()).isEqualTo(FeedReadOutcome.INTERRUPTED);
	}

	/** GOU-5306: the stock summary of the last OK read is the reference, whatever failed or was cut after it. */
	@Test
	void theStockReferenceIsTheLastOkReadAcrossARestart() {
		Path file = folder.resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);
		FeedStockValues reference = new FeedStockValues(2_000, 1, 1);
		FeedStockValues other = new FeedStockValues(10, 2, 0.5);
		assertThat(journal.lastOkStockValues(KEY)).isNull();
		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, other);
		read(journal, KEY, 2 * HOUR, FeedReadOutcome.OK, reference);

		read(journal, KEY, 3 * HOUR, FeedReadOutcome.FAILED, other);
		assertThat(journal.lastOkStockValues(KEY)).isEqualTo(reference);
		read(journal, KEY, 4 * HOUR, FeedReadOutcome.INTERRUPTED, null);
		assertThat(journal.lastOkStockValues(KEY)).isEqualTo(reference);
		journal.readStarted(KEY, "darty.yml", 5 * HOUR, null, null);
		assertThat(journal.lastOkStockValues(KEY)).isEqualTo(reference);

		assertThat(new FeedReadJournalService(file, CLOCK).lastOkStockValues(KEY)).isEqualTo(reference);
	}

	/** A journal written before GOU-5306 has no stock summary: it is read back, without reference. */
	@Test
	void aJournalWrittenBeforeTheStockSummaryIsReadBack() throws Exception {
		Path file = folder.resolve("journal.json");
		read(new FeedReadJournalService(file, CLOCK), KEY, 1 * HOUR, FeedReadOutcome.OK, 100);
		String before = Files.readString(file).replaceAll(",\\s*\"stockValues\"\\s*:\\s*null", "");
		assertThat(before).doesNotContain("stockValues");
		Files.writeString(file, before);

		FeedReadJournalService restarted = new FeedReadJournalService(file, CLOCK);

		assertThat(restarted.okReads(KEY)).extracting(FeedRead::offersIndexed).containsExactly(100L);
		assertThat(restarted.lastOkStockValues(KEY)).isNull();
	}

	@Test
	void theEndOfAnUnknownReadIsIgnored() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);

		journal.readEnded(KEY, 1 * HOUR, FeedReadOutcome.OK, 100, 100, null);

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

		read(journal, fnac, 50 * HOUR, FeedReadOutcome.OK, 10);
		String failing = FeedKeys.of("failing.yml", "https://failing.example/feed.csv");
		read(journal, failing, 4 * HOUR, FeedReadOutcome.FAILED, 0);

		FeedReadJournalReport report = journal.report();

		long now = NOW.toEpochMilli();
		assertThat(report.generatedAt()).isEqualTo(now);
		assertThat(report.feeds()).extracting(FeedReadJournalReport.Feed::feedKey).containsExactly(KEY, failing, fnac, once);
		assertThat(report.feeds()).extracting(FeedReadJournalReport.Feed::okGapMs).containsExactly(24 * HOUR, null, 13 * HOUR, null);
		// The largest gap over the kept OK reads, not only the last one
		assertThat(report.feeds()).extracting(FeedReadJournalReport.Feed::maxOkGapMs).containsExactly(24 * HOUR, null, 35 * HOUR, null);
		// A feed no longer read OK shows by the age of its last OK read
		assertThat(report.feeds()).extracting(FeedReadJournalReport.Feed::lastOkAgeMs)
				.containsExactly(now - 25 * HOUR, null, now - 50 * HOUR, now - 3 * HOUR);
		assertThat(report.maxOkGapMs()).isEqualTo(35 * HOUR);
		assertThat(report.maxOkGapFeedKey()).isEqualTo(fnac);
		assertThat(report.maxLastOkAgeMs()).isEqualTo(now - 3 * HOUR);
		assertThat(report.maxLastOkAgeFeedKey()).isEqualTo(once);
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

	/**
	 * An unreadable file is moved aside, kept for analysis, and the journal starts empty without overwriting it.
	 */
	@Test
	void anUnreadableFileIsMovedAsideAndTheJournalStartsEmpty() throws Exception {
		Path file = folder.resolve("journal.json");
		Files.writeString(file, "not json", StandardCharsets.UTF_8);

		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);

		assertThat(journal.histories()).isEmpty();
		assertThat(file).doesNotExist();
		assertThat(folder.resolve("journal.json.corrupt-" + NOW.toEpochMilli())).hasContent("not json");
		read(journal, KEY, 1 * HOUR, FeedReadOutcome.OK, 100);
		assertThat(file).exists();
	}

	/**
	 * A null URL (Awin line without the URL column) or no URL set never stops the ordering: such datasources rank as
	 * never read.
	 */
	@Test
	void readOrderToleratesNullUrlsAndNoUrlSet() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		DataSourceProperties nullUrl = datasource("a-null.yml");
		nullUrl.getCsvDatasource().setDatasourceUrls(new HashSet<>(Arrays.asList((String) null)));
		DataSourceProperties noUrlSet = datasource("b-no-set.yml");
		noUrlSet.getCsvDatasource().setDatasourceUrls(null);
		DataSourceProperties noCsv = datasource("c-no-csv.yml");
		noCsv.setCsvDatasource(null);
		DataSourceProperties never = datasource("d-never.yml", "https://never.example/feed.csv");
		DataSourceProperties read = datasource("e-read.yml", "https://read.example/feed.csv");
		read(journal, key(read), 1 * HOUR, FeedReadOutcome.OK, 10);

		assertThat(journal.readOrder(List.of(read, never, noCsv, noUrlSet, nullUrl)))
				.containsExactly(nullUrl, noUrlSet, noCsv, never, read);
	}

	/**
	 * The oldest last OK read first, a feed never read OK at the head, whatever its failed or interrupted reads.
	 */
	@Test
	void readOrderFollowsTheLastOkRead() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		DataSourceProperties recent = datasource("recent.yml", "https://recent.example/feed.csv");
		DataSourceProperties old = datasource("old.yml", "https://old.example/feed.csv");
		DataSourceProperties failing = datasource("failing.yml", "https://failing.example/feed.csv");
		DataSourceProperties never = datasource("zzz-never.yml", "https://never.example/feed.csv");
		read(journal, key(recent), 20 * HOUR, FeedReadOutcome.OK, 10);
		read(journal, key(old), 1 * HOUR, FeedReadOutcome.OK, 10);
		// Read later than "old", but only its OK reads count
		read(journal, key(old), 30 * HOUR, FeedReadOutcome.INTERRUPTED, 5);
		read(journal, key(failing), 25 * HOUR, FeedReadOutcome.FAILED, 0);

		List<DataSourceProperties> order = journal.readOrder(List.of(recent, old, failing, never));

		assertThat(order).containsExactly(failing, never, old, recent);
	}

	/**
	 * GOU-5439: the feeds read again at 11:30 and 18:30 keep their place in the pass of the night. Ranked by any read,
	 * they would go to its end, more than 26 hours after their previous read of a pass.
	 */
	@Test
	void aRereadBetweenTwoPassesDoesNotMoveTheFeedInTheReadOrder() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		DataSourceProperties first = datasource("first.yml", "https://first.example/feed.csv");
		DataSourceProperties second = datasource("second.yml", "https://second.example/feed.csv");
		DataSourceProperties third = datasource("third.yml", "https://third.example/feed.csv");
		for (long day = 0; day < 6; day++) {
			long pass = day * 24 * HOUR;
			passRead(journal, key(first), pass + 1, pass, 10);
			passRead(journal, key(second), pass + 2, pass, 10);
			passRead(journal, key(third), pass + 3, pass, 10);
			read(journal, key(first), pass + 12 * HOUR, FeedReadOutcome.OK, 10);
			read(journal, key(second), pass + 19 * HOUR, FeedReadOutcome.OK, 10);

			assertThat(journal.readOrder(List.of(third, second, first))).containsExactly(first, second, third);
		}
	}

	/**
	 * GOU-5439: with two rereads a day, the last 5 reads of passes stay in the journal, with the 5 last rereads. A reread
	 * older than them goes with them: a cut one would otherwise keep the passes incomplete for good (GOU-5035).
	 */
	@Test
	void rereadsNeverReplaceTheReadsOfPasses() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		for (long day = 1; day <= 6; day++) {
			passRead(journal, KEY, day * 100, day * 100, 100);
			read(journal, KEY, day * 100 + 11, FeedReadOutcome.OK, 100);
			read(journal, KEY, day * 100 + 18, FeedReadOutcome.OK, 100);
		}
		assertThat(journal.okReads(KEY)).extracting(FeedRead::startedAt)
				.containsExactly(618L, 611L, 600L, 518L, 511L, 500L, 418L, 400L, 300L, 200L);

		for (long day = 7; day <= 11; day++) {
			passRead(journal, KEY, day * 100, day * 100, 100);
		}
		assertThat(journal.okReads(KEY)).extracting(FeedRead::startedAt).containsExactly(1100L, 1000L, 900L, 800L, 700L);
	}

	/**
	 * GOU-5439: two rereads of the same truncated file do not become the reference of the volume. The pass of the night
	 * is judged against the passes before it, so it stays invalid and the missing offers do not expire.
	 */
	@Test
	void rereadsOfATruncatedFileDoNotLowerTheReferenceOfTheNextPass() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		journal.setFragmentProgress(mock(FragmentProgress.class));
		passRead(journal, KEY, 100, 100, 1000);
		passRead(journal, KEY, 200, 200, 1000);
		read(journal, KEY, 211, FeedReadOutcome.OK, 100);
		read(journal, KEY, 218, FeedReadOutcome.OK, 100);
		passRead(journal, KEY, 300, 300, 100);
		journal.settleReads();

		assertThat(journal.previousOkReads(KEY)).extracting(FeedRead::startedAt).containsExactly(200L, 100L);
		assertThat(new OfferExpiryByFeedRead(Mode.ON, 0.7, journal).lastValidRead(KEY))
				.get().extracting(FeedRead::startedAt).isEqualTo(200L);
	}

	/**
	 * A datasource reads its URLs in turn: one URL never read OK puts it at the head; otherwise its oldest URL ranks
	 * it.
	 */
	@Test
	void aDatasourceIsRankedByItsOldestUrl() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		DataSourceProperties twoUrls = datasource("two.yml", "https://two.example/a.csv", "https://two.example/b.csv");
		DataSourceProperties single = datasource("single.yml", "https://single.example/feed.csv");
		read(journal, FeedKeys.of("two.yml", "https://two.example/a.csv"), 10 * HOUR, FeedReadOutcome.OK, 10);
		read(journal, key(single), 5 * HOUR, FeedReadOutcome.OK, 10);

		assertThat(journal.readOrder(List.of(single, twoUrls))).containsExactly(twoUrls, single);

		read(journal, FeedKeys.of("two.yml", "https://two.example/b.csv"), 2 * HOUR, FeedReadOutcome.OK, 10);

		assertThat(journal.readOrder(List.of(single, twoUrls))).containsExactly(twoUrls, single);

		read(journal, FeedKeys.of("two.yml", "https://two.example/b.csv"), 11 * HOUR, FeedReadOutcome.OK, 10);

		assertThat(journal.readOrder(List.of(twoUrls, single))).containsExactly(single, twoUrls);
	}

	/**
	 * Ties (feeds never read, same last OK read) are broken by feed key: the order no longer depends on the order of
	 * the datasources given, which comes from a HashSet.
	 */
	@Test
	void tiesAreBrokenByFeedKey() {
		FeedReadJournalService journal = new FeedReadJournalService(folder.resolve("journal.json"), CLOCK);
		DataSourceProperties b = datasource("b.yml", "https://b.example/feed.csv");
		DataSourceProperties a = datasource("a.yml", "https://a.example/feed.csv");
		DataSourceProperties noUrl = datasource("c.yml");
		DataSourceProperties d = datasource("d.yml", "https://d.example/feed.csv");
		DataSourceProperties e = datasource("e.yml", "https://e.example/feed.csv");
		read(journal, key(e), 3 * HOUR, FeedReadOutcome.OK, 10);
		read(journal, key(d), 3 * HOUR, FeedReadOutcome.OK, 10);

		assertThat(journal.readOrder(List.of(e, noUrl, d, b, a))).containsExactly(a, b, noUrl, d, e);
		assertThat(journal.readOrder(List.of(a, b, d, e, noUrl))).containsExactly(a, b, noUrl, d, e);
	}

	/**
	 * GOU-4952: a pass keeps, per datasource configuration it reads, the feeds expected, and survives a restart. A
	 * configuration that also has feeds outside the pass expects them too; a missing URL is a feed never read.
	 */
	@Test
	void aPassKeepsTheFeedsExpectedPerDatasourceConfiguration() {
		Path file = folder.resolve("journal.json");
		FeedReadJournalService journal = new FeedReadJournalService(file, CLOCK);
		DataSourceProperties first = datasource("manomano.fr", "https://awin.example/1.csv");
		DataSourceProperties elsewhere = datasource("manomano.fr", "https://effinity.example/2.csv");
		DataSourceProperties notRead = datasource("fnac.com", "https://fnac.example/feed.csv");
		DataSourceProperties noUrl = datasource("nourl.com");

		long start = journal.startPass(List.of(first, elsewhere, notRead, noUrl), List.of(first, noUrl));

		assertThat(start).isEqualTo(NOW.toEpochMilli());
		assertThat(journal.passes("manomano.fr"))
				.containsExactly(new FeedPass("manomano.fr", start, List.of(key(first), key(elsewhere))));
		assertThat(journal.passes("nourl.com"))
				.containsExactly(new FeedPass("nourl.com", start, List.of("nourl.com | no URL"),
						PassIncompleteCause.NO_URL));
		assertThat(journal.passes("fnac.com")).isEmpty();
		journal.readStarted(key(first), "manomano.fr", start + 1, start, null);
		journal.readEnded(key(first), start + 1, FeedReadOutcome.OK, 10, 10, null);

		FeedReadJournalService restarted = new FeedReadJournalService(file, CLOCK);
		// The restart lost the feed not read yet (GOU-4953)
		assertThat(restarted.report().passes()).containsExactly(
				journal.passes("manomano.fr").getFirst().incomplete(PassIncompleteCause.RESTART),
				journal.passes("nourl.com").getFirst());
		assertThat(restarted.okReads(key(first))).extracting(FeedRead::passStartedAt).containsExactly(start);
	}

	@Test
	void onlyTheLastPassesAreKeptNewestFirst() {
		Path file = folder.resolve("journal.json");
		DataSourceProperties datasource = datasource("darty.yml", URL);
		for (int day = 1; day <= 7; day++) {
			new FeedReadJournalService(file, Clock.fixed(Instant.ofEpochMilli(day), ZoneOffset.UTC))
					.startPass(List.of(datasource), List.of(datasource));
		}

		assertThat(new FeedReadJournalService(file, CLOCK).passes("darty.yml")).extracting(FeedPass::startedAt)
				.containsExactly(7L, 6L, 5L, 4L, 3L);
	}

	private static String key(DataSourceProperties datasource) {
		return FeedKeys.of(datasource.getDatasourceConfigName(),
				datasource.getCsvDatasource().getDatasourceUrls().iterator().next());
	}

	private static DataSourceProperties datasource(String configName, String... urls) {
		DataSourceProperties ds = new DataSourceProperties();
		ds.setName(configName);
		ds.setDatasourceConfigName(configName);
		CsvDataSourceProperties csv = new CsvDataSourceProperties();
		csv.setDatasourceUrls(new LinkedHashSet<>(List.of(urls)));
		ds.setCsvDatasource(csv);
		return ds;
	}

	private static void read(FeedReadJournalService journal, String key, long startedAt, FeedReadOutcome outcome,
			FeedStockValues stockValues) {
		journal.readStarted(key, key.substring(0, key.indexOf(' ')), startedAt, null, null);
		journal.readEnded(key, startedAt, outcome, 100, 100, stockValues);
	}

	private static void passRead(FeedReadJournalService journal, String key, long startedAt, long pass, long indexed) {
		journal.readStarted(key, key.substring(0, key.indexOf(' ')), startedAt, pass, null);
		journal.readEnded(key, startedAt, FeedReadOutcome.OK, indexed, indexed, null);
	}

	private static void read(FeedReadJournalService journal, String key, long startedAt, FeedReadOutcome outcome, long indexed) {
		journal.readStarted(key, key.substring(0, key.indexOf(' ')), startedAt, null, null);
		journal.readEnded(key, startedAt, outcome, indexed, indexed, null);
	}
}
