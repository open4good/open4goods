package org.open4goods.api.services;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.PriorityQueue;

import org.open4goods.api.services.FeedLineRegistryFiles.Header;
import org.open4goods.api.services.FeedLineRegistryFiles.RecordReader;
import org.open4goods.api.services.FeedLineRegistryFiles.RecordWriter;

/**
 * Commit of the observations of a run into the state of its group (GOU-5704, ADR 0030), with its counts. The
 * observations are sorted outside the heap: sorted chunks of {@link #CHUNK} records written to temporary files, then
 * merged with the state, both sorted by GTIN then fingerprint. The heap holds one chunk, whatever the number of lines.
 */
final class FeedLineRegistryMerge {

	/** Records sorted in memory at once: 6 MB. */
	static final int CHUNK = 1 << 18;

	/** What the commit does with the entries of the state that the run did not see. */
	enum Kind {
		/** Complete and valid pass: they are removed. */
		PASS_COMPLETE,
		/** Pass cut or failed: they are kept {@code 48 h} after they were last seen. */
		PASS_INCOMPLETE,
		/** Read outside a pass: they are kept, and not counted as absent. */
		OFF_PASS,
		/** No read at all (GOU-5708): a group no longer read loses its entries {@code 48 h} after they were last seen. */
		NO_READ
	}

	/** Counts of a commit, filled by {@link #run}. */
	static final class Counts {
		long observedLines;
		long gtins;
		long identical;
		long changed;
		long added;
		long absent;
		long removed;
		long keptAbsent;
		long entries;
		long multiLineGtins;
		long multiLineLines;
		long multiLinePartlyChanged;
		long linesInCategory;
		long identicalInCategory;
		long otherGroupGtins;
		long otherGroupLines;
		long otherGroupChanged;
		/** Changed lines of the GTINs with one line in the run and in the state (GOU-5714). */
		long singleLineChanged;
		long singleLineChangedInCategory;
		/** Changed or new lines of the GTINs of the state with several lines, in the run or in the state. */
		long multiLineChangedLines;
		long multiLineChangedInCategory;
		/** Lines of the state seen again and sent all the same, their write not confirmed or their weekly day come (GOU-5708). */
		long identicalSent;
		/** GTINs of the state left without any entry: the registry no longer follows their offers (GOU-5708). */
		long unfollowed;
		/** Oldest date seen among the entries of the new state, {@link Long#MAX_VALUE} when it has none. */
		long oldestSeen = Long.MAX_VALUE;
	}

	private static final Comparator<RecordReader> ORDER = (a, b) -> compare(a.gtin, a.fingerprint, b.gtin, b.fingerprint);

	private final Kind kind;

	private final long keepSince;

	private final long[] categories;

	private final boolean skipping;

	private final boolean complete;

	private final Counts counts = new Counts();

	/** Observations of the current GTIN: fingerprints and stamps ({@link FeedLineStamp}). */
	private long[] observedFp = new long[8];
	private long[] observedStamp = new long[8];
	private int observed;

	/** Entries of the state of the current GTIN. */
	private long[] stateFp = new long[8];
	private long[] stateStamp = new long[8];
	private int stated;

	/** File of the GTINs left without any entry and its header, {@code null} to write none. */
	private Path absent;
	private Header absentHeader;
	private RecordWriter absentWriter;

	/**
	 * Writes the GTINs that the merge leaves without any entry to a file, created at the first one (GOU-5708).
	 *
	 * @param file   file of these GTINs, one record each
	 * @param header its header
	 * @return this merge
	 */
	FeedLineRegistryMerge absentTo(Path file, Header header) {
		this.absent = file;
		this.absentHeader = header;
		return this;
	}

	/**
	 * @param kind       what becomes of the entries not seen
	 * @param keepSince  for {@link Kind#PASS_INCOMPLETE}: entries last seen before are removed
	 * @param categories sorted ids of the products in a category, {@code null} when unknown
	 * @param skipping   mode {@code on} (GOU-5707): the only line of a GTIN replaces its only entry, whatever the kind
	 * @param complete   whether every line the run sent is in its observations. Otherwise an entry not seen may no longer
	 *                   be what the index holds: its write is not trusted any more
	 */
	FeedLineRegistryMerge(Kind kind, long keepSince, long[] categories, boolean skipping, boolean complete) {
		this.kind = kind;
		this.keepSince = keepSince;
		this.categories = categories;
		this.skipping = skipping;
		this.complete = complete;
	}

