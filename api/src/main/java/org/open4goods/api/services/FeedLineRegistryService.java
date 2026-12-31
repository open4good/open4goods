package org.open4goods.api.services;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

import org.open4goods.api.dto.LineRegistryPassReport;
import org.open4goods.api.dto.LineRegistryPassReport.ColumnChange;
import org.open4goods.api.model.FeedPass;
import org.open4goods.api.model.FeedRead;
import org.open4goods.api.services.FeedLineRegistryFiles.Header;
import org.open4goods.api.services.FeedLineRegistryMerge.Counts;
import org.open4goods.api.services.FeedLineRegistryMerge.Kind;
import org.open4goods.api.services.OfferExpiryByFeedRead.PassVerdict;
import org.open4goods.api.services.aggregation.services.realtime.PriceAggregationService;
import org.open4goods.api.services.store.WriteProgress;
import org.open4goods.commons.services.BarcodeValidationService;
import org.open4goods.model.datafragment.DataFragment;
import org.open4goods.model.localization.Market;
import org.open4goods.model.price.OfferValidity;
import org.open4goods.services.feedservice.model.FeedReadOutcome;
import org.open4goods.services.feedservice.service.FeedLineColumns;
import org.open4goods.services.feedservice.service.FeedLineFingerprint;
import org.open4goods.services.feedservice.service.FeedLineRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Registry of the feed lines read (GOU-5704, ADR 0030): per datasource configuration (group), the
 * fingerprints of the lines of each GTIN and the date each was last seen, in one file outside the heap. Each run of a
 * group (its reads by one feed pass, or one read outside a pass) appends its lines to a file of observations, merged
 * into the state of the group once its reads are over. In {@code measure}, nothing here changes the offers sent to
 * indexation.
 *
 * <p>In {@code on} ({@link Skipping}, GOU-5707), a run skips the unchanged lines out of our categories. A line is known
 * only once Elasticsearch wrote its product showing the offer of that line: the run is merged after the writes of its
 * fragments have ended, and an entry without a confirmed write is sent again. Whatever is in doubt is sent: list of the products in a category unknown, run
 * cut by a stop, other run of the group not merged yet, failed merge.
 *
 * <p>A complete and valid pass removes the entries it did not see; an incomplete one removes those not seen for
 * {@link #KEEP_UNSEEN}; a read outside a pass removes nothing. A state missing, unreadable or of another version is
 * started again from nothing, never an error.
 *
 * <p>In {@code on}, the offers follow the entries (GOU-5708). A pass is complete only once {@link PassJudge} proves it,
 * and when every line it sent was recorded. A group no longer read loses its entries {@link #KEEP_UNSEEN} after they
 * were last seen. The GTINs left without any entry are handed to {@link FeedLineAbsentOffers}, whose offers then lose
 * their longer validity, and {@link #isAbsent} tells the aggregation which of the offers it still holds are gone.
 */
public class FeedLineRegistryService implements FeedLineRegistry, OfferExpiryByFeedRead.FollowedOffers {

	private static final Logger logger = LoggerFactory.getLogger(FeedLineRegistryService.class);

	/** An entry not seen by an incomplete pass is kept this long after it was last seen. */
	static final Duration KEEP_UNSEEN = Duration.ofHours(48);

	/**
	 * A pass whose writes have ended waits this long for its verdict: its reads are settled and judged by the sweep of
	 * the offers by feed read, every 5 minutes. Without a verdict it is merged as incomplete.
	 */
	static final Duration VERDICT_WAIT = Duration.ofMinutes(15);

	/** Reports kept per group. */
	static final int KEPT_REPORTS = 5;

	/** GTINs of the sample of lines of a run, those of smallest hash, so that the next run samples the same. */
	static final int SAMPLE_GTINS = 1000;

	/** Lines kept per sampled GTIN. */
	static final int SAMPLE_LINES = 4;

	/** Columns given in a report. */
	static final int TOP_COLUMNS = 10;

	/** The ids of the products in a category are loaded again after this time. */
	static final Duration CATEGORIES_TTL = Duration.ofHours(1);

	/** Records buffered by a read before they are appended to the observations of its run. */
	private static final int READ_BUFFER_RECORDS = 2048;

	/** Confirmed writes buffered by a run before they are appended to its observations. */
	private static final int WRITTEN_BUFFER_RECORDS = 512;

	private final Path folder;

	private final FeedReadJournalService journal;

	private final BarcodeValidationService barcodes;

	private final Supplier<long[]> categoryIds;

	private final Clock clock;

	/** What skipping needs, {@code null} in measure and when the registry is off. */
	private final Skipping skipping;

	/** Version of the files of this mode. */
	private final int version;

	private final Map<String, Group> groups = new ConcurrentHashMap<>();

	/** Mode {@code on}: what the last merge of each group since the start of the api left in its state. */
	private final Map<String, FeedLineStateView> views = new ConcurrentHashMap<>();

	/** Last reports per group, newest first, guarded by itself. */
	private final Map<String, List<LineRegistryPassReport>> reports = new TreeMap<>();

	private final JsonStateFile<ReportsFile> reportsFile;

	/** Sorted ids of the products in a category and their load date, guarded by {@code categoriesLock}. */
	private long[] categories;

	private long categoriesLoadedAt;

	private final Object categoriesLock = new Object();

	/**
	 * What the mode {@code on} needs (GOU-5707).
	 *
	 * @param writes   tells when the writes of a run have ended
	 * @param activity told the offers of the skipped lines
	 * @param passes   tells which passes are proven complete and valid (GOU-5708)
	 * @param absent   takes the longer validity away from the offers of the GTINs no longer held, {@code null} to leave
	 *                 their files in place
	 */
	public record Skipping(WriteProgress writes, DatasourceOfferActivityService activity, PassJudge passes,
			FeedLineAbsentOffers absent) {
	}

	/** Judges the feed passes: {@link OfferExpiryByFeedRead#verdict}. */
	@FunctionalInterface
	public interface PassJudge {

		/**
		 * @param datasourceConfigName datasource configuration of the group
		 * @param passStartedAt        start of the pass
		 * @return whether the pass proves that what it did not see is gone
		 */
		PassVerdict verdict(String datasourceConfigName, long passStartedAt);
	}

	/** Reports kept across restarts. */
	record ReportsFile(Map<String, List<LineRegistryPassReport>> groups) {
	}

	/** Sample of the lines of a run: per GTIN, its lines and the hash of each column. */
	record SampleFile(List<SampleGtin> gtins) {
	}

	record SampleGtin(long gtin, List<SampleLine> lines) {
	}

	/**
	 * A sampled line.
	 *
	 * @param fingerprint fingerprint of the line
	 * @param columns     hash of each column, by name
	 * @param kinds       kind of the columns that are not {@code OTHER}, by name; {@code null} in a sample written
	 *                    before GOU-5714
	 * @param awinImages  hash of the image columns holding an Awin address without its {@code feedId}, by name;
	 *                    {@code null} when none
	 */
	record SampleLine(long fingerprint, Map<String, Long> columns, Map<String, FeedLineColumns.Kind> kinds,
			Map<String, Long> awinImages) {
	}

	/** Comparison of the sample of a run to the previous one (GOU-5714), the counts in a category apart. */
	static final class SampleComparison {
		/** Per column, the changed lines where it differs. */
		final Map<String, Long> columns = new HashMap<>();
		long changed;
		long changedInCategory;
		long volatileOnly;
		long volatileOnlyInCategory;
		long awinImageFeedIdOnly;
		long awinImageFeedIdOnlyInCategory;
	}

	/** Creates a registry that skips nothing: {@code measure}, or {@code off}. */
	public FeedLineRegistryService(Path folder, FeedReadJournalService journal, BarcodeValidationService barcodes,
			Supplier<long[]> categoryIds, Clock clock) {
		this(folder, journal, barcodes, categoryIds, clock, null);
	}

	/**
	 * Creates the registry. Nothing is written before the first read: a registry that is off writes no file.
	 *
	 * @param folder      folder of the files of the registry, created at the first read
	 * @param journal     journal of the feed reads, which tells when the reads of a pass are over
	 * @param barcodes    turns a GTIN into its product id
	 * @param categoryIds gives the sorted ids of the products in one of our categories, {@code null} when unknown
	 * @param clock       dates the lines seen and the commits
	 * @param skipping    skips the unchanged lines (mode {@code on}), {@code null} to skip nothing
	 */
	public FeedLineRegistryService(Path folder, FeedReadJournalService journal, BarcodeValidationService barcodes,
			Supplier<long[]> categoryIds, Clock clock, Skipping skipping) {
		this.skipping = skipping;
		this.version = skipping == null ? FeedLineRegistryFiles.VERSION : FeedLineRegistryFiles.CONFIRMED_VERSION;
		this.folder = Objects.requireNonNull(folder, "folder");
		this.journal = Objects.requireNonNull(journal, "journal");
		this.barcodes = Objects.requireNonNull(barcodes, "barcodes");
		this.categoryIds = Objects.requireNonNull(categoryIds, "categoryIds");
		this.clock = Objects.requireNonNull(clock, "clock");
		this.reportsFile = new JsonStateFile<>(folder.resolve("reports.json"), ReportsFile.class,
				"feed line registry reports", clock);
		if (Files.exists(folder.resolve("reports.json"))) {
			reportsFile.read().map(ReportsFile::groups).ifPresent(reports::putAll);
		}
		if (skipping == null) {
			// The offers change without the registry from now on: back in on, these writes would be wrongly trusted
			files("*.reg").stream().filter(file -> FeedLineRegistryFiles.header(file, FeedLineRegistryFiles.STATE_MAGIC,
					FeedLineRegistryFiles.CONFIRMED_VERSION) != null).forEach(FeedLineRegistryService::delete);
			files("*.obs").stream().filter(file -> FeedLineRegistryFiles.header(file,
					FeedLineRegistryFiles.OBSERVATIONS_MAGIC, FeedLineRegistryFiles.CONFIRMED_VERSION) != null)
					.forEach(FeedLineRegistryService::delete);
			// Out of on, every offer lives 2 days again (GOU-5708): nothing is left to take away from them
			files("*" + FeedLineAbsentOffers.SUFFIX + "{,.new,.tmp}").forEach(FeedLineRegistryService::delete);
		} else {
			// Files a stop left half written: the GTINs of a merge not ended, whose observations are merged again
			files("*" + FeedLineAbsentOffers.SUFFIX + "{.new,.tmp}").forEach(FeedLineRegistryService::delete);
			// The states left by the former api keep telling which offers are gone
			for (Path file : files("*.reg")) {
				Header header = FeedLineRegistryFiles.stateHeader(file, version);
				if (header != null && FeedLineRegistryFiles.invalidState(file, header.group(), version) == null) {
					Group group = groups.computeIfAbsent(header.group(), Group::new);
					try {
						if (file.equals(statePath(group))) {
							view(group, file);
						}
					} catch (IOException | RuntimeException e) {
						logger.warn("Feed line registry of {}: state not mapped: {}", group.name, e.getMessage());
					}
				}
			}
		}
	}

	/** Reads, runs and files of one group, guarded by itself. */
	private static final class Group {

		private final String name;

		private final String safeName;

		/** Runs not committed yet, by id. */
		private final Map<Long, Run> runs = new HashMap<>();

		private Group(String name) {
			this.name = name;
			this.safeName = FeedLineRegistryFiles.safeName(name);
		}
	}

	/** Observations of a run being read, guarded by itself. */
	private static final class Run {

		private final long id;

		private final boolean pass;

		private final String datasourceName;

		private final boolean afterRestart;

		/** Keys of the feeds whose read this run was told. */
		private final Set<String> feedsRead = new HashSet<>();

		/** Lines this run may skip, {@code null} to skip none. */
		private volatile FeedLineSkipIndex skippable;

		/** Tells when the writes of the run have ended, set once its reads are over: the run then waits for its commit. */
		private BooleanSupplier writesEnded;

		/** Date the writes of the run were first seen ended, 0 before: its pass then waits for its verdict. */
		private long writesEndedAt;

		/** Set when lines sent could not be recorded. */
		private volatile boolean recordLost;

		private ByteBuffer written;

		private long skipped;

		private FileChannel observations;

		/** Set once committed or reset: what its reads still send is dropped. */
		private volatile boolean closed;

		private int openReads;

		private long files;

		private long filesNotReimported;

		private long refused;

		private long withoutGtin;

		private long fingerprintNanos;

		private long observationNanos;

		/** Sample by hash of the GTIN, the smallest kept. */
		private final TreeMap<Long, SampleGtin> sample = new TreeMap<>();

		/** Hash from which a GTIN is not sampled: the largest of a full sample. */
		private volatile long sampleLimit = Long.MAX_VALUE;

		private Run(long id, boolean pass, String datasourceName, FileChannel observations, boolean afterRestart) {
			this.id = id;
			this.pass = pass;
			this.datasourceName = datasourceName;
			this.observations = observations;
			this.afterRestart = afterRestart;
		}

		private synchronized void append(ByteBuffer records) throws IOException {
			if (!closed) {
				FeedLineRegistryFiles.writeFully(observations, records, observations.size());
			}
		}

		/** Records a confirmed write. One that cannot be recorded, or comes after the commit, leaves its line to be sent again. */
		private synchronized void written(long gtin, long fingerprint, long stamp) {
			if (closed) {
				return;
			}
			if (written == null) {
				written = ByteBuffer.allocate(FeedLineRegistryFiles.RECORD * WRITTEN_BUFFER_RECORDS);
			}
			written.putLong(gtin).putLong(fingerprint).putLong(stamp);
			if (!written.hasRemaining()) {
				flushWritten();
			}
		}

		private void flushWritten() {
			if (written == null) {
				return;
			}
			try {
				append(written.flip());
			} catch (IOException e) {
				logger.warn("Cannot record the confirmed writes of run {}, their lines are sent again: {}", id,
						e.getMessage());
			} finally {
				written.clear();
			}
		}

		private synchronized void sample(long hash, long gtin, FeedLineFingerprint.Line line) {
			if (closed || hash >= sampleLimit) {
				return;
			}
			SampleGtin sampled = sample.get(hash);
			if (sampled == null) {
				sampled = new SampleGtin(gtin, new ArrayList<>());
				sample.put(hash, sampled);
				if (sample.size() > SAMPLE_GTINS) {
					sample.pollLastEntry();
				}
				if (sample.size() == SAMPLE_GTINS) {
					sampleLimit = sample.lastKey();
				}
			}
			if (sampled.gtin() != gtin || sampled.lines().size() >= SAMPLE_LINES
					|| sampled.lines().stream().anyMatch(kept -> kept.fingerprint() == line.fingerprint())) {
				return;
			}
			Map<String, Long> columns = new TreeMap<>();
			Map<String, FeedLineColumns.Kind> kinds = new TreeMap<>();
			Map<String, Long> awinImages = null;
			for (int i = 0; i < line.columns().length; i++) {
				columns.put(line.columns()[i], line.columnHashes()[i]);
				FeedLineColumns.Kind kind = line.kinds() == null ? null : line.kinds()[i];
				if (kind != null && kind != FeedLineColumns.Kind.OTHER) {
					kinds.put(line.columns()[i], kind);
				}
				if (line.awinImageHashes() != null && line.awinImageHashes()[i] != 0) {
					if (awinImages == null) {
						awinImages = new TreeMap<>();
					}
					awinImages.put(line.columns()[i], line.awinImageHashes()[i]);
				}
			}
			sampled.lines().add(new SampleLine(line.fingerprint(), columns, kinds, awinImages));
		}

		private synchronized void readEnded(long refusedLines, long linesWithoutGtin, long skippedLines, long fingerprint,
				long observation) {
			openReads--;
			skipped += skippedLines;
			refused += refusedLines;
			withoutGtin += linesWithoutGtin;
			fingerprintNanos += fingerprint;
			observationNanos += observation;
		}

		private synchronized boolean idle() {
			return !closed && openReads == 0;
		}

		/** Whether every line the run sent is in its observations. */
		private synchronized boolean complete() {
			return !afterRestart && !recordLost && openReads == 0;
		}

		/**
		 * Whether the run itself read each of these feeds (GOU-5708). A run opened again under the id of its pass, after
		 * its merge, a reset of its group or the loss of its observations, holds the lines of the feeds read since alone:
		 * the others would pass for absent.
		 */
		private synchronized boolean read(Collection<String> feedKeys) {
			return feedsRead.containsAll(feedKeys);
		}

		private synchronized void close() {
			flushWritten();
			closed = true;
			skippable = null;
			try {
				observations.close();
			} catch (IOException e) {
				logger.warn("Cannot close the observations of run {}: {}", id, e.getMessage());
			}
		}
	}

	@Override
	public FeedLineRead readStarted(String feedKey, String datasourceConfigName, String datasourceName, long startedAt,
			Long passStartedAt, Long importedAt) {
		if (datasourceConfigName == null || datasourceConfigName.isBlank()) {
			return null;
		}
		Group group = groups.computeIfAbsent(datasourceConfigName, Group::new);
		long runId = passStartedAt == null ? startedAt : passStartedAt;
		boolean notReimported = notReimported(feedKey, startedAt, importedAt);
		// Read again for each file: a product that entered a category since the last one is sent
		long[] inCategory = skipping == null ? null : categories(true);
		synchronized (group) {
			commitWritten(group);
			if (passStartedAt != null) {
				// The runs of older passes never saw the end of their reads: committed as incomplete
				commitOlderRuns(group, passStartedAt);
			}
			Run run = group.runs.get(runId);
			if (run == null) {
				run = openRun(group, runId, passStartedAt != null, datasourceName);
				group.runs.put(runId, run);
				run.skippable = skipping == null ? null : skippable(group, run);
			}
			synchronized (run) {
				run.writesEnded = null;
				run.openReads++;
				run.files++;
				run.feedsRead.add(feedKey);
				if (notReimported) {
					run.filesNotReimported++;
				}
			}
			return new LineRead(group, run, startedAt, inCategory);
		}
	}

	/**
	 * Lines a new run of a group may skip, {@code null} for none. A run that goes on after a stop skips none: a line sent
	 * just before may not be recorded. Neither does a run while another one is not merged: the state does not tell what
	 * that one wrote.
	 */
	private FeedLineSkipIndex skippable(Group group, Run run) {
		Path state = statePath(group);
		if (run.afterRestart || observationFiles(group).size() > 1
				|| FeedLineRegistryFiles.invalidState(state, group.name, version) != null) {
			return null;
		}
		try {
			long lines = FeedLineRegistryFiles.stateHeader(state, version).second();
			FeedLineSkipIndex index = FeedLineSkipIndex.build(state, lines, otherStates(group, run.datasourceName),
					FeedLineStamp.dayOf(run.id), folder.resolve(group.safeName + "." + run.id + ".skip"));
			if (index == null) {
				logger.warn("Feed line registry of {}: run {} skips no line, its {} lines are too many for the index",
						group.name, run.id, lines);
			}
			return index;
		} catch (IOException | RuntimeException e) {
			logger.error("Feed line registry of {}: run {} skips no line", group.name, run.id, e);
			return null;
		}
	}

	/** Whether the network gave a feed the import date of its previous OK read: the file did not change. */
	private boolean notReimported(String feedKey, long startedAt, Long importedAt) {
		if (importedAt == null) {
			return false;
		}
		return journal.okReads(feedKey).stream().filter(read -> read.startedAt() < startedAt).findFirst()
				.map(FeedRead::importedAt).filter(importedAt::equals).isPresent();
	}

	/** Record of the lines of one read, by its worker alone. */
	private final class LineRead implements FeedLineRead {

		private final Group group;

		private final Run run;

		private final long startedAt;

		private final ByteBuffer buffer = ByteBuffer.allocate(FeedLineRegistryFiles.RECORD * READ_BUFFER_RECORDS);

		private long refused;

		private long withoutGtin;

		private long observationNanos;

		private long skipped;

		/** Mode {@code on}: sorted ids of the products in a category when the read started, {@code null} when unknown. */
		private final long[] inCategory;

		private LineRead(Group group, Run run, long startedAt, long[] inCategory) {
			this.group = group;
			this.run = run;
			this.startedAt = startedAt;
			this.inCategory = inCategory;
		}

		@Override
		public boolean skips(FeedLineFingerprint.Line line, Market market) {
			FeedLineSkipIndex skippable = run.skippable;
			if (skippable == null || inCategory == null) {
				return false;
			}
			long start = System.nanoTime();
			long entry = skippable.find(line.fingerprint());
			long id = FeedLineSkipIndex.gtin(entry);
			if (entry == 0 || Arrays.binarySearch(inCategory, id) >= 0) {
				return false;
			}
			record(id, line, FeedLineStamp.skipped(startedAt));
			if (FeedLineSkipIndex.isOffer(entry)) {
				skipping.activity().record(run.datasourceName, market, clock.millis());
			}
			skipped++;
			observationNanos += System.nanoTime() - start;
			return true;
		}

		/**
		 * Only the offers the registry follows live beyond 2 days: those out of our categories, whose line can be skipped
		 * once their write is confirmed.
		 */
		@Override
		public void sending(DataFragment fragment, FeedLineFingerprint.Line line) {
			Long id = inCategory == null ? null : barcodes.toProductId(fragment.gtin());
			if (id == null || Arrays.binarySearch(inCategory, id) >= 0) {
				return;
			}
			fragment.setExpiresAt(fragment.getLastIndexationDate() + OfferValidity.SKIPPABLE_FOR_MILLIS);
			// Neither the fragment nor the columns of the line are held until the write
			Run confirmed = run;
			long gtin = id;
			long fingerprint = line.fingerprint();
			long stamp = FeedLineStamp.written(startedAt, FeedLineStamp.dayOf(run.id), PriceAggregationService.isOffer(fragment));
			fragment.setOnWritten(() -> confirmed.written(gtin, fingerprint, stamp));
		}

		@Override
		public void accepted(String gtin, FeedLineFingerprint.Line line) {
			long start = System.nanoTime();
			Long id = line == null ? null : barcodes.toProductId(gtin);
			if (id == null) {
				withoutGtin++;
				return;
			}
			record(id, line, FeedLineStamp.sent(startedAt));
			observationNanos += System.nanoTime() - start;
		}

		private void record(long id, FeedLineFingerprint.Line line, long stamp) {
			buffer.putLong(id).putLong(line.fingerprint()).putLong(stamp);
			if (!buffer.hasRemaining()) {
				flush();
			}
			long hash = FeedLineFingerprint.mix(id) >>> 1;
			if (hash < run.sampleLimit) {
				run.sample(hash, id, line);
			}
		}

		@Override
		public void refused() {
			refused++;
		}

		@Override
		public void abandoned() {
			run.recordLost = true;
		}

		private void flush() {
			buffer.flip();
			try {
				run.append(buffer);
			} catch (IOException e) {
				run.recordLost = true;
				throw new UncheckedIOException("Cannot record the lines of run " + run.id + " of " + group.name, e);
			} finally {
				buffer.clear();
			}
		}

		@Override
		public void ended(FeedReadOutcome outcome, long fingerprintNanos) {
			long start = System.nanoTime();
			try {
				flush();
			} finally {
				run.readEnded(refused, withoutGtin, skipped, fingerprintNanos,
						observationNanos + System.nanoTime() - start);
			}
			if (outcome == FeedReadOutcome.INTERRUPTED) {
				// The api stops: the run is committed at the next pass, or goes on with the resumed one
				return;
			}
			synchronized (group) {
				if (!run.idle()) {
					return;
				}
				Optional<Kind> kind = endedAs(group, run);
				if (kind.isPresent() && skipping != null) {
					run.writesEnded = skipping.writes().writesEnded();
				} else if (kind.isPresent()) {
					commit(group, run, kind.get());
				}
			}
		}
	}

	/** What a run without a read in progress is, empty while its pass still has files to read. */
	private Optional<Kind> endedAs(Group group, Run run) {
		return !run.pass ? Optional.of(Kind.OFF_PASS) : journal.passEnded(group.name, run.id)
				.map(pass -> pass.incompleteBy() == null ? Kind.PASS_COMPLETE : Kind.PASS_INCOMPLETE);
	}

	/**
	 * Mode {@code on} (GOU-5707): merges the runs whose reads are over once the writes of their fragments have ended,
	 * then the groups no longer read whose entries have not been seen for {@link #KEEP_UNSEEN}, and takes the longer
	 * validity away from the offers of the GTINs these merges no longer hold (GOU-5708). Does nothing in the other modes,
	 * whose runs are merged at the end of their last read.
	 */
	@Scheduled(fixedDelayString = "PT1M", initialDelayString = "PT1M")
	public void commitWritten() {
		if (skipping != null) {
			for (Group group : groups.values()) {
				synchronized (group) {
					commitWritten(group);
				}
			}
			commitUnseen();
			if (skipping.absent() != null) {
				skipping.absent().unfollowPending(clock.millis());
			}
		}
	}

	private void commitWritten(Group group) {
		for (Run run : List.copyOf(group.runs.values())) {
			if (run.writesEnded != null && run.writesEnded.getAsBoolean()) {
				kindOf(group, run).ifPresent(kind -> commit(group, run, kind));
			}
		}
	}

	/**
	 * What a run whose writes have ended is, empty while its pass waits for its verdict (GOU-5708). The read journal
	 * alone does not prove a pass: a read cut by its network or falling in volume is judged later, and never while
	 * offers do not expire by feed read. A pass removes at once what it did not see only when it is proven, when every
	 * line it sent is in its observations and when this run read each feed of the pass: a line seen but not recorded,
	 * or recorded by a former run of the same pass, would pass for absent.
	 */
	private Optional<Kind> kindOf(Group group, Run run) {
		Kind kind = endedAs(group, run).orElse(Kind.PASS_INCOMPLETE);
		if (kind != Kind.PASS_COMPLETE) {
			return Optional.of(kind);
		}
		if (!run.complete() || !journal.feedsToRead(group.name, run.id).filter(run::read).isPresent()) {
			return Optional.of(Kind.PASS_INCOMPLETE);
		}
		long now = clock.millis();
		if (run.writesEndedAt == 0) {
			run.writesEndedAt = now;
		}
		return switch (skipping.passes().verdict(group.name, run.id)) {
		case COMPLETE -> Optional.of(Kind.PASS_COMPLETE);
		case INCOMPLETE -> Optional.of(Kind.PASS_INCOMPLETE);
		case PENDING -> now - run.writesEndedAt < VERDICT_WAIT.toMillis() ? Optional.empty()
				: Optional.of(Kind.PASS_INCOMPLETE);
		};
	}

	/**
	 * Merges, without any read, the groups whose oldest entry has not been seen for {@link #KEEP_UNSEEN}: a feed down,
	 * frozen or out of the configuration is no longer merged by its reads, and its offers would stay as long as their
	 * longer validity. A group with a run not merged waits for it.
	 */
	private void commitUnseen() {
		long now = clock.millis();
		for (Path file : files("*.reg")) {
			Header header = FeedLineRegistryFiles.stateHeader(file, version);
			if (header == null || header.second() == 0 || header.fourth() >= now - KEEP_UNSEEN.toMillis()) {
				continue;
			}
			Group group = groups.computeIfAbsent(header.group(), Group::new);
			synchronized (group) {
				if (file.equals(statePath(group)) && group.runs.isEmpty() && observationFiles(group).isEmpty()) {
					commitFile(group, null, now, Kind.NO_READ, header.datasourceName(), null, true);
				}
			}
		}
	}

	private Path statePath(Group group) {
		return folder.resolve(group.safeName + ".reg");
	}

	private Path observationsPath(Group group, long runId) {
		return folder.resolve(group.safeName + "." + runId + ".obs");
	}

	private Path samplePath(Group group) {
		return folder.resolve(group.safeName + ".samples.json");
	}

	/**
	 * Opens the observations of a run, those left by a stop of the api kept: a line cut by the stop is dropped.
	 */
	private Run openRun(Group group, long runId, boolean pass, String datasourceName) {
		Path file = observationsPath(group, runId);
		try {
			Files.createDirectories(folder);
			FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.READ,
					StandardOpenOption.WRITE);
			Header header = Header.read(channel);
			boolean kept = header != null && header.magic() == FeedLineRegistryFiles.OBSERVATIONS_MAGIC
					&& header.version() == version && header.first() == runId
					&& Header.sameName(header.group(), group.name);
			if (kept) {
				long records = (channel.size() - FeedLineRegistryFiles.HEADER) / FeedLineRegistryFiles.RECORD;
				channel.truncate(FeedLineRegistryFiles.HEADER + records * FeedLineRegistryFiles.RECORD);
				logger.info("Feed line registry of {}: run {} goes on, {} lines recorded before the stop", group.name,
						runId, records);
			} else {
				channel.truncate(0);
				FeedLineRegistryFiles.writeFully(channel, new Header(FeedLineRegistryFiles.OBSERVATIONS_MAGIC,
						version, runId, pass ? 1 : 0, group.name, datasourceName).bytes(), 0);
			}
			return new Run(runId, pass, datasourceName, channel, kept);
		} catch (IOException e) {
			throw new UncheckedIOException("Cannot open the observations of " + group.name, e);
		}
	}

	/** Commits the runs of a group older than a pass, in memory or left on disk by a stop of the api. */
	private void commitOlderRuns(Group group, long passStartedAt) {
		for (Run run : List.copyOf(group.runs.values())) {
			// One whose reads are over keeps waiting for its writes
			if (run.pass && run.id < passStartedAt && run.writesEnded == null) {
				commit(group, run, Kind.PASS_INCOMPLETE);
			}
		}
		for (Path file : observationFiles(group)) {
			Long runId = runId(group, file);
			if (runId != null && runId < passStartedAt && !group.runs.containsKey(runId)) {
				Header header = FeedLineRegistryFiles.header(file, FeedLineRegistryFiles.OBSERVATIONS_MAGIC, version);
				if (header == null || !Header.sameName(header.group(), group.name)) {
					delete(file);
				} else {
					commitFile(group, file, runId, header.second() == 1 ? Kind.PASS_INCOMPLETE : Kind.OFF_PASS,
							header.datasourceName(), null, false);
				}
			}
		}
	}

	private List<Path> observationFiles(Group group) {
		return files(group.safeName + ".*.obs");
	}

	private List<Path> files(String glob) {
		if (!Files.isDirectory(folder)) {
			return List.of();
		}
		List<Path> files = new ArrayList<>();
		try (DirectoryStream<Path> stream = Files.newDirectoryStream(folder, glob)) {
			stream.forEach(files::add);
		} catch (IOException e) {
			logger.warn("Cannot list the files of the feed line registry in {}: {}", folder, e.getMessage());
		}
		return files;
	}

	private static Long runId(Group group, Path file) {
		String name = file.getFileName().toString();
		try {
			return Long.valueOf(name.substring(group.safeName.length() + 1, name.length() - ".obs".length()));
		} catch (RuntimeException e) {
			return null;
		}
	}

	/** Commits a run of a group, under the lock of the group. */
	private void commit(Group group, Run run, Kind kind) {
		boolean complete = run.complete();
		run.close();
		group.runs.remove(run.id);
		if (skipping != null) {
			logger.info("Feed line registry of {}: run {} skipped {} lines", group.name, run.id, run.skipped);
		}
		commitFile(group, observationsPath(group, run.id), run.id, kind, run.datasourceName, run, complete);
	}

	/**
	 * Merges the observations of a run into the state of its group, then measures and logs the run. A failure is
	 * logged: the observations are dropped, the state stays as it was, except in {@code on}, where it no longer tells what
	 * was written: it is dropped too, and the next pass sends every line.
	 *
	 * @param observations observations of the run, {@code null} for {@link Kind#NO_READ}
	 * @param run          the run in memory, {@code null} for observations left by a stop of the api
	 * @param complete     whether every line the run sent is in its observations
	 */
	private void commitFile(Group group, Path observations, long runId, Kind ended, String datasourceName, Run run,
			boolean complete) {
		long start = System.nanoTime();
		long now = clock.millis();
		// Another run of the group is going on (GOU-5708): it may have skipped a line this one did not see, its
		// observations are not merged yet. Nothing unseen is removed, a later merge will
		boolean overlapped = skipping != null && (!group.runs.isEmpty()
				|| observationFiles(group).stream().anyMatch(file -> !file.equals(observations)));
		Kind kind = overlapped && ended == Kind.PASS_COMPLETE ? Kind.PASS_INCOMPLETE : ended;
		Path state = statePath(group);
		Path target = folder.resolve(group.safeName + ".reg.tmp");
		// Named by its merge too: a run opened again under the same id never replaces GTINs still waiting
		Path absent = folder.resolve(group.safeName + "." + runId + "." + now + FeedLineAbsentOffers.SUFFIX);
		Path absentTmp = folder.resolve(absent.getFileName() + ".new");
		String invalid = FeedLineRegistryFiles.invalidState(state, group.name, version);
		if (invalid != null && !"missing".equals(invalid)) {
			logger.warn("Feed line registry of {}: state not read ({}), started again from nothing", group.name, invalid);
		}
		try {
			// The start of the last complete pass merged stays the one the state held, until a pass proves a later one
			Header former = invalid == null ? FeedLineRegistryFiles.stateHeader(state, version) : null;
			long completeBefore = skipping == null ? 0 : kind == Kind.PASS_COMPLETE ? runId : former == null ? 0 : former.third();
			Header header = new Header(FeedLineRegistryFiles.STATE_MAGIC, version, now, 0,
					group.name, datasourceName, completeBefore, 0);
			long[] categoryIds = categories(false);
			FeedLineRegistryMerge merge = new FeedLineRegistryMerge(kind, overlapped ? 0 : now - KEEP_UNSEEN.toMillis(),
					categoryIds, skipping != null, complete);
			if (skipping != null) {
				// Only the offers seen before this merge are those of the GTINs it lets go
				merge.absentTo(absentTmp, new Header(FeedLineRegistryFiles.ABSENT_MAGIC, version, now, 0, group.name,
						datasourceName));
			}
			Counts counts = merge.run(observations, invalid == null ? state : null, otherStates(group, datasourceName),
					target, header, folder.resolve(group.safeName));
			if (Files.exists(absentTmp)) {
				// Before the state: a stop between the two hands these GTINs over all the same, and the observations left
				// are merged again
				Files.move(absentTmp, absent, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			}
			Files.move(target, state, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
			if (skipping != null) {
				view(group, state);
			}
			SampleComparison sample = compareSample(group, run, kind, categoryIds);
			LineRegistryPassReport report = report(group, runId, kind, now, datasourceName, run, invalid,
					categoryIds != null, counts, sample, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start),
					Files.size(state));
			logger.info("Feed line registry of {}: {}", group.name, report);
			synchronized (reports) {
				List<LineRegistryPassReport> kept = new ArrayList<>(KEPT_REPORTS);
				kept.add(report);
				// A group no longer read is merged by the clock once per file: only the last of these reports is kept, so
				// that they leave those of its passes in place
				reports.getOrDefault(group.name, List.of()).stream()
						.filter(older -> kind != Kind.NO_READ || !Kind.NO_READ.name().equals(older.kind()))
						.limit(KEPT_REPORTS - 1L).forEach(kept::add);
				reports.put(group.name, List.copyOf(kept));
				reportsFile.write(new ReportsFile(new TreeMap<>(reports)));
			}
		} catch (IOException | RuntimeException e) {
			logger.error("Feed line registry of {}: commit of run {} failed, its lines are dropped", group.name, runId, e);
			delete(target);
			delete(absentTmp);
			if (skipping != null) {
				delete(state);
				views.remove(group.name);
			}
		} finally {
			if (observations != null) {
				delete(observations);
			}
		}
	}

	/** Keeps what a merge left in the state of a group, for {@link #isAbsent}; nothing when the state proves no absence. */
	private void view(Group group, Path state) throws IOException {
		Header header = FeedLineRegistryFiles.stateHeader(state, version);
		FeedLineStateView view = header == null ? null : FeedLineStateView.open(state, header);
		if (view == null) {
			views.remove(group.name);
		} else {
			views.put(group.name, view);
		}
	}

	/**
	 * {@inheritDoc}
	 *
	 * <p>Read from the state as the last merge of the group wrote it since the api started. No answer before that merge,
	 * nor after a reset, a state lost or a failed merge: nothing is then gone because of the registry. A state started
	 * again from nothing proves an absence once a complete pass is merged into it: the offers seen before the start of
	 * that pass, whose GTIN it did not see, are gone.
	 */
	@Override
	public boolean isAbsent(String datasourceConfigName, long gtin, long seenAt) {
		FeedLineStateView view = views.get(datasourceConfigName);
		return view != null && seenAt < view.completeBefore() && !view.holds(gtin);
	}

	@Override
	public boolean isMerging(String datasourceConfigName) {
		Group group = groups.get(datasourceConfigName);
		if (group == null) {
			return false;
		}
		synchronized (group) {
			return !group.runs.isEmpty();
		}
	}

	/** Valid states of the other groups of a datasource, for the GTINs that several groups hold. */
	private List<Path> otherStates(Group group, String datasourceName) {
		List<Path> others = new ArrayList<>();
		for (Path file : files("*.reg")) {
			Header header = FeedLineRegistryFiles.stateHeader(file, version);
			if (header != null && !file.equals(statePath(group)) && Objects.equals(header.datasourceName(), datasourceName)
					&& FeedLineRegistryFiles.invalidState(file, header.group(), version) == null) {
				others.add(file);
			}
		}
		return others;
	}

	/**
	 * Sorted ids of the products in a category, {@code null} when unknown.
	 *
	 * @param reload true to load them now, false to load them at most once per {@link #CATEGORIES_TTL}
	 */
	private long[] categories(boolean reload) {
		synchronized (categoriesLock) {
			long now = clock.millis();
			if (reload || categoriesLoadedAt == 0 || now - categoriesLoadedAt >= CATEGORIES_TTL.toMillis()) {
				try {
					categories = categoryIds.get();
				} catch (RuntimeException e) {
					logger.warn("Feed line registry: products in a category unknown ({})", e.getMessage());
					categories = null;
				}
				categoriesLoadedAt = now;
			}
			return categories;
		}
	}

	/**
	 * Compares the sample of a run to the previous sample of its group: for each GTIN with one line in both, the
	 * columns that differ, and whether only volatile columns or only the {@code feedId} of Awin images differ
	 * (GOU-5714). The sample of a pass replaces the previous one.
	 *
	 * @param categories sorted ids of the products in a category, {@code null} when unknown
	 * @return the comparison
	 */
	private SampleComparison compareSample(Group group, Run run, Kind kind, long[] categories) {
		SampleComparison comparison = new SampleComparison();
		if (run == null) {
			return comparison;
		}
		List<SampleGtin> current;
		synchronized (run) {
			current = List.copyOf(run.sample.values());
		}
		JsonStateFile<SampleFile> file = new JsonStateFile<>(samplePath(group), SampleFile.class,
				"feed line registry sample", clock);
		Map<Long, SampleGtin> previous = new HashMap<>();
		if (Files.exists(samplePath(group))) {
			file.read().map(SampleFile::gtins).orElse(List.of()).forEach(gtin -> previous.put(gtin.gtin(), gtin));
		}
		for (SampleGtin gtin : current) {
			SampleGtin before = previous.get(gtin.gtin());
			if (before == null || gtin.lines().size() != 1 || before.lines().size() != 1
					|| gtin.lines().getFirst().fingerprint() == before.lines().getFirst().fingerprint()) {
				continue;
			}
			boolean inCategory = categories != null && Arrays.binarySearch(categories, gtin.gtin()) >= 0;
			comparison.changed++;
			SampleLine now = gtin.lines().getFirst();
			SampleLine then = before.lines().getFirst();
			Set<String> names = new LinkedHashSet<>(now.columns().keySet());
			names.addAll(then.columns().keySet());
			List<String> differing = names.stream()
					.filter(name -> !Objects.equals(now.columns().get(name), then.columns().get(name))).toList();
			differing.forEach(name -> comparison.columns.merge(name, 1L, Long::sum));
			switch (changeOf(now, then, differing)) {
			case VOLATILE_ONLY -> {
				comparison.volatileOnly++;
				comparison.volatileOnlyInCategory += inCategory ? 1 : 0;
			}
			case AWIN_IMAGE_FEED_ID_ONLY -> {
				comparison.awinImageFeedIdOnly++;
				comparison.awinImageFeedIdOnlyInCategory += inCategory ? 1 : 0;
			}
			case OTHER -> {
				// Counted in the changed lines only
			}
			}
			if (inCategory) {
				comparison.changedInCategory++;
			}
		}
		if (kind != Kind.OFF_PASS) {
			file.write(new SampleFile(current));
		}
		return comparison;
	}

	/** What changed in a sampled line between two runs. */
	enum Change {
		/** Only price, stock, URL or date columns, the {@code feedId} of an Awin image aside. */
		VOLATILE_ONLY,
		/** Only the {@code feedId} of Awin image addresses. */
		AWIN_IMAGE_FEED_ID_ONLY,
		/** Any other column. */
		OTHER
	}

	/**
	 * Tells what changed between two reads of a sampled line. An image column that differs by the {@code feedId} of
	 * its Awin addresses alone does not count as changed. A column takes its kind in the newer read, else in the older.
	 *
	 * @param differing columns whose hash differs
	 */
	static Change changeOf(SampleLine now, SampleLine then, List<String> differing) {
		boolean feedIdOnly = false;
		boolean volatileOnly = true;
		boolean real = false;
		for (String name : differing) {
			Long nowImage = now.awinImages() == null ? null : now.awinImages().get(name);
			if (nowImage != null && then.awinImages() != null && nowImage.equals(then.awinImages().get(name))) {
				feedIdOnly = true;
				continue;
			}
			real = true;
			FeedLineColumns.Kind kind = kindOf(now, name);
			if (kind == null) {
				kind = kindOf(then, name);
			}
			if (kind == null || !kind.volatileOnly()) {
				volatileOnly = false;
			}
		}
		if (!real) {
			return feedIdOnly ? Change.AWIN_IMAGE_FEED_ID_ONLY : Change.OTHER;
		}
		return volatileOnly ? Change.VOLATILE_ONLY : Change.OTHER;
	}

	private static FeedLineColumns.Kind kindOf(SampleLine line, String column) {
		return line.kinds() == null ? null : line.kinds().get(column);
	}

	private LineRegistryPassReport report(Group group, long runId, Kind kind, long now, String datasourceName, Run run,
			String invalid, boolean categoriesKnown, Counts counts, SampleComparison sample, long commitMs,
			long stateBytes) {
		Long skipped = null;
		List<ColumnChange> top = sample.columns.entrySet().stream()
				.sorted(Map.Entry.<String, Long>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
				.limit(TOP_COLUMNS).map(entry -> new ColumnChange(entry.getKey(), entry.getValue())).toList();
		long files = 0;
		long notReimported = 0;
		long refused = 0;
		long withoutGtin = 0;
		long fingerprintNanos = 0;
		long observationNanos = 0;
		long sampledGtins = 0;
		boolean afterRestart = kind != Kind.NO_READ;
		if (run != null) {
			synchronized (run) {
				files = run.files;
				notReimported = run.filesNotReimported;
				refused = run.refused;
				withoutGtin = run.withoutGtin;
				fingerprintNanos = run.fingerprintNanos;
				observationNanos = run.observationNanos;
				sampledGtins = run.sample.size();
				afterRestart = run.afterRestart;
				skipped = skipping == null ? null : run.skipped;
			}
		}
		return new LineRegistryPassReport(group.name, datasourceName, runId, kind.name(), now, afterRestart,
				invalid == null ? "state" : invalid, files, notReimported, refused, withoutGtin, counts.observedLines,
				counts.gtins, counts.identical, counts.changed, counts.added, counts.absent, counts.removed,
				counts.keptAbsent, counts.entries, categoriesKnown ? counts.linesInCategory : null,
				categoriesKnown ? counts.identicalInCategory : null, counts.multiLineGtins, counts.multiLineLines,
				counts.multiLinePartlyChanged, counts.otherGroupGtins, counts.otherGroupLines, counts.otherGroupChanged,
				sampledGtins, sample.changed, top, categoriesKnown ? sample.changedInCategory : null, sample.volatileOnly,
				categoriesKnown ? sample.volatileOnlyInCategory : null, sample.awinImageFeedIdOnly,
				categoriesKnown ? sample.awinImageFeedIdOnlyInCategory : null, counts.singleLineChanged,
				categoriesKnown ? counts.singleLineChangedInCategory : null, counts.multiLineChangedLines,
				categoriesKnown ? counts.multiLineChangedInCategory : null,
				categoriesKnown ? volatileShare(counts.multiLineChangedInCategory, sample.volatileOnlyInCategory,
						sample.changedInCategory, counts.singleLineChangedInCategory) : null,
				categoriesKnown ? volatileShare(counts.multiLineChangedLines - counts.multiLineChangedInCategory,
						sample.volatileOnly - sample.volatileOnlyInCategory, sample.changed - sample.changedInCategory,
						counts.singleLineChanged - counts.singleLineChangedInCategory) : null,
				TimeUnit.NANOSECONDS.toMillis(fingerprintNanos), TimeUnit.NANOSECONDS.toMillis(observationNanos),
				commitMs, stateBytes, skipped, skipping == null ? null : counts.identicalSent,
				skipping == null ? null : counts.unfollowed);
	}

	/**
	 * Estimated share of the changed lines where only volatile columns changed (GOU-5714):
	 * {@code (multiLine + volatileOnly / sampledChanged × singleLine) / (multiLine + singleLine)}, to 4 decimals.
	 *
	 * @param multiLine      changed or new lines of the known GTINs with several lines
	 * @param volatileOnly   sampled changed lines where only volatile columns changed
	 * @param sampledChanged sampled changed lines
	 * @param singleLine     changed lines of the GTINs with one line
	 * @return the share, {@code null} when no line changed, or when single-line GTINs changed and none was sampled
	 */
	static Double volatileShare(long multiLine, long volatileOnly, long sampledChanged, long singleLine) {
		if (multiLine + singleLine == 0 || singleLine > 0 && sampledChanged == 0) {
			return null;
		}
		double single = singleLine == 0 ? 0 : (double) volatileOnly / sampledChanged * singleLine;
		return Math.round((multiLine + single) / (multiLine + singleLine) * 10_000) / 10_000.0;
	}

	/**
	 * @return the last reports of each group, newest first, by group name
	 */
	public Map<String, List<LineRegistryPassReport>> reports() {
		synchronized (reports) {
			return new TreeMap<>(reports);
		}
	}

	/**
	 * Forgets everything the registry holds for a group: state, runs not committed, sample and reports. Its next read
	 * is compared to nothing.
	 *
	 * @param datasourceConfigName datasource configuration of the group
	 * @return true when something was removed
	 */
	public boolean reset(String datasourceConfigName) {
		Group group = groups.computeIfAbsent(datasourceConfigName, Group::new);
		boolean removed = false;
		synchronized (group) {
			for (Run run : group.runs.values()) {
				run.close();
				removed = true;
			}
			group.runs.clear();
			List<Path> files = new ArrayList<>(observationFiles(group));
			files.add(statePath(group));
			files.add(folder.resolve(group.safeName + ".reg.tmp"));
			files.add(samplePath(group));
			files.addAll(files(group.safeName + ".sort-*"));
			for (Path file : files) {
				removed |= delete(file);
			}
			views.remove(group.name);
		}
		synchronized (reports) {
			if (reports.remove(datasourceConfigName) != null) {
				removed = true;
				reportsFile.write(new ReportsFile(new TreeMap<>(reports)));
			}
		}
		logger.info("Feed line registry of {} reset: {}", datasourceConfigName, removed ? "files removed" : "nothing held");
		return removed;
	}

	/**
	 * Resets every group of a datasource (its purge, GOU-5704), see {@link #reset}.
	 *
	 * @param datasourceName name of the datasource, e.g. {@code darty.com}
	 * @return the groups reset, sorted
	 */
	public List<String> resetDatasource(String datasourceName) {
		Set<String> names = new TreeSet<>();
		for (Group group : groups.values()) {
			synchronized (group) {
				group.runs.values().stream().filter(run -> Objects.equals(run.datasourceName, datasourceName))
						.forEach(run -> names.add(group.name));
			}
		}
		for (Path file : files("*.reg")) {
			Header header = FeedLineRegistryFiles.stateHeader(file, version);
			if (header != null && Objects.equals(header.datasourceName(), datasourceName)) {
				names.add(header.group());
			}
		}
		for (Path file : files("*.obs")) {
			Header header = FeedLineRegistryFiles.header(file, FeedLineRegistryFiles.OBSERVATIONS_MAGIC, version);
			if (header != null && Objects.equals(header.datasourceName(), datasourceName)) {
				names.add(header.group());
			}
		}
		synchronized (reports) {
			reports.forEach((group, kept) -> {
				if (kept.stream().anyMatch(report -> Objects.equals(report.datasourceName(), datasourceName))) {
					names.add(group);
				}
			});
		}
		names.forEach(this::reset);
		return List.copyOf(names);
	}

	private static boolean delete(Path file) {
		try {
			return Files.deleteIfExists(file);
		} catch (IOException e) {
			logger.warn("Cannot delete {}: {}", file, e.getMessage());
			return false;
		}
	}
}
