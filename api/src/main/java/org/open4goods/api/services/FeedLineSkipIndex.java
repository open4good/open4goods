package org.open4goods.api.services;

import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.List;

import org.open4goods.api.services.FeedLineRegistryFiles.RecordReader;
import org.open4goods.services.feedservice.service.FeedLineFingerprint;

/**
 * Lines a run may skip (GOU-5707, ADR 0030), by fingerprint: the GTIN is only known once the line is parsed. Built from
 * the state of the group when the run starts, never changed afterwards. A hash table in a mapped file, outside the heap,
 * deleted as soon as it is mapped: a stop of the api leaves nothing behind.
 */
final class FeedLineSkipIndex {

	/** Fingerprint, then the GTIN with the two flags below. */
	private static final int SLOT = 16;

	/** A mapping holds 2 GB at most. */
	private static final long MAX_SLOTS = 1L << 26;

	private static final long USED = 1L << 63;

	private static final long OFFER = 1L << 62;

	/** Days in which every line is sent at least once, changed or not. */
	private static final int REREAD_DAYS = 7;

	private final MappedByteBuffer slots;

	private final long mask;

	private FeedLineSkipIndex(MappedByteBuffer slots, long mask) {
		this.slots = slots;
		this.mask = mask;
	}

	/**
	 * Indexes the lines a run may skip.
	 *
	 * @param state   valid state of the group
	 * @param records its number of records
	 * @param others  valid states of the other groups of the same datasource
	 * @param runDay  day of the run ({@link FeedLineStamp#dayOf})
	 * @param file    temporary file, deleted before the return
	 * @return the index, {@code null} when the group has too many lines for one
	 */
	static FeedLineSkipIndex build(Path state, long records, List<Path> others, long runDay, Path file)
			throws IOException {
		// At most two slots out of three used
		long size = Long.highestOneBit(Math.max(8, records + records / 2)) * 2;
		if (size > MAX_SLOTS) {
			return null;
		}
		FeedLineSkipIndex index;
		try (FileChannel channel = FileChannel.open(file, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING,
				StandardOpenOption.READ, StandardOpenOption.WRITE)) {
			index = new FeedLineSkipIndex(channel.map(MapMode.READ_WRITE, 0, size * SLOT), size - 1);
		} finally {
			Files.deleteIfExists(file);
		}
		List<RecordReader> otherReaders = new ArrayList<>();
		List<RecordReader> opened = new ArrayList<>();
		try {
			for (Path other : others) {
				RecordReader reader = RecordReader.state(other);
				opened.add(reader);
				if (reader.next()) {
					otherReaders.add(reader);
				}
			}
			RecordReader reader = RecordReader.state(state);
			opened.add(reader);
			boolean left = reader.next();
			while (left) {
				long gtin = reader.gtin;
				long fingerprint = reader.fingerprint;
				long stamp = reader.stamp;
				int lines = 0;
				do {
					lines++;
					left = reader.next();
				} while (left && reader.gtin == gtin);
				boolean elsewhere = FeedLineRegistryMerge.inOtherGroup(otherReaders, gtin);
				if (FeedLineStamp.isWritten(stamp) && !severalLines(lines, elsewhere)
						&& !dueForReread(gtin, FeedLineStamp.writtenDay(stamp), runDay)) {
					index.put(fingerprint, gtin | (FeedLineStamp.isOffer(stamp) ? OFFER : 0));
				}
			}
		} finally {
			for (RecordReader reader : opened) {
				reader.close();
			}
		}
		return index;
	}

	/**
	 * The rule of the GTINs with several lines at a merchant, all its groups together: never skipped, and their writes never
	 * confirmed by the merge. The aggregation keeps the offers of a merchant seen in the same run only: skipping a line
	 * while the other is sent would remove its offer. And it keeps one offer: when the other line goes, the line left is
	 * sent once more to take its place. The measure GOU-5706 may change this rule, here alone.
	 *
	 * @param lines          lines of the GTIN in the group
	 * @param inAnotherGroup whether another group of the datasource has the GTIN
	 */
	static boolean severalLines(int lines, boolean inAnotherGroup) {
		return lines > 1 || inAnotherGroup;
	}

	/**
	 * Whether a line is sent although unchanged: each GTIN has its day out of {@link #REREAD_DAYS}, and is due once such a
	 * day came since its last confirmed write. A pass missed on that day is thus caught up by the next one.
	 */
	static boolean dueForReread(long gtin, long writtenDay, long runDay) {
		long own = Math.floorMod(FeedLineFingerprint.mix(gtin), REREAD_DAYS);
		return Math.floorDiv(runDay - own, REREAD_DAYS) > Math.floorDiv(writtenDay - own, REREAD_DAYS);
	}

	private void put(long fingerprint, long value) {
		long slot = fingerprint & mask;
		while (slots.getLong(position(slot) + Long.BYTES) != 0) {
			slot = slot + 1 & mask;
		}
		slots.putLong(position(slot), fingerprint);
		slots.putLong(position(slot) + Long.BYTES, value | USED);
	}

	/** @return the entry of a line that may be skipped, 0 when it must be sent */
	long find(long fingerprint) {
		long slot = fingerprint & mask;
		while (true) {
			long value = slots.getLong(position(slot) + Long.BYTES);
			if (value == 0 || slots.getLong(position(slot)) == fingerprint) {
				return value;
			}
			slot = slot + 1 & mask;
		}
	}

	private static int position(long slot) {
		return (int) (slot * SLOT);
	}

	/** @return the GTIN of an entry given by {@link #find} */
	static long gtin(long entry) {
		return entry & ~(USED | OFFER);
	}

	/** @return whether the line of an entry carries an offer */
	static boolean isOffer(long entry) {
		return (entry & OFFER) != 0;
	}
}
