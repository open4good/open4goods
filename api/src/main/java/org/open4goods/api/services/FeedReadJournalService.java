package org.open4goods.api.services;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.UnaryOperator;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import org.apache.commons.lang3.StringUtils;
import org.open4goods.api.dto.FeedReadJournalReport;
import org.open4goods.api.model.FeedPass;
import org.open4goods.api.model.FeedRead;
import org.open4goods.api.model.FeedReadHistory;
import org.open4goods.api.model.PassIncompleteCause;
import org.open4goods.api.services.store.FragmentProgress;
import org.open4goods.commons.config.yml.datasource.DataSourceProperties;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.model.FeedStockValues;
import org.open4goods.services.feedservice.service.FeedKeys;
import org.open4goods.services.feedservice.service.FeedReadListener;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 * The expiry of offers by feed read (GOU-4803) reads {@link #lastRead(String)}, {@link #okReads(String)},
 * {@link #previousOkReads(String)} and {@link #okReadsBefore(String, long)}; {@code GET /feeds/reads} serves
 * {@link #report()}; the feed indexation pass queues the datasources in {@link #readOrder(Collection)}.
 * </p>
 * <p>
 * The journal also keeps the last feed passes of each datasource configuration (GOU-4952): their start and the feeds
 * they had to read ({@link #startPass}, {@link #passes(String)}). A read carries the start of the pass that queued it
 * ({@link FeedRead#passStartedAt()}), so a feed still queued by an earlier pass, or read by hand, never counts for
 * another one. A pass that a feed keeps incomplete for good carries the first cause of it
 * ({@link FeedPass#incompleteBy()}, GOU-4953), counted by {@link #incompletePasses(String)}.
 * </p>
 * <p>
 * The last pass over every feed, cut by a stop of the api, is resumed at the next start with its original start
 * ({@link #resumeFullPass}, GOU-5539), by {@link FeedPassResumeService}.
 * </p>
 * <p>
 * Two limits for GOU-4803:
 * </p>
 * <ul>
 * <li>{@code OK} is set at the end of the parsing, while fragments of the read can still wait in the memory queue of
 * {@code DataFragmentStoreService}: an api restart at that moment loses them, the read staying {@code OK}. Such a read
 * is never settled ({@link #settleReads()}, GOU-4803), so it makes no offer expire, and its pass is incomplete by
 * {@link PassIncompleteCause#RESTART}.</li>
 * <li>{@code offersIndexed} counts the fragments given to {@code DataFragmentStoreService.queueDataFragment}, which
 * then drops silently the fragments without a numeric GTIN and the brand fragments. It compares a feed from one night
 * to the next; it is not the exact count of offers written to the index.</li>
 * </ul>
 */
public class FeedReadJournalService implements FeedReadListener {

	private static final Logger logger = LoggerFactory.getLogger(FeedReadJournalService.class);

	/** {@code OK} reads whose median judges the volume of the next read (GOU-4803). */
	public static final int MEDIAN_OK_READS = 3;

	/**
	 * {@code OK} reads kept per feed: the last two can each be judged against the {@link #MEDIAN_OK_READS} before
	 * them, so that a read judged later (deferred sweep) still has its median when a newer read ended {@code OK}. As many
	 * reads queued outside a pass are kept between them (GOU-5439): they never replace a read of a pass.
	 */
	public static final int KEPT_OK_READS = MEDIAN_OK_READS + 2;

	/**
	 * Feed passes kept per datasource configuration: as many as the {@code OK} reads of a feed, an older pass has no
	 * read left to be judged on.
	 */
	public static final int KEPT_PASSES = KEPT_OK_READS;

	/**
	 * Label standing for a configured feed without URL (Awin line without the URL column): never read, it keeps the
	 * passes of its group incomplete.
	 */
	private static final String NO_URL = "no URL";

	/**
	 * A read is settled when its products are in the indexation queues, not in the index: those of the reads settled this
	 * long before the api was killed may be lost. As long as {@code indexation-config.batch-write-timeout}.
	 */
	static final Duration WRITE_MARGIN = Duration.ofMinutes(10);

	/** JSON file holding the journal. */
	private final Path journalFile;

	private final JsonStateFile<JournalFile> stateFile;

	/** Gives the end date of the reads. */
	private final Clock clock;

	/** Reads per feed key, guarded by {@code this}. */
	private final Map<String, FeedReadHistory> histories = new HashMap<>();

	/** Last feed passes per datasource configuration, newest first, guarded by {@code this}. */
	private final Map<String, List<FeedPass>> passes = new TreeMap<>();

	/** Changes with every change of the journal, see {@link #version()}. Written under {@code this}. */
	private volatile long version;

	/** Aggregation progress of the queued fragments; without it, no read is ever settled. */
	private volatile FragmentProgress fragmentProgress;

	/**
	 * {@code OK} reads not settled yet, per feed key, guarded by {@code this}. Not persisted: a restart can lose
	 * queued fragments, so these reads never settle.
	 */
	private final Map<String, List<PendingRead>> pendingReads = new HashMap<>();

	/** Last full feed pass, {@code null} when none is known, guarded by {@code this}. */
	private FullPass fullPass;

	/** Set once the api stopped without losing a queued element, guarded by {@code this}. */
	private boolean stoppedWithoutLoss;

	/** Date of the last write of the file, guarded by {@code this}. */
	private long writtenAt;

	/** Last date a read was settled since the start of the api, guarded by {@code this}. */
	private long lastSettledAt;

	/** Until when a read settled before this start of the api is known to be in the index, set at startup. */
	private long writtenThrough;

	/** Start of the pass resumed by this api, {@code null} without resume, guarded by {@code this}. */
	private Long resumedPass;

	/** Feeds the resumed pass had finished before the stop, guarded by {@code this}. */
	private Set<String> finishedBeforeResume = Set.of();

	/** Longest wait for the fragments of a read; {@code null}: no limit. */
	private volatile Duration settleTimeout;

	/**
	 * Creates the journal and reads back its file. A missing file starts an empty journal; an unreadable one is
	 * renamed {@code <name>.corrupt-<epoch ms>} first, so that it is kept for analysis and not overwritten.
	 *
	 * @param journalFile JSON file of the journal, its folder is created when missing
	 * @param clock       clock giving the end date of the reads
	 */
	public FeedReadJournalService(Path journalFile, Clock clock) {
		this.journalFile = Objects.requireNonNull(journalFile, "journalFile");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.stateFile = new JsonStateFile<>(journalFile, JournalFile.class, "feed read journal", clock);
		readPersisted();
	}

	/**
	 * @param name name of a file
	 * @return this file in the folder of the journal, kept across restarts like it
	 */
	Path sibling(String name) {
		return journalFile.resolveSibling(name);
	}

	/**
	 * Records the start of a feed pass (GOU-4952), before its first feed is queued: per datasource configuration it
	 * reads, the feeds expected. The datasources are then queued with the returned start, which their reads carry.
	 *
	 * @param configured every datasource configured, whatever the pass reads: a pass restricted to a provider is
	 *                   incomplete for a configuration that also has feeds elsewhere
	 * @param toRead     datasources the pass reads
	 * @return start of the pass (epoch ms)
	 */
	public synchronized long startPass(Collection<DataSourceProperties> configured,
			Collection<DataSourceProperties> toRead) {
		long startedAt = clock.millis();
		recordPass(startedAt, configured, toRead);
		persist();
		return startedAt;
	}

	/**
	 * Records the start of a pass over every configured feed, like {@link #startPass}: the only kind of pass resumed after
	 * a stop of the api ({@link #resumeFullPass}).
	 *
	 * @param datasources every datasource configured
	 * @return start of the pass (epoch ms)
	 */
	public synchronized long startFullPass(Collection<DataSourceProperties> datasources) {
		long startedAt = clock.millis();
		recordPass(startedAt, datasources, datasources);
		fullPass = new FullPass(startedAt, 0);
		persist();
		return startedAt;
	}

	private void recordPass(long startedAt, Collection<DataSourceProperties> configured,
			Collection<DataSourceProperties> toRead) {
		Map<String, Set<String>> expected = new TreeMap<>();
		toRead.forEach(ds -> expected.computeIfAbsent(groupOf(ds), group -> new TreeSet<>()).addAll(expectedKeys(ds)));
		for (DataSourceProperties ds : configured) {
			expected.computeIfPresent(groupOf(ds), (group, keys) -> {
				keys.addAll(expectedKeys(ds));
				return keys;
			});
		}
		expected.forEach((group, keys) -> {
			List<FeedPass> kept = new ArrayList<>(KEPT_PASSES);
			kept.add(new FeedPass(group, startedAt, List.copyOf(keys),
					keys.contains(FeedKeys.fromLabel(group, NO_URL)) ? PassIncompleteCause.NO_URL : null));
			passes.getOrDefault(group, List.of()).stream().limit(KEPT_PASSES - 1L).forEach(kept::add);
			passes.put(group, List.copyOf(kept));
		});
	}

	/**
	 * Tells why the last full pass is not resumed (GOU-5539), before the feed list is loaded.
	 *
	 * @param maxAge     age from which a pass is not resumed
	 * @param maxResumes resumes of one pass at most
	 * @param settling   false when no read is ever settled ({@code api.offer-expiry.by-feed-read} off): an {@code OK} read
	 *                   is then finished
	 * @return the reason, {@code null} when it can be resumed
	 */
	public synchronized String resumeRefusal(Duration maxAge, int maxResumes, boolean settling) {
		if (fullPass == null) {
			return "no full pass in the journal";
		}
		String pass = "the pass started at " + Instant.ofEpochMilli(fullPass.startedAt());
		if (newerPassThan(fullPass.startedAt())) {
			return "a newer pass started since " + pass;
		}
		if (clock.millis() - fullPass.startedAt() > maxAge.toMillis()) {
			return pass + " is older than " + maxAge;
		}
		if (unfinishedFeeds(settling).isEmpty()) {
			return pass + " is finished";
		}
		return fullPass.resumes() >= maxResumes ? pass + " was already resumed " + fullPass.resumes() + " times" : null;
	}

	/**
	 * @param passStartedAt start of a feed pass
	 * @return true when another pass started after it, whatever it reads
	 */
	public synchronized boolean newerPassThan(long passStartedAt) {
		return passes.values().stream().flatMap(List::stream).anyMatch(pass -> pass.startedAt() > passStartedAt);
	}

	/**
	 * Resumes the last full pass after a stop of the api (GOU-5539), with its original start. To be called once, at
	 * startup. The resume is counted and written before any feed is queued, so that a feed stopping the api cannot be read
	 * for ever. {@link PassIncompleteCause#RESTART} is removed from the groups whose unfinished feeds are all read again.
	 *
	 * @param configured every datasource configured
	 * @return what to queue, or why nothing is
	 * @see #resumeRefusal(Duration, int, boolean)
	 */
	public synchronized PassResume resumeFullPass(Collection<DataSourceProperties> configured, Duration maxAge,
			int maxResumes, boolean settling) {
		String refusal = resumeRefusal(maxAge, maxResumes, settling);
		if (refusal != null) {
			return PassResume.refused(refusal);
		}
		long startedAt = fullPass.startedAt();
		Set<String> unfinished = unfinishedFeeds(settling);
		// Their products may be lost: such a read must not complete its group before the feed is read again
		unfinished.forEach(feedKey -> unsettle(feedKey, startedAt));
		List<DataSourceProperties> toQueue = readOrder(configured).stream()
				.filter(ds -> feedKeys(ds).stream().anyMatch(unfinished::contains)).toList();
		Set<String> queued = toQueue.stream().flatMap(ds -> feedKeys(ds).stream()).filter(unfinished::contains)
				.collect(Collectors.toSet());
		if (queued.isEmpty()) {
			persist();
			return PassResume.refused("none of its " + unfinished.size() + " unfinished feeds is in the feed list");
		}
		fullPass = new FullPass(startedAt, fullPass.resumes() + 1);
		if (!persist()) {
			return PassResume.refused("the journal cannot be written");
		}
		List<FeedPass> resumed = fullPassGroups();
		resumed.stream().filter(pass -> pass.incompleteBy() == PassIncompleteCause.RESTART)
				.filter(pass -> pass.feedKeys().stream().anyMatch(queued::contains)
						&& pass.feedKeys().stream().allMatch(key -> queued.contains(key) || !unfinished.contains(key)))
				.forEach(this::removeRestart);
		finishedBeforeResume = resumed.stream().flatMap(pass -> pass.feedKeys().stream())
				.filter(key -> !unfinished.contains(key)).collect(Collectors.toSet());
		resumedPass = startedAt;
		persist();
		return new PassResume(null, startedAt, fullPass.resumes(), finishedBeforeResume.size(), toQueue, queued,
				unfinished.size() - queued.size());
	}

	/** The last full pass, for each group it reads. */
	private List<FeedPass> fullPassGroups() {
		return allPasses().stream().filter(pass -> pass.startedAt() == fullPass.startedAt()).toList();
	}

	/**
	 * Feeds the last full pass still has to read: neither {@code FAILED}, nor {@code OK} with its products in the index. A
	 * feed without URL is never read: left out.
	 */
	private Set<String> unfinishedFeeds(boolean settling) {
		long startedAt = fullPass.startedAt();
		return fullPassGroups().stream()
				.flatMap(pass -> pass.feedKeys().stream()
						.filter(key -> !key.equals(FeedKeys.fromLabel(pass.datasourceConfigName(), NO_URL))))
				.filter(key -> !failedIn(key, startedAt) && okReads(key).stream()
						.filter(read -> Objects.equals(read.passStartedAt(), startedAt))
						.noneMatch(read -> !settling || read.settledAt() != null && read.settledAt() <= writtenThrough))
				.collect(Collectors.toCollection(TreeSet::new));
	}

	private boolean failedIn(String feedKey, long passStartedAt) {
		return lastRead(feedKey).filter(read -> read.outcome() == FeedReadOutcome.FAILED
				&& Objects.equals(read.passStartedAt(), passStartedAt)).isPresent();
	}

	private void unsettle(String feedKey, long passStartedAt) {
		UnaryOperator<FeedRead> unsettled = read -> Objects.equals(read.passStartedAt(), passStartedAt)
				&& read.settledAt() != null ? read.settled(null) : read;
		histories.computeIfPresent(feedKey, (key, history) -> new FeedReadHistory(key, history.datasourceConfigName(),
				unsettled.apply(history.lastRead()), history.okReads().stream().map(unsettled).toList()));
	}

	/** The cause of a feed that failed before the stop, hidden by the restart, is not lost with it. */
	private void removeRestart(FeedPass pass) {
		PassIncompleteCause cause = pass.feedKeys().stream().anyMatch(key -> failedIn(key, pass.startedAt()))
				? PassIncompleteCause.READ_FAILED : null;
		passes.computeIfPresent(pass.datasourceConfigName(), (group, kept) -> kept.stream()
				.map(other -> other.equals(pass) ? pass.incomplete(cause) : other).toList());
	}

	@Override
	public synchronized boolean readBeforeResume(String feedKey, Long passStartedAt) {
		return feedKey != null && resumedPass != null && resumedPass.equals(passStartedAt)
				&& finishedBeforeResume.contains(feedKey);
	}

	/**
	 * Records that the api stops with its indexation queues empty and nothing lost (GOU-5539): the products of every
	 * settled read are in the index.
	 *
	 * @param settling true to settle first the reads ended since the last {@link #settleReads()}
	 */
	public synchronized void stoppedWithoutLoss(boolean settling) {
		if (settling) {
			settleReads();
		}
		stoppedWithoutLoss = true;
		persist();
	}

	private static String groupOf(DataSourceProperties datasource) {
		return Objects.requireNonNullElse(datasource.getDatasourceConfigName(), "");
	}

	/**
	 * Feed keys a pass has to read for a datasource, {@link #NO_URL} standing for a missing URL.
	 */
	private static List<String> expectedKeys(DataSourceProperties datasource) {
		List<String> keys = new ArrayList<>(feedKeys(datasource));
		if (keys.isEmpty() || datasource.getCsvDatasource().getDatasourceUrls().stream().anyMatch(StringUtils::isBlank)) {
			keys.add(FeedKeys.fromLabel(datasource.getDatasourceConfigName(), NO_URL));
		}
		return keys;
	}

	/**
	 * @param datasourceConfigName a datasource configuration
	 * @return its last feed passes, newest first, at most {@link #KEPT_PASSES}
	 */
	public synchronized List<FeedPass> passes(String datasourceConfigName) {
		return datasourceConfigName == null ? List.of() : passes.getOrDefault(datasourceConfigName, List.of());
	}

	/**
	 * @return the datasource configurations that have a feed pass, sorted
	 */
	public synchronized List<String> groups() {
		return List.copyOf(passes.keySet());
	}

	/**
	 * Records why a feed pass is incomplete (GOU-4953), unless a cause is already known.
	 *
	 * @param datasourceConfigName datasource configuration of the group
	 * @param passStartedAt        start of the pass
	 * @param cause                the cause
	 */
	public synchronized void passIncomplete(String datasourceConfigName, long passStartedAt, PassIncompleteCause cause) {
		if (markIncomplete(datasourceConfigName, passStartedAt, cause)) {
			persist();
		}
	}

	/** @return true when the journal changed, to be written */
	private boolean markIncomplete(String datasourceConfigName, Long passStartedAt, PassIncompleteCause cause) {
		List<FeedPass> kept = passes(datasourceConfigName);
		if (passStartedAt == null || kept.stream()
				.noneMatch(pass -> pass.startedAt() == passStartedAt && pass.incompleteBy() == null)) {
			return false;
		}
		passes.put(datasourceConfigName, kept.stream()
				.map(pass -> pass.startedAt() == passStartedAt ? pass.incomplete(cause) : pass).toList());
		return true;
	}

	/**
	 * Tells whether every feed of a pass of a group has ended its read of the pass (GOU-5704): none is running, none is
	 * left to read. A feed read again since, by a later pass or outside a pass, counts as ended once that read ended.
	 *
	 * @param datasourceConfigName datasource configuration of the group
	 * @param passStartedAt        start of the pass
	 * @return the pass, with what made it incomplete; empty while a read of it is running or left, or when the
	 *         journal no longer keeps it
	 */
	public synchronized Optional<FeedPass> passEnded(String datasourceConfigName, long passStartedAt) {
		String noUrl = FeedKeys.fromLabel(datasourceConfigName, NO_URL);
		return passes(datasourceConfigName).stream().filter(pass -> pass.startedAt() == passStartedAt).findFirst()
				.filter(pass -> pass.feedKeys().stream().filter(key -> !key.equals(noUrl)).allMatch(key -> {
					FeedReadHistory history = histories.get(key);
					FeedRead last = history == null ? null : history.lastRead();
					return last != null && !last.running() && (Objects.equals(last.passStartedAt(), passStartedAt)
							|| last.startedAt() > passStartedAt);
				}));
	}

	/**
	 * @param datasourceConfigName datasource configuration of the group
	 * @param passStartedAt        start of the pass
	 * @return the keys of the feeds the pass has to read, the stand-in of a missing URL left out; empty when the journal
	 *         no longer keeps the pass
	 */
	public synchronized Optional<List<String>> feedsToRead(String datasourceConfigName, long passStartedAt) {
		String noUrl = FeedKeys.fromLabel(datasourceConfigName, NO_URL);
		return passes(datasourceConfigName).stream().filter(pass -> pass.startedAt() == passStartedAt).findFirst()
				.map(pass -> pass.feedKeys().stream().filter(key -> !key.equals(noUrl)).toList());
	}

	/**
	 * Counts the incomplete passes of a group among those kept ({@link #KEPT_PASSES}), by cause (GOU-4953). The last pass
	 * counts once a cause is known: without one it may still be running.
	 *
	 * @param datasourceConfigName datasource configuration of the group
	 * @return the passes per cause, empty when none is incomplete
	 */
	public synchronized Map<PassIncompleteCause, Long> incompletePasses(String datasourceConfigName) {
		Map<PassIncompleteCause, Long> causes = new EnumMap<>(PassIncompleteCause.class);
		List<FeedPass> kept = passes(datasourceConfigName);
		for (int i = 0; i < kept.size(); i++) {
			PassIncompleteCause cause = kept.get(i).incompleteBy();
			if (cause == null && i > 0 && !allReadsSettled(kept.get(i))) {
				cause = PassIncompleteCause.NOT_READ;
			}
			if (cause != null) {
				causes.merge(cause, 1L, Long::sum);
			}
		}
		return causes;
	}

	/**
	 * Whether each feed of a pass has a settled read of it. A feed whose kept {@code OK} reads of passes all started after
	 * the pass is passed over: its read of the pass may have been replaced by newer ones.
	 */
	private boolean allReadsSettled(FeedPass pass) {
		return pass.feedKeys().stream().map(this::okReads).map(FeedReadJournalService::readsOfPasses)
				.allMatch(reads -> reads.size() == KEPT_OK_READS && reads.getLast().startedAt() > pass.startedAt()
						|| reads.stream().anyMatch(read -> Objects.equals(read.passStartedAt(), pass.startedAt())
								&& read.settledAt() != null));
	}

	/**
	 * @return a number that changes with every change of the journal: what was computed from the journal holds as long
	 *         as it is the same
	 */
	public long version() {
		return version;
	}

	@Override
	public synchronized void readStarted(String feedKey, String datasourceConfigName, long startedAt, Long passStartedAt,
			Long importedAt) {
		if (StringUtils.isBlank(feedKey)) {
			return;
		}
		FeedReadHistory previous = histories.get(feedKey);
		if (previous != null && previous.lastRead().running()) {
			logger.warn("Feed read of {} started at {} never ended, replaced by the read started at {}", feedKey,
					previous.lastRead().startedAt(), startedAt);
		}
		histories.put(feedKey, new FeedReadHistory(feedKey, datasourceConfigName,
				new FeedRead(startedAt, null, null, 0, 0, null, passStartedAt, importedAt, null),
				previous == null ? List.of() : previous.okReads()));
		persist();
	}

	/**
	 * Records the end of the running read of a feed. The end of another read (a read already reported
	 * {@link FeedReadOutcome#INTERRUPTED} by the api shutdown, then ending anyway) is ignored: a read ends once.
	 */
	@Override
	public synchronized void readEnded(String feedKey, long startedAt, FeedReadOutcome outcome, long linesRead,
			long offersIndexed, FeedStockValues stockValues) {
		FeedReadHistory history = feedKey == null ? null : histories.get(feedKey);
		if (history == null || !history.lastRead().running() || history.lastRead().startedAt() != startedAt) {
			logger.info("Ignored the end ({}) of the feed read of {} started at {}: not its running read", outcome, feedKey,
					startedAt);
			return;
		}
		FeedReadOutcome ending = outcome == null ? FeedReadOutcome.FAILED : outcome;
		FeedRead ended = new FeedRead(startedAt, clock.millis(), ending, linesRead, offersIndexed, null,
				history.lastRead().passStartedAt(), history.lastRead().importedAt(), stockValues);
		List<FeedRead> okReads = history.okReads();
		if (ending == FeedReadOutcome.OK) {
			// Its fragments may still wait in the aggregation queue: settled once they are aggregated (GOU-4803)
			FragmentProgress progress = fragmentProgress;
			if (progress != null) {
				List<PendingRead> pending = pendingReads.computeIfAbsent(feedKey, key -> new ArrayList<>());
				pending.add(new PendingRead(startedAt, ended.endedAt(), progress.queuedFragments(), ended.passStartedAt()));
				// A read no longer among the kept OK reads, of passes and outside them, has nothing left to settle
				if (pending.size() > 2 * KEPT_OK_READS) {
					pending.remove(0);
				}
			}
			// A feed read again by a resumed pass (GOU-5539) must not weigh twice in the median. A settled read still
			// completes its pass, and a cut file keeps its group out of the expiry by feed read (GOU-5035)
			boolean resumed = resumedPass != null && resumedPass.equals(ended.passStartedAt());
			okReads = kept(Stream.concat(Stream.of(ended), okReads.stream().filter(read -> !resumed
					|| !resumedPass.equals(read.passStartedAt()) || read.settledAt() != null || read.capped())).toList());
		}
		histories.put(feedKey, new FeedReadHistory(feedKey, history.datasourceConfigName(), ended, okReads));
		if (ending != FeedReadOutcome.OK) {
			// Only the api shutdown interrupts a read
			markIncomplete(FeedKeys.datasourceConfigName(feedKey), ended.passStartedAt(),
					ending == FeedReadOutcome.INTERRUPTED ? PassIncompleteCause.RESTART : PassIncompleteCause.READ_FAILED);
		}
		logger.info("Feed read of {} ended {}: {} lines read, {} offers indexed", feedKey, ending, linesRead, offersIndexed);
		persist();
	}

	/**
	 * Keeps the last {@link #KEPT_OK_READS} reads of passes and, among the reads as recent as them, the last
	 * {@link #KEPT_OK_READS} queued outside a pass (GOU-5439).
	 *
	 * @param okReads {@code OK} reads of a feed, newest first
	 */
	private static List<FeedRead> kept(List<FeedRead> okReads) {
		List<FeedRead> kept = new ArrayList<>(2 * KEPT_OK_READS);
		int ofPasses = 0;
		int outsidePasses = 0;
		for (FeedRead read : okReads) {
			if (ofPasses == KEPT_OK_READS) {
				break;
			}
			if (read.passStartedAt() != null) {
				ofPasses++;
				kept.add(read);
			} else if (outsidePasses++ < KEPT_OK_READS) {
				kept.add(read);
			}
		}
		return kept;
	}

	private static List<FeedRead> readsOfPasses(List<FeedRead> okReads) {
		return okReads.stream().filter(read -> read.passStartedAt() != null).toList();
	}

	/**
	 * Registers the aggregation progress of the queued fragments (GOU-4803): an {@code OK} read ending afterwards is
	 * settled by {@link #settleReads()} once the fragments queued before its end are aggregated. Without it, no read
	 * is ever settled, so none makes offers expire.
	 *
	 * @param fragmentProgress progress of the fragment queue
	 */
	public void setFragmentProgress(FragmentProgress fragmentProgress) {
		this.fragmentProgress = fragmentProgress;
	}

	/**
	 * Bounds the wait for the fragments of a read (GOU-4803): a read not settled within this time after its end never
	 * is, its offers expire with the next valid read of its feed.
	 *
	 * @param settleTimeout the longest wait, {@code null} for no limit
	 */
	public void setSettleTimeout(Duration settleTimeout) {
		this.settleTimeout = settleTimeout;
	}

	/**
	 * Settles the {@code OK} reads whose fragments, queued before their end, are all aggregated (GOU-4803): they get
	 * {@link FeedRead#settledAt()}, written to the journal file. Only a settled read can make offers expire. A read
	 * waiting longer than {@link #setSettleTimeout}, or whose fragments were lost with a failed batch (GOU-4953), is given
	 * up: its pass is incomplete.
	 */
	public synchronized void settleReads() {
		// The date of the file proves that the api outlived the writes of the last settled reads (WRITE_MARGIN)
		long provenAt = lastSettledAt + WRITE_MARGIN.toMillis();
		if (lastSettledAt > 0 && writtenAt < provenAt && clock.millis() >= provenAt) {
			write();
		}
		FragmentProgress progress = fragmentProgress;
		if (pendingReads.isEmpty() || progress == null) {
			return;
		}
		long aggregatedThrough = progress.aggregatedThrough();
		long now = clock.millis();
		boolean changed = false;
		for (var pending = pendingReads.entrySet().iterator(); pending.hasNext();) {
			Map.Entry<String, List<PendingRead>> entry = pending.next();
			for (var reads = entry.getValue().iterator(); reads.hasNext();) {
				PendingRead read = reads.next();
				if (read.queuedThrough() <= aggregatedThrough) {
					reads.remove();
					if (progress.lostSince(entry.getKey(), read.startedAt())) {
						logger.warn("Feed read of {} started at {} makes no offer expire: a batch of its fragments failed",
								entry.getKey(), read.startedAt());
						changed |= giveUp(entry.getKey(), read, PassIncompleteCause.BATCH_FAILED);
					} else {
						changed |= settle(entry.getKey(), read.startedAt(), now);
					}
				} else if (settleTimeout != null && now - read.endedAt() > settleTimeout.toMillis()) {
					reads.remove();
					logger.warn("Feed read of {} started at {} not settled {} after its end ({} fragments left before "
							+ "it): deferred to the next read of the feed", entry.getKey(), read.startedAt(),
							settleTimeout, read.queuedThrough() - aggregatedThrough);
					changed |= giveUp(entry.getKey(), read, PassIncompleteCause.SETTLE_TIMEOUT);
				}
			}
			if (entry.getValue().isEmpty()) {
				pending.remove();
			}
		}
		if (changed) {
			persist();
		}
	}

	private boolean giveUp(String feedKey, PendingRead read, PassIncompleteCause cause) {
		return markIncomplete(FeedKeys.datasourceConfigName(feedKey), read.passStartedAt(), cause);
	}

	/**
	 * Marks the {@code OK} read of a feed started at {@code startedAt} settled, in its last read and its {@code OK}
	 * reads.
	 *
	 * @return true when the read is still in the journal
	 */
	private boolean settle(String feedKey, long startedAt, long now) {
		FeedReadHistory history = histories.get(feedKey);
		if (history == null) {
			return false;
		}
		FeedRead last = history.lastRead();
		List<FeedRead> okReads = history.okReads().stream()
				.map(read -> read.startedAt() == startedAt ? read.settled(now) : read).toList();
		histories.put(feedKey, new FeedReadHistory(feedKey, history.datasourceConfigName(),
				last.startedAt() == startedAt && !last.running() ? last.settled(now) : last, okReads));
		lastSettledAt = now;
		logger.info("Feed read of {} started at {} settled: its fragments are aggregated", feedKey, startedAt);
		return true;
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
	 * @return the last {@code OK} reads of the feed, newest first: at most {@link #KEPT_OK_READS} of passes and as many
	 *         queued outside a pass
	 */
	public synchronized List<FeedRead> okReads(String feedKey) {
		FeedReadHistory history = feedKey == null ? null : histories.get(feedKey);
		return history == null ? List.of() : history.okReads();
	}

	@Override
	public FeedStockValues lastOkStockValues(String feedKey) {
		List<FeedRead> reads = okReads(feedKey);
		return reads.isEmpty() ? null : reads.getFirst().stockValues();
	}

	/**
	 * Returns the {@code OK} reads before the last read, whose median judges the volume of the last read (GOU-4803).
	 *
	 * @param feedKey key of the feed
	 * @return at most {@link #MEDIAN_OK_READS} {@code OK} reads started before the last read, newest first
	 */
	public synchronized List<FeedRead> previousOkReads(String feedKey) {
		FeedReadHistory history = feedKey == null ? null : histories.get(feedKey);
		return history == null ? List.of() : okReadsBefore(feedKey, history.lastRead().startedAt());
	}

	/**
	 * Returns the {@code OK} reads started strictly before a read, whose median judges the volume of that read
	 * (GOU-4803), even when newer reads ended since: the judged read never enters its own median. Only the reads of
	 * passes count, once there is one: two rereads of the same truncated file in a day (GOU-5439) would otherwise lower
	 * the median, and the next pass would make the missing offers expire.
	 *
	 * @param feedKey   key of the feed
	 * @param startedAt start of the judged read (epoch ms)
	 * @return at most {@link #MEDIAN_OK_READS} {@code OK} reads started before {@code startedAt}, newest first
	 */
	public synchronized List<FeedRead> okReadsBefore(String feedKey, long startedAt) {
		FeedReadHistory history = feedKey == null ? null : histories.get(feedKey);
		if (history == null) {
			return List.of();
		}
		List<FeedRead> before = history.okReads().stream().filter(read -> read.startedAt() < startedAt).toList();
		List<FeedRead> ofPasses = readsOfPasses(before);
		return (ofPasses.isEmpty() ? before : ofPasses).stream().limit(MEDIAN_OK_READS).toList();
	}

	/**
	 * Orders the datasources of a feed indexation pass (GOU-4801): the oldest last {@code OK} read first, a
	 * datasource with a URL never read {@code OK} (or without URL) at the head, ties broken by feed key. A datasource
	 * reads its URLs in turn: it is ranked by the oldest last {@code OK} read of its URLs. The order is the same from
	 * one pass to the next, and puts a feed skipped, failed or interrupted by a restart back at the head. Only the reads
	 * of passes count, once there is one: a feed read again at 18:30 (GOU-5439) keeps its place in the pass of the night,
	 * instead of moving to its end.
	 *
	 * @param datasources datasources to read
	 * @return the datasources in reading order
	 */
	public synchronized List<DataSourceProperties> readOrder(Collection<DataSourceProperties> datasources) {
		return datasources.stream().map(this::rank)
				.sorted(Comparator.comparing(ReadRank::lastOkStart, Comparator.nullsFirst(Comparator.<Long>naturalOrder()))
						.thenComparing(ReadRank::key, Comparator.nullsFirst(Comparator.<String>naturalOrder())))
				.map(ReadRank::datasource).toList();
	}

	/**
	 * Keys of the feeds of a datasource, sorted. A network can give a null URL (Awin line without the URL column) or no
	 * URL set: left out.
	 */
	static List<String> feedKeys(DataSourceProperties datasource) {
		return datasource.getCsvDatasource() == null || datasource.getCsvDatasource().getDatasourceUrls() == null
				? List.of()
				: datasource.getCsvDatasource().getDatasourceUrls().stream().filter(StringUtils::isNotBlank)
						.map(url -> FeedKeys.of(datasource.getDatasourceConfigName(), url)).sorted().toList();
	}

	private ReadRank rank(DataSourceProperties datasource) {
		String name = datasource.getDatasourceConfigName();
		List<String> keys = feedKeys(datasource);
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
			List<FeedRead> ofPasses = readsOfPasses(history.okReads());
			oldest = Math.min(oldest, (ofPasses.isEmpty() ? history.okReads() : ofPasses).getFirst().startedAt());
		}
		return new ReadRank(datasource, oldest, keys.get(0));
	}

	/**
	 * Rank of a datasource in {@link #readOrder(Collection)}.
	 *
	 * @param datasource  the datasource
	 * @param lastOkStart oldest start of the last {@code OK} pass read of its URLs, {@code null} when one was never read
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
	 * @return the journal with, per feed, the time between the starts of its two last {@code OK} reads, the largest
	 *         such time over its kept {@code OK} reads and the age of its last {@code OK} read, and the largest of them
	 *         over the journal
	 */
	public FeedReadJournalReport report() {
		long now = clock.millis();
		List<FeedReadJournalReport.Feed> feeds = histories().stream()
				.map(h -> new FeedReadJournalReport.Feed(h.feedKey(), h.datasourceConfigName(), h.lastRead(), h.okReads(),
						h.okReads().size() < 2 ? null : h.okReads().get(0).startedAt() - h.okReads().get(1).startedAt(),
						maxOkGap(h.okReads()), h.okReads().isEmpty() ? null : now - h.okReads().get(0).startedAt()))
				.toList();
		FeedReadJournalReport.Feed maxGap = largest(feeds, FeedReadJournalReport.Feed::maxOkGapMs);
		FeedReadJournalReport.Feed maxAge = largest(feeds, FeedReadJournalReport.Feed::lastOkAgeMs);
		return new FeedReadJournalReport(now, maxGap == null ? null : maxGap.maxOkGapMs(),
				maxGap == null ? null : maxGap.feedKey(), maxAge == null ? null : maxAge.lastOkAgeMs(),
				maxAge == null ? null : maxAge.feedKey(), feeds, allPasses());
	}

	/** The passes kept, by datasource configuration, newest first. */
	private synchronized List<FeedPass> allPasses() {
		return passes.values().stream().flatMap(List::stream).toList();
	}

	private static Long maxOkGap(List<FeedRead> okReads) {
		Long max = null;
		for (int i = 1; i < okReads.size(); i++) {
			long gap = okReads.get(i - 1).startedAt() - okReads.get(i).startedAt();
			max = max == null ? gap : Math.max(max, gap);
		}
		return max;
	}

	private static FeedReadJournalReport.Feed largest(List<FeedReadJournalReport.Feed> feeds,
			java.util.function.Function<FeedReadJournalReport.Feed, Long> value) {
		return feeds.stream().filter(f -> value.apply(f) != null).max(Comparator.comparing(value)).orElse(null);
	}

	/**
	 * Marks the journal changed, then writes it through a temporary file renamed over the journal file. A failure is
	 * logged; the journal is written again at the next event.
	 *
	 * @return true when the file is written
	 */
	private boolean persist() {
		version++;
		return write();
	}

	private boolean write() {
		writtenAt = clock.millis();
		return stateFile.write(new JournalFile(histories(), allPasses(), fullPass, stoppedWithoutLoss, writtenAt));
	}

	/**
	 * Reads back the journal file. A read still running in it is read back as {@link FeedReadOutcome#INTERRUPTED}, and the
	 * passes that the restart leaves incomplete are marked.
	 */
	private void readPersisted() {
		JournalFile persisted = stateFile.read().orElse(null);
		if (persisted == null || persisted.feeds() == null) {
			return;
		}
		fullPass = persisted.fullPass();
		writtenThrough = persisted.stoppedWithoutLoss() ? Long.MAX_VALUE
				: persisted.writtenAt() - WRITE_MARGIN.toMillis();
		int interrupted = 0;
		for (FeedReadHistory history : persisted.feeds()) {
			if (history == null || StringUtils.isBlank(history.feedKey()) || history.lastRead() == null) {
				continue;
			}
			FeedRead last = history.lastRead();
			if (last.running()) {
				// The JVM stopped during the read without reporting it (killed, out of memory)
				last = new FeedRead(last.startedAt(), null, FeedReadOutcome.INTERRUPTED, last.linesRead(), last.offersIndexed(),
						null, last.passStartedAt(), last.importedAt(), last.stockValues());
				interrupted++;
			}
			histories.put(history.feedKey(),
					new FeedReadHistory(history.feedKey(), history.datasourceConfigName(), last, history.okReads()));
		}
		// Absent from a file written before GOU-4952: the next pass is the first one kept
		for (FeedPass pass : persisted.passes() == null ? List.<FeedPass>of() : persisted.passes()) {
			if (pass != null && pass.datasourceConfigName() != null) {
				passes.computeIfAbsent(pass.datasourceConfigName(), group -> new ArrayList<>()).add(pass);
			}
		}
		passes.replaceAll((group, kept) -> List.copyOf(kept));
		passes.values().stream().flatMap(List::stream).filter(this::lostByRestart).toList()
				.forEach(pass -> markIncomplete(pass.datasourceConfigName(), pass.startedAt(), PassIncompleteCause.RESTART));
		logger.info("Read back the reads of {} feeds from {}, {} running reads recorded as INTERRUPTED", histories.size(),
				journalFile, interrupted);
	}

	/**
	 * Whether the stop of the api leaves a pass incomplete for good: the queued feeds, the running reads and the fragments
	 * of the reads not settled are lost. A feed without read counts for the last pass of the group only, an older one may
	 * have lacked it for another reason.
	 */
	private boolean lostByRestart(FeedPass pass) {
		if (allReadsSettled(pass)) {
			return false;
		}
		if (pass.equals(passes(pass.datasourceConfigName()).getFirst())) {
			return true;
		}
		return pass.feedKeys().stream().map(histories::get).filter(Objects::nonNull)
				.flatMap(history -> Stream.concat(Stream.of(history.lastRead()), history.okReads().stream()))
				.anyMatch(read -> Objects.equals(read.passStartedAt(), pass.startedAt()) && read.settledAt() == null
						&& read.outcome() != FeedReadOutcome.FAILED);
	}

	/**
	 * An {@code OK} read waiting for its fragments to be aggregated.
	 *
	 * @param startedAt     start of the read
	 * @param endedAt       end of the read
	 * @param queuedThrough fragments queued at its end ({@link FragmentProgress#queuedFragments()})
	 * @param passStartedAt start of the feed pass that queued it, {@code null} outside a pass
	 */
	private record PendingRead(long startedAt, long endedAt, long queuedThrough, Long passStartedAt) {
	}

	/**
	 * Content of the journal file.
	 *
	 * @param feeds  reads of every feed, sorted by key
	 * @param passes last feed passes of every datasource configuration, newest first; {@code null} in a file written
	 *               before GOU-4952
	 * @param fullPass           last pass over every feed; {@code null} in a file written before GOU-5539
	 * @param stoppedWithoutLoss true once the api that wrote the file stopped with its indexation queues empty
	 * @param writtenAt          date of the file (epoch ms)
	 */
	record JournalFile(List<FeedReadHistory> feeds, List<FeedPass> passes, FullPass fullPass,
			boolean stoppedWithoutLoss, long writtenAt) {
	}

	/**
	 * Last pass over every configured feed.
	 *
	 * @param startedAt start of the pass, that of its {@link FeedPass} in each group
	 * @param resumes   times it was resumed after a stop of the api
	 */
	record FullPass(long startedAt, int resumes) {
	}

	/**
	 * Resume of a pass by {@link #resumeFullPass}.
	 *
	 * @param refusal   why nothing is resumed, {@code null} when the pass is
	 * @param startedAt original start of the pass, to queue its datasources with
	 * @param resume    number of this resume, from 1
	 * @param finished  feeds the pass had finished, not read again
	 * @param toQueue   datasources with a feed to read again, in reading order
	 * @param feedKeys  feeds read again
	 * @param absent    unfinished feeds that are not in the feed list any more
	 */
	public record PassResume(String refusal, long startedAt, int resume, int finished,
			List<DataSourceProperties> toQueue, Set<String> feedKeys, int absent) {

		private static PassResume refused(String refusal) {
			return new PassResume(refusal, 0, 0, 0, List.of(), Set.of(), 0);
		}
	}
}
