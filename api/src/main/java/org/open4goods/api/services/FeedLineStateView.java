package org.open4goods.api.services;

import java.io.IOException;
import java.nio.MappedByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileChannel.MapMode;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

import org.open4goods.api.services.FeedLineRegistryFiles.Header;

/**
 * The GTINs of the state of a group as its last merge wrote it (GOU-5708, ADR 0030), mapped outside the heap and read
 * without a lock by every aggregation. The mapping outlives the file: a state replaced or deleted since leaves this view
 * as it was, which can only make it answer that a GTIN is still held.
 */
final class FeedLineStateView {

	private final MappedByteBuffer records;

	private final int count;

	private final long completeBefore;

	private FeedLineStateView(MappedByteBuffer records, int count, long completeBefore) {
		this.records = records;
		this.count = count;
		this.completeBefore = completeBefore;
	}

	/**
	 * @param state  state of a group, just written
	 * @param header its header
	 * @return its view, {@code null} when no complete pass was merged into it, or when it is too large for one mapping
	 */
	static FeedLineStateView open(Path state, Header header) throws IOException {
		long bytes = header.second() * FeedLineRegistryFiles.RECORD;
		if (header.third() <= 0 || bytes > Integer.MAX_VALUE) {
			return null;
		}
		try (FileChannel channel = FileChannel.open(state, StandardOpenOption.READ)) {
			if (channel.size() < FeedLineRegistryFiles.HEADER + bytes) {
				return null;
			}
			return new FeedLineStateView(channel.map(MapMode.READ_ONLY, FeedLineRegistryFiles.HEADER, bytes),
					(int) header.second(), header.third());
		}
	}

	/** @return the start of the last complete pass merged into the state: it tells what is gone for the offers seen before */
	long completeBefore() {
		return completeBefore;
	}

	/** @return whether the state holds an entry of a GTIN; its records are sorted by GTIN */
	boolean holds(long gtin) {
		int low = 0;
		int high = count - 1;
		while (low <= high) {
			int middle = (low + high) >>> 1;
			long found = records.getLong(middle * FeedLineRegistryFiles.RECORD);
			if (found == gtin) {
				return true;
			}
			if (found < gtin) {
				low = middle + 1;
			} else {
				high = middle - 1;
			}
		}
		return false;
	}
}