	/**
	 * Writes the new state of a group.
	 *
	 * @param observations observations of the run, {@code null} for {@link Kind#NO_READ}
	 * @param state        valid state of the group, {@code null} to start from nothing
	 * @param others       valid states of the other groups of the same datasource
	 * @param target       file of the new state, replaced
	 * @param header       header of the new state, its number of records set here
	 * @param tmpPrefix    prefix of the temporary files of the sort, deleted at the end
	 * @return the counts
	 */
	Counts run(Path observations, Path state, List<Path> others, Path target, Header header, Path tmpPrefix)
			throws IOException {
		List<Path> chunks = observations == null ? List.of() : sortChunks(observations, tmpPrefix);
		List<RecordReader> readers = new ArrayList<>();
		try {
			PriorityQueue<RecordReader> queue = new PriorityQueue<>(Math.max(1, chunks.size()), ORDER);
			for (Path chunk : chunks) {
				RecordReader reader = new RecordReader(chunk, FeedLineRegistryFiles.HEADER, 0);
				readers.add(reader);
				if (reader.next()) {
					queue.add(reader);
				}
			}
			RecordReader stateReader = state == null ? null : RecordReader.state(state);
			if (stateReader != null) {
				readers.add(stateReader);
			}
			List<RecordReader> otherReaders = new ArrayList<>();
			for (Path other : others) {
				RecordReader reader = RecordReader.state(other);
				readers.add(reader);
				if (reader.next()) {
					otherReaders.add(reader);
				}
			}
			boolean stateLeft = stateReader != null && stateReader.next();
			try (RecordWriter writer = new RecordWriter(target, header)) {
				while (!queue.isEmpty() || stateLeft) {
					long gtin = queue.isEmpty() ? stateReader.gtin
							: stateLeft ? Math.min(queue.peek().gtin, stateReader.gtin) : queue.peek().gtin;
					observed = 0;
					while (!queue.isEmpty() && queue.peek().gtin == gtin) {
						RecordReader reader = queue.poll();
						addObserved(reader.fingerprint, reader.stamp);
						if (reader.next()) {
							queue.add(reader);
						}
					}
					stated = 0;
					while (stateLeft && stateReader.gtin == gtin) {
						addStated(stateReader.fingerprint, stateReader.stamp);
						stateLeft = stateReader.next();
					}
					merge(gtin, writer, inOtherGroup(otherReaders, gtin));
				}
				writer.finishState(new Header(header.magic(), header.version(), header.first(), writer.records(),
						header.group(), header.datasourceName(), header.third(),
						skipping && writer.records() > 0 ? counts.oldestSeen : 0));
				counts.entries = writer.records();
			}
			if (absentWriter != null) {
				absentWriter.finish();
			}
		} finally {
			if (absentWriter != null) {
				absentWriter.close();
			}
			for (RecordReader reader : readers) {
				reader.close();
			}
			for (Path chunk : chunks) {
				Files.deleteIfExists(chunk);
			}
		}
		return counts;
	}

	/** Records an observation, the same fingerprint twice keeping its last date. */
	private void addObserved(long fingerprint, long stamp) {
		if (observed > 0 && observedFp[observed - 1] == fingerprint) {
			observedStamp[observed - 1] = FeedLineStamp.sameRun(observedStamp[observed - 1], stamp);
			return;
		}
		if (observed == observedFp.length) {
			observedFp = Arrays.copyOf(observedFp, observed * 2);
			observedStamp = Arrays.copyOf(observedStamp, observed * 2);
		}
		observedFp[observed] = fingerprint;
		observedStamp[observed++] = stamp;
	}

	private void addStated(long fingerprint, long stamp) {
		if (stated == stateFp.length) {
			stateFp = Arrays.copyOf(stateFp, stated * 2);
			stateStamp = Arrays.copyOf(stateStamp, stated * 2);
		}
		stateFp[stated] = fingerprint;
		stateStamp[stated++] = stamp;
	}

	/** Whether a GTIN is in the state of another group of the datasource, the readers moved up to it. */
	static boolean inOtherGroup(List<RecordReader> others, long gtin) throws IOException {
		boolean found = false;
		for (var it = others.iterator(); it.hasNext();) {
			RecordReader reader = it.next();
			boolean left = true;
			while (left && reader.gtin < gtin) {
				left = reader.next();
			}
			if (!left) {
				it.remove();
			} else if (reader.gtin == gtin) {
				found = true;
			}
		}
		return found;
	}

