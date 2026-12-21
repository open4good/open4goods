package org.open4goods.api.services;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.dto.FeedReadJournalReport;
import org.open4goods.api.model.FeedRead;
import org.open4goods.api.model.FeedReadHistory;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedReadListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Journal of the reads of each feed URL (GOU-4801): start, end, outcome, lines read and offers indexed of the last
 * read, and the last {@code OK} reads. The feed indexing workers feed it through {@link FeedReadListener}; the feed
 * key ({@code FeedKeys}) is the datasource configuration and a label of the URL, never the URL, which can carry an
 * API key.
 * <p>
 * The journal is written to a JSON file at every start and end of a read (through a temporary file renamed over it),
 * so the outcome of a read survives any stop of the api, and read back at startup. A read still running in the file
 * (the JVM stopped without reporting it) is read back as {@link FeedReadOutcome#INTERRUPTED}.
 * </p>
 * <p>
 * The expiry of offers by feed read (GOU-4803) reads {@link #lastRead(String)} and {@link #previousOkReads(String)};
 * {@code GET /feeds/reads} serves {@link #report()}; the feed indexation pass queues the datasources in
 * {@link #readOrder(Collection)}.
 * </p>
 */
public class FeedReadJournalService implements FeedReadListener {

	private static final Logger logger = LoggerFactory.getLogger(FeedReadJournalService.class);

	/**
	 * {@code OK} reads kept per feed: the last one and the 3 before it, whose median judges its volume (GOU-4803).
	 */
	public static final int KEPT_OK_READS = 4;

	private static final JsonMapper JSON = JsonMapper.builder()
			.disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
			.build();

	/** JSON file holding the journal. */
	private final Path journalFile;

	/** Gives the end date of the reads. */
	private final Clock clock;

	/** Reads per feed key, guarded by {@code this}. */
	private final Map<String, FeedReadHistory> histories = new HashMap<>();

	/**
	 * Creates the journal and reads back its file. A missing or unreadable file starts an empty journal.
	 *
	 * @param journalFile JSON file of the journal, its folder is created when missing
	 * @param clock       clock giving the end date of the reads
	 */
	public FeedReadJournalService(Path journalFile, Clock clock) {
		this.journalFile = Objects.requireNonNull(journalFile, "journalFile");
		this.clock = Objects.requireNonNull(clock, "clock");
		readPersisted();
	}

	@Override
	public synchronized void readStarted(String feedKey, String datasourceConfigName, long startedAt) {
		if (StringUtils.isBlank(feedKey)) {
			return;
		}
		FeedReadHistory previous = histories.get(feedKey);
		if (previous != null && previous.lastRead().running()) {
			logger.warn("Feed read of {} started at {} never ended, replaced by the read started at {}", feedKey,
					previous.lastRead().startedAt(), startedAt);
		}
		histories.put(feedKey, new FeedReadHistory(feedKey, datasourceConfigName, new FeedRead(startedAt, null, null, 0, 0),
				previous == null ? List.of() : previous.okReads()));
		persist();
	}

	/**
	 * Records the end of the running read of a feed. The end of another read (a read already reported
	 * {@link FeedReadOutcome#INTERRUPTED} by the api shutdown, then ending anyway) is ignored: a read ends once.
	 */
	@Override
	public synchronized void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead,
			long offersIndexed) {
		FeedReadHistory history = feedKey == null ? null : histories.get(feedKey);
		if (history == null || !history.lastRead().running() || history.lastRead().startedAt() != startedAt) {
			logger.info("Ignored the end ({}) of the feed read of {} started at {}: not its running read", outcome, feedKey,
					startedAt);
			return;
		}
		FeedReadOutcome ending = outcome == null ? FeedReadOutcome.FAILED : outcome;
		FeedRead ended = new FeedRead(startedAt, clock.millis(), ending, linesRead, offersIndexed);
		List<FeedRead> okReads = history.okReads();
		if (ending == FeedReadOutcome.OK) {
			List<FeedRead> kept = new ArrayList<>(KEPT_OK_READS);
			kept.add(ended);
			okReads.stream().limit(KEPT_OK_READS - 1L).forEach(kept::add);
			okReads = kept;
		}
		histories.put(feedKey, new FeedReadHistory(feedKey, history.datasourceConfigName(), ended, okReads));
		logger.info("Feed read of {} ended {}: {} lines read, {} offers indexed", feedKey, ending, linesRead, offersIndexed);
		persist();
	}

	/**
	 * @param feedKey key of the feed
	 * @return the last read started for the feed, running ({@link FeedRead#running()}) or ended
	 */
	public synchronized Optional<FeedRead> lastRead(String feedKey) {
		FeedReadHistory history = feedKey == null ? null : histories.get(feedKey);
		return history == null ? Optional.empty() : Optional.of(history.lastRead());
	}

	/**
	 * @param feedKey key of the feed
	 * @return the last {@code OK} reads of the feed, newest first, at most {@link #KEPT_OK_READS}
	 */
	public synchronized List<FeedRead> okReads(String feedKey) {
		FeedReadHistory history = feedKey == null ? null : histories.get(feedKey);
		return history == null ? List.of() : history.okReads();
	}

	/**
	 * Returns the {@code OK} reads before the last read, whose median judges the volume of the last read (GOU-4803).
	 *
	 * @param feedKey key of the feed
	 * @return at most 3 {@code OK} reads started before the last read, newest first
	 */
	public synchronized List<FeedRead> previousOkReads(String feedKey) {
		FeedReadHistory history = feedKey == null ? null : histories.get(feedKey);
		if (history == null) {
			return List.of();
		}
		long lastStart = history.lastRead().startedAt();
		return history.okReads().stream().filter(read -> read.startedAt() < lastStart).limit(KEPT_OK_READS - 1L).toList();
	}

	/**
	 * Orders the datasources of a feed indexation pass (GOU-4801): the oldest last {@code OK} read first, a
	 * datasource with a URL never read {@code OK} (or without URL) at the head, ties broken by feed key. A datasource
	 * reads its URLs in turn: it is ranked by the oldest last {@code OK} read of its URLs. The order is the same from
	 * one pass to the next, and puts a feed skipped, failed or interrupted by a restart back at the head.
	 *
	 * @param datasources datasources to read
	 * @return the datasources in reading order
	 */
	public synchronized List<DataSourceProperties> readOrder(Collection<DataSourceProperties> datasources) {
		return datasources.stream().map(this::rank)
				.sorted(Comparator.comparing(ReadRank::lastOkStart, Comparator.nullsFirst(Comparator.<Long>naturalOrder()))
						.thenComparing(ReadRank::key))
				.map(ReadRank::datasource).toList();
	}

	private ReadRank rank(DataSourceProperties datasource) {
		String name = datasource.getDatasourceConfigName();
		List<String> keys = datasource.getCsvDatasource() == null ? List.of()
				: datasource.getCsvDatasource().getDatasourceUrls().stream().map(url -> FeedKeys.of(name, url)).sorted().toList();
		if (keys.isEmpty()) {
			return new ReadRank(datasource, null, String.valueOf(name));
		}
		Long oldest = Long.MAX_VALUE;
		for (String key : keys) {
			FeedReadHistory history = histories.get(key);
			if (history == null || history.okReads().isEmpty()) {
				oldest = null;
				break;
			}
			oldest = Math.min(oldest, history.okReads().get(0).startedAt());
		}
		return new ReadRank(datasource, oldest, keys.get(0));
	}

	/**
	 * Rank of a datasource in {@link #readOrder(Collection)}.
	 *
	 * @param datasource  the datasource
	 * @param lastOkStart oldest start of the last {@code OK} read of its URLs, {@code null} when one was never read
	 *                    {@code OK}
	 * @param key         smallest feed key of its URLs, breaking ties
	 */
	private record ReadRank(DataSourceProperties datasource, Long lastOkStart, String key) {
	}

	/**
	 * @return the reads of every feed of the journal, sorted by key
	 */
	public synchronized List<FeedReadHistory> histories() {
		return histories.values().stream().sorted(Comparator.comparing(FeedReadHistory::feedKey)).toList();
	}

	/**
	 * @return the journal with, per feed, the time between the starts of its two last {@code OK} reads, and the
	 *         largest of them
	 */
	public FeedReadJournalReport report() {
		List<FeedReadJournalReport.Feed> feeds = histories().stream()
				.map(h -> new FeedReadJournalReport.Feed(h.feedKey(), h.datasourceConfigName(), h.lastRead(), h.okReads(),
						okGap(h.okReads())))
				.toList();
		FeedReadJournalReport.Feed max = feeds.stream().filter(f -> f.okGapMs() != null)
				.max(Comparator.comparing(FeedReadJournalReport.Feed::okGapMs)).orElse(null);
		return new FeedReadJournalReport(clock.millis(), max == null ? null : max.okGapMs(),
				max == null ? null : max.feedKey(), feeds);
	}

	private static Long okGap(List<FeedRead> okReads) {
		if (okReads.size() < 2) {
			return null;
		}
		return okReads.get(0).startedAt() - okReads.get(1).startedAt();
	}

	/**
	 * Writes the journal through a temporary file renamed over the journal file. A failure is logged; the journal is
	 * written again at the next event.
	 */
	private void persist() {
		Path tmp = journalFile.resolveSibling(journalFile.getFileName() + ".tmp");
		try {
			Path folder = journalFile.toAbsolutePath().getParent();
			if (folder != null) {
				Files.createDirectories(folder);
			}
			Files.writeString(tmp, JSON.writeValueAsString(new JournalFile(histories())), StandardCharsets.UTF_8);
			Files.move(tmp, journalFile, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
		} catch (IOException | JacksonException e) {
			logger.error("Cannot write the feed read journal to {}", journalFile, e);
		}
	}

	/**
	 * Reads back the journal file. A read still running in it is read back as {@link FeedReadOutcome#INTERRUPTED}.
	 */
	private void readPersisted() {
		JournalFile persisted;
		try {
			persisted = JSON.readValue(Files.readString(journalFile, StandardCharsets.UTF_8), JournalFile.class);
		} catch (NoSuchFileException e) {
			logger.info("No feed read journal at {}, the journal starts empty", journalFile);
			return;
		} catch (IOException | JacksonException e) {
			logger.warn("Cannot read the feed read journal from {}, the journal starts empty", journalFile, e);
			return;
		}
		if (persisted == null || persisted.feeds() == null) {
			return;
		}
		int interrupted = 0;
		for (FeedReadHistory history : persisted.feeds()) {
			if (history == null || StringUtils.isBlank(history.feedKey()) || history.lastRead() == null) {
				continue;
			}
			FeedRead last = history.lastRead();
			if (last.running()) {
				// The JVM stopped during the read without reporting it (killed, out of memory)
				last = new FeedRead(last.startedAt(), null, FeedReadOutcome.INTERRUPTED, last.linesRead(), last.offersIndexed());
				interrupted++;
			}
			histories.put(history.feedKey(),
					new FeedReadHistory(history.feedKey(), history.datasourceConfigName(), last, history.okReads()));
		}
		logger.info("Read back the reads of {} feeds from {}, {} running reads recorded as INTERRUPTED", histories.size(),
				journalFile, interrupted);
	}

	/**
	 * Content of the journal file.
	 *
	 * @param feeds reads of every feed, sorted by key
	 */
	record JournalFile(List<FeedReadHistory> feeds) {
	}
}