	/** Compares the lines of a GTIN to its state, counts them and writes its new entries, sorted by fingerprint. */
	private void merge(long gtin, RecordWriter writer, boolean inOtherGroup) throws IOException {
		// The former line is gone, even when its file is not read again: back later, it must be sent
		boolean replaced = skipping && observed == 1 && stated == 1 && observedFp[0] != stateFp[0];
		boolean trusted = !skipping || !newerLineInState()
				&& !FeedLineSkipIndex.severalLines(observed + keptUnseen(replaced), inOtherGroup);
		int both = 0;
		int o = 0;
		int s = 0;
		long before = writer.records();
		while (o < observed || s < stated) {
			int order = o == observed ? 1 : s == stated ? -1 : Long.compare(observedFp[o], stateFp[s]);
			if (order == 0) {
				both++;
				counts.identicalSent += FeedLineStamp.isSkipped(observedStamp[o]) ? 0 : 1;
				write(writer, gtin, observedFp[o], confirmed(FeedLineStamp.merged(observedStamp[o++], stateStamp[s++]), trusted));
			} else if (order < 0) {
				write(writer, gtin, observedFp[o], confirmed(FeedLineStamp.merged(observedStamp[o++], 0), trusted));
			} else {
				// An entry of the state not seen by the run
				if (keepsUnseen(s, replaced)) {
					write(writer, gtin, stateFp[s], confirmed(stateStamp[s], trusted && complete));
					if (kind == Kind.PASS_INCOMPLETE || kind == Kind.NO_READ) {
						counts.keptAbsent++;
					}
				} else {
					counts.removed++;
				}
				s++;
			}
		}
		if (writer.records() == before) {
			unfollowed(gtin);
		}
		int onlyObserved = observed - both;
		int onlyStated = stated - both;
		boolean changes = onlyObserved > 0 || onlyStated > 0 && kind != Kind.OFF_PASS;
		if (observed > 0) {
			boolean inCategory = categories != null && Arrays.binarySearch(categories, gtin) >= 0;
			int changed = Math.min(onlyObserved, onlyStated);
			int added = Math.max(0, onlyObserved - onlyStated);
			counts.gtins++;
			counts.observedLines += observed;
			counts.identical += both;
			counts.changed += changed;
			counts.added += added;
			if (kind != Kind.OFF_PASS) {
				counts.absent += Math.max(0, onlyStated - onlyObserved);
			}
			if (Math.max(observed, stated) > 1) {
				counts.multiLineGtins++;
				counts.multiLineLines += observed;
				if (both > 0 && changes) {
					counts.multiLinePartlyChanged++;
				}
				// A GTIN the state does not know is new, not changed
				if (stated > 0) {
					counts.multiLineChangedLines += changed + added;
					if (inCategory) {
						counts.multiLineChangedInCategory += changed + added;
					}
				}
			} else if (changed > 0) {
				counts.singleLineChanged += changed;
				if (inCategory) {
					counts.singleLineChangedInCategory += changed;
				}
			}
			if (inCategory) {
				counts.linesInCategory += observed;
				counts.identicalInCategory += both;
			}
			if (inOtherGroup) {
				counts.otherGroupGtins++;
				counts.otherGroupLines += observed;
				if (changes) {
					counts.otherGroupChanged++;
				}
			}
		} else if (kind != Kind.OFF_PASS) {
			counts.absent += stated;
		}
	}

	private void write(RecordWriter writer, long gtin, long fingerprint, long stamp) throws IOException {
		writer.write(gtin, fingerprint, stamp);
		counts.oldestSeen = Math.min(counts.oldestSeen, FeedLineStamp.seenAt(stamp));
	}

	/** A GTIN of the state left without any entry: its offers are handed over, to lose their longer validity. */
	private void unfollowed(long gtin) throws IOException {
		counts.unfollowed++;
		if (absent != null) {
			if (absentWriter == null) {
				absentWriter = new RecordWriter(absent, absentHeader);
			}
			absentWriter.write(gtin, 0, 0);
		}
	}

	/** Whether an entry of the state that the run did not see stays in the new state. */
	private boolean keepsUnseen(int entry, boolean replaced) {
		return !replaced && (kind == Kind.OFF_PASS || kind != Kind.PASS_COMPLETE
				&& FeedLineStamp.seenAt(stateStamp[entry]) >= keepSince);
	}

	/** Entries of the current GTIN that the run did not see and that stay in the new state. */
	private int keptUnseen(boolean replaced) {
		int kept = 0;
		for (int i = 0; i < stated; i++) {
			if (keepsUnseen(i, replaced) && Arrays.binarySearch(observedFp, 0, observed, stateFp[i]) < 0) {
				kept++;
			}
		}
		return kept;
	}

	/**
	 * Whether the state holds another line of the GTIN, seen after those of the run: a run that overlapped this one was
	 * merged before it. Which of their writes came last is unknown, so none is trusted.
	 */
	private boolean newerLineInState() {
		long seen = Long.MAX_VALUE;
		for (int i = 0; i < observed; i++) {
			seen = Math.min(seen, FeedLineStamp.seenAt(observedStamp[i]));
		}
		for (int i = 0; i < stated; i++) {
			if (FeedLineStamp.seenAt(stateStamp[i]) > seen
					&& Arrays.binarySearch(observedFp, 0, observed, stateFp[i]) < 0) {
				return true;
			}
		}
		return false;
	}

	private static long confirmed(long stamp, boolean trusted) {
		return trusted ? stamp : FeedLineStamp.unconfirmed(stamp);
	}

	/** Sorts the observations by chunks, each written sorted to a temporary file. */
	private static List<Path> sortChunks(Path observations, Path tmpPrefix) throws IOException {
		List<Path> chunks = new ArrayList<>();
		long[] records = new long[3 * CHUNK];
		Header header = new Header(FeedLineRegistryFiles.OBSERVATIONS_MAGIC, FeedLineRegistryFiles.VERSION, 0, 0, "", "");
		try (RecordReader reader = new RecordReader(observations, FeedLineRegistryFiles.HEADER, 0)) {
			boolean left = reader.next();
			while (left) {
				int count = 0;
				while (left && count < CHUNK) {
					records[3 * count] = reader.gtin;
					records[3 * count + 1] = reader.fingerprint;
					records[3 * count + 2] = reader.stamp;
					count++;
					left = reader.next();
				}
				sort(records, 0, count - 1);
				Path chunk = Path.of(tmpPrefix + ".sort-" + chunks.size());
				chunks.add(chunk);
				try (RecordWriter writer = new RecordWriter(chunk, header)) {
					for (int i = 0; i < count; i++) {
						writer.write(records[3 * i], records[3 * i + 1], records[3 * i + 2]);
					}
					writer.finish();
				}
			}
		} catch (IOException | RuntimeException e) {
			for (Path chunk : chunks) {
				Files.deleteIfExists(chunk);
			}
			throw e;
		}
		return chunks;
	}

	static int compare(long gtinA, long fpA, long gtinB, long fpB) {
		int byGtin = Long.compare(gtinA, gtinB);
		return byGtin != 0 ? byGtin : Long.compare(fpA, fpB);
	}

	/**
	 * Quicksort of the records {@code low..high} (GTIN, fingerprint, stamp), by GTIN then fingerprint. Three-way
	 * partitions: a line repeated many times does not make it quadratic.
	 */
	static void sort(long[] records, int low, int high) {
		int lo = low;
		int hi = high;
		while (hi - lo > 16) {
			int middle = (lo + hi) >>> 1;
			// Median of three as the pivot
			if (less(records, middle, lo)) {
				swap(records, middle, lo);
			}
			if (less(records, hi, lo)) {
				swap(records, hi, lo);
			}
			if (less(records, hi, middle)) {
				swap(records, hi, middle);
			}
			long pivotGtin = records[3 * middle];
			long pivotFp = records[3 * middle + 1];
			int lt = lo;
			int gt = hi;
			int i = lo;
			while (i <= gt) {
				int order = compare(records[3 * i], records[3 * i + 1], pivotGtin, pivotFp);
				if (order < 0) {
					swap(records, lt++, i++);
				} else if (order > 0) {
					swap(records, i, gt--);
				} else {
					i++;
				}
			}
			// The smaller side first, the larger one in the loop: a stack depth in log(n)
			if (lt - lo < hi - gt) {
				sort(records, lo, lt - 1);
				lo = gt + 1;
			} else {
				sort(records, gt + 1, hi);
				hi = lt - 1;
			}
		}
		for (int i = lo + 1; i <= hi; i++) {
			for (int j = i; j > lo && less(records, j, j - 1); j--) {
				swap(records, j, j - 1);
			}
		}
	}

	private static boolean less(long[] records, int a, int b) {
		return compare(records[3 * a], records[3 * a + 1], records[3 * b], records[3 * b + 1]) < 0;
	}

	private static void swap(long[] records, int a, int b) {
		for (int k = 0; k < 3; k++) {
			long value = records[3 * a + k];
			records[3 * a + k] = records[3 * b + k];
			records[3 * b + k] = value;
		}
	}
}
